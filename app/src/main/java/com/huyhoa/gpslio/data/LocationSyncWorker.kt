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
            val pendingLogoutTokens = SessionStore.pendingLogoutTokens(applicationContext)
            for (pendingLogoutToken in pendingLogoutTokens) {
                kotlinx.coroutines.runBlocking {
                    ApiClient.revokeSession(applicationContext, pendingLogoutToken)
                }
                SessionStore.clearPendingLogout(applicationContext, pendingLogoutToken)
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
