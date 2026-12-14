package com.meteocool.preferences

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.LayoutInflater
import android.view.View
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.core.os.ConfigurationCompat
import androidx.core.net.toUri
import androidx.core.text.inSpans
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import com.meteocool.BuildConfig
import com.meteocool.R
import com.meteocool.app.app
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.permissions.PermUtils
import com.meteocool.push.PushSupport
import com.meteocool.notifications.AlertMute
import com.meteocool.location.service.LocationProviders
import com.meteocool.weather.WeatherData
import com.meteocool.weather.RainForecast
import com.meteocool.weather.RainStatusActivity
import com.meteocool.weather.WeatherTools
import com.meteocool.stormlog.StormLogActivity
import com.meteocool.experimental.FlashToBangActivity
import com.meteocool.experimental.ARStormActivity
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * The settings, in [SettingsActivity]: rain alerts, the map's
 * appearance and about, which leads to the data sources the map credits
 * ([DataSourcesFragment]) and the software licences ([LicencesFragment]).
 */
class SettingsFragment : PreferenceFragmentCompat() {

    companion object {
        /**
         * A preference key: the fragment shows only the section (top-level
         * category) holding it, a tablet's detail pane. Without it, all of them.
         */
        const val ARG_SECTION = "section"

        /**
         * The pages of their own under Settings, by the key of the preference
         * that opens them. Set here and not as `app:fragment` in
         * root_preferences.xml: the release build renames classes, and a name
         * written in XML then finds nothing.
         */
        val SUB_PAGES: Map<String, String> = mapOf(
            "data_sources" to DataSourcesFragment::class.java.name,
            "licences" to LicencesFragment::class.java.name,
        )

        private const val GITHUB_URL = "https://github.com/meteocool/android"
        private const val PRIVACY_URL = "https://meteocool.com/privacy.html"
        private const val SUPPORT_EMAIL = "support@meteocool.com"
    }

