package com.meteocool.preferences

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.meteocool.R
import com.meteocool.databinding.FragmentSettingsTabBinding
import com.meteocool.ui.forTabs
import com.meteocool.ui.padForTopBars

/**
 * The Settings tab: a top app bar over the settings list or one of its sub pages (data sources,
 * licences), which replace the list and show their title; up and back return to the list.
 * On tablets it is [SettingsListDetailFragment] instead: sections beside the open one.
 *
 * The sub pages keep their back stack in this fragment's own child fragment manager, because the
 * tab itself stays in the activity's while another tab is shown. [PreferenceFragmentCompat] looks up
 * through its parent fragments for the callback that opens a sub page, which is this one.
 */
class SettingsTabFragment : Fragment(), PreferenceFragmentCompat.OnPreferenceStartFragmentCallback {

    private var binding: FragmentSettingsTabBinding? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        childFragmentManager.addOnBackStackChangedListener { updateBar() }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val views = FragmentSettingsTabBinding.inflate(inflater.forTabs(), container, false)
        binding = views
        views.root.padForTopBars()
        views.toolbar.setNavigationOnClickListener { goBack() }
        updateBar()
        return views.root
    }

    /** The container is part of the tab's view only from here on, which a child fragment needs. */
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Not again when the view is made anew after the tab was hidden: what was open stays open.
        if (savedInstanceState == null && childFragmentManager.fragments.isEmpty()) showRoot(null)
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }

    /**
     * Shows the settings, the sub page [page] (a preference key: data_sources, licences) opened over
     * them, so that back leads to the list. Whatever was open before is dropped.
     */
    fun showRoot(page: String?) {
        childFragmentManager.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        if (resources.getBoolean(R.bool.settings_two_pane)) {
            // Tablets: sections beside the open one; sub pages stay in the detail pane.
            childFragmentManager.beginTransaction()
                .replace(R.id.settingsContainer, SettingsListDetailFragment.newInstance(page))
                .commitNow()
        } else {
            val settings = SettingsFragment()
            childFragmentManager.beginTransaction().replace(R.id.settingsContainer, settings).commitNow()
            page?.let { settings.findPreference<Preference>(it) }?.let { onPreferenceStartFragment(settings, it) }
        }
    }

    /** Steps out of the open sub page, in the detail pane on a tablet too; false when the list itself is showing. */
    fun goBack(): Boolean = popDeepest(childFragmentManager)

    private fun popDeepest(manager: FragmentManager): Boolean {
        if (manager.fragments.any { it.isAdded && popDeepest(it.childFragmentManager) }) return true
        if (manager.backStackEntryCount == 0) return false
        manager.popBackStack()
        return true
    }

    /** A sub page's title is the name of the preference that opened it, kept as its back stack entry's name. */
    private fun updateBar() {
        val views = binding ?: return
        val entries = childFragmentManager.backStackEntryCount
        views.toolbar.title = if (entries > 0) childFragmentManager.getBackStackEntryAt(entries - 1).name
        else getString(R.string.title_settings)
        views.toolbar.navigationIcon = if (entries > 0) ContextCompat.getDrawable(requireContext(), R.drawable.ic_arrow_back) else null
    }

    override fun onPreferenceStartFragment(caller: PreferenceFragmentCompat, pref: Preference): Boolean {
        val name = pref.fragment ?: return false
        val fragment = childFragmentManager.fragmentFactory.instantiate(requireContext().classLoader, name)
        fragment.arguments = pref.extras
        childFragmentManager.beginTransaction()
            .setReorderingAllowed(true)
            .setCustomAnimations(
                android.R.anim.fade_in, android.R.anim.fade_out,
                android.R.anim.fade_in, android.R.anim.fade_out,
            )
            .replace(R.id.settingsContainer, fragment)
            .addToBackStack(pref.title?.toString())
            .commit()
        return true
    }
}
