package com.meteocool.ui

import android.app.Dialog
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.commitNow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.meteocool.R
import com.meteocool.app.app
import com.meteocool.databinding.ActivityMeteocoolBinding
import com.meteocool.location.LocationPermissionWarning
import com.meteocool.notifications.AlertFeed
import com.meteocool.notifications.AlertHistory
import com.meteocool.notifications.Notifications
import com.meteocool.preferences.Prefs
import com.meteocool.preferences.SettingsTabFragment
import com.meteocool.ui.alerts.AlertsFragment
import com.meteocool.ui.map.MapViewModel
import com.meteocool.ui.map.nativemap.NativeMapFragment
import com.meteocool.ui.map.SharedLink
import com.meteocool.ui.map.WebFragment
import com.meteocool.ui.onboarding.OnboardingActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The app's three tabs over a bottom navigation bar: the map, the alerts and the settings.
 *
 * The map owns a WebView, so it is added once and only hidden and shown, never replaced; the other
 * two are added the first time they are opened and then likewise. The selected tab survives
 * recreation, and back leads from Alerts and Settings to the map before it leaves the app.
 */
class MeteocoolActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMeteocoolBinding

    private val mapViewModel: MapViewModel by viewModels()

    private var selectedTab = R.id.tab_map
    private var badgeLoad: Job? = null

    private var locationWarning: Dialog? = null
    private var acknowledgedNotificationTap = false

    /** The location warning is over the map. */
    val coversMap: Boolean
        get() = locationWarning?.isShowing == true

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // A shared link comes here directly, past SplashActivity's check;
        // onboarding hands it back when it is done.
        if (!app.prefs.onboardingDone) {
            startActivity(Intent(this, OnboardingActivity::class.java).setAction(intent.action).setData(intent.data))
            finish()
            return
        }
        binding = ActivityMeteocoolBinding.inflate(layoutInflater)
        setContentView(binding.root)
        withholdBottomInset()

        selectedTab = savedInstanceState?.getInt(STATE_TAB)?.takeIf { it in TABS } ?: R.id.tab_map
        // Before the listeners: selecting the item the bar already shows would count as reselecting it.
        binding.bottomNav.selectedItemId = selectedTab
        showTab(selectedTab)
        binding.bottomNav.setOnItemSelectedListener {
            showTab(it.itemId)
            true
        }
        binding.bottomNav.setOnItemReselectedListener {
            if (it.itemId != R.id.tab_map) return@setOnItemReselectedListener
            when (val map = mapFragment()) {
                is WebFragment -> map.reselected()
                is NativeMapFragment -> map.reselected()
            }
        }
        app.prefs.sp.registerOnSharedPreferenceChangeListener(mapSwitch)
        lifecycleScope.launch {
            // Collected again on every start, so the badge is current on resume too.
            // And when the Alerts tab has moved the seen mark on, which it does after the tab switch that shows it.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(AlertHistory.changes, AlertHistory.seenChanges) { _, _ -> }.collect { refreshBadge() }
            }
        }

        val back = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    selectedTab == R.id.tab_settings && settingsTab()?.goBack() == true -> Unit
                    selectedTab != R.id.tab_map -> selectTab(R.id.tab_map)
                    mapGoBack() -> Unit
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, back)

        if (savedInstanceState == null) {
            handleNotificationTap(intent)
            handleSharedLink(intent)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_TAB, selectedTab)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleNotificationTap(intent)
        handleSharedLink(intent)
    }

    private fun handleNotificationTap(intent: Intent?) {
        if (Notifications.isFromNotification(intent)) {
            selectTab(R.id.tab_map)
            acknowledgedNotificationTap = true
            app.registration.acknowledge("notification")
        }
    }

    /** A shared map link or a flight's link (App Links on app.meteocool.com); anything else is ignored. */
    private fun handleSharedLink(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        SharedLink.flight(intent.dataString)?.let {
            selectTab(R.id.tab_map)
            mapViewModel.openFlight(it)
            return
        }
        SharedLink.search(intent.dataString)?.let {
            selectTab(R.id.tab_map)
            mapViewModel.openLink(it)
        }
    }

    /**
     * The tabs end where the navigation bar begins, so they are handed the system insets without the
     * navigation bar's bottom: the bar pads itself for it, and a tab must not pad for it twice.
     */
    private fun withholdBottomInset() {
        val navigationBars = WindowInsetsCompat.Type.navigationBars()
        ViewCompat.setOnApplyWindowInsetsListener(binding.tabs) { _, insets ->
            // With the bar gone (a flight) the tab is the whole screen and keeps the navigation bar's inset.
            if (!binding.bottomNav.isVisible) return@setOnApplyWindowInsetsListener insets
            val bars = insets.getInsets(navigationBars)
            val permanent = insets.getInsetsIgnoringVisibility(navigationBars)
            WindowInsetsCompat.Builder(insets)
                .setInsets(navigationBars, Insets.of(bars.left, bars.top, bars.right, 0))
                .setInsetsIgnoringVisibility(navigationBars, Insets.of(permanent.left, permanent.top, permanent.right, 0))
                .build()
        }
    }

    private fun tag(tab: Int) = when (tab) {
        R.id.tab_alerts -> TAG_ALERTS
        R.id.tab_settings -> TAG_SETTINGS
        else -> TAG_MAP
    }

    private fun mapFragment(): Fragment? = supportFragmentManager.findFragmentByTag(TAG_MAP)

    private fun mapGoBack(): Boolean = when (val map = mapFragment()) {
        is WebFragment -> map.goBack()
        is NativeMapFragment -> map.goBack()
        else -> false
    }

    /**
     * Switching the experimental native map drops the map tab's fragment; the next time the map is
     * shown it is added again as the kind the switch now asks for. Switched from Settings, so the
     * map is hidden and nothing is lost but its place.
     */
    private val mapSwitch = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != Prefs.NATIVE_MAP) return@OnSharedPreferenceChangeListener
        val map = mapFragment() ?: return@OnSharedPreferenceChangeListener
        val wanted = app.prefs.nativeMap
        if ((map is NativeMapFragment) == wanted) return@OnSharedPreferenceChangeListener
        supportFragmentManager.commitNow { remove(map) }
        if (selectedTab == R.id.tab_map) showTab(R.id.tab_map)
    }

    override fun onDestroy() {
        if (::binding.isInitialized) app.prefs.sp.unregisterOnSharedPreferenceChangeListener(mapSwitch)
        super.onDestroy()
    }

    private fun settingsTab(): SettingsTabFragment? = supportFragmentManager.findFragmentByTag(TAG_SETTINGS) as? SettingsTabFragment

    /**
     * Shows [tab], adding its fragment the first time; the others are hidden, which keeps their state.
     *
     * Hidden is not paused: a hidden fragment stays RESUMED, so its lifecycle-bound work (the map's
     * clocks, its location and playback, the screenshot watch) would go on under another tab. Only the
     * shown tab is RESUMED. The others are held at the state their view can live in: the map's WebView
     * and the alerts' list stay, as STARTED; Settings goes down to CREATED, which drops its view and
     * with it the two-pane list's back callback, which a started view would keep registered and which
     * would take Back on the other tabs. The maximum is part of the fragment's saved state, and this
     * runs again on recreation.
     */
    private fun showTab(tab: Int) {
        selectedTab = tab
        supportFragmentManager.commitNow {
            setReorderingAllowed(true)
            TABS.filter { it != tab }.forEach { other ->
                supportFragmentManager.findFragmentByTag(tag(other))?.let {
                    hide(it)
                    setMaxLifecycle(it, if (other == R.id.tab_settings) Lifecycle.State.CREATED else Lifecycle.State.STARTED)
                }
            }
            val shown = supportFragmentManager.findFragmentByTag(tag(tab))
            if (shown == null) {
                val added = newTab(tab)
                add(R.id.tabs, added, tag(tab))
                setMaxLifecycle(added, Lifecycle.State.RESUMED)
            } else {
                show(shown)
                setMaxLifecycle(shown, Lifecycle.State.RESUMED)
            }
        }
        refreshBadge()
    }

    private fun newTab(tab: Int): Fragment = when (tab) {
        R.id.tab_alerts -> AlertsFragment()
        R.id.tab_settings -> SettingsTabFragment()
        else -> if (app.prefs.nativeMap) NativeMapFragment() else WebFragment()
    }

    /** Selects [tab] through the bar, which moves its indicator; the tab already selected stays as it is. */
    private fun selectTab(tab: Int) {
        if (selectedTab != tab) binding.bottomNav.selectedItemId = tab
    }

    /**
     * Shows or hides the bottom bar; the map hides it for the flight game, which takes the whole screen.
     * Without the bar no tab can be switched to, so a flight cannot end up over another tab. The tabs
     * are handed their insets again, as they differ by the bar's inset.
     */
    fun setTabsVisible(visible: Boolean) {
        if (binding.bottomNav.isVisible == visible) return
        binding.bottomNav.isVisible = visible
        ViewCompat.requestApplyInsets(binding.root)
    }

    /** For the Alerts tab: a tapped alert opens the map. */
    fun showMap() = selectTab(R.id.tab_map)

    fun openSettings() = selectTab(R.id.tab_settings)

    fun openDataLicences() {
        selectTab(R.id.tab_settings)
        settingsTab()?.showRoot("data_sources")
    }

    /** The Alerts tab's badge counts the alerts not yet seen; while that tab is open nothing is unseen. */
    private fun refreshBadge() {
        badgeLoad?.cancel()
        if (selectedTab == R.id.tab_alerts) {
            binding.bottomNav.removeBadge(R.id.tab_alerts)
            return
        }
        val context = applicationContext
        badgeLoad = lifecycleScope.launch {
            val count = withContext(Dispatchers.IO) {
                AlertFeed.unseenCount(AlertHistory.load(context), context.app.prefs.alertsSeenUntil)
            }
            if (count > 0) binding.bottomNav.getOrCreateBadge(R.id.tab_alerts).number = count
            else binding.bottomNav.removeBadge(R.id.tab_alerts)
        }
    }

    override fun onStart() {
        super.onStart()
        app.registration.refreshAuthorization()
    }

    override fun onResume() {
        super.onResume()
        // Being in the app counts as having seen the alert.
        Notifications.clearAll(this)
        if (acknowledgedNotificationTap) {
            acknowledgedNotificationTap = false
        } else if (app.prefs.pushToken != null) {
            app.registration.acknowledge("foreground")
        }
        if (locationWarning?.isShowing != true) {
            locationWarning = LocationPermissionWarning.showIfNeeded(this)
        }
    }

    private companion object {
        const val STATE_TAB = "tab"
        const val TAG_MAP = "tab_map"
        const val TAG_ALERTS = "tab_alerts"
        const val TAG_SETTINGS = "tab_settings"
        val TABS = listOf(R.id.tab_map, R.id.tab_alerts, R.id.tab_settings)
    }
}
