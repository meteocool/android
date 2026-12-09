package com.meteocool.preferences

import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceHeaderFragmentCompat
import com.meteocool.R
import com.meteocool.push.PushSupport
import com.meteocool.weather.WeatherTools

/**
 * Settings on a tablet: the list of sections beside the open one, the
 * list-detail layout Android's settings pattern asks for on large screens.
 * The sections are root_preferences.xml's keyed categories; each opens as a
 * [SettingsFragment] showing that category alone. Sub pages (the licences)
 * open in the detail pane, and back steps out of them.
 */
class SettingsListDetailFragment : PreferenceHeaderFragmentCompat() {

    companion object {
        private const val ARG_OPEN = "open"

        /** The sub pages root_preferences.xml opens through `app:fragment`, by preference key. */
        private val SUB_PAGES = mapOf(
            "data_sources" to DataSourcesFragment::class.java.name,
            "licences" to LicencesFragment::class.java.name,
        )

        /** [open] is a preference key: its page, or the section holding it, opens first. */
        fun newInstance(open: String? = null) = SettingsListDetailFragment().apply {
            arguments = bundleOf(ARG_OPEN to open)
        }
    }

    override fun onCreatePreferenceHeader(): PreferenceFragmentCompat = SettingsSectionsFragment()

    /** The page [ARG_OPEN] names, if it is one (data_sources, licences); else the section holding that key. */
    override fun onCreateInitialDetailFragment(): Fragment? {
        val wanted = arguments?.getString(ARG_OPEN) ?: return super.onCreateInitialDetailFragment()
        val page = SUB_PAGES[wanted]
        if (page != null) {
            return childFragmentManager.fragmentFactory.instantiate(requireContext().classLoader, page)
        }
        return SettingsFragment().apply { arguments = bundleOf(SettingsFragment.ARG_SECTION to wanted) }
    }
}

/** The sections column: the logo, then one row per section of root_preferences.xml. */
class SettingsSectionsFragment : PreferenceFragmentCompat() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        // The whole of root_preferences.xml, then each section folded into a row that opens it.
        setPreferencesFromResource(R.xml.root_preferences, null)
        val screen = preferenceScreen
        val context = preferenceManager.context
        val sections = (0 until screen.preferenceCount).map { screen.getPreference(it) }
            .filterIsInstance<PreferenceCategory>()
        for (category in sections) {
            screen.removePreference(category)
            val key = category.key ?: continue
            if (key == "notifications_category" && !PushSupport.available) continue
            if (key == "weather_tools" && !WeatherTools.ENABLED) continue
            screen.addPreference(Preference(context).apply {
                this.key = "section_$key"
                title = category.title
                fragment = SettingsFragment::class.java.name
                extras.putString(SettingsFragment.ARG_SECTION, key)
                isIconSpaceReserved = false
                isSingleLineTitle = false
            })
        }
    }
}
