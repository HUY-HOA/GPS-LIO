package com.gps.lio.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.nio.charset.StandardCharsets
import java.util.UUID

object EventNotificationHelper {
    private const val CHANNEL_ID = "gps_lio_account_events"
    private const val PREFS = "gps_lio_notification_dedupe"
    private const val DEDUPE_PREFIX = "shown_"
    private const val MAX_DEDUPE_ITEMS = 500

    /**
     * Displays a local notification. When dedupeKey is supplied, the same event
     * received locally and later from Cloudflare is shown only once.
     *
     * Returns true when the event is already shown or has now been displayed.
     * Returns false when Android notification permission or the app/channel notification setting is disabled.
     */
    fun show(
        context: Context,
        id: String,
        title: String,
        body: String,
        dedupeKey: String? = null
    ): Boolean {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) return false
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false

        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val storedKey = dedupeKey?.let(::dedupePreferenceKey)
        if (storedKey != null && preferences.contains(storedKey)) {
            return true
        }

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Thông báo tài khoản và thiết bị",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            manager.getNotificationChannel(CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE
        ) return false

        val notificationId = dedupeKey?.let(::stableNotificationId) ?: id.hashCode()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .build()

        manager.notify(notificationId, notification)

        if (storedKey != null) {
            val editor = preferences.edit().putLong(storedKey, System.currentTimeMillis())
            val oldKeys = preferences.all
                .filterKeys { it.startsWith(DEDUPE_PREFIX) }
                .entries
                .sortedBy { (key, value) -> (value as? Long) ?: 0L }
            if (oldKeys.size >= MAX_DEDUPE_ITEMS) {
                oldKeys.take(oldKeys.size - MAX_DEDUPE_ITEMS + 1)
                    .forEach { (key, _) -> editor.remove(key) }
            }
            editor.apply()
        }
        return true
    }

    private fun dedupePreferenceKey(value: String): String =
        DEDUPE_PREFIX + UUID.nameUUIDFromBytes(
            value.toByteArray(StandardCharsets.UTF_8)
        ).toString()

    private fun stableNotificationId(value: String): Int =
        UUID.nameUUIDFromBytes(value.toByteArray(StandardCharsets.UTF_8))
            .hashCode() and 0x7fffffff
}
