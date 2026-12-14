package com.meteocool.widgets

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.location.Geocoder
import android.location.Address
import android.os.Build
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.RemoteViews
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.ArrayRes
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.meteocool.R
import com.meteocool.app.app
import com.meteocool.databinding.ActivityWidgetConfigBinding
import com.meteocool.databinding.ItemWidgetOptionBinding
import com.meteocool.databinding.ItemWidgetPlaceBinding
import com.meteocool.location.service.LocationProviders
import com.meteocool.permissions.PermUtils
import com.meteocool.preferences.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import java.io.IOException
import java.util.Locale

/**
 * A widget's setup, which the launcher opens when one is added and the gear on
 * the widget opens later. It looks and works like Settings; nothing applies
 * until Save, as closing it has to leave a new widget unadded.
 */
class WidgetConfigActivity : AppCompatActivity() {
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var kind: WidgetKind
    private lateinit var config: WidgetConfig
    private lateinit var binding: ActivityWidgetConfigBinding
    private var saveAfterPermission = false
    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (saveAfterPermission) { saveAfterPermission = false; saveWidget() } else refreshLocation()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(widgetId)?.provider
        kind = RainWidgetProvider.kind(provider?.className) ?: run { finish(); return }
        config = WidgetConfig.decode(savedInstanceState?.getString("config")) ?: WidgetStore.load(this, widgetId)
            ?: WidgetConfig(range = if (kind == WidgetKind.PLACES) WidgetRange.HOUR else WidgetRange.TWO_HOURS)

        binding = ActivityWidgetConfigBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            view.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            insets
        }
        binding.toolbar.setTitle(kind.title)
        binding.toolbar.setNavigationOnClickListener { finish() }
        setUpPlaces()
        setUpOptions()
        binding.save.setOnClickListener {
            if (config.places.isEmpty()) addPlace(WidgetPlace("current"))
            if (config.places.any { it.current } && !PermUtils.isLocationPermissionGranted(this)) {
                saveAfterPermission = true
                permission.launch(PermUtils.LOCATION_PERMISSIONS)
            } else saveWidget()
        }
    }

    override fun onResume() {
        super.onResume()
        // Location access may have changed in the system settings meanwhile.
        if (::binding.isInitialized) showPlaces()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::config.isInitialized) outState.putString("config", WidgetConfig.encode(config))
        super.onSaveInstanceState(outState)
    }

    /* ---- places --------------------------------------------------------- */

    private fun setUpPlaces() {
        binding.currentLocation.setOnClickListener {
            addPlace(WidgetPlace("current"))
            if (!PermUtils.isLocationPermissionGranted(this)) permission.launch(PermUtils.LOCATION_PERMISSIONS)
            else refreshLocation()
        }
        binding.locationAccess.setOnClickListener { startActivity(PermUtils.appSettingsIntent(this)) }
        binding.query.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) search()
            action == EditorInfo.IME_ACTION_SEARCH
        }
        binding.query.doAfterTextChanged { binding.search.error = null }
        binding.search.setStartIconOnClickListener { search() }
        showPlaces()
    }

    private fun search() {
        val text = binding.query.text.toString().trim()
        if (text.isEmpty() || binding.progress.isVisible) return
        WindowInsetsCompat.Type.ime().let { ViewCompat.getWindowInsetsController(binding.query)?.hide(it) }
        binding.progress.isVisible = true
        lifecycleScope.launch {
            val results = searchPlaces(text)
            binding.progress.isInvisible = true
            if (results.isNullOrEmpty()) {
                binding.search.error = getString(if (results == null) R.string.widget_search_failed else R.string.widget_search_empty)
            } else {
                MaterialAlertDialogBuilder(this@WidgetConfigActivity).setTitle(R.string.widget_choose_place)
                    .setItems(results.map { it.name }.toTypedArray()) { _, index ->
                        binding.query.text = null
                        binding.query.clearFocus()
                        addPlace(results[index])
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }
    }

    private fun addPlace(place: WidgetPlace) {
        val places = config.places
        config = config.copy(places = when {
            kind != WidgetKind.PLACES -> listOf(place)
            place in places || places.size >= WidgetConfig.MAX_PLACES -> places
            else -> places + place
        })
        showPlaces()
    }

    private fun showPlaces() {
        val places = config.places
        binding.places.removeAllViews()
        places.forEach { place ->
            val row = ItemWidgetPlaceBinding.inflate(layoutInflater, binding.places, true)
            val name = if (place.current) getString(R.string.widget_current_location) else place.name
            row.icon.setImageResource(if (place.current) R.drawable.ic_location_active else R.drawable.ic_place)
            row.name.text = name
            // The other widgets always show one place: picking another replaces it.
            row.remove.isVisible = kind == WidgetKind.PLACES
            row.remove.contentDescription = getString(R.string.widget_remove) + ": " + name
            row.remove.setOnClickListener {
                config = config.copy(places = config.places - place)
                showPlaces()
            }
        }
        val room = kind != WidgetKind.PLACES || places.size < WidgetConfig.MAX_PLACES
        binding.search.isEnabled = room
        val current = places.any { it.current }
        binding.currentLocation.isVisible = room && !current
        binding.backgroundLocation.isVisible = current && !PermUtils.isBackgroundLocationPermissionGranted(this)
    }

    /* ---- options -------------------------------------------------------- */

    private fun setUpOptions() {
        if (kind == WidgetKind.FORECAST || kind == WidgetKind.PLACES) {
            option(R.string.widget_range, R.array.widget_ranges, { range.ordinal }) { copy(range = WidgetRange.entries[it]) }
        }
        if (kind == WidgetKind.RADAR) {
            option(R.string.widget_area, R.array.widget_areas, { WidgetConfig.zooms.indexOf(zoom) }) { copy(zoom = WidgetConfig.zooms[it]) }
            option(R.string.widget_overlay, R.array.widget_overlays, { overlay }) { copy(overlay = it) }
        }
        if (kind == WidgetKind.CLOCK) {
            option(R.string.widget_dial, R.array.widget_dials, { dialHours - 1 }) { copy(dialHours = it + 1) }
        }
        // The first entry, "as in the app", is no threshold of the widget's own.
        option(R.string.widget_intensity, R.array.widget_intensities, { Prefs.INTENSITIES.indexOf(threshold) + 1 }) {
            copy(threshold = Prefs.INTENSITIES.getOrNull(it - 1))
        }
    }

    /** A row with what is picked under its [title]; a tap opens the [entries], and a pick there closes them. */
    private fun option(
        @StringRes title: Int,
        @ArrayRes entries: Int,
        selected: WidgetConfig.() -> Int,
        pick: WidgetConfig.(Int) -> WidgetConfig,
    ) {
        val names = resources.getStringArray(entries)
        val row = ItemWidgetOptionBinding.inflate(layoutInflater, binding.options, true)
        row.title.setText(title)
        row.value.text = names[config.selected().coerceAtLeast(0)]
        row.root.setOnClickListener {
            MaterialAlertDialogBuilder(this).setTitle(title)
                .setSingleChoiceItems(names, config.selected()) { dialog, index ->
                    config = config.pick(index)
                    row.value.text = names[index]
                    dialog.dismiss()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    /* ---- saving --------------------------------------------------------- */

    private fun refreshLocation() {
        lifecycleScope.launch {
            LocationProviders.currentLocation(this@WidgetConfigActivity)?.let { app.prefs.saveLastLocation(it) }
        }
    }

    private fun saveWidget() {
        binding.save.isEnabled = false
        binding.progress.isVisible = true
        lifecycleScope.launch {
            if (config.places.any { it.current } && PermUtils.isLocationPermissionGranted(this@WidgetConfigActivity) &&
                app.prefs.lastLocation(300_000) == null) {
                withTimeoutOrNull(15_000) { LocationProviders.currentLocation(this@WidgetConfigActivity) }
                    ?.let { app.prefs.saveLastLocation(it) }
            }
            // A new widget so far asks to be set up, and its first forecast can take a moment.
            val manager = AppWidgetManager.getInstance(this@WidgetConfigActivity)
            if (WidgetStore.load(this@WidgetConfigActivity, widgetId) == null) manager.getAppWidgetInfo(widgetId)?.let {
                manager.updateAppWidget(widgetId, RemoteViews(packageName, it.initialLayout))
            }
            WidgetStore.save(this@WidgetConfigActivity, widgetId, config)
            RainWidgetProvider.schedule(this@WidgetConfigActivity, delayFirst = true)
            RainWidgetProvider.refresh(this@WidgetConfigActivity, widgetId, requireNetwork = false)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
            finish()
        }
    }

    private suspend fun searchPlaces(query: String): List<WidgetPlace>? {
        if (!Geocoder.isPresent()) return null
        return try {
            val addresses = withTimeoutOrNull(15_000) {
                val geocoder = Geocoder(this@WidgetConfigActivity, Locale.getDefault())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) geocoder.search(query) else geocoder.searchBlocking(query)
            } ?: return null
            addresses.mapNotNull { address ->
                if (!address.hasLatitude() || !address.hasLongitude()) return@mapNotNull null
                val name = listOfNotNull(address.locality ?: address.featureName, address.adminArea, address.countryName)
                    .distinct().joinToString(", ").ifBlank { query }.take(200)
                WidgetPlace(name, address.latitude, address.longitude).takeIf { it.valid() }
            }.distinct()
        } catch (_: IllegalArgumentException) { null } catch (_: SecurityException) { null }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun Geocoder.search(query: String): List<Address>? = suspendCancellableCoroutine { continuation ->
        getFromLocationName(query, 5, object : Geocoder.GeocodeListener {
            override fun onGeocode(addresses: MutableList<Address>) {
                if (continuation.isActive) continuation.resume(addresses)
            }
            override fun onError(errorMessage: String?) {
                if (continuation.isActive) continuation.resume(null)
            }
        })
    }

    /** Before Android 13 the geocoder only answers on the calling thread. */
    @Suppress("DEPRECATION")
    private suspend fun Geocoder.searchBlocking(query: String): List<Address>? = runInterruptible(Dispatchers.IO) {
        try { getFromLocationName(query, 5) } catch (_: IOException) { null }
    }
}
