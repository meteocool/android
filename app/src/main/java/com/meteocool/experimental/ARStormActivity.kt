package com.meteocool.experimental

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.GeomagneticField
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.meteocool.R
import com.meteocool.app.MeteocoolApp
import com.meteocool.permissions.PermUtils
import com.meteocool.ui.theme.setScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.Locale

class ARStormActivity : ExperimentalActivity() {
    companion object {
        const val EXTRA_TARGET = "storm_target"
        const val EXTRA_LATITUDE = "marker_latitude"
        const val EXTRA_LONGITUDE = "marker_longitude"
    }
    private lateinit var feed: StormFeed
    private lateinit var camera: StormCamera
    private lateinit var orientation: StormOrientation
    private lateinit var texture: TextureView
    private lateinit var scene: StormView
    private val ui = ARStormState()
    private var storms = emptyList<StormData.Storm>()
    private var cells = emptyList<StormData.Cell>()
    private var clouds = emptyList<StormView.Cloud>()
    private var selection: StormData.Storm? = null
    private var cameraReady = false
    private var preview = false
    private var refreshing = false
    private var refreshRequested = false
    private var selectionRevision = 0
    private var manualRefresh: Job? = null
    private var failed = false
    private var expectedVolumes = 0
    private var requestedTarget: String? = null
    private var marker: SkyMarker? = null
    private var selectedTrack: StormData.Track? = null
    private var latestStorms = emptyList<StormData.Storm>()
    private var historyScan: Long? = null
    private var historyJob: Job? = null
    private var historyLoading = false
    private var alignmentMessage: String? = null
    private var mesocyclones = emptyList<StormData.Mesocyclone>()
    private var lightning = emptyList<Strike>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!enabled) return
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        feed = StormFeed()
        requestedTarget = intent.getStringExtra(EXTRA_TARGET)?.takeIf { StormData.validTarget(it) }
        marker = GeoPoint(intent.getDoubleExtra(EXTRA_LATITUDE, Double.NaN), intent.getDoubleExtra(EXTRA_LONGITUDE, Double.NaN)).takeIf { it.valid }?.let { SkyMarker(it, null, SkyMarker.Source.MAP) }
        texture = TextureView(this)
        scene = StormView(this) { choose(it) }.apply { palette = (application as MeteocoolApp).prefs.radarColorMapping }
        scene.onMarked = { marked ->
            ui.marking = false
            if (marked == null) {
                ui.details = getString(R.string.experimental_ar_mark_missed)
                scene.performHapticFeedback(HapticFeedbackConstants.REJECT)
            } else {
                marker = marked
                scene.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                applyScene()
            }
        }
        ui.status = getString(R.string.experimental_ar_status_loading)
        ui.details = getString(R.string.experimental_ar_accuracy)
        setMode(StormCut.Mode.LIVE)
        setScreen { ARStormScreen(ui, texture, scene, actions) }
        camera = StormCamera(texture) { available, field ->
            cameraReady = available
            if (available) scene.horizontalFov = field
            applyScene()
        }
        orientation = StormOrientation(this) { matrix, reliable ->
            if (matrix != null) scene.orientation(matrix)
            if (!reliable && !preview && alignmentMessage == null && scene.sunTap == null && !scene.markArmed) ui.details = getString(R.string.experimental_ar_accuracy)
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { while (true) { refresh(); delay(60_000) } }
                launch {
                    while (true) {
                        delay(10_000)
                        if (place == null || ui.extrapolate || historyScan == null && clouds.any { !StormData.fresh(it.storm.scannedAt, System.currentTimeMillis() / 1_000.0) }) applyScene()
                    }
                }
            }
        }
        if (savedInstanceState == null) requestCamera()
    }

    private val actions = object : ARStormActions {
        override fun leave() = finish()
        override fun startCamera() = requestCamera()
        override fun preview() { preview = true; cameraReady = false; camera.stop(); applyScene() }
        override fun listStorms() { ui.dialog = stormList() }
        override fun pickHistory() { ui.dialog = historyList() }
        override fun latest() {
            selectionRevision++; historyJob?.cancel(); historyScan = null; historyLoading = false
            clouds = emptyList(); selection = null; requestedTarget = null
            manualRefresh?.cancel(); manualRefresh = lifecycleScope.launch { refresh() }
        }
        override fun pickMode(mode: StormCut.Mode) = this@ARStormActivity.pickMode(mode)
        override fun setAmount(amount: Float) { ui.amount = amount; scene.amount = amount.toDouble(); updateSliderValue() }
        override fun resetAlignment() { scene.resetAlignment(); alignmentMessage = null; applyScene() }
        override fun appSettings() = this@ARStormActivity.appSettings()
        override fun alignSun() = this@ARStormActivity.alignSun()
        override fun setExtrapolate(on: Boolean) { ui.extrapolate = on; applyScene() }
        override fun setRotation(on: Boolean) { ui.rotation = on; scene.showMesocyclones = on; scene.invalidate() }
        override fun setLightning(on: Boolean) { ui.lightning = on; scene.showLightning = on; scene.invalidate() }
        override fun mark() {
            scene.sunTap = null
            ui.marking = !ui.marking
            scene.markArmed = ui.marking
            ui.details = getString(if (ui.marking) R.string.experimental_ar_mark_instructions else R.string.experimental_ar_mark_hint)
        }
        override fun openMarker() { marker?.let { openMap(it.mapSearch) } }
        override fun removeMarker() { marker = null; applyScene() }
    }

    private fun pickMode(mode: StormCut.Mode) {
        when {
            mode != StormCut.Mode.LIVE && (selection?.tier ?: 2) < 2 -> {
                setMode(StormCut.Mode.LIVE)
                ui.details = getString(R.string.experimental_ar_label_poorly_seen)
            }
            mode == StormCut.Mode.TRACK && scene.trackHeading == null -> {
                setMode(StormCut.Mode.LIVE)
                ui.details = getString(R.string.experimental_ar_status_failed)
            }
            else -> setMode(mode)
        }
    }

    private fun setMode(mode: StormCut.Mode) {
        if (ui.mode == mode && scene.mode == mode && ui.sliderValue != null) return
        ui.mode = mode; ui.amount = 0.5f
        scene.mode = mode; scene.amount = 0.5
        updateSliderValue()
    }

    private fun requestCamera() {
        preview = false
        val permissions = mutableListOf<String>()
        if (!PermUtils.isLocationPermissionGranted(this)) permissions += listOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) permissions += Manifest.permission.CAMERA
        if (permissions.isNotEmpty()) permission.launch(permissions.toTypedArray()) else permissionsChanged()
    }
    override fun permissionsChanged() {
        if (!::camera.isInitialized || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        if (!preview) camera.start()
        manualRefresh?.cancel()
        manualRefresh = lifecycleScope.launch { refresh() }
    }
    override fun onStart() {
        super.onStart()
        if (!enabled || !::camera.isInitialized) return
        if (!preview) camera.start()
    }
    override fun onStop() {
        refreshRequested = false
        manualRefresh?.cancel()
        historyJob?.cancel(); historyLoading = false
        if (::scene.isInitialized) { scene.sunTap = null; scene.markArmed = false; ui.marking = false }
        if (::camera.isInitialized) { camera.stop(); orientation.stop() }
        super.onStop()
    }
    private suspend fun refresh() {
        if (!enabled || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        if (refreshing) { refreshRequested = true; return }
        refreshing = true
        val revision = selectionRevision
        try {
            locate()
            if (!enabled) return
            val now = System.currentTimeMillis() / 1_000.0
            val loaded = feed.storms(now)
            if (historyScan != null) { if (loaded != null) latestStorms = loaded; applyScene(); return }
            failed = loaded == null
            if (loaded == null) { storms = emptyList(); clouds = emptyList(); applyScene(); return }
            val here = place
            storms = loaded.filter { here == null || GeoMath.distance(here, it.point) <= 180_000 }.sortedBy { if (here == null) -(it.peakDbz ?: 0.0) else GeoMath.distance(here, it.point) }
            latestStorms = storms
            cells = feed.cells(now).orEmpty()
            mesocyclones = feed.mesocyclones(now).orEmpty()
            lightning = feed.lightning(now).orEmpty()
            if (selectionRevision != revision || historyScan != null) return
            val linkedCells = StormData.linkCells(storms, cells)
            selection = storms.firstOrNull { requestedTarget != null && (it.path == requestedTarget || linkedCells[it.path]?.code == requestedTarget) }
                ?: storms.firstOrNull { it.system == selection?.system }
                ?: marker?.let { mark -> storms.minByOrNull { GeoMath.distance(mark.point, it.point) } }
                ?: storms.firstOrNull()
            val picked = selection
            val cell = StormData.strongestCell(picked, storms, cells)
            selectedTrack = cell?.let { feed.track(it.code) }
            if (selectionRevision != revision || historyScan != null) return
            // The bounded sampled cloud preserves each selected storm's tiles; other storms remain selectable in the list.
            val whole = if (picked == null) emptyList() else storms.filter { it.system == picked.system }
            expectedVolumes = whole.size
            val candidates = whole.take(8)
            val next = mutableListOf<StormView.Cloud>()
            for (entry in candidates) {
                val volume = feed.volume(entry.path) ?: continue
                val points = withContext(Dispatchers.Default) { volume.points((24_000 / candidates.size.coerceAtLeast(1)).coerceAtLeast(1_000)) }
                next += StormView.Cloud(entry, points, volume.point, volume.coreDbz)
                if (!enabled) return
            }
            if (selectionRevision != revision || historyScan != null) return
            clouds = next
            failed = picked != null && next.isEmpty()
            applyScene()
        } finally {
            refreshing = false
            if (refreshRequested && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                refreshRequested = false
                manualRefresh = lifecycleScope.launch { refresh() }
            }
        }
    }
    private fun applyScene() {
        if (!::scene.isInitialized || !enabled) return
        val now = System.currentTimeMillis() / 1_000.0
        if (historyScan == null) clouds = clouds.filter { StormData.fresh(it.storm.scannedAt, now) }
        val here = place
        scene.cameraMode = !preview && cameraReady && ::orientation.isInitialized && orientation.available && here != null
        texture.visibility = if (scene.cameraMode) View.VISIBLE else View.INVISIBLE
        if (::orientation.isInitialized) {
            if (scene.cameraMode && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) orientation.start()
            else orientation.stop()
        }
        val selected = selection
        val point = here ?: (marker?.point ?: selected?.point)?.let { GeoMath.destination(it, 28_000.0, 180.0) } ?: GeoPoint(0.0, 0.0)
        val eyeAltitude = fix?.altitude?.takeIf { it.isFinite() && it in -500.0..10_000.0 && it != -1.0 && (fix?.verticalAccuracy ?: -1f) < 100 } ?: 0.0
        scene.declination = GeomagneticField(point.latitude.toFloat(), point.longitude.toFloat(), eyeAltitude.toFloat(), System.currentTimeMillis()).declination.toDouble()
        val motionCell = StormData.strongestCell(selected, storms, cells)
        scene.trackHeading = motionCell?.heading
        if ((selected?.tier ?: 2) < 2 || scene.mode == StormCut.Mode.TRACK && scene.trackHeading == null) setMode(StormCut.Mode.LIVE)
        scene.marker = marker
        scene.mesocyclones = if (historyScan == null) mesocyclones.filter { GeoMath.distance(point, it.point) <= 180_000 } else emptyList()
        scene.lightning = if (historyScan == null) lightning.filter { GeoMath.distance(point, it.point) <= 180_000 } else emptyList()
        val motionAvailable = historyScan == null && motionCell?.heading?.isFinite() == true && motionCell.speedKmh?.let { it.isFinite() && it > 0 } == true
        ui.motionAvailable = motionAvailable
        val minutes = if (ui.extrapolate && motionAvailable && selected != null) StormMotion.minutes(selected.scannedAt, now) else 0.0
        val placed = if (minutes > 0 && motionCell != null) clouds.map { cloud ->
            cloud.copy(centre = StormMotion.advance(cloud.centre, motionCell.heading, motionCell.speedKmh, minutes),
                storm = cloud.storm.copy(point = StormMotion.advance(cloud.storm.point, motionCell.heading, motionCell.speedKmh, minutes)))
        } else clouds
        scene.selectedCell = if (historyScan == null) motionCell else null
        scene.selectedTrack = if (historyScan == null) selectedTrack?.takeIf { it.code == motionCell?.code } else null
        scene.targetPoint = placed.firstOrNull { it.storm.path == selected?.path }?.storm?.point ?: selected?.point
        scene.scene(placed, point, eyeAltitude)
        updateSliderValue()
        ui.marker = marker?.let { marked ->
            val distance = String.format(Locale.getDefault(), "%.1f km", GeoMath.distance(point, marked.point) / 1_000)
            val origin = when (marked.source) {
                SkyMarker.Source.MAP -> getString(R.string.experimental_ar_marker_from_map)
                SkyMarker.Source.ECHO -> getString(R.string.experimental_ar_marker_echo, (marked.altitude ?: 0.0) / 1_000)
                SkyMarker.Source.ASSUMED_BASE -> getString(R.string.experimental_ar_marker_assumed, SkyMarkerRules.ASSUMED_BASE / 1_000)
                SkyMarker.Source.GROUND -> getString(R.string.experimental_ar_marker_ground)
            }
            "$distance · $origin"
        }
        ui.status = when {
            historyLoading -> getString(R.string.experimental_ar_status_loading)
            historyScan != null -> getString(R.string.experimental_historical, DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(historyScan!! * 1_000)))
            here == null -> getString(R.string.experimental_ar_location_denied)
            failed -> getString(R.string.experimental_ar_status_failed)
            !scene.cameraMode -> getString(R.string.experimental_ar_alignment_preview)
            else -> getString(R.string.experimental_ar_status_storms, storms.map { it.system }.distinct().size)
        }
        if (selected != null) {
            ui.details = getString(R.string.experimental_ar_label_age, ((now - selected.scannedAt).coerceAtLeast(0.0) / 60).toInt()) + " · " +
                String.format(Locale.getDefault(), "%.1f km", GeoMath.distance(point, selected.point) / 1_000) + "\n" +
                (alignmentMessage ?: getString(if (scene.cameraMode) R.string.experimental_ar_accuracy else R.string.experimental_volume_hint)) +
                cellDetails(motionCell) +
                (if (minutes > 0) "\n" + getString(R.string.experimental_ar_label_extrapolated, minutes.toInt()) else "") +
                if (clouds.size < expectedVolumes) "\n" + getString(R.string.experimental_partial_volumes, clouds.size, expectedVolumes) else ""
        } else ui.details = getString(R.string.experimental_safety)
        ui.storms = storms.map { it.system }.distinct().size
    }
    private fun stormList(): ARStormDialog {
        val unique = storms.distinctBy { it.system }
        return ARStormDialog.Choice(getString(R.string.experimental_ar_status_storms, unique.size), unique.map { storm ->
            val distance = place?.let { String.format(Locale.getDefault(), "%.1f km · ", GeoMath.distance(it, storm.point) / 1_000) }.orEmpty()
            distance + (storm.peakDbz?.let { String.format(Locale.getDefault(), "%.0f dBZ", it) } ?: storm.code)
        }) { choose(unique[it]) }
    }

    private fun updateSliderValue() {
        val value = scene.amount
        ui.sliderValue = when (scene.mode) {
            StormCut.Mode.PEEL -> String.format(Locale.getDefault(), "%.0f dBZ", 20 + value * (scene.peelFloor - 20))
            StormCut.Mode.SLICE -> String.format(Locale.getDefault(), "%+.1f km", value * 30 - 15)
            StormCut.Mode.TURN -> String.format(Locale.getDefault(), "%+.0f°", value * 160 - 80)
            StormCut.Mode.TRACK -> String.format(Locale.getDefault(), "%+.1f km", value * 20 - 10)
            StormCut.Mode.FLOOR -> String.format(Locale.getDefault(), "%.1f km", 1 + value * 11)
            else -> ""
        }
    }
    private fun cellDetails(cell: StormData.Cell?): String {
        if (cell == null) return ""
        val parts = mutableListOf<String>()
        selectedTrack?.takeIf { it.code == cell.code }?.place?.let(parts::add)
        cell.echoTop?.let { parts += getString(R.string.experimental_ar_label_top, it / 1_000) }
        if (cell.heading != null && cell.speedKmh != null && cell.speedKmh > 0) parts += String.format(Locale.getDefault(), "→ %s %.0f km/h", GeoMath.compass8(cell.heading), cell.speedKmh)
        cell.lightningRate?.takeIf { it > 0 }?.let { parts += getString(R.string.experimental_ar_label_lightning, it) }
        if (cell.hail) parts += getString(R.string.storm_log_hail)
        if (cell.gust) parts += getString(R.string.experimental_wind_gusts)
        if (cell.heavyRain) parts += getString(R.string.level_heavy_rain)
        if (cell.mesocyclone) parts += getString(R.string.experimental_native_map_layer_mesocyclones)
        return if (parts.isEmpty()) "" else "\n" + parts.joinToString(" · ")
    }
    private fun alignSun() {
        val point = place
        if (!scene.cameraMode || point == null) { ui.details = getString(R.string.experimental_ar_camera_denied); return }
        val sun = SunAlignment.at(System.currentTimeMillis() / 1_000.0, point) ?: return
        if (sun.elevation <= -0.5) { ui.details = getString(R.string.experimental_ar_sun_fix_night); return }
        scene.markArmed = false; ui.marking = false
        ui.details = getString(R.string.experimental_ar_sun_fix_instructions)
        scene.sunTap = { azimuth, elevation ->
            val currentSun = SunAlignment.at(System.currentTimeMillis() / 1_000.0, point) ?: sun
            val result = SunAlignment.fix(azimuth, elevation, currentSun)
            if (result.correction != null) {
                scene.adjustForSun(result.correction)
                alignmentMessage = getString(R.string.experimental_ar_sun_fix_done, result.correction)
                applyScene()
            } else ui.details = getString(if (result.failure == SunAlignment.Failure.BELOW_HORIZON) R.string.experimental_ar_sun_fix_night else R.string.experimental_ar_sun_fix_missed)
        }
    }
    private fun historyList(): ARStormDialog? {
        val newest = latestStorms.mapNotNull { StormHistory.scan(it.path) }.maxOrNull() ?: return null
        val scans = StormHistory.earlier(newest)
        val format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        return ARStormDialog.Choice(getString(R.string.experimental_history), scans.map { format.format(Date(it * 1_000)) }) { showHistory(scans[it]) }
    }
    private fun showHistory(scan: Long) {
        historyJob?.cancel()
        selectionRevision++; historyScan = scan; historyLoading = true; ui.extrapolate = false
        clouds = emptyList(); applyScene()
        val listed = latestStorms.toList()
        historyJob = lifecycleScope.launch {
            try {
                val result = StormHistoryLoader(feed).load(scan, listed)
                if (!enabled || historyScan != scan) return@launch
                clouds = result.clouds; storms = result.clouds.map { it.storm }
                selection = storms.firstOrNull(); cells = emptyList()
                expectedVolumes = result.available
                historyLoading = false; applyScene()
                if (clouds.isEmpty()) ui.details = getString(R.string.experimental_no_scan)
            } finally { historyLoading = false }
        }
    }
    private fun choose(storm: StormData.Storm) {
        val cell = StormData.strongestCell(storm, storms, cells)
        ui.dialog = ARStormDialog.Storm(
            storm.code,
            getString(R.string.experimental_ar_label_age, ((System.currentTimeMillis() / 1_000.0 - storm.scannedAt).coerceAtLeast(0.0) / 60).toInt()) +
                (cell?.echoTop?.let { String.format(Locale.getDefault(), "\n%.1f km", it / 1_000) } ?: ""),
            onMap = { StormData.mapSearch(storm, cell)?.let { openMap(it) } },
            onShow = {
                if (historyScan != null) { selection = storm; applyScene() }
                else {
                    selectionRevision++; requestedTarget = storm.path
                    manualRefresh?.cancel()
                    manualRefresh = lifecycleScope.launch { refresh() }
                }
            },
        )
    }
}
