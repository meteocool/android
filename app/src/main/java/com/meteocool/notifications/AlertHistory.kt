package com.meteocool.notifications

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.AtomicFile
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import java.io.File
import timber.log.Timber

data class ReceivedAlert(
    @SerializedName("request") val request: String,
    @SerializedName("title") val title: String,
    @SerializedName("body") val body: String,
    @SerializedName("received") val received: Long,
)

object AlertHistory {
    private val gson = Gson()
    private const val LIMIT = 200
    private const val KEPT = 14L * 24 * 60 * 60 * 1000
    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "alerts.json"))

    fun merged(existing: List<ReceivedAlert>, new: List<ReceivedAlert>, now: Long): List<ReceivedAlert> {
        val result = existing.filter { now - it.received in 0 until KEPT }
            .sortedByDescending { it.received }.take(LIMIT).toMutableList()
        new.forEach { alert ->
            if (now - alert.received !in 0 until KEPT) return@forEach
            if (result.any { it.request == alert.request ||
                (kotlin.math.abs(it.received - alert.received) < 120_000 && it.title == alert.title && it.body == alert.body) }) return@forEach
            val index = result.indexOfFirst { it.received < alert.received }
            result.add(if (index < 0) result.size else index, alert)
            if (result.size > LIMIT) result.removeAt(LIMIT)
        }
        return result
    }

    private fun read(target: AtomicFile): List<ReceivedAlert> = try {
        target.openRead().bufferedReader().use {
            gson.fromJson(it, Array<ReceivedAlert>::class.java)?.filterNotNull() ?: emptyList()
        }
    } catch (_: java.io.FileNotFoundException) { emptyList() }
      catch (e: Exception) { Timber.w("Alert history: ${e.javaClass.simpleName}"); emptyList() }

    @Synchronized fun load(context: Context): List<ReceivedAlert> =
        merged(read(file(context)), emptyList(), System.currentTimeMillis())

    fun add(context: Context, alert: ReceivedAlert) = add(context, listOf(alert))

    @Synchronized private fun add(context: Context, alerts: List<ReceivedAlert>) {
        if (alerts.isEmpty()) return
        val target = file(context)
        var stream: java.io.FileOutputStream? = null
        try {
            val existing = read(target)
            val updated = merged(existing, alerts, System.currentTimeMillis())
            if (updated == existing) return
            val bytes = gson.toJson(updated).toByteArray()
            stream = target.startWrite()
            stream.write(bytes)
            target.finishWrite(stream)
        } catch (e: Exception) {
            target.failWrite(stream)
            Timber.w("Alert history save: ${e.javaClass.simpleName}")
        }
    }

    /** FCM auto-displays background notifications without invoking the app's service. */
    fun captureDelivered(context: Context) {
        val alerts = context.getSystemService(NotificationManager::class.java)?.activeNotifications?.mapNotNull { item ->
            val extra = item.notification.extras
            if (item.notification.flags and Notification.FLAG_ONGOING_EVENT != 0) return@mapNotNull null
            val title = extra.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return@mapNotNull null
            val body = (extra.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extra.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: return@mapNotNull null
            // Channels came with Android 8. Before it, only alerts get here: the car's notification is ongoing.
            val rain = Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                item.notification.channelId == context.getString(com.meteocool.R.string.notification_channel_id)
            if (rain) ReceivedAlert(item.key, title, body, item.postTime) else null
        } ?: return
        add(context, alerts)
    }

    @Synchronized fun clear(context: Context) = file(context).delete()
}
