package com.huyhoa.gpslio.data

import com.gps.lio.R
import android.content.Context
import android.os.Build
import com.huyhoa.gpslio.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.TimeZone

object ApiClient {
    suspend fun createAuthChallenge(context: Context): JSONObject =
        withContext(Dispatchers.IO) {
            val result = request(
                context = context,
                path = "/auth/challenge",
                method = "POST",
                token = null,
                body = JSONObject()
            )
            if (result.optString("challengeId").isBlank() || result.optString("nonce").isBlank()) {
                throw IllegalStateException("Máy chủ không trả về thử thách đăng nhập hợp lệ")
            }
            result
        }

    suspend fun loginGoogle(
        context: Context,
        idToken: String,
        challengeId: String,
        nonce: String
    ): JSONObject = withContext(Dispatchers.IO) {
        require(idToken.isNotBlank() && challengeId.isNotBlank() && nonce.isNotBlank()) {
            "Thiếu thông tin xác minh đăng nhập"
        }
        val result = request(
            context = context,
            path = "/auth/google",
            method = "POST",
            token = null,
            body = JSONObject()
                .put("idToken", idToken)
                .put("challengeId", challengeId)
                .put("nonce", nonce)
        )
        SessionStore.save(
            context,
            result.getString("token"),
            result.getJSONObject("user")
        )
        result.getJSONObject("user")
    }

    suspend fun revokeSession(context: Context, token: String): JSONObject =
        withContext(Dispatchers.IO) {
            require(token.isNotBlank()) { "Thiếu phiên đăng nhập cần thu hồi" }
            request(
                context = context,
                path = "/auth/logout",
                method = "POST",
                token = token,
                body = JSONObject()
            )
        }

    suspend fun registerCurrentDevice(context: Context): JSONObject =
        withContext(Dispatchers.IO) {
            registerCurrentDeviceBlocking(context)
        }

