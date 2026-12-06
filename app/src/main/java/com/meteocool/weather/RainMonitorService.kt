package com.meteocool.weather

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.annotation.SuppressLint
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.meteocool.R
import com.meteocool.app.app
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.location.service.LocationProviders
import com.meteocool.permissions.PermUtils
import kotlinx.coroutines.*

/** A bounded monitoring session, started only by the reader's Track this rain button. */
class RainMonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var running: Job? = null
    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("ForegroundServiceType") // AGP 8.13 checks the GMS flavor manifest; the types are declared in main.
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP || !PermUtils.areNotificationsEnabled(this) || !PermUtils.isLocationPermissionGranted(this)) {
            stopSelf(); return START_NOT_STICKY
        }
        if (running?.isActive == true) return START_NOT_STICKY
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.rain_monitor), NotificationManager.IMPORTANCE_LOW))
        startForeground(ID, notification(getString(R.string.rain_checking)),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        running = scope.launch {
            val origin = MeteocoolEnvironment.currentApiBase
            val began = android.os.SystemClock.elapsedRealtime()
            val policy = MonitorPolicy()
            try {
                while (isActive && android.os.SystemClock.elapsedRealtime() - began < 2 * 60 * 60 * 1000 &&
                    origin == MeteocoolEnvironment.currentApiBase && PermUtils.areNotificationsEnabled(this@RainMonitorService)) {
                    val fix = LocationProviders.currentLocation(this@RainMonitorService)
                    val validFix = fix?.takeIf { System.currentTimeMillis() - it.timeMillis in 0..60_000 && it.accuracy in 0f..1000f }
                    if (validFix != null) app.prefs.saveLastLocation(validFix)
                    val forecast = validFix?.let { WeatherData.forecast(this@RainMonitorService, it.latitude, it.longitude) }
                    if (origin != MeteocoolEnvironment.currentApiBase) break
                    val text = forecast?.let { RainText.summary(this@RainMonitorService, it) } ?: getString(R.string.rain_unavailable)
                    val decision = policy.onTick(forecast?.phase())
                    val timeout = (decision as? TickDecision.Delay)?.timeoutAfterMs ?: MIN_TIMEOUT_MS
                    getSystemService(NotificationManager::class.java).notify(ID, notification(text, timeout))
                    when (decision) {
                        TickDecision.Stop -> break
                        is TickDecision.Delay -> delay(decision.delayMs)
                    }
                }
            } finally { stopSelf() }
        }
        return START_NOT_STICKY
    }

    private fun notification(text: String, timeoutAfterMs: Long = MIN_TIMEOUT_MS): android.app.Notification {
        val stop = PendingIntent.getService(this, 0, Intent(this, RainMonitorService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(this, 0, Intent(this, RainStatusActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.png_firebase_push)
            .setContentTitle(getString(R.string.rain_monitor)).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setOngoing(true)
            .setOnlyAlertOnce(true).setRequestPromotedOngoing(true).setContentIntent(open).setDeleteIntent(stop)
            .addAction(0, getString(R.string.rain_stop), stop).setTimeoutAfter(timeoutAfterMs).build()
    }

    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }
    override fun onDestroy() { scope.cancel(); stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy() }

    internal sealed interface TickDecision {
        data class Delay(val delayMs: Long, val timeoutAfterMs: Long) : TickDecision
        data object Stop : TickDecision
    }

    internal class MonitorPolicy {
        private var failures = 0
        private var unavailable = 0

        fun onTick(phase: RainForecast.Phase?): TickDecision = when (phase) {
            RainForecast.Phase.Dry -> TickDecision.Stop
            is RainForecast.Phase.Raining, is RainForecast.Phase.Approaching -> {
                failures = 0
                unavailable = 0
                TickDecision.Delay(ACTIVE_INTERVAL_MS, timeoutFor(ACTIVE_INTERVAL_MS))
            }
            RainForecast.Phase.Unavailable -> {
                unavailable += 1
                failures += 1
                if (unavailable >= MAX_CONSECUTIVE_UNAVAILABLE || failures >= MAX_CONSECUTIVE_FAILURES) {
                    TickDecision.Stop
                } else {
                    val delay = backoffDelay(maxOf(failures, unavailable))
                    TickDecision.Delay(delay, timeoutFor(delay))
                }
            }
            null -> {
                failures += 1
                if (failures >= MAX_CONSECUTIVE_FAILURES) {
                    TickDecision.Stop
                } else {
                    val delay = backoffDelay(maxOf(failures, unavailable))
                    TickDecision.Delay(delay, timeoutFor(delay))
                }
            }
        }
    }

    companion object {
        const val ID = 702
        const val CHANNEL = "rain_monitor"
        const val STOP = "com.meteocool.STOP_RAIN"
        const val ACTIVE_INTERVAL_MS = 60_000L
        const val MAX_BACKOFF_MS = 300_000L
        const val MIN_TIMEOUT_MS = 3 * 60_000L
        const val MAX_CONSECUTIVE_FAILURES = 6
        const val MAX_CONSECUTIVE_UNAVAILABLE = 3

        fun backoffDelay(consecutiveErrors: Int): Long =
            minOf(MAX_BACKOFF_MS, ACTIVE_INTERVAL_MS shl (consecutiveErrors - 1).coerceIn(0, 3))

        fun timeoutFor(nextDelayMs: Long): Long = maxOf(MIN_TIMEOUT_MS, nextDelayMs + 2 * 60_000L)
    }
}
