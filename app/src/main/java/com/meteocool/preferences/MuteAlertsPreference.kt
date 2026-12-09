package com.meteocool.preferences

import android.content.Context
import android.util.AttributeSet
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import com.meteocool.R

/**
 * Mute Alerts: a crossed-out bell, the title, and while the alerts are muted
 * until when, at the end of the row as the sliders show their value.
 */
class MuteAlertsPreference @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : Preference(context, attrs) {

    init {
        widgetLayoutResource = R.layout.preference_mute_state
    }

    /** Until when the alerts are muted, or null while they are not. */
    var state: CharSequence? = null
        set(value) {
            if (field == value) return
            field = value
            notifyChanged()
        }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val label = holder.findViewById(R.id.muteState) as TextView
        label.text = state
        label.isVisible = state != null
    }
}
