package com.huyhoa.gpslio.data

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

class LocationSyncWorker(
    context: Context,
    params: WorkerParameters
) : Worker(context, params) {

    override fun doWork(): Result {
        return try {
            val pendingLogoutToken = SessionStore.pendingLogoutToken(applicationContext)
            if (!pendingLogoutToken.isNullOrBlank()) {
                kotlinx.coroutines.runBlocking {
                    ApiClient.revokeSession(applicationContext, pendingLogoutToken)
                }
                SessionStore.clearPendingLogout(applicationContext)
            }

            if (SessionStore.token(applicationContext).isNullOrBlank()) {
                return Result.success()
            }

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
