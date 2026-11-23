package com.huyhoa.gpslio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import com.huyhoa.gpslio.ui.GpsLioApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FirebasePushManager.initialize(this)
        if (FirebasePushManager.isUpdateIntent(intent)) {
            window.decorView.post { AppUpdateManager.check(this) }
        } else {
            window.decorView.post { AppUpdateManager.checkOnStartup(this) }
        }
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

    override fun onResume() {
        super.onResume()
        AppUpdateManager.resume(this)
    }
}
