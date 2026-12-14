package com.meteocool.preferences

import android.os.Bundle
import android.view.LayoutInflater
import android.widget.TextView
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.meteocool.R
import timber.log.Timber

/**
 * The open-source licences, a page of their own under Settings:
 * [SettingsActivity] swaps it in for [SettingsFragment], and up or back
 * returns to Settings.
 */
class LicencesFragment : PreferenceFragmentCompat() {

    /** One entry of assets/licences.json: the notice a piece of software's licence asks to reproduce. */
    internal class Licence(
        @SerializedName("name") val name: String,
        @SerializedName("licence") val licence: String,
        @SerializedName("text") val text: String,
    )

    private companion object {
        /** The names in assets/licences.json (scripts/licences.py) that are translated. */
        val LICENCE_NAMES = mapOf(
            "Android Libraries" to R.string.licence_android_libraries,
            "Py-ART Colour Maps" to R.string.licence_pyart,
            "Web Map Libraries" to R.string.licence_web_map,
        )
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val context = preferenceManager.context
        val screen = preferenceManager.createPreferenceScreen(context)
        preferenceScreen = screen

        loadLicences().forEach { licence ->
            screen.addPreference(Preference(context).apply {
                title = LICENCE_NAMES[licence.name]?.let { getString(it) } ?: licence.name
                summary = licence.licence
                isIconSpaceReserved = false
                isSingleLineTitle = false
                setOnPreferenceClickListener {
                    showLicence(title.toString(), licence.text)
                    true
                }
            })
        }

        screen.addPreference(Preference(context).apply {
            layoutResource = R.layout.preference_footer
            setSummary(R.string.open_source_footer)
            isSelectable = false
        })
    }

    /** From assets/licences.json, which scripts/licences.py writes. */
    private fun loadLicences(): List<Licence> = try {
        requireContext().assets.open("licences.json").bufferedReader().use {
            Gson().fromJson(it, Array<Licence>::class.java).toList()
        }
    } catch (e: Exception) {
        Timber.e(e, "licences.json missing or malformed")
        emptyList()
    }

    private fun showLicence(title: String, text: String) {
        val builder = MaterialAlertDialogBuilder(requireContext())
        val view = LayoutInflater.from(builder.context).inflate(R.layout.dialog_licence, null)
        view.findViewById<TextView>(R.id.text).text = text
        builder.setTitle(title).setView(view).setPositiveButton(android.R.string.ok, null).show()
    }
}
