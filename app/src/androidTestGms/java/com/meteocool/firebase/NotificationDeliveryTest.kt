package com.meteocool.firebase

import android.app.NotificationManager
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.meteocool.app.app
import com.meteocool.environment.MeteocoolEnvironment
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
        Notifications.createChannel(context)
    }

    @After fun cleanUp() { Notifications.clearAll(context) }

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
