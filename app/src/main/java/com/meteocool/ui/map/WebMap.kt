package com.meteocool.ui.map

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.core.content.getSystemService
import androidx.core.graphics.Insets
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.gson.Gson
import com.meteocool.BuildConfig
import com.meteocool.network.UserAgent
import com.meteocool.R
import com.meteocool.app.app
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.notifications.AlertMute
import com.meteocool.notifications.Registration
import com.meteocool.preferences.Prefs
import com.meteocool.preferences.SettingsActivity
import com.meteocool.preferences.SettingsPage
import com.meteocool.push.PushSupport
import com.meteocool.location.MeteocoolLocation
import com.meteocool.permissions.PermUtils
import com.meteocool.ui.ScreenOrientation
import com.meteocool.ui.map.MapViewModel.LocationButtonState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import kotlin.math.abs

/**
 * The map: a WebView showing meteocool/core's android.html, and what the
 * buttons over it do. [MapScreen] draws it all from [ui]; this holds the
 * page, and goes through its [activity]'s life with it, which calls [create],
 * [start], [resume], [pause], [stop] and [destroy].
 *
 * The page talks back through the `Android` JavaScript interface:
 * requestSettings() when it is ready, and postMessage() with the same
 * messages iOS receives on its scriptHandler, including `share:` from its
 * share buttons.
 */
class WebMap(private val activity: ComponentActivity, private val viewModel: MapViewModel) : MapActions {

    companion object {
        private const val WEB_CACHE_LIMIT_BYTES = 100L * 1024 * 1024

        /** What the logo runs; written for WebViews too old for `?.`. */
        private const val SHOW_RADAR_SCRIPT = """(() => {
  window.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape" }));
  const lm = window.lm;
  if (lm && lm.currentCap !== "radar" && lm.getCapability && lm.getCapability("radar")) lm.setTarget("radar", "map");
})();"""
        private val gson = Gson()

        /** The page's 3D map, the one map a phone lets turn. */
        private const val MAP_3D = "cells3d"

        private const val MAP_SHOWN = "mapShown:"

        /**
         * Tells the app which map the page shows (`mapShown:` and its name),
         * whenever it switches: the page has no message of its own for it. It
         * watches for `window.lm` and wraps its setTarget(), which every
         * switch goes through, the page's own and the apps'. A page without
         * it says nothing, and the phone stays upright.
         */
        private const val MAP_SHOWN_SCRIPT = """(() => {
  let current;
  const tell = (cap) => { try { if (cap) Android.postMessage("$MAP_SHOWN" + cap); } catch (e) {} };
  Object.defineProperty(window, "lm", {
    configurable: true,
    enumerable: true,
    get() { return current; },
    set(lm) {
      current = lm;
      if (!lm || typeof lm.setTarget !== "function" || lm.setTarget.mcWatched) return;
      const setTarget = lm.setTarget;
      lm.setTarget = function () {
        const result = setTarget.apply(this, arguments);
        tell(this.currentCap);
        return result;
      };
      lm.setTarget.mcWatched = true;
      tell(lm.currentCap);
    },
  });
})();"""
    }

    val ui = MapUiState()

    /** The page, under [MapScreen]'s buttons. The WebView in it can be replaced when its renderer crashes. */
    val container = FrameLayout(activity).apply { id = R.id.webContainer }

    private var webView: WebView? = null
    private var timersPaused = false
    @Volatile private var navigation = 0
    private var locationActivationPending = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recovery: MapRecovery? = null
    private var lastFix: MeteocoolLocation? = null
    private var pendingGeolocation: Pair<String, GeolocationPermissions.Callback>? = null
    private var pageScripts: ScriptHandler? = null
    private val flight = FlightMode(activity)

    /** Whether the page shows its 3D map, which turns with a phone where the rest stays upright. */
    private var showing3D = false

    /** Android 14's screenshot callback while the map is resumed; `Any` so older versions never load its class. */
    private var screenCaptureCallback: Any? = null

