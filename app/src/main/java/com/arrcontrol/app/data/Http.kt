package com.arrcontrol.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

val JsonFmt = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

// ---- tiny JSON accessors -------------------------------------------------
fun JsonElement?.o(): JsonObject? = this as? JsonObject
fun JsonElement?.a(): List<JsonElement> = (this as? JsonArray) ?: emptyList()
fun JsonObject?.p(k: String): JsonPrimitive? = (this?.get(k) as? JsonPrimitive)?.takeUnless { it is JsonNull }
fun JsonObject?.s(k: String): String? = p(k)?.contentOrNull
fun JsonObject?.i(k: String): Int? = p(k)?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }
fun JsonObject?.l(k: String): Long? = p(k)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
fun JsonObject?.d(k: String): Double? = p(k)?.doubleOrNull
fun JsonObject?.b(k: String): Boolean? = p(k)?.booleanOrNull
fun JsonObject?.obj(k: String): JsonObject? = this?.get(k) as? JsonObject
fun JsonObject?.arr(k: String): List<JsonElement> = (this?.get(k) as? JsonArray) ?: emptyList()

fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

class ApiException(message: String) : Exception(message)

fun friendlyError(e: Throwable): String = when (e) {
    is ApiException -> e.message ?: "Errore"
    is UnknownHostException -> "Host non trovato: controlla l'URL o la VPN"
    is ConnectException -> "Server non raggiungibile"
    is SocketTimeoutException -> "Timeout: il server non risponde"
    is SSLException -> "Errore certificato HTTPS (prova 'Ignora certificato')"
    is IllegalArgumentException -> "URL non valido"
    else -> e.message ?: e.javaClass.simpleName
}

object Http {
    private val trustAll = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }

    val base: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    val insecure: OkHttpClient by lazy {
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(trustAll), SecureRandom()) }
        base.newBuilder()
            .sslSocketFactory(ctx.socketFactory, trustAll)
            .hostnameVerifier { _, _ -> true }
            .build()
    }

    fun client(cfg: ServiceConfig, long: Boolean = false): OkHttpClient {
        val c = if (cfg.insecure) insecure else base
        return if (long) c.newBuilder().readTimeout(150, TimeUnit.SECONDS).build() else c
    }
}

private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

/** Base for the *arr family and Seerr: JSON API with X-Api-Key header. */
abstract class KeyedApi(protected val cfg: ServiceConfig, private val prefix: String) {
    private val client = Http.client(cfg)
    private val longClient by lazy { Http.client(cfg, long = true) }

    private fun url(path: String) = cfg.base + prefix + path

    protected suspend fun get(path: String, long: Boolean = false): JsonElement =
        exec(Request.Builder().url(url(path)).get(), long)

    protected suspend fun post(path: String, body: JsonElement? = null, long: Boolean = false): JsonElement =
        exec(Request.Builder().url(url(path)).post((body?.toString() ?: "{}").toRequestBody(JSON_TYPE)), long)

    protected suspend fun put(path: String, body: JsonElement): JsonElement =
        exec(Request.Builder().url(url(path)).put(body.toString().toRequestBody(JSON_TYPE)))

    protected suspend fun delete(path: String): JsonElement =
        exec(Request.Builder().url(url(path)).delete())

    private suspend fun exec(b: Request.Builder, long: Boolean = false): JsonElement = withContext(Dispatchers.IO) {
        val req = b.header("X-Api-Key", cfg.apiKey).header("Accept", "application/json").build()
        (if (long) longClient else client).newCall(req).execute().use { resp ->
            val txt = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw ApiException(
                    when (resp.code) {
                        401, 403 -> "${cfg.type.label}: API key non valida"
                        404 -> "${cfg.type.label}: endpoint non trovato (URL corretto?)"
                        else -> "${cfg.type.label}: HTTP ${resp.code} ${extractMessage(txt)}"
                    }
                )
            }
            if (txt.isBlank()) JsonNull
            else runCatching { JsonFmt.parseToJsonElement(txt) }.getOrElse {
                throw ApiException("${cfg.type.label}: risposta non valida (è davvero ${cfg.type.label}?)")
            }
        }
    }

    private fun extractMessage(txt: String): String = runCatching {
        val e = JsonFmt.parseToJsonElement(txt)
        (e.o().s("message") ?: e.a().firstOrNull().o().s("errorMessage")).orEmpty()
    }.getOrDefault("").take(160)
}

/** qBittorrent Web API v2 with cookie login. */
class QbitApi(private val cfg: ServiceConfig) {
    private val client = Http.client(cfg)
    @Volatile private var sid: String? = null

