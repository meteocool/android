package com.meteocool.ui.map

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import androidx.appcompat.widget.PopupMenu
import android.webkit.ConsoleMessage
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.getSystemService
import androidx.core.graphics.Insets
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.CompositeDateValidator
import com.google.android.material.datepicker.DateValidatorPointBackward
import com.google.android.material.datepicker.DateValidatorPointForward
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import com.google.android.material.snackbar.Snackbar
import com.google.gson.Gson
import com.meteocool.BuildConfig
import com.meteocool.network.ApiClient
import com.meteocool.network.UserAgent
import com.meteocool.R
import com.meteocool.databinding.FragmentMapBinding
import com.meteocool.app.app
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.notifications.AlertMute
import com.meteocool.preferences.Prefs
import com.meteocool.push.PushSupport
import com.meteocool.location.MeteocoolLocation
import com.meteocool.permissions.PermUtils
import com.meteocool.ui.MeteocoolActivity
import com.meteocool.ui.ScreenOrientation
import com.meteocool.ui.map.MapViewModel.LocationButtonState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.abs

/**
 * The map: a WebView showing meteocool/core's android.html behind the system
 * bars, with native controls floating on top: a radar-age chip, one toolbar
 * (layers and mute), the locate button, the data licences button and the
 * [ForecastSheet] with the forecast and the player. The page's own toolbar
 * and player are off (`toolbar=no`, see [MapPage]); these replace them.
 *
 * The tab bar's reselect leads back to the radar ([reselected]).
 *
 * The page talks back through the `Android` JavaScript interface:
 * requestSettings() when it is ready, and postMessage() with the same
 * messages iOS receives on its scriptHandler, including `share:` from its
 * share buttons.
 */
class WebFragment : Fragment() {

    companion object {
        private const val WEB_CACHE_LIMIT_BYTES = 100L * 1024 * 1024

        /** What reselecting the map tab runs; written for WebViews too old for `?.`. */
        private const val SHOW_RADAR_SCRIPT = """(() => {
  window.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape" }));
  const lm = window.lm;
  if (lm && lm.currentCap !== "radar" && lm.getCapability && lm.getCapability("radar")) lm.setTarget("radar", "map");
})();"""
        private val gson = Gson()

        /** The layers menu's overlay switches, apart from the layer switcher above them. */
        private const val OVERLAY_GROUP = 1

        /** The radar product submenu's choices, one group per kind of picture, checked as radio buttons. */
        private const val PRODUCT_GROUP_BASE = 10

        /** The stations' value submenu's choices, checked as radio buttons. */
        private const val STATION_GROUP = 2

        /** The page's newest observation changes every five minutes; half a minute keeps the chip honest cheaply. */
        private const val RADAR_POLL_MILLIS = 30_000L
        private const val CHIP_TICK_MILLIS = 60_000L
        private const val FORECAST_TICK_MILLIS = 60_000L
        private const val ARCHIVE_POLL_MILLIS = 1_000L

        /** How long the page may take to follow the sheet into or out of a window before its own window counts. */
        private const val ARCHIVE_SETTLE_MILLIS = 3_000L

        /** How long the app keeps trying to put the page on its newest frame after leaving a window. */
        private const val ARCHIVE_RESET_MILLIS = 30_000L

        /** How long after leaving a window core may still move the map back onto it. */
        private const val ARCHIVE_RESET_SETTLE_MILLIS = 5_000L

        private const val MAP_SHOWN = "mapShown:"
        private const val ARCHIVE_DAY_PICKER = "archiveDay"
        private const val ARCHIVE_TIME_PICKER = "archiveTime"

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

    private var _binding: FragmentMapBinding? = null
    private val binding get() = _binding!!

    private val viewModel: MapViewModel by activityViewModels()

    private var webView: WebView? = null
    private var timersPaused = false

    /** Between [onStart] and [onStop], the fragment is started. */
    private var started = false

    /**
     * Whether the map is on screen: started and not hidden behind another tab. The activity keeps the
     * map STARTED rather than RESUMED while it is hidden, so this is what stops location, playback and
     * the page, which a hidden tab has no business running.
     */
    private var foreground = false
    @Volatile private var navigation = 0
    private var locationActivationPending = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recovery: MapRecovery? = null
    private var lastFix: MeteocoolLocation? = null
    private var pendingGeolocation: Pair<String, GeolocationPermissions.Callback>? = null
    private var pageScripts: ScriptHandler? = null
    private var locationAlert: Dialog? = null
    private var flight: FlightMode? = null
    private var sheet: ForecastSheet? = null
    private var radarChip: RadarChip? = null
    private val repeatedTaps = TapRun()

    /** The status bar and cutout at the page's top and sides, in pixels, as last laid out; null before the first. */
    private var pageInsets: Insets? = null

    /** The newest radar observation the page has, unix seconds, or null until it has said. */
    private var newestObservation: Long? = null

    /** The frame the player or the scrubber shows, or null while the map follows the newest observation. */
    private var shownFrame: Long? = null

    /**
     * The frame a link opened the map on, which the chip shows as the past while the player has none of
     * its own: until the player takes over the map, or a new page loads.
     */
    private var linkFrame: Long? = null

    /** The past window the page is open in from the sheet's archive button, or null while the map is live. */
    private var archive: RadarArchive.Window? = null

    /** When the sheet last moved the page's window: the page follows a moment later, and is not followed back meanwhile. */
    private var archiveMovedAt = 0L

    /**
     * The end of the window the page still has to be brought out of onto its newest frame, and since when: core's
     * Back out of a window can leave the map on the window's last frame (see [RadarArchive.resetScript]).
     */
    private var archiveResetAfter: Long? = null
    private var archiveResetSince = 0L

    /** Whether the page shows its 3D map, which turns with a phone where the rest stays upright. */
    private var showing3D = false

    /** The last flat map the page showed, where the way back from its 3D map leads ([Map3D]). */
    private var flatMap: String? = null

    /** Android 14's screenshot callback while the map is resumed; `Any` so older versions never load its class. */
    private var screenCaptureCallback: Any? = null

    private val locationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            if (grants.values.any { it }) {
                pressLocationButton()
            } else {
                viewModel.prefs.mapZoom = false
                showLocationPermissionAlert()
            }
        }

