package com.huyhoa.gpslio.location

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.huyhoa.gpslio.MainActivity
import com.huyhoa.gpslio.data.GeofenceMonitor
import com.huyhoa.gpslio.data.LocationQueueDb
import com.huyhoa.gpslio.data.SyncScheduler
import com.huyhoa.gpslio.data.SessionStore
import java.util.UUID

class LocationTrackingService : Service(), LocationListener {

    private lateinit var locationManager: LocationManager
    private var lastAcceptedLocation: Location? = null
    private var lastAcceptedAtMillis: Long = 0L
    private var locationThread: HandlerThread? = null
    private var locationLooper: Looper? = null

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        locationThread = HandlerThread("GPS-LIO-Location").apply { start() }
        locationLooper = locationThread?.looper
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return when (intent?.action) {
            ACTION_STOP -> {
                stopTracking()
                START_NOT_STICKY
            }
            else -> {
                startTracking()
                START_STICKY
            }
        }
    }

    private fun startTracking() {
        if (TrackingState.isTracking.value) return
        if (SessionStore.token(this).isNullOrBlank()) {
            TrackingState.setStatus("Hãy đăng nhập trước khi bật theo dõi")
            stopSelf()
            return
        }

        val fineGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!fineGranted) {
            TrackingState.setStatus(
                if (coarseGranted) {
                    "Cần bật quyền Sử dụng vị trí chính xác để theo dõi"
                } else {
                    "Chưa được cấp quyền vị trí chính xác"
                }
            )
            stopSelf()
            return
        }

        try {
            val gpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
            val networkEnabled = locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            if (!gpsEnabled && !networkEnabled) {
                TrackingState.setTracking(false)
                TrackingState.setStatus("Hãy bật dịch vụ vị trí của điện thoại")
                stopSelf()
                return
            }

            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }

            TrackingState.setTracking(true)

            if (gpsEnabled) {
                locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    BASE_INTERVAL_MILLIS,
                    0f,
                    this,
                    locationLooper ?: Looper.getMainLooper()
                )
            }

            if (networkEnabled) {
                locationManager.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    BASE_INTERVAL_MILLIS,
                    0f,
                    this,
                    locationLooper ?: Looper.getMainLooper()
                )
            }
        } catch (_: SecurityException) {
            TrackingState.setStatus("Không đủ quyền để lấy vị trí")
            stopTracking()
        } catch (_: IllegalArgumentException) {
            TrackingState.setStatus("Thiết bị không hỗ trợ nguồn vị trí yêu cầu")
            stopTracking()
        }
    }

    override fun onLocationChanged(location: Location) {
        if (location.hasAccuracy() && location.accuracy > MAX_ACCEPTED_ACCURACY_METERS) return

        val previous = lastAcceptedLocation
        val distanceMeters = previous?.distanceTo(location) ?: Float.MAX_VALUE
        val moving = (location.hasSpeed() && location.speed > MOVING_SPEED_METERS_PER_SECOND) ||
            distanceMeters >= MOVING_DISTANCE_METERS
        val minimumInterval = if (moving) MOVING_INTERVAL_MILLIS else STATIONARY_INTERVAL_MILLIS
        val now = System.currentTimeMillis()

        if (lastAcceptedAtMillis > 0L && now - lastAcceptedAtMillis < minimumInterval) {
            if (!moving || distanceMeters < MOVING_DISTANCE_METERS) return
        }

        lastAcceptedLocation = Location(location)
        lastAcceptedAtMillis = now

        val fix = LocationFix(
                id = UUID.randomUUID().toString(),
                latitude = location.latitude,
                longitude = location.longitude,
                accuracyMeters = if (location.hasAccuracy()) location.accuracy else -1f,
                capturedAtMillis = location.time
            )
        TrackingState.updateLocation(fix)
        LocationQueueDb.get(this).enqueue(fix)
        GeofenceMonitor.check(this, fix)
        SyncScheduler.enqueue(this)
    }

    override fun onProviderDisabled(provider: String) {
        val hasAnyProvider = runCatching {
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)

        if (hasAnyProvider) {
            TrackingState.setStatus("Một nguồn vị trí đã tắt; GPS-LIO tiếp tục dùng nguồn còn lại")
        } else {
            runCatching { locationManager.removeUpdates(this) }
            TrackingState.setTracking(false)
            TrackingState.setStatus("Dịch vụ vị trí đã tắt. Bật GPS hoặc mạng định vị để tiếp tục.")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onProviderEnabled(provider: String) {
        TrackingState.setStatus("Nguồn vị trí đã bật: " + provider)
    }

    @Deprecated("Deprecated by the platform; retained for compatibility with API 26+")
    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit

    private fun stopTracking() {
        runCatching { locationManager.removeUpdates(this) }
        releaseLocationThread()
        TrackingState.setTracking(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java)
        val openAppPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, LocationTrackingService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("GPS-LIO đang theo dõi")
            .setContentText("Chạm để mở ứng dụng hoặc dừng theo dõi")
            .setContentIntent(openAppPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_pause, "Dừng", stopPendingIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Theo dõi vị trí",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun releaseLocationThread() {
        locationThread?.quitSafely()
        locationThread = null
        locationLooper = null
    }

    override fun onDestroy() {
        runCatching { locationManager.removeUpdates(this) }
        releaseLocationThread()
        TrackingState.setTracking(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.huyhoa.gpslio.action.START_TRACKING"
        const val ACTION_STOP = "com.huyhoa.gpslio.action.STOP_TRACKING"

        private const val CHANNEL_ID = "gps_lio_tracking"
        private const val NOTIFICATION_ID = 7101
        private const val BASE_INTERVAL_MILLIS = 15_000L
        private const val MOVING_INTERVAL_MILLIS = 15_000L
        private const val STATIONARY_INTERVAL_MILLIS = 300_000L
        private const val MOVING_DISTANCE_METERS = 25f
        private const val MOVING_SPEED_METERS_PER_SECOND = 1.2f
        private const val MAX_ACCEPTED_ACCURACY_METERS = 120f

        fun start(context: Context) {
            val intent = Intent(context, LocationTrackingService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, LocationTrackingService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
