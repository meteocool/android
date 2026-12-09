package com.meteocool.ui.alerts

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.meteocool.R
import com.meteocool.app.app
import com.meteocool.databinding.FragmentAlertsBinding
import com.meteocool.notifications.AlertFeed
import com.meteocool.notifications.AlertHistory
import com.meteocool.notifications.AlertLink
import com.meteocool.notifications.Notifications
import com.meteocool.notifications.ReceivedAlert
import com.meteocool.push.PushSupport
import com.meteocool.ui.MeteocoolActivity
import com.meteocool.ui.forTabs
import com.meteocool.ui.map.MapViewModel
import com.meteocool.ui.padForTopBars
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Alerts tab: the last 14 days of rain alerts by day, with the ones held back while muted at the end.
 *
 * The tab stays added while another is shown, so "the tab is shown" is [enterTab]: it opens, and the
 * dots of what is new are drawn against what had been seen then, while the seen mark moves on at once
 * so the badge clears. A tapped alert opens the map at the moment it came in.
 */
class AlertsFragment : Fragment() {

    private var binding: FragmentAlertsBinding? = null
    private val adapter = AlertsAdapter(::open)
    private val mapViewModel: MapViewModel by activityViewModels()

    private var alerts: List<ReceivedAlert> = emptyList()
    private var heavyOnly = false

    /** What had been seen when the tab was entered; alerts after it keep their dot while the tab stays. */
    private var seenOnEntry = 0L
    private var entered = false
    private var loading: Job? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val views = FragmentAlertsBinding.inflate(inflater.forTabs(), container, false)
        binding = views
        views.root.padForTopBars()
        views.list.layoutManager = LinearLayoutManager(views.root.context)
        views.list.adapter = adapter
        views.filters.setOnCheckedStateChangeListener { _, checked ->
            heavyOnly = checked.contains(R.id.filterHeavy)
            render()
        }
        views.toolbar.setOnMenuItemClickListener {
            if (it.itemId == R.id.alerts_clear) confirmClear()
            true
        }
        return views.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // An alert arrives, or one is filled in, while the tab is open.
                AlertHistory.changes.collect { if (entered) load(captureDelivered = false) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!isHidden) enterTab()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (hidden) entered = false else enterTab()
    }

    /** Leaving the app counts as leaving the tab: coming back, what was shown has been seen. */
    override fun onStop() {
        entered = false
        super.onStop()
    }

    override fun onDestroyView() {
        binding = null
        entered = false
        super.onDestroyView()
    }

    private fun enterTab() {
        if (entered) return
        entered = true
        seenOnEntry = requireContext().app.prefs.alertsSeenUntil
        load(captureDelivered = true)
    }

    /** Reads the history off the main thread, shows it, and marks it seen. */
    private fun load(captureDelivered: Boolean) {
        loading?.cancel()
        val context = requireContext().applicationContext
        loading = viewLifecycleOwner.lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                // Background notifications FCM showed itself never reached the app's service.
                if (captureDelivered) AlertHistory.captureDelivered(context)
                AlertHistory.load(context)
            }
            alerts = loaded
            render()
            val prefs = context.app.prefs
            val previous = prefs.alertsSeenUntil
            val seen = AlertFeed.seenUntil(loaded, previous)
            if (seen != previous) {
                prefs.alertsSeenUntil = seen
                // The activity counts the badge against the mark, so it has to hear that it moved.
                AlertHistory.seenMoved()
            }
        }
    }

    private fun render() {
        val views = binding ?: return
        val list = AlertFeed.list(alerts, ZoneId.systemDefault(), heavyOnly)
        adapter.submitList(AlertRows.of(list, seenOnEntry, LocalDate.now(), System.currentTimeMillis()))
        views.empty.visibility = if (list.isEmpty) View.VISIBLE else View.GONE
        views.empty.setText(
            when {
                !PushSupport.available -> R.string.alerts_unavailable
                heavyOnly -> R.string.alerts_empty_heavy
                else -> R.string.alerts_empty
            },
        )
        views.toolbar.menu.findItem(R.id.alerts_clear)?.isVisible = alerts.isNotEmpty()
    }

    private fun open(row: AlertRow.Entry) {
        val search = AlertLink.search(row.alert, System.currentTimeMillis()) ?: return
        mapViewModel.openLink(search)
        (activity as? MeteocoolActivity)?.showMap()
    }

    private fun confirmClear() {
        val views = binding ?: return
        val context = requireContext().applicationContext
        MaterialAlertDialogBuilder(views.root.context)
            .setMessage(R.string.past_alerts_clear_confirm)
            .setNegativeButton(R.string.dismiss, null)
            .setPositiveButton(R.string.past_alerts_clear) { _, _ ->
                Notifications.clearAll(context)
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { AlertHistory.clear(context) }
            }
            .show()
    }
}
