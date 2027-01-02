package com.meteocool.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import com.meteocool.R

/**
 * The rain-alert channels, and how the app recognises a tapped alert. Alerts
 * themselves are shown by the gms flavor (firebase/AlertNotification.kt), or by
 * FCM on its own while the app is in the background.
 */
object Notifications {

    /** Set on the intent a tapped alert opens, so the backend hears about the tap. */
    const val EXTRA_FROM_NOTIFICATION = "com.meteocool.from_notification"

    /** FCM puts this on the launch intent of a notification it displayed. */
    const val EXTRA_FCM_MESSAGE_ID = "google.message_id"
    const val DELIVERY_ID = "delivery_id"

    /** Keep preview checks and updates together with alert replacement and clearing. */
    @Synchronized
    internal fun withAlertLock(action: () -> Unit) = action()

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val alerts = NotificationChannel(
            context.getString(R.string.notification_channel_id),
            context.getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply { description = context.getString(R.string.notification_channel_description) }
        val silent = NotificationChannel(
            context.getString(R.string.silent_notification_channel_id),
            context.getString(R.string.silent_notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply { description = context.getString(R.string.silent_notification_channel_description) }
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannels(listOf(alerts, silent))
    }

    /** Whether [channelId] is one rain alerts are shown on. */
    fun isRainChannel(context: Context, channelId: String?): Boolean =
        channelId == context.getString(R.string.notification_channel_id) ||
            channelId == context.getString(R.string.silent_notification_channel_id)

    /** Rain alerts are off in Android's own settings. Then the silent ones are not wanted either. */
    fun alertsBlocked(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            context.getSystemService(NotificationManager::class.java)
                ?.getNotificationChannel(context.getString(R.string.notification_channel_id))
                ?.importance == NotificationManager.IMPORTANCE_NONE

    @Synchronized
    fun clearAll(context: Context) {
        AlertHistory.captureDelivered(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.activeNotifications.forEach { item ->
            if (item.notification.flags and android.app.Notification.FLAG_FOREGROUND_SERVICE == 0) manager.cancel(item.tag, item.id)
        }
    }

    @Synchronized
    fun clearDelivery(context: Context, deliveryId: String?) {
        AlertHistory.captureDelivered(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.activeNotifications.filter {
            it.notification.flags and android.app.Notification.FLAG_FOREGROUND_SERVICE == 0 &&
                it.notification.extras.getString(DELIVERY_ID) == deliveryId
        }.forEach { manager.cancel(it.tag, it.id) }
    }

    /** Whether [intent] was opened by tapping an alert. */
    fun isFromNotification(intent: Intent?): Boolean =
        intent != null && (intent.getBooleanExtra(EXTRA_FROM_NOTIFICATION, false) || intent.hasExtra(EXTRA_FCM_MESSAGE_ID))
}
