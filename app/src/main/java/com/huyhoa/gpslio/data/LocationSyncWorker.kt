package com.huyhoa.gpslio.data

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

class LocationSyncWorker(
    context: Context,
    params: WorkerParameters
) : Worker(context, params) {

    override fun doWork(): Result {
        if (SessionStore.token(applicationContext).isNullOrBlank()) {
            return Result.success()
        }

        return try {
            ApiClient.syncPending(applicationContext)
            kotlinx.coroutines.runBlocking {
                ApiClient.pollNotifications(applicationContext)
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
