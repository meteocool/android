package com.meteocool.ui.onboarding

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.meteocool.app.app
import com.meteocool.permissions.PermUtils
import com.meteocool.push.PushSupport
import com.meteocool.ui.MeteocoolActivity
import com.meteocool.ui.theme.setScreen

/**
 * First start: what meteocool is, then location, then rain alerts. Location
 * comes first so the "all the time" upgrade alerts need builds on it. Every
 * page can be skipped, and a skip or a denial still completes onboarding.
 */
class OnboardingActivity : ComponentActivity() {

    private companion object {
        const val STATE_PAGE = "page"
    }

    // F-Droid builds cannot receive pushes, so they have no alerts page.
    private val pages = if (PushSupport.available) OnboardingPage.entries else OnboardingPage.entries - OnboardingPage.ALERTS
    private var index by mutableIntStateOf(0)

    /** The last question, on location while the app is closed. */
    private var askingForBackground by mutableStateOf(false)

    private val locationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { advance() }

    private val notificationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            app.prefs.notification = granted && PermUtils.areNotificationsEnabled(this)
            if (app.prefs.notification) app.registration.checkCoverageAfterRegistration()
            advance()
        }

    private val backgroundLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { complete() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        index = savedInstanceState?.getInt(STATE_PAGE) ?: 0
        setScreen {
            OnboardingScreen(
                page = pages[index],
                canGoBack = index > 0,
                askingForBackground = askingForBackground,
                onPrimary = ::primaryAction,
                onSkip = ::advance,
                onBack = { index-- },
                onBackground = { allowed ->
                    askingForBackground = false
                    if (allowed) backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) else complete()
                },
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_PAGE, index)
    }

    private fun primaryAction() {
        when (pages[index]) {
            OnboardingPage.WELCOME -> advance()
            OnboardingPage.LOCATION ->
                if (PermUtils.isLocationPermissionGranted(this)) advance()
                else locationLauncher.launch(PermUtils.LOCATION_PERMISSIONS)
            OnboardingPage.ALERTS ->
                if (PermUtils.needsNotificationPermission(this)) {
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    app.prefs.notification = PermUtils.areNotificationsEnabled(this)
                    advance()
                }
        }
    }

    private fun advance() {
        if (index < pages.lastIndex) index++ else finishOnboarding()
    }

    /** Alerts while the app is closed need location "all the time", which Android asks for separately. */
    private fun finishOnboarding() {
        val needsBackground = app.prefs.notification &&
            PermUtils.isLocationPermissionGranted(this) &&
            PermUtils.needsBackgroundLocationPermission(this)
        if (needsBackground) askingForBackground = true else complete()
    }

    private fun complete() {
        app.prefs.onboardingDone = true
        if (app.prefs.notification) app.registration.refreshRegistration()
        // With the shared link that opened the app, if one did.
        startActivity(Intent(this, MeteocoolActivity::class.java).setAction(intent.action).setData(intent.data))
        finish()
    }
}
