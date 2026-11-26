package com.gps.lio.location

import android.Manifest
import android.annotation.SuppressLint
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
import com.gps.lio.MainActivity
import com.gps.lio.data.GeofenceMonitor
import com.gps.lio.data.LocationQueueDb
import com.gps.lio.data.SyncScheduler
import com.gps.lio.data.SessionStore
import java.util.UUID

private data class MotionSample(
    val speedMetersPerSecond: Float,
    val accelerationMetersPerSecondSquared: Float,
    val state: String,
    val isImportantEvent: Boolean
)

class LocationTrackingService : Service(), LocationListener {

    private lateinit var locationManager: LocationManager
    private var lastAcceptedLocation: Location? = null
    private var lastAcceptedAtMillis: Long = 0L
    private var lastObservedLocation: Location? = null
    private var lastMotionAtMillis: Long = 0L
    private var stableFixCount: Int = 0
    private var movingMode: Boolean = true
    private var lastMeasuredSpeedMetersPerSecond: Float = 0f
    private var lastMotionEventRecordedAtMillis: Long = 0L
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

    @SuppressLint("MissingPermission")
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

            lastAcceptedLocation = null
            lastAcceptedAtMillis = 0L
            lastObservedLocation = null
            lastMotionAtMillis = System.currentTimeMillis()
            stableFixCount = 0
            movingMode = true
            lastMeasuredSpeedMetersPerSecond = 0f
            lastMotionEventRecordedAtMillis = 0L
            TrackingState.setTracking(true)
            requestLocationUpdatesForMode(gpsEnabled, networkEnabled)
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

        val now = System.currentTimeMillis()
        val motion = updateMotionMode(location, now)

        val fix = LocationFix(
            id = UUID.randomUUID().toString(),
            latitude = location.latitude,
            longitude = location.longitude,
            accuracyMeters = if (location.hasAccuracy()) location.accuracy else -1f,
            capturedAtMillis = location.time,
            speedMetersPerSecond = motion.speedMetersPerSecond,
            altitudeMeters = if (location.hasAltitude()) location.altitude else null,
            accelerationMetersPerSecondSquared = motion.accelerationMetersPerSecondSquared,
            motionState = motion.state
        )
        // The live marker follows every accepted GPS fix; history uses a filtered cadence.
        TrackingState.updateLocation(fix)

        val previous = lastAcceptedLocation
        val distanceFromLastAccepted = previous?.distanceTo(location) ?: Float.MAX_VALUE
        val minimumDistance = if (movingMode) MOVING_RECORD_DISTANCE_METERS else STATIONARY_RECORD_DISTANCE_METERS
        val maximumInterval = if (movingMode) MOVING_RECORD_INTERVAL_MILLIS else STATIONARY_RECORD_INTERVAL_MILLIS
        val elapsedSinceRecord = now - lastAcceptedAtMillis
        val eventCooldownElapsed = now - lastMotionEventRecordedAtMillis >= MOTION_EVENT_COOLDOWN_MILLIS
        val importantEvent = motion.isImportantEvent && eventCooldownElapsed

        // Preserve an acceleration/sudden-stop event even when it occurs between regular samples.
        if (
            previous != null &&
            elapsedSinceRecord < MINIMUM_RECORD_GAP_MILLIS &&
            !importantEvent
        ) {
            return
        }
        // Drop stationary GPS drift; keep one heartbeat location periodically.
        if (
            !importantEvent &&
            previous != null &&
            distanceFromLastAccepted < minimumDistance &&
            elapsedSinceRecord < maximumInterval
        ) {
            return
        }

        lastAcceptedLocation = Location(location)
        lastAcceptedAtMillis = now
        if (importantEvent) lastMotionEventRecordedAtMillis = now
        LocationQueueDb.get(this).enqueue(fix)
        GeofenceMonitor.check(this, fix)