    private val prefs get() = requireContext().app.prefs
    private val registration get() = requireContext().app.registration

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted && PermUtils.areNotificationsEnabled(requireContext())) enableAlertsWithLocation()
            else showPermissionHelp()
        }

    private val alertsLocationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            if (grants.values.any { it }) requestBackgroundLocation() else showPermissionHelp()
        }

    private val backgroundLocationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            registration.refreshRegistration()
            updateNotificationsFooter()
        }

    private val autoZoomLocationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val granted = grants.values.any { it }
            findPreference<SwitchPreferenceCompat>(Prefs.MAP_ZOOM)?.isChecked = granted
            if (!granted) showLocationHelp()
        }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.root_preferences, rootKey)

        findPreference<PreferenceCategory>("notifications_category")?.isVisible = PushSupport.available
        setUpNotifications()
        setUpMap()
        setUpAbout()
        findPreference<Preference>("rain_status")?.setOnPreferenceClickListener { startActivity(Intent(requireContext(), RainStatusActivity::class.java)); true }
        findPreference<Preference>("storm_log")?.setOnPreferenceClickListener { startActivity(Intent(requireContext(), StormLogActivity::class.java)); true }
        findPreference<Preference>("flash_bang")?.setOnPreferenceClickListener { startActivity(Intent(requireContext(), FlashToBangActivity::class.java)); true }
        findPreference<Preference>("ar_storm")?.setOnPreferenceClickListener { startActivity(Intent(requireContext(), ARStormActivity::class.java)); true }
        findPreference<PreferenceCategory>("weather_tools")?.isVisible = WeatherTools.ENABLED
        arguments?.getString(ARG_SECTION)?.let { showOnlySection(it) }
    }

    /** Hides every top-level entry but the one holding [key]; the logo goes too, as the sections list shows it. */
    private fun showOnlySection(key: String) {
        val screen = preferenceScreen
        var section: Preference = findPreference(key) ?: return
        while (section.parent != null && section.parent !== screen) section = section.parent!!
        for (i in 0 until screen.preferenceCount) {
            val entry = screen.getPreference(i)
            if (entry !== section) entry.isVisible = false
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                registration.syncFailed.collect { updateNotificationsFooter() }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                MeteocoolEnvironment.changes.collect {
                    findPreference<Preference>("mode")?.summary = getString(modeTitle(it))
                    listOf("storm_log", "flash_bang", "ar_storm").forEach { key ->
                        findPreference<Preference>(key)?.isVisible = WeatherTools.ENABLED && it == MeteocoolEnvironment.STAGING && (key != "storm_log" || PushSupport.available)
                    }
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                registration.outsideCoverage.collect { updateNotificationsFooter() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Permissions may have changed in system settings meanwhile.
        findPreference<SwitchPreferenceCompat>(Prefs.NOTIFICATION)?.isChecked = prefs.notification
        findPreference<SwitchPreferenceCompat>(Prefs.MAP_ZOOM)?.isChecked = prefs.mapZoom
        updateNotificationsFooter()
        updateMuteSummary()
    }

    /* ---- rain alerts --------------------------------------------------- */

    private fun setUpNotifications() {
        findPreference<Preference>(Prefs.ALERT_MUTE)?.setOnPreferenceClickListener { showMuteChoices(); true }
        findPreference<SwitchPreferenceCompat>(Prefs.NOTIFICATION)?.setOnPreferenceChangeListener { _, newValue ->
            if (newValue == true) {
                enableAlerts()
            } else {
                registration.disable()
                updateNotificationsFooter()
            }
            // enableAlerts() flips the switch itself once permission is there.
            newValue == false
        }
    }

    /** Notifications first, then location, then location while the app is closed. */
    private fun enableAlerts() {
        if (PermUtils.needsNotificationPermission(requireContext())) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (!PermUtils.areNotificationsEnabled(requireContext())) {
            showPermissionHelp()
        } else {
            enableAlertsWithLocation()
        }
    }

    private fun enableAlertsWithLocation() {
        registration.checkCoverageAfterRegistration()
        findPreference<SwitchPreferenceCompat>(Prefs.NOTIFICATION)?.isChecked = true
        updateNotificationsFooter()
        if (PermUtils.isLocationPermissionGranted(requireContext())) {
            requestBackgroundLocation()
        } else {
            alertsLocationLauncher.launch(PermUtils.LOCATION_PERMISSIONS)
        }
    }

    private fun requestBackgroundLocation() {
        if (!PermUtils.needsBackgroundLocationPermission(requireContext())) {
            registration.refreshRegistration()
            updateNotificationsFooter()
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.background_location_title)
            .setMessage(R.string.background_location_rationale)
            .setPositiveButton(R.string.action_continue) { _, _ ->
                backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            }
            .setNegativeButton(R.string.action_not_now) { _, _ ->
                registration.refreshRegistration()
                updateNotificationsFooter()
            }
            .show()
    }

    /** What the section's footer says, most urgent first. */
    private fun updateNotificationsFooter() {
        val footer = findPreference<Preference>("notifications_footer") ?: return
        val context = context ?: return
        val enabled = prefs.notification
        val permissionsMissing = !PermUtils.areNotificationsEnabled(context) ||
            !PermUtils.isBackgroundLocationPermissionGranted(context)
        footer.setSummary(
            when {
                registration.syncFailed.value -> R.string.notification_sync_failed
                enabled && permissionsMissing -> R.string.notification_permissions_help
                enabled && registration.outsideCoverage.value -> R.string.notifications_outside
                enabled -> R.string.meteorological_details_help
                else -> R.string.notifications_explanation
            }
        )
    }

    /** Until when the alerts are muted, at the end of the row; the map's bell shows the same mute. */
    private fun updateMuteSummary() {
        val row = findPreference<MuteAlertsPreference>(Prefs.ALERT_MUTE) ?: return
        val mute = AlertMute.active(prefs)
        row.state = mute?.untilText(requireContext())
        // The row clears itself when the mute runs out.
        val view = view ?: return
        view.removeCallbacks(muteExpired)
        if (mute != null) view.postDelayed(muteExpired, (mute.until * 1000 - System.currentTimeMillis()).coerceAtLeast(0) + 1000)
    }

    private val muteExpired = Runnable { if (isAdded) updateMuteSummary() }

    /** A mute from the map's bell or anywhere else shows here at once. */
    private val muteListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == Prefs.ALERT_MUTE && isAdded) updateMuteSummary()
    }

    override fun onStart() {
        super.onStart()
        prefs.sp.registerOnSharedPreferenceChangeListener(muteListener)
    }

    override fun onStop() {
        prefs.sp.unregisterOnSharedPreferenceChangeListener(muteListener)
        view?.removeCallbacks(muteExpired)
        super.onStop()
    }

    private fun showMuteChoices() {
        val choices = intArrayOf(R.string.mute_day, R.string.mute_week, R.string.mute_rain, R.string.mute_unmute)
        MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.mute_alerts)
            .setItems(choices.map { getString(it) }.toTypedArray()) { _, index ->
                viewLifecycleOwner.lifecycleScope.launch {
                    val row = findPreference<Preference>(Prefs.ALERT_MUTE)
                    row?.isEnabled = false
                    try {
                        val mute = when (index) {
                            0 -> AlertMute.timed(1)
                            1 -> AlertMute.timed(7)
                            2 -> {
                                val origin = MeteocoolEnvironment.currentApiBase
                                val fix = LocationProviders.currentLocation(requireContext()) ?: prefs.lastLocation(300_000)
                                val forecast = fix?.let { WeatherData.forecast(requireContext(), it.latitude, it.longitude) }
                                if (forecast == null || forecast.phase() == RainForecast.Phase.Unavailable || origin != MeteocoolEnvironment.currentApiBase) {
                                    MaterialAlertDialogBuilder(requireContext()).setMessage(R.string.mute_no_forecast).setPositiveButton(R.string.dismiss, null).show()
                                    return@launch
                                }
                                AlertMute.rain(forecast, System.currentTimeMillis() / 1000) ?: run {
                                    MaterialAlertDialogBuilder(requireContext()).setMessage(R.string.mute_no_rain).setPositiveButton(R.string.dismiss, null).show()
                                    return@launch
                                }
                            }
                            else -> null
                        }
                        AlertMute.save(prefs, mute)
                        registration.refreshRegistration().join()
                        updateMuteSummary()
                        updateNotificationsFooter()
                    } finally { row?.isEnabled = prefs.notification }
                }
            }.show()
    }

    private fun showPermissionHelp() {
        findPreference<SwitchPreferenceCompat>(Prefs.NOTIFICATION)?.isChecked = prefs.notification
        updateNotificationsFooter()
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.notification_permissions_title)
            .setMessage(R.string.notification_permissions_help)
            .setPositiveButton(R.string.change_in_settings) { _, _ -> startActivity(PermUtils.appSettingsIntent(requireContext())) }
            .setNegativeButton(R.string.dismiss, null)
            .show()
    }

    private fun showLocationHelp() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.location_permission_required)
            .setMessage(R.string.location_permission_general)
            .setPositiveButton(R.string.change_in_settings) { _, _ -> startActivity(PermUtils.appSettingsIntent(requireContext())) }
            .setNegativeButton(R.string.dismiss, null)
            .show()
    }

    /* ---- map ------------------------------------------------------------ */

    private fun setUpMap() {
        findPreference<SwitchPreferenceCompat>(Prefs.MAP_ZOOM)?.setOnPreferenceChangeListener { _, newValue ->
            if (newValue == true && !PermUtils.isLocationPermissionGranted(requireContext())) {
                autoZoomLocationLauncher.launch(PermUtils.LOCATION_PERMISSIONS)
                false
            } else {
                true
            }
        }

        findPreference<Preference>(Prefs.BASE_LAYER)?.setOnPreferenceClickListener {
            showBaseMapPicker()
            true
        }
        findPreference<Preference>(Prefs.RADAR_COLOR_MAPPING)?.setOnPreferenceClickListener {
            showColorMapPicker()
            true
        }
        updateMapSummaries()
    }

    private val systemLayer: String
        get() = if ((resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES) "dark" else "light"

    private fun entryFor(values: Int, entries: Int, value: String): String {
        val index = resources.getStringArray(values).indexOf(value).coerceAtLeast(0)
        return resources.getStringArray(entries)[index]
    }

    /** "Currently light", "Derzeit dunkel": which of the two Match System picks now. */
    private fun systemDetail(): String {
        val current = getString(if (systemLayer == "dark") R.string.basemap_dark else R.string.basemap_light)
            .lowercase(ConfigurationCompat.getLocales(resources.configuration)[0] ?: Locale.getDefault())
        return getString(R.string.system_detail, current)
    }

    private fun updateMapSummaries() {
        findPreference<Preference>(Prefs.BASE_LAYER)?.summary = prefs.baseLayer.let { layer ->
            val entry = entryFor(R.array.base_layer_values, R.array.base_layer_entries, layer)
            if (layer == "system") "$entry · ${systemDetail()}" else entry
        }
        findPreference<Preference>(Prefs.RADAR_COLOR_MAPPING)?.summary =
            entryFor(R.array.radar_color_mapping_values, R.array.radar_color_mapping_entries, prefs.radarColorMapping)
    }

    /** A choice's title with a smaller grey line under it, as in the Mode picker. */
    private fun twoLines(context: Context, title: String, detail: String): CharSequence {
        val secondary = MaterialColors.getColor(context, android.R.attr.textColorSecondary, 0)
        return SpannableStringBuilder(title).append("\n").apply {
            inSpans(ForegroundColorSpan(secondary), RelativeSizeSpan(0.875f)) { append(detail) }
        }
    }

    /**
     * Base Map Layer: Match System is a switch above the four maps, and greys
     * them out while on, as on iOS. Turning it off goes back to the map picked
     * last, or to the one the system shows now.
     */
    private fun showBaseMapPicker() {
        val builder = MaterialAlertDialogBuilder(requireContext())
        val context = builder.context
        val inflater = LayoutInflater.from(context)
        val view = inflater.inflate(R.layout.dialog_base_map, null)
        val matchSystem = view.findViewById<SwitchMaterial>(R.id.matchSystem)
        val choices = view.findViewById<RadioGroup>(R.id.choices)
        val values = resources.getStringArray(R.array.base_layer_values).drop(1)
        val names = resources.getStringArray(R.array.base_layer_entries).drop(1)
        var manual = prefs.baseLayer.takeIf { it in values } ?: systemLayer

        matchSystem.text = twoLines(context, getString(R.string.basemap_system), systemDetail())
        val buttons = values.mapIndexed { index, value ->
            (inflater.inflate(R.layout.dialog_choice, choices, false) as RadioButton).apply {
                id = View.generateViewId()
                text = names[index]
                choices.addView(this)
                setOnCheckedChangeListener { _, checked -> if (checked) manual = value }
            }
        }
        fun render(following: Boolean) {
            buttons.forEach { it.isEnabled = !following }
            if (following) choices.clearCheck() else choices.check(buttons[values.indexOf(manual)].id)
        }
        matchSystem.isChecked = prefs.baseLayer == "system"
        render(matchSystem.isChecked)
        matchSystem.setOnCheckedChangeListener { _, checked -> render(checked) }

        builder
            .setTitle(R.string.base_map_layer)
            .setView(view)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                prefs.baseLayer = if (matchSystem.isChecked) "system" else manual
                updateMapSummaries()
            }
            .show()
    }

    /** Radar Color Map: each palette with its colour bar, drizzle to hail, and what it is for. */
    private fun showColorMapPicker() {
        val builder = MaterialAlertDialogBuilder(requireContext())
        val context = builder.context
        val inflater = LayoutInflater.from(context)
        val view = inflater.inflate(R.layout.dialog_choices, null)
        val choices = view.findViewById<RadioGroup>(R.id.choices)
        val values = resources.getStringArray(R.array.radar_color_mapping_values)
        val names = resources.getStringArray(R.array.radar_color_mapping_entries)
        val density = resources.displayMetrics.density
        val outline = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, 0) and 0x33FFFFFF
        var selection = prefs.radarColorMapping

        values.forEachIndexed { index, value ->
            val choice = inflater.inflate(R.layout.dialog_choice, choices, false) as RadioButton
            choice.id = View.generateViewId()
            choice.text = names[index]
            val bar = ColorBarDrawable(value, (88 * density).toInt(), (14 * density).toInt(), 4 * density, outline)
            bar.setBounds(0, 0, bar.intrinsicWidth, bar.intrinsicHeight)
            choice.setCompoundDrawablesRelative(bar, null, null, null)
            choice.compoundDrawablePadding = (12 * density).toInt()
            choices.addView(choice)
            if (value == selection) choices.check(choice.id)
            choice.setOnCheckedChangeListener { _, checked -> if (checked) selection = value }
        }
        view.findViewById<TextView>(R.id.footer).setText(R.string.colormap_explanation)
        builder
            .setTitle(R.string.radar_color_map)
            .setView(view)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                prefs.radarColorMapping = selection
                updateMapSummaries()
            }
            .show()
    }

    /* ---- about ---------------------------------------------------------- */

    private fun setUpAbout() {
        SUB_PAGES.forEach { (key, page) -> findPreference<Preference>(key)?.fragment = page }
        findPreference<Preference>("github")?.setOnPreferenceClickListener { open(GITHUB_URL) }
        findPreference<Preference>("privacy")?.setOnPreferenceClickListener { open(PRIVACY_URL) }
        findPreference<Preference>("feedback")?.setOnPreferenceClickListener {
            val intent = Intent(Intent.ACTION_SENDTO, "mailto:".toUri())
                .putExtra(Intent.EXTRA_EMAIL, arrayOf(SUPPORT_EMAIL))
                .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.feedback_subject, BuildConfig.VERSION_NAME))
                .putExtra(Intent.EXTRA_TEXT, getString(R.string.feedback_body))
            launch(intent)
        }
        findPreference<Preference>("version")?.title = getString(R.string.version_label, BuildConfig.VERSION_NAME)
        findPreference<Preference>("mode")?.setOnPreferenceClickListener {
            showModePicker()
            true
        }
    }

    @StringRes
    private fun modeTitle(environment: MeteocoolEnvironment): Int = when (environment) {
        MeteocoolEnvironment.APP -> R.string.mode_production
        MeteocoolEnvironment.STAGING -> R.string.experimental_features
    }

    @StringRes
    private fun modeDetail(environment: MeteocoolEnvironment): Int = when (environment) {
        MeteocoolEnvironment.APP -> R.string.mode_production_detail
        MeteocoolEnvironment.STAGING -> R.string.mode_experimental_detail
    }

    /**
     * Mode: the deployment the app talks to. A tap moves the selection, OK
     * applies it at once, without a restart: the map reloads and a push
     * registration moves to the new deployment.
     */
    private fun showModePicker() {
        val builder = MaterialAlertDialogBuilder(requireContext())
        // The dialog's theme, for the padding and colours of the view below.
        val context = builder.context
        var selection = MeteocoolEnvironment.current
        val inflater = LayoutInflater.from(context)
        val view = inflater.inflate(R.layout.dialog_choices, null)
        val choices = view.findViewById<RadioGroup>(R.id.choices)
        MeteocoolEnvironment.entries.forEach { environment ->
            val choice = inflater.inflate(R.layout.dialog_choice, choices, false) as RadioButton
            choice.id = View.generateViewId()
            choice.text = twoLines(context, getString(modeTitle(environment)), getString(modeDetail(environment)))
            choices.addView(choice)
            if (environment == selection) choices.check(choice.id)
            choice.setOnCheckedChangeListener { _, checked -> if (checked) selection = environment }
        }
        view.findViewById<TextView>(R.id.footer).setText(R.string.mode_footer)
        builder
            .setTitle(R.string.mode)
            .setView(view)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> MeteocoolEnvironment.select(selection, prefs) }
            .show()
    }

    private fun open(url: String): Boolean = launch(Intent(Intent.ACTION_VIEW, url.toUri()))

    private fun launch(intent: Intent): Boolean {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            // Nothing on the device handles it; nothing to do.
        }
        return true
    }
}
