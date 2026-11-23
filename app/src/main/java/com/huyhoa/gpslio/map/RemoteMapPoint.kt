package com.huyhoa.gpslio.map

data class RemoteMapPoint(
    val deviceId: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Double,
    val capturedAt: Long,
    val ownerName: String = name,
    val pictureUrl: String = ""
)
