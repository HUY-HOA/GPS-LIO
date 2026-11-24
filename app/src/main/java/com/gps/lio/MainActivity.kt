package com.gps.lio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import com.gps.lio.ui.GpsLioApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FcmPushNotifications.requestPermissionIfNeeded(this)
        window.decorView.post { AppUpdateManager.checkOnStartup(this) }
        // Draw behind system bars; Compose applies safeDrawing insets to keep
        // the app UI clear of the notch/camera cutout and bottom navigation area.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContent {
            GpsLioApp()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 7301) FcmPushNotifications.initialize(this)
    }

    override fun onResume() {
        super.onResume()
        FcmPushNotifications.requestPermissionIfNeeded(this)
        FcmPushNotifications.initialize(this)
        AppUpdateManager.resume(this)
    }
}
