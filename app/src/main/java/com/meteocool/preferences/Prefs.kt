package com.meteocool.preferences

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import com.meteocool.location.MeteocoolLocation

/**
 * Every setting the app keeps, in the one preferences file the settings
 * screen writes to. Settings from before 4.0 are not carried over
 * ([resetOldSettings]).
 */
class Prefs(val sp: SharedPreferences, private val clock: () -> Long = System::currentTimeMillis) {

    constructor(context: Context) : this(PreferenceManager.getDefaultSharedPreferences(context))

    companion object {
        const val NOTIFICATION = "notification"
        const val NOTIFICATION_DETAILS = "notification_details"
        const val NOTIFICATION_INTENSITY = "notification_intensity"
        const val NOTIFICATION_TIME = "notification_time"
        const val MAP_ROTATE = "map_rotate"
        const val MAP_ZOOM = "map_zoom"
        const val BASE_LAYER = "base_layer"
        const val RADAR_COLOR_MAPPING = "radar_color_mapping"
        const val NATIVE_MAP = "native_map"
        private const val NATIVE_OVERLAY_PREFIX = "native_overlay_"
        const val ENVIRONMENT = "environment"
        const val REGISTRATION_ORIGIN = "registration_origin"
        const val REGISTRATION_FINGERPRINT = "registration_fingerprint"
        const val PUSH_TOKEN = "push_token"
        const val ONBOARDING_DONE = "onboarding_done"
        private const val LAST_LAT = "last_latitude"
        private const val LAST_LON = "last_longitude"
        private const val LAST_ACCURACY = "last_accuracy"
        private const val LAST_TIME = "last_location_time"
        private const val LAST_POSTED_LAT = "last_posted_latitude"
        private const val LAST_POSTED_LON = "last_posted_longitude"
        private const val LAST_POSTED_ALT = "last_posted_altitude"
        private const val LAST_POSTED_ACCURACY = "last_posted_accuracy"
        private const val LAST_POSTED_VERTICAL_ACCURACY = "last_posted_vertical_accuracy"
        private const val LAST_POSTED_SPEED = "last_posted_speed"
        private const val LAST_POSTED_COURSE = "last_posted_course"
        private const val LAST_POSTED_TIME = "last_posted_time"
        private const val LAST_POSTED_ELAPSED_NANOS = "last_posted_elapsed_nanos"
        const val ALERT_MUTE = "alert_mute"
        const val STORM_LOG = "storm_log_enabled"
        const val SETTINGS_VERSION = "settings_version"
        private const val ALWAYS_LOCATION_SEEN = "always_location_seen"
        private const val FORECAST_SHEET_COLLAPSED = "forecast_sheet_collapsed"
        private const val ALERTS_SEEN_UNTIL = "alerts_seen_until"

        /** Settings written by an older version than this are dropped, not migrated. */
        const val CURRENT_SETTINGS_VERSION = 4

        /** dBZ thresholds, lowest first: drizzle, light rain, rain, intense rain, heavy rain. */
        val INTENSITIES = listOf(14, 20, 26, 36, 41)
        const val DEFAULT_INTENSITY = 20
        const val DEFAULT_AHEAD = 15
        val BASE_LAYERS = listOf("system", "light", "dark", "osm", "cyclosm")
        val COLOR_MAPPINGS = listOf("classic", "nws", "pyart_stepseq", "homeyer", "lang")

        /** Keys the web map reads through injectSettings(). A change of Mode reloads the map instead. */
        val WEB_SETTINGS = setOf(MAP_ROTATE, BASE_LAYER, RADAR_COLOR_MAPPING)

        /**
         * Keys the push registration carries whose preference listener triggers a
         * refresh. [ALERT_MUTE] is omitted because [com.meteocool.preferences.SettingsFragment]
         * refreshes explicitly after saving and [com.meteocool.notifications.RegistrationManager]
         * updates it inside `postLocked()`.
         */
        val REGISTRATION_SETTINGS = setOf(NOTIFICATION_DETAILS, NOTIFICATION_INTENSITY, NOTIFICATION_TIME,
            STORM_LOG, "storm_log_wipe_pending", "storm_log_context")

        /** The backend accepts only 0 < ahead <= 60; the settings offer 5..45 in steps of 5. */
        fun clampAhead(minutes: Int?): Int {
            val m = minutes ?: return DEFAULT_AHEAD
            return (m.coerceIn(5, 45) / 5) * 5
        }

        /** Older builds could store 10 dBZ, which the list never offered. */
        fun clampIntensity(dbz: Int?): Int = if (dbz in INTENSITIES) dbz!! else DEFAULT_INTENSITY
    }

