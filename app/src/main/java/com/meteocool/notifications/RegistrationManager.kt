package com.meteocool.notifications

import android.content.Context
import android.os.SystemClock
import androidx.core.os.ConfigurationCompat
import com.meteocool.app.DebugHooks
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.location.LocationPermissionWarning
import com.meteocool.location.MeteocoolLocation
import com.meteocool.network.ApiClient
import com.meteocool.network.ApiClient.Endpoint
import com.meteocool.permissions.PermUtils
import com.meteocool.preferences.Prefs
import com.meteocool.push.PushSupport
import com.meteocool.sensors.PressureReader
import com.meteocool.stormlog.StormLogRules
import com.meteocool.weather.RainForecast
import com.meteocool.weather.WeatherData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.util.Locale

/**
 * Keeps the backend's push registration in step with the settings, the
 * permissions and the phone's location.
 *
 * A registration is a `post_location` carrying the push token; `unregister`
 * removes it. Requests run one at a time. The API a registration went to is
 * remembered, so switching environment removes it there before registering
 * on the new one -- otherwise the old deployment goes on notifying.
 */
class RegistrationManager internal constructor(
    private val prefs: Prefs,
    private val api: ApiClient,
    private val scope: CoroutineScope,
    private val currentLocation: suspend () -> MeteocoolLocation?,
    private val platform: Platform,
) {
    constructor(
        context: Context,
        prefs: Prefs,
        api: ApiClient,
        pressure: PressureReader,
        scope: CoroutineScope,
        currentLocation: suspend () -> MeteocoolLocation?,
    ) : this(prefs, api, scope, currentLocation, AndroidPlatform(context.applicationContext, pressure))

    internal interface Platform {
        fun pushSupported(prefs: Prefs): Boolean
        fun areNotificationsEnabled(): Boolean
        fun isLocationPermissionGranted(): Boolean
        fun isBackgroundLocationPermissionGranted(): Boolean
        fun reportedPermission(): String
        fun language(): String
        suspend fun readPressure(): Float
        suspend fun forecast(lat: Double, lon: Double): RainForecast?
        fun clearNotifications()
        fun elapsedRealtimeNanos(): Long
        fun currentTimeMillis(): Long
    }

    private class AndroidPlatform(
        private val context: Context,
        private val pressure: PressureReader,
    ) : Platform {
        override fun pushSupported(prefs: Prefs): Boolean = PushSupport.available || DebugHooks.hasTestToken(prefs)
        override fun areNotificationsEnabled(): Boolean = PermUtils.areNotificationsEnabled(context)
        override fun isLocationPermissionGranted(): Boolean = PermUtils.isLocationPermissionGranted(context)
        override fun isBackgroundLocationPermissionGranted(): Boolean = PermUtils.isBackgroundLocationPermissionGranted(context)
        override fun reportedPermission(): String = LocationPermissionWarning.reported(context)
        override fun language(): String =
            Registration.lang(ConfigurationCompat.getLocales(context.resources.configuration)[0]?.language ?: "en")
        override suspend fun readPressure(): Float = pressure.read()
        override suspend fun forecast(lat: Double, lon: Double): RainForecast? = WeatherData.forecast(context, lat, lon)
        override fun clearNotifications() = Notifications.clearAll(context)
        override fun elapsedRealtimeNanos(): Long = SystemClock.elapsedRealtimeNanos()
        override fun currentTimeMillis(): Long = System.currentTimeMillis()
    }

    private val mutex = Mutex()

    private val _syncFailed = MutableStateFlow(false)

    /** A registration change did not reach the server; the settings screen says so. */
    val syncFailed: StateFlow<Boolean> = _syncFailed
    private val _outsideCoverage = MutableStateFlow(false)
    val outsideCoverage: StateFlow<Boolean> = _outsideCoverage
    private var checkCoverage = false
    private var followedMuteAt = 0L

    @Volatile
    private var lastRetryAtNanos: Long? = null

    fun checkCoverageAfterRegistration() {
        checkCoverage = true
        lastRetryAtNanos = null
    }

    @Volatile
    private var lastFix: MeteocoolLocation? = null

    @Volatile
    private var lastPosted: MeteocoolLocation? = prefs.lastPostedLocation

    /** Canonical payload (without volatile `pressure`) of the last successful post. */
    private var lastPostedBody: Map<String, Any?>? = null

    private val currentApi: String get() = MeteocoolEnvironment.currentApiBase

    /**
     * Alerts are on, allowed, located and tokened, and nothing is still
     * registered on another deployment. Approximate location while the app is
     * open is enough; "Allow all the time" only adds updates while it is closed.
     */
    fun canRegister(): Boolean =
        platform.pushSupported(prefs) &&
            prefs.notification &&
            platform.areNotificationsEnabled() &&
            platform.isLocationPermissionGranted() &&
            Registration.isValidToken(prefs.pushToken) &&
            !Registration.livesElsewhere(prefs.registrationOrigin, currentApi)

    /** Whether background periodic location registration can run. */
    fun canRegisterInBackground(): Boolean =
        canRegister() && platform.isBackgroundLocationPermissionGranted()

    private fun settings(token: String, pausedUntil: Long? = AlertMute.active(prefs, platform.currentTimeMillis() / 1000)?.until) =
        RegistrationSettings(
            token = token,
            aheadMinutes = prefs.aheadMinutes,
            intensityDbz = prefs.intensityDbz,
            withDbz = prefs.withDbz,
            experimental = MeteocoolEnvironment.current == MeteocoolEnvironment.STAGING,
            lang = platform.language(),
            locationPermission = platform.reportedPermission(),
            pausedUntil = pausedUntil,
            stormLog = com.meteocool.weather.WeatherTools.ENABLED && MeteocoolEnvironment.current == MeteocoolEnvironment.STAGING &&
                StormLogRules.collectionEnabled(prefs.sp, currentApi, token),
        )

    private fun isFresh(fix: MeteocoolLocation) = Registration.isFresh(fix, platform.elapsedRealtimeNanos())

    /** A new token from FCM, or null when there is none. */
    fun setToken(token: String?) {
        if (token == prefs.pushToken && token != null) return
        prefs.pushToken = token
        if (canRegister()) refreshRegistration() else if (prefs.registrationOrigin != null) unregister()
    }

    /** Every fix. In the foreground only one that is significant against the last posted fix is sent. */
    fun onLocation(fix: MeteocoolLocation, background: Boolean) {
        lastFix = fix
        if (!canRegister()) return
        scope.launch { submit(fix, background) }
    }

    /** Posts [fix] with a barometer reading, returning whether the backend took it. */
    suspend fun submit(fix: MeteocoolLocation, background: Boolean): Boolean {
        lastFix = fix
        if (!canRegister()) return false
        return mutex.withLock {
            if (!isFresh(fix) || !canRegister()) return@withLock false
            val fingerprintMatches = hasCurrentFingerprintLocked()
            val significant = if (!background) {
                Registration.isSignificant(fix, lastPosted)
            } else {
                val posted = lastPosted ?: prefs.lastPostedLocation
                posted == null || Registration.isSignificant(fix, posted)
            }
            val rainMuteDue = background && isRainMuteActive()
            val needsRetry = _syncFailed.value || checkCoverage
            if (!significant && fingerprintMatches && !rainMuteDue && !needsRetry) {
                return@withLock true
            }
            if (!fingerprintMatches) {
                lastRetryAtNanos = null
            }
            val retryOnly = !significant && fingerprintMatches && !rainMuteDue && needsRetry
            if (retryOnly && isRetryCoolingDown()) return@withLock true
            postLocked(fix, readPressure = !retryOnly)
        }
    }

    private fun isRainMuteActive(): Boolean =
        AlertMute.active(prefs, platform.currentTimeMillis() / 1000)?.length == "rain"

    private fun hasCurrentFingerprintLocked(): Boolean {
        val token = prefs.pushToken ?: return false
        val base = currentApi
        if (prefs.registrationOrigin != base) return false
        val mute = AlertMute.active(prefs, platform.currentTimeMillis() / 1000)
        return prefs.registrationFingerprint == Registration.fingerprint(base, settings(token, mute?.until))
    }

    private fun isRetryCoolingDown(): Boolean {
        val last = lastRetryAtNanos ?: return false
        return platform.elapsedRealtimeNanos() - last in 0 until RETRY_COOLDOWN_NANOS
    }

    /** Re-sends the registration, e.g. after a settings change. */
    fun refreshRegistration(): Job = scope.launch { refreshRegistrationNow() }

    private suspend fun refreshRegistrationNow(): Boolean {
        lastRetryAtNanos = null
        if (!canRegister()) return false
        val fix = lastFix?.takeIf { isFresh(it) } ?: currentLocation()?.also { lastFix = it } ?: run {
            _syncFailed.value = true
            return false
        }
        return mutex.withLock { postLocked(fix, readPressure = false) }
    }

    /**
     * Brings the registration in line with the permissions as they are now,
     * without asking for any. Runs at launch and whenever the app comes back.
     */
    fun refreshAuthorization(): Job {
        // Launch and the first activity start both ask; one pass covers both.
        refreshJob?.takeIf { it.isActive }?.let { return it }
        return scope.launch { refreshAuthorizationNow() }.also { refreshJob = it }
    }

    private var refreshJob: Job? = null

    /**
     * The deployment changed: removes the registration from the API it was
     * made on, then registers with the new one. Not folded into a refresh
     * already running, which may have read the old deployment.
     */
    fun moveRegistration(): Job = scope.launch { refreshAuthorizationNow() }

    private suspend fun refreshAuthorizationNow() {
        val origin = prefs.registrationOrigin
        if (Registration.livesElsewhere(origin, currentApi)) {
            if (unregisterNow() && canRegister()) refreshRegistrationNow()
        } else if (canRegister()) {
            refreshRegistrationNow()
        } else if (origin != null) {
            unregisterNow()
        }
    }

    /** The user turned alerts off. */
    fun disable() {
        prefs.notification = false
        platform.clearNotifications()
        unregister()
    }

    fun unregister(): Job = scope.launch { unregisterNow() }

    private suspend fun unregisterNow(): Boolean = mutex.withLock { unregisterLocked() }

    private suspend fun postLocked(fix: MeteocoolLocation, readPressure: Boolean): Boolean {
        val token = prefs.pushToken
        if (token == null || !canRegister() || !isFresh(fix)) return false
        val hpa = if (readPressure) platform.readPressure() else -1f
        // The reading can take two seconds; alerts may have gone off meanwhile.
        if (!canRegister() || prefs.pushToken != token || !isFresh(fix)) return false
        val base = currentApi
        val nowMillis = platform.currentTimeMillis()
        val mute = AlertMute.active(prefs, nowMillis / 1000)
        if (mute?.length == "rain" && (followedMuteAt == 0L || nowMillis - followedMuteAt > 600_000)) {
            followedMuteAt = nowMillis
            val forecast = platform.forecast(fix.latitude, fix.longitude)
            if (forecast != null && base == currentApi && AlertMute.active(prefs, nowMillis / 1000) == mute) {
                val next = mute.following(forecast, nowMillis / 1000)
                if (next != mute) AlertMute.save(prefs, next)
            }
        }
        if (!canRegister() || prefs.pushToken != token || base != currentApi || !isFresh(fix)) return false
        val activeMute = AlertMute.active(prefs, platform.currentTimeMillis() / 1000)
        val currentSettings = settings(token, activeMute?.until)
        val fingerprint = Registration.fingerprint(base, currentSettings)
        val body = Registration.payload(fix, hpa, currentSettings)
        val canonicalBody = Registration.canonicalPayload(body)
        // Launch, onboarding and a settings screen writing its defaults all ask at once.
        val priorLocation = lastPosted ?: prefs.lastPostedLocation
        val matchesPrior =
            (canonicalBody == lastPostedBody || (fix == priorLocation && fingerprint == prefs.registrationFingerprint)) &&
                prefs.registrationOrigin == base
        if (!readPressure && !checkCoverage && !_syncFailed.value && matchesPrior) return true
        prefs.registrationOrigin = base
        val ok = api.post(base, Endpoint.POST_LOCATION, body)
        if (ok) {
            lastPosted = fix
            lastPostedBody = canonicalBody
            prefs.lastPostedLocation = fix
            prefs.registrationFingerprint = fingerprint
        }
        _syncFailed.value = !ok
        if (ok && checkCoverage && base == currentApi && prefs.notification && prefs.pushToken == token) {
            val response = api.request(base, String.format(Locale.ROOT,
                "v3/mobile/forecast?lat=%.4f&lon=%.4f", fix.latitude, fix.longitude),
                headers = mapOf("X-Push-Token" to token))
            if (base == currentApi && prefs.notification && prefs.pushToken == token && response?.status == 200) {
                NotificationCoverage.outside(response.body)?.let {
                    checkCoverage = false
                    _outsideCoverage.value = it
                }
            }
        }
        lastRetryAtNanos = if (_syncFailed.value || checkCoverage) platform.elapsedRealtimeNanos() else null
        // Alerts were turned off while the request was out.
        if (!prefs.notification || !platform.areNotificationsEnabled()) unregisterLocked()
        return ok
    }

    private suspend fun unregisterLocked(): Boolean {
        _outsideCoverage.value = false
        lastRetryAtNanos = null
        lastPosted = null
        lastPostedBody = null
        prefs.lastPostedLocation = null
        prefs.registrationFingerprint = null
        val origin = prefs.registrationOrigin
        val token = prefs.pushToken
        if (token == null) {
            // Nothing to name the registration by; the backend drops it once the token is dead.
            prefs.registrationOrigin = null
            return true
        }
        val base = origin?.let { MeteocoolEnvironment.apiBaseFor(it) ?: it } ?: currentApi
        val ok = api.post(base, Endpoint.UNREGISTER, mapOf("token" to token))
        if (ok) prefs.registrationOrigin = null
        _syncFailed.value = !ok
        return ok
    }

    /**
     * Tells the backend a notification was seen, so it can send the next one.
     * A push can wake the app before FCM has handed over this launch's token,
     * so a missing token is waited for once. Nothing while alerts are off:
     * there is no registration to acknowledge for.
     */
    fun acknowledge(from: String): Job = scope.launch {
        if (!prefs.notification) return@launch
        val token = prefs.pushToken ?: run {
            delay(4_000)
            prefs.pushToken
        } ?: return@launch
        if (!Registration.isValidToken(token)) return@launch
        val ok = api.post(currentApi, Endpoint.CLEAR_NOTIFICATION, mapOf("token" to token, "from" to from))
        if (!ok) Timber.d("clear_notification ($from) not accepted")
    }

    private companion object {
        const val RETRY_COOLDOWN_NANOS = 30L * 1_000_000_000L
    }
}
