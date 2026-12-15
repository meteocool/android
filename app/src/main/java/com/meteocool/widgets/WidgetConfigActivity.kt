package com.meteocool.widgets

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.location.Address
import android.location.Geocoder
import android.os.Build
import android.os.Bundle
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.meteocool.R
import com.meteocool.app.app
import com.meteocool.location.service.LocationProviders
import com.meteocool.permissions.PermUtils
import com.meteocool.ui.theme.setScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume

/**
 * A widget's setup, which the launcher opens when one is added and the gear on
 * the widget opens later. It looks and works like Settings; nothing applies
 * until Save, as closing it has to leave a new widget unadded.
 */
class WidgetConfigActivity : ComponentActivity() {
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var kind: WidgetKind
    private var config by mutableStateOf(WidgetConfig())
    private var saveAfterPermission = false
    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (saveAfterPermission) { saveAfterPermission = false; saveWidget() } else refreshLocation()
    }

    /** What the setup is doing, and what came of the last search. */
    private var searching by mutableStateOf(false)
    private var saving by mutableStateOf(false)
    private var found by mutableStateOf(emptyList<WidgetPlace>())
    @get:StringRes private var searchError by mutableStateOf<Int?>(null)

    /** The current place only follows the phone while the app is closed with location "all the time". */
    private var followsInBackground by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(widgetId)?.provider
        kind = RainWidgetProvider.kind(provider?.className) ?: run { finish(); return }
        config = WidgetConfig.decode(savedInstanceState?.getString("config")) ?: WidgetStore.load(this, widgetId)
            ?: WidgetConfig(range = if (kind == WidgetKind.PLACES) WidgetRange.HOUR else WidgetRange.TWO_HOURS)
        setScreen {
            WidgetConfigScreen(
                kind, config, found, searchError,
                busy = searching || saving,
                canSave = !saving,
                followsInBackground = followsInBackground,
                onConfig = { config = it },
                onSearch = ::search,
                onQueryChanged = { searchError = null },
                onPicked = { place -> found = emptyList(); place?.let(::addPlace) },
                onCurrentLocation = ::addCurrentLocation,
                onLocationAccess = { startActivity(PermUtils.appSettingsIntent(this)) },
                onLeave = ::finish,
                onSave = ::save,
            )
        }
    }

    override fun onResume() {
        super.onResume()
        // Location access may have changed in the system settings meanwhile.
        followsInBackground = PermUtils.isBackgroundLocationPermissionGranted(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("config", WidgetConfig.encode(config))
        super.onSaveInstanceState(outState)
    }

    /* ---- places --------------------------------------------------------- */

    private fun addCurrentLocation() {
        addPlace(WidgetPlace("current"))
        if (!PermUtils.isLocationPermissionGranted(this)) permission.launch(PermUtils.LOCATION_PERMISSIONS)
        else refreshLocation()
    }

    private fun search(query: String) {
        val text = query.trim()
        if (text.isEmpty() || searching || saving) return
        searching = true
        lifecycleScope.launch {
            val results = searchPlaces(text)
            searching = false
            if (results.isNullOrEmpty()) searchError = if (results == null) R.string.widget_search_failed else R.string.widget_search_empty
            else found = results
        }
    }

    /** Only the list of places shows several; the others always show one, so another replaces it. */
    private fun addPlace(place: WidgetPlace) {
        val places = config.places
        config = config.copy(places = when {
            kind != WidgetKind.PLACES -> listOf(place)
            place in places || places.size >= WidgetConfig.MAX_PLACES -> places
            else -> places + place
        })
    }

    /* ---- saving --------------------------------------------------------- */

    private fun refreshLocation() {
        lifecycleScope.launch {
            LocationProviders.currentLocation(this@WidgetConfigActivity)?.let { app.prefs.saveLastLocation(it) }
        }
    }

    private fun save() {
        if (config.places.isEmpty()) addPlace(WidgetPlace("current"))
        if (config.places.any { it.current } && !PermUtils.isLocationPermissionGranted(this)) {
            saveAfterPermission = true
            permission.launch(PermUtils.LOCATION_PERMISSIONS)
        } else saveWidget()
    }

    private fun saveWidget() {
        saving = true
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
