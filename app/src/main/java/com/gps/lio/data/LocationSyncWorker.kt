package com.gps.lio.data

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

            var syncFailed = false
            runCatching {
                ApiClient.syncPending(applicationContext)
            }.onFailure {
                syncFailed = true
            }
            // Notification delivery must still run when a queued GPS upload fails.
            runCatching {
                kotlinx.coroutines.runBlocking {
                    ApiClient.pollNotifications(applicationContext)
                }
            }.onFailure {
                syncFailed = true
            }
            if (syncFailed) Result.retry() else Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
