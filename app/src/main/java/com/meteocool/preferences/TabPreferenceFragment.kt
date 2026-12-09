package com.meteocool.preferences

import android.os.Bundle
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.preference.PreferenceFragmentCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.meteocool.R

/**
 * A preference page in the tabs' look. The activity's theme carries the app's turquoise accent, while the
 * Settings tab is blue like the other tabs.
 *
 * [PreferenceFragmentCompat] discards the fragment's own inflater in `onCreateView` and replaces it with one
 * on its private preference-themed context, so overriding `onGetLayoutInflater` has no effect on the rows.
 * `onCreateRecyclerView` is the one hook that still receives that inflater. The list is inflated through a
 * clone under [R.style.ThemeOverlay_Meteocool_SettingsAccent], and since the adapter inflates every row
 * with the list's context, section headers, switches and sliders pick up the blue accent. The overlay has
 * no parent and sets only accent attributes, so the preference theme (row layouts and text styles) stays
 * untouched.
 *
 * Dialogs are built on the activity's context and would show the turquoise accent, so the pages build them
 * with [dialogBuilder], under [R.style.ThemeOverlay_Meteocool_SettingsDialog]. Overriding `getContext` to
 * carry the accent instead breaks the switch rows.
 */
abstract class TabPreferenceFragment : PreferenceFragmentCompat() {

    override fun onCreateRecyclerView(inflater: LayoutInflater, parent: ViewGroup, savedInstanceState: Bundle?): RecyclerView {
        val accentContext = ContextThemeWrapper(inflater.context, R.style.ThemeOverlay_Meteocool_SettingsAccent)
        return super.onCreateRecyclerView(inflater.cloneInContext(accentContext), parent, savedInstanceState)
    }

    /** A dialog in the settings' blue accent: buttons, radio buttons and switches. */
    protected fun dialogBuilder(): MaterialAlertDialogBuilder =
        MaterialAlertDialogBuilder(requireContext(), R.style.ThemeOverlay_Meteocool_SettingsDialog)
}