    var notification: Boolean
        get() = sp.getBoolean(NOTIFICATION, false)
        set(value) = sp.edit { putBoolean(NOTIFICATION, value) }

    val withDbz: Boolean get() = sp.getBoolean(NOTIFICATION_DETAILS, false)

    val intensityDbz: Int get() = clampIntensity(sp.getString(NOTIFICATION_INTENSITY, null)?.toIntOrNull())

    val aheadMinutes: Int get() = clampAhead(sp.getString(NOTIFICATION_TIME, null)?.toIntOrNull())

    val mapRotate: Boolean get() = sp.getBoolean(MAP_ROTATE, false)

    var mapZoom: Boolean
        get() = sp.getBoolean(MAP_ZOOM, false)
        set(value) = sp.edit { putBoolean(MAP_ZOOM, value) }


    var baseLayer: String
        get() = sp.getString(BASE_LAYER, null)?.takeIf { it in BASE_LAYERS } ?: "system"
        set(value) = sp.edit { putString(BASE_LAYER, value) }

    var radarColorMapping: String
        get() = sp.getString(RADAR_COLOR_MAPPING, null)?.takeIf { it in COLOR_MAPPINGS } ?: "classic"
        set(value) = sp.edit { putString(RADAR_COLOR_MAPPING, value) }

    /** Whether the map tab draws the experimental native MapLibre map instead of the web page. */
    var nativeMap: Boolean
        get() = sp.getBoolean(NATIVE_MAP, false)
        set(value) = sp.edit { putBoolean(NATIVE_MAP, value) }

    /**
     * Whether the native map draws an overlay, by the page's own setting name
     * (`layerLightning`, ...). The page keeps its switches in its own storage,
     * so the native map keeps its own here.
     */
    fun nativeOverlay(setting: String, default: Boolean): Boolean = sp.getBoolean(NATIVE_OVERLAY_PREFIX + setting, default)

    fun setNativeOverlay(setting: String, on: Boolean) = sp.edit { putBoolean(NATIVE_OVERLAY_PREFIX + setting, on) }

    /** The deployment chosen under Mode; read it through MeteocoolEnvironment.current. */
    var environment: String?
        get() = sp.getString(ENVIRONMENT, null)
        set(value) = sp.edit { putString(ENVIRONMENT, value) }

    /** The API a registration was last posted to, removed once it is unregistered there. */
    var registrationOrigin: String?
        get() = sp.getString(REGISTRATION_ORIGIN, null)
        set(value) = sp.edit { if (value == null) remove(REGISTRATION_ORIGIN) else putString(REGISTRATION_ORIGIN, value) }

    /** Fingerprint of the last successfully posted registration origin and settings. */
    var registrationFingerprint: String?
        get() = sp.getString(REGISTRATION_FINGERPRINT, null)
        set(value) = sp.edit { if (value == null) remove(REGISTRATION_FINGERPRINT) else putString(REGISTRATION_FINGERPRINT, value) }

    var pushToken: String?
        get() = sp.getString(PUSH_TOKEN, null)?.takeIf { it.isNotEmpty() }
        set(value) = sp.edit { if (value == null) remove(PUSH_TOKEN) else putString(PUSH_TOKEN, value) }

    /** "Allow all the time" was granted when last looked; see LocationPermissionWarning. */
    var alwaysLocationSeen: Boolean
        get() = sp.getBoolean(ALWAYS_LOCATION_SEEN, false)
        set(value) = sp.edit { putBoolean(ALWAYS_LOCATION_SEEN, value) }

    var onboardingDone: Boolean
        get() = sp.getBoolean(ONBOARDING_DONE, false)
        set(value) = sp.edit { putBoolean(ONBOARDING_DONE, value) }

    /** The map's forecast sheet was left at its peek; it opens that way on the next start. */
    var forecastSheetCollapsed: Boolean
        get() = sp.getBoolean(FORECAST_SHEET_COLLAPSED, false)
        set(value) = sp.edit { putBoolean(FORECAST_SHEET_COLLAPSED, value) }

    /**
     * When, in epoch milliseconds, the newest alert the Alerts tab has shown
     * was received. Alerts after it are unseen and counted on the tab's badge.
     *
     * Not set yet, as on the first start after an update that brought the tab, it is now, and stays so:
     * the history of earlier alerts was never unseen, and only alerts from here on count.
     */
    var alertsSeenUntil: Long
        get() = if (sp.contains(ALERTS_SEEN_UNTIL)) sp.getLong(ALERTS_SEEN_UNTIL, 0L) else clock().also { alertsSeenUntil = it }
        set(value) = sp.edit { putLong(ALERTS_SEEN_UNTIL, value) }

