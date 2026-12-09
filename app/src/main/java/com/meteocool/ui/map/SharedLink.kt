package com.meteocool.ui.map

import com.google.gson.Gson
import com.meteocool.environment.MeteocoolEnvironment
import java.net.URI
import java.net.URISyntaxException
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * Shared map links, made by core's lib/shareLink.ts: the site's root on one of
 * the map's hosts, with what was on screen in the query. App Links bring them
 * here instead of the browser (the intent filter in AndroidManifest.xml).
 */
object SharedLink {

    private val gson = Gson()
    private val frameTime = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmm'Z'", Locale.ROOT)
    private val frameParameter = Regex("""[?&]t=([^&#]*)""")

    /**
     * The search a link opens in the map, as `?…`, or null for a URL that is
     * not a shared map link: another host, another page (android.html), or the
     * bare root, which is the website rather than a place on the map.
     */
    fun search(link: String?): String? {
        val uri = try {
            URI(link ?: return null)
        } catch (e: URISyntaxException) {
            return null
        }
        if (uri.port != -1 || uri.rawUserInfo != null) return null
        if (uri.scheme == "meteocool") {
            if (uri.host != "map" || (!uri.rawPath.isNullOrEmpty() && uri.rawPath != "/")) return null
            return uri.rawQuery?.takeIf { it.isNotEmpty() }?.let { "?$it" }
        }
        if (uri.scheme != "https") return null
        val host = uri.host?.lowercase() ?: return null
        if (!MeteocoolEnvironment.isMapHost(host)) return null
        if (!uri.rawPath.isNullOrEmpty() && uri.rawPath != "/") return null
        val query = uri.rawQuery?.takeIf { it.isNotEmpty() } ?: return null
        return "?$query"
    }

    /**
     * The radar frame a map link's `t=` names (core's lib/deepLink.ts: UTC, `20261006T1234Z`), in unix
     * seconds, or null for a link without one or with one that is not a time.
     */
    fun frame(search: String): Long? {
        val value = frameParameter.find(search)?.groupValues?.get(1) ?: return null
        return try {
            LocalDateTime.parse(value, frameTime).toEpochSecond(ZoneOffset.UTC)
        } catch (e: DateTimeParseException) {
            null
        }
    }

    /**
     * The query of a flight's link (core's lib/studio/flightLink.ts), or null
     * for a URL that is not one: meteoair.html on one of the map's hosts, with
     * the flight's start in the query, or "" for the flight's page alone. The
     * map opens it in its meteoair mode, as the iOS app's MapLink.flight.
     */
    fun flight(link: String?): String? {
        val uri = try {
            URI(link ?: return null)
        } catch (e: URISyntaxException) {
            return null
        }
        if (uri.scheme != "https" || uri.port != -1 || uri.rawUserInfo != null) return null
        val host = uri.host?.lowercase() ?: return null
        if (!MeteocoolEnvironment.isMapHost(host)) return null
        if (uri.rawPath?.lowercase() !in setOf("/meteoair.html", "/meteoair")) return null
        return uri.rawQuery ?: ""
    }

    /**
     * JavaScript that opens [search] in the map without reloading it, as the
     * iOS app's MapLink.openScript: through `window.openLink` where core has
     * it, and otherwise the way the back button does, which core's urlState
     * already follows. The address it leaves keeps the page's toolbar setting ([MapPage]):
     * `toolbar=no` as the page was loaded with it, unless [detailsMode] has the page's player.
     */
    fun openScript(search: String, detailsMode: Boolean = false): String = """
        (function (search) {
          if (typeof window.openLink === "function") { window.openLink(search); return; }
          window.history.pushState(window.history.state, "", search);
          window.dispatchEvent(new PopStateEvent("popstate", { state: window.history.state }));
        })(${gson.toJson(MapPage.forMode(search, detailsMode))});
    """.trimIndent()
}
