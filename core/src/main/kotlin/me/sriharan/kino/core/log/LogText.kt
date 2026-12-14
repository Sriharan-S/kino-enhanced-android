package me.sriharan.kino.core.log

import java.net.URI
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A log line's level (Windows' `LogLevel`). */
enum class LogLevel(val tag: String) { DEBUG("DEBUG"), INFO("INFO "), WARN("WARN "), ERROR("ERROR"), FATAL("FATAL") }

/**
 * How the run's log file writes its lines, and what never reaches it (a port of Windows 0.6.1's `LogText`, wiki
 * Reference-Subtitles-View-and-Storage §8.2a): secret query values in links, invite codes in theatre paths, secret JSON
 * fields, `Bearer` values, and any extra secret registered with [addSecret] (the GIPHY key). Chat text never comes here
 * (the diagnostics ring doesn't record it); people's names are left out by the ring too.
 */
object LogText {
    /** Query values that are secrets in links (signed URLs, Drive's confirm form, API keys); `id` is kept. */
    val SECRET_PARAMS = listOf("at", "token", "key", "sig", "signature", "password", "uuid", "api_key", "access_token", "auth", "claim", "confirm")

    private val secretQuery = Regex("""(?i)([?&;](?:${SECRET_PARAMS.joinToString("|")})=)[^&#\s"']+""")

    /** Invite codes in theatre paths (/screens/CODE/…, /resolve/CODE) and kino://join/theatre/CODE, /join/theatre/CODE. */
    private val codeInPath = Regex("""(?i)(/screens/|/resolve/|kino://join/[^/\s]+/|/join/[^/\s]+/)[A-Za-z0-9-]{3,}""")

    /** An invite link's fragment (`/join#theatre/CODE`). */
    private val joinFragment = Regex("""(?i)(/join#)[^\s"']+""")

    /** JSON fields that hold a secret or an invite code ("code":"7K3QXM", "token":"…"). */
    private val secretJson = Regex("""(?i)("(?:code|token|claim|password|key|signature)"\s*:\s*")[^"]*(")""")

    private val bearer = Regex("""(?i)\b(Bearer|Authorization:?)\s+[A-Za-z0-9._~+/=-]{8,}""")

    /** Cookie headers (a Drive download sets some). */
    private val cookie = Regex("""(?i)\b((?:Set-)?Cookie:?)\s*[^\r\n]+""")

    /** YouTube's stream and caption links: signed and naming the viewer's address, so their whole query goes. */
    private val youTubeStream =
        Regex("""(?i)(https?://[^\s/"'?]*(?:googlevideo\.com|youtube\.com/api/timedtext|youtube\.com/api/manifest)[^\s?"']*)\?[^\s"';,]*""")

    private val secrets = mutableSetOf<String>()

    /** A value that must never be written (the GIPHY key built into the app); at least 8 characters. */
    fun addSecret(value: String?) {
        val v = value?.trim().orEmpty()
        if (v.length >= 8) synchronized(secrets) { secrets += v }
    }

    /** Removes what must never be in the log from a line. */
    fun scrub(text: String): String {
        var t = text
        synchronized(secrets) { for (s in secrets) if (t.contains(s)) t = t.replace(s, "***") }
        if (t.contains('?') && (t.contains("googlevideo", true) || t.contains("youtube.com/api/", true))) t = youTubeStream.replace(t, "$1?…")
        if (t.contains('=')) t = secretQuery.replace(t, "$1***")
        if (t.contains('/')) {
            t = codeInPath.replace(t, "$1***")
            t = joinFragment.replace(t, "$1***")
        }
        if (t.contains('"')) t = secretJson.replace(t, "$1***$2")
        if (t.contains("earer") || t.contains("uthorization")) t = bearer.replace(t, "$1 ***")
        if (t.contains("ookie", ignoreCase = true)) t = cookie.replace(t, "$1 ***")
        return t
    }

    /** Just a link's scheme, host and path (no query at all), or "a link". */
    fun hostAndPath(url: String?): String {
        val u = parse(url) ?: return "a link"
        return scrub("${u.scheme}://${u.host}${u.rawPath ?: ""}")
    }

    /**
     * A link as the log shows it: scheme, host, port, path and the query with secret values replaced by `***`; user
     * name and password dropped. Something that isn't a link is "a file (.mkv)".
     */
    fun url(pathOrUrl: String?): String {
        if (pathOrUrl.isNullOrEmpty()) return "(none)"
        if (!pathOrUrl.contains("://")) {
            val ext = pathOrUrl.substringAfterLast('/').substringAfterLast('.', "").lowercase(Locale.ROOT)
            return "a file (${if (ext.isEmpty() || ext.length > 6) "no extension" else ".$ext"})"
        }
        if (pathOrUrl.startsWith("content://") || pathOrUrl.startsWith("file://")) {
            val ext = pathOrUrl.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").lowercase(Locale.ROOT)
            return "a file (${if (ext.isEmpty() || ext.length > 6) "no extension" else ".$ext"})"
        }
        val u = parse(pathOrUrl) ?: return "a link that isn't valid"
        val sb = StringBuilder().append(u.scheme).append("://").append(u.host)
        if (u.port != -1) sb.append(':').append(u.port)
        sb.append(u.rawPath ?: "")
        val q = u.rawQuery
        if (!q.isNullOrEmpty()) {
            sb.append('?').append(
                q.split('&').joinToString("&") { p ->
                    val eq = p.indexOf('=')
                    val k = if (eq < 0) p else p.substring(0, eq)
                    if (eq >= 0 && SECRET_PARAMS.any { it.equals(k, true) }) "$k=***" else p
                },
            )
        }
        return scrub(sb.toString())
    }

    /** Just where a link goes (its host), or "a file". */
    fun host(pathOrUrl: String?): String = parse(pathOrUrl)?.host?.takeIf { pathOrUrl!!.startsWith("http") } ?: "a file"

    private fun parse(url: String?): URI? = runCatching { URI(url!!.trim()) }.getOrNull()?.takeIf { it.scheme != null && it.host != null }

    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)

    /** "2026-12-13T10:15:42.123Z +05:30 WARN  player   text" (UTC with the local offset; one line, scrubbed). */
    fun line(now: OffsetDateTime, level: LogLevel, area: String, text: String): String {
        val offset = now.offset.totalSeconds
        val zone = String.format(Locale.ROOT, "%s%02d:%02d", if (offset < 0) "-" else "+", Math.abs(offset) / 3600, Math.abs(offset) / 60 % 60)
        val body = scrub(text).replace("\r\n", "\n").replace("\r", "\n").replace("\n", "\n    ")
        return "${stamp.format(now.toInstant())} $zone ${level.tag} ${area.padEnd(8)} $body"
    }

    /** A throwable with its causes and stack, as one multi-line text. */
    fun exception(e: Throwable): String = runCatching { e.stackTraceToString() }.getOrElse { "${e.javaClass.name}: ${e.message}" }

    /**
     * A row or menu item's words for the log with each of [names] (a person's or a role's name) replaced by "…", longest
     * first; at most 60 characters (Windows 0.6.2).
     */
    fun redact(text: String?, names: Iterable<String?>): String {
        var s = text ?: ""
        for (n in names.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.distinct().sortedByDescending { it.length }) {
            s = s.replace(n, "…", ignoreCase = true)
        }
        return if (s.length > 60) s.take(60) + "…" else s
    }
}
