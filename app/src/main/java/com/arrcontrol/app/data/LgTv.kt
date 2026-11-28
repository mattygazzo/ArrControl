package com.arrcontrol.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/** Minimal LG webOS (SSAP over secure websocket, port 3001) client + Wake-on-LAN. */
object LgTv {
    const val PLEX = "cdp-30"
    const val JELLYFIN = "org.jellyfin.webos"

    private val PERMS = listOf(
        "LAUNCH", "LAUNCH_WEBAPP", "APP_TO_APP", "CLOSE", "TEST_OPEN", "TEST_PROTECTED", "CONTROL_AUDIO",
        "CONTROL_DISPLAY", "CONTROL_INPUT_JOYSTICK", "CONTROL_INPUT_MEDIA_RECORDING", "CONTROL_INPUT_MEDIA_PLAYBACK",
        "CONTROL_INPUT_TV", "CONTROL_POWER", "READ_APP_STATUS", "READ_CURRENT_CHANNEL", "READ_INPUT_DEVICE_LIST",
        "READ_NETWORK_STATE", "READ_RUNNING_APPS", "READ_TV_CHANNEL_LIST", "WRITE_NOTIFICATION_TOAST",
        "READ_POWER_STATE", "READ_COUNTRY_INFO", "READ_SETTINGS", "CONTROL_TV_SCREEN", "CONTROL_TV_STANBY",
        "CONTROL_USER_INFO", "CONTROL_TV_POWER", "CONTROL_WOL",
    )

    private fun registerPayload(key: String?) = buildJsonObject {
        put("forcePairing", false)
        put("pairingType", "PROMPT")
        if (!key.isNullOrBlank()) put("client-key", key)
        putJsonObject("manifest") {
            put("manifestVersion", 1)
            put("appVersion", "1.1")
            putJsonObject("signed") {
                put("appId", "com.lge.test"); put("vendorId", "com.lge"); put("created", "20140509")
                putJsonObject("localizedAppNames") { put("", "LG Remote App") }
                putJsonObject("localizedVendorNames") { put("", "LG Electronics") }
                putJsonArray("permissions") { PERMS.forEach { add(it) } }
                put("serial", "2f930e2d2cfe083771f68e4fe7bb07")
            }
            putJsonArray("permissions") { PERMS.forEach { add(it) } }
        }
    }

    class Session internal constructor(private val ws: WebSocket, private val inbox: Channel<JsonObject>) {
        private var n = 0
        suspend fun request(uri: String, payload: JsonObject? = null): JsonObject {
            val id = "r${++n}"
            ws.send(buildJsonObject { put("type", "request"); put("id", id); put("uri", uri); payload?.let { put("payload", it) } }.toString())
            return withTimeout(10_000) {
                var res: JsonObject? = null
                while (res == null) {
                    val m = inbox.receive()
                    if (m.s("id") != id) continue
                    if (m.s("type") == "error") throw ApiException("TV: ${m.s("error") ?: "errore"}")
                    res = m.obj("payload") ?: JsonObject(emptyMap())
                }
                res
            }
        }
        suspend fun launch(appId: String, params: JsonObject? = null) =
            request("ssap://system.launcher/launch", buildJsonObject { put("id", appId); params?.let { put("params", it) } })
        suspend fun toast(msg: String) = request("ssap://system.notifications/createToast", buildJsonObject { put("message", msg) })
    }

    /**
     * Opens a session. [onKey] receives the client key once the TV accepts the pairing prompt
     * (first time it can take up to [pairWaitMs]).
     */
    suspend fun <T> session(host: String, key: String?, onKey: (String) -> Unit, pairWaitMs: Long = 60_000, block: suspend Session.() -> T): T {
        val inbox = Channel<JsonObject>(Channel.UNLIMITED)
        val client = Http.insecure.newBuilder().connectTimeout(4, TimeUnit.SECONDS).build()
        val ws = client.newWebSocket(Request.Builder().url("wss://${host.trim()}:3001").build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching { JsonFmt.parseToJsonElement(text).o() }.getOrNull()?.let { inbox.trySend(it) }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { inbox.close(t) }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { inbox.close() }
        })
        try {
            ws.send(buildJsonObject { put("type", "register"); put("id", "reg0"); put("payload", registerPayload(key)) }.toString())
            withTimeout(if (key.isNullOrBlank()) pairWaitMs else 12_000) {
                while (true) {
                    val m = inbox.receive()
                    when (m.s("type")) {
                        "registered" -> { m.obj("payload").s("client-key")?.let { if (it != key) onKey(it) }; break }
                        "error" -> throw ApiException("TV: ${m.s("error") ?: "associazione rifiutata"}")
                    }
                }
            }
            return Session(ws, inbox).block()
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw ApiException(if (key.isNullOrBlank()) "TV: associazione non accettata in tempo" else "TV: nessuna risposta")
        } catch (e: kotlinx.coroutines.channels.ClosedReceiveChannelException) {
            throw ApiException("TV non raggiungibile (è accesa?)")
        } catch (e: java.io.IOException) {
            throw ApiException("TV non raggiungibile (è accesa?)")
        } finally {
            ws.close(1000, null)
        }
    }

    /** Wake-on-LAN magic packet (needs "Accendi tramite Wi-Fi/LAN" enabled on the TV). */
    suspend fun wake(mac: String, host: String?) = withContext(Dispatchers.IO) {
        val bytes = mac.split(':', '-', '.').joinToString("").chunked(2).mapNotNull { it.toIntOrNull(16)?.toByte() }
        if (bytes.size != 6) throw ApiException("Indirizzo MAC non valido")
        val packet = ByteArray(6) { 0xFF.toByte() } + (1..16).flatMap { bytes }.toByteArray()
        val targets = mutableListOf("255.255.255.255")
        host?.trim()?.split('.')?.takeIf { it.size == 4 }?.let { targets += it.take(3).joinToString(".") + ".255" }
        DatagramSocket().use { s ->
            s.broadcast = true
            repeat(3) {
                targets.forEach { t -> runCatching { s.send(DatagramPacket(packet, packet.size, InetAddress.getByName(t), 9)) } }
            }
        }
    }

    /** Turns the TV on if needed and opens the media app, showing a toast with the title. */
    suspend fun watch(s: AppSettings, appId: String, title: String, onKey: (String) -> Unit) {
        val key = s.tvKey.ifBlank { null }
        val first = runCatching { session(s.tvHost, key, onKey) { launch(appId); runCatching { toast("▶ $title") } } }
        if (first.isSuccess) return
        if (s.tvMac.isBlank()) throw first.exceptionOrNull()!!
        wake(s.tvMac, s.tvHost)
        var last: Throwable? = first.exceptionOrNull()
        repeat(8) {
            delay(2500)
            val r = runCatching { session(s.tvHost, key, onKey) { launch(appId); runCatching { toast("▶ $title") } } }
            if (r.isSuccess) return
            last = r.exceptionOrNull()
        }
        throw last ?: ApiException("TV non raggiungibile")
    }

    fun appFor(s: AppSettings, mediaUrl: String?): Pair<String, String> = when {
        s.tvApp == "plex" -> PLEX to "Plex"
        s.tvApp == "jellyfin" -> JELLYFIN to "Jellyfin"
        mediaUrl?.contains("plex", ignoreCase = true) == true -> PLEX to "Plex"
        mediaUrl != null -> JELLYFIN to "Jellyfin"
        else -> PLEX to "Plex"
    }
}