    @Suppress("DEPRECATION")
    private fun collectDeviceTechnicalInfo(context: Context): JSONObject {
        val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        val metrics = context.resources.displayMetrics
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.longVersionCode
        } else {
            packageInfo.versionCode.toLong()
        }
        return JSONObject()
            .put("manufacturer", Build.MANUFACTURER.orEmpty().take(80))
            .put("model", Build.MODEL.orEmpty().take(100))
            .put("brand", Build.BRAND.orEmpty().take(80))
            .put("product", Build.PRODUCT.orEmpty().take(100))
            .put("deviceCodeName", Build.DEVICE.orEmpty().take(100))
            .put("supportedAbis", Build.SUPPORTED_ABIS.joinToString(",").take(300))
            .put("androidVersion", Build.VERSION.RELEASE.orEmpty().take(40))
            .put("sdkInt", Build.VERSION.SDK_INT)
            .put("appVersionName", (packageInfo.versionName ?: "").take(40))
            .put("appVersionCode", versionCode)
            .put("localeTag", Locale.getDefault().toLanguageTag().take(40))
            .put("timeZoneId", TimeZone.getDefault().id.take(80))
            .put("screenWidthPx", metrics.widthPixels)
            .put("screenHeightPx", metrics.heightPixels)
            .put("densityDpi", metrics.densityDpi)
    }

    private fun registerCurrentDeviceBlocking(context: Context): JSONObject {
        val body = JSONObject()
            .put("id", DeviceStore.id(context))
            .put("name", DeviceStore.displayName())
            .put("deviceModel", DeviceStore.model())
            .put("deviceInfo", collectDeviceTechnicalInfo(context))
        DeviceStore.stableKey(context)?.let { body.put("deviceKey", it) }

        val result = request(
            context = context,
            path = "/devices",
            method = "POST",
            body = body
        )
        result.optString("id")
            .takeIf { it.isNotBlank() }
            ?.let { DeviceStore.saveId(context, it) }
        DeviceStore.markRegistered(context)
        return result
    }

    suspend fun devices(context: Context): JSONArray = withContext(Dispatchers.IO) {
        request(context, "/devices", "GET").optJSONArray("devices") ?: JSONArray()
    }

    suspend fun groups(context: Context): JSONArray = withContext(Dispatchers.IO) {
        request(context, "/groups", "GET").optJSONArray("groups") ?: JSONArray()
    }

    suspend fun createGroup(context: Context, name: String): JSONObject =
        withContext(Dispatchers.IO) {
            request(
                context,
                "/groups",
                "POST",
                body = JSONObject().put("name", name.trim())
            )
        }

    suspend fun inviteGroupMember(context: Context, groupId: String, email: String): JSONObject =
        withContext(Dispatchers.IO) {
            request(
                context,
                "/groups/" + encodePath(groupId) + "/members",
                "POST",
                body = JSONObject().put("email", email.trim())
            )
        }

    suspend fun acceptGroup(context: Context, groupId: String): JSONObject =
        withContext(Dispatchers.IO) {
            request(
                context,
                "/groups/" + encodePath(groupId) + "/accept",
                "POST",
                body = JSONObject()
            )
        }

    suspend fun addDeviceToGroup(
        context: Context,
        groupId: String,
        deviceId: String
    ): JSONObject = withContext(Dispatchers.IO) {
        request(
            context,
            "/groups/" + encodePath(groupId) + "/devices",
            "POST",
            body = JSONObject().put("deviceId", deviceId)
        )
    }

    suspend fun groupDevices(context: Context, groupId: String): JSONArray =
        withContext(Dispatchers.IO) {
            request(
                context,
                "/groups/" + encodePath(groupId) + "/devices",
                "GET"
            ).optJSONArray("devices") ?: JSONArray()
        }

    suspend fun adminUsers(context: Context): JSONArray = withContext(Dispatchers.IO) {
        request(context, "/admin/users", "GET").optJSONArray("users") ?: JSONArray()
    }

    suspend fun adminDevices(context: Context): JSONArray = withContext(Dispatchers.IO) {
        request(context, "/admin/devices", "GET").optJSONArray("devices") ?: JSONArray()
    }

    suspend fun shares(context: Context): JSONArray = withContext(Dispatchers.IO) {
        request(context, "/shares", "GET").optJSONArray("shares") ?: JSONArray()
    }

    suspend fun createShare(context: Context, deviceId: String, email: String): JSONObject =
        withContext(Dispatchers.IO) {
            request(
                context,
                "/shares",
                "POST",
                body = JSONObject()
                    .put("deviceId", deviceId)
                    .put("recipientEmail", email.trim())
                    .put("canLive", true)
                    .put("canHistory", true)
            )
        }

    suspend fun acceptShare(context: Context, shareId: String): JSONObject =
        withContext(Dispatchers.IO) {
            request(
                context,
                "/shares/" + encodePath(shareId) + "/accept",
                "POST",
                body = JSONObject()
            )
        }

    suspend fun revokeShare(context: Context, shareId: String): JSONObject =
        withContext(Dispatchers.IO) {
            request(context, "/shares/" + encodePath(shareId), "DELETE")
        }

    suspend fun historyPage(
        context: Context,
        deviceId: String,
        before: Long? = null,
        beforeId: String? = null,
        limit: Int = 300
    ): JSONObject = withContext(Dispatchers.IO) {
        val query = buildString {
            append("?limit=").append(limit.coerceIn(1, 500))
            if (before != null && !beforeId.isNullOrBlank()) {
                append("&before=").append(before)
                append("&beforeId=").append(encodePath(beforeId))
            }
        }
        request(
            context,
            "/devices/" + encodePath(deviceId) + "/history" + query,
            "GET"
        )
    }

    suspend fun history(context: Context, deviceId: String, limit: Int = 100): JSONArray =
        withContext(Dispatchers.IO) {
            historyPage(context, deviceId, limit = limit)
                .optJSONArray("locations") ?: JSONArray()
        }

    suspend fun deleteHistory(context: Context, deviceId: String): JSONObject =
        withContext(Dispatchers.IO) {
            request(
                context,
                "/devices/" + encodePath(deviceId) + "/history",
                "DELETE"
            )
        }

    suspend fun liveLocation(context: Context, deviceId: String): JSONObject =
        withContext(Dispatchers.IO) {
            request(
                context,
                "/devices/" + encodePath(deviceId) + "/live",
                "GET"
            ).optJSONObject("location") ?: JSONObject()
        }

    suspend fun liveLocations(context: Context): JSONArray =
        withContext(Dispatchers.IO) {
            request(context, "/live", "GET").optJSONArray("locations") ?: JSONArray()
        }

    suspend fun geofences(context: Context): JSONArray = withContext(Dispatchers.IO) {
        val result = request(context, "/geofences", "GET").optJSONArray("geofences") ?: JSONArray()
        GeofenceMonitor.cache(context, result)
        result
    }

    suspend fun pollNotifications(context: Context) = withContext(Dispatchers.IO) {
        val result = request(context, "/notifications", "GET")
            .optJSONArray("notifications") ?: JSONArray()

        for (index in 0 until result.length()) {
            val item = result.optJSONObject(index) ?: continue
            val id = item.optString("id")
            val payload = runCatching {
                JSONObject(item.optString("payload_json", "{}"))
            }.getOrElse {
                JSONObject()
            }
            val geofenceId = payload.optString("geofenceId")
            val locationId = payload.optString("locationId")
            val dedupeKey = if (geofenceId.isNotBlank() && locationId.isNotBlank()) {
                "geofence:" + geofenceId + ":" + locationId
            } else {
                null
            }
            val displayed = EventNotificationHelper.show(
                context,
                id,
                item.optString("title", "GPS-LIO"),
                item.optString("body"),
                dedupeKey
            )
            if (displayed && id.isNotBlank()) {
                request(
                    context,
                    "/notifications/" + encodePath(id) + "/read",
                    "POST",
                    body = JSONObject()
                )
            }
        }
    }

    suspend fun createGeofence(
        context: Context,
        name: String,
        latitude: Double,
        longitude: Double,
        radiusMeters: Double = 200.0
    ): JSONObject = withContext(Dispatchers.IO) {
        request(
            context,
            "/geofences",
            "POST",
            body = JSONObject()
                .put("deviceId", DeviceStore.id(context))
                .put("name", name.trim())
                .put("latitude", latitude)
                .put("longitude", longitude)
                .put("radiusMeters", radiusMeters)
                .put("enabled", true)
        )
    }

    suspend fun deleteGeofence(context: Context, id: String): JSONObject =
        withContext(Dispatchers.IO) {
            request(context, "/geofences/" + encodePath(id), "DELETE")
        }

    fun syncPending(context: Context) {
        val token = SessionStore.token(context) ?: return
        val accountId = SessionStore.user(context)?.optString("id").orEmpty()
        if (accountId.isBlank()) return

        // Register once per signed-in account/device. Do not add an extra API/D1 write
        // in every location batch; retry registration here only if the first attempt failed.
        if (!DeviceStore.isRegistered(context)) {
            registerCurrentDeviceBlocking(context)
        }

        val queue = LocationQueueDb.get(context)
        while (true) {
            val batch = queue.nextBatch(accountId, 100)
            if (batch.isEmpty()) break

            val locations = JSONArray()
            batch.forEach { locations.put(it.payload) }

            request(
                context,
                "/devices/" + encodePath(DeviceStore.id(context)) + "/locations",
                "POST",
                token = token,
                body = JSONObject().put("locations", locations)
            )

            queue.delete(batch.map { it.id })
            if (batch.size < 100) break
        }
    }

    private fun request(
        context: Context,
        path: String,
        method: String,
        token: String? = SessionStore.token(context),
        body: JSONObject? = null
    ): JSONObject {
        val baseUrl = context.getString(R.string.api_base_url).trimEnd('/')
        require(
            baseUrl.startsWith("https://") &&
                !baseUrl.contains("THAY_SUBDOMAIN")
        ) {
            "Chưa cấu hình địa chỉ Cloudflare Worker trong strings.xml"
        }

        val connection = URL(baseUrl + path).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("Cache-Control", "no-store")

        if (!token.isNullOrBlank()) {
            connection.setRequestProperty("Authorization", "Bearer " + token)
        }

        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use {
                it.write(body.toString().toByteArray(Charsets.UTF_8))
            }
        }

        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = if (text.isBlank()) JSONObject() else runCatching {
                JSONObject(text)
            }.getOrElse { JSONObject().put("message", text) }

            if (status !in 200..299) {
                throw ApiException(
                    status,
                    json.optString("error", json.optString("message", "Lỗi máy chủ"))
                )
            }
            return json
        } finally {
            connection.disconnect()
        }
    }

    private fun encodePath(value: String): String =
        java.net.URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    class ApiException(val statusCode: Int, message: String) : Exception(message)
}
