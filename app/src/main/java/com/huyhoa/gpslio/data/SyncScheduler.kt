package com.huyhoa.gpslio.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object SyncScheduler {
    private const val ONE_TIME_NAME = "gps_lio_location_sync"
    private const val PERIODIC_NAME = "gps_lio_periodic_sync"
    private const val SESSION_REVOCATION_NAME = "gps_lio_session_revocation"
    private const val PREFS_NAME = "gps_lio_sync_throttle"
    private const val LAST_ENQUEUE_AT = "last_enqueue_at"

    fun enqueueSessionRevocation(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<LocationSyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            SESSION_REVOCATION_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancelPeriodic(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_NAME)
    }

    @Synchronized
    fun enqueue(context: Context, minimumIntervalMillis: Long = 0L) {
        if (minimumIntervalMillis > 0L) {
            val prefs = context.applicationContext.getSharedPreferences(
                PREFS_NAME,
                Context.MODE_PRIVATE
            )
            val now = System.currentTimeMillis()
            val previous = prefs.getLong(LAST_ENQUEUE_AT, 0L)
            if (previous > 0L && now >= previous && now - previous < minimumIntervalMillis) {
                return
            }
            prefs.edit().putLong(LAST_ENQUEUE_AT, now).apply()
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<LocationSyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            ONE_TIME_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )

        val periodic = PeriodicWorkRequestBuilder<LocationSyncWorker>(
            15,
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            periodic
        )
    }
}
