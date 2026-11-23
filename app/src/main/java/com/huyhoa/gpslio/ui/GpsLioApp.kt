package com.huyhoa.gpslio.ui

import com.huyhoa.gpslio.AppUpdateManager

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.location.Geocoder
import android.graphics.BitmapFactory
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.huyhoa.gpslio.auth.GoogleSignInHelper
import com.huyhoa.gpslio.data.ApiClient
import com.huyhoa.gpslio.data.DeviceStore
import com.huyhoa.gpslio.data.LocationQueueDb
import com.huyhoa.gpslio.data.LiveLocationSocket
import com.huyhoa.gpslio.data.SessionStore
import com.huyhoa.gpslio.data.SyncScheduler
import com.huyhoa.gpslio.location.LocationTrackingService
import com.huyhoa.gpslio.location.TrackingState
import com.huyhoa.gpslio.map.HistoryRoutePoint
import com.huyhoa.gpslio.map.LibertyMap
import com.huyhoa.gpslio.map.RemoteMapPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

private const val TAB_MAP = 0
private const val TAB_DEVICES = 1
private const val TAB_SHARES = 2
private const val TAB_HISTORY = 3
private const val TAB_GEOFENCES = 4
private const val TAB_GROUPS = 5
private const val TAB_ADMIN = 6
private const val TAB_MORE = 7
private const val TAB_SETTINGS = 8

private const val UI_PREFERENCES = "gps_lio_ui_preferences"
private const val KEY_MAP_THEME = "map_theme"
private const val MAP_THEME_LIGHT = "light"
private const val MAP_THEME_DARK = "dark"

