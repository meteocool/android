package com.meteocool.ui.alerts

import android.content.res.ColorStateList
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.meteocool.R
import com.meteocool.notifications.AlertIntensity
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date

/** The Alerts tab's rows. [onTap] gets only alerts the map can show; the others aren't clickable. */
class AlertsAdapter(private val onTap: (AlertRow.Entry) -> Unit) : ListAdapter<AlertRow, RecyclerView.ViewHolder>(Diff) {

    private object Diff : DiffUtil.ItemCallback<AlertRow>() {
        override fun areItemsTheSame(old: AlertRow, new: AlertRow) = when {
            old is AlertRow.Day && new is AlertRow.Day -> old.date == new.date
            old is AlertRow.Entry && new is AlertRow.Entry -> old.alert.request == new.alert.request
            else -> old is AlertRow.HeldBack && new is AlertRow.HeldBack
        }

        override fun areContentsTheSame(old: AlertRow, new: AlertRow) = old == new
    }

    override fun getItemViewType(position: Int) = when (getItem(position)) {
        is AlertRow.Day -> DAY
        is AlertRow.Entry -> ENTRY
        is AlertRow.HeldBack -> HELD_BACK
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            DAY -> Plain(inflater.inflate(R.layout.item_alert_day, parent, false))
            ENTRY -> EntryHolder(inflater.inflate(R.layout.item_alert, parent, false))
            else -> Plain(inflater.inflate(R.layout.item_alert_held, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = getItem(position)) {
            is AlertRow.Day -> (holder.itemView as TextView).text = dayLabel(holder.itemView, row)
            is AlertRow.Entry -> (holder as EntryHolder).bind(row)
            is AlertRow.HeldBack -> (holder.itemView as TextView).text = heldBackText(holder.itemView, row)
        }
    }

    private fun dayLabel(view: View, row: AlertRow.Day): String = when (row.label) {
        DayLabel.TODAY -> view.context.getString(R.string.alerts_day_today)
        DayLabel.YESTERDAY -> view.context.getString(R.string.alerts_day_yesterday)
        DayLabel.DATE -> row.date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }

    private fun heldBackText(view: View, row: AlertRow.HeldBack): String {
        val clock = DateFormat.getTimeFormat(view.context)
        val range = AlertRows.timeRange(row.from, row.until) { clock.format(Date(it)) }
        return view.resources.getQuantityString(R.plurals.alerts_held_back, row.count, row.count, range)
    }

    private class Plain(view: View) : RecyclerView.ViewHolder(view)

    private inner class EntryHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val icon: ImageView = view.findViewById(R.id.icon)
        private val title: TextView = view.findViewById(R.id.title)
        private val body: TextView = view.findViewById(R.id.body)
        private val time: TextView = view.findViewById(R.id.time)
        private val unseen: View = view.findViewById(R.id.unseen)

        fun bind(row: AlertRow.Entry) {
            val heavy = row.intensity == AlertIntensity.HEAVY
            // Heavy rain stands out on the error container; the others sit quietly on the secondary one.
            val background = if (heavy) com.google.android.material.R.attr.colorErrorContainer
            else com.google.android.material.R.attr.colorSecondaryContainer
            val foreground = if (heavy) com.google.android.material.R.attr.colorOnErrorContainer
            else com.google.android.material.R.attr.colorOnSecondaryContainer
            icon.setImageResource(
                when (row.intensity) {
                    AlertIntensity.LIGHT -> R.drawable.ic_alert_rainy_light
                    AlertIntensity.HEAVY -> R.drawable.ic_alert_thunderstorm
                    AlertIntensity.MODERATE, AlertIntensity.UNKNOWN -> R.drawable.ic_alert_rainy
                },
            )
            icon.backgroundTintList = ColorStateList.valueOf(MaterialColors.getColor(icon, background))
            icon.imageTintList = ColorStateList.valueOf(MaterialColors.getColor(icon, foreground))
            title.text = row.alert.title
            body.text = row.alert.body
            time.text = DateFormat.getTimeFormat(itemView.context).format(Date(row.alert.received))
            unseen.visibility = if (row.unseen) View.VISIBLE else View.INVISIBLE
            // setOnClickListener makes the view clickable whatever it is given, so the flag comes after.
            itemView.setOnClickListener { onTap(row) }
            itemView.isClickable = row.tappable
        }
    }

    private companion object {
        const val DAY = 0
        const val ENTRY = 1
        const val HELD_BACK = 2
    }
}
