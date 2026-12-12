package me.sriharan.kino.core.media

import java.io.ByteArrayOutputStream
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * The name a playlist item gets (wiki Reference-Playlist-and-Media §13.2; Windows' `LinkName`, the web's
 * `core/link.ts`). A link is named by the server's `Content-Disposition` file name (`filename*`, RFC 5987, first; then
 * `filename`), else the link's last non-empty path segment (decoded), else its host, else "Link". Every name is cleaned
 * (no control characters, white space collapsed, trimmed), at most [MAX_LENGTH] characters, and never empty: the
 * theatre refuses an empty or over-long name.
 */
object LinkName {
    /** The longest name Kino gives a link or a YouTube video (the theatre allows [THEATRE_MAX_LENGTH]). */
    const val MAX_LENGTH = 200

    /** The theatre's own limit (`LIMITS.itemName`). Local file names keep up to this, so matching by name is unchanged. */
    const val THEATRE_MAX_LENGTH = 260

    /** The theatre's longest link (`LIMITS.url`). */
    const val THEATRE_MAX_URL = 2048

    /** Windows' text for a link the theatre would refuse for its length. */
    const val TOO_LONG = "That link is too long (over $THEATRE_MAX_URL characters). Use a shorter link to the video."

    /** The name for [url], from the server's file name if it gave one. A URL that doesn't parse: the text, cleaned. */
    fun forUrl(url: String, serverFileName: String? = null): String {
        clean(serverFileName)?.let { return it }
        // OkHttp parses links leniently (a "|" or "[" in the query doesn't stop it), and only http(s).
        val u = url.trim().toHttpUrlOrNull() ?: return clean(url) ?: "Link"
        return fromPath(u) ?: clean(u.host) ?: "Link"
    }

    /** Any item name made safe to send: cleaned and cut to [maxLength], or [fallback] (cleaned), or "Video". */
    fun safe(name: String?, fallback: String, maxLength: Int = MAX_LENGTH): String =
        clean(name, maxLength) ?: clean(fallback, maxLength) ?: "Video"

    /** The last non-empty path segment, percent-decoded (as written when that isn't valid), or null. */
    private fun fromPath(u: HttpUrl): String? {
        val segment = u.encodedPathSegments.lastOrNull { it.isNotEmpty() } ?: return null
        return clean(percentDecode(segment, Charsets.UTF_8) ?: segment)
    }

    /** No control characters, runs of white space as one space, trimmed, at most [maxLength]; null if nothing is left. */
    fun clean(name: String?, maxLength: Int = MAX_LENGTH): String? {
        if (name == null) return null
        val sb = StringBuilder(minOf(name.length, maxLength + 2))
        var space = false
        for (c in name) {
            if (c.isWhitespace()) {
                space = sb.isNotEmpty()
                continue
            }
            if (c.isISOControl() || c == '​' || c == '﻿') continue
            if (space) sb.append(' ')
            space = false
            sb.append(c)
            if (sb.length >= maxLength) break
        }
        if (sb.length > maxLength) sb.setLength(maxLength)
        if (sb.isNotEmpty() && sb[sb.length - 1].isHighSurrogate()) sb.setLength(sb.length - 1) // never half a character
        val s = sb.toString().trimEnd()
        return s.ifEmpty { null }
    }

    /**
     * The file name in a `Content-Disposition` header: `filename*=UTF-8''…` (RFC 5987, percent-encoded) first, then
     * `filename="…"` (quoted, with `\"` escapes) or a bare `filename=…`. Any folder part is dropped. Null when there is
     * none.
     */
    fun fromContentDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        var plain: String? = null
        var extended: String? = null
        for ((key, value) in parameters(header)) {
            if (key.equals("filename*", ignoreCase = true) && extended == null) extended = decodeExtended(value)
            else if (key.equals("filename", ignoreCase = true) && plain == null) plain = latin1Repair(value)
        }
        var name = if (!extended.isNullOrEmpty()) extended else plain
        if (name.isNullOrBlank()) return null
        val slash = name.lastIndexOfAny(charArrayOf('/', '\\'))
        if (slash >= 0) name = name.substring(slash + 1)
        return name.ifBlank { null }
    }

    /** The header's `key=value` parameters, quoted values unquoted. */
    private fun parameters(header: String): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        var i = 0
        while (i < header.length) {
            val semi = header.indexOf(';', i)
            if (semi < 0) break
            i = semi + 1
            while (i < header.length && (header[i] == ' ' || header[i] == '\t')) i++
            val eq = header.indexOf('=', i)
            if (eq < 0) break
            val key = header.substring(i, eq).trim()
            i = eq + 1
            while (i < header.length && (header[i] == ' ' || header[i] == '\t')) i++
            val value = StringBuilder()
            if (i < header.length && header[i] == '"') {
                i++
                while (i < header.length && header[i] != '"') {
                    if (header[i] == '\\' && i + 1 < header.length) i++
                    value.append(header[i])
                    i++
                }
                i++ // the closing quote
            } else {
                while (i < header.length && header[i] != ';') value.append(header[i++])
            }
            if (key.contains(';') || key.isEmpty()) continue
            out += key to value.toString().trim()
        }
        return out
    }

    /** RFC 5987: `charset'language'percent-encoded`. UTF-8 and ISO-8859-1; null when it can't be read. */
    private fun decodeExtended(value: String): String? {
        val first = value.indexOf('\'')
        val second = if (first < 0) -1 else value.indexOf('\'', first + 1)
        if (second < 0) return null
        val charset = value.substring(0, first).trim()
        val encoded = value.substring(second + 1)
        val cs = when {
            charset.isEmpty() || charset.equals("UTF-8", ignoreCase = true) -> Charsets.UTF_8
            charset.equals("ISO-8859-1", ignoreCase = true) -> Charsets.ISO_8859_1
            else -> return null
        }
        return percentDecode(encoded, cs)
    }

    /** `%XX` escapes as bytes in [charset], other ASCII as itself; null for anything else or bytes [charset] can't read. */
    private fun percentDecode(encoded: String, charset: Charset): String? {
        val bytes = ByteArrayOutputStream(encoded.length)
        var i = 0
        while (i < encoded.length) {
            val c = encoded[i]
            val hex = if (c == '%' && i + 2 < encoded.length) encoded.substring(i + 1, i + 3).takeIf { h -> h.all { it.isLetterOrDigit() } }?.toIntOrNull(16) else null
            when {
                hex != null -> {
                    bytes.write(hex)
                    i += 3
                }
                c.code < 0x80 -> {
                    bytes.write(c.code)
                    i++
                }
                else -> return null
            }
        }
        return strictDecode(bytes.toByteArray(), charset)
    }

    private fun strictDecode(bytes: ByteArray, charset: Charset): String? = try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }

    /**
     * A UTF-8 file name sent raw in `filename="…"` and read as Latin-1 reads as mojibake ("Ã©" for "é"): those
     * characters are read as UTF-8 again when they are valid UTF-8. (OkHttp reads headers as UTF-8, so this matters only
     * for a header read elsewhere; kept for Windows' rule.)
     */
    private fun latin1Repair(value: String): String {
        if (value.none { it.code >= 0x80 } || value.any { it.code > 0xFF }) return value
        return strictDecode(value.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8) ?: value
    }
}
