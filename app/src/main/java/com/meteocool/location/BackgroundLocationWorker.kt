package com.meteocool.location

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.meteocool.app.app
import com.meteocool.location.service.LocationProviders
import com.meteocool.permissions.PermUtils
import timber.log.Timber
import java.util.concurrent.TimeUnit

/**
 * Keeps the registration's location current while the app is closed, every
 * 15 minutes, which is as often as WorkManager allows.
 */
class BackgroundLocationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext.app
        if (!PermUtils.isBackgroundLocationPermissionGranted(applicationContext)) {
            // Taken back since the worker was scheduled; say so once.
            LocationPermissionWarning.notifyIfNeeded(applicationContext)
        }
        if (!app.registration.canRegister()) {
            if (app.prefs.registrationOrigin != null) {
                app.registration.refreshAuthorization().join()
            }
            return Result.success()
        }
        if (!app.registration.canRegisterInBackground()) return Result.success()
        val fix = LocationProviders.currentLocation(applicationContext) ?: return Result.success()
        app.prefs.saveLastLocation(fix)
        val ok = app.registration.submit(fix, background = true)
        Timber.i("Background location update ${if (ok) "sent" else "failed"}")
        return if (ok || runAttemptCount >= 1) Result.success() else Result.retry()
    }

    companion object {
        private const val NAME = "location_updater"

        /** Scheduled only when alerts are on and the app may use location while closed. */
        fun schedule(context: Context, delayFirst: Boolean = false) {
            val app = context.app
            if (!app.registration.canRegisterInBackground()) {
                cancel(context)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val builder = PeriodicWorkRequestBuilder<BackgroundLocationWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
            if (delayFirst) builder.setInitialDelay(15, TimeUnit.MINUTES)
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, builder.build())
        }

        /** Debug builds: run the worker now rather than in 15 minutes. */
        fun runOnce(context: Context) {
            WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<BackgroundLocationWorker>().build())
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NAME)
        }
    }
}