    fun saveLastLocation(fix: MeteocoolLocation) = sp.edit {
        putFloat(LAST_LAT, fix.latitude.toFloat())
        putFloat(LAST_LON, fix.longitude.toFloat())
        putFloat(LAST_ACCURACY, fix.accuracy)
        putLong(LAST_TIME, fix.timeMillis)
    }

    fun lastLocation(maxAgeMillis: Long): MeteocoolLocation? {
        val time = sp.getLong(LAST_TIME, 0)
        val lat = sp.getFloat(LAST_LAT, Float.NaN).toDouble()
        val lon = sp.getFloat(LAST_LON, Float.NaN).toDouble()
        val accuracy = sp.getFloat(LAST_ACCURACY, -1f)
        if (System.currentTimeMillis() - time !in 0..maxAgeMillis || lat !in -90.0..90.0 ||
            lon !in -180.0..180.0 || !accuracy.isFinite() || accuracy < 0) return null
        return MeteocoolLocation(lat, lon, -1.0, accuracy, -1f, -1f, -1f, time, 0)
    }

    /** Full location from the last successful `post_location`, surviving process restarts. */
    var lastPostedLocation: MeteocoolLocation?
        get() {
            if (!sp.contains(LAST_POSTED_LAT) || !sp.contains(LAST_POSTED_LON) || !sp.contains(LAST_POSTED_TIME)) return null
            val lat = java.lang.Double.longBitsToDouble(sp.getLong(LAST_POSTED_LAT, 0L))
            val lon = java.lang.Double.longBitsToDouble(sp.getLong(LAST_POSTED_LON, 0L))
            val alt = java.lang.Double.longBitsToDouble(sp.getLong(LAST_POSTED_ALT, java.lang.Double.doubleToRawLongBits(-1.0)))
            val accuracy = sp.getFloat(LAST_POSTED_ACCURACY, -1f)
            val verticalAccuracy = sp.getFloat(LAST_POSTED_VERTICAL_ACCURACY, -1f)
            val speed = sp.getFloat(LAST_POSTED_SPEED, -1f)
            val course = sp.getFloat(LAST_POSTED_COURSE, -1f)
            val time = sp.getLong(LAST_POSTED_TIME, 0L)
            val elapsedNanos = sp.getLong(LAST_POSTED_ELAPSED_NANOS, 0L)
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0 || !accuracy.isFinite() || accuracy < 0f) return null
            return MeteocoolLocation(lat, lon, alt, accuracy, verticalAccuracy, speed, course, time, elapsedNanos)
        }
        set(value) = sp.edit {
            if (value == null) {
                remove(LAST_POSTED_LAT)
                remove(LAST_POSTED_LON)
                remove(LAST_POSTED_ALT)
                remove(LAST_POSTED_ACCURACY)
                remove(LAST_POSTED_VERTICAL_ACCURACY)
                remove(LAST_POSTED_SPEED)
                remove(LAST_POSTED_COURSE)
                remove(LAST_POSTED_TIME)
                remove(LAST_POSTED_ELAPSED_NANOS)
            } else {
                putLong(LAST_POSTED_LAT, java.lang.Double.doubleToRawLongBits(value.latitude))
                putLong(LAST_POSTED_LON, java.lang.Double.doubleToRawLongBits(value.longitude))
                putLong(LAST_POSTED_ALT, java.lang.Double.doubleToRawLongBits(value.altitude))
                putFloat(LAST_POSTED_ACCURACY, value.accuracy)
                putFloat(LAST_POSTED_VERTICAL_ACCURACY, value.verticalAccuracy)
                putFloat(LAST_POSTED_SPEED, value.speed)
                putFloat(LAST_POSTED_COURSE, value.course)
                putLong(LAST_POSTED_TIME, value.timeMillis)
                putLong(LAST_POSTED_ELAPSED_NANOS, value.elapsedRealtimeNanos)
            }
        }

    /**
     * Drops every setting an older version wrote, and onboarding with them:
     * 4.0 starts over as if freshly installed, then onboarding asks for
     * location and alerts again. [legacy] is the file named "default" that
     * 2.x also wrote to. A fresh install only gets the version stamped.
     *
     * The 2.x push registration is left alone: it lives on a backend that can
     * no longer deliver to Android, and the token goes with the rest.
     *
     * Returns whether there was anything to drop.
     */
    fun resetOldSettings(legacy: SharedPreferences): Boolean {
        if (sp.getInt(SETTINGS_VERSION, 0) >= CURRENT_SETTINGS_VERSION) return false
        val upgraded = sp.all.isNotEmpty() || legacy.all.isNotEmpty()
        legacy.edit(commit = true) { clear() }
        sp.edit(commit = true) {
            clear()
            putInt(SETTINGS_VERSION, CURRENT_SETTINGS_VERSION)
        }
        return upgraded
    }
}
