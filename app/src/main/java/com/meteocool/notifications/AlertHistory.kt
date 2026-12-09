package com.meteocool.notifications

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.util.AtomicFile
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import timber.log.Timber

data class ReceivedAlert(
    @SerializedName("request") val request: String,
    @SerializedName("title") val title: String,
    @SerializedName("body") val body: String,
    @SerializedName("received") val received: Long,
    /** Held back while alerts were muted: recorded, never notified. */
    @SerializedName("muted") val muted: Boolean = false,
    /** The peak reflectivity the alert was sent for, when its message carries one. */
    @SerializedName("dbz") val dbz: Double? = null,
    /** Where the alert was sent for, when its message says; the Alerts tab opens the map there. */
    @SerializedName("latitude") val latitude: Double? = null,
    @SerializedName("longitude") val longitude: Double? = null,
)

object AlertHistory {
    private val gson = Gson()
    private const val KEPT = 14L * 24 * 60 * 60 * 1000
    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "alerts.json"))

    private val version = MutableStateFlow(0)

    /** Counts every change to the history, so an open screen can load it again when an alert arrives or is updated. */
    val changes: StateFlow<Int> = version

    private val seenVersion = MutableStateFlow(0)

    /** Counts every time the Alerts tab moves the seen mark on, so the badge is drawn against the mark it wrote. */
    val seenChanges: StateFlow<Int> = seenVersion

    fun seenMoved() {
        seenVersion.value++
    }

    fun merged(existing: List<ReceivedAlert>, new: List<ReceivedAlert>, now: Long): List<ReceivedAlert> {
        val result = existing.toMutableList()
        new.forEach { alert ->
            if (result.none { it.request == alert.request ||
                (kotlin.math.abs(it.received - alert.received) < 120_000 && it.title == alert.title && it.body == alert.body) }) result.add(alert)
        }
        return result.filter { now - it.received in 0 until KEPT }.sortedByDescending { it.received }.take(200)
    }

    @Synchronized fun load(context: Context): List<ReceivedAlert> = try {
        file(context).openRead().bufferedReader().use {
            val alerts = gson.fromJson(it, Array<ReceivedAlert>::class.java)?.toList() ?: emptyList()
            merged(alerts, emptyList(), System.currentTimeMillis())
        }
    } catch (_: java.io.FileNotFoundException) { emptyList() }
      catch (e: Exception) { Timber.w("Alert history: ${e.javaClass.simpleName}"); emptyList() }

    @Synchronized fun add(context: Context, alert: ReceivedAlert) {
        val before = load(context)
        val after = merged(before, listOf(alert), System.currentTimeMillis())
        // An alert already recorded changes nothing, and so signals nothing: a screen that loads the
        // history on every signal would otherwise be woken by its own capture of delivered alerts.
        if (after != before) save(context, after)
    }

    /** Changes the alert received for [request], e.g. once its intensity is known; no such alert (any more), no change. */
    @Synchronized fun update(context: Context, request: String, change: (ReceivedAlert) -> ReceivedAlert) {
        val alerts = load(context)
        if (alerts.none { it.request == request }) return
        save(context, alerts.map { if (it.request == request) change(it) else it })
    }

    private fun save(context: Context, alerts: List<ReceivedAlert>) {
        val target = file(context)
        var stream: java.io.FileOutputStream? = null
        try {
            val bytes = gson.toJson(alerts).toByteArray()
            stream = target.startWrite()
            stream.write(bytes)
            target.finishWrite(stream)
            version.value++
        } catch (e: Exception) {
            target.failWrite(stream)
            Timber.w("Alert history save: ${e.javaClass.simpleName}")
        }
    }

    /** FCM auto-displays background notifications without invoking the app's service. */
    fun captureDelivered(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.activeNotifications?.forEach { item ->
            val extra = item.notification.extras
            if (item.notification.flags and Notification.FLAG_ONGOING_EVENT != 0) return@forEach
            val title = extra.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return@forEach
            val body = (extra.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extra.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: return@forEach
            val rain = item.notification.channelId == context.getString(com.meteocool.R.string.notification_channel_id)
            if (rain) add(context, ReceivedAlert(item.key, title, body, item.postTime))
        }
    }

    @Synchronized fun clear(context: Context) {
        file(context).delete()
        version.value++
    }
}
