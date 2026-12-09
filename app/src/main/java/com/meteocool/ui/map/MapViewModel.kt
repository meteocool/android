package com.meteocool.ui.map

import android.app.Application
import android.content.SharedPreferences
import android.location.Address
import android.location.Geocoder
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.meteocool.app.app
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.location.MeteocoolLocation
import com.meteocool.location.service.LocationProviders
import com.meteocool.preferences.Prefs
import com.meteocool.weather.WeatherData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.IOException
import java.util.Locale

/**
 * The map screen's state: the location button, the page's readiness and the
 * settings the page is shown.
 */
class MapViewModel(application: Application) : AndroidViewModel(application) {

    /** off -> active (show the dot, centre once) -> tracking (follow every fix) -> off. */
    enum class LocationButtonState { OFF, ACTIVE, TRACKING }

    val prefs: Prefs = application.app.prefs

    val locationService = LocationProviders.foreground(application)

    val fixes: LiveData<MeteocoolLocation> = locationService.fixes

    private val _buttonState = MutableLiveData(LocationButtonState.OFF)
    val buttonState: LiveData<LocationButtonState> = _buttonState

    private val _forecast = MutableLiveData<ForecastState>(ForecastState.NoLocation)

    /** What the forecast sheet shows; kept here so it survives the fragment's view. */
    val forecast: LiveData<ForecastState> = _forecast

    private val _place = MutableLiveData<String?>(null)

    /** The name of the place the forecast is for, once the geocoder has found it. */
    val place: LiveData<String?> = _place

    private var forecastJob: Job? = null
    // The geocoder answers on its own thread.
    @Volatile private var placeFix: MeteocoolLocation? = null
    @Volatile private var lookingUpPlace = false
    private var placeAttempt: ForecastRefresh.PlaceLookup? = null

    /** Follow every fix. */
    var autoFocus = false

    /** Centre on the next fix only. */
    var autoFocusOnce = false

    /** Zoom in on the next fix only. */
    var zoomOnce = false

    /** The page has called requestSettings(), so its window functions exist. */
    var pageReady = false

    private val _link = MutableLiveData<String?>(null)

    /** A shared link's search, held until the page is ready to open it. */
    val link: LiveData<String?> = _link

    /**
     * A link opened since the app came to the foreground says where the map
     * looks, so coming back does not centre on the user. Android may deliver
     * the link before or after onStart.
     */
    var linkPlacedView = false

    /** The mode the map page was last loaded in; see [mapUrlStale]. */
    private var pageDetailsMode = prefs.mapDetailsMode

    private val _detailsMode = MutableLiveData(pageDetailsMode)

    /**
     * Whether the page shows its own player and toolbar instead of the forecast sheet. The toolbar button and the
     * Settings switch both write [Prefs.mapDetailsMode]; this follows it. The view reloads the page on a change, as
     * only it can say where the map looks.
     */
    val detailsMode: LiveData<Boolean> = _detailsMode

    /** The mode changed while no view was there to load the page again. */
    val mapUrlStale: Boolean get() = pageDetailsMode != prefs.mapDetailsMode

    private val _mapUrl = MutableLiveData(currentPage())
    val mapUrl: LiveData<String> = _mapUrl

    private val _webSettingsVersion = MutableLiveData(0)

    /** Bumped whenever a setting the page shows changes. */
    val webSettingsVersion: LiveData<Int> = _webSettingsVersion