    private val geolocationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val (origin, callback) = pendingGeolocation ?: return@registerForActivityResult
            pendingGeolocation = null
            callback.invoke(origin, grants.values.any { it }, false)
        }

    private val locationSettingsLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            // Location may have just been turned on; start over so updates flow.
            if (viewModel.buttonState.value != LocationButtonState.OFF) {
                viewModel.locationService.stop()
                viewModel.locationService.start()
            }
        }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentMapBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        flight = FlightMode(requireActivity())
        val texts = MapTexts(requireContext())
        radarChip = RadarChip(binding.radarChip, binding.radarChipDot, binding.radarChipText, texts)
        sheet = ForecastSheet(binding.sheet, viewModel.prefs, texts, sheetHost)
            .also { it.setLegend(legendProduct, legendUnit) }
        newestObservation = null
        shownFrame = null
        linkFrame = null
        archive = null
        applyInsets()

        binding.layers.setOnClickListener { openLayersMenu() }
        binding.locateMe.setOnClickListener { onLocationButtonTapped() }
        binding.muteAlerts.setOnClickListener { toggleMute() }
        binding.info.setOnClickListener { (activity as? MeteocoolActivity)?.openDataLicences() }
        binding.backFrom3d.setOnClickListener { leave3D() }
        binding.mapRoot.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> moveWithSheet() }

        createWebView()
        recovery = MapRecovery(
            scope = viewLifecycleOwner.lifecycleScope,
            reload = { view ->
                viewModel.reloadMap()
                // The view the page died with, unless a shared link waits to be opened.
                if (view != null && viewModel.link.value == null) viewModel.openLink(view)
            },
            wentDown = { mapWentDown() },
            showStatus = { _binding?.loadStatus?.isVisible = it },
            isLoading = { (webView?.progress ?: 100) < 100 },
            isForeground = { foreground },
            probe = { answer -> evaluate(MapRecovery.PROBE_SCRIPT) { answer(it == "true") } },
            currentView = { answer ->
                evaluate(MapShare.SHARE_LINK_SCRIPT) { answer(MapShare.fromScriptResult(it, mapHost())?.viewSearch) }
            },
        )
        requireContext().getSystemService<ConnectivityManager>()?.registerNetworkCallback(
            NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
            networkCallback,
        )

        viewModel.mapUrl.observe(viewLifecycleOwner) { loadMap(it) }
        viewModel.buttonState.observe(viewLifecycleOwner) { renderLocationButton(it) }
        viewModel.fixes.observe(viewLifecycleOwner) { onFix(it) }
        viewModel.webSettingsVersion.observe(viewLifecycleOwner) {
            injectSettings()
            sheet?.refreshPalette()
        }
        viewModel.link.observe(viewLifecycleOwner) { openPendingLink() }
        viewModel.forecast.observe(viewLifecycleOwner) { showForecast() }
        viewModel.place.observe(viewLifecycleOwner) { showForecast() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.locationService.resolutions.collect { sender ->
                    locationSettingsLauncher.launch(IntentSenderRequest.Builder(sender).build())
                }
            }
        }
        // Three clocks while the map is on screen (resumed: not while another tab covers it), each on its own pace.
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch {
                    while (true) {
                        pollRadar()
                        delay(RADAR_POLL_MILLIS)
                    }
                }
                launch {
                    // The age counts minutes, so a tick a minute is all it needs.
                    while (true) {
                        renderChip()
                        delay(CHIP_TICK_MILLIS)
                    }
                }
                launch {
                    // The page opens and leaves windows on its own too (its archive pill's ×, Back, a link).
                    while (true) {
                        followPageArchive()
                        delay(ARCHIVE_POLL_MILLIS)
                    }
                }
                launch {
                    // A new frame comes every five minutes; the fix may not move to ask for it.
                    while (true) {
                        delay(FORECAST_TICK_MILLIS)
                        lastFix?.let(viewModel::refreshForecast)
                        showForecast()
                    }
                }
            }
        }
    }

    /** Asks the page for its newest observation, which is what the chip and the player's frames start from. */
    private fun pollRadar() {
        if (!viewModel.pageReady) return
        evaluate(RadarClock.OBSERVATION_SCRIPT) { result ->
            newestObservation = RadarClock.parseObservation(result)
            sheet?.setNewestObservation(newestObservation)
            renderChip()
        }
    }

    private fun renderChip() {
        val chip = _binding?.radarChip ?: return
        val past = shownFrame.takeIf { archive != null }
        if (past != null) radarChip?.renderArchive(past) else radarChip?.render(newestObservation, shownFrame, System.currentTimeMillis() / 1000)
        chip.isVisible = newestObservation != null && covers.isEmpty() && !showing3D
    }

    private fun showForecast() {
        sheet?.show(viewModel.forecast.value ?: ForecastState.NoLocation, viewModel.place.value, System.currentTimeMillis() / 1000)
    }

    /** What the sheet asks of the map and of the app. */
    private val sheetHost = object : ForecastSheet.Host {
        override fun run(commands: List<ForecastPlayback.Command>) {
            if (!viewModel.pageReady) return
            // The player has the map now, wherever the link had put it.
            if (commands.isNotEmpty()) linkFrame = null
            commands.forEach { command ->
                evaluate(
                    when (command) {
                        is ForecastPlayback.Command.Show -> RadarClock.showScript(command.step)
                        ForecastPlayback.Command.ResetToLatest -> RadarClock.RESET_SCRIPT
                    },
                )
            }
        }

        override fun shownFrame(step: Long?) {
            val frame = step ?: linkFrame
            if (shownFrame == frame) return
            shownFrame = frame
            renderChip()
        }

        override fun share() = shareMap()

        override fun alertMe() {
            (activity as? MeteocoolActivity)?.openSettings()
        }

        override fun edgeMoved() = moveWithSheet()

        override fun openArchive() = pickArchiveDay()

        override fun leaveArchive() = openArchive(null)

        override fun toggleLegendUnit() {
            if (!viewModel.pageReady) return
            val unit = legendUnit.toggled()
            evaluate("window.settings && window.settings.injectSettings(${gson.toJson(unit.settings())});")
            legendUnit = unit
            sheet?.setLegend(legendProduct, unit)
        }
    }

    /** What the sheet's legend last showed, from the page's settings (see [readLegend]). */
    private var legendProduct: RadarProduct? = null
    private var legendUnit = LegendUnit.PICTOGRAM

    /**
     * Asks the page which radar product it draws and how its legend names the colours, so the sheet's
     * legend explains the same map. Page storage stays the single record of both.
     */
    private fun readLegend() {
        if (!viewModel.pageReady) return
        evaluate(RadarProduct.READ_SCRIPT) { product ->
            evaluate(LegendUnit.READ_SCRIPT) { unit ->
                legendProduct = RadarProduct.fromScriptResult(product)
                legendUnit = LegendUnit.fromScriptResult(unit)
                sheet?.setLegend(legendProduct, legendUnit)
            }
        }
    }

    /* ---- the radar archive ---------------------------------------------- */

    /** Asks the API what the archive keeps, then for a day in it. */
    private fun pickArchiveDay() {
        viewLifecycleOwner.lifecycleScope.launch {
            val response = ApiClient().request(MeteocoolEnvironment.currentPageApiBase, RadarArchive.COVERAGE_PATH)
            val coverage = response?.takeIf { it.status in 200..299 }?.let { RadarArchive.parseCoverage(it.body) }
            val b = _binding ?: return@launch
            if (coverage == null) {
                Snackbar.make(b.mapRoot, R.string.archive_unavailable, Snackbar.LENGTH_LONG).show()
                return@launch
            }
            if (childFragmentManager.isStateSaved) return@launch
            // The date picker speaks in UTC midnights; the reader's days are local.
            val zone = ZoneId.systemDefault()
            val first = Instant.ofEpochSecond(coverage.since).atZone(zone).toLocalDate()
            val last = Instant.ofEpochSecond(coverage.until).atZone(zone).toLocalDate()
            val utcMidnight = { day: LocalDate -> day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }
            val constraints = CalendarConstraints.Builder()
                .setStart(utcMidnight(first))
                .setEnd(utcMidnight(last))
                .setOpenAt(utcMidnight(last))
                .setValidator(
                    CompositeDateValidator.allOf(
                        listOf(
                            DateValidatorPointForward.from(utcMidnight(first)),
                            DateValidatorPointBackward.before(utcMidnight(last)),
                        ),
                    ),
                )
                .build()
            val picker = MaterialDatePicker.Builder.datePicker()
                .setTitleText(R.string.archive_pick_date)
                .setCalendarConstraints(constraints)
                .setSelection(utcMidnight(last))
                .build()
            picker.addOnPositiveButtonClickListener { selection ->
                val day = Instant.ofEpochMilli(selection).atZone(ZoneOffset.UTC).toLocalDate()
                pickArchiveTime(day, coverage)
            }
            picker.show(childFragmentManager, ARCHIVE_DAY_PICKER)
        }
    }

    /** Then for a time on [day], which opens the window around it. */
    private fun pickArchiveTime(day: LocalDate, coverage: RadarArchive.Coverage) {
        if (_binding == null || childFragmentManager.isStateSaved) return
        val now = LocalTime.now()
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(if (android.text.format.DateFormat.is24HourFormat(requireContext())) TimeFormat.CLOCK_24H else TimeFormat.CLOCK_12H)
            .setHour(now.hour)
            .setMinute(0)
            .build()
        picker.addOnPositiveButtonClickListener {
            val picked = day.atTime(picker.hour, picker.minute).atZone(ZoneId.systemDefault()).toEpochSecond()
            val window = RadarArchive.window(picked, coverage)
            if (window == null) {
                _binding?.let { Snackbar.make(it.mapRoot, R.string.archive_unavailable, Snackbar.LENGTH_LONG).show() }
                return@addOnPositiveButtonClickListener
            }
            openArchive(window)
        }
        picker.show(childFragmentManager, ARCHIVE_TIME_PICKER)
    }

    /** Opens [window] in the page, or returns it to live for null; the sheet and the chip follow. */
    private fun openArchive(window: RadarArchive.Window?) {
        if (!viewModel.pageReady) return
        linkFrame = null
        archiveMovedAt = SystemClock.elapsedRealtime()
        archiveResetAfter = if (window == null) archive?.end else null
        archiveResetSince = archiveMovedAt
        evaluate(if (window != null) RadarArchive.openScript(window) else RadarArchive.LEAVE_SCRIPT)
        showArchive(window)
    }

    /**
     * The sheet follows the window the page's radar is in: the page's own
     * archive pill can close it, Back can return to it, and a link can open one.
     */
    private fun followPageArchive() {
        if (!viewModel.pageReady) return
        evaluate(RadarArchive.PAGE_WINDOW_SCRIPT) { result ->
            if (_binding == null || !viewModel.pageReady) return@evaluate
            val page = RadarArchive.pageWindow(result)
            val resetAfter = archiveResetAfter
            if (resetAfter != null && archive == null && page == null) {
                evaluate(RadarArchive.resetScript(resetAfter)) { done ->
                    val waited = SystemClock.elapsedRealtime() - archiveResetSince
                    // Core can still move the map back after the first reset that took, so it is repeated for a while.
                    if ((done == "true" && waited > ARCHIVE_RESET_SETTLE_MILLIS) || waited > ARCHIVE_RESET_MILLIS) {
                        archiveResetAfter = null
                    }
                }
            }
            val follow = RadarArchive.follow(archive, page)
            if (follow == RadarArchive.Follow.Keep) return@evaluate
            // The sheet's own move has not reached the page yet.
            if (SystemClock.elapsedRealtime() - archiveMovedAt < ARCHIVE_SETTLE_MILLIS) return@evaluate
            linkFrame = null
            when (follow) {
                // The page closed the window itself: the entry the sheet pushed for it goes too, without a new one.
                RadarArchive.Follow.Leave -> openArchive(null)
                is RadarArchive.Follow.Enter -> showArchive(follow.window)
                RadarArchive.Follow.Keep -> Unit
            }
        }
    }

    /** What the app shows of the archive, with the page already where [window] says. */
    private fun showArchive(window: RadarArchive.Window?) {
        archive = window
        sheet?.showArchive(window)
        renderChip()
    }

    /** The locate and licences buttons ride on the sheet's top edge as it is dragged. */
    private fun moveWithSheet() {
        val b = _binding ?: return
        val sheetView = b.sheet.root
        if (sheetView.height <= 0) return
        val lift = (sheetView.top - b.mapRoot.height).toFloat()
        b.locateMe.translationY = lift
        b.info.translationY = lift
    }

    /**
     * The map runs edge to edge, behind a transparent status bar; the native
     * controls follow the insets instead. The WebView has no padding.
     *
     * Who clears the status bar for the page's own top controls (its storm
     * sheet, layer switcher, status sheet): the page, and only the page. The WebView is
     * dispatched the real insets, but with the bottom zeroed: the bottom bar
     * is the activity's navigation bar, which consumes that inset, and the
     * forecast sheet sits above it. Were the WebView also padded by these
     * insets, the page would clear the bars a second time: its controls
     * would sit a status bar's height below the top. The WebView reports the
     * status bar to the page as env(safe-area-inset-top) = 0, though, so the
     * top and sides are also handed to the page's own variables
     * ([PageInsets], [pushPageInsets]).
     *
     * Contract with the activity's navigation bar: it consumes the bottom
     * inset, so this fragment sees a bottom of 0 there. The sheet's own
     * bottom padding still follows [Insets.bottom], for a host that does not.
     *
     * In flight the map fills the whole screen, cutout included, and the
     * WebView gets the full insets so the game can clear the cutout itself.
     * They are handed to it directly, and this view consumes them: stopped
     * here, the WebView would keep the cutout of the last flight.
     */
    private fun applyInsets() {
        val margin = resources.getDimensionPixelSize(R.dimen.map_control_margin)
        val scrimExtra = resources.getDimensionPixelSize(R.dimen.map_scrim_extra)
        ViewCompat.setOnApplyWindowInsetsListener(binding.mapRoot) { _, insets ->
            val flying = flight?.active == true
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            webView?.let { ViewCompat.dispatchApplyWindowInsets(it, if (flying) insets else withoutBottom(insets)) }
            pageInsets = Insets.of(bars.left, bars.top, bars.right, 0)
            pushPageInsets()
            binding.topScrim.updateLayoutParams { height = bars.top + scrimExtra }
            binding.controls.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = bars.top + margin
                marginEnd = bars.right + margin
            }
            binding.radarChip.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = bars.top + margin
                marginStart = bars.left + margin
            }
            binding.backFrom3d.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = bars.top + margin }
            binding.locateMe.updateLayoutParams<ViewGroup.MarginLayoutParams> { marginEnd = bars.right + margin }
            binding.info.updateLayoutParams<ViewGroup.MarginLayoutParams> { marginStart = bars.left + margin / 2 }
            sheet?.setInsets(bars.left, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    /** Hands the page the status bar and cutout it is to clear at the top and sides, see [PageInsets]. */
    private fun pushPageInsets() {
        val insets = pageInsets ?: return
        evaluate(PageInsets.script(insets.top, insets.left, insets.right, resources.displayMetrics.density))
    }

    /** The insets as the page gets them: the bottom is the sheet's and the activity's, not the page's. */
    private fun withoutBottom(insets: WindowInsetsCompat): WindowInsetsCompat {
        val builder = WindowInsetsCompat.Builder(insets)
        for (type in intArrayOf(WindowInsetsCompat.Type.systemBars(), WindowInsetsCompat.Type.displayCutout())) {
            val inset = insets.getInsets(type)
            builder.setInsets(type, Insets.of(inset.left, inset.top, inset.right, 0))
        }
        return builder.build()
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun createWebView() {
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        val web = WebView(requireContext())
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
        binding.webContainer.addView(web, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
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
        linkFrame = null
        // A page loaded anew is live.
        showArchive(null)
        setPageControlsEnabled(false)
        web.stopLoading()
        clearCovers()
        installPageScripts(web, url)
        web.loadUrl(url)
        recovery?.loadStarted()
    }

    /** The page stopped working. The native buttons stay usable while MapRecovery brings it back. */
    private fun mapWentDown() {
        viewModel.pageReady = false
        setPageControlsEnabled(false)
        clearCovers()
    }

    /** The page called requestSettings(): its window functions exist now. */
    private fun onPageReady() {
        val b = _binding ?: return
        recovery?.loadSucceeded()
        viewModel.pageReady = true
        b.webContainer.visibility = View.VISIBLE
        setPageControlsEnabled(true)
        pollRadar()
        injectSettings()
        readLegend()
        pushPageInsets()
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
        // A loop would carry on over the link's frame; the link moves the map itself, so it is not reset first.
        sheet?.stop(resetMap = false)
        // The link says what time the map shows; an archive window opened here is left behind with the rest.
        showArchive(null)
        linkFrame = SharedLink.frame(search)
        shownFrame = linkFrame
        renderChip()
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
            showing3D = map == Map3D.MAP
            flatMap = Map3D.remember(flatMap, map)
            refreshControls()
            applyOrientation()
            return
        }
        if (message.startsWith(MapShare.MESSAGE_PREFIX)) {
            MapShare.parse(message.removePrefix(MapShare.MESSAGE_PREFIX), mapHost())?.let { presentShare(it) }
            return
        }
        when (message) {
            "requestSettings" -> onPageReady()
            "layerSwitcherOpened" -> setCovered(Cover.LAYER_SWITCHER, true)
            "layerSwitcherClosed" -> {
                setCovered(Cover.LAYER_SWITCHER, false)
                readLegend()
            }
            "detailSheetExpanded" -> setCovered(Cover.EXPANDED_SHEET, true)
            "detailSheetCollapsed" -> setCovered(Cover.EXPANDED_SHEET, false)
            "drawerOpened" -> setCovered(Cover.DRAWER, true)
            "drawerClosed" -> setCovered(Cover.DRAWER, false)
            "flightEntered" -> setCovered(Cover.FLIGHT, true)
            "flightLeft" -> setCovered(Cover.FLIGHT, false)
            "layerSwitcherNew" -> showLayersNew(true)
            "layerSwitcherNotNew" -> showLayersNew(false)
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
            if (!isResumed || MeteocoolEnvironment.current != MeteocoolEnvironment.STAGING) return
            val intent = Intent(requireContext(), com.meteocool.experimental.ARStormActivity::class.java)
                .putExtra(com.meteocool.experimental.ARStormActivity.EXTRA_TARGET,
                    value?.takeIf { com.meteocool.experimental.StormData.validTarget(it) })
            val coordinates = point?.split(',')?.takeIf { it.size == 2 }?.mapNotNull(String::toDoubleOrNull)
            if (coordinates?.size == 2 && coordinates[0] in -90.0..90.0 && coordinates[1] in -180.0..180.0) {
                intent.putExtra(com.meteocool.experimental.ARStormActivity.EXTRA_LATITUDE, coordinates[0])
                    .putExtra(com.meteocool.experimental.ARStormActivity.EXTRA_LONGITUDE, coordinates[1])
            }
            startActivity(intent)
        }
        if (target != null || !viewModel.pageReady) { show(target); return }
        evaluate(MapShare.SHARE_LINK_SCRIPT) { result ->
            val uri = MapShare.fromScriptResult(result, mapHost())?.url?.toUri()
            val selected = uri?.getQueryParameter("cell") ?: uri?.getQueryParameter("cloud")?.let { "meteoradar/volumes/$it.mcvx" }
            show(selected, uri?.getQueryParameter("point"))
        }
    }

    /** Mutes the alerts for a day, or unmutes them; the snackbar takes a mute back. */
    private fun toggleMute() {
        val prefs = viewModel.prefs
        val mute = if (AlertMute.active(prefs) == null) AlertMute.timed(1) else null
        AlertMute.save(prefs, mute)
        requireContext().app.registration.refreshRegistration()
        renderMute()
        binding.muteAlerts.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        if (mute != null) {
            Snackbar.make(binding.mapRoot, mute.untilText(requireContext()), Snackbar.LENGTH_LONG)
                .setAnchorView(binding.sheet.root)
                .setActionTextColor(requireContext().getColor(R.color.turquoise_cloud_0))
                .setAction(R.string.mute_unmute) { if (AlertMute.active(prefs) != null) toggleMute() }
                .show()
        }
    }

    /** The mute button: only while alerts are on, a crossed-out bell while they are muted. */
    private fun renderMute() {
        val button = _binding?.muteAlerts ?: return
        val prefs = viewModel.prefs
        val mute = AlertMute.active(prefs)
        button.isVisible = PushSupport.available && prefs.notification
        sheet?.setAlertAction(PushSupport.available && !prefs.notification)
        // Muted is the filled, tonal state (map_mute_background).
        button.isSelected = mute != null
        button.setImageResource(if (mute != null) R.drawable.ic_notifications_off else R.drawable.ic_feature_bell)
        button.contentDescription = getString(if (mute != null) R.string.mute_unmute else R.string.mute_alerts)
        // The bell comes back by itself when the mute runs out.
        button.removeCallbacks(muteExpired)
        if (mute != null) button.postDelayed(muteExpired, (mute.until * 1000 - System.currentTimeMillis()).coerceAtLeast(0) + 1000)
    }

    private val muteExpired = Runnable { renderMute() }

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

    /**
     * Whether the layers button wears the "new" bubble: what the page
     * announces in its layer switcher, meteoair for now. The page says so on
     * every load (`layerSwitcherNew`, `layerSwitcherNotNew`); a page that
     * says nothing, one from before, has nothing new.
     */
    private var layersNew = false

    private fun showLayersNew(shown: Boolean) {
        layersNew = shown
        val b = _binding ?: return
        b.layersNew.isVisible = shown
        b.layers.stateDescription = if (shown) getString(R.string.layers_new) else null
    }

    private fun setCovered(cover: Cover, covered: Boolean) {
        if (covered) covers.add(cover) else covers.remove(cover)
        refreshControls()
    }

    /** A new page, or none: nothing it drew is open any more. */
    private fun clearCovers() {
        covers.clear()
        showing3D = false
        flatMap = null
        refreshControls()
        applyOrientation()
    }

    /** The controls stay hidden while the page has something over them; in flight the whole screen is the game's. */
    private fun refreshControls() {
        val b = _binding ?: return
        val clear = covers.isEmpty()
        b.controls.isVisible = clear
        b.locateMe.isVisible = clear
        b.info.isVisible = clear
        // The 3D map is a look at one storm: no forecast or radar age over it, and the app's own way back.
        b.sheet.root.isVisible = clear && !showing3D
        b.backFrom3d.isVisible = showing3D && Cover.FLIGHT !in covers
        b.topScrim.isVisible = Cover.FLIGHT !in covers
        renderChip()
        showLayersNew(layersNew)
        setFlying(Cover.FLIGHT in covers)
    }

    /** Turns the window for the flight game, or back, and lays the map out again for it. */
    private fun setFlying(flying: Boolean) {
        val mode = flight ?: return
        if (mode.active == flying) return
        if (flying) mode.enter() else mode.leave()
        // The flight has the whole screen, and with the bar gone no other tab can be opened under it.
        (activity as? MeteocoolActivity)?.setTabsVisible(!flying)
        applyOrientation()
        _binding?.let { ViewCompat.requestApplyInsets(it.mapRoot) }
    }

    /**
     * Upright on a phone, unless the page shows its 3D map; any way round on
     * a tablet ([ScreenOrientation]). The flight game holds landscape while
     * it is up, so this waits for it to end.
     */
    private fun applyOrientation() {
        val activity = activity ?: return
        if (flight?.active == true) return
        ScreenOrientation.apply(activity, turns = showing3D)
    }

    /** A foldable opened or closed: the activity handles that itself, so phone or tablet is decided again here. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyOrientation()
    }

    /** The buttons that call into the page work only while it runs. */
    private fun setPageControlsEnabled(enabled: Boolean) {
        _binding?.layers?.isEnabled = enabled
        sheet?.setMapReady(enabled)
    }

    private fun evaluate(script: String, callback: ((String?) -> Unit)? = null) {
        webView?.evaluateJavascript(script) { callback?.invoke(it) }
    }

    private fun injectSettings() {
        if (!viewModel.pageReady) return
        evaluate("window.settings && window.settings.injectSettings(${gson.toJson(viewModel.webSettings())});")
    }

    /**
     * The layers button's menu: the page's layer switcher, and the switches for
     * the overlays (storms, mesocyclones, lightning, stations, motion arrows) and
     * the value the stations show, which with `toolbar=no` the
     * page offers nowhere else. The page is asked what is on as the menu opens,
     * so the switches show what the map shows; a page that does not answer gets
     * the layer switcher alone.
     */
    private fun openLayersMenu() {
        if (!viewModel.pageReady) return
        evaluate(MapOverlay.READ_SCRIPT) { overlays ->
            evaluate(RadarProduct.READ_SCRIPT) { product ->
                evaluate(StationParameter.READ_SCRIPT) { parameter ->
                    val anchor = _binding?.layers ?: return@evaluate
                    if (!isResumed) return@evaluate
                    showLayersMenu(
                        anchor,
                        MapOverlay.fromScriptResult(overlays),
                        RadarProduct.fromScriptResult(product),
                        StationParameter.fromScriptResult(parameter),
                    )
                }
            }
        }
    }

    private fun showLayersMenu(
        anchor: View,
        states: Map<MapOverlay, Boolean>,
        product: RadarProduct?,
        stationParameter: StationParameter?,
    ) {
        val popup = PopupMenu(requireContext(), anchor)
        val menu = popup.menu
        menu.add(Menu.NONE, Menu.NONE, 0, R.string.map_layers_switcher).setOnMenuItemClickListener {
            openLayerSwitcher()
            true
        }
        // Only when the page says what it draws: a picker that cannot show the choice would mislead.
        if (product != null) addProductMenu(menu, product)
        states.forEach { (overlay, on) ->
            menu.add(OVERLAY_GROUP, overlay.ordinal, overlay.ordinal + 1, overlayLabel(overlay))
                .setCheckable(true)
                .setChecked(on)
                .setOnMenuItemClickListener {
                    switchOverlay(overlay, !on)
                    true
                }
            // What the stations show, right under their switch, while they are on.
            if (overlay == MapOverlay.STATIONS && on && stationParameter != null) {
                addStationParameterMenu(menu, overlay.ordinal + 1, stationParameter)
            }
        }
        popup.show()
    }

    /** The value the stations show, as a submenu of radio choices under the one shown now. */
    private fun addStationParameterMenu(menu: Menu, order: Int, chosen: StationParameter) {
        val title = getString(R.string.map_station_parameter_current, getString(stationParameterLabel(chosen)))
        val parameters = menu.addSubMenu(Menu.NONE, Menu.NONE, order, title)
        parameters.setHeaderTitle(R.string.map_station_parameter_title)
        StationParameter.entries.forEach { parameter ->
            parameters.add(STATION_GROUP, parameter.ordinal, parameter.ordinal, stationParameterLabel(parameter))
                .setChecked(parameter == chosen)
                .setOnMenuItemClickListener {
                    switchStationParameter(parameter)
                    true
                }
        }
        parameters.setGroupCheckable(STATION_GROUP, true, true)
    }

    private fun stationParameterLabel(parameter: StationParameter): Int = when (parameter) {
        StationParameter.WIND -> R.string.map_station_wind
        StationParameter.GUSTS -> R.string.map_station_gusts
        StationParameter.TEMPERATURE -> R.string.map_station_temperature
        StationParameter.PRECIPITATION -> R.string.map_station_precipitation
        StationParameter.HUMIDITY -> R.string.map_station_humidity
        StationParameter.PRESSURE -> R.string.map_station_pressure
    }

    /** Shows [parameter] at the stations at once; the page stores it as its own picker would (see [StationParameter]). */
    private fun switchStationParameter(parameter: StationParameter) {
        if (!viewModel.pageReady) return
        evaluate("window.settings && window.settings.injectSettings(${gson.toJson(parameter.settings())});")
    }

    /**
     * The radar product as a submenu of radio choices, under the product it
     * draws now, with a divider between core's kinds of picture.
     */
    private fun addProductMenu(menu: Menu, chosen: RadarProduct) {
        val title = getString(R.string.map_product_title_current, getString(productShortLabel(chosen)))
        val products = menu.addSubMenu(Menu.NONE, Menu.NONE, MapOverlay.entries.size + 1, title)
        products.setHeaderTitle(R.string.map_product_title)
        products.setGroupDividerEnabled(true)
        RadarProduct.entries.forEach { product ->
            products.add(PRODUCT_GROUP_BASE + product.group, product.ordinal, product.ordinal, productLabel(product))
                .setChecked(product == chosen)
                .setOnMenuItemClickListener {
                    switchRadarProduct(product)
                    true
                }
        }
        RadarProduct.entries.map { it.group }.distinct().forEach { group ->
            products.setGroupCheckable(PRODUCT_GROUP_BASE + group, true, true)
        }
    }

    private fun productLabel(product: RadarProduct): Int = when (product) {
        RadarProduct.HX -> R.string.map_product_hx
        RadarProduct.MERGED -> R.string.map_product_merged
        RadarProduct.DMAX -> R.string.map_product_dmax
        RadarProduct.COLMAX -> R.string.map_product_colmax
        RadarProduct.ECHOTOP18 -> R.string.map_product_echotop18
        RadarProduct.ECHOTOP45 -> R.string.map_product_echotop45
        RadarProduct.ECHOTOP50 -> R.string.map_product_echotop50
        RadarProduct.VIL -> R.string.map_product_vil
        RadarProduct.CAPPI2KM -> R.string.map_product_cappi2km
        RadarProduct.CAPPI3KM -> R.string.map_product_cappi3km
        RadarProduct.CAPPI5KM -> R.string.map_product_cappi5km
        RadarProduct.CAPPI8KM -> R.string.map_product_cappi8km
    }

    /** The product's name as the page's own picker puts it in its button: the lowest scans and maxima without their kind. */
    private fun productShortLabel(product: RadarProduct): Int = when (product) {
        RadarProduct.HX -> R.string.map_product_hx_short
        RadarProduct.MERGED -> R.string.map_product_merged_short
        RadarProduct.DMAX -> R.string.map_product_dmax_short
        RadarProduct.COLMAX -> R.string.map_product_colmax_short
        else -> productLabel(product)
    }

    /** Draws [product] at once, with no reload; the page stores it as the reader's choice (see [RadarProduct]). */
    private fun switchRadarProduct(product: RadarProduct) {
        if (!viewModel.pageReady) return
        evaluate("window.settings && window.settings.injectSettings(${gson.toJson(product.settings())});")
        readLegend()
    }

    private fun overlayLabel(overlay: MapOverlay): Int = when (overlay) {
        MapOverlay.STORMS -> R.string.map_overlay_storms
        MapOverlay.MESOCYCLONES -> R.string.map_overlay_mesocyclones
        MapOverlay.LIGHTNING -> R.string.map_overlay_lightning
        MapOverlay.STATIONS -> R.string.map_overlay_stations
        MapOverlay.MOTION -> R.string.map_overlay_motion
    }

    /** Switches [overlay] on the page at once; the page stores it as its own switch would (see [MapOverlay]). */
    private fun switchOverlay(overlay: MapOverlay, on: Boolean) {
        if (!viewModel.pageReady) return
        evaluate("window.settings && window.settings.injectSettings(${gson.toJson(overlay.settingsFor(on))});")
    }

    /**
     * The buttons are hidden by the page's layerSwitcherOpened message, not
     * here: a frontend that never sends layerSwitcherClosed to Android would
     * otherwise leave them hidden for good.
     */
    private fun openLayerSwitcher() {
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

    override fun onStart() {
        super.onStart()
        started = true
        if (isHidden) {
            // Restored behind another tab: it loads, but its page does not run until the tab is shown.
            webView?.let(::pauseWebView)
        } else {
            enterForeground()
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!started) return
        if (hidden) leaveForeground() else enterForeground()
    }

    /** The map is on screen: its clocks, location and page run. */
    private fun enterForeground() {
        if (foreground) return
        foreground = true
        viewModel.prefs.sp.registerOnSharedPreferenceChangeListener(muteListener)
        renderMute()
        resumeWebViewIfPaused()
        if (!PermUtils.isLocationPermissionGranted(requireContext()) &&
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

    /** The app left, or another tab came over the map: everything that ran for it stops. */
    private fun leaveForeground() {
        if (!foreground) return
        foreground = false
        // The page leaves the foreground next: put its radar back on the newest frame first.
        sheet?.stop()
        viewModel.prefs.sp.unregisterOnSharedPreferenceChangeListener(muteListener)
        _binding?.muteAlerts?.removeCallbacks(muteExpired)
        recovery?.becameInactive()
        viewModel.linkPlacedView = false
        viewModel.locationService.stop()
        val web = webView
        if (web != null) {
            if (viewModel.pageReady) {
                web.evaluateJavascript("window.leaveForeground && window.leaveForeground();") {
                    if (!foreground && web === webView) pauseWebView(web)
                }
            } else {
                pauseWebView(web)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        flight?.reapply()
        if (locationActivationPending) activateLocationIfAuthorized()
        recovery?.becameActive()
        watchScreenshots(true)
    }

    override fun onPause() {
        watchScreenshots(false)
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        started = false
        leaveForeground()
        trimWebCacheIfNeeded()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        navigation++
        foreground = false
        // Nothing the page drew outlives its WebView, and the app never stays in landscape without it.
        covers.clear()
        flight?.leave()
        flight = null
        (activity as? MeteocoolActivity)?.setTabsVisible(true)
        showing3D = false
        applyOrientation()
        requireContext().getSystemService<ConnectivityManager>()?.unregisterNetworkCallback(networkCallback)
        recovery = null
        webView?.let {
            if (timersPaused) {
                it.resumeTimers()
                timersPaused = false
            }
            binding.webContainer.removeView(it)
            it.destroy()
        }
        webView = null
        sheet?.stop(resetMap = false)
        sheet = null
        radarChip = null
        _binding = null
    }

    /**
     * Back closes an open forecast sheet first, leaves the 3D map next, then steps back through the
     * page's own history. Returns whether it did any of them. It is a plain call
     * rather than a back callback of the fragment, so Back on the activity's
     * other tabs is not swallowed here.
     */
    fun goBack(): Boolean {
        if (sheet?.collapseIfExpanded() == true) return true
        if (showing3D && viewModel.pageReady) {
            leave3D()
            return true
        }
        // The archive was a step forward in the page's history; Back takes the app back to live with it.
        if (archive != null && viewModel.pageReady) {
            openArchive(null)
            return true
        }
        val web = webView ?: return false
        if (!web.canGoBack()) return false
        web.goBack()
        return true
    }

    /* ---- location ------------------------------------------------------ */

    private fun onFix(fix: MeteocoolLocation) {
        lastFix = fix
        viewModel.refreshForecast(fix)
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

    private fun onLocationButtonTapped() {
        if (viewModel.buttonState.value == LocationButtonState.OFF &&
            !PermUtils.isLocationPermissionGranted(requireContext())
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
            !foreground) return
        locationActivationPending = false
        if (viewModel.buttonState.value != LocationButtonState.OFF) {
            viewModel.locationService.start()
            return
        }
        if (!PermUtils.isLocationPermissionGranted(requireContext())) return
        if (viewModel.prefs.mapZoom) viewModel.zoomOnce = true
        pressLocationButton()
        if (viewModel.linkPlacedView) {
            viewModel.autoFocusOnce = false
            viewModel.zoomOnce = false
        }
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

    private fun renderLocationButton(state: LocationButtonState) {
        binding.locateMe.setImageResource(
            when (state) {
                LocationButtonState.OFF -> R.drawable.ic_location_off
                LocationButtonState.ACTIVE -> R.drawable.ic_location_active
                LocationButtonState.TRACKING -> R.drawable.ic_location_tracking
            }
        )
        ViewCompat.setStateDescription(
            binding.locateMe,
            getString(
                when (state) {
                    LocationButtonState.OFF -> R.string.location_button_off
                    LocationButtonState.ACTIVE -> R.string.location_button_active
                    LocationButtonState.TRACKING -> R.string.location_button_tracking
                }
            )
        )
    }

    private fun showLocationPermissionAlert() {
        locationAlert = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.location_permission_required)
            .setMessage(R.string.location_permission_general)
            .setPositiveButton(R.string.change_in_settings) { _, _ ->
                startActivity(PermUtils.appSettingsIntent(requireContext()))
            }
            .setNegativeButton(R.string.dismiss, null)
            .show()
    }

    /* ---- the radar map -------------------------------------------------- */

    /**
     * The map tab was tapped while it was showing: back to the radar map, and
     * a run of quick taps throws confetti from the radar chip, where the logo
     * used to be.
     */
    fun reselected() {
        val b = _binding ?: return
        showRadarMap()
        if (repeatedTaps.tap(android.os.SystemClock.elapsedRealtime())) LogoConfetti.burst(b.mapRoot, b.radarChip)
    }

    /**
     * Leaves whatever the page shows for the radar map, as the iOS app's logo
     * does: closes the panels on top (a storm's panel, the point menu) through
     * their own Escape handling, and switches from any other map (3D,
     * lightning) to the radar, as picking it in the layer switcher does. A
     * page that is down is retried at once instead, and one that has
     * navigated away is replaced by the map.
     */
    /** Back from the page's 3D map to the flat map shown before it ([Map3D]). */
    private fun leave3D() {
        evaluate(Map3D.backScript(flatMap))
    }

    private fun showRadarMap() {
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
    private fun shareMap() {
        if (!viewModel.pageReady) return
        evaluate(MapShare.SHARE_LINK_SCRIPT) { result ->
            MapShare.fromScriptResult(result, mapHost())?.let { presentShare(it) }
        }
    }

    /**
     * The system share sheet for a link to the map, from one of the page's
     * share buttons, the share button or a screenshot (`screenshotTaken`).
     */
    private fun presentShare(share: MapShare) {
        if (!isResumed) return
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, share.url)
            .putExtra(Intent.EXTRA_TITLE, share.title)
            .putExtra(Intent.EXTRA_SUBJECT, share.title)
        try {
            startActivity(Intent.createChooser(send, null))
        } catch (e: ActivityNotFoundException) {
            Timber.w("No share sheet")
        }
    }

    /** The platform screenshot callback needs no access to the reader's images. */
    private fun watchScreenshots(watch: Boolean) {
        val activity = requireActivity()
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
        if (!viewModel.pageReady || !isResumed || mapCovered() || flight?.active == true) return
        evaluate(MapShare.SHARE_LINK_SCRIPT) { result ->
            MapShare.fromScriptResult(result, mapHost())?.let { presentShare(it) }
        }
    }

    /**
     * Whether the app has something over the map: the location alert, or
     * the activity's location warning. Other screens, Settings among them,
     * pause the fragment, which stops the screenshot watch. Window focus
     * cannot tell: the screenshot preview takes it as the screenshot is taken.
     */
    private fun mapCovered(): Boolean =
        locationAlert?.isShowing == true || (activity as? MeteocoolActivity)?.coversMap == true

    /** The host links from the page must be on: the map's own. */
    private fun mapHost(): String? =
        MeteocoolEnvironment.testMapOverride?.toUri()?.host ?: MeteocoolEnvironment.current.webHostName

    /* ---- web cache ----------------------------------------------------- */

    /** WebView's HTTP cache has no size limit of its own; drop it past 100 MB. Local storage stays. */
    private fun trimWebCacheIfNeeded() {
        val context = context?.applicationContext ?: return
        lifecycleScope.launch {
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
            startActivity(Intent(Intent.ACTION_VIEW, uri))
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
            if (!isMapOrigin(request.url)) {
                openOutside(request.url)
                return true
            }
            // A page-made navigation to the map without `toolbar=no` loads again with it.
            val restored = if (request.isForMainFrame) MapPage.restoringToolbarOff(request.url.toString()) else null
            if (restored == null) return false
            view.post { if (view === webView) view.loadUrl(restored) }
            return true
        }

        /**
         * Every new page, including the ones the page starts itself: the
         * service worker reloads it when a new frontend is deployed, and a
         * drawer open on the old page never says it closed.
         */
        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            if (view != webView) return
            // A reload the page makes itself (its service worker's) does not ask shouldOverrideUrlLoading.
            val restored = url?.takeIf { isMapOrigin(it.toUri()) }?.let { MapPage.restoringToolbarOff(it) }
            if (restored != null) {
                view.stopLoading()
                view.post { if (view === webView) view.loadUrl(restored) }
                return
            }
            navigation++
            viewModel.pageReady = false
            linkFrame = null
            setPageControlsEnabled(false)
            clearCovers()
            // The new page says again whether it has something new.
            showLayersNew(false)
            // Every new page has to report in, including one it loads itself.
            recovery?.loadStarted()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            // A page that reported in runs, whatever happened to the rest of its load.
            if (view != webView || !request.isForMainFrame || viewModel.pageReady) return
            Timber.w("Map failed to load: ${error.errorCode}")
            // WebView's own error page would show until the retry works.
            _binding?.webContainer?.visibility = View.INVISIBLE
            recovery?.failed(MapRecovery.Failure.NAVIGATION)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Timber.w("WebView renderer gone, crashed: ${detail.didCrash()}")
            val b = _binding
            if (view == webView && b != null) {
                if (timersPaused) {
                    view.resumeTimers()
                    timersPaused = false
                }
                b.webContainer.removeView(view)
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
            if (PermUtils.isLocationPermissionGranted(requireContext())) {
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
                covers.isEmpty() && !mapCovered()
        }
        private val slop = ViewConfiguration.get(requireContext()).scaledTouchSlop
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
