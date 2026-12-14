package com.meteocool.weather

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.meteocool.R
import com.meteocool.location.service.LocationProviders
import com.meteocool.permissions.PermUtils
import com.meteocool.ui.components.CenteredColumn
import com.meteocool.ui.components.ContentWidth
import com.meteocool.ui.components.Screen
import com.meteocool.ui.theme.setScreen
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class RainStatusActivity : ComponentActivity() {
    private var status by mutableStateOf("")
    private var loading: Job? = null
    private val location = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreen {
            Screen(stringResource(R.string.rain_monitor), onLeave = ::finish, large = true) { insets ->
                CenteredColumn(Modifier.verticalScroll(rememberScrollState()).padding(insets).padding(16.dp)) {
                    val width = Modifier.widthIn(max = ContentWidth).fillMaxWidth()
                    Text(
                        status, width.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(stringResource(R.string.rain_monitor_help), width, style = MaterialTheme.typography.bodyLarge)
                    Button(::askAndRefresh, width) { Text(stringResource(R.string.rain_refresh)) }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) { refresh(); delay(60_000) }
            }
        }
    }

    override fun onStop() {
        loading?.cancel()
        super.onStop()
    }

    private fun askAndRefresh() {
        if (PermUtils.isLocationPermissionGranted(this)) refresh() else location.launch(PermUtils.LOCATION_PERMISSIONS)
    }

    private fun refresh() {
        loading?.cancel()
        loading = lifecycleScope.launch {
            status = getString(R.string.rain_checking)
            val fix = LocationProviders.currentLocation(this@RainStatusActivity)
            val forecast = fix?.takeIf { System.currentTimeMillis() - it.timeMillis in 0..60_000 && it.accuracy in 0f..1000f }
                ?.let { WeatherData.forecast(this@RainStatusActivity, it.latitude, it.longitude) }
            status = forecast?.let { RainText.summary(this@RainStatusActivity, it) } ?: getString(R.string.rain_unavailable)
        }
    }
}
