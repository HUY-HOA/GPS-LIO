package com.huyhoa.gpslio.data

import android.content.Context
import android.os.Build
import java.util.UUID

object DeviceStore {
    private const val PREFS = "gps_lio_device"
    private const val ID_KEY = "installation_id"

    fun id(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = prefs.getString(ID_KEY, null)
        if (!saved.isNullOrBlank()) return saved
        val created = UUID.randomUUID().toString()
        prefs.edit().putString(ID_KEY, created).apply()
        return created
    }

    fun displayName(): String =
        Build.MODEL?.takeIf { it.isNotBlank() } ?: "Thiết bị Android"

    fun model(): String = listOf(Build.MANUFACTURER, Build.MODEL)
        .filterNotNull()
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString(" ")
}
