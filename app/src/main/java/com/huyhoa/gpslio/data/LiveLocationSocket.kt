package com.huyhoa.gpslio.data

import com.gps.lio.R
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.huyhoa.gpslio.R
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Receives authorized live-location updates from the existing Cloudflare Durable Object.
 * The server checks the account's live-sharing permission before upgrading the socket.
 */
class LiveLocationSocket(
    context: Context,
    private val deviceId: String,
    private val onLocation: (JSONObject) -> Unit
) : WebSocketListener() {

    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var webSocket: WebSocket? = null
    @Volatile private var closedByClient = false
    private var reconnectAttempts = 0

    val isClosed: Boolean
        get() = closedByClient

    private val reconnectRunnable = Runnable { connectInternal() }

    fun connect() {
        closedByClient = false
        reconnectAttempts = 0
        connectInternal()
    }

    fun close() {
        closedByClient = true
        handler.removeCallbacks(reconnectRunnable)
        webSocket?.close(1000, "Đã rời màn hình bản đồ")
        webSocket = null
    }

    private fun connectInternal() {
        if (closedByClient || webSocket != null) return

        val token = SessionStore.token(appContext)
        if (token.isNullOrBlank()) {
            closedByClient = true
            return
        }

        val baseUrl = appContext.getString(R.string.api_base_url).trimEnd('/')
        val socketBase = when {
            baseUrl.startsWith("https://") -> "wss://" + baseUrl.removePrefix("https://")
            baseUrl.startsWith("http://") -> "ws://" + baseUrl.removePrefix("http://")
            else -> {
                closedByClient = true
                return
            }
        }
        val encodedDeviceId = URLEncoder.encode(deviceId, Charsets.UTF_8.name())
            .replace("+", "%20")
        val request = Request.Builder()
            .url("$socketBase/live/$encodedDeviceId")
            .header("Authorization", "Bearer $token")
            .header("Cache-Control", "no-store")
            .build()

        webSocket = client.newWebSocket(request, this)
    }

    override fun onOpen(webSocket: WebSocket, response: Response) {
        reconnectAttempts = 0
    }

    override fun onMessage(webSocket: WebSocket, text: String) {
        val payload = runCatching { JSONObject(text) }.getOrNull() ?: return
        if (payload.optString("deviceId") != deviceId) return
        if (!payload.has("latitude") || !payload.has("longitude")) return
        onLocation(payload)
    }

    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
        this.webSocket = null
        // The server uses a normal close when live-sharing permission is revoked.
        if (code == 1000) {
            closedByClient = true
        } else {
            scheduleReconnect()
        }
    }

    override fun onFailure(webSocket: WebSocket, error: Throwable, response: Response?) {
        this.webSocket = null
        // Do not retry an unauthorized or forbidden subscription.
        if (response != null && response.code in 400..499) {
            closedByClient = true
            return
        }
        scheduleReconnect()
    }

    private fun scheduleReconnect() {
        if (closedByClient) return
        handler.removeCallbacks(reconnectRunnable)
        val delaySeconds = (1L shl reconnectAttempts.coerceAtMost(5)).coerceAtMost(30L)
        reconnectAttempts += 1
        handler.postDelayed(reconnectRunnable, TimeUnit.SECONDS.toMillis(delaySeconds))
    }

    companion object {
        // A single pooled client keeps TLS sessions and connections lightweight.
        private val client: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }
    }
}
