package com.accessbridgeai

import android.util.Log
import okhttp3.*
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class WebSocketManager(
    private val serverUrl: String, // e.g., "ws://10.0.2.2:3000" for Android Emulator targeting local backend
    private val accessToken: () -> String?,
    private val onMessageReceived: (JSONObject) -> Unit,
    private val onConnectionStatusChanged: (Boolean) -> Unit
) {

    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS) // Keep socket alive indefinitely
        .pingInterval(60, TimeUnit.SECONDS)   // Send keep-alive pings
        .build()

    @Volatile private var webSocket: WebSocket? = null
    @Volatile private var isConnected = false
    @Volatile private var shouldReconnect = true
    private val generation = AtomicLong()
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var reconnectAttempt = 0

    @Synchronized fun connect() {
        val current = generation.incrementAndGet()
        handler.removeCallbacksAndMessages(null)
        webSocket?.cancel()
        webSocket = null
        isConnected = false
        shouldReconnect = true
        val token = accessToken() ?: run { onConnectionStatusChanged(false); return }
        if (!BuildConfig.DEBUG && !serverUrl.startsWith("wss://")) { onConnectionStatusChanged(false); return }
        val request = Request.Builder().url(serverUrl).header("Authorization", "Bearer $token").build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                synchronized(this@WebSocketManager) {
                    if (current != generation.get()) { webSocket.cancel(); return }
                    isConnected = true
                    reconnectAttempt = 0
                    Log.d("WebSocketManager", "Connected to Gateway-Core successfully!")
                    onConnectionStatusChanged(true)
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                synchronized(this@WebSocketManager) {
                    if (current != generation.get()) return
                    try {
                        val jsonResponse = JSONObject(text)
                        onMessageReceived(jsonResponse)
                    } catch (e: Exception) {
                        Log.e("WebSocketManager", "Failed to parse incoming JSON payload")
                    }
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                if (current == generation.get()) webSocket.close(code, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                synchronized(this@WebSocketManager) {
                    if (current != generation.get()) return
                    if (code == 4401) shouldReconnect = false
                    isConnected = false
                    Log.d("WebSocketManager", "Connection closed ($code)")
                    onConnectionStatusChanged(false)
                    if (shouldReconnect) {
                        scheduleReconnect(current)
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                synchronized(this@WebSocketManager) {
                    if (current != generation.get()) return
                    isConnected = false
                    Log.e("WebSocketManager", "WebSocket connection failed")
                    onConnectionStatusChanged(false)
                    if (shouldReconnect) {
                        scheduleReconnect(current)
                    }
                }
            }
        })
    }

    private fun scheduleReconnect(current: Long) {
        val delay = (Math.min(Math.pow(2.0, reconnectAttempt.toDouble()).toLong(), 30L)) * 1000L
        Log.d("WebSocketManager", "Scheduling reconnect in $delay ms (attempt $reconnectAttempt)")
        handler.postDelayed({
            synchronized(this@WebSocketManager) {
                if (current == generation.get() && shouldReconnect && !isConnected) {
                    reconnectAttempt++
                    connect()
                }
            }
        }, delay)
    }

    // Send payload (e.g., user speech transcript or screen context) upstream to Service 01
    @Synchronized fun sendPayload(payload: JSONObject): Boolean {
        val socket = webSocket
        if (isConnected && socket != null) {
            return socket.send(payload.toString())
        } else {
            Log.e("WebSocketManager", "Cannot send payload; socket is disconnected.")
            return false
        }
    }

    @Synchronized fun disconnect() {
        generation.incrementAndGet()
        shouldReconnect = false
        webSocket?.close(1000, "Client shutting down")
        webSocket = null
        isConnected = false
        onConnectionStatusChanged(false)
        handler.removeCallbacksAndMessages(null)
    }
}
