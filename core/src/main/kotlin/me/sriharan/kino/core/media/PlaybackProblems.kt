package me.sriharan.kino.core.media

/**
 * What a file or link that won't play says (C-15.2, wiki Reference-Playlist-and-Media §12.4, Windows' libmpv rules):
 * read from libmpv's log while a source loads, and from its end-of-file error. One instance per load ([reset] on each).
 *
 * - `Failed to initialize a decoder for codec '<x>'` (logged once every decoder, hardware and software, has failed)
 *   names the codec at once, as a notice that stays: the rest of the file may still play (no sound, or no picture).
 * - `Could not open codec` is only remembered: on Android a hardware decoder that won't open logs it and libmpv then
 *   falls back to software (`Falling back to software decoding`), so it counts only if the file then fails.
 * - The end-of-file error: the codec if one was named, else what libmpv's error says, with what to do.
 */
class PlaybackProblems {
    private var codec: String? = null
    private var openFailed = false
    private var outputFailed = false

    /** A new source starts loading. */
    fun reset() {
        codec = null
        openFailed = false
        outputFailed = false
    }

    /**
     * One log line ([prefix] is libmpv's module, `vd` or `ad` for the video or audio decoder). Returns a notice to show
     * now, or null.
     */
    fun onLog(prefix: String?, text: String): String? {
        FAILED_DECODER.find(text)?.let { m ->
            val name = codecName(m.groupValues[1])
            val message = codecMessage(name, prefix)
            codec = message
            return message
        }
        if (text.contains("Could not open codec", ignoreCase = true)) openFailed = true
        // The picture's output couldn't start (no surface yet, the GPU refused): not the file's fault (docs §13.9).
        if (text.contains("selected video_out", ignoreCase = true) || text.contains("suitable GPU context", ignoreCase = true)) outputFailed = true
        if (text.contains("Falling back to software decoding", ignoreCase = true)) openFailed = false
        return null
    }

    /** The message for a load that ended with libmpv's [error] (a negative mpv error code). */
    fun endFile(isLink: Boolean, error: Int): String {
        codec?.let { return it }
        if (outputFailed) return OUTPUT_FAILED
        if (openFailed) return OPEN_FAILED
        if (isLink) return LINK_FAILED
        return when (error) {
            MPV_ERROR_UNKNOWN_FORMAT -> "Kino doesn't recognise this file's format: it may not be a video, or it may be damaged. Try another copy of the file."
            MPV_ERROR_NOTHING_TO_PLAY -> "This file has no picture or sound Kino can play. Try another copy of the file."
            MPV_ERROR_LOADING_FAILED -> "This file couldn't be opened. Try another copy of it."
            else -> "This file couldn't be played (${errorString(error)}). Try another copy of it."
        }
    }

    companion object {
        private val FAILED_DECODER = Regex("Failed to initialize a decoder for codec '([^']+)'")

        const val MPV_ERROR_LOADING_FAILED = -13
        const val MPV_ERROR_NOTHING_TO_PLAY = -16
        const val MPV_ERROR_UNKNOWN_FORMAT = -17

        const val OUTPUT_FAILED = "Kino couldn't show the picture on this device just now. Open the file again; if it keeps happening, restart Kino."
        const val OPEN_FAILED = "A codec in this file couldn't be opened. Try another copy of the file."

        /** The web's text for a link that won't play (its linkProblem; C-14.11). */
        const val LINK_FAILED = "This link didn't play here. The server may refuse it (private, expired, or blocked on your network), " +
            "or it may be a web page rather than a video file."

        /** Windows' text, with "this device" for "this PC"; the decoder's module says whether it is the sound or the picture. */
        fun codecMessage(name: String, prefix: String?): String {
            val what = when (prefix) {
                "vd" -> "This file's picture uses"
                "ad" -> "This file's sound uses"
                else -> "This file uses"
            }
            return "$what the $name codec, which Kino can't decode on this device. Try another copy of the file."
        }

        /** FFmpeg's codec names as people know them; others as they are. */
        fun codecName(ffmpeg: String): String = when (ffmpeg.lowercase()) {
            "h264" -> "H.264"
            "hevc" -> "HEVC (H.265)"
            "av1" -> "AV1"
            "vp8" -> "VP8"
            "vp9" -> "VP9"
            "mpeg2video" -> "MPEG-2"
            "mpeg4" -> "MPEG-4"
            "vc1" -> "VC-1"
            "wmv3" -> "WMV 9"
            "prores" -> "ProRes"
            "aac" -> "AAC"
            "ac3" -> "AC-3 (Dolby Digital)"
            "eac3" -> "E-AC-3 (Dolby Digital Plus)"
            "truehd" -> "Dolby TrueHD"
            "mlp" -> "MLP"
            "dts", "dca" -> "DTS"
            "flac" -> "FLAC"
            "opus" -> "Opus"
            "vorbis" -> "Vorbis"
            "mp3" -> "MP3"
            "alac" -> "ALAC"
            else -> ffmpeg
        }

        /** libmpv's `mpv_error_string` for its error codes (client.h). */
        fun errorString(error: Int): String = when (error) {
            -1 -> "event queue full"
            -2 -> "memory allocation failed"
            -3 -> "core not initialized"
            -4 -> "invalid parameter"
            -5 -> "option not found"
            -6 -> "unsupported format for accessing option"
            -7 -> "error setting option"
            -8 -> "property not found"
            -9 -> "unsupported format for accessing property"
            -10 -> "property unavailable"
            -11 -> "error accessing property"
            -12 -> "error running command"
            -13 -> "loading failed"
            -14 -> "audio output initialization failed"
            -15 -> "video output initialization failed"
            -16 -> "no audio or video data played"
            -17 -> "unrecognized file format"
            -18 -> "not supported"
            -19 -> "operation not implemented"
            else -> "error $error"
        }
    }
}
