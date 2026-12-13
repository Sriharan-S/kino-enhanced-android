package me.sriharan.kino.core.media

import java.util.Locale

/**
 * Choosing what libmpv plays for a YouTube item (docs §15.6; Android's port of yt-dlp's
 * `bv*[height<=H]+ba/b[height<=H]/wv*+ba/w`), from the streams the extractor found. Pure, so it is unit-tested.
 */
object YouTubeStreams {
    /** A picture stream: [videoOnly] DASH streams need an audio stream beside them; muxed ones carry their own. */
    data class Video(val url: String, val height: Int, val codec: String?, val bitrate: Int, val fps: Int, val videoOnly: Boolean)

    /** A sound stream of one audio track (language). [trackId] is null when the video has one track only. */
    data class Audio(
        val url: String,
        val bitrate: Int,
        val codec: String?,
        val trackId: String? = null,
        val trackName: String? = null,
        val lang: String? = null,
        val original: Boolean = false,
    )

    /** A caption track: the uploader's, or YouTube's automatic captions ([auto]). */
    data class Caption(val url: String, val lang: String, val name: String, val auto: Boolean)

    /** What to load: the picture, the sound tracks (the first is the default) and the captions in their order. */
    data class Selection(val video: Video, val audio: List<Audio>, val captions: List<Caption>) {
        /** Heights the video has (for the viewer's quality choice), highest first. */
        var heights: List<Int> = emptyList()
            internal set
    }

    /**
     * Codec order among streams of the same height: H.264 first (every phone decodes it in hardware; YouTube offers it
     * up to 1080p), then VP9 (hardware on most phones since 2015; the only codec YouTube has above 1080p besides AV1),
     * then AV1 (hardware only on recent phones; libmpv's software decoder is slow on older ones), then anything else.
     */
    fun codecRank(codec: String?): Int {
        val c = codec?.lowercase(Locale.ROOT) ?: return 4
        return when {
            c.startsWith("avc") || c.startsWith("h264") -> 0
            c.startsWith("vp9") || c.startsWith("vp09") -> 1
            c.startsWith("av01") || c.startsWith("av1") -> 2
            else -> 3
        }
    }

    /**
     * The best picture at most [cap] tall: the tallest such height, then the codec order, then at most 60 fps, then the
     * higher bitrate; video-only (DASH) before muxed at the same height. Nothing that small: the smallest there is.
     */
    fun pickVideo(videos: List<Video>, cap: Int): Video? {
        if (videos.isEmpty()) return null
        val order = compareByDescending<Video> { it.height }
            .thenBy { codecRank(it.codec) }
            .thenBy { if (it.fps > 60) 1 else 0 }
            .thenBy { if (it.videoOnly) 0 else 1 }
            .thenByDescending { it.bitrate }
        val fits = videos.filter { it.height in 1..cap }
        if (fits.isNotEmpty()) return fits.sortedWith(order).first()
        val smallest = videos.minOf { if (it.height > 0) it.height else Int.MAX_VALUE }
        return videos.filter { it.height == smallest || smallest == Int.MAX_VALUE }.sortedWith(order).first()
    }

    /**
     * One sound stream per audio track (the best bitrate; AAC before Opus at equal bitrate), the default first: the
     * track YouTube marks as original, else the first. At most [max] tracks.
     */
    fun pickAudio(audios: List<Audio>, max: Int = 8): List<Audio> {
        val perTrack = audios.groupBy { it.trackId }.values.map { group ->
            group.sortedWith(compareByDescending<Audio> { it.bitrate }.thenBy { if (it.codec?.startsWith("mp4a") == true) 0 else 1 }).first()
        }
        val default = perTrack.firstOrNull { it.original } ?: perTrack.firstOrNull() ?: return emptyList()
        return (listOf(default) + perTrack.filter { it !== default }).take(max)
    }

    /**
     * The captions in the Subtitles list: the uploader's first (in YouTube's order), then the automatic captions in the
     * video's own language ([videoLang], else every automatic one, which YouTube lists only in that language), titled
     * "{language} (auto-generated)". Machine translations are never listed (the extractor doesn't return them).
     */
    fun pickCaptions(captions: List<Caption>, videoLang: String?): List<Caption> {
        val own = captions.filter { !it.auto }
        val primary = videoLang?.let(::primaryLang)
        val auto = captions.filter { it.auto }.let { a ->
            if (primary == null) a else a.filter { primaryLang(it.lang) == primary }.ifEmpty { a }
        }.map { c -> c.copy(name = autoName(c.name)) }
        return (own + auto).distinctBy { it.url }
    }

    /** A language tag's primary subtag (`en-US` → `en`), lower case; none for `und`. */
    private fun primaryLang(tag: String): String? =
        tag.trim().lowercase(Locale.ROOT).split('-', '_').firstOrNull()?.takeIf { it.isNotEmpty() && it != "und" }

    /** A caption's timedtext address asking for WebVTT (YouTube lists TTML, which libmpv can't read). */
    fun asWebVtt(url: String): String =
        if (Regex("[?&]fmt=").containsMatchIn(url)) url.replace(Regex("([?&]fmt=)[^&]*"), "$1vtt") else url + (if ('?' in url) "&" else "?") + "fmt=vtt"

    /** "English (auto-generated)": YouTube's own name without its own "(auto-generated)" suffix, then Kino's. */
    fun autoName(name: String): String = name.replace(Regex("\\s*\\(auto-generated\\)\\s*$", RegexOption.IGNORE_CASE), "").trim() + " (auto-generated)"

    /**
     * The whole choice: the picture for [cap]; for a video-only picture the audio tracks beside it (a muxed picture
     * carries its own sound, so none are added); the captions. Null when there is no picture at all.
     */
    fun select(videos: List<Video>, audios: List<Audio>, captions: List<Caption>, cap: Int, videoLang: String?): Selection? {
        // Muxed streams count only when no video-only stream with sound beside it exists (yt-dlp's `/b[height<=H]` branch).
        val usable = if (audios.isEmpty()) videos.filter { !it.videoOnly } else videos
        val video = pickVideo(usable, cap) ?: return null
        val sound = if (video.videoOnly) pickAudio(audios) else emptyList()
        return Selection(video, sound, pickCaptions(captions, videoLang)).also {
            it.heights = usable.map(Video::height).filter { h -> h > 0 }.distinct().sortedDescending()
        }
    }
}