    private fun req(path: String) = Request.Builder().url(cfg.base + path)
        .header("Referer", cfg.base + "/")
        .header("Origin", cfg.base)

    private suspend fun login() = withContext(Dispatchers.IO) {
        val body = FormBody.Builder().add("username", cfg.user).add("password", cfg.pass).build()
        client.newCall(req("/api/v2/auth/login").post(body).build()).execute().use { r ->
            val txt = r.body?.string().orEmpty()
            if (r.code == 403) throw ApiException("qBittorrent: IP bloccato per troppi tentativi")
            if (!r.isSuccessful) throw ApiException("qBittorrent: HTTP ${r.code}")
            val cookie = r.headers("Set-Cookie").firstOrNull { it.startsWith("SID=") || it.startsWith("QBT_SID") }
            if (cookie != null) sid = cookie.substringBefore(';')
            else if (txt.trim() != "Ok.") throw ApiException("qBittorrent: utente o password errati")
            else sid = "" // auth bypass for local network
        }
    }

    private suspend fun call(path: String, form: Map<String, String>? = null, retry: Boolean = true): Pair<Int, String> {
        if (sid == null) login()
        val res = withContext(Dispatchers.IO) {
            val b = req(path)
            sid?.takeIf { it.isNotEmpty() }?.let { b.header("Cookie", it) }
            if (form != null) {
                val fb = FormBody.Builder(); form.forEach { (k, v) -> fb.add(k, v) }
                b.post(fb.build() as RequestBody)
            }
            client.newCall(b.build()).execute().use { it.code to (it.body?.string().orEmpty()) }
        }
        if (res.first == 403 && retry) { sid = null; return call(path, form, false) }
        return res
    }

    private suspend fun text(path: String, form: Map<String, String>? = null): String {
        val (code, body) = call(path, form)
        if (code !in 200..299) throw ApiException("qBittorrent: HTTP $code")
        return body
    }

    suspend fun version(): String = text("/api/v2/app/version").trim()

    suspend fun mainData(): QbitData {
        val root = JsonFmt.parseToJsonElement(text("/api/v2/sync/maindata?rid=0")).o()
        val ss = root.obj("server_state")
        val torrents = root.obj("torrents")?.map { (hash, v) -> parseTorrent(hash, v.o()) }.orEmpty()
            .sortedByDescending { it.addedOn }
        return QbitData(
            dl = ss.l("dl_info_speed") ?: 0, up = ss.l("up_info_speed") ?: 0,
            ratio = ss.s("global_ratio")?.toDoubleOrNull() ?: ss.d("global_ratio"),
            freeSpace = ss.l("free_space_on_disk"),
            altSpeed = ss.b("use_alt_speed_limits") ?: false,
            torrents = torrents,
        )
    }

    private fun parseTorrent(hash: String, t: JsonObject?) = Torrent(
        hash = hash, name = t.s("name").orEmpty(), size = t.l("size") ?: t.l("total_size") ?: 0,
        progress = (t.d("progress") ?: 0.0).toFloat(), dlSpeed = t.l("dlspeed") ?: 0, upSpeed = t.l("upspeed") ?: 0,
        eta = t.l("eta") ?: 8640000, state = t.s("state").orEmpty(), seeds = t.i("num_seeds") ?: 0,
        seedsTotal = t.i("num_complete") ?: 0, leechs = t.i("num_leechs") ?: 0, leechsTotal = t.i("num_incomplete") ?: 0,
        ratio = t.d("ratio") ?: 0.0, category = t.s("category").orEmpty(), addedOn = t.l("added_on") ?: 0,
        savePath = t.s("save_path").orEmpty(),
    )

    private suspend fun action(newPath: String, oldPath: String, hashes: String) {
        val (code, _) = call(newPath, mapOf("hashes" to hashes))
        if (code == 404) text(oldPath, mapOf("hashes" to hashes))
        else if (code !in 200..299) throw ApiException("qBittorrent: HTTP $code")
    }

    suspend fun pause(hashes: String) = action("/api/v2/torrents/stop", "/api/v2/torrents/pause", hashes)
    suspend fun resume(hashes: String) = action("/api/v2/torrents/start", "/api/v2/torrents/resume", hashes)
    suspend fun delete(hash: String, files: Boolean) {
        text("/api/v2/torrents/delete", mapOf("hashes" to hash, "deleteFiles" to files.toString()))
    }
    suspend fun toggleAltSpeed() { text("/api/v2/transfer/toggleSpeedLimitsMode", emptyMap()) }
}
