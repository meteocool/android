package com.meteocool.preferences

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.net.toUri
import com.meteocool.BuildConfig
import com.meteocool.R
import com.meteocool.permissions.PermUtils
import com.meteocool.ui.theme.setScreen
import timber.log.Timber

/**
 * Settings, a screen of its own over the map ([SettingsScreen]). What needs
 * an activity is here: asking for permissions, and leaving for other apps.
 */
class SettingsActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_PAGE = "page"

        /** Settings, with one of its pages open straight away. */
        fun intent(context: Context, page: SettingsPage? = null): Intent =
            Intent(context, SettingsActivity::class.java).putExtra(EXTRA_PAGE, page?.key)

        private const val SUPPORT_EMAIL = "support@meteocool.com"
    }

    private val viewModel: SettingsViewModel by viewModels()

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted && PermUtils.areNotificationsEnabled(this)) enableAlertsWithLocation()
            else viewModel.dialog = SettingsDialog.ALERTS_BLOCKED
        }

    private val alertsLocationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            if (grants.values.any { it }) requestBackgroundLocation()
            else viewModel.dialog = SettingsDialog.ALERTS_BLOCKED
        }

    private val backgroundLocationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.register() }

    private val autoZoomLocationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val granted = grants.values.any { it }
            viewModel.setAutoZoom(granted)
            if (!granted) viewModel.dialog = SettingsDialog.LOCATION_BLOCKED
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = SettingsPage.entries.firstOrNull { it.key == intent.getStringExtra(EXTRA_PAGE) }
        setScreen {
            SettingsScreen(
                viewModel, page,
                onLeave = ::finish,
                onAlerts = ::setAlerts,
                onAutoZoom = ::setAutoZoom,
                onBackgroundLocation = { backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) },
                onAppSettings = { startActivity(PermUtils.appSettingsIntent(this)) },
                onFeedback = ::writeFeedback,
                onOpen = { url -> launch(Intent(Intent.ACTION_VIEW, url.toUri())) },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        // Permissions may have changed in system settings meanwhile.
        viewModel.refresh()
    }

    /** On: notifications first, then location, then location while the app is closed. */
    private fun setAlerts(on: Boolean) {
        when {
            !on -> viewModel.disableAlerts()
            PermUtils.needsNotificationPermission(this) ->
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            !PermUtils.areNotificationsEnabled(this) -> viewModel.dialog = SettingsDialog.ALERTS_BLOCKED
            else -> enableAlertsWithLocation()
        }
    }

    private fun enableAlertsWithLocation() {
        viewModel.enableAlerts()
        if (PermUtils.isLocationPermissionGranted(this)) requestBackgroundLocation()
        else alertsLocationLauncher.launch(PermUtils.LOCATION_PERMISSIONS)
    }

    private fun requestBackgroundLocation() {
        if (PermUtils.needsBackgroundLocationPermission(this)) viewModel.dialog = SettingsDialog.BACKGROUND_LOCATION
        else viewModel.register()
    }

    private fun setAutoZoom(on: Boolean) {
        if (on && !PermUtils.isLocationPermissionGranted(this)) autoZoomLocationLauncher.launch(PermUtils.LOCATION_PERMISSIONS)
        else viewModel.setAutoZoom(on)
    }

    private fun writeFeedback() = launch(
        Intent(Intent.ACTION_SENDTO, "mailto:".toUri())
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(SUPPORT_EMAIL))
            .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.feedback_subject, BuildConfig.VERSION_NAME))
            .putExtra(Intent.EXTRA_TEXT, getString(R.string.feedback_body))
    )

    private fun launch(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Timber.w("No app for ${intent.data?.scheme}")
        }
    }
}
