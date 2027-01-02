package com.meteocool.notifications

import com.google.gson.Gson
import com.meteocool.location.MeteocoolLocation
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** What a registration carries besides the location. */
data class RegistrationSettings(
    val token: String,
    val aheadMinutes: Int,
    val intensityDbz: Int,
    val withDbz: Boolean,
    val experimental: Boolean,
    val lang: String,
    /** "always", "whenInUse" or "denied", as iOS reports it. */
    val locationPermission: String,
    val pausedUntil: Long? = null,
    val stormLog: Boolean = false,
)

/**
 * The pure rules behind a push registration, kept apart from Android so the
 * backend contract can be tested on the JVM.
 */
object Registration {

    /** A fix older than this is not sent: the backend would alert for where the phone was. */
    const val MAX_FIX_AGE_NANOS = 300L * 1_000_000_000L

    /** The backend's Language enum. It rejects a registration in any other language. */
    private val WORDED = setOf(
        "de", "en", "nl", "lt", "et", "hr", "da", "fi", "sv", "nb",
        "fr", "it", "pl", "cs", "sk", "es", "hu", "ro", "is",
    )

    /** The language alerts are worded in; follow Android's per-app language. */
    fun lang(localeLanguage: String): String {
        val language = localeLanguage.substringBefore('-').substringBefore('_').lowercase(java.util.Locale.ROOT)
        if (language == "no" || language == "nn") return "nb"
        return language.takeIf { it in WORDED } ?: "en"
    }

    /** The backend rejects tokens outside 32..192 characters. */
    fun isValidToken(token: String?): Boolean = token != null && token.length in 32..192

    /**
     * Whether a registration made on [origin] has to be removed there before
     * one can be made on [api].
     */
    fun livesElsewhere(origin: String?, api: String): Boolean = origin != null && origin != api

    fun isFresh(fix: MeteocoolLocation, nowElapsedNanos: Long): Boolean =
        fix.accuracy >= 0 && nowElapsedNanos - fix.elapsedRealtimeNanos in 0 until MAX_FIX_AGE_NANOS

    private val gson = Gson()

    /**
     * Whether a foreground fix is worth another post: it is more accurate, or
     * the phone has moved more than 500 m and a minute has passed.
     */
    fun isSignificant(fix: MeteocoolLocation, lastPosted: MeteocoolLocation?): Boolean {
        if (lastPosted == null) return true
        if (fix.accuracy >= 0 && (lastPosted.accuracy < 0 || lastPosted.accuracy - fix.accuracy > 1f)) return true
        if (fix.verticalAccuracy >= 0 &&
            (lastPosted.verticalAccuracy < 0 || lastPosted.verticalAccuracy - fix.verticalAccuracy > 1f)
        ) return true
        val elapsed = if (fix.elapsedRealtimeNanos >= lastPosted.elapsedRealtimeNanos) {
            fix.elapsedRealtimeNanos - lastPosted.elapsedRealtimeNanos
        } else {
            (fix.timeMillis - lastPosted.timeMillis).coerceAtLeast(0L) * 1_000_000L
        }
        return distanceMeters(fix, lastPosted) > 500 && elapsed >= 60L * 1_000_000_000L
    }

    fun distanceMeters(a: MeteocoolLocation, b: MeteocoolLocation): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(b.latitude - a.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val h = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(a.latitude)) * cos(Math.toRadians(b.latitude)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /**
     * What this version can do with an alert: show one sent as data, and show
     * one without a sound. Part of the fingerprint, so that an update of the
     * app registers what it has learned.
     */
    private val CAPABILITIES = mapOf("androidDataAlerts" to true, "androidSilentAlerts" to true)

    /**
     * The `post_location` body. `details` is what the old backend reads and
     * `withDBZ` what the v4 backend reads; each ignores the other.
     */
    fun payload(fix: MeteocoolLocation, pressureHpa: Float, settings: RegistrationSettings): Map<String, Any?> = mapOf(
        "lat" to fix.latitude,
        "lon" to fix.longitude,
        "altitude" to fix.altitude,
        "accuracy" to fix.accuracy.toDouble(),
        "verticalAccuracy" to fix.verticalAccuracy.toDouble(),
        "speed" to fix.speed.toDouble(),
        "course" to fix.course.toDouble(),
        "pressure" to pressureHpa.toDouble(),
        "timestamp" to fix.timeMillis / 1000.0,
        "token" to settings.token,
        "source" to "android",
        "ahead" to settings.aheadMinutes,
        "intensity" to settings.intensityDbz,
        "details" to settings.withDbz,
        "withDBZ" to settings.withDbz,
        "experimental" to settings.experimental,
        "lang" to settings.lang,
        "locationPermission" to settings.locationPermission,
        "pausedUntil" to settings.pausedUntil,
        "stormLog" to settings.stormLog,
    ) + CAPABILITIES

    /**
     * Canonical payload excluding volatile `pressure` so refreshes without a
     * barometer reading do not re-POST an identical fix and settings.
     */
    fun canonicalPayload(body: Map<String, Any?>): Map<String, Any?> = body - "pressure"

    /**
     * Deterministic fingerprint of target API origin, settings and what the
     * app can do (excluding location and volatile pressure) persisted across
     * process restarts.
     */
    fun fingerprint(origin: String, settings: RegistrationSettings): String = gson.toJson(
        mapOf(
            "origin" to origin,
            "token" to settings.token,
            "ahead" to settings.aheadMinutes,
            "intensity" to settings.intensityDbz,
            "withDbz" to settings.withDbz,
            "experimental" to settings.experimental,
            "lang" to settings.lang,
            "locationPermission" to settings.locationPermission,
            "pausedUntil" to settings.pausedUntil,
            "stormLog" to settings.stormLog,
        ) + CAPABILITIES
    )
}
