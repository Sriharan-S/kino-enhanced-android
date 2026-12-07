package me.sriharan.kino.core.net

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.sriharan.kino.core.protocol.CreateScreenRequest
import me.sriharan.kino.core.protocol.CreateScreenResponse
import me.sriharan.kino.core.protocol.LobbyResponse
import me.sriharan.kino.core.protocol.ProtocolInfo
import me.sriharan.kino.core.protocol.ResolveResponse
import me.sriharan.kino.core.protocol.SubMeta
import me.sriharan.kino.core.protocol.TheatreInfo
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** HTTP calls to one theatre (protocol §2). */
class TheatreApi(val baseUrl: HttpUrl, http: OkHttpClient? = null) {
    private val http: OkHttpClient = http ?: defaultHttp

    /** `GET /info`. Throws [HttpStatusException] on a non-success status, like HttpClient.GetFromJsonAsync. */
    suspend fun info(): TheatreInfo? =
        ProtocolInfo.json.decodeFromString<TheatreInfo?>(get(url("/info")).ensureSuccess().text)

    /** `GET /lobby`. Throws [HttpStatusException] on a non-success status. */
    suspend fun lobby(): LobbyResponse? =
        ProtocolInfo.json.decodeFromString<LobbyResponse?>(get(url("/lobby")).ensureSuccess().text)

    suspend fun createScreen(req: CreateScreenRequest): CreateScreenResponse {
        val body = ProtocolInfo.json.encodeToString(req).toRequestBody(JSON)
        val res = http.fetch(Request.Builder().url(url("/screens")).post(body).build())
        ensureOk(res)
        return ProtocolInfo.json.decodeFromString<CreateScreenResponse>(res.text)
    }

    /** Null when the theatre doesn't know the code (404). */
    suspend fun resolve(code: String): ResolveResponse? {
        val res = get(url("/resolve/${escapeDataString(code)}"))
        if (res.code == 404) return null
        ensureOk(res)
        return ProtocolInfo.json.decodeFromString<ResolveResponse?>(res.text)
    }

    /** Shares a subtitle file: gzip-compressed, at most 1 MB (spec §17.2). Needs `subtitles.share`. */
    suspend fun uploadSubtitle(code: String, token: String, itemId: String, name: String, format: String, content: ByteArray): SubMeta {
        val gz = gzip(content)
        if (gz.size > MAX_SUBTITLE_BYTES) throw TheatreException(413, "subtitle file is too big (over 1 MB compressed)")
        val url = url(
            "/screens/${escapeDataString(code)}/subs?item=${escapeDataString(itemId)}" +
                "&format=${escapeDataString(format)}&name=${escapeDataString(name)}"
        )
        val req = Request.Builder().url(url).post(gz.toRequestBody(null)).header("Authorization", "Bearer $token").build()
        val res = http.fetch(req)
        ensureOk(res)
        return ProtocolInfo.json.decodeFromString<SubMeta>(res.text)
    }

    /** Downloads and decompresses a shared subtitle file. Members only. */
    suspend fun downloadSubtitle(code: String, token: String, id: String): ByteArray {
        val req = Request.Builder()
            .url(url("/screens/${escapeDataString(code)}/subs/${escapeDataString(id)}"))
            .header("Authorization", "Bearer $token")
            .build()
        val res = http.fetch(req)
        ensureOk(res)
        return GZIPInputStream(res.body.inputStream()).use { it.readBytes() }
    }

    /** The screen's WebSocket address: `wss://` for an https theatre, else `ws://`. */
    fun webSocketUrl(code: String): String {
        val u = url("/screens/${escapeDataString(code)}/ws")
        val s = u.toString()
        return if (u.scheme == "https") "wss" + s.removePrefix("https") else "ws" + s.removePrefix("http")
    }

    private fun url(pathAndQuery: String): HttpUrl =
        baseUrl.resolve(pathAndQuery) ?: throw IllegalArgumentException("bad theatre address: $pathAndQuery")

    private suspend fun get(url: HttpUrl) = http.fetch(Request.Builder().url(url).get().build())

    companion object {
        const val MAX_SUBTITLE_BYTES = 1024 * 1024

        private val JSON = "application/json; charset=utf-8".toMediaType()

        fun gzip(data: ByteArray): ByteArray {
            val ms = ByteArrayOutputStream()
            object : GZIPOutputStream(ms) {
                init {
                    def.setLevel(Deflater.BEST_COMPRESSION)
                }
            }.use { it.write(data) }
            return ms.toByteArray()
        }

        private fun ensureOk(res: HttpResult) {
            if (res.isSuccessful) return
            val body = res.text
            // The theatre answers errors as {"error":{"code","message"}}; anything else (a proxy, a Cloudflare page) as is.
            val root: JsonElement? = try {
                ProtocolInfo.json.parseToJsonElement(body)
            } catch (_: SerializationException) {
                null
            }
            if (root != null) {
                // As System.Text.Json's TryGetProperty: valid JSON that isn't an object throws (see the port notes).
                if (root !is JsonObject) throw IllegalStateException(
                    "The requested operation requires an element of type 'Object', but the target element has type '${kindOf(root)}'."
                )
                val err = root["error"]
                if (err is JsonObject) {
                    val message = err["message"]?.let(::getString)
                    if (!message.isNullOrEmpty()) {
                        val code = err["code"]?.let(::getString)
                        throw TheatreException(res.code, message, code ?: "http_${res.code}")
                    }
                }
            }
            throw TheatreException(res.code, body)
        }

        /** JsonElement.GetString: a string, null for JSON null, else it throws. */
        private fun getString(e: JsonElement): String? = when {
            e is JsonNull -> null
            e is JsonPrimitive && e.isString -> e.content
            else -> throw IllegalStateException(
                "The requested operation requires an element of type 'String', but the target element has type '${kindOf(e)}'."
            )
        }

        private fun kindOf(e: JsonElement): String = when (e) {
            is JsonObject -> "Object"
            is JsonArray -> "Array"
            is JsonNull -> "Null"
            is JsonPrimitive -> when {
                e.isString -> "String"
                e.content == "true" -> "True"
                e.content == "false" -> "False"
                else -> "Number"
            }
        }
    }
}

/** An HTTP error ([status] set) or a WebSocket rejection ([code] set, e.g. "wrong_password"). */
class TheatreException(val status: Int, message: String, val code: String? = null) :
    Exception(if (code == null) "Theatre returned $status: $message" else message)
