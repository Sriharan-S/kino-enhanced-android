package me.sriharan.kino.core.chat

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import me.sriharan.kino.core.net.HttpStatusException
import me.sriharan.kino.core.net.escapeDataString
import me.sriharan.kino.core.net.fetch
import me.sriharan.kino.core.protocol.Gif
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

/** One search result: a small preview to show in the picker, and the GIF to send. */
data class GifResult(val previewUrl: String, val gif: Gif)

/** GIPHY answered 401 or 403: it didn't accept the API key. */
class GiphyKeyRejectedException(val status: Int) : IOException("GIPHY didn't accept that API key ($status)")

/**
 * GIF search via the GIPHY API, called directly by the client: GIF traffic never touches the theatre (spec §18, §20;
 * wiki Reference-Chat-and-Notices §5). The key is the build's (the app's `BuildConfig.GIPHY_API_KEY`); it never goes into
 * a log or an error message. Port of the Windows `GiphyClient`.
 *
 * Throws [GiphyKeyRejectedException] for 401/403, [HttpStatusException] for any other failing status, [IOException]
 * when GIPHY can't be reached and `SerializationException` (an [IllegalArgumentException]) for a body it can't read.
 */
class GiphyClient(private val apiKey: String, private val http: OkHttpClient = giphyHttp) {
    suspend fun trending(limit: Int = LIMIT): List<GifResult> =
        query("trending?api_key=${escapeDataString(apiKey)}&limit=$limit&rating=pg-13")

    suspend fun search(query: String, limit: Int = LIMIT): List<GifResult> =
        query("search?api_key=${escapeDataString(apiKey)}&q=${escapeDataString(query)}&limit=$limit&rating=pg-13&lang=en")

    /** Trending when the trimmed query is empty, as both clients do. */
    suspend fun find(query: String): List<GifResult> = query.trim().let { if (it.isEmpty()) trending() else search(it) }

    private suspend fun query(relative: String): List<GifResult> {
        val r = http.fetch(Request.Builder().url(BASE + relative).build())
        if (r.code == 401 || r.code == 403) throw GiphyKeyRejectedException(r.code)
        return parse(r.ensureSuccess().text)
    }

    @Serializable
    internal data class Response(val data: List<Datum>? = null)

    @Serializable
    internal data class Datum(val title: String? = null, val images: Images? = null)

    @Serializable
    internal data class Images(
        @SerialName("fixed_height") val fixedHeight: Rendition? = null,
        @SerialName("fixed_width") val fixedWidth: Rendition? = null,
        @SerialName("fixed_width_small") val fixedWidthSmall: Rendition? = null,
        val original: Rendition? = null,
    )

    @Serializable
    internal data class Rendition(val url: String? = null, val width: String? = null, val height: String? = null)

    companion object {
        private const val BASE = "https://api.giphy.com/v1/gifs/"

        /** 24 results per query, as both clients (§1). */
        const val LIMIT = 24

        /** The theatre's limit for a GIF title (`theatre/src/protocol.ts`). */
        const val MAX_TITLE_LENGTH = 100

        /** A client built without one waits 8 s per call, as Windows' `GiphyClient`. */
        private val giphyHttp: OkHttpClient by lazy { OkHttpClient.Builder().callTimeout(8.seconds.toJavaDuration()).build() }

        private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

        fun parse(body: String): List<GifResult> = parse(json.decodeFromString<Response>(body))

        /**
         * Preview: `fixed_width_small`, else `fixed_width`. Sent: `fixed_height`, else `original`. Results without both
         * URLs, or whose GIF isn't on the theatre's allow-list, are skipped (§5.1).
         */
        internal fun parse(response: Response?): List<GifResult> =
            (response?.data ?: emptyList()).mapNotNull { d ->
                val preview = d.images?.fixedWidthSmall ?: d.images?.fixedWidth
                val send = d.images?.fixedHeight ?: d.images?.original
                val previewUrl = preview?.url
                val url = send?.url
                if (previewUrl == null || url == null || !ChatRules.isGifLink(url)) null
                else GifResult(previewUrl, Gif(url, positive(send.width), positive(send.height), cleanTitle(d.title)))
            }

        /** Trimmed, null when empty, cut to 100 characters and trimmed again (§5.1). */
        fun cleanTitle(title: String?): String? {
            val t = (title ?: "").trim()
            if (t.isEmpty()) return null
            return if (t.length > MAX_TITLE_LENGTH) t.take(MAX_TITLE_LENGTH).trimEnd() else t
        }

        private fun positive(s: String?): Int? = s?.toIntOrNull()?.takeIf { it > 0 }
    }
}
