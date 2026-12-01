package com.gps.lio.data

import android.content.Context

/**
 * GPS-LIO no longer posts account, device, or geofence event alerts to Android.
 * Foreground-service status notifications remain in LocationTrackingService.
 */
object EventNotificationHelper {
    fun show(
        context: Context,
        id: String,
        title: String,
        body: String,
        dedupeKey: String? = null
    ): Boolean = false
}