        // Upload a compact batch instead of issuing one HTTP request per GPS sample.
        SyncScheduler.enqueue(
            this,
            if (movingMode) MOVING_SYNC_INTERVAL_MILLIS else STATIONARY_SYNC_INTERVAL_MILLIS
        )
    }

    private fun updateMotionMode(location: Location, now: Long): MotionSample {
        val previous = lastObservedLocation
        if (previous == null) {
            val initialSpeed = if (location.hasSpeed()) location.speed.coerceAtLeast(0f) else 0f
            lastMeasuredSpeedMetersPerSecond = initialSpeed
            lastObservedLocation = Location(location)
            return MotionSample(initialSpeed, 0f, "MOVING", false)
        }

        val elapsedMillis = (location.time - previous.time).coerceAtLeast(1_000L)
        val elapsedSeconds = elapsedMillis / 1_000f
        val distanceMeters = previous.distanceTo(location)
        val accuracy = maxOf(
            if (location.hasAccuracy()) location.accuracy else 20f,
            if (previous.hasAccuracy()) previous.accuracy else 20f
        )
        val movementThreshold = (accuracy * 0.5f).coerceIn(12f, 45f)
        val calculatedSpeed = distanceMeters / elapsedSeconds
        val reportedSpeed = if (location.hasSpeed()) location.speed.coerceAtLeast(0f) else calculatedSpeed
        val speed = if (location.hasSpeed() && accuracy <= 50f) {
            reportedSpeed
        } else {
            calculatedSpeed
        }.coerceIn(0f, MAX_REASONABLE_SPEED_METERS_PER_SECOND)

        val acceleration = ((speed - lastMeasuredSpeedMetersPerSecond) / elapsedSeconds)
            .coerceIn(-MAX_REASONABLE_ACCELERATION_METERS_PER_SECOND_SQUARED,
                MAX_REASONABLE_ACCELERATION_METERS_PER_SECOND_SQUARED)
        val previousSpeed = lastMeasuredSpeedMetersPerSecond
        val suddenStop = previousSpeed >= SUDDEN_STOP_MIN_SPEED_METERS_PER_SECOND &&
            speed <= SUDDEN_STOP_MAX_SPEED_METERS_PER_SECOND &&
            elapsedSeconds <= SUDDEN_STOP_MAX_INTERVAL_SECONDS
        val accelerating = acceleration >= ACCELERATION_EVENT_THRESHOLD &&
            speed >= MIN_EVENT_SPEED_METERS_PER_SECOND
        val moving = (speed >= MOVING_SPEED_METERS_PER_SECOND && accuracy <= 60f) ||
            (distanceMeters >= movementThreshold && calculatedSpeed >= MOVING_SPEED_METERS_PER_SECOND)

        if (moving) {
            lastMotionAtMillis = now
            stableFixCount = 0
            if (!movingMode) {
                movingMode = true
                refreshLocationUpdates()
                TrackingState.setStatus("Phát hiện di chuyển · cập nhật vị trí nhanh")
            }
        } else if (
            speed < STATIONARY_SPEED_METERS_PER_SECOND &&
            distanceMeters < movementThreshold
        ) {
            stableFixCount += 1
            if (
                movingMode &&
                stableFixCount >= STATIONARY_FIXES_TO_SLOW &&
                now - lastMotionAtMillis >= STATIONARY_CONFIRM_MILLIS
            ) {
                movingMode = false
                refreshLocationUpdates()
                TrackingState.setStatus("Đang đứng yên · giảm tần suất để tiết kiệm pin")
            }
        } else {
            stableFixCount = 0
        }

        val state = when {
            suddenStop -> "SUDDEN_STOP"
            !movingMode && speed < STATIONARY_SPEED_METERS_PER_SECOND -> "STOPPED"
            accelerating -> "ACCELERATING"
            acceleration <= DECELERATION_EVENT_THRESHOLD && speed >= MIN_EVENT_SPEED_METERS_PER_SECOND -> "DECELERATING"
            else -> "MOVING"
        }

        lastMeasuredSpeedMetersPerSecond = speed
        lastObservedLocation = Location(location)
        return MotionSample(
            speedMetersPerSecond = speed,
            accelerationMetersPerSecondSquared = acceleration,
            state = state,
            isImportantEvent = suddenStop || accelerating
        )
    }

    @SuppressLint("MissingPermission")
    private fun refreshLocationUpdates() {
        val gpsEnabled = runCatching {
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        }.getOrDefault(false)
        val networkEnabled = runCatching {
            locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)
        requestLocationUpdatesForMode(gpsEnabled, networkEnabled)
    }

    @SuppressLint("MissingPermission")
    private fun requestLocationUpdatesForMode(gpsEnabled: Boolean, networkEnabled: Boolean) {
        locationManager.removeUpdates(this)
        val looper = locationLooper ?: Looper.getMainLooper()
        val finePermissionGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarsePermissionGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!finePermissionGranted) {
            TrackingState.setStatus("Quyền vị trí chính xác đã bị thu hồi. Hãy cấp lại quyền để tiếp tục theo dõi.")
            stopTracking()
            return
        }

        try {
            if (gpsEnabled && finePermissionGranted) {
                locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    if (movingMode) MOVING_GPS_INTERVAL_MILLIS else STATIONARY_GPS_INTERVAL_MILLIS,
                    0f,
                    this,
                    looper
                )
            }
            if (networkEnabled && (finePermissionGranted || coarsePermissionGranted)) {
                locationManager.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    if (movingMode) MOVING_NETWORK_INTERVAL_MILLIS else STATIONARY_NETWORK_INTERVAL_MILLIS,
                    0f,
                    this,
                    looper
                )
            }
        } catch (_: SecurityException) {
            TrackingState.setStatus("Quyền vị trí đã thay đổi. Hãy cấp lại quyền để tiếp tục theo dõi.")
            stopTracking()
        }
    }

    @SuppressLint("MissingPermission")
    override fun onProviderDisabled(provider: String) {
        val hasAnyProvider = runCatching {
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)

        if (hasAnyProvider) {
            refreshLocationUpdates()
            TrackingState.setStatus("Một nguồn vị trí đã tắt; GPS-LIO tiếp tục dùng nguồn còn lại")
        } else {
            runCatching { locationManager.removeUpdates(this) }
            TrackingState.setTracking(false)
            TrackingState.setStatus("Dịch vụ vị trí đã tắt. Bật GPS hoặc mạng định vị để tiếp tục.")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    @SuppressLint("MissingPermission")
    override fun onProviderEnabled(provider: String) {
        refreshLocationUpdates()
        TrackingState.setStatus("Nguồn vị trí đã bật: " + provider)
    }

    @Deprecated("Deprecated by the platform; retained for compatibility with API 26+")
    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit

    @SuppressLint("MissingPermission")
    private fun stopTracking() {
        runCatching { locationManager.removeUpdates(this) }
        // Flush any last encrypted points when the user stops tracking.
        runCatching { SyncScheduler.enqueue(this) }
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

    @SuppressLint("MissingPermission")
    override fun onDestroy() {
        runCatching { locationManager.removeUpdates(this) }
        releaseLocationThread()
        TrackingState.setTracking(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.gps.lio.action.START_TRACKING"
        const val ACTION_STOP = "com.gps.lio.action.STOP_TRACKING"

        private const val CHANNEL_ID = "gps_lio_tracking"
        private const val NOTIFICATION_ID = 7101
        // Fast GPS while moving; slower GPS/network fixes while stationary.
        private const val MOVING_GPS_INTERVAL_MILLIS = 5_000L
        private const val MOVING_NETWORK_INTERVAL_MILLIS = 15_000L
        private const val STATIONARY_GPS_INTERVAL_MILLIS = 60_000L
        private const val STATIONARY_NETWORK_INTERVAL_MILLIS = 30_000L

        private const val MOVING_RECORD_DISTANCE_METERS = 8f
        private const val STATIONARY_RECORD_DISTANCE_METERS = 25f
        private const val MINIMUM_RECORD_GAP_MILLIS = 15_000L
        private const val MOVING_RECORD_INTERVAL_MILLIS = 15_000L
        private const val STATIONARY_RECORD_INTERVAL_MILLIS = 60_000L
        private const val MOVING_SYNC_INTERVAL_MILLIS = 15_000L
        private const val MOTION_EVENT_COOLDOWN_MILLIS = 10_000L
        private const val MAX_REASONABLE_SPEED_METERS_PER_SECOND = 70f
        private const val MAX_REASONABLE_ACCELERATION_METERS_PER_SECOND_SQUARED = 12f
        private const val SUDDEN_STOP_MIN_SPEED_METERS_PER_SECOND = 3.5f
        private const val SUDDEN_STOP_MAX_SPEED_METERS_PER_SECOND = 0.8f
        private const val SUDDEN_STOP_MAX_INTERVAL_SECONDS = 12f
        private const val ACCELERATION_EVENT_THRESHOLD = 0.8f
        private const val DECELERATION_EVENT_THRESHOLD = -0.9f
        private const val MIN_EVENT_SPEED_METERS_PER_SECOND = 1.5f
        private const val STATIONARY_SYNC_INTERVAL_MILLIS = 60_000L

        private const val MOVING_SPEED_METERS_PER_SECOND = 1.0f
        private const val STATIONARY_SPEED_METERS_PER_SECOND = 0.55f
        private const val STATIONARY_FIXES_TO_SLOW = 4
        private const val STATIONARY_CONFIRM_MILLIS = 20_000L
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
