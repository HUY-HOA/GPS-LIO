package com.huyhoa.gpslio.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.huyhoa.gpslio.location.LocationTrackingService
import com.huyhoa.gpslio.location.TrackingState
import com.huyhoa.gpslio.map.LibertyMap
import java.text.DateFormat
import java.util.Date

@Composable
fun GpsLioApp() {
    val context = LocalContext.current
    var darkMode by remember { mutableStateOf(false) }
    val tracking by TrackingState.isTracking.collectAsState()
    val lastFix by TrackingState.lastFix.collectAsState()
    val status by TrackingState.status.collectAsState()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (fineGranted || coarseGranted) {
            LocationTrackingService.start(context)
        }
    }

    MaterialTheme(
        colorScheme = if (darkMode) darkColorScheme() else lightColorScheme()
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("GPS-LIO", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Chia sẻ vị trí có sự đồng ý",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Tối", style = MaterialTheme.typography.labelMedium)
                        Switch(
                            checked = darkMode,
                            onCheckedChange = { darkMode = it }
                        )
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    LibertyMap(
                        darkMode = darkMode,
                        modifier = Modifier.fillMaxSize()
                    )

                    Card(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(14.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = status,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(modifier = Modifier.height(5.dp))
                            Text(
                                text = lastFix?.let {
                                    "Vĩ độ: " + it.latitude + " · Kinh độ: " + it.longitude
                                } ?: "Chưa có tọa độ được ghi nhận",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            lastFix?.let {
                                Text(
                                    text = "Độ chính xác: " + it.accuracyMeters +
                                        " m · " + DateFormat.getDateTimeInstance().format(
                                        Date(it.capturedAtMillis)
                                    ),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                "Bản đồ: OpenFreeMap · Dữ liệu: © OpenStreetMap contributors",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        modifier = Modifier.weight(1f),
                        enabled = !tracking,
                        onClick = {
                            val permissions = mutableListOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                permissions += Manifest.permission.POST_NOTIFICATIONS
                            }
                            permissionLauncher.launch(permissions.toTypedArray())
                        }
                    ) {
                        Text("Bật theo dõi")
                    }

                    Button(
                        modifier = Modifier.weight(1f),
                        enabled = tracking,
                        onClick = { LocationTrackingService.stop(context) }
                    ) {
                        Text("Dừng theo dõi")
                    }
                }
            }
        }
    }
}
