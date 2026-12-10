package com.meteocool.ui.map.nativemap

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.meteocool.R
import com.meteocool.databinding.FragmentMapBinding
import com.meteocool.location.MeteocoolLocation
import com.meteocool.permissions.PermUtils
import com.meteocool.shared.api.LightningLayer
import com.meteocool.shared.api.MeteocoolApi
import com.meteocool.shared.api.MotionLayer
import com.meteocool.shared.api.TileUrls
import com.meteocool.shared.overlays.OverlayGeoJson
import com.meteocool.shared.radar.RadarFrame
import com.meteocool.shared.radar.RadarFrames
import com.meteocool.ui.MeteocoolActivity
import com.meteocool.ui.map.ForecastPlayback
import com.meteocool.ui.map.ForecastSheet
import com.meteocool.ui.map.ForecastState
import com.meteocool.ui.map.LegendUnit
import com.meteocool.ui.map.MapOverlay
import com.meteocool.ui.map.MapTexts
import com.meteocool.ui.map.MapViewModel
import com.meteocool.ui.map.MapViewModel.LocationButtonState
import com.meteocool.ui.map.RadarChip
import com.meteocool.ui.map.RadarProduct
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.layers.TransitionOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.android.style.sources.VectorSource
import java.util.Locale

/**
 * The experimental native map: the same tab as [com.meteocool.ui.map.WebFragment],
 * with its chip, its forecast sheet and its buttons, over a MapLibre map instead
 * of the web page. Shown instead of the page when Settings' "Native map
 * (experimental)" is on.
 *
 * It draws the base map, the radar (observed and, over Germany, forecast
 * frames, coloured on the phone, see [RadarTileInterceptor]), lightning, the
 * storms, the mesocyclones and the rain's motion. What the page has beyond that
 * (3D cells, the archive, stations, shared links, flight) is not here.
 *
 * The data comes from `:shared` ([MeteocoolApi]); this class only draws it. It
 * asks the backend only while the map is on screen, and not more often than
 * the data changes.
 */
class NativeMapFragment : Fragment() {

    private var _binding: FragmentMapBinding? = null
    private val binding get() = _binding!!

    private val viewModel: MapViewModel by activityViewModels()

    private var mapView: MapView? = null
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var styleDark: Boolean? = null
    private var stylePalette: String? = null

    private var sheet: ForecastSheet? = null
    private var radarChip: RadarChip? = null
    private var legendUnit = LegendUnit.PICTOGRAM

    private lateinit var api: MeteocoolApi

    private var frames = RadarFrames.EMPTY
    private var shownFrame: RadarFrame? = null
    private var shownStep: Long? = null

    /** Radar layers on the map, oldest first; the shown one is last. */
    private val radarLayers = ArrayDeque<String>()

    private var lightning: LightningLayer? = null
    private var motion: MotionLayer? = null
    private var storms: String? = null
    private var mesocyclones: String? = null

    private var lastFix: MeteocoolLocation? = null
    private var locationOffered = false

