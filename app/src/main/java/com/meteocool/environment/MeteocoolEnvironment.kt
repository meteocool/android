package com.meteocool.environment

import com.meteocool.BuildConfig
import com.meteocool.preferences.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The deployment the app talks to. The web map and the native API must come
 * from the same one: each frontend build speaks one backend's contract, and a
 * registration posted to the wrong cluster never produces a notification.
 *
 * `app.meteocool.com` belongs to no environment of its own. It is a custom
 * domain of one of core's Workers, which forwards the app's API calls to its
 * own backend, so moving production is a change in core, not an app release.
 */
enum class MeteocoolEnvironment(
    val key: String,
    val webHost: String,
    val apiBase: String,
    /**
     * The API the map page itself reads (core's `urls.ts`). app.meteocool.com forwards only what the apps
     * call (core's worker/api.ts), so a read that only the page made so far, such as `/v3/archive`, goes
     * here, to the backend the page of this environment talks to.
     */
    val pageApiBase: String,
) {
    /** "Production" under Mode in Settings, the default. */
    APP("app", "https://app.meteocool.com", "https://app.meteocool.com/", "https://api.meteocool.com/"),

    /** "Experimental Features": ng's v4 in the staging namespace, and core's staging build. */
    STAGING("staging", "https://next.meteocool.com", "https://api-next.meteocool.com/", "https://api-next.meteocool.com/");

    /** The page the map view loads. The frontend reads `version` to decide which native calls it may make. */
    val mapUrl: String
        get() = "$webHost/android.html?version=${BuildConfig.VERSION_NAME}"

    /**
     * The map page in meteoair mode, opened at a flight's link: [query] is the
     * link's own (SharedLink.flight), which core reads to take off at once.
     */
    fun flightUrl(query: String): String = mapUrl + (if (query.isEmpty()) "" else "&$query") + "#meteoair"

    /** The host name alone, for matching the page's origin. */
    val webHostName: String
        get() = webHost.removePrefix("https://")

    companion object {
        private val selected = MutableStateFlow(APP)

        /**
         * "Demo", a third mode until its deployment was retired: the key it was
         * stored under and the API it registered with, for [retireDemo].
         */
        private const val RETIRED_DEMO_KEY = "demo"
        private const val RETIRED_DEMO_API = "https://api-demo.meteocool.com/"

        /** Map links shared from demo still open; the host only redirects now. */
        private const val RETIRED_DEMO_WEB_HOST = "demo.meteocool.com"

        /**
         * The deployment chosen under Mode. Only [select] changes it, and
         * everything that depends on it follows [changes], so the web map and
         * the native API never end up on different deployments.
         */
        val current: MeteocoolEnvironment get() = selected.value

        /**
         * [current], for following it: the map reloads, and the push
         * registration moves to the new API (removed from the old one first).
         */
        val changes: StateFlow<MeteocoolEnvironment> = selected

        /** Debug builds only: a local API recorder the UI tests point the app at. */
        @Volatile
        var testApiOverride: String? = null

        /** Debug builds only: a local frontend build to load instead of the environment's. */
        @Volatile
        var testMapOverride: String? = null

        /** The page the map view loads. */
        val currentMapUrl: String
            get() = testMapOverride ?: current.mapUrl

        /** The API native requests go to. */
        val currentApiBase: String
            get() = testApiOverride ?: current.apiBase

        /** The API the map page reads, for what app.meteocool.com does not forward. */
        val currentPageApiBase: String
            get() = testApiOverride ?: current.pageApiBase

        fun init(prefs: Prefs) {
            retireDemo(prefs)
            selected.value = stored(prefs)
        }

        /**
         * Moves whoever was on demo to production. A registration on demo's
         * API is forgotten rather than removed there: nothing answers any
         * more, and one still to be removed keeps the app from registering
         * anywhere else. Also when the mode was switched before, because
         * removing it may have failed ever since.
         */
        private fun retireDemo(prefs: Prefs) {
            if (prefs.environment == RETIRED_DEMO_KEY) prefs.environment = APP.key
            if (prefs.registrationOrigin == RETIRED_DEMO_API) prefs.registrationOrigin = null
        }

        /** Switches the whole app to [environment], without a restart. */
        fun select(environment: MeteocoolEnvironment, prefs: Prefs) {
            if (environment == current) return
            prefs.environment = environment.key
            selected.value = environment
        }

        /** The stored deployment; production until one is picked under Mode. */
        fun stored(prefs: Prefs): MeteocoolEnvironment =
            entries.firstOrNull { it.key == prefs.environment } ?: APP

        /** Whether [host] is one that map links are shared on, now or earlier. */
        fun isMapHost(host: String): Boolean =
            host == RETIRED_DEMO_WEB_HOST || entries.any { it.webHostName == host }

        /**
         * The API a stored registration origin belongs to, or null if it is
         * not one this app knows. Staging's API used to live on
         * staging.meteocool.com.
         */
        fun apiBaseFor(storedOrigin: String): String? {
            if (storedOrigin == "https://staging.meteocool.com/") return STAGING.apiBase
            return entries.firstOrNull { it.apiBase == storedOrigin }?.apiBase
        }
    }
}
