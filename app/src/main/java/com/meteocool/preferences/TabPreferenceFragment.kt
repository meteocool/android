package com.meteocool.preferences

import android.content.Context
import android.os.Bundle
import android.view.ContextThemeWrapper
import androidx.preference.PreferenceFragmentCompat
import com.meteocool.R

/**
 * A preference page in the tabs' look. [PreferenceFragmentCompat] builds the context its rows are inflated
 * with, and the dialogs they open, on the activity's theme, whose accent is the app's turquoise. The Settings
 * tab is blue like the other tabs, so while the fragment is created that context is the one under
 * [R.style.ThemeOverlay_Meteocool_Tabs]: section headers, switches and sliders take its accent. The
 * activity's own context, and with it the app theme, stays what the fragment uses for everything else.
 */
abstract class TabPreferenceFragment : PreferenceFragmentCompat() {

    private var creating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        creating = true
        try {
            super.onCreate(savedInstanceState)
        } finally {
            creating = false
        }
    }

    override fun getContext(): Context? {
        val host = super.getContext()
        return if (creating && host != null) ContextThemeWrapper(host, R.style.ThemeOverlay_Meteocool_Tabs) else host
    }
}
