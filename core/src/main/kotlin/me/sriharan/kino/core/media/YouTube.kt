package me.sriharan.kino.core.media

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import me.sriharan.kino.core.net.fetch
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

/**
 * YouTube items (wiki Reference-Playlist-and-Media §14). The same link rules as the theatre, Windows and the web: watch,
 * shorts, embed and live links on youtube.com (www., m., music.) and youtu.be, https only, or a bare 11-character id.
 * Port of Windows' `Kino.Core.Media.YouTube`.
 */
object YouTube {
    private val bareId = Regex("^[A-Za-z0-9_-]{11}$")
    private val link = Regex(
        """^https://(?:www\.|m\.|music\.)?(?:youtube\.com/(?:watch\?(?:.*&)?v=|shorts/|embed/|live/)|youtu\.be/)([A-Za-z0-9_-]{11})(?:[?&#/].*)?$""",
    )

    /** The page that hosts the IFrame player in the app: embeds need a real https origin (§14.4). */
    const val PLAYER_PAGE = "https://kino.sriharan.me/yt"

    /** The only origin the player's WebView may show at the top and take messages from. */
    const val PLAYER_ORIGIN = "https://kino.sriharan.me"

    const val INVALID_LINK = "This YouTube link isn't valid."

    /** The 11-character video id, or null if [text] isn't a YouTube video link (§14.1). */
    fun videoId(text: String?): String? {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return null
        if (bareId.matches(t)) return t
        return link.matchEntire(t)?.groupValues?.get(1)
    }

    /** What every client stores as the item's URL. */
    fun watchUrl(videoId: String) = "https://www.youtube.com/watch?v=$videoId"

    fun fallbackTitle(videoId: String) = "YouTube video $videoId"

    /** The IFrame player's error codes in words (Windows' texts, §14.3). */
    fun errorText(code: Int): String = when (code) {
        101, 150 -> "The owner of this YouTube video doesn't allow it to be played in other apps."
        100 -> "This YouTube video is private or no longer available."
        else -> "YouTube couldn't play this video (error $code)."
    }

    @Serializable
    private data class OEmbed(val title: String? = null)

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * The video's title from YouTube's oEmbed endpoint (no API key, §14.2): trimmed and cut to 200 characters; after
     * 10 s, or on any failure, "YouTube video {id}".
     */
    suspend fun title(http: OkHttpClient, videoId: String): String {
        val url = "https://www.youtube.com/oembed".toHttpUrl().newBuilder()
            .addQueryParameter("format", "json")
            .addQueryParameter("url", watchUrl(videoId))
            .build()
        return try {
            val client = http.newBuilder().callTimeout(10.seconds.toJavaDuration()).build()
            val r = client.fetch(Request.Builder().url(url).build())
            if (r.code !in 200..299) return fallbackTitle(videoId)
            json.decodeFromString<OEmbed>(r.text).title?.trim()?.take(200)?.ifEmpty { null } ?: fallbackTitle(videoId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            fallbackTitle(videoId)
        }
    }
}
