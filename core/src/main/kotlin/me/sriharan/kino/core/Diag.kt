package me.sriharan.kino.core

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.serializer
import me.sriharan.kino.core.protocol.ProtocolInfo
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.ArrayDeque
import java.util.Locale
import java.util.TreeSet

/**
 * Diagnostics log (roadmap C-19.8), the same format as the web client's: what this device received (anchors, items,
 * playlist, viewer statuses, errors), sent (commands), and did (clock syncs, sync zones, seeks, play, pause, speed,
 * loads, and jumps the player made by itself). Kept in memory only, the last [MAX] entries; it holds no file
 * names (they are replaced by "…"). Saved by the user from Screen settings.
 */
object Diag {
    const val MAX = 3000

    private val lines = ArrayDeque<String>()
    private val startNanos = System.nanoTime()
    private val timestamp = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)

    val count: Int get() = synchronized(lines) { lines.size }

    fun add(kind: String, text: String) {
        val elapsed = (System.nanoTime() - startNanos) / 1e9
        val line = "${timestamp.format(Instant.now())} ${String.format(Locale.ROOT, "%9.3f", elapsed)} ${kind.padEnd(7)} $text"
        synchronized(lines) {
            lines.addLast(line)
            while (lines.size > MAX) lines.removeFirst()
        }
        // Also in the run's log file (Android 0.5.0, as Windows 0.6.1), scrubbed there again.
        me.sriharan.kino.core.log.KinoLog.write(me.sriharan.kino.core.log.LogLevel.INFO, kind.trim(), text)
    }

    fun clear() = synchronized(lines) { lines.clear() }

    /** The log with a header (one "# " line each). */
    fun text(header: Iterable<String>): String {
        val sb = StringBuilder()
        for (h in header) sb.append("# ").append(h).append('\n')
        synchronized(lines) { for (l in lines) sb.append(l).append('\n') }
        return sb.toString()
    }

    /** A value as short JSON, with file and item names replaced by "…". */
    fun short(value: JsonElement?, max: Int = 300): String = truncate(scrub(value ?: JsonNull).toString(), max)

    /** A @Serializable value as short JSON, as [short]; a value with no serializer is shown with toString(). */
    inline fun <reified T> short(value: T, max: Int = 300): String {
        val element = try {
            ProtocolInfo.json.encodeToJsonElement(serializer<T>(), value)
        } catch (e: SerializationException) {
            return truncate(value?.toString() ?: "null", max)
        } catch (e: IllegalArgumentException) {
            return truncate(value?.toString() ?: "null", max)
        }
        return short(element, max)
    }

    @PublishedApi
    internal fun truncate(json: String, max: Int): String = if (json.length <= max) json else json.substring(0, max - 1) + "…"

    /**
     * Fields a log line never shows (C-19.8): names (people and files), chat text, GIF titles and secrets. The same
     * list as the web client (`core/diag.ts`). Matched ignoring case.
     */
    val scrubbedKeys: Set<String> = TreeSet(String.CASE_INSENSITIVE_ORDER).apply {
        addAll(listOf("name", "fileName", "fromName", "by", "text", "title", "password", "claim", "token"))
    }

    private fun scrub(node: JsonElement): JsonElement = when (node) {
        is JsonObject -> JsonObject(node.mapValues { (k, v) -> if (k in scrubbedKeys) JsonPrimitive("…") else scrub(v) })
        is JsonArray -> JsonArray(node.map(::scrub))
        else -> node
    }
}