    // A field, not a lambda at the call site: SharedPreferences holds listeners weakly.
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key in Prefs.WEB_SETTINGS) _webSettingsVersion.value = (_webSettingsVersion.value ?: 0) + 1
        if (key == Prefs.MAP_DETAILS_MODE) _detailsMode.value = prefs.mapDetailsMode
    }

    init {
        prefs.sp.registerOnSharedPreferenceChangeListener(listener)
        // Mode switched deployment.
        viewModelScope.launch { MeteocoolEnvironment.changes.drop(1).collect { reloadMap() } }
    }

    fun setButtonState(state: LocationButtonState) {
        _buttonState.value = state
        if (state == LocationButtonState.OFF) {
            forecastJob?.cancel()
            placeFix = null
            placeAttempt = null
            _place.value = null
            _forecast.value = ForecastState.NoLocation
        } else if (_forecast.value == ForecastState.NoLocation) {
            _forecast.value = ForecastState.Loading
        }
    }

    /**
     * Fetches the forecast for [fix] when [ForecastRefresh] says it is due,
     * and finds the place's name. Only one request runs at a time: the fixes
     * come every few seconds, and a slow answer should not be asked for twice.
     * A failed refresh keeps the older forecast on screen.
     */
    fun refreshForecast(fix: MeteocoolLocation, nowMillis: Long = System.currentTimeMillis()) {
        if (_buttonState.value == LocationButtonState.OFF) return
        lookUpPlace(fix, nowMillis)
        if (forecastJob?.isActive == true) return
        val current = _forecast.value ?: ForecastState.NoLocation
        if (!ForecastRefresh.due(current, fix, nowMillis)) return
        if (current !is ForecastState.Loaded) _forecast.value = ForecastState.Loading
        forecastJob = viewModelScope.launch {
            val forecast = try {
                WeatherData.forecast(getApplication(), fix.latitude, fix.longitude)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "The forecast could not be loaded")
                null
            }
            // Location was turned off while the request ran.
            if (_buttonState.value == LocationButtonState.OFF) return@launch
            _forecast.value = when {
                forecast != null -> ForecastState.Loaded(forecast, fix.latitude, fix.longitude, nowMillis)
                current is ForecastState.Loaded -> current
                else -> ForecastState.Failed
            }
        }
    }

    /**
     * The place's name, for the sheet's sub line, from the system's geocoder.
     * That sends the coordinates to whatever backend the device's geocoder
     * uses, which is why it asks only when the name is missing or the reader
     * has moved on, not on every fix. Without a geocoder the sheet says
     * "Your location".
     */
    private fun lookUpPlace(fix: MeteocoolLocation, nowMillis: Long) {
        val found = placeFix?.takeIf { _place.value != null }?.let { ForecastRefresh.PlaceLookup(it.latitude, it.longitude, nowMillis) }
        if (!ForecastRefresh.placeLookupDue(found, placeAttempt, fix, nowMillis)) return
        if (lookingUpPlace || !Geocoder.isPresent()) return
        lookingUpPlace = true
        // Whatever comes of it, not again for this place at once: a place without a name is asked about once.
        placeAttempt = ForecastRefresh.PlaceLookup(fix.latitude, fix.longitude, nowMillis)
        try {
            Geocoder(getApplication(), Locale.getDefault()).getFromLocation(
                fix.latitude, fix.longitude, 1,
                object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) {
                        lookingUpPlace = false
                        val address = addresses.firstOrNull() ?: return
                        val name = address.locality ?: address.subAdminArea ?: address.adminArea
                        if (name != null && _buttonState.value != LocationButtonState.OFF) {
                            placeFix = fix
                            _place.postValue(name)
                        }
                    }

                    override fun onError(errorMessage: String?) {
                        lookingUpPlace = false
                        Timber.d("No place name: $errorMessage")
                    }
                },
            )
        } catch (e: IOException) {
            lookingUpPlace = false
        } catch (e: IllegalArgumentException) {
            lookingUpPlace = false
        }
    }

    /** Opens a shared link's search in the map, now or once the page is ready. */
    fun openLink(search: String) {
        linkPlacedView = true
        _link.value = search
    }

    /**
     * Opens a flight's link: the map page loaded again in meteoair mode. A
     * reload after it (MapRecovery's, a change of deployment) is the map again.
     */
    fun openFlight(query: String) {
        _mapUrl.value = MapPage.withoutToolbar(MeteocoolEnvironment.current.flightUrl(query))
    }

    fun linkOpened() {
        _link.value = null
    }

    /** Loads the map again: after a failure, and after the environment changed. */
    fun reloadMap() {
        _mapUrl.value = currentPage()
    }

    /** Every address the map loads, the first and a retry included, without the page's own player unless details mode wants it. */
    private fun currentPage(): String {
        pageDetailsMode = prefs.mapDetailsMode
        return MapPage.forMode(MeteocoolEnvironment.currentMapUrl, pageDetailsMode)
    }

    /** `window.settings.injectSettings()` takes these keys. */
    fun webSettings(): Map<String, Any> = mapOf(
        "mapRotation" to prefs.mapRotate,
        "radarColorMapping" to prefs.radarColorMapping,
        "mapBaseLayer" to prefs.baseLayer,
        "experimentalFeatures" to (MeteocoolEnvironment.current == MeteocoolEnvironment.STAGING),
    )

    override fun onCleared() {
        super.onCleared()
        prefs.sp.unregisterOnSharedPreferenceChangeListener(listener)
        locationService.stop()
    }
}
