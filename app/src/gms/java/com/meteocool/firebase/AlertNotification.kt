package com.meteocool.firebase

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.os.Bundle
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.meteocool.R
import com.meteocool.app.app
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.notifications.AlertMute
import com.meteocool.notifications.Notifications
import com.meteocool.permissions.PermUtils
import com.meteocool.ui.MeteocoolActivity

/**
 * Native rendering for data alerts, including receipt while the app is closed.
 */
object AlertNotification {

    const val ALERT_ID = 1
    const val INSTANCE = "com.meteocool.alert_instance"

    /**
     * Shows an alert in place of the one before it. A [silent] one is there to
     * be found, without a sound, a vibration or a heads-up.
     */
    @SuppressLint("MissingPermission") // areNotificationsEnabled() covers POST_NOTIFICATIONS
    fun show(
        context: Context, title: String?, body: String?, instance: String,
        deliveryId: String? = null, sentAt: Long = 0, silent: Boolean = false,
    ): Boolean {
        if (!PermUtils.areNotificationsEnabled(context) || silent && Notifications.alertsBlocked(context)) return false
        val intent = Intent(context, MeteocoolActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(Notifications.EXTRA_FROM_NOTIFICATION, true)
        val pending = PendingIntent.getActivity(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val channel = if (silent) R.string.silent_notification_channel_id else R.string.notification_channel_id
        val notification = NotificationCompat.Builder(context, context.getString(channel))
            .setSmallIcon(R.drawable.png_firebase_push)
            .setColor(ContextCompat.getColor(context, R.color.turquoise_cloud_0))
            .setContentTitle(title)
            .setContentText(body)
            .addExtras(Bundle().apply { putString(INSTANCE, instance); putString(Notifications.DELIVERY_ID, deliveryId) })
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(if (silent) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        var shown = false
        Notifications.withAlertLock {
            val prefs = context.app.prefs
            if (!prefs.notification || AlertMute.active(prefs) != null || !PermUtils.areNotificationsEnabled(context)) return@withAlertLock
            val received = context.getSharedPreferences("received-alerts-${MeteocoolEnvironment.current.key}", Context.MODE_PRIVATE)
            if (sentAt > 0 && sentAt < received.getLong("sent-at", 0)) return@withAlertLock
            if (deliveryId != null && received.getString(Notifications.DELIVERY_ID, null) == deliveryId) return@withAlertLock
            NotificationManagerCompat.from(context).notify(ALERT_ID, notification)
            received.edit().putString(Notifications.DELIVERY_ID, deliveryId)
                .putLong("sent-at", sentAt).apply()
            shown = true
        }
        return shown
    }
}