    private val locationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            if (grants.values.any { it }) pressLocationButton() else viewModel.prefs.mapZoom = false
        }

    private val locationSettingsLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            if (viewModel.buttonState.value != LocationButtonState.OFF) {
                viewModel.locationService.stop()
                viewModel.locationService.start()
            }
        }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        MapLibre.getInstance(context)
        val client = NativeMapHttp.client(context)
        HttpRequestUtil.setOkHttpClient(client)
        api = MeteocoolApi(client)
        _binding = FragmentMapBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val texts = MapTexts(requireContext())
        radarChip = RadarChip(binding.radarChip, binding.radarChipDot, binding.radarChipText, texts)
        sheet = ForecastSheet(binding.sheet, viewModel.prefs, texts, sheetHost)
            .also { it.setLegend(RadarProduct.MERGED, legendUnit) }
        // What the page has and this map does not.
        binding.muteAlerts.isVisible = false
        binding.backFrom3d.isVisible = false
        binding.loadStatus.isVisible = false
        applyInsets()

        binding.layers.setOnClickListener { showLayersMenu() }
        binding.locateMe.setOnClickListener { onLocationButtonTapped() }
        binding.info.setOnClickListener { showAttribution() }
        binding.mapRoot.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> moveWithSheet() }

        val mapView = MapView(requireContext())
        this.mapView = mapView
        binding.webContainer.addView(mapView, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        mapView.onCreate(savedInstanceState)
        mapView.getMapAsync { map ->
            this.map = map
            map.uiSettings.apply {
                isLogoEnabled = false
                isAttributionEnabled = false
                isRotateGesturesEnabled = viewModel.prefs.mapRotate
                isCompassEnabled = viewModel.prefs.mapRotate
                compassGravity = Gravity.TOP or Gravity.START
            }
            map.cameraPosition = lastCamera ?: CameraPosition.Builder().target(LatLng(51.0, 10.4)).zoom(5.0).build()
            map.setMinZoomPreference(2.0)
            map.setMaxZoomPreference(14.0)
            map.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) onMapGesture()
            }
            map.addOnCameraIdleListener { lastCamera = map.cameraPosition }
            loadStyle()
        }

        viewModel.buttonState.observe(viewLifecycleOwner) { renderLocationButton(it) }
        viewModel.fixes.observe(viewLifecycleOwner) { onFix(it) }
        viewModel.webSettingsVersion.observe(viewLifecycleOwner) {
            sheet?.refreshPalette()
            map?.uiSettings?.isRotateGesturesEnabled = viewModel.prefs.mapRotate
            loadStyle()
        }
        viewModel.forecast.observe(viewLifecycleOwner) { showForecast() }
        viewModel.place.observe(viewLifecycleOwner) { showForecast() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.locationService.resolutions.collect { sender ->
                    locationSettingsLauncher.launch(IntentSenderRequest.Builder(sender).build())
                }
            }
        }
        // Each clock at the pace its data changes, and only while the map is on screen.
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                enterForeground()
                launch { every(RADAR_POLL_MILLIS) { loadRadar() } }
                launch { every(LIGHTNING_POLL_MILLIS) { loadLightning() } }
                launch { every(CELLS_POLL_MILLIS) { loadStormsAndMesocyclones() } }
                launch { every(MOTION_POLL_MILLIS) { loadMotion() } }
                launch {
                    every(TICK_MILLIS) {
                        renderChip()
                        colourLightning()
                    }
                }
                launch {
                    while (true) {
                        delay(FORECAST_TICK_MILLIS)
                        lastFix?.let(viewModel::refreshForecast)
                        showForecast()
                    }
                }
                try {
                    kotlinx.coroutines.awaitCancellation()
                } finally {
                    leaveForeground()
                }
            }
        }
    }

    private suspend fun every(millis: Long, block: suspend () -> Unit) {
        while (true) {
            block()
            delay(millis)
        }
    }

    /* ---- style ------------------------------------------------------------ */

    private fun wantsDark(): Boolean = when (viewModel.prefs.baseLayer) {
        "dark" -> true
        "system" -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        else -> false
    }

    private fun palette(): String = viewModel.prefs.radarColorMapping

    /** Loads the base map, again only when light or dark changed; a new palette only redraws the radar. */
    private fun loadStyle() {
        val map = map ?: return
        val dark = wantsDark()
        if (styleDark == dark && style != null) {
            if (stylePalette != palette()) {
                stylePalette = palette()
                style?.let { clearRadar(it) }
                shownFrame?.let(::showFrame)
            }
            return
        }
        styleDark = dark
        style = null
        map.setStyle(Style.Builder().fromJson(NativeMapStyle.json(dark, Locale.getDefault().language))) { loaded ->
            style = loaded
            stylePalette = palette()
            radarLayers.clear()
            addOverlays(loaded)
            (shownFrame ?: frames.latest)?.let(::showFrame)
            lightning?.let { showLightning(loaded, it) }
            motion?.let { showMotion(loaded, it) }
            storms?.let { loaded.getSourceAs<GeoJsonSource>(STORMS)?.setGeoJson(it) }
            mesocyclones?.let { loaded.getSourceAs<GeoJsonSource>(MESOCYCLONES)?.setGeoJson(it) }
            lastFix?.let(::drawFix)
            applyOverlayVisibility()
            offerLocation()
        }
    }

    /** The GeoJSON overlays and the location dot, which keep their sources for the style's life. */
    private fun addOverlays(style: Style) {
        style.addImage(ARROW_IMAGE, arrowBitmap())
        style.addSource(GeoJsonSource(STORMS))
        val severity = Expression.toNumber(Expression.get("severity"))
        val severityColour = Expression.match(
            severity, Expression.color(Color.parseColor(OverlayGeoJson.SEVERITY_COLOURS[0])),
            *OverlayGeoJson.SEVERITY_COLOURS.mapIndexed { i, c -> Expression.stop(i, Expression.color(Color.parseColor(c))) }.toTypedArray(),
        )
        val opacity = Expression.coalesce(Expression.toNumber(Expression.get("opacity")), Expression.literal(1))
        val hail = Expression.toBool(Expression.coalesce(Expression.get("hail"), Expression.literal(false)))
        style.addLayer(
            LineLayer("$STORMS-paths", STORMS)
                .withFilter(Expression.eq(Expression.get("kind"), "path"))
                .withProperties(
                    PropertyFactory.lineColor(severityColour),
                    PropertyFactory.lineWidth(Expression.sum(Expression.literal(2), severity)),
                    PropertyFactory.lineOpacity(opacity),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                ),
        )
        style.addLayer(
            CircleLayer("$STORMS-cells", STORMS)
                .withFilter(Expression.eq(Expression.get("kind"), "cell"))
                .withProperties(
                    PropertyFactory.circleRadius(Expression.sum(Expression.literal(6), Expression.product(Expression.literal(2), severity))),
                    PropertyFactory.circleColor(severityColour),
                    PropertyFactory.circleOpacity(opacity),
                    PropertyFactory.circleStrokeColor(Expression.switchCase(hail, Expression.color(HAIL), Expression.color(Color.WHITE))),
                    PropertyFactory.circleStrokeWidth(Expression.switchCase(hail, Expression.literal(3f), Expression.literal(1.5f))),
                    PropertyFactory.circleStrokeOpacity(opacity),
                ),
        )
        style.addSource(GeoJsonSource(MESOCYCLONES))
        style.addLayer(
            CircleLayer(MESOCYCLONES, MESOCYCLONES).withProperties(
                PropertyFactory.circleColor(Color.TRANSPARENT),
                PropertyFactory.circleRadius(Expression.toNumber(Expression.get("radius"))),
                PropertyFactory.circleStrokeWidth(2.5f),
                PropertyFactory.circleStrokeColor(
                    Expression.match(
                        Expression.get("kind"), Expression.color(ROTATION),
                        Expression.stop("meso", Expression.color(MESOCYCLONE)),
                    ),
                ),
            ),
        )
        style.addSource(GeoJsonSource(LOCATION))
        style.addLayer(
            CircleLayer(LOCATION, LOCATION).withProperties(
                PropertyFactory.circleRadius(7f),
                PropertyFactory.circleColor(LOCATION_DOT),
                PropertyFactory.circleStrokeColor(Color.WHITE),
                PropertyFactory.circleStrokeWidth(2.5f),
            ),
        )
    }

    /* ---- radar ------------------------------------------------------------ */

    private suspend fun loadRadar() {
        val loaded = api.radarFrames() ?: return
        if (_binding == null || loaded.frames.isEmpty()) return
        val following = shownFrame == null || shownFrame == frames.latest
        frames = loaded
        sheet?.setNewestObservation(frames.newestObservation)
        sheet?.setMapReady(true)
        if (following) frames.latest?.let(::showFrame)
        renderChip()
    }

    /**
     * Shows [frame]: its layer fades in over the one shown before. The last few
     * layers stay on the map at no opacity, so stepping back and forth through
     * the player does not load their tiles again.
     */
    private fun showFrame(frame: RadarFrame) {
        shownFrame = frame
        val style = style ?: return
        val id = "radar-${frame.tileId}"
        if (style.getLayer(id) == null) {
            val tiles = TileSet("2.1.0", TileUrls.radar(frame.tileId, palette())).apply {
                scheme = "tms"
                minZoom = 3f
                maxZoom = 9f
            }
            style.addSource(RasterSource(id, tiles, 512))
            val layer = RasterLayer(id, id).withProperties(
                PropertyFactory.rasterOpacity(0f),
                PropertyFactory.rasterFadeDuration(0f),
            )
            layer.rasterOpacityTransition = TransitionOptions(FADE_MILLIS, 0)
            style.addLayerBelow(layer, NativeMapStyle.FIRST_LABEL)
        }
        radarLayers.remove(id)
        radarLayers.addLast(id)
        radarLayers.forEach { other ->
            style.getLayer(other)?.setProperties(PropertyFactory.rasterOpacity(if (other == id) RADAR_OPACITY else 0f))
        }
        while (radarLayers.size > KEPT_RADAR_LAYERS) removeRadar(style, radarLayers.removeFirst())
    }

    private fun clearRadar(style: Style) {
        radarLayers.forEach { removeRadar(style, it) }
        radarLayers.clear()
    }

    private fun removeRadar(style: Style, id: String) {
        style.removeLayer(id)
        style.removeSource(id)
    }

    /* ---- overlays --------------------------------------------------------- */

    private fun overlayOn(overlay: MapOverlay) = viewModel.prefs.nativeOverlay(overlay.setting, DEFAULTS[overlay] ?: false)

    private suspend fun loadLightning() {
        if (!overlayOn(MapOverlay.LIGHTNING)) return
        val layer = api.lightning() ?: return
        if (layer.tileId == lightning?.tileId) return
        lightning = layer
        style?.let { showLightning(it, layer) }
    }

    private fun showLightning(style: Style, layer: LightningLayer) {
        style.removeLayer(LIGHTNING)
        style.removeSource(LIGHTNING)
        val tiles = TileSet("2.1.0", TileUrls.lightning(layer.tileId)).apply { maxZoom = 9f }
        style.addSource(VectorSource(LIGHTNING, tiles))
        style.addLayer(
            SymbolLayer(LIGHTNING, LIGHTNING).withSourceLayer(layer.sourceLayer).withProperties(
                PropertyFactory.textField("+"),
                PropertyFactory.textFont(arrayOf(NativeMapStyle.FONT_BOLD)),
                PropertyFactory.textSize(
                    Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(4, 16), Expression.stop(10, 26)),
                ),
                PropertyFactory.textAllowOverlap(true),
                PropertyFactory.textIgnorePlacement(true),
                PropertyFactory.textHaloColor(Color.parseColor("#1b1e23")),
                PropertyFactory.textHaloWidth(1f),
                PropertyFactory.visibility(visibility(MapOverlay.LIGHTNING)),
            ),
        )
        colourLightning()
    }

    /** A strike's colour is its age, so it is worked out again every tick: white when new, grey after two hours. */
    private fun colourLightning() {
        val layer = style?.getLayer(LIGHTNING) ?: return
        val now = System.currentTimeMillis() / 1000
        val age = Expression.subtract(Expression.literal(now), Expression.toNumber(Expression.get("time_wall")))
        layer.setProperties(
            PropertyFactory.textColor(
                Expression.switchCase(
                    Expression.gt(age, Expression.literal(LIGHTNING_GREY_AFTER)),
                    Expression.color(Color.parseColor("#aaaaaa")),
                    Expression.interpolate(
                        Expression.linear(), age,
                        Expression.stop(0, Expression.color(Color.WHITE)),
                        Expression.stop(5 * 60, Expression.color(Color.parseColor("#ffe066"))),
                        Expression.stop(20 * 60, Expression.color(Color.parseColor("#ff922b"))),
                        Expression.stop(60 * 60, Expression.color(Color.parseColor("#e03131"))),
                        Expression.stop(LIGHTNING_GREY_AFTER, Expression.color(Color.parseColor("#862e9c"))),
                    ),
                ),
            ),
        )
    }

    private suspend fun loadMotion() {
        if (!overlayOn(MapOverlay.MOTION)) return
        val layer = api.motion() ?: return
        if (layer.tileId == motion?.tileId) return
        motion = layer
        style?.let { showMotion(it, layer) }
    }

    /**
     * The rain's motion as arrows. The tiles hold a grid per level, and a zoom
     * shows level 10 − zoom, so there is a layer per zoom.
     */
    private fun showMotion(style: Style, layer: MotionLayer) {
        for (z in 0..MOTION_MAX_ZOOM) style.removeLayer("$MOTION-$z")
        style.removeSource(MOTION)
        val tiles = TileSet("2.1.0", TileUrls.motion(layer.tileId)).apply { maxZoom = MOTION_MAX_ZOOM.toFloat() }
        style.addSource(VectorSource(MOTION, tiles))
        for (z in 0..MOTION_MAX_ZOOM) {
            style.addLayer(
                SymbolLayer("$MOTION-$z", MOTION).withSourceLayer(MotionLayer.SOURCE_LAYER).apply {
                    minZoom = z.toFloat()
                    if (z < MOTION_MAX_ZOOM) maxZoom = z + 1f
                    setFilter(Expression.eq(Expression.toNumber(Expression.get("level")), Expression.literal(10 - z)))
                    setProperties(
                        PropertyFactory.iconImage(ARROW_IMAGE),
                        PropertyFactory.iconRotate(Expression.raw(ARROW_ROTATION)),
                        PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                        PropertyFactory.iconAllowOverlap(true),
                        PropertyFactory.iconIgnorePlacement(true),
                        PropertyFactory.visibility(visibility(MapOverlay.MOTION)),
                    )
                },
            )
        }
    }

    private suspend fun loadStormsAndMesocyclones() {
        val now = System.currentTimeMillis() / 1000
        if (overlayOn(MapOverlay.STORMS)) {
            api.storms(EUROPE, now)?.let { json ->
                val geoJson = OverlayGeoJson.storms(json, now)
                storms = geoJson
                style?.getSourceAs<GeoJsonSource>(STORMS)?.setGeoJson(geoJson)
            }
        }
        if (overlayOn(MapOverlay.MESOCYCLONES)) {
            api.mesocyclones()?.let { json ->
                val geoJson = OverlayGeoJson.mesocyclones(json)
                mesocyclones = geoJson
                style?.getSourceAs<GeoJsonSource>(MESOCYCLONES)?.setGeoJson(geoJson)
            }
        }
    }

    private fun visibility(overlay: MapOverlay) = if (overlayOn(overlay)) Property.VISIBLE else Property.NONE

    private fun overlayLayers(style: Style, overlay: MapOverlay): List<Layer> = when (overlay) {
        MapOverlay.STORMS -> listOfNotNull(style.getLayer("$STORMS-paths"), style.getLayer("$STORMS-cells"))
        MapOverlay.MESOCYCLONES -> listOfNotNull(style.getLayer(MESOCYCLONES))
        MapOverlay.LIGHTNING -> listOfNotNull(style.getLayer(LIGHTNING))
        MapOverlay.MOTION -> (0..MOTION_MAX_ZOOM).mapNotNull { style.getLayer("$MOTION-$it") }
        MapOverlay.STATIONS -> emptyList()
    }

    private fun applyOverlayVisibility() {
        val style = style ?: return
        OFFERED.forEach { overlay ->
            overlayLayers(style, overlay).forEach { it.setProperties(PropertyFactory.visibility(visibility(overlay))) }
        }
    }

    private fun showLayersMenu() {
        val popup = PopupMenu(requireContext(), binding.layers)
        OFFERED.forEach { overlay ->
            val on = overlayOn(overlay)
            popup.menu.add(Menu.NONE, overlay.ordinal, overlay.ordinal, overlayLabel(overlay))
                .setCheckable(true)
                .setChecked(on)
                .setOnMenuItemClickListener {
                    switchOverlay(overlay, !on)
                    true
                }
        }
        popup.show()
    }

    private fun switchOverlay(overlay: MapOverlay, on: Boolean) {
        viewModel.prefs.setNativeOverlay(overlay.setting, on)
        applyOverlayVisibility()
        if (!on) return
        viewLifecycleOwner.lifecycleScope.launch {
            when (overlay) {
                MapOverlay.LIGHTNING -> loadLightning()
                MapOverlay.MOTION -> loadMotion()
                MapOverlay.STORMS, MapOverlay.MESOCYCLONES -> loadStormsAndMesocyclones()
                MapOverlay.STATIONS -> Unit
            }
        }
    }

    private fun overlayLabel(overlay: MapOverlay): Int = when (overlay) {
        MapOverlay.STORMS -> R.string.map_overlay_storms
        MapOverlay.MESOCYCLONES -> R.string.map_overlay_mesocyclones
        MapOverlay.LIGHTNING -> R.string.map_overlay_lightning
        MapOverlay.STATIONS -> R.string.map_overlay_stations
        MapOverlay.MOTION -> R.string.map_overlay_motion
    }

    /* ---- chip, sheet, insets ---------------------------------------------- */

    private fun renderChip() {
        val chip = _binding?.radarChip ?: return
        radarChip?.render(frames.newestObservation, shownStep, System.currentTimeMillis() / 1000)
        chip.isVisible = frames.newestObservation != null
    }

    private fun showForecast() {
        sheet?.show(viewModel.forecast.value ?: ForecastState.NoLocation, viewModel.place.value, System.currentTimeMillis() / 1000)
    }

    private val sheetHost = object : ForecastSheet.Host {
        override fun run(commands: List<ForecastPlayback.Command>) {
            commands.forEach { command ->
                when (command) {
                    is ForecastPlayback.Command.Show -> frames.at(command.step)?.let(::showFrame)
                    ForecastPlayback.Command.ResetToLatest -> frames.latest?.let(::showFrame)
                }
            }
        }

        override fun shownFrame(step: Long?) {
            if (shownStep == step) return
            shownStep = step
            renderChip()
        }

        override fun share() = notYet()

        override fun alertMe() {
            (activity as? MeteocoolActivity)?.openSettings()
        }

        override fun edgeMoved() = moveWithSheet()

        override fun openArchive() = notYet()

        override fun leaveArchive() = Unit

        override fun toggleLegendUnit() {
            legendUnit = legendUnit.toggled()
            sheet?.setLegend(RadarProduct.MERGED, legendUnit)
        }
    }

    private fun notYet() {
        _binding?.let { Snackbar.make(it.mapRoot, R.string.native_map_not_yet, Snackbar.LENGTH_SHORT).show() }
    }

    private fun showAttribution() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.native_map_attribution_title)
            .setMessage(R.string.native_map_attribution)
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.native_map_data_sources) { _, _ ->
                (activity as? MeteocoolActivity)?.openDataLicences()
            }
            .show()
    }

    private fun moveWithSheet() {
        val b = _binding ?: return
        val sheetView = b.sheet.root
        if (sheetView.height <= 0) return
        val lift = (sheetView.top - b.mapRoot.height).toFloat()
        b.locateMe.translationY = lift
        b.info.translationY = lift
    }

    /** As the web map's: the map runs edge to edge, the controls clear the bars. */
    private fun applyInsets() {
        val margin = resources.getDimensionPixelSize(R.dimen.map_control_margin)
        val scrimExtra = resources.getDimensionPixelSize(R.dimen.map_scrim_extra)
        ViewCompat.setOnApplyWindowInsetsListener(binding.mapRoot) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            binding.topScrim.updateLayoutParams { height = bars.top + scrimExtra }
            binding.controls.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = bars.top + margin
                marginEnd = bars.right + margin
            }
            binding.radarChip.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = bars.top + margin
                marginStart = bars.left + margin
            }
            binding.locateMe.updateLayoutParams<ViewGroup.MarginLayoutParams> { marginEnd = bars.right + margin }
            binding.info.updateLayoutParams<ViewGroup.MarginLayoutParams> { marginStart = bars.left + margin / 2 }
            map?.uiSettings?.setCompassMargins(bars.left + margin, bars.top + margin * 6, 0, 0)
            sheet?.setInsets(bars.left, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    /* ---- lifecycle -------------------------------------------------------- */

    private var foreground = false

    private fun enterForeground() {
        if (foreground) return
        foreground = true
        if (!PermUtils.isLocationPermissionGranted(requireContext()) &&
            viewModel.buttonState.value != LocationButtonState.OFF
        ) {
            viewModel.setButtonState(LocationButtonState.OFF)
            viewModel.prefs.mapZoom = false
        }
        if (viewModel.buttonState.value != LocationButtonState.OFF) viewModel.locationService.start()
    }

    private fun leaveForeground() {
        if (!foreground) return
        foreground = false
        sheet?.stop()
        viewModel.locationService.stop()
    }

    override fun onStart() {
        super.onStart()
        mapView?.onStart()
    }

    override fun onResume() {
        super.onResume()
        mapView?.onResume()
    }

    override fun onPause() {
        mapView?.onPause()
        super.onPause()
    }

    override fun onStop() {
        mapView?.onStop()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mapView?.onSaveInstanceState(outState)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        mapView?.onLowMemory()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        map?.let { lastCamera = it.cameraPosition }
        mapView?.onDestroy()
        mapView = null
        map = null
        style = null
        styleDark = null
        radarLayers.clear()
        sheet?.stop(resetMap = false)
        sheet = null
        radarChip = null
        _binding = null
    }

    /** Back closes an open forecast sheet; nothing else on this map keeps a history. */
    fun goBack(): Boolean = sheet?.collapseIfExpanded() == true

    /** The map tab tapped again: back to the newest radar frame. */
    fun reselected() {
        sheet?.collapseIfExpanded()
        sheet?.stop()
        frames.latest?.let(::showFrame)
    }

    /* ---- location --------------------------------------------------------- */

    private fun onFix(fix: MeteocoolLocation) {
        lastFix = fix
        viewModel.refreshForecast(fix)
        drawFix(fix)
    }

    private fun drawFix(fix: MeteocoolLocation) {
        val state = viewModel.buttonState.value
        val source = style?.getSourceAs<GeoJsonSource>(LOCATION) ?: return
        if (state == LocationButtonState.OFF) {
            source.setGeoJson(EMPTY_COLLECTION)
            return
        }
        source.setGeoJson("""{"type":"Point","coordinates":[${fix.longitude},${fix.latitude}]}""")
        if (viewModel.autoFocus || viewModel.autoFocusOnce) {
            val target = LatLng(fix.latitude, fix.longitude)
            val zoom = if (viewModel.zoomOnce) FIX_ZOOM else map?.cameraPosition?.zoom ?: FIX_ZOOM
            map?.animateCamera(CameraUpdateFactory.newLatLngZoom(target, zoom))
            viewModel.zoomOnce = false
            viewModel.autoFocusOnce = false
        }
    }

    /** Turns the location button on once the map is up, if permission is already there, as the web map does. */
    private fun offerLocation() {
        if (locationOffered || !viewModel.prefs.onboardingDone) return
        locationOffered = true
        if (viewModel.buttonState.value != LocationButtonState.OFF) return
        if (!PermUtils.isLocationPermissionGranted(requireContext())) return
        if (viewModel.prefs.mapZoom) viewModel.zoomOnce = true
        pressLocationButton()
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
                viewModel.setButtonState(LocationButtonState.ACTIVE)
                viewModel.locationService.start()
            }
            LocationButtonState.ACTIVE -> {
                viewModel.autoFocus = true
                viewModel.zoomOnce = true
                viewModel.setButtonState(LocationButtonState.TRACKING)
                lastFix?.let(::drawFix)
            }
            LocationButtonState.TRACKING -> {
                viewModel.autoFocus = false
                viewModel.autoFocusOnce = false
                viewModel.zoomOnce = false
                viewModel.setButtonState(LocationButtonState.OFF)
                viewModel.locationService.stop()
                style?.getSourceAs<GeoJsonSource>(LOCATION)?.setGeoJson(EMPTY_COLLECTION)
            }
        }
    }

    private fun onMapGesture() {
        if (viewModel.buttonState.value != LocationButtonState.TRACKING) return
        viewModel.autoFocus = false
        viewModel.autoFocusOnce = false
        viewModel.zoomOnce = false
        viewModel.setButtonState(LocationButtonState.ACTIVE)
    }

    private fun renderLocationButton(state: LocationButtonState) {
        binding.locateMe.setImageResource(
            when (state) {
                LocationButtonState.OFF -> R.drawable.ic_location_off
                LocationButtonState.ACTIVE -> R.drawable.ic_location_active
                LocationButtonState.TRACKING -> R.drawable.ic_location_tracking
            },
        )
        ViewCompat.setStateDescription(
            binding.locateMe,
            getString(
                when (state) {
                    LocationButtonState.OFF -> R.string.location_button_off
                    LocationButtonState.ACTIVE -> R.string.location_button_active
                    LocationButtonState.TRACKING -> R.string.location_button_tracking
                },
            ),
        )
    }

    /** The motion arrow, pointing north: ink with a light casing, as on core's map. */
    private fun arrowBitmap(): Bitmap {
        val density = resources.displayMetrics.density
        val size = (ARROW_DP * density).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val s = size.toFloat()
        val path = Path().apply {
            moveTo(s / 2, s * 0.08f)
            lineTo(s * 0.8f, s * 0.5f)
            lineTo(s * 0.6f, s * 0.5f)
            lineTo(s * 0.6f, s * 0.92f)
            lineTo(s * 0.4f, s * 0.92f)
            lineTo(s * 0.4f, s * 0.5f)
            lineTo(s * 0.2f, s * 0.5f)
            close()
        }
        val casing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f * density
            strokeJoin = Paint.Join.ROUND
            color = Color.argb(220, 255, 255, 255)
        }
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1b1e23") }
        canvas.drawPath(path, casing)
        canvas.drawPath(path, ink)
        return bitmap
    }

    companion object {
        private const val RADAR_POLL_MILLIS = 2 * 60_000L
        private const val LIGHTNING_POLL_MILLIS = 60_000L
        private const val CELLS_POLL_MILLIS = 3 * 60_000L
        private const val MOTION_POLL_MILLIS = 5 * 60_000L
        private const val TICK_MILLIS = 30_000L
        private const val FORECAST_TICK_MILLIS = 60_000L

        private const val RADAR_OPACITY = 0.9f
        private const val KEPT_RADAR_LAYERS = 4
        private const val FADE_MILLIS = 200L
        private const val FIX_ZOOM = 9.0
        private const val LIGHTNING_GREY_AFTER = 2 * 60 * 60
        private const val MOTION_MAX_ZOOM = 8
        private const val ARROW_DP = 18

        private const val STORMS = "storms"
        private const val MESOCYCLONES = "mesocyclones"
        private const val LIGHTNING = "lightning"
        private const val MOTION = "motion"
        private const val LOCATION = "location"
        private const val ARROW_IMAGE = "motion-arrow"
        private const val EMPTY_COLLECTION = """{"type":"FeatureCollection","features":[]}"""

        private val HAIL = Color.parseColor("#e03131")
        private val MESOCYCLONE = Color.parseColor("#e03131")
        private val ROTATION = Color.rgb(200, 10, 40)
        private val LOCATION_DOT = Color.parseColor("#1a73e8")

        /** Where the storms are asked for: Europe, the radar's reach. */
        private val EUROPE = doubleArrayOf(-25.0, 30.0, 45.0, 72.0)

        /** The arrow's bearing from the motion's east and north parts; the style language has no atan2. */
        private const val ARROW_ROTATION = """["case",
            ["==", ["to-number", ["get", "n"]], 0], ["case", [">", ["to-number", ["get", "e"]], 0], 90, 270],
            ["+", ["*", ["atan", ["/", ["to-number", ["get", "e"]], ["to-number", ["get", "n"]]]], 57.29578],
                  ["case", ["<", ["to-number", ["get", "n"]], 0], 180, 0]]]"""

        /** The overlays this map offers, with the page's defaults. */
        private val DEFAULTS = mapOf(
            MapOverlay.STORMS to true,
            MapOverlay.MESOCYCLONES to true,
            MapOverlay.LIGHTNING to true,
            MapOverlay.MOTION to false,
        )
        private val OFFERED = DEFAULTS.keys.toList()

        /** Where the map was, kept across the map being dropped and added again. */
        private var lastCamera: CameraPosition? = null
    }
}
