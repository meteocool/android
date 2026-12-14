package com.meteocool.preferences

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.meteocool.R
import com.meteocool.databinding.ActivitySettingsBinding

/**
 * Settings, as a screen of its own with a top app bar, the way Android's
 * settings pattern has it. Sub pages (data sources, licences) replace the list below
 * the bar, which then shows their title; up and back return to the list.
 * On tablets it is [SettingsListDetailFragment] instead: sections beside the
 * open one.
 */
class SettingsActivity : AppCompatActivity(), PreferenceFragmentCompat.OnPreferenceStartFragmentCallback {

    companion object {
        /** The key of a sub page's preference (data_sources, licences) to open straight away. */
        private const val EXTRA_PAGE = "page"

        fun intent(context: Context, page: String? = null): Intent =
            Intent(context, SettingsActivity::class.java).putExtra(EXTRA_PAGE, page)
    }

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.updatePadding(left = bars.left, top = bars.top, right = bars.right)
            binding.settingsContainer.updatePadding(bottom = bars.bottom)
            insets
        }
        binding.settingsContainer.clipToPadding = false
        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        if (savedInstanceState == null) {
            val page = intent.getStringExtra(EXTRA_PAGE)
            if (resources.getBoolean(R.bool.settings_two_pane)) {
                // Tablets: sections beside the open one; sub pages stay in the detail pane.
                supportFragmentManager.beginTransaction()
                    .replace(R.id.settingsContainer, SettingsListDetailFragment.newInstance(page))
                    .commitNow()
            } else {
                val settings = SettingsFragment()
                supportFragmentManager.beginTransaction().replace(R.id.settingsContainer, settings).commitNow()
                // Over Settings, so back and up lead there.
                page?.let { settings.findPreference<Preference>(it) }?.let { onPreferenceStartFragment(settings, it) }
            }
        }
        supportFragmentManager.addOnBackStackChangedListener(object : FragmentManager.OnBackStackChangedListener {
            override fun onBackStackChanged() = updateTitle()

            // The system's back, unlike the arrow's, still counts the page it leaves until this returns.
            override fun onBackStackChangeCommitted(fragment: Fragment, pop: Boolean) {
                binding.toolbar.post { updateTitle() }
            }
        })
        updateTitle()
    }

    /** A sub page's title is the name of the preference that opened it, kept as its back stack entry's name. */
    private fun updateTitle() {
        val entries = supportFragmentManager.backStackEntryCount
        binding.toolbar.title = if (entries > 0) supportFragmentManager.getBackStackEntryAt(entries - 1).name
        else getString(R.string.title_settings)
    }

    override fun onPreferenceStartFragment(caller: PreferenceFragmentCompat, pref: Preference): Boolean {
        val name = pref.fragment ?: return false
        val fragment = supportFragmentManager.fragmentFactory.instantiate(classLoader, name)
        fragment.arguments = pref.extras
        supportFragmentManager.beginTransaction()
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
