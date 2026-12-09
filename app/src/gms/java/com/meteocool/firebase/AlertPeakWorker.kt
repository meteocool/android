package com.meteocool.firebase

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.notifications.AlertHistory
import com.meteocool.notifications.AlertPeak
import com.meteocool.weather.WeatherData

/**
 * Gives a recorded alert the intensity its message did not carry: the peak of the forecast at the
 * alert's place. Runs apart from FCM's callback, which must not wait for the network, and only
 * for a short while after the alert: later the forecast no longer describes what it warned about.
 */
class AlertPeakWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result {
        val request = inputData.getString(REQUEST) ?: return Result.success()
        val origin = inputData.getString(ORIGIN) ?: return Result.success()
        val received = inputData.getLong(RECEIVED, 0)
        val now = System.currentTimeMillis()
        if (origin != MeteocoolEnvironment.currentApiBase || now - received !in 0..MAX_AGE_MILLIS) return Result.success()
        val forecast = WeatherData.forecast(
            applicationContext,
            inputData.getDouble(LATITUDE, Double.NaN),
            inputData.getDouble(LONGITUDE, Double.NaN),
        ) ?: return retryOrGiveUp()
        val peak = AlertPeak.dbz(forecast, now / 1000) ?: return Result.success()
        AlertHistory.update(applicationContext, request) { it.copy(dbz = peak) }
        return Result.success()
    }

    private fun retryOrGiveUp(): Result = if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.success()

    companion object {
        private const val REQUEST = "request"
        private const val ORIGIN = "origin"
        private const val RECEIVED = "received"
        private const val LATITUDE = "latitude"
        private const val LONGITUDE = "longitude"
        private const val MAX_AGE_MILLIS = 15L * 60 * 1000
        private const val MAX_ATTEMPTS = 3

        /** One job per alert; a redelivered message doesn't start a second. */
        fun enqueue(context: Context, request: String, latitude: Double, longitude: Double, received: Long) {
            val work = OneTimeWorkRequestBuilder<AlertPeakWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInputData(
                    workDataOf(
                        REQUEST to request,
                        ORIGIN to MeteocoolEnvironment.currentApiBase,
                        RECEIVED to received,
                        LATITUDE to latitude,
                        LONGITUDE to longitude,
                    ),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("alert-peak-$request", ExistingWorkPolicy.KEEP, work)
        }
    }
}
