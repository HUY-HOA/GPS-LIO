package com.huyhoa.gpslio.map

import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.Gravity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.huyhoa.gpslio.location.LocationFix
import org.maplibre.android.MapLibre
import org.maplibre.android.annotations.Marker
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.annotations.Polyline
import org.maplibre.android.annotations.PolylineOptions
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView

private const val LIBERTY_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
private const val DARK_STYLE_URL = "https://tiles.openfreemap.org/styles/dark"

@Composable
fun LibertyMap(
    darkMode: Boolean,
    lastFix: LocationFix?,
    remotePoints: List<RemoteMapPoint>,
    recenterRequest: Int,
    modifier: Modifier = Modifier,
    historyRoute: List<HistoryRoutePoint> = emptyList()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember(context) { createMapView(context) }
    var mapInstance by remember { mutableStateOf<MapLibreMap?>(null) }
    var userMarker by remember { mutableStateOf<Marker?>(null) }
    var remoteMarkers by remember { mutableStateOf<Map<String, Marker>>(emptyMap()) }
    var historyPolylines by remember { mutableStateOf<List<Polyline>>(emptyList()) }
    var historyMarkers by remember { mutableStateOf<List<Marker>>(emptyList()) }
    var firstFixHandled by remember { mutableStateOf(false) }

    AndroidView(
        factory = {
            mapView.apply {
                getMapAsync { map ->
                    mapInstance = map

                    // Place the built-in north compass at the lower-right of the map,
                    // aligned with the current-location control below the map.
                    val density = context.resources.displayMetrics.density
                    val compassRightMargin = (12f * density).toInt()
                    val compassBottomMargin = (12f * density).toInt()
                    map.uiSettings.apply {
                        setCompassGravity(Gravity.BOTTOM or Gravity.END)
                        setCompassMargins(
                            0,
                            0,
                            compassRightMargin,
                            compassBottomMargin
                        )
                    }

                    map.cameraPosition = CameraPosition.Builder()
                        .target(LatLng(20.0, 0.0))
                        .zoom(1.5)
                        .build()
                }
            }
        },
        modifier = modifier
    )

    LaunchedEffect(darkMode, mapInstance) {
        mapInstance?.setStyle(styleUrl(darkMode))
    }

    LaunchedEffect(recenterRequest, lastFix, mapInstance) {
        if (recenterRequest == 0) return@LaunchedEffect
        val fix = lastFix ?: return@LaunchedEffect
        val map = mapInstance ?: return@LaunchedEffect
        map.animateCamera(
            CameraUpdateFactory.newLatLngZoom(
                LatLng(fix.latitude, fix.longitude),
                16.0
            )
        )
    }

    LaunchedEffect(lastFix, mapInstance) {
        val fix = lastFix ?: return@LaunchedEffect
        val map = mapInstance ?: return@LaunchedEffect
        val point = LatLng(fix.latitude, fix.longitude)

        val markerText = "Sai số ước tính: " + fix.accuracyMeters + " m"
        val existingMarker = userMarker
        if (existingMarker == null) {
            userMarker = map.addMarker(
                MarkerOptions()
                    .position(point)
                    .title("Vị trí thiết bị này")
                    .snippet(markerText)
            )
        } else if (
            existingMarker.position.latitude != point.latitude ||
            existingMarker.position.longitude != point.longitude ||
            existingMarker.snippet != markerText
        ) {
            existingMarker.position = point
            existingMarker.snippet = markerText
            map.updateMarker(existingMarker)
        }

        if (!firstFixHandled) {
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(point, 16.0))
            firstFixHandled = true
        }
    }

    LaunchedEffect(historyRoute, mapInstance) {
        val map = mapInstance ?: return@LaunchedEffect

        historyPolylines.forEach { runCatching { map.removePolyline(it) } }
        historyMarkers.forEach { runCatching { map.removeMarker(it) } }
        historyPolylines = emptyList()
        historyMarkers = emptyList()

        if (historyRoute.isEmpty()) return@LaunchedEffect

        val route = historyRoute.sortedBy { it.capturedAtMillis }
        val coordinates = route.map { LatLng(it.latitude, it.longitude) }
        val drawnLines = mutableListOf<Polyline>()
        coordinates.zipWithNext().forEachIndexed { index, pair ->
            val point = route[index + 1]
            val line = PolylineOptions()
                .add(pair.first)
                .add(pair.second)
                .color(routeSegmentColor(point))
                .width(5f)
            drawnLines += map.addPolyline(line)
        }
        historyPolylines = drawnLines

        val drawnMarkers = mutableListOf<Marker>()
        val first = route.first()
        drawnMarkers += map.addMarker(
            MarkerOptions()
                .position(LatLng(first.latitude, first.longitude))
                .title("Bắt đầu hành trình")
                .snippet(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(first.capturedAtMillis)))
        )
        val last = route.last()
        if (route.size > 1) {
            drawnMarkers += map.addMarker(
                MarkerOptions()
                    .position(LatLng(last.latitude, last.longitude))
                    .title("Kết thúc hành trình")
                    .snippet(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(last.capturedAtMillis)))
            )
        }

        route.filter { !it.eventLabel.isNullOrBlank() }.forEach { event ->
            drawnMarkers += map.addMarker(
                MarkerOptions()
                    .position(LatLng(event.latitude, event.longitude))
                    .title(event.eventLabel)
                    .snippet(
                        java.text.DateFormat.getDateTimeInstance(
                            java.text.DateFormat.MEDIUM,
                            java.text.DateFormat.MEDIUM
                        ).format(java.util.Date(event.capturedAtMillis)) +
                            " · " + formatRouteSpeed(event.speedMetersPerSecond)
                    )
            )
        }
        historyMarkers = drawnMarkers

        if (coordinates.size > 1) {
            runCatching {
                val boundsBuilder = LatLngBounds.Builder()
                coordinates.forEach { boundsBuilder.include(it) }
                map.animateCamera(
                    CameraUpdateFactory.newLatLngBounds(boundsBuilder.build(), 48)
                )
            }
        } else {
            map.animateCamera(
                CameraUpdateFactory.newLatLngZoom(coordinates.first(), 16.0)
            )
        }
    }

    LaunchedEffect(remotePoints, mapInstance) {
        val map = mapInstance ?: return@LaunchedEffect
        val currentIds = remotePoints.map { it.deviceId }.toSet()
        remoteMarkers.filterKeys { it !in currentIds }.values.forEach { marker ->
            map.removeMarker(marker)
        }
        val nextMarkers = remoteMarkers.filterKeys { it in currentIds }.toMutableMap()
        remotePoints.forEach { point ->
            val position = LatLng(point.latitude, point.longitude)
            val snippet = "Cập nhật: " + point.capturedAt
            val marker = nextMarkers[point.deviceId]
            if (marker == null) {
                nextMarkers[point.deviceId] = map.addMarker(
                    MarkerOptions()
                        .position(position)
                        .title(point.name)
                        .snippet(snippet)
                )
            } else if (
                marker.position.latitude != position.latitude ||
                marker.position.longitude != position.longitude ||
                marker.title != point.name ||
                marker.snippet != snippet
            ) {
                marker.position = position
                marker.title = point.name
                marker.snippet = snippet
                map.updateMarker(marker)
            }
        }
        remoteMarkers = nextMarkers
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        val currentState = lifecycleOwner.lifecycle.currentState
        if (currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStart()
        if (currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onResume()

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }
}

private fun routeSegmentColor(point: HistoryRoutePoint): Int {
    return when (point.motionState) {
        "STOPPED" -> AndroidColor.rgb(120, 130, 140)
        "SUDDEN_STOP" -> AndroidColor.rgb(220, 38, 38)
        "ACCELERATING" -> AndroidColor.rgb(249, 115, 22)
        "DECELERATING" -> AndroidColor.rgb(168, 85, 247)
        else -> {
            val speedKmh = (point.speedMetersPerSecond ?: 0.0) * 3.6
            when {
                speedKmh < 20.0 -> AndroidColor.rgb(34, 197, 94)
                speedKmh < 50.0 -> AndroidColor.rgb(59, 130, 246)
                speedKmh < 80.0 -> AndroidColor.rgb(245, 158, 11)
                else -> AndroidColor.rgb(239, 68, 68)
            }
        }
    }
}

private fun formatRouteSpeed(speedMetersPerSecond: Double?): String {
    val speedKmh = ((speedMetersPerSecond ?: 0.0) * 3.6).coerceAtLeast(0.0)
    return String.format(java.util.Locale.getDefault(), "%.0f km/h", speedKmh)
}

private fun createMapView(context: Context): MapView {
    MapLibre.getInstance(context.applicationContext)
    return MapView(context).apply {
        onCreate(Bundle())
    }
}

private fun styleUrl(darkMode: Boolean): String =
    if (darkMode) DARK_STYLE_URL else LIBERTY_STYLE_URL
