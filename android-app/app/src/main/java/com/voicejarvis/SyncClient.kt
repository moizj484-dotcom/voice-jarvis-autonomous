package com.voicejarvis

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Discovers the Windows agent via mDNS (NsdManager) and keeps a WebSocket open to it. Both sides can send commands. */
class SyncClient(private val ctx: Context, private val token: String, private val onCommand: (String) -> Unit) {
    private val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val http = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).build()
    private val main = Handler(Looper.getMainLooper())
    private var lock: WifiManager.MulticastLock? = null
    private var socket: WebSocket? = null
    @Volatile private var connected = false
    @Volatile private var resolving = false
    private var discovering = false
    private var stopped = false

    private val discovery = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) {}
        override fun onDiscoveryStopped(serviceType: String) {}
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { discovering = false; retry() }
        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
        override fun onServiceFound(info: NsdServiceInfo) {
            if (connected || resolving) return
            resolving = true
            @Suppress("DEPRECATION")
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(si: NsdServiceInfo, errorCode: Int) { resolving = false }
                override fun onServiceResolved(si: NsdServiceInfo) {
                    resolving = false
                    @Suppress("DEPRECATION") val host = si.host?.hostAddress ?: return
                    connect(host, si.port)
                }
            })
        }
    }

    fun start() {
        stopped = false
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        lock = wm.createMulticastLock("jarvis").apply { setReferenceCounted(false); acquire() }
        beginDiscovery()
    }

    private fun beginDiscovery() {
        if (discovering || stopped) return
        discovering = true
        nsd.discoverServices("_jarvis._tcp.", NsdManager.PROTOCOL_DNS_SD, discovery)
    }

    private fun retry() {
        main.postDelayed({
            if (stopped || connected) return@postDelayed
            if (discovering) { try { nsd.stopServiceDiscovery(discovery) } catch (_: Exception) {}; discovering = false }
            beginDiscovery()
        }, 5000)
    }

    private fun connect(host: String, port: Int) {
        val req = Request.Builder().url("ws://$host:$port").build()
        socket = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(JSONObject().put("type", "hello").put("token", token).toString())
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                val j = JSONObject(text)
                when (j.optString("type")) {
                    "ok" -> connected = true
                    "command" -> onCommand(j.optString("text"))
                }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { connected = false; retry() }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { connected = false; retry() }
        })
    }

    fun sendToPc(text: String): Boolean =
        connected && socket?.send(JSONObject().put("type", "command").put("text", text).toString()) == true

    fun stop() {
        stopped = true
        try { nsd.stopServiceDiscovery(discovery) } catch (_: Exception) {}
        socket?.close(1000, null)
        lock?.release()
    }
}
