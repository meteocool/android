package com.meteocool.ui.map

/**
 * What the app asks of the map page's address.
 *
 * The page draws its own bottom player and toolbar, and the app has a native
 * forecast sheet in their place. `toolbar=no` is how the page is told to draw
 * neither. The page reads it from its address once, when it loads, so it has
 * to be in the address that is loaded: set afterwards, the player would only
 * stay hidden until it was opened.
 *
 * In details mode ([com.meteocool.preferences.Prefs.mapDetailsMode]) the page
 * keeps its own player and toolbar, so the address has no `toolbar=no` and
 * nothing puts it back.
 */
object MapPage {

    private const val SETTING = "toolbar"

    /** The address the map page is loaded with: [url] as the mode wants it, with the page's toolbar off unless [detailsMode]. */
    fun forMode(url: String, detailsMode: Boolean): String = if (detailsMode) url else withoutToolbar(url)

    /**
     * [url] with `toolbar=no` put back, or null when it has it, or when the page is to have its toolbar
     * ([detailsMode]). The page can lose it on its own: it rewrites its address as the view moves, and its
     * service worker reloads that address when a new frontend is deployed, which would load the page with
     * its own player and toolbar over the app's.
     */
    fun restoringToolbarOff(url: String, detailsMode: Boolean = false): String? {
        if (detailsMode) return null
        val base = url.substringBefore('#')
        val query = if ('?' in base) base.substringAfter('?') else ""
        return if (query.split('&').contains("$SETTING=no")) null else withoutToolbar(url)
    }

    /**
     * [url] with `toolbar=no` in its query, before any fragment and in place
     * of any other `toolbar`. Works on a bare search (`?a=b`) as well, which
     * is what the app pushes into a loaded page, so the address the page
     * shows never says otherwise.
     */
    fun withoutToolbar(url: String): String {
        val fragmentAt = url.indexOf('#').takeIf { it >= 0 } ?: url.length
        val fragment = url.substring(fragmentAt)
        val base = url.substring(0, fragmentAt)
        val queryAt = base.indexOf('?')
        if (queryAt < 0) return "$base?$SETTING=no$fragment"
        val kept = base.substring(queryAt + 1).split('&').filter { it.isNotEmpty() && it.substringBefore('=') != SETTING }
        return base.substring(0, queryAt) + "?" + (kept + "$SETTING=no").joinToString("&") + fragment
    }
}
