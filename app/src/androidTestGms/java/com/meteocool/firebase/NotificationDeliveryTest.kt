package com.meteocool.firebase

import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.messaging.RemoteMessage
import com.meteocool.R
import com.meteocool.app.app
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.notifications.AlertHistory
import com.meteocool.notifications.AlertMute
import com.meteocool.notifications.Notifications
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotificationDeliveryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val manager get() = context.getSystemService(NotificationManager::class.java)

    @Before fun prepare() {
        context.app.prefs.notification = true
        AlertMute.save(context.app.prefs, null)
        context.getSharedPreferences("received-alerts-${MeteocoolEnvironment.current.key}", Context.MODE_PRIVATE).edit().clear().commit()
        Notifications.clearAll(context)
        Notifications.createChannels(context)
    }

    @After fun cleanUp() { Notifications.clearAll(context) }

    private fun alert() = manager.activeNotifications.singleOrNull { it.id == AlertNotification.ALERT_ID }?.notification

    private fun awaitAlert(instance: String?) {
        val deadline = android.os.SystemClock.uptimeMillis() + 5000
        fun matches(): Boolean {
            val alert = manager.activeNotifications.singleOrNull { it.id == AlertNotification.ALERT_ID }
            return if (instance == null) alert == null else alert?.notification?.extras?.getString(AlertNotification.INSTANCE) == instance
        }
        while (!matches() && android.os.SystemClock.uptimeMillis() < deadline) Thread.sleep(20)
        assertTrue("Expected notification $instance", matches())
    }

    @Test fun oldAndLegacyClearsKeepTheNewDelivery() {
        val now = System.currentTimeMillis()
        assertTrue(AlertNotification.show(context, "Old rain", "Old", "old-instance", "old", now))
        assertTrue(AlertNotification.show(context, "New rain", "New", "new-instance", "new", now + 1))
        awaitAlert("new-instance")
        Notifications.clearDelivery(context, "old")
        Notifications.clearDelivery(context, null)
        assertEquals("new", manager.activeNotifications.single { it.id == AlertNotification.ALERT_ID }.notification.extras.getString(Notifications.DELIVERY_ID))
        Notifications.clearDelivery(context, "new")
        awaitAlert(null)
        assertTrue(AlertNotification.show(context, "Legacy rain", "Legacy", "legacy-instance", null, now + 2))
        awaitAlert("legacy-instance")
        Notifications.clearDelivery(context, "old")
        assertTrue(manager.activeNotifications.any { it.id == AlertNotification.ALERT_ID })
        Notifications.clearDelivery(context, null)
        awaitAlert(null)
    }

    @SdkSuppress(minSdkVersion = 26)
    @Test fun silentAndSoundingAlertsTakeEachOthersPlace() {
        val sounding = context.getString(R.string.notification_channel_id)
        val silent = context.getString(R.string.silent_notification_channel_id)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, manager.getNotificationChannel(sounding).importance)
        assertEquals(NotificationManager.IMPORTANCE_LOW, manager.getNotificationChannel(silent).importance)

        val now = System.currentTimeMillis()
        fun channelOf(instance: String): String {
            awaitAlert(instance)
            return alert()!!.channelId
        }
        assertTrue(AlertNotification.show(context, "Rain", "Soon", "first", "first", now))
        assertEquals(sounding, channelOf("first"))
        assertTrue(AlertNotification.show(context, "Rain", "Another shower", "next", "next", now + 1, silent = true))
        assertEquals(silent, channelOf("next"))
        assertTrue(AlertNotification.show(context, "Hail", "Now", "hail", "hail", now + 2))
        assertEquals(sounding, channelOf("hail"))
    }

    /** Hands [data] to the app's messaging service, as FCM does. */
    private fun receive(data: Map<String, String>) {
        val service = MyFirebaseMessagingService()
        ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java)
            .apply { isAccessible = true }.invoke(service, context)
        service.onMessageReceived(RemoteMessage.Builder("device").setMessageId(data.getValue("delivery_id")).setData(data).build())
    }

    /** An alert that says nothing of a sound, as an older server sends it, has one. */
    @SdkSuppress(minSdkVersion = 26)
    @Test fun anAlertSoundsUnlessItsDataSaysOtherwise() {
        val sounding = context.getString(R.string.notification_channel_id)
        val silent = context.getString(R.string.silent_notification_channel_id)
        for ((sound, channel) in listOf("true" to sounding, "false" to silent, null to sounding)) {
            val id = java.util.UUID.randomUUID().toString()
            receive(mapOf("title" to "Rain", "body" to "Soon", "delivery_id" to id) + listOfNotNull(sound?.let { "sound" to it }))
            val deadline = android.os.SystemClock.uptimeMillis() + 5000
            while (alert()?.extras?.getString(Notifications.DELIVERY_ID) != id && android.os.SystemClock.uptimeMillis() < deadline) Thread.sleep(20)
            assertEquals(id, alert()?.extras?.getString(Notifications.DELIVERY_ID))
            assertEquals("sound $sound", channel, alert()?.channelId)
        }
    }

    @Test fun aSilentAlertIsClearedAndRememberedLikeAnyOther() {
        AlertHistory.clear(context)
        assertTrue(AlertNotification.show(context, "Shower", "Soon", "silent", "silent", System.currentTimeMillis(), silent = true))
        awaitAlert("silent")
        Notifications.clearDelivery(context, "silent")
        awaitAlert(null)
        assertEquals(listOf("Shower"), AlertHistory.load(context).map { it.title })
    }

    @Test fun duplicateDeliveryDoesNotReplaceOrRestoreTheAlert() {
        val now = System.currentTimeMillis()
        assertTrue(AlertNotification.show(context, "Rain", "First", "first-instance", "same", now))
        awaitAlert("first-instance")
        assertFalse(AlertNotification.show(context, "Rain", "Duplicate", "duplicate-instance", "same", now + 1))
        assertEquals("first-instance", manager.activeNotifications.single { it.id == AlertNotification.ALERT_ID }.notification.extras.getString(AlertNotification.INSTANCE))
        Notifications.clearDelivery(context, "same")
        awaitAlert(null)
        assertFalse(AlertNotification.show(context, "Rain", "Duplicate", "duplicate-instance", "same", now + 2))
        assertTrue(manager.activeNotifications.none { it.id == AlertNotification.ALERT_ID })
    }
}