@Composable
fun GpsLioApp() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var loggedUser by remember { mutableStateOf(SessionStore.user(context)) }
    val uiPreferences = remember(context) {
        context.getSharedPreferences(UI_PREFERENCES, Context.MODE_PRIVATE)
    }
    var mapThemeMode by remember {
        mutableStateOf(
            if (uiPreferences.getString(KEY_MAP_THEME, MAP_THEME_LIGHT) == MAP_THEME_DARK) {
                MAP_THEME_DARK
            } else {
                MAP_THEME_LIGHT
            }
        )
    }
    val mapDarkMode = mapThemeMode == MAP_THEME_DARK
    var selectedTab by remember { mutableStateOf(TAB_MAP) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var devices by remember { mutableStateOf(emptyList<JSONObject>()) }
    var shares by remember { mutableStateOf(emptyList<JSONObject>()) }
    var history by remember { mutableStateOf(emptyList<JSONObject>()) }
    var historyBefore by remember { mutableStateOf<Long?>(null) }
    var historyBeforeId by remember { mutableStateOf<String?>(null) }
    var historyHasMore by remember { mutableStateOf(false) }
    var loadingHistoryMore by remember { mutableStateOf(false) }
    var geofences by remember { mutableStateOf(emptyList<JSONObject>()) }
    var livePoints by remember { mutableStateOf(emptyList<RemoteMapPoint>()) }
    var groups by remember { mutableStateOf(emptyList<JSONObject>()) }
    var adminUsers by remember { mutableStateOf(emptyList<JSONObject>()) }
    var adminDevices by remember { mutableStateOf(emptyList<JSONObject>()) }
    var selectedGroupDevices by remember { mutableStateOf(emptyList<JSONObject>()) }
    var selectedGroupId by remember { mutableStateOf("") }
    var selectedHistoryDeviceId by remember { mutableStateOf(DeviceStore.id(context)) }

    val tracking by TrackingState.isTracking.collectAsState()
    val lastFix by TrackingState.lastFix.collectAsState()
    val status by TrackingState.status.collectAsState()

    LaunchedEffect(message) {
        val shownMessage = message
        if (shownMessage.isNotBlank()) {
            delay(4_500)
            if (message == shownMessage) message = ""
        }
    }

    LaunchedEffect(loggedUser) {
        if (loggedUser != null) {
            try {
                ApiClient.registerCurrentDevice(context)
                runCatching { ApiClient.geofences(context) }
                SyncScheduler.enqueue(context)
            } catch (error: Exception) {
                if (error is ApiClient.ApiException && error.statusCode == 401) {
                    LocationTrackingService.stop(context)
                    SessionStore.clear(context)
                    loggedUser = null
                    message = "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại."
                } else {
                    message = "Đăng nhập được nhưng chưa đăng ký được thiết bị: " +
                        gpsVietnameseError(error, "Lỗi máy chủ")
                }
            }
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val notificationsGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            results[Manifest.permission.POST_NOTIFICATIONS] == true ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

        if (!notificationsGranted) {
            message = "Cần cho phép thông báo để hiển thị trạng thái theo dõi minh bạch. Hãy bật quyền thông báo trong Cài đặt."
        } else if (fineGranted) {
            LocationTrackingService.start(context)
            message = "Đã bật theo dõi vị trí chính xác. Thông báo trạng thái sẽ hiển thị khi dịch vụ chạy nền."
        } else if (coarseGranted) {
            message = "Bạn đang chỉ cho phép vị trí gần đúng. Hãy bật “Sử dụng vị trí chính xác” trong quyền GPS-LIO rồi thử lại."
        } else {
            message = "Bạn chưa cấp quyền vị trí chính xác. GPS-LIO chưa bắt đầu theo dõi."
        }
    }

    LaunchedEffect(loggedUser, selectedTab, selectedHistoryDeviceId) {
        if (loggedUser == null) return@LaunchedEffect
        try {
            when (selectedTab) {
                TAB_MAP -> {
                    lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        val liveSockets = mutableMapOf<String, LiveLocationSocket>()
                        try {
                            while (true) {
                                try {
                                    // A small REST refresh discovers newly shared devices and
                                    // reconciles revoked shares. Coordinates then arrive by WebSocket.
                                    val list = ApiClient.liveLocations(context).toObjectList()
                                    val currentPoints = list.mapNotNull { item ->
                                        val deviceId = item.optString("device_id")
                                        if (deviceId.isBlank() || deviceId == DeviceStore.id(context)) {
                                            null
                                        } else {
                                            RemoteMapPoint(
                                                deviceId = deviceId,
                                                name = item.optString("device_name", "Thiết bị"),
                                                latitude = item.optDouble("latitude"),
                                                longitude = item.optDouble("longitude"),
                                                accuracyMeters = item.optDouble("accuracy_meters", -1.0),
                                                capturedAt = item.optLong("captured_at"),
                                                ownerName = item.optString("owner_display_name")
                                                    .ifBlank { item.optString("device_name", "Tài khoản") },
                                                pictureUrl = item.optString("owner_picture_url")
                                            )
                                        }
                                    }
                                    livePoints = currentPoints

                                    val currentIds = currentPoints.map { it.deviceId }.toSet()
                                    liveSockets.keys.filter { it !in currentIds }.forEach { removedId ->
                                        liveSockets.remove(removedId)?.close()
                                    }

                                    currentPoints.forEach { point ->
                                        if (liveSockets[point.deviceId]?.isClosed == true) {
                                            liveSockets.remove(point.deviceId)?.close()
                                        }
                                        if (liveSockets.containsKey(point.deviceId)) return@forEach
                                        val socket = LiveLocationSocket(
                                            context = context.applicationContext,
                                            deviceId = point.deviceId
                                        ) { payload ->
                                            val update = point.copy(
                                                latitude = payload.optDouble("latitude"),
                                                longitude = payload.optDouble("longitude"),
                                                accuracyMeters = payload.optDouble("accuracyMeters", -1.0),
                                                capturedAt = payload.optLong("capturedAt")
                                            )
                                            scope.launch(Dispatchers.Main.immediate) {
                                                livePoints = livePoints
                                                    .filterNot { it.deviceId == update.deviceId } + update
                                            }
                                        }
                                        liveSockets[point.deviceId] = socket
                                        socket.connect()
                                    }
                                } catch (error: Exception) {
                                    message = gpsVietnameseError(error, "Chưa tải được vị trí các thiết bị")
                                }
                                delay(60_000)
                            }
                        } finally {
                            liveSockets.values.forEach { it.close() }
                            liveSockets.clear()
                        }
                    }
                }
                TAB_DEVICES -> {
                    val result = ApiClient.devices(context)
                    devices = result.toObjectList()
                }
                TAB_SHARES -> {
                    devices = ApiClient.devices(context).toObjectList()
                    val result = ApiClient.shares(context)
                    shares = result.toObjectList()
                }
                TAB_HISTORY -> {
                    val allDevices = ApiClient.devices(context).toObjectList()
                    devices = allDevices.filter {
                        it.optString("owner_user_id") == loggedUser?.optString("id") ||
                            it.optInt("can_history") == 1
                    }
                    val availableIds = devices.map { it.optString("id") }
                    val targetId = selectedHistoryDeviceId
                        .takeIf { it in availableIds }
                        ?: DeviceStore.id(context)
                    if (selectedHistoryDeviceId != targetId) {
                        selectedHistoryDeviceId = targetId
                    }
                    val page = ApiClient.historyPage(context, targetId, limit = 300)
                    history = (page.optJSONArray("locations") ?: JSONArray()).toObjectList()
                    val cursor = page.optJSONObject("nextCursor")
                    historyBefore = cursor?.optLong("before")
                    historyBeforeId = cursor?.optString("beforeId")
                    historyHasMore = cursor != null
                }
                TAB_GEOFENCES -> {
                    val result = ApiClient.geofences(context)
                    geofences = result.toObjectList()
                }
                TAB_GROUPS -> {
                    groups = ApiClient.groups(context).toObjectList()
                    devices = ApiClient.devices(context).toObjectList().filter {
                        it.optString("owner_user_id") == loggedUser?.optString("id")
                    }
                    selectedGroupDevices = emptyList()
                    selectedGroupId = ""
                }
                TAB_ADMIN -> {
                    if (loggedUser?.optString("role") == "OWNER") {
                        adminUsers = ApiClient.adminUsers(context).toObjectList()
                        adminDevices = ApiClient.adminDevices(context).toObjectList()
                    }
                }
            }
        } catch (error: Exception) {
            message = gpsVietnameseError(error, "Không tải được dữ liệu từ máy chủ")
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Color.Black,
            surface = Color.Black,
            surfaceVariant = Color(0xFF151515),
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF090909),
            surfaceContainer = Color(0xFF101010),
            surfaceContainerHigh = Color(0xFF151515),
            surfaceContainerHighest = Color(0xFF1B1B1B)
        )
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
            // Draw the black background edge-to-edge, but keep all interactive content
            // inside the safe area (status bar, display cutout/notch and navigation bar).
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                if (loggedUser == null) {
                LoginScreen(
                    busy = busy,
                    message = message,
                    onLogin = {
                        scope.launch {
                            busy = true
                            message = ""
                            try {
                                val challenge = ApiClient.createAuthChallenge(context)
                                val challengeId = challenge.optString("challengeId")
                                val nonce = challenge.optString("nonce")
                                if (challengeId.isBlank() || nonce.isBlank()) {
                                    throw IllegalStateException("Máy chủ không tạo được thử thách đăng nhập hợp lệ")
                                }
                                val googleToken = GoogleSignInHelper.getIdToken(context, nonce)
                                loggedUser = ApiClient.loginGoogle(
                                    context,
                                    googleToken,
                                    challengeId,
                                    nonce
                                )
                                selectedTab = TAB_MAP
                                message = "Đăng nhập thành công. Đang hoàn tất đăng ký thiết bị."
                            } catch (error: Exception) {
                                message = gpsVietnameseError(error, "Đăng nhập chưa thành công")
                            } finally {
                                busy = false
                            }
                        }
                    }
                )
            } else {
                Scaffold(
                    containerColor = Color.Black,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    bottomBar = {
                        NavigationBar(containerColor = Color.Black) {
                            val tabs = listOf(
                                Triple("Bản đồ", Icons.Outlined.Map, TAB_MAP),
                                Triple("Thiết bị", Icons.Outlined.Devices, TAB_DEVICES),
                                Triple("Chia sẻ", Icons.Outlined.Share, TAB_SHARES),
                                Triple("Lịch sử", Icons.Outlined.History, TAB_HISTORY),
                                Triple("Khác", Icons.Outlined.MoreHoriz, TAB_MORE),
                                Triple("Cài đặt", Icons.Outlined.Settings, TAB_SETTINGS)
                            )
                            val activeTab = if (
                                selectedTab == TAB_GEOFENCES ||
                                selectedTab == TAB_GROUPS ||
                                selectedTab == TAB_ADMIN
                            ) TAB_MORE else selectedTab
                            tabs.forEach { item ->
                                NavigationBarItem(
                                    selected = activeTab == item.third,
                                    onClick = { selectedTab = item.third },
                                    icon = {
                                        Icon(
                                            imageVector = item.second,
                                            contentDescription = item.first
                                        )
                                    },
                                    label = { Text(item.first) }
                                )
                            }
                        }
                    }
                ) { padding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                    ) {
                        val pageTitle = when (selectedTab) {
                            TAB_MAP -> "Bản đồ"
                            TAB_DEVICES -> "Thiết bị"
                            TAB_SHARES -> "Chia sẻ vị trí"
                            TAB_HISTORY -> "Lịch sử di chuyển"
                            TAB_GEOFENCES -> "Vùng cảnh báo"
                            TAB_GROUPS -> "Nhóm"
                            TAB_ADMIN -> "Quản trị"
                            TAB_SETTINGS -> "Cài đặt"
                            else -> "Tiện ích"
                        }
                        if (selectedTab != TAB_MAP) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    pageTitle,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1
                                )
                                IconButton(onClick = { selectedTab = TAB_SETTINGS }) {
                                    Icon(Icons.Outlined.Settings, contentDescription = "Cài đặt")
                                }
                            }
                        }

                        if (message.isNotBlank() && selectedTab != TAB_MAP) {
                            Text(
                                message,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            when (selectedTab) {
                                TAB_MAP -> MapScreen(
                                    mapDarkMode = mapDarkMode,
                                    tracking = tracking,
                                    lastFix = lastFix,
                                    remotePoints = livePoints,
                                    status = status,
                                    screenMessage = message,
                                    onOpenSettings = { selectedTab = TAB_SETTINGS },
                                    onStart = {
                                        val permissions = mutableListOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            permissions += Manifest.permission.POST_NOTIFICATIONS
                                        }
                                        locationPermissionLauncher.launch(permissions.toTypedArray())
                                    },
                                    onStop = { LocationTrackingService.stop(context) }
                                )
                                TAB_DEVICES -> DevicesScreen(
                                    devices = devices,
                                    pendingCount = LocationQueueDb.get(context).count(loggedUser?.optString("id").orEmpty()),
                                    onRefresh = {
                                        scope.launch {
                                            runCatching {
                                                devices = ApiClient.devices(context).toObjectList()
                                            }.onFailure { message = gpsVietnameseError(it, "Lỗi tải thiết bị") }
                                        }
                                    },
                                    onSync = {
                                        SyncScheduler.enqueue(context)
                                        message = "Đã đưa yêu cầu đồng bộ vào hàng đợi"
                                    }
                                )
                                TAB_SHARES -> SharesScreen(
                                    shares = shares,
                                    devices = devices.filter {
                                        it.optString("owner_user_id") == loggedUser?.optString("id")
                                    },
                                    currentUserId = loggedUser?.optString("id").orEmpty(),
                                    onCreate = { deviceId, email ->
                                        scope.launch {
                                            busy = true
                                            try {
                                                ApiClient.createShare(context, deviceId, email)
                                                shares = ApiClient.shares(context).toObjectList()
                                                message = "Đã gửi lời mời. Người nhận cần đăng nhập và chấp nhận."
                                            } catch (error: Exception) {
                                                message = gpsVietnameseError(error, "Không gửi được lời mời")
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    },
                                    onAccept = { id ->
                                        scope.launch {
                                            try {
                                                ApiClient.acceptShare(context, id)
                                                shares = ApiClient.shares(context).toObjectList()
                                                message = "Đã chấp nhận chia sẻ"
                                            } catch (error: Exception) {
                                                message = gpsVietnameseError(error, "Không chấp nhận được")
                                            }
                                        }
                                    },
                                    onRevoke = { id ->
                                        scope.launch {
                                            try {
                                                ApiClient.revokeShare(context, id)
                                                shares = ApiClient.shares(context).toObjectList()
                                                message = "Đã thu hồi quyền chia sẻ"
                                            } catch (error: Exception) {
                                                message = gpsVietnameseError(error, "Không thu hồi được")
                                            }
                                        }
                                    },
                                    busy = busy
                                )
                                TAB_HISTORY -> HistoryScreen(
                                    mapDarkMode = mapDarkMode,
                                    history = history,
                                    devices = devices,
                                    selectedDeviceId = selectedHistoryDeviceId,
                                    hasMore = historyHasMore,
                                    loadingMore = loadingHistoryMore,
                                    canDeleteSelected = devices.any {
                                        it.optString("id") == selectedHistoryDeviceId &&
                                            it.optString("owner_user_id") == loggedUser?.optString("id")
                                    },
                                    busy = busy,
                                    onSelectDevice = { selectedHistoryDeviceId = it },
                                    onDeleteHistory = {
                                        scope.launch {
                                            busy = true
                                            try {
                                                ApiClient.deleteHistory(context, selectedHistoryDeviceId)
                                                history = emptyList()
                                                historyBefore = null
                                                historyBeforeId = null
                                                historyHasMore = false
                                                message = "Đã xóa toàn bộ lịch sử của thiết bị này"
                                            } catch (error: Exception) {
                                                message = gpsVietnameseError(error, "Không xóa được lịch sử")
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    },
                                    onLoadMore = {
                                        if (!loadingHistoryMore && historyHasMore) {
                                            scope.launch {
                                                loadingHistoryMore = true
                                                try {
                                                    val page = ApiClient.historyPage(
                                                        context,
                                                        selectedHistoryDeviceId,
                                                        historyBefore,
                                                        historyBeforeId,
                                                        300
                                                    )
                                                    val newRows = (page.optJSONArray("locations") ?: JSONArray()).toObjectList()
                                                    history = history + newRows
                                                    val cursor = page.optJSONObject("nextCursor")
                                                    historyBefore = cursor?.optLong("before")
                                                    historyBeforeId = cursor?.optString("beforeId")
                                                    historyHasMore = cursor != null
                                                } catch (error: Exception) {
                                                    message = gpsVietnameseError(error, "Không tải thêm được lịch sử")
                                                } finally {
                                                    loadingHistoryMore = false
                                                }
                                            }
                                        }
                                    }
                                )
                                TAB_GEOFENCES -> GeofenceScreen(
                                    fences = geofences,
                                    hasLocation = lastFix != null,
                                    onCreate = { name, radius ->
                                        val fix = lastFix
                                        if (fix == null) {
                                            message = "Cần lấy được vị trí hiện tại trước khi tạo vùng"
                                        } else {
                                            scope.launch {
                                                busy = true
                                                try {
                                                    ApiClient.createGeofence(
                                                        context,
                                                        name,
                                                        fix.latitude,
                                                        fix.longitude,
                                                        radius
                                                    )
                                                    geofences = ApiClient.geofences(context).toObjectList()
                                                    message = "Đã tạo vùng cảnh báo bán kính " + radius.toInt() + " m"
                                                } catch (error: Exception) {
                                                    message = gpsVietnameseError(error, "Không tạo được vùng cảnh báo")
                                                } finally {
                                                    busy = false
                                                }
                                            }
                                        }
                                    },
                                    onDelete = { id ->
                                        scope.launch {
                                            try {
                                                ApiClient.deleteGeofence(context, id)
                                                geofences = ApiClient.geofences(context).toObjectList()
                                                message = "Đã xóa vùng cảnh báo"
                                            } catch (error: Exception) {
                                                message = gpsVietnameseError(error, "Không xóa được vùng cảnh báo")
                                            }
                                        }
                                    },
                                    busy = busy
                                )
                                TAB_GROUPS -> GroupsScreen(
                                    groups = groups,
                                    devices = devices,
                                    currentUserId = loggedUser?.optString("id").orEmpty(),
                                    groupDevices = selectedGroupDevices,
                                    selectedGroupId = selectedGroupId,
                                    busy = busy,
                                    onCreate = { name ->
                                        scope.launch {
                                            busy = true
                                            try {
                                                ApiClient.createGroup(context, name)
                                                groups = ApiClient.groups(context).toObjectList()
                                                message = "Đã tạo nhóm"
                                            } catch (error: Exception) {
                                                message = gpsVietnameseError(error, "Không tạo được nhóm")
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    },
                                    onInvite = { groupId, email ->
                                        scope.launch {
                                            busy = true
                                            try {
                                                ApiClient.inviteGroupMember(context, groupId, email)
                                                message = "Đã gửi lời mời. Người nhận phải chấp nhận."
                                            } catch (error: Exception) {
                                                message = gpsVietnameseError(error, "Không mời được thành viên")
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    },
                                    onAccept = { groupId ->
                                        scope.launch {
                                            try {
                                                ApiClient.acceptGroup(context, groupId)
                                                groups = ApiClient.groups(context).toObjectList()
                                                message = "Đã tham gia nhóm"
                                            } catch (error: Exception) {
                                                message = gpsVietnameseError(error, "Không chấp nhận được lời mời")
                                            }
                                        }
                                    },
                                    onAddDevice = { groupId, deviceId ->
                                        scope.launch {
                                            try {
                                                ApiClient.addDeviceToGroup(context, groupId, deviceId)
                                                message = "Đã thêm thiết bị vào nhóm"
                                            } catch (error: Exception) {
                                                message = gpsVietnameseError(error, "Không thêm được thiết bị")
                                            }
                                        }
                                    },
                                    onViewDevices = { groupId ->
                                        scope.launch {
                                            try {
                                                selectedGroupId = groupId
                                                selectedGroupDevices = ApiClient.groupDevices(context, groupId).toObjectList()
                                            } catch (error: Exception) {
                                                message = gpsVietnameseError(error, "Không tải được thiết bị trong nhóm")
                                            }
                                        }
                                    }
                                )
                                TAB_ADMIN -> AdminScreen(
                                    users = adminUsers,
                                    devices = adminDevices,
                                    onRefresh = {
                                        scope.launch {
                                            try {
                                                adminUsers = ApiClient.adminUsers(context).toObjectList()
                                                adminDevices = ApiClient.adminDevices(context).toObjectList()
                                            } catch (error: Exception) {
                                                message = gpsVietnameseError(error, "Không tải được dữ liệu quản trị")
                                            }
                                        }
                                    }
                                )
                                TAB_MORE -> MoreScreen(
                                    isOwner = loggedUser?.optString("role") == "OWNER",
                                    onOpenGeofences = { selectedTab = TAB_GEOFENCES },
                                    onOpenGroups = { selectedTab = TAB_GROUPS },
                                    onOpenAdmin = { selectedTab = TAB_ADMIN },
                                    onOpenSettings = { selectedTab = TAB_SETTINGS }
                                )
                                TAB_SETTINGS -> SettingsScreen(
                                    user = loggedUser ?: JSONObject(),
                                    isOwner = loggedUser?.optString("role") == "OWNER",
                                    onOpenAdmin = { selectedTab = TAB_ADMIN },
                                    mapThemeMode = mapThemeMode,
                                    onMapThemeChange = { selectedMode ->
                                        mapThemeMode = selectedMode
                                        uiPreferences.edit().putString(KEY_MAP_THEME, selectedMode).apply()
                                    },
                                    onSignOut = {
                                        val token = SessionStore.token(context)
                                        val queued = token.isNullOrBlank() ||
                                            SessionStore.queuePendingLogout(context, token)
                                        LocationTrackingService.stop(context)
                                        SyncScheduler.cancelPeriodic(context)
                                        SessionStore.clear(context)
                                        loggedUser = null
                                        selectedTab = TAB_MAP
                                        if (queued && !token.isNullOrBlank()) {
                                            SyncScheduler.enqueueSessionRevocation(context)
                                            message = "Đã đăng xuất. Máy chủ sẽ thu hồi phiên khi có mạng."
                                        } else {
                                            message = if (queued) "Đã đăng xuất" else
                                                "Đã đăng xuất trên máy; chưa lưu được yêu cầu thu hồi phiên máy chủ."
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun LoginScreen(
    busy: Boolean,
    message: String,
    onLogin: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("GPS-LIO", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(10.dp))
        Text(
            "Theo dõi và chia sẻ vị trí theo quyền cho phép",
            style = MaterialTheme.typography.bodyLarge
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "Ứng dụng chỉ lấy vị trí khi bạn chủ động bật theo dõi. Chủ thiết bị có thể dừng bất cứ lúc nào và phải chấp nhận chia sẻ trước khi người khác được xem.",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onLogin, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            if (busy) CircularProgressIndicator() else Text("Đăng nhập bằng Google")
        }
        if (message.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(message, color = MaterialTheme.colorScheme.error)
        }
    }
}

private const val ADDRESS_REFRESH_DISTANCE_METERS = 150f
private const val ADDRESS_REFRESH_INTERVAL_MILLIS = 60_000L

private object GpsAddressCache {
    private const val MAX_ENTRIES = 200
    private val entries = object : LinkedHashMap<String, String>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > MAX_ENTRIES
    }

    @Synchronized
    fun get(key: String): String? = entries[key]

    @Synchronized
    fun put(key: String, value: String) {
        entries[key] = value
    }
}

@Suppress("DEPRECATION")
private suspend fun gpsReverseGeocode(
    context: Context,
    latitude: Double,
    longitude: Double
): String? = withContext(Dispatchers.IO) {
    if (!latitude.isFinite() || !longitude.isFinite() ||
        latitude !in -90.0..90.0 || longitude !in -180.0..180.0
    ) {
        return@withContext null
    }

    val cacheKey = String.format(Locale.US, "%.5f,%.5f", latitude, longitude)
    GpsAddressCache.get(cacheKey)?.let { return@withContext it }

    if (!Geocoder.isPresent()) return@withContext null

    try {
        val address = Geocoder(context, Locale.forLanguageTag("vi-VN"))
            .getFromLocation(latitude, longitude, 1)
            ?.firstOrNull()
            ?: return@withContext null

        val streetParts = listOfNotNull(
            address.subThoroughfare?.takeIf { it.isNotBlank() }?.let { "Số $it" },
            address.thoroughfare?.takeIf { it.isNotBlank() },
            address.subLocality?.takeIf { it.isNotBlank() },
            address.subAdminArea?.takeIf { it.isNotBlank() },
            address.locality?.takeIf { it.isNotBlank() },
            address.adminArea?.takeIf { it.isNotBlank() }
        ).distinct()
        val formatted = streetParts.joinToString(", ").ifBlank {
            address.getAddressLine(0).orEmpty().trim()
        }
        formatted.takeIf { it.isNotBlank() }?.also {
            GpsAddressCache.put(cacheKey, it)
        }
    } catch (_: Exception) {
        null
    }
}

@Composable
private fun GpsAddressLabel(
    latitude: Double,
    longitude: Double,
    style: androidx.compose.ui.text.TextStyle
) {
    val context = LocalContext.current
    var address by remember(latitude, longitude) { mutableStateOf<String?>(null) }
    var loading by remember(latitude, longitude) { mutableStateOf(true) }

    LaunchedEffect(latitude, longitude) {
        loading = true
        address = gpsReverseGeocode(context.applicationContext, latitude, longitude)
        loading = false
    }

    Text(
        text = when {
            loading -> "Đang xác định địa chỉ..."
            !address.isNullOrBlank() -> address!!
            else -> "Chưa xác định được địa chỉ (cần kết nối mạng hoặc dữ liệu bản đồ)"
        },
        style = style
    )
}

@Composable
private fun CurrentGpsAddressLabel(
    latitude: Double,
    longitude: Double,
    style: androidx.compose.ui.text.TextStyle,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var address by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var lastLookupLocation by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var lastLookupAtMillis by remember { mutableStateOf(0L) }

    LaunchedEffect(latitude, longitude) {
        val previous = lastLookupLocation
        val now = System.currentTimeMillis()
        var movedMeters = Float.MAX_VALUE
        if (previous != null) {
            val distance = FloatArray(1)
            android.location.Location.distanceBetween(
                previous.first,
                previous.second,
                latitude,
                longitude,
                distance
            )
            movedMeters = distance[0]
        }

        // Avoid reverse-geocoding every GPS sample: refresh after 150 m of movement
        // or once per minute when stationary.
        if (
            previous != null &&
            movedMeters < ADDRESS_REFRESH_DISTANCE_METERS &&
            now - lastLookupAtMillis < ADDRESS_REFRESH_INTERVAL_MILLIS
        ) {
            return@LaunchedEffect
        }

        loading = address == null
        val resolved = gpsReverseGeocode(context.applicationContext, latitude, longitude)
        if (!resolved.isNullOrBlank()) address = resolved
        lastLookupLocation = latitude to longitude
        lastLookupAtMillis = now
        loading = false
    }

    Text(
        modifier = modifier,
        text = when {
            loading -> "Đang xác định địa chỉ..."
            !address.isNullOrBlank() -> address!!
            else -> "Chưa xác định được địa chỉ (cần kết nối mạng hoặc dữ liệu bản đồ)"
        },
        style = style,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun MapScreen(
    mapDarkMode: Boolean,
    tracking: Boolean,
    lastFix: com.huyhoa.gpslio.location.LocationFix?,
    remotePoints: List<RemoteMapPoint>,
    status: String,
    screenMessage: String,
    onOpenSettings: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    var recenterRequest by remember { mutableStateOf(0) }
    var detailsExpanded by remember { mutableStateOf(false) }
    val lastUpdatedTime = remember(lastFix?.capturedAtMillis) {
        lastFix?.takeIf { it.capturedAtMillis > 0L }?.let {
            DateFormat.getTimeInstance(
                DateFormat.SHORT,
                Locale.forLanguageTag("vi-VN")
            ).format(Date(it.capturedAtMillis))
        }.orEmpty()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Let the map use the complete screen area. All controls float above it.
        LibertyMap(
            darkMode = mapDarkMode,
            lastFix = lastFix,
            remotePoints = remotePoints,
            recenterRequest = recenterRequest,
            modifier = Modifier.fillMaxSize(),
            currentUserPictureUrl = ""
        )

        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(horizontal = 6.dp, vertical = 5.dp)
                .clickable { detailsExpanded = !detailsExpanded },
            color = Color(0xE6161616),
            shape = RoundedCornerShape(22.dp),
            shadowElevation = 3.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (tracking) Icons.Outlined.GpsFixed else Icons.Outlined.LocationOn,
                        contentDescription = if (tracking) "Theo dõi đang bật" else "Theo dõi đang tắt",
                        modifier = Modifier.size(16.dp),
                        tint = if (tracking) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (tracking) "Bật" else "Tắt",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                    Spacer(Modifier.width(8.dp))
                    if (lastFix != null) {
                        Text(
                            "±${lastFix.accuracyMeters.toInt()}m",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    } else {
                        Text("Chờ GPS", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        Icons.Outlined.Group,
                        contentDescription = "Số thiết bị đang chia sẻ",
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        remotePoints.size.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                    Spacer(Modifier.width(5.dp))
                    Icon(
                        Icons.Outlined.MoreHoriz,
                        contentDescription = "Mở thông tin vị trí",
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                    Icon(
                        Icons.Outlined.Settings,
                        contentDescription = "Cài đặt",
                        modifier = Modifier
                            .size(20.dp)
                            .clickable { onOpenSettings() }
                    )
                }

                if (detailsExpanded) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            status.ifBlank { "Chưa có trạng thái cập nhật" },
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.Outlined.AccessTime, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(
                            lastUpdatedTime.ifBlank { "Chưa cập nhật" },
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.LocationOn, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        if (lastFix != null) {
                            CurrentGpsAddressLabel(
                                latitude = lastFix.latitude,
                                longitude = lastFix.longitude,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            Text(
                                "Chưa có vị trí hiện tại",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                    if (screenMessage.isNotBlank()) {
                        Text(
                            screenMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(8.dp),
            color = Color(0xE6161616),
            shape = CircleShape,
            shadowElevation = 4.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 1.dp, vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = if (tracking) onStop else onStart
                ) {
                    Icon(
                        if (tracking) Icons.Outlined.GpsFixed else Icons.Outlined.LocationOn,
                        contentDescription = if (tracking) "Dừng theo dõi vị trí" else "Bật theo dõi vị trí",
                        tint = if (tracking) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(
                    onClick = { recenterRequest += 1 },
                    enabled = lastFix != null
                ) {
                    Icon(
                        Icons.Outlined.MyLocation,
                        contentDescription = "Đưa bản đồ về vị trí hiện tại"
                    )
                }
            }
        }
    }
}

@Composable
private fun DevicesScreen(
    devices: List<JSONObject>,
    pendingCount: Int,
    onRefresh: () -> Unit,
    onSync: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Devices, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Text("Thiết bị đã đăng ký", style = MaterialTheme.typography.titleLarge)
        }
        Text("Vị trí đang chờ đồng bộ: " + pendingCount, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onRefresh) {
                Icon(Icons.Outlined.Refresh, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Tải lại")
            }
            Button(onClick = onSync) {
                Icon(Icons.Outlined.Sync, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Đồng bộ ngay")
            }
        }
        Spacer(Modifier.height(8.dp))
        if (devices.isEmpty()) {
            Text("Chưa có thiết bị nào được đăng ký. Thiết bị này sẽ xuất hiện sau khi hoàn tất đăng nhập và đồng bộ.", style = MaterialTheme.typography.bodySmall)
        }
        LazyColumn {
            items(devices) { device ->
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.LocationOn, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                device.optString("name").ifBlank { "Thiết bị Android" },
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Text(
                            "Tài khoản sở hữu: " + device.optString("owner_email").ifBlank { "Tài khoản của bạn" },
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "Kết nối gần nhất: " + gpsFormatTimestamp(device.optLong("last_seen_at")),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SharesScreen(
    shares: List<JSONObject>,
    devices: List<JSONObject>,
    currentUserId: String,
    onCreate: (String, String) -> Unit,
    onAccept: (String) -> Unit,
    onRevoke: (String) -> Unit,
    busy: Boolean
) {
    var email by remember { mutableStateOf("") }
    var selectedDeviceId by remember(devices) {
        mutableStateOf(devices.firstOrNull()?.optString("id").orEmpty())
    }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Share, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Text("Chia sẻ vị trí", style = MaterialTheme.typography.titleLarge)
        }
        Text(
            "Nhập email đã đăng ký GPS-LIO. Người nhận phải tự chấp nhận lời mời. Chủ thiết bị có thể thu hồi quyền bất cứ lúc nào.",
            style = MaterialTheme.typography.bodySmall
        )
        Text("Chọn thiết bị cần chia sẻ", style = MaterialTheme.typography.bodyMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(devices) { device ->
                val id = device.optString("id")
                FilterChip(
                    selected = id == selectedDeviceId,
                    onClick = { selectedDeviceId = id },
                    label = { Text(device.optString("name", "Thiết bị")) }
                )
            }
        }
        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Email người nhận") },
            singleLine = true
        )
        Button(
            onClick = { onCreate(selectedDeviceId, email); email = "" },
            enabled = selectedDeviceId.isNotBlank() && email.contains("@") && !busy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Outlined.Share, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Gửi lời mời chia sẻ")
        }
        Spacer(Modifier.height(10.dp))
        if (shares.isEmpty()) {
            Text("Chưa có lời mời chia sẻ. Khi có lời mời mới, nội dung sẽ xuất hiện tại đây.", style = MaterialTheme.typography.bodySmall)
        }
        LazyColumn {
            items(shares) { share ->
                val id = share.optString("id")
                val pending = share.optString("status") == "pending"
                val isRecipient = share.optString("recipient_user_id") == currentUserId
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(share.optString("device_name"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (isRecipient) "Người chia sẻ: " + share.optString("owner_email")
                            else "Người nhận: " + share.optString("recipient_email"),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text("Trạng thái: " + share.optString("status"), style = MaterialTheme.typography.bodySmall)
                        Text(
                            "Quyền: vị trí trực tiếp " +
                                (if (share.optInt("can_live") == 1) "có" else "không") +
                                " · lịch sử " +
                                (if (share.optInt("can_history") == 1) "có" else "không"),
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (pending && isRecipient) {
                            Button(onClick = { onAccept(id) }) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Chấp nhận")
                            }
                        } else if (share.optString("status") == "accepted" || pending) {
                            OutlinedButton(onClick = { onRevoke(id) }) {
                                Icon(Icons.Outlined.Logout, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(if (isRecipient) "Ngừng nhận chia sẻ" else "Thu hồi chia sẻ")
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun GoogleAvatar(
    photoUrl: String,
    size: Dp
) {
    var avatar by remember(photoUrl) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(photoUrl) {
        avatar = withContext(Dispatchers.IO) {
            if (!photoUrl.startsWith("https://")) {
                null
            } else {
                runCatching {
                    val parsed = URL(photoUrl)
                    val host = parsed.host.lowercase()
                    require(host == "googleusercontent.com" || host.endsWith(".googleusercontent.com"))
                    val connection = parsed.openConnection()
                    connection.connectTimeout = 5_000
                    connection.readTimeout = 5_000
                    connection.getInputStream().use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
            }
        }
    }
    Surface(
        modifier = Modifier.size(size),
        shape = CircleShape,
        color = Color(0xFF242424)
    ) {
        val image = avatar
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = "Ảnh đại diện Google",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                Icons.Outlined.Person,
                contentDescription = "Ảnh đại diện",
                modifier = Modifier.padding(8.dp)
            )
        }
    }
}

private fun gpsFormatTimestamp(value: Long): String {
    if (value <= 0L) return "Chưa có"
    val millis = if (value < 10_000_000_000L) value * 1000L else value
    return DateFormat.getDateTimeInstance(
        DateFormat.MEDIUM,
        DateFormat.SHORT,
        java.util.Locale.forLanguageTag("vi-VN")
    ).format(Date(millis))
}

@Composable
private fun SettingsScreen(
    user: JSONObject,
    isOwner: Boolean,
    onOpenAdmin: () -> Unit,
    mapThemeMode: String,
    onMapThemeChange: (String) -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    var showSettingsMenu by remember { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Cài đặt", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                Box {
                    IconButton(onClick = { showSettingsMenu = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "Tùy chọn cài đặt")
                    }
                    DropdownMenu(
                        expanded = showSettingsMenu,
                        onDismissRequest = { showSettingsMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Điều khoản sử dụng") },
                            onClick = {
                                showSettingsMenu = false
                                context.startActivity(
                                    Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://gps-lio.gps-lio.workers.dev/terms")
                                    )
                                )
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Quyền riêng tư") },
                            onClick = {
                                showSettingsMenu = false
                                context.startActivity(
                                    Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://gps-lio.gps-lio.workers.dev/privacy")
                                    )
                                )
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Kiểm tra cập nhật") },
                            onClick = {
                                showSettingsMenu = false
                                (context as? android.app.Activity)?.let {
                                    AppUpdateManager.check(it, forceCheck = true)
                                }
                            }
                        )
                        if (isOwner) {
                            DropdownMenuItem(
                                text = { Text("Yêu cầu cập nhật bắt buộc") },
                                onClick = {
                                    showSettingsMenu = false
                                    (context as? android.app.Activity)?.let {
                                        AppUpdateManager.setMandatoryUpdate(it, SessionStore.token(context), true)
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Tắt yêu cầu cập nhật bắt buộc") },
                                onClick = {
                                    showSettingsMenu = false
                                    (context as? android.app.Activity)?.let {
                                        AppUpdateManager.setMandatoryUpdate(it, SessionStore.token(context), false)
                                    }
                                }
                            )
                        }
                        if (isOwner) {
                            DropdownMenuItem(
                                text = { Text("Danh sách người dùng") },
                                onClick = {
                                    showSettingsMenu = false
                                    onOpenAdmin()
                                }
                            )
                        }
                    }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GoogleAvatar(
                        photoUrl = user.optString("picture_url"),
                        size = 60.dp
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            user.optString("display_name").ifBlank { "Tài khoản GPS-LIO" },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            user.optString("email"),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                HorizontalDivider()
                TextButton(
                    onClick = onSignOut,
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Icon(Icons.Outlined.Logout, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Đăng xuất")
                }
            }
        }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Dữ liệu hệ thống lưu", style = MaterialTheme.typography.titleMedium)
                    Text("Hồ sơ Google: ảnh đại diện, họ tên và địa chỉ Gmail.", style = MaterialTheme.typography.bodySmall)
                    Text("Quản lý thiết bị: mã nhận diện riêng dạng băm theo ứng dụng, tài khoản và thiết bị; tên thiết bị, model, thời điểm đăng ký và lần kết nối gần nhất. Mã Android gốc không được gửi lên máy chủ.", style = MaterialTheme.typography.bodySmall)
                    Text("Dữ liệu GPS: tọa độ, thời điểm ghi nhận và độ chính xác; chỉ phát sinh khi bạn bật theo dõi và cấp quyền vị trí cần thiết.", style = MaterialTheme.typography.bodySmall)
                    Text("Chia sẻ và nhóm: email người gửi/nhận, trạng thái và quyền chia sẻ, tên nhóm, lời mời thành viên và thiết bị được xếp vào nhóm.", style = MaterialTheme.typography.bodySmall)
                    Text("Vùng cảnh báo và thông báo: tên vùng, tọa độ, bán kính, trạng thái vào/ra vùng và nội dung/thời điểm thông báo.", style = MaterialTheme.typography.bodySmall)
                    Text("Bảo vệ đăng nhập: máy chủ dùng IP kết nối làm khóa giới hạn tần suất đăng nhập; IP không được lưu thành trường hồ sơ tài khoản trong D1.", style = MaterialTheme.typography.bodySmall)
                    Text("Phiên đăng nhập: máy chủ lưu mã băm token, thời điểm tạo, lần hoạt động gần nhất và trạng thái thu hồi; token gốc không được lưu ở D1.", style = MaterialTheme.typography.bodySmall)
                    Text("Các dữ liệu này được dùng để đăng nhập, bảo vệ hệ thống, quản lý tài khoản/thiết bị và cung cấp các chức năng GPS-LIO.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Map, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Giao diện bản đồ", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "Chọn cách hiển thị bản đồ. Nền ứng dụng vẫn luôn màu đen.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = mapThemeMode == MAP_THEME_LIGHT,
                            onClick = { onMapThemeChange(MAP_THEME_LIGHT) },
                            label = { Text("Sáng") }
                        )
                        FilterChip(
                            selected = mapThemeMode == MAP_THEME_DARK,
                            onClick = { onMapThemeChange(MAP_THEME_DARK) },
                            label = { Text("Tối") }
                        )
                    }
                    Text(
                        if (mapThemeMode == MAP_THEME_DARK) "Đang dùng bản đồ tối."
                        else "Đang dùng bản đồ sáng.",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

@Composable
private fun MoreScreen(
    isOwner: Boolean,
    onOpenGeofences: () -> Unit,
    onOpenGroups: () -> Unit,
    onOpenAdmin: () -> Unit,
    onOpenSettings: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Tiện ích", style = MaterialTheme.typography.titleLarge)
            Text(
                "Các chức năng bổ sung được sắp xếp tại đây.",
                style = MaterialTheme.typography.bodySmall
            )
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Settings, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Cài đặt", style = MaterialTheme.typography.titleMedium)
                    }
                    Text("Giao diện bản đồ và tài khoản.", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = onOpenSettings) { Text("Mở cài đặt") }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Place, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Vùng cảnh báo", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "Tạo vùng và nhận cảnh báo khi thiết bị đi vào hoặc rời vùng.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(onClick = onOpenGeofences) { Text("Mở vùng cảnh báo") }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Group, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Nhóm", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "Gom thiết bị và thành viên. Quyền xem vị trí vẫn cần chia sẻ riêng.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(onClick = onOpenGroups) { Text("Mở quản lý nhóm") }
                }
            }
        }
        if (isOwner) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.AdminPanelSettings, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Quản trị", style = MaterialTheme.typography.titleMedium)
                        }
                        Text("Xem danh sách tài khoản và thiết bị.", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = onOpenAdmin) { Text("Mở quản trị") }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupsScreen(
    groups: List<JSONObject>,
    devices: List<JSONObject>,
    currentUserId: String,
    groupDevices: List<JSONObject>,
    selectedGroupId: String,
    busy: Boolean,
    onCreate: (String) -> Unit,
    onInvite: (String, String) -> Unit,
    onAccept: (String) -> Unit,
    onAddDevice: (String, String) -> Unit,
    onViewDevices: (String) -> Unit
) {
    var groupName by remember { mutableStateOf("") }
    var inviteEmail by remember { mutableStateOf("") }
    var selectedDeviceId by remember(devices) {
        mutableStateOf(devices.firstOrNull()?.optString("id").orEmpty())
    }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Group, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Nhóm", style = MaterialTheme.typography.titleLarge)
        }
        Text(
            "Nhóm chỉ giúp gom thiết bị và thành viên. Muốn thành viên xem vị trí, chủ thiết bị vẫn phải gửi lời mời chia sẻ riêng.",
            style = MaterialTheme.typography.bodySmall
        )
        OutlinedTextField(
            value = groupName,
            onValueChange = { groupName = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Tên nhóm mới") },
            singleLine = true
        )
        Button(
            onClick = { onCreate(groupName); groupName = "" },
            enabled = groupName.isNotBlank() && !busy,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Tạo nhóm") }

        Text("Chọn thiết bị thuộc tài khoản của bạn", style = MaterialTheme.typography.bodyMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(devices) { device ->
                val id = device.optString("id")
                FilterChip(
                    selected = id == selectedDeviceId,
                    onClick = { selectedDeviceId = id },
                    label = { Text(device.optString("name", "Thiết bị")) }
                )
            }
        }
        OutlinedTextField(
            value = inviteEmail,
            onValueChange = { inviteEmail = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Email thành viên cần mời") },
            singleLine = true
        )

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(groups) { group ->
                val id = group.optString("id")
                val pending = group.optString("my_status") == "pending"
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(group.optString("name"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Thành viên: " + group.optInt("member_count") +
                                " · Thiết bị: " + group.optInt("device_count"),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text("Trạng thái của bạn: " + group.optString("my_status"), style = MaterialTheme.typography.bodySmall)
                        if (pending) {
                            Button(onClick = { onAccept(id) }) { Text("Chấp nhận lời mời") }
                        } else {
                            OutlinedButton(onClick = { onViewDevices(id) }) {
                                Text("Xem thiết bị")
                            }
                            if (group.optString("owner_user_id") == currentUserId) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { onAddDevice(id, selectedDeviceId) },
                                        enabled = selectedDeviceId.isNotBlank()
                                    ) {
                                        Text("Thêm thiết bị đã chọn")
                                    }
                                    if (inviteEmail.contains("@")) {
                                        TextButton(
                                            onClick = { onInvite(id, inviteEmail) },
                                            enabled = !busy
                                        ) {
                                            Text("Mời email vào nhóm")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (selectedGroupId.isNotBlank()) {
            Text("Thiết bị trong nhóm đã chọn", style = MaterialTheme.typography.titleMedium)
            LazyColumn(modifier = Modifier.height(150.dp)) {
                items(groupDevices) { device ->
                    Text(
                        device.optString("name") + " · " + device.optString("owner_email"),
                        modifier = Modifier.padding(vertical = 4.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
private fun AdminScreen(
    users: List<JSONObject>,
    devices: List<JSONObject>,
    onRefresh: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.AdminPanelSettings, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Quản trị hệ thống", style = MaterialTheme.typography.titleLarge)
        }
        Text("Danh sách tài khoản và thiết bị. Màn hình này chỉ hiển thị dữ liệu, chưa có thao tác khóa tài khoản.", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = onRefresh) {
            Icon(Icons.Outlined.Refresh, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Tải lại")
        }
        Text("Tài khoản: " + users.size, style = MaterialTheme.typography.titleMedium)
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(users) { user ->
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GoogleAvatar(
                            photoUrl = user.optString("picture_url"),
                            size = 38.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(user.optString("display_name"), style = MaterialTheme.typography.titleSmall)
                            Text(user.optString("email"), style = MaterialTheme.typography.bodySmall)
                            Text(
                                user.optString("role") + " · Đăng nhập: " +
                                    gpsFormatTimestamp(user.optLong("last_login_at")),
                                style = MaterialTheme.typography.labelSmall
                            )
                            Text(
                                "Tạo: " + gpsFormatTimestamp(user.optLong("created_at")) +
                                    " · Lần hoạt động gần nhất: " + gpsFormatTimestamp(user.optLong("last_session_activity_at")),
                                style = MaterialTheme.typography.labelSmall
                            )
                            Text(
                                "Tổng phiên: " + user.optInt("sign_in_count") +
                                    " · Phiên chưa thu hồi: " + user.optInt("active_session_count"),
                                style = MaterialTheme.typography.labelSmall
                            )
                            Text("ID: " + user.optString("id"), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        Text("Thiết bị: " + devices.size, style = MaterialTheme.typography.titleMedium)
        LazyColumn(modifier = Modifier.height(180.dp)) {
            items(devices) { device ->
                val technical = runCatching {
                    JSONObject(device.optString("technical_info_json", "{}"))
                }.getOrElse { JSONObject() }
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(device.optString("name") + " · " + device.optString("owner_email"), style = MaterialTheme.typography.titleSmall)
                        Text(
                            listOf(technical.optString("manufacturer"), technical.optString("model")).filter { it.isNotBlank() }.joinToString(" "),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "Android " + technical.optString("androidVersion").ifBlank { device.optString("device_model") } +
                                " · GPS-LIO " + technical.optString("appVersionName").ifBlank { "—" },
                            style = MaterialTheme.typography.bodySmall
                        )
                        val screen = if (technical.optInt("screenWidthPx") > 0 && technical.optInt("screenHeightPx") > 0) {
                            technical.optInt("screenWidthPx").toString() + " × " + technical.optInt("screenHeightPx") + " px"
                        } else "—"
                        Text(
                            "API " + technical.optString("sdkInt", "—") + " · " + screen +
                                " · " + technical.optString("densityDpi", "—") + " dpi",
                            style = MaterialTheme.typography.labelSmall
                        )
                        Text(
                            listOf(technical.optString("localeTag"), technical.optString("timeZoneId"), technical.optString("supportedAbis"))
                                .filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall
                        )
                        Text(
                            "Đăng ký: " + gpsFormatTimestamp(device.optLong("created_at")) +
                                " · Hoạt động: " + gpsFormatTimestamp(device.optLong("last_seen_at")),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}

private fun historyDateKey(point: JSONObject): String =
    java.text.SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        .format(Date(point.optLong("captured_at")))

private fun historyDateLabel(key: String): String {
    val date = runCatching {
        java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(key)
    }.getOrNull() ?: return key
    return java.text.SimpleDateFormat("EEEE, dd/MM/yyyy", Locale.forLanguageTag("vi-VN"))
        .format(date)
}

private fun formatHistoryDuration(durationMillis: Long): String {
    val totalSeconds = (durationMillis / 1_000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3_600
    val minutes = (totalSeconds % 3_600) / 60
    val seconds = totalSeconds % 60
    return when {
        hours > 0 -> "${hours} giờ ${minutes} phút"
        minutes > 0 -> "${minutes} phút ${seconds} giây"
        else -> "${seconds} giây"
    }
}

private fun historyMotionLabel(state: String): String = when (state) {
    "STOPPED" -> "Dừng"
    "SUDDEN_STOP" -> "Dừng đột ngột"
    "ACCELERATING" -> "Tăng tốc"
    "DECELERATING" -> "Giảm tốc"
    "MOVING" -> "Di chuyển"
    else -> "Chưa có dữ liệu chuyển động"
}

@Composable
private fun historyMotionColor(state: String): Color = when (state) {
    "STOPPED" -> Color(0xFF90A4AE)
    "SUDDEN_STOP" -> Color(0xFFEF4444)
    "ACCELERATING" -> Color(0xFFF59E0B)
    "DECELERATING" -> Color(0xFFA78BFA)
    "MOVING" -> Color(0xFF60A5FA)
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun buildHistoryRoute(
    history: List<JSONObject>,
    selectedDayKey: String
): List<HistoryRoutePoint> {
    if (selectedDayKey.isBlank()) return emptyList()
    val rows = history
        .filter { historyDateKey(it) == selectedDayKey }
        .sortedBy { it.optLong("captured_at") }

    val points = mutableListOf<HistoryRoutePoint>()
    var previousSpeed = 0.0
    var previousPoint: JSONObject? = null

    rows.forEach { row ->
        val timestamp = row.optLong("captured_at")
        val latitude = row.optDouble("latitude", Double.NaN)
        val longitude = row.optDouble("longitude", Double.NaN)
        if (!latitude.isFinite() || !longitude.isFinite()) return@forEach

        val previous = previousPoint
        var derivedSpeed = 0.0
        if (previous != null) {
            val distance = FloatArray(1)
            android.location.Location.distanceBetween(
                previous.optDouble("latitude"),
                previous.optDouble("longitude"),
                latitude,
                longitude,
                distance
            )
            val seconds = ((timestamp - previous.optLong("captured_at")) / 1_000.0)
                .coerceAtLeast(1.0)
            derivedSpeed = distance[0] / seconds
        }

        val storedSpeed = row.optDouble("speed_meters_per_second", -1.0)
        val speed = if (storedSpeed >= 0.0 && storedSpeed.isFinite()) storedSpeed else derivedSpeed
        val storedAcceleration = row.optDouble("acceleration_meters_per_second_squared", Double.NaN)
        val acceleration = if (storedAcceleration.isFinite()) {
            storedAcceleration
        } else {
            val seconds = previous?.let {
                ((timestamp - it.optLong("captured_at")) / 1_000.0).coerceAtLeast(1.0)
            } ?: 1.0
            (speed - previousSpeed) / seconds
        }

        val storedState = row.optString("motion_state")
        val state = when {
            storedState.isNotBlank() && storedState != "UNKNOWN" -> storedState
            speed < 0.7 -> "STOPPED"
            acceleration >= 0.8 -> "ACCELERATING"
            acceleration <= -0.9 -> "DECELERATING"
            else -> "MOVING"
        }

        points += HistoryRoutePoint(
            id = row.optString("id"),
            latitude = latitude,
            longitude = longitude,
            speedMetersPerSecond = speed,
            accelerationMetersPerSecondSquared = acceleration,
            motionState = state,
            capturedAtMillis = timestamp
        )
        previousSpeed = speed
        previousPoint = row
    }

    // Collapse consecutive stationary samples into one stop event with an estimated duration.
    var index = 0
    while (index < points.size) {
        if (points[index].motionState != "STOPPED") {
            index++
            continue
        }
        val start = index
        while (
            index + 1 < points.size &&
            points[index + 1].motionState == "STOPPED" &&
            points[index + 1].capturedAtMillis - points[index].capturedAtMillis <= 180_000L
        ) {
            index++
        }
        val first = points[start]
        val next = points.getOrNull(index + 1)
        val estimatedEnd = next?.capturedAtMillis
            ?: (points[index].capturedAtMillis + 60_000L)
        val stoppedFor = (estimatedEnd - first.capturedAtMillis).coerceAtLeast(0L)
        if (stoppedFor >= 45_000L) {
            points[start] = first.copy(
                eventLabel = "Dừng khoảng ${formatHistoryDuration(stoppedFor)}"
            )
        }
        index++
    }

    return points.map { point ->
        if (!point.eventLabel.isNullOrBlank()) {
            point
        } else {
            val eventLabel = when (point.motionState) {
                "SUDDEN_STOP" -> "Dừng đột ngột"
                "ACCELERATING" -> "Tăng tốc"
                "DECELERATING" -> "Giảm tốc"
                else -> null
            }
            point.copy(eventLabel = eventLabel)
        }
    }
}

private fun historyDistanceMeters(points: List<HistoryRoutePoint>): Double {
    if (points.size < 2) return 0.0
    var total = 0.0
    points.zipWithNext().forEach { (first, second) ->
        val distance = FloatArray(1)
        android.location.Location.distanceBetween(
            first.latitude, first.longitude,
            second.latitude, second.longitude,
            distance
        )
        total += distance[0].toDouble()
    }
    return total
}

@Composable
private fun HistoryScreen(
    mapDarkMode: Boolean,
    history: List<JSONObject>,
    devices: List<JSONObject>,
    selectedDeviceId: String,
    hasMore: Boolean,
    loadingMore: Boolean,
    canDeleteSelected: Boolean,
    busy: Boolean,
    onSelectDevice: (String) -> Unit,
    onDeleteHistory: () -> Unit,
    onLoadMore: () -> Unit
) {
    var confirmDelete by remember(selectedDeviceId) { mutableStateOf(false) }
    var selectedDayKey by remember(selectedDeviceId) { mutableStateOf("") }
    val availableDays = remember(history) {
        history.map(::historyDateKey).distinct()
    }
    val activeDayKey = selectedDayKey.takeIf { it in availableDays }
        ?: availableDays.firstOrNull().orEmpty()
    val routePoints = remember(history, activeDayKey) {
        buildHistoryRoute(history, activeDayKey)
    }
    val selectedDayRows = remember(history, activeDayKey) {
        history.filter { historyDateKey(it) == activeDayKey }
            .sortedByDescending { it.optLong("captured_at") }
    }
    val totalDistance = remember(routePoints) { historyDistanceMeters(routePoints) }
    val maximumSpeed = routePoints.maxOfOrNull { it.speedMetersPerSecond ?: 0.0 } ?: 0.0
    val firstTime = routePoints.firstOrNull()?.capturedAtMillis ?: 0L
    val lastTime = routePoints.lastOrNull()?.capturedAtMillis ?: 0L

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            items(devices) { device ->
                val id = device.optString("id")
                FilterChip(
                    selected = id == selectedDeviceId,
                    onClick = { onSelectDevice(id) },
                    label = {
                        Text(
                            device.optString("name", "Thiết bị"),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                )
            }
        }

        if (availableDays.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                items(availableDays) { day ->
                    FilterChip(
                        selected = day == activeDayKey,
                        onClick = { selectedDayKey = day },
                        label = {
                            Text(
                                runCatching {
                                    java.text.SimpleDateFormat("dd/MM/yyyy", Locale.US)
                                        .parse(day)?.let {
                                            java.text.SimpleDateFormat("dd/MM", Locale.getDefault()).format(it)
                                        }
                                }.getOrNull() ?: day,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    )
                }
            }
        }

        if (routePoints.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 3.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        historyDateLabel(activeDayKey),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Icon(Icons.Outlined.Route, contentDescription = null, modifier = Modifier.size(14.dp))
                        Text(
                            String.format(Locale.getDefault(), "%.1f km", totalDistance / 1_000.0),
                            style = MaterialTheme.typography.labelSmall
                        )
                        Icon(Icons.Outlined.Speed, contentDescription = null, modifier = Modifier.size(14.dp))
                        Text(
                            String.format(Locale.getDefault(), "%.0f km/h", maximumSpeed * 3.6),
                            style = MaterialTheme.typography.labelSmall
                        )
                        Icon(Icons.Outlined.AccessTime, contentDescription = null, modifier = Modifier.size(14.dp))
                        Text(
                            if (lastTime > firstTime) formatHistoryDuration(lastTime - firstTime) else "—",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                if (canDeleteSelected) {
                    if (!confirmDelete) {
                        IconButton(
                            onClick = { confirmDelete = true },
                            enabled = !busy && selectedDeviceId.isNotBlank()
                        ) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Xóa toàn bộ lịch sử")
                        }
                    } else {
                        TextButton(
                            onClick = { confirmDelete = false },
                            enabled = !busy
                        ) { Text("Hủy") }
                        Button(
                            onClick = {
                                confirmDelete = false
                                onDeleteHistory()
                            },
                            enabled = !busy,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(if (busy) "Đang xóa" else "Xóa")
                        }
                    }
                }
            }
            if (confirmDelete) {
                Text(
                    "Xóa vĩnh viễn lịch sử trên máy chủ?",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            LibertyMap(
                darkMode = mapDarkMode,
                lastFix = null,
                remotePoints = emptyList(),
                recenterRequest = 0,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.80f),
                historyRoute = routePoints
            )
            Text(
                "Xám: dừng · Cam: tăng tốc · Tím: giảm tốc · Xanh/vàng/đỏ: tốc độ",
                modifier = Modifier.padding(horizontal = 3.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            LazyColumn(
                modifier = Modifier.weight(0.20f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                items(selectedDayRows) { point ->
                    val state = point.optString("motion_state").ifBlank { "UNKNOWN" }
                    val speed = point.optDouble("speed_meters_per_second", -1.0)
                    val speedText = if (speed >= 0.0) {
                        String.format(Locale.getDefault(), "%.0f km/h", speed * 3.6)
                    } else {
                        "Chưa có tốc độ"
                    }
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    DateFormat.getDateTimeInstance(
                                        DateFormat.SHORT,
                                        DateFormat.MEDIUM,
                                        Locale.forLanguageTag("vi-VN")
                                    ).format(Date(point.optLong("captured_at"))),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                                GpsAddressLabel(
                                    latitude = point.optDouble("latitude"),
                                    longitude = point.optDouble("longitude"),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    historyMotionLabel(state),
                                    color = historyMotionColor(state),
                                    style = MaterialTheme.typography.labelSmall
                                )
                                Text(speedText, style = MaterialTheme.typography.labelSmall)
                                val accuracy = point.optDouble("accuracy_meters", -1.0)
                                if (accuracy >= 0.0) {
                                    Text(
                                        "±${accuracy.toInt()} m",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Text(
                if (history.isEmpty()) {
                    "Chưa có lịch sử vị trí cho thiết bị này."
                } else {
                    "Ngày này chưa có đủ điểm để vẽ hành trình."
                },
                modifier = Modifier.padding(8.dp),
                style = MaterialTheme.typography.bodySmall
            )
        }

        if (hasMore) {
            TextButton(
                onClick = onLoadMore,
                enabled = !loadingMore,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (loadingMore) "Đang tải..." else "Tải lịch sử cũ hơn")
            }
        }
    }
}

@Composable
private fun GeofenceScreen(
    fences: List<JSONObject>,
    hasLocation: Boolean,
    onCreate: (String, Double) -> Unit,
    onDelete: (String) -> Unit,
    busy: Boolean
) {
    var name by remember { mutableStateOf("") }
    var radius by remember { mutableStateOf(200f) }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Place, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Vùng cảnh báo", style = MaterialTheme.typography.titleLarge)
        }
        Text(
            "Vùng mới được đặt quanh vị trí hiện tại của thiết bị này, bán kính mặc định 200 m.",
            style = MaterialTheme.typography.bodySmall
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Tên vùng, ví dụ: Nhà") },
            singleLine = true
        )
        Text("Bán kính: " + radius.toInt() + " m", style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = radius,
            onValueChange = { radius = it },
            valueRange = 50f..2000f,
            steps = 38
        )
        Button(
            onClick = { onCreate(name, radius.toDouble()); name = "" },
            enabled = name.isNotBlank() && hasLocation && !busy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Outlined.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Tạo vùng quanh vị trí hiện tại")
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn {
            items(fences) { fence ->
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(10.dp)) {
                        Text(fence.optString("name"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Bán kính: " + fence.optInt("radius_meters") + " m",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "Tọa độ: " + fence.optDouble("latitude") + ", " +
                                fence.optDouble("longitude"),
                            style = MaterialTheme.typography.bodySmall
                        )
                        TextButton(onClick = { onDelete(fence.optString("id")) }) {
                            Icon(Icons.Outlined.Delete, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Xóa vùng")
                        }
                    }
                }
            }
        }
    }
}

private fun JSONArray.toObjectList(): List<JSONObject> =
    (0 until length()).mapNotNull { index ->
        optJSONObject(index)
    }

/**
 * Keep server/system exception text from leaking into the Vietnamese-only UI.
 * Preserve messages already written in Vietnamese; otherwise show the local fallback.
 */
private fun gpsVietnameseError(error: Throwable?, fallback: String): String {
    val value = error?.message?.trim().orEmpty()
    if (value.isBlank()) return fallback
    val hasVietnamese = value.any { character ->
        "ăâđêôơưáàảãạấầẩẫậắằẳẵặéèẻẽẹếễệíìỉĩịóòỏõọốồổỗộớờởỡợúùủũụứừửữựýỳỷỹỵ".contains(
            character.lowercaseChar()
        )
    }
    return if (hasVietnamese) value else fallback
}