    private val locationPermissionLauncher =
        activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            if (grants.values.any { it }) {
                pressLocationButton()
            } else {
                viewModel.prefs.mapZoom = false
                ui.dialog = MapDialog.LOCATION_NEEDED
            }
        }

    private val geolocationPermissionLauncher =
        activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val (origin, callback) = pendingGeolocation ?: return@registerForActivityResult
            pendingGeolocation = null
            callback.invoke(origin, grants.values.any { it }, false)
        }

    private val locationSettingsLauncher =
        activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            // Location may have just been turned on; start over so updates flow.
            if (viewModel.buttonState.value != LocationButtonState.OFF) {
                viewModel.locationService.stop()
                viewModel.locationService.start()
            }
        }

    /** In the activity's onCreate, once the map is to be shown. */
    fun create() {
        passInsets()
        createWebView()
        recovery = MapRecovery(
            scope = activity.lifecycleScope,
            reload = { view ->
                viewModel.reloadMap()
                // The view the page died with, unless a shared link waits to be opened.
                if (view != null && viewModel.link.value == null) viewModel.openLink(view)
            },
            wentDown = { mapWentDown() },
            showStatus = { ui.loadFailing = it },
            isLoading = { (webView?.progress ?: 100) < 100 },
            isForeground = { activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) },
            probe = { answer -> evaluate(MapRecovery.PROBE_SCRIPT) { answer(it == "true") } },
            currentView = { answer ->
                evaluate(MapShare.SHARE_LINK_SCRIPT) { answer(MapShare.fromScriptResult(it, mapHosts())?.viewSearch) }
            },
        )
        activity.getSystemService<ConnectivityManager>()?.registerNetworkCallback(
            NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
            networkCallback,
        )

        viewModel.mapUrl.observe(activity) { loadMap(it) }
        viewModel.buttonState.observe(activity) { ui.location = it }
        viewModel.fixes.observe(activity) { onFix(it) }
        viewModel.webSettingsVersion.observe(activity) { injectSettings() }
        viewModel.link.observe(activity) { openPendingLink() }

        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.locationService.resolutions.collect { sender ->
                    locationSettingsLauncher.launch(IntentSenderRequest.Builder(sender).build())
                }
            }
        }
    }

    /**
     * The map fills the screen between the system bars, and the insets stop
     * here. A WebView that receives them reports them to the page as
     * env(safe-area-inset-*) even though it already sits inside this padding,
     * and the page would clear the bars a second time: the Live pill would sit
     * a status bar's height below the top, and the toolbar as far above the
     * bottom.
     *
     * In flight the map fills the whole screen, cutout included, and the
     * WebView gets the insets so the game can clear the cutout itself. They
     * are handed to it directly, and consumed ones outside flight: stopped
     * here, the WebView would keep the cutout of the last flight.
     */
    private fun passInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(container) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val padding = if (flight.active) Insets.NONE else bars
            container.setPadding(padding.left, padding.top, padding.right, padding.bottom)
            webView?.let { ViewCompat.dispatchApplyWindowInsets(it, if (flight.active) insets else WindowInsetsCompat.CONSUMED) }
            WindowInsetsCompat.CONSUMED
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun createWebView() {
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        val web = WebView(activity)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            setGeolocationEnabled(true)
            // The flight plan's storm loop is a muted video that plays by itself.
            mediaPlaybackRequiresUserGesture = false
            // A link the page opens beside itself reaches onCreateWindow rather than replacing the map.
            setSupportMultipleWindows(true)
            userAgentString = "$userAgentString ${UserAgent.value}"
        }
        web.webViewClient = MapWebViewClient()
        web.webChromeClient = MapChromeClient()
        web.addJavascriptInterface(Bridge(web), "Android")
        web.setOnTouchListener(MapGestureListener(web))
        container.addView(web, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        webView = web
        pageScripts = null
    }

    /**
     * The scripts that run before the page's own, for the origin of the page
     * being loaded only: what the app can do for it
     * (`window.nativeCapabilities`, so it shows its share buttons and asks
     * for landscape in flight) and the graphics watch. A WebView without
     * document-start scripts gets neither: no share buttons and no flight
     * mode, as with an app from before them, and a lost WebGL context is only
     * noticed when the app returns to the foreground.
     */
    private fun installPageScripts(web: WebView, url: String) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val page = url.toUri()
        val origin = "${page.scheme}://${page.host}" + if (page.port == -1) "" else ":${page.port}"
        pageScripts?.remove()
        pageScripts = WebViewCompat.addDocumentStartJavaScript(
            web, MapShare.CAPABILITIES_SCRIPT +
                ";window.nativeCapabilities.ar = ${MeteocoolEnvironment.current == MeteocoolEnvironment.STAGING};\n" +
                MapRecovery.GRAPHICS_WATCH + ";\n" + MAP_SHOWN_SCRIPT, setOf(origin),
        )
    }

    /** Loads the map page from scratch. MapRecovery calls it again until the page reports in. */
    private fun loadMap(url: String) {
        val web = webView ?: return
        navigation++
        viewModel.pageReady = false
        ui.pageControlsEnabled = false
        web.stopLoading()
        clearCovers()
        installPageScripts(web, url)
        web.loadUrl(url)
        recovery?.loadStarted()
    }

    /** The page stopped working. The native buttons stay usable while MapRecovery brings it back. */
    private fun mapWentDown() {
        viewModel.pageReady = false
        ui.pageControlsEnabled = false
        clearCovers()
    }

    /** The page called requestSettings(): its window functions exist now. */
    private fun onPageReady() {
        recovery?.loadSucceeded()
        viewModel.pageReady = true
        container.visibility = View.VISIBLE
        ui.pageControlsEnabled = true
        injectSettings()
        locationActivationPending = true
        activateLocationIfAuthorized()
        // Not clearCovers(): a deep-linked storm can open its sheet first.
        refreshControls()
        // After the location button, so the link wins over its centring.
        openPendingLink()
    }

    /**
     * Opens a shared link in the map without reloading it, once the page is
     * ready.
     *
     * The link says where to look, so it wins over the user's position, as it
     * does on the web (core's `linkPlacesView`): the next fix moves the dot
     * without centring on it, and following stops as if the map had been
     * dragged.
     */
    private fun openPendingLink() {
        val search = viewModel.link.value ?: return
        if (!viewModel.pageReady) return
        viewModel.linkOpened()
        evaluate(SharedLink.openScript(search))
        viewModel.autoFocusOnce = false
        viewModel.zoomOnce = false
        if (viewModel.buttonState.value == LocationButtonState.TRACKING) {
            viewModel.autoFocus = false
            setLocationButton(LocationButtonState.ACTIVE)
        }
    }

    private fun handleMessage(message: String) {
        if (message.startsWith("openAR:")) {
            if (!com.meteocool.weather.WeatherTools.ENABLED || MeteocoolEnvironment.current != MeteocoolEnvironment.STAGING) return
            val target = message.substringAfter(':')
            openAR(target.takeIf { com.meteocool.experimental.StormData.validTarget(it) })
            return
        }
        if (message.startsWith(MAP_SHOWN)) {
            val map = message.removePrefix(MAP_SHOWN)
            Timber.d("The page shows its %s map", map)
            showing3D = map == MAP_3D
            applyOrientation()
            return
        }
        if (message.startsWith(MapShare.MESSAGE_PREFIX)) {
            MapShare.parse(message.removePrefix(MapShare.MESSAGE_PREFIX), mapHosts())?.let { presentShare(it) }
            return
        }
        when (message) {
            "requestSettings" -> onPageReady()
            "layerSwitcherOpened" -> setCovered(Cover.LAYER_SWITCHER, true)
            "layerSwitcherClosed" -> setCovered(Cover.LAYER_SWITCHER, false)
            "detailSheetExpanded" -> setCovered(Cover.EXPANDED_SHEET, true)
            "detailSheetCollapsed" -> setCovered(Cover.EXPANDED_SHEET, false)
            "drawerOpened" -> setCovered(Cover.DRAWER, true)
            "drawerClosed" -> setCovered(Cover.DRAWER, false)
            "flightEntered" -> setCovered(Cover.FLIGHT, true)
            "flightLeft" -> setCovered(Cover.FLIGHT, false)
            "layerSwitcherNew" -> ui.layersNew = true
            "layerSwitcherNotNew" -> ui.layersNew = false
            "mapGraphicsLost" -> recovery?.failed(MapRecovery.Failure.GRAPHICS)
            "impactLight" -> webView?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            "impactMedium" -> webView?.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            "impactHeavy" -> webView?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            else -> Timber.d("Unknown message from the page: $message")
        }
    }

    private fun openAR(target: String? = null) {
        if (!com.meteocool.weather.WeatherTools.ENABLED || MeteocoolEnvironment.current != MeteocoolEnvironment.STAGING) return
        fun show(value: String?, point: String? = null) {
            if (!resumed || MeteocoolEnvironment.current != MeteocoolEnvironment.STAGING) return
            val intent = Intent(activity, com.meteocool.experimental.ARStormActivity::class.java)
                .putExtra(com.meteocool.experimental.ARStormActivity.EXTRA_TARGET,
                    value?.takeIf { com.meteocool.experimental.StormData.validTarget(it) })
            val coordinates = point?.split(',')?.takeIf { it.size == 2 }?.mapNotNull(String::toDoubleOrNull)
            if (coordinates?.size == 2 && coordinates[0] in -90.0..90.0 && coordinates[1] in -180.0..180.0) {
                intent.putExtra(com.meteocool.experimental.ARStormActivity.EXTRA_LATITUDE, coordinates[0])
                    .putExtra(com.meteocool.experimental.ARStormActivity.EXTRA_LONGITUDE, coordinates[1])
            }
            activity.startActivity(intent)
        }
        if (target != null || !viewModel.pageReady) { show(target); return }
        evaluate(MapShare.SHARE_LINK_SCRIPT) { result ->
            val uri = MapShare.fromScriptResult(result, mapHosts())?.url?.toUri()
            val selected = uri?.getQueryParameter("cell") ?: uri?.getQueryParameter("cloud")?.let { "meteoradar/volumes/$it.mcvx" }
            show(selected, uri?.getQueryParameter("point"))
        }
    }

    /** Mutes the alerts for a day, or unmutes them; the snackbar takes a mute back. */
    override fun toggleMute() {
        val prefs = viewModel.prefs
        val mute = if (AlertMute.active(prefs) == null) AlertMute.timed(1) else null
        AlertMute.save(prefs, mute)
        activity.app.registration.refreshRegistration()
        renderMute()
        container.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        muteNote?.cancel()
        if (mute == null) return
        muteNote = activity.lifecycleScope.launch {
            val answer = ui.snackbar.showSnackbar(
                mute.untilText(activity), activity.getString(R.string.mute_unmute), duration = SnackbarDuration.Short,
            )
            if (answer == SnackbarResult.ActionPerformed && AlertMute.active(prefs) != null) {
                // Not cancelled with the note it answers.
                muteNote = null
                toggleMute()
            }
        }
    }

    private var muteNote: Job? = null

    /** The mute button: only while alerts are on, a crossed-out bell while they are muted. */
    private fun renderMute() {
        val prefs = viewModel.prefs
        val mute = AlertMute.active(prefs)
        ui.mute = when {
            !PushSupport.available || !prefs.notification -> null
            else -> mute != null
        }
        // The bell comes back by itself when the mute runs out.
        muteExpiry?.cancel()
        muteExpiry = mute?.let {
            activity.lifecycleScope.launch {
                delay((it.until * 1000 - System.currentTimeMillis()).coerceAtLeast(0) + 1000)
                renderMute()
            }
        }
    }

    private var muteExpiry: Job? = null

    private val muteListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == Prefs.ALERT_MUTE || key == Prefs.NOTIFICATION) renderMute()
    }

    /**
     * What the page has drawn over the buttons' corner. The buttons stay
     * hidden while any of these is open, so closing the layer switcher over
     * an open drawer does not bring them back on top of it. drawerOpened
     * covers every sheet and panel; frontends older than it only send the
     * other two.
     *
     * FLIGHT is the page's flight game, from its page and plan to the flight
     * itself. It takes the whole screen in landscape ([FlightMode]), so it
     * lasts only as long as the page that started it: a new page or a dead
     * one clears it with the rest.
     */
    private enum class Cover { LAYER_SWITCHER, EXPANDED_SHEET, DRAWER, FLIGHT }

    private val covers = mutableSetOf<Cover>()

    private fun setCovered(cover: Cover, covered: Boolean) {
        if (covered) covers.add(cover) else covers.remove(cover)
        refreshControls()
    }

    /** A new page, or none: nothing it drew is open any more. */
    private fun clearCovers() {
        covers.clear()
        showing3D = false
        refreshControls()
        applyOrientation()
    }

    /** The controls in both top corners stay hidden while the page has something over them. */
    private fun refreshControls() {
        ui.controlsShown = covers.isEmpty()
        setFlying(Cover.FLIGHT in covers)
    }

    /** Turns the window for the flight game, or back, and lays the map out again for it. */
    private fun setFlying(flying: Boolean) {
        ui.flying = flying
        if (flight.active == flying) return
        if (flying) flight.enter() else flight.leave()
        applyOrientation()
        ViewCompat.requestApplyInsets(container)
    }

    /**
     * Upright on a phone, unless the page shows its 3D map; any way round on
     * a tablet ([ScreenOrientation]). The flight game holds landscape while
     * it is up, so this waits for it to end. A foldable opened or closed
     * does not restart the activity, which then calls this: phone or tablet
     * is decided again.
     */
    fun applyOrientation() {
        if (flight.active) return
        ScreenOrientation.apply(activity, turns = showing3D)
    }

    private fun evaluate(script: String, callback: ((String?) -> Unit)? = null) {
        webView?.evaluateJavascript(script) { callback?.invoke(it) }
    }

    private fun injectSettings() {
        if (!viewModel.pageReady) return
        evaluate("window.settings && window.settings.injectSettings(${gson.toJson(viewModel.webSettings())});")
    }

    /**
     * The buttons are hidden by the page's layerSwitcherOpened message, not
     * here: a frontend that never sends layerSwitcherClosed to Android would
     * otherwise leave them hidden for good.
     */
    override fun openLayers() {
        if (!viewModel.pageReady) return
        evaluate("window.openLayerswitcher && window.openLayerswitcher();")
    }

    private fun pauseWebView(web: WebView) {
        if (timersPaused) return
        web.onPause()
        web.pauseTimers()
        timersPaused = true
    }

    private fun resumeWebViewIfPaused(web: WebView? = webView) {
        if (!timersPaused) return
        web?.resumeTimers()
        web?.onResume()
        timersPaused = false
    }

    fun start() {
        viewModel.prefs.sp.registerOnSharedPreferenceChangeListener(muteListener)
        renderMute()
        resumeWebViewIfPaused()
        if (!PermUtils.isLocationPermissionGranted(activity) &&
            viewModel.buttonState.value != LocationButtonState.OFF
        ) {
            // Permission was revoked while the app was away.
            setLocationButton(LocationButtonState.OFF)
            viewModel.prefs.mapZoom = false
        }
        if (viewModel.pageReady) {
            evaluate("window.enterForeground && window.enterForeground();")
            if (viewModel.prefs.mapZoom && !viewModel.linkPlacedView) {
                viewModel.zoomOnce = true
                viewModel.autoFocusOnce = true
            }
        }
        if (viewModel.buttonState.value != LocationButtonState.OFF) viewModel.locationService.start()
    }

    fun resume() {
        flight.reapply()
        if (locationActivationPending) activateLocationIfAuthorized()
        recovery?.becameActive()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) watchScreenshots(true)
    }

    fun pause() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) watchScreenshots(false)
    }

    fun stop() {
        viewModel.prefs.sp.unregisterOnSharedPreferenceChangeListener(muteListener)
        muteExpiry?.cancel()
        recovery?.becameInactive()
        viewModel.linkPlacedView = false
        viewModel.locationService.stop()
        val web = webView
        if (web != null) {
            if (viewModel.pageReady) {
                web.evaluateJavascript("window.leaveForeground && window.leaveForeground();") {
                    if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && web === webView) {
                        pauseWebView(web)
                    }
                }
            } else {
                pauseWebView(web)
            }
        }
        trimWebCacheIfNeeded()
    }

    fun destroy() {
        navigation++
        // Nothing the page drew outlives its WebView, and the app never stays in landscape without it.
        covers.clear()
        flight.leave()
        showing3D = false
        applyOrientation()
        activity.getSystemService<ConnectivityManager>()?.unregisterNetworkCallback(networkCallback)
        recovery = null
        webView?.let {
            if (timersPaused) {
                it.resumeTimers()
                timersPaused = false
            }
            container.removeView(it)
            it.destroy()
        }
        webView = null
    }

    /** Back steps back through the page's own history first. Returns whether it did. */
    fun goBack(): Boolean {
        val web = webView ?: return false
        if (!web.canGoBack()) return false
        web.goBack()
        return true
    }

    /* ---- location ------------------------------------------------------ */

    private fun onFix(fix: MeteocoolLocation) {
        lastFix = fix
        sendFix(fix)
    }

    private fun sendFix(fix: MeteocoolLocation) {
        if (!viewModel.pageReady || viewModel.buttonState.value == LocationButtonState.OFF) return
        val focus = viewModel.autoFocus || viewModel.autoFocusOnce
        evaluate(
            "window.lm && window.lm.updateLocation(${fix.latitude}, ${fix.longitude}, " +
                "${fix.accuracy.coerceAtLeast(0f)}, ${viewModel.zoomOnce}, $focus);"
        )
        viewModel.zoomOnce = false
        viewModel.autoFocusOnce = false
    }

    override fun locate() {
        if (viewModel.buttonState.value == LocationButtonState.OFF &&
            !PermUtils.isLocationPermissionGranted(activity)
        ) {
            locationPermissionLauncher.launch(PermUtils.LOCATION_PERMISSIONS)
            return
        }
        pressLocationButton()
    }

    private fun pressLocationButton() {
        when (viewModel.buttonState.value) {
            LocationButtonState.OFF, null -> {
                viewModel.autoFocusOnce = true
                setLocationButton(LocationButtonState.ACTIVE)
                viewModel.locationService.start()
            }
            LocationButtonState.ACTIVE -> {
                viewModel.autoFocus = true
                viewModel.zoomOnce = true
                setLocationButton(LocationButtonState.TRACKING)
                lastFix?.let { sendFix(it) }
            }
            LocationButtonState.TRACKING -> {
                viewModel.autoFocus = false
                viewModel.autoFocusOnce = false
                viewModel.zoomOnce = false
                setLocationButton(LocationButtonState.OFF)
                viewModel.locationService.stop()
                if (viewModel.pageReady) evaluate("window.lm && window.lm.updateLocation(-1, -1, -1, false, false);")
            }
        }
    }

    /** Turns the location button on once the page is up, if permission is already there. */
    private fun activateLocationIfAuthorized() {
        if (!viewModel.pageReady || !viewModel.prefs.onboardingDone ||
            !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        locationActivationPending = false
        if (viewModel.buttonState.value != LocationButtonState.OFF) {
            viewModel.locationService.start()
            centreNewPage()
            return
        }
        if (!PermUtils.isLocationPermissionGranted(activity)) return
        if (viewModel.prefs.mapZoom) viewModel.zoomOnce = true
        pressLocationButton()
        if (viewModel.linkPlacedView) {
            viewModel.autoFocusOnce = false
            viewModel.zoomOnce = false
        }
    }

    /**
     * The location button was on before this page: the service worker reloaded
     * it, or the app did. The fix that centred the map went to the page before,
     * and this one starts at its default view, so it is centred once more.
     * Not where a link placed the view, nor on the flight's page, which looks
     * where the flight is.
     */
    private fun centreNewPage() {
        if (viewModel.linkPlacedView || MeteocoolEnvironment.isFlightPage(webView?.url)) return
        viewModel.autoFocusOnce = true
        if (viewModel.prefs.mapZoom || viewModel.buttonState.value == LocationButtonState.TRACKING) viewModel.zoomOnce = true
        // The updates may have been running all along, and the next one can take a while. An old fix waits for it.
        lastFix?.takeIf { Registration.isFresh(it, SystemClock.elapsedRealtimeNanos()) }?.let { sendFix(it) }
    }

    /** Dragging the map while tracking stops the following, without re-centring. */
    private fun onMapGesture() {
        if (viewModel.buttonState.value != LocationButtonState.TRACKING) return
        viewModel.autoFocus = false
        viewModel.autoFocusOnce = false
        viewModel.zoomOnce = false
        setLocationButton(LocationButtonState.ACTIVE)
    }

    private fun setLocationButton(state: LocationButtonState) {
        viewModel.setButtonState(state)
    }

    /* ---- the app's other screens ---------------------------------------- */

    override fun openSettings() = activity.startActivity(SettingsActivity.intent(activity))

    override fun openDataLicences() = activity.startActivity(SettingsActivity.intent(activity, SettingsPage.DATA_SOURCES))

    /** The way out of either of the [MapDialog]s. */
    override fun openAppSettings() = activity.startActivity(PermUtils.appSettingsIntent(activity))

    /* ---- the logo ------------------------------------------------------ */

    /**
     * Leaves whatever the page shows for the radar map, as the iOS app's logo
     * does: closes the panels on top (a storm's panel, the point menu) through
     * their own Escape handling, and switches from any other map (3D,
     * lightning) to the radar, as picking it in the layer switcher does. A
     * page that is down is retried at once instead, and one that has
     * navigated away is replaced by the map.
     */
    override fun showRadar() {
        if (webView?.url?.toUri()?.let(::isMapOrigin) == false) {
            viewModel.reloadMap()
            return
        }
        if (!viewModel.pageReady) {
            recovery?.hurry(restoringView = false)
            return
        }
        evaluate(SHOW_RADAR_SCRIPT)
    }

    /* ---- sharing ------------------------------------------------------- */

    /** The share button: a link to what is on screen, whichever map it is and whatever frame it is on. */
    override fun share() {
        if (!viewModel.pageReady) return
        evaluate(MapShare.SHARE_LINK_SCRIPT) { result ->
            MapShare.fromScriptResult(result, mapHosts())?.let { presentShare(it) }
        }
    }

    /**
     * The system share sheet for a link to the map, from one of the page's
     * share buttons, the share button or a screenshot (`screenshotTaken`).
     */
    private fun presentShare(share: MapShare) {
        if (!resumed) return
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, share.url)
            .putExtra(Intent.EXTRA_TITLE, share.title)
            .putExtra(Intent.EXTRA_SUBJECT, share.title)
        try {
            activity.startActivity(Intent.createChooser(send, null))
        } catch (e: ActivityNotFoundException) {
            Timber.w("No share sheet")
        }
    }

    /**
     * Android 14 and later only: its screenshot callback needs no access to the
     * reader's images. Older versions would need a MediaStore observer, which does.
     */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun watchScreenshots(watch: Boolean) {
        (screenCaptureCallback as? Activity.ScreenCaptureCallback)?.let { activity.unregisterScreenCaptureCallback(it) }
        screenCaptureCallback = null
        if (!watch) return
        val callback = Activity.ScreenCaptureCallback { screenshotTaken() }
        activity.registerScreenCaptureCallback(activity.mainExecutor, callback)
        screenCaptureCallback = callback
    }

    /**
     * The reader just took a screenshot of the map: most likely to send it
     * to someone. Offer the share sheet with a link to the same view, so
     * whoever gets the picture can open the map where it was. The system's
     * screenshot preview already shares the picture itself.
     *
     * Only over the map, and only once the page can say what it shows: a
     * page from before sharing has no `window.shareLink`. Not in flight,
     * where the share sheet would land in the middle of the game.
     */
    private fun screenshotTaken() {
        if (!viewModel.pageReady || !resumed || ui.dialog != null || flight.active) return
        evaluate(MapShare.SHARE_LINK_SCRIPT) { result ->
            MapShare.fromScriptResult(result, mapHosts())?.let { presentShare(it) }
        }
    }

    /**
     * The map's screen is in front. Other screens, Settings among them, pause
     * it. Window focus cannot tell: the screenshot preview takes it as the
     * screenshot is taken.
     */
    private val resumed get() = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)

    /** The hosts a link from the page may be on: the map's own, and the one its links name. */
    private fun mapHosts(): Set<String> =
        MeteocoolEnvironment.testMapOverride?.toUri()?.let { setOfNotNull(it.host) }
            ?: MeteocoolEnvironment.current.run { setOf(webHostName, linkHostName) }

    /* ---- web cache ----------------------------------------------------- */

    /** WebView's HTTP cache has no size limit of its own; drop it past 100 MB. Local storage stays. */
    private fun trimWebCacheIfNeeded() {
        val context = activity.applicationContext
        activity.lifecycleScope.launch {
            val size = withContext(Dispatchers.IO) {
                listOf("WebView", "org.chromium.android_webview")
                    .map { File(context.cacheDir, it) }
                    .sumOf { dir -> dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() } }
            }
            if (size > WEB_CACHE_LIMIT_BYTES) {
                Timber.i("Web cache is ${size / (1024 * 1024)} MB, clearing it")
                webView?.clearCache(true)
            }
        }
    }

    /* ---- WebView plumbing --------------------------------------------- */

    /** A link away from the map, in whatever app takes it: the browser, mostly. */
    private fun openOutside(uri: Uri) {
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: ActivityNotFoundException) {
            Timber.w("No app for ${uri.scheme}")
        }
    }

    private fun isMapOrigin(uri: Uri?): Boolean {
        if (uri == null) return false
        MeteocoolEnvironment.testMapOverride?.toUri()?.let { test ->
            return uri.scheme == test.scheme && uri.host == test.host && uri.port == test.port
        }
        return uri.scheme == "https" && uri.host == MeteocoolEnvironment.current.webHostName
    }

    /** A network came up, on a background thread. */
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            mainHandler.post { recovery?.networkAvailable() }
        }
    }

    /** JavaScript calls arrive on a background thread, from whatever page is loaded. */
    private inner class Bridge(private val source: WebView) {
        @JavascriptInterface
        fun requestSettings() = onMain("requestSettings")

        @JavascriptInterface
        fun postMessage(message: String) = onMain(message)

        private fun onMain(message: String) {
            val requested = navigation
            mainHandler.post {
                if (source !== webView || requested != navigation || !isMapOrigin(source.url?.toUri())) return@post
                if (message == "requestSettings") {
                    // An old document can call while a replacement navigation is starting.
                    source.evaluateJavascript(MapRecovery.PROBE_SCRIPT) { ready ->
                        if (ready == "true" && source === webView && requested == navigation) handleMessage(message)
                    }
                } else handleMessage(message)
            }
        }
    }

    private inner class MapWebViewClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (isMapOrigin(request.url)) return false
            openOutside(request.url)
            return true
        }

        /**
         * Every new page, including the ones the page starts itself: the
         * service worker reloads it when a new frontend is deployed, and a
         * drawer open on the old page never says it closed.
         */
        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            if (view != webView) return
            navigation++
            viewModel.pageReady = false
            ui.pageControlsEnabled = false
            clearCovers()
            // The new page says again whether it has something new.
            ui.layersNew = false
            // Every new page has to report in, including one it loads itself.
            recovery?.loadStarted()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            // A page that reported in runs, whatever happened to the rest of its load.
            if (view != webView || !request.isForMainFrame || viewModel.pageReady) return
            Timber.w("Map failed to load: ${error.errorCode}")
            // WebView's own error page would show until the retry works.
            container.visibility = View.INVISIBLE
            recovery?.failed(MapRecovery.Failure.NAVIGATION)
        }

        // Only Android 8 and later call this.
        @RequiresApi(Build.VERSION_CODES.O)
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Timber.w("WebView renderer gone, crashed: ${detail.didCrash()}")
            if (view == webView) {
                if (timersPaused) {
                    view.resumeTimers()
                    timersPaused = false
                }
                container.removeView(view)
                view.destroy()
                webView = null
                createWebView()
                recovery?.failed(MapRecovery.Failure.CRASH)
            }
            return true
        }
    }

    private inner class MapChromeClient : WebChromeClient() {
        /**
         * A link the page opens beside itself (`target="_blank"`: the
         * flight's licences and the sources they link to) opens in the
         * browser, and the page stays as it is. Without this the WebView
         * would load it in place of the map, the flight and all. WebView only
         * says where the link goes to a window it is given, so it gets one
         * that hands the address on and is thrown away. Nothing the page
         * opens without a tap is opened.
         */
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (!isUserGesture) return false
            val opener = WebView(view.context)
            opener.webViewClient = object : WebViewClient() {
                private var opened = false

                private fun open(window: WebView, uri: Uri) {
                    if (opened) return
                    opened = true
                    openOutside(uri)
                    window.post { window.destroy() }
                }

                override fun shouldOverrideUrlLoading(window: WebView, request: WebResourceRequest): Boolean {
                    open(window, request.url)
                    return true
                }

                // Where a WebView loads a new window's first address without asking.
                override fun onPageStarted(window: WebView, url: String?, favicon: Bitmap?) {
                    window.stopLoading()
                    url?.toUri()?.takeIf { it.scheme == "http" || it.scheme == "https" }?.let { open(window, it) }
                }
            }
            (resultMsg.obj as WebView.WebViewTransport).webView = opener
            resultMsg.sendToTarget()
            return true
        }

        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
            if (BuildConfig.DEBUG) Timber.tag("WebConsole").d("${message.messageLevel()}: ${message.message()}")
            return BuildConfig.DEBUG
        }

        /**
         * The page's own navigator.geolocation. Answered from the app's
         * permission; WebView never asks the user itself.
         */
        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            if (!isMapOrigin(origin.toUri())) {
                callback.invoke(origin, false, false)
                return
            }
            if (PermUtils.isLocationPermissionGranted(activity)) {
                callback.invoke(origin, true, false)
            } else {
                pendingGeolocation = origin to callback
                geolocationPermissionLauncher.launch(PermUtils.LOCATION_PERMISSIONS)
            }
        }
    }

    /** Recognise map gestures and add Android's one-finger quick scale to the web map. */
    private inner class MapGestureListener(web: WebView) : View.OnTouchListener {
        private val quickScale = MapQuickScale(web) {
            web === webView && viewModel.pageReady && isMapOrigin(web.url?.toUri()) &&
                covers.isEmpty() && ui.dialog == null
        }
        private val slop = ViewConfiguration.get(activity).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var reported = false

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    reported = false
                }
                MotionEvent.ACTION_POINTER_DOWN -> report()
                MotionEvent.ACTION_MOVE ->
                    if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) report()
            }
            return quickScale.onTouch(event)
        }

        private fun report() {
            if (reported) return
            reported = true
            onMapGesture()
        }
    }
}
