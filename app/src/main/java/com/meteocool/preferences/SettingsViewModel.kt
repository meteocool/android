package com.meteocool.preferences

import android.app.Application
import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.meteocool.R
import com.meteocool.app.app
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.location.service.LocationProviders
import com.meteocool.notifications.AlertMute
import com.meteocool.permissions.PermUtils
import com.meteocool.weather.RainForecast
import com.meteocool.weather.WeatherData
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/** Everything the settings show. */
data class SettingsState(
    val alerts: Boolean,
    val details: Boolean,
    val intensityDbz: Int,
    val aheadMinutes: Int,
    val mute: AlertMute?,
    /** What the alerts' section says under its rows. */
    @param:StringRes val alertsNote: Int,
    val rotate: Boolean,
    val autoZoom: Boolean,
    val baseLayer: String,
    val palette: String,
    val mode: MeteocoolEnvironment,
)

/** What lies over the settings: a question, a picker or a message. */
enum class SettingsDialog {
    BACKGROUND_LOCATION, ALERTS_BLOCKED, LOCATION_BLOCKED,
    MUTE, MUTE_NO_FORECAST, MUTE_NO_RAIN,
    BASE_MAP, PALETTE, MODE, LICENCES,
}

/**
 * The settings as [SettingsScreen] shows them, read again whenever a setting
 * changes, here or elsewhere (the map's bell mutes the alerts too), and when
 * the app comes back, as permissions may have changed meanwhile.
 */
class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    /** How long "Mute Alerts" mutes. */
    enum class MuteFor(@param:StringRes val title: Int) {
        DAY(R.string.mute_day), WEEK(R.string.mute_week), RAIN(R.string.mute_rain), UNMUTE(R.string.mute_unmute),
    }

    private val app = application.app
    private val prefs = app.prefs
    private val registration = app.registration

    private val _state = MutableStateFlow(read())
    val state: StateFlow<SettingsState> = _state

    var dialog by mutableStateOf<SettingsDialog?>(null)

    /** A mute is being worked out or saved. */
    var muting by mutableStateOf(false)
        private set

    private var muteExpiry: Job? = null

    // A field, not a lambda at the call site: SharedPreferences holds listeners weakly.
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }

    init {
        prefs.sp.registerOnSharedPreferenceChangeListener(listener)
        viewModelScope.launch {
            merge(registration.syncFailed, registration.outsideCoverage, MeteocoolEnvironment.changes).collect { refresh() }
        }
    }

    override fun onCleared() = prefs.sp.unregisterOnSharedPreferenceChangeListener(listener)

    fun refresh() {
        val state = read()
        _state.value = state
        // The mute clears itself when it runs out.
        muteExpiry?.cancel()
        muteExpiry = state.mute?.let {
            viewModelScope.launch {
                delay((it.until * 1000 - System.currentTimeMillis()).coerceAtLeast(0) + 1000)
                refresh()
            }
        }
    }

    private fun read() = SettingsState(
        alerts = prefs.notification,
        details = prefs.withDbz,
        intensityDbz = prefs.intensityDbz,
        aheadMinutes = prefs.aheadMinutes,
        mute = AlertMute.active(prefs),
        alertsNote = alertsNote(),
        rotate = prefs.mapRotate,
        autoZoom = prefs.mapZoom,
        baseLayer = prefs.baseLayer,
        palette = prefs.radarColorMapping,
        mode = MeteocoolEnvironment.current,
    )

    /** What the alerts' section says, most urgent first. */
    @StringRes
    private fun alertsNote(): Int {
        val blocked = !PermUtils.areNotificationsEnabled(app) || !PermUtils.isBackgroundLocationPermissionGranted(app)
        return when {
            registration.syncFailed.value -> R.string.notification_sync_failed
            !prefs.notification -> R.string.notifications_explanation
            blocked -> R.string.notification_permissions_help
            registration.outsideCoverage.value -> R.string.notifications_outside
            else -> R.string.meteorological_details_help
        }
    }

    /* ---- rain alerts --------------------------------------------------- */

    /** Alerts on; the caller has the permission to show them. */
    fun enableAlerts() {
        registration.checkCoverageAfterRegistration()
        prefs.notification = true
    }

    fun disableAlerts() = registration.disable()

    /** Permissions are as far as they will get for now: registers with what there is. */
    fun register() {
        registration.refreshRegistration()
        refresh()
    }

    fun setDetails(shown: Boolean) { prefs.withDbz = shown }
    fun setIntensity(dbz: Int) { prefs.intensityDbz = dbz }
    fun setAhead(minutes: Int) { prefs.aheadMinutes = minutes }

    fun mute(length: MuteFor) {
        if (muting) return
        muting = true
        viewModelScope.launch {
            try {
                val mute = when (length) {
                    MuteFor.DAY -> AlertMute.timed(1)
                    MuteFor.WEEK -> AlertMute.timed(7)
                    MuteFor.RAIN -> muteForRain() ?: return@launch
                    MuteFor.UNMUTE -> null
                }
                AlertMute.save(prefs, mute)
                registration.refreshRegistration().join()
                refresh()
            } finally {
                muting = false
            }
        }
    }

    /** Until the rain at the phone's place is over, or null and a message on why not. */
    private suspend fun muteForRain(): AlertMute? {
        val origin = MeteocoolEnvironment.currentApiBase
        val fix = LocationProviders.currentLocation(app) ?: prefs.lastLocation(300_000)
        val forecast = fix?.let { WeatherData.forecast(app, it.latitude, it.longitude) }
        if (forecast == null || forecast.phase() == RainForecast.Phase.Unavailable || origin != MeteocoolEnvironment.currentApiBase) {
            dialog = SettingsDialog.MUTE_NO_FORECAST
            return null
        }
        return AlertMute.rain(forecast, System.currentTimeMillis() / 1000).also {
            if (it == null) dialog = SettingsDialog.MUTE_NO_RAIN
        }
    }

    /* ---- map and about --------------------------------------------------- */

    fun setRotate(on: Boolean) { prefs.mapRotate = on }
    fun setAutoZoom(on: Boolean) { prefs.mapZoom = on }
    fun setBaseLayer(layer: String) { prefs.baseLayer = layer }
    fun setPalette(palette: String) { prefs.radarColorMapping = palette }

    /**
     * The deployment the app talks to, changed at once and without a restart:
     * the map reloads and a push registration moves to the new one.
     */
    fun setMode(mode: MeteocoolEnvironment) = MeteocoolEnvironment.select(mode, prefs)
}
