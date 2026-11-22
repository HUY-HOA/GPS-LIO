package com.huyhoa.gpslio.data

import android.content.Context
import com.huyhoa.gpslio.location.LocationFix
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object GeofenceMonitor {
    private const val PREFS = "gps_lio_geofences"
    private const val CACHE_KEY = "server_cache"
    private const val STATE_PREFIX = "inside_"
    private const val CHANNEL_ID = "gps_lio_geofence_events"

    private fun cacheKey(context: Context): String =
        CACHE_KEY + "_" + DeviceStore.id(context)

    private fun stateKey(context: Context, fenceId: String): String =
        STATE_PREFIX + DeviceStore.id(context) + "_" + fenceId

    fun cache(context: Context, fences: JSONArray) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(cacheKey(context), fences.toString())
            .apply()
    }

    fun cached(context: Context): JSONArray {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(cacheKey(context), null) ?: return JSONArray()
        return runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
    }

    fun check(context: Context, fix: LocationFix) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val fences = cached(context)
        for (index in 0 until fences.length()) {
            val fence = fences.optJSONObject(index) ?: continue
            if (fence.optInt("enabled", 1) != 1) continue
            if (fence.optString("device_id") != DeviceStore.id(context)) continue

            val id = fence.optString("id")
            if (id.isBlank()) continue

            val distance = distanceMeters(
                fix.latitude,
                fix.longitude,
                fence.optDouble("latitude"),
                fence.optDouble("longitude")
            )
            val inside = distance <= fence.optDouble("radius_meters", 200.0)
            val stateKey = stateKey(context, id)
            val hadPreviousState = prefs.contains(stateKey)
            val previousInside = prefs.getBoolean(stateKey, false)

            prefs.edit().putBoolean(stateKey, inside).apply()

            if (hadPreviousState && previousInside != inside) {
                val eventType = if (inside) "entered" else "exited"
                val dedupeKey = "geofence:" + id + ":" + fix.id
                EventNotificationHelper.show(
                    context,
                    dedupeKey,
                    fence.optString("name", "Vùng đã đặt"),
                    if (inside) "Thiết bị đã đi vào vùng" else "Thiết bị đã rời khỏi vùng",
                    dedupeKey
                )
            }
        }
    }

    private fun distanceMeters(
        latitudeA: Double,
        longitudeA: Double,
        latitudeB: Double,
        longitudeB: Double
    ): Double {
        val earthRadius = 6_371_000.0
        val latDelta = Math.toRadians(latitudeB - latitudeA)
        val lonDelta = Math.toRadians(longitudeB - longitudeA)
        val a = sin(latDelta / 2).pow(2.0) +
            cos(Math.toRadians(latitudeA)) *
            cos(Math.toRadians(latitudeB)) *
            sin(lonDelta / 2).pow(2.0)
        val safeA = a.coerceIn(0.0, 1.0)
        return earthRadius * 2.0 * atan2(sqrt(safeA), sqrt(1.0 - safeA))
    }
}
