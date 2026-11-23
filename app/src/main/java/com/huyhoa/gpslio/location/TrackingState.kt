package com.huyhoa.gpslio.location

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class LocationFix(
    val id: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val capturedAtMillis: Long,
    val speedMetersPerSecond: Float = -1f,
    val altitudeMeters: Double? = null,
    val accelerationMetersPerSecondSquared: Float = 0f,
    val motionState: String = "UNKNOWN"
)

object TrackingState {
    private val mutableIsTracking = MutableStateFlow(false)
    private val mutableLastFix = MutableStateFlow<LocationFix?>(null)
    private val mutableStatus = MutableStateFlow("Theo dõi chưa được bật")

    val isTracking = mutableIsTracking.asStateFlow()
    val lastFix = mutableLastFix.asStateFlow()
    val status = mutableStatus.asStateFlow()

    fun setTracking(enabled: Boolean) {
        mutableIsTracking.value = enabled
        mutableStatus.value = if (enabled) "Đang theo dõi vị trí" else "Theo dõi đã tắt"
    }

    fun updateLocation(fix: LocationFix) {
        mutableLastFix.value = fix
        mutableStatus.value = "Đã cập nhật vị trí"
    }

    fun setStatus(message: String) {
        mutableStatus.value = message
    }
}
