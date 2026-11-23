package com.huyhoa.gpslio.map

data class HistoryRoutePoint(
    val id: String,
    val latitude: Double,
    val longitude: Double,
    val speedMetersPerSecond: Double?,
    val accelerationMetersPerSecondSquared: Double?,
    val motionState: String,
    val capturedAtMillis: Long,
    val eventLabel: String? = null
)
