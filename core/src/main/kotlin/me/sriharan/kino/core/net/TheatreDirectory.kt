package me.sriharan.kino.core.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import me.sriharan.kino.core.protocol.ProtocolInfo
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** One theatre as listed in `servers.json` (spec §4.2). */
data class TheatreEntry(val id: String, val name: String, val url: String) {
    val uri: HttpUrl get() = url.toHttpUrl()
}

data class DirectoryFile(val version: Int, val theatres: List<TheatreEntry>)

enum class DirectorySource { LIVE, CACHED, BUNDLED, OVERRIDE }

data class TheatreList(val theatres: List<TheatreEntry>, val source: DirectorySource)

/**
 * Loads the theatre list: live `servers.json`, else the last good cached copy, else the list bundled in the app.
 */
object TheatreDirectory {
    const val SUPPORTED_VERSION = 1

    val defaultUrl: HttpUrl = "https://kino.sriharan.me/servers.json".toHttpUrl()

    /** The same file at the directory's old address (the same Worker), tried when the site can't be reached. */
    val fallbackUrl: HttpUrl = "https://kino-directory.srie.workers.dev/servers.json".toHttpUrl()

    /** Used when the directory has never been reachable from this device. */
    val bundled = DirectoryFile(
        1,
        listOf(
            TheatreEntry("aurora", "Aurora", "https://kino-aurora.srie.workers.dev"),
            TheatreEntry("nova", "Nova", "https://kino-nova.sri-me.workers.dev"),
        ),
    )

    /** The cache's file name under the app's data folder (the Windows client's DefaultCachePath). */
    const val CACHE_FILE_NAME = "servers.json"

    fun defaultCacheFile(dataDir: File): File = File(dataDir, CACHE_FILE_NAME)

    suspend fun load(http: OkHttpClient, url: HttpUrl, cacheFile: File): TheatreList = load(http, listOf(url), cacheFile)

    /** Tries each address in turn, then the cache, then the bundled list. */
    suspend fun load(http: OkHttpClient, urls: List<HttpUrl>, cacheFile: File): TheatreList {
        for (url in urls) {
            try {
                val json = http.fetch(Request.Builder().url(url).get().build()).ensureSuccess().text
                val live = parse(json)
                if (live != null) {
                    withContext(Dispatchers.IO) { tryWriteCache(cacheFile, json) }
                    return TheatreList(live.theatres, DirectorySource.LIVE)
                }
            } catch (_: IOException) {
                // Offline, blocked or timed out: try the next address, then the cache.
            }
        }

        try {
            val cached = withContext(Dispatchers.IO) { if (cacheFile.exists()) parse(cacheFile.readText()) else null }
            if (cached != null) return TheatreList(cached.theatres, DirectorySource.CACHED)
        } catch (_: IOException) {
        } catch (_: SecurityException) {
        }

        return TheatreList(bundled.theatres, DirectorySource.BUNDLED)
    }

    /** Parses and validates a directory file. Returns null if it is unusable. */
    fun parse(json: String): DirectoryFile? {
        val file = try {
            read(ProtocolInfo.json.parseToJsonElement(json))
        } catch (_: SerializationException) {
            return null
        } catch (_: BadFile) {
            return null
        }

        if (file == null || file.version != SUPPORTED_VERSION || file.theatres == null) return null

        val valid = file.theatres
            .filter { it != null && !it.id.isNullOrEmpty() && !it.name.isNullOrEmpty() && it.url != null && isAllowedUrl(it.url) }
            .map { TheatreEntry(it!!.id!!, it.name!!, it.url!!) }
            .distinctBy { it.id }
        return if (valid.isEmpty()) null else DirectoryFile(file.version, valid)
    }

    /** HTTPS only, except loopback for local development. */
    fun isAllowedUrl(url: String): Boolean {
        val u = url.toHttpUrlOrNull() ?: return false
        return u.scheme == "https" || (u.scheme == "http" && isLoopback(u.host))
    }

    /** As .NET's Uri.IsLoopback: "localhost", 127.0.0.0/8 or ::1. No DNS lookup. */
    private fun isLoopback(host: String): Boolean {
        if (host.equals("localhost", ignoreCase = true)) return true
        if (host == "::1") return true
        val parts = host.split('.')
        return parts.size == 4 && parts[0] == "127" && parts.all { p -> p.toIntOrNull()?.let { it in 0..255 } == true }
    }

    private fun tryWriteCache(file: File, json: String) {
        try {
            file.absoluteFile.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(json)
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (_: IOException) {
        } catch (_: SecurityException) {
        }
    }

    // ---- Reading, with System.Text.Json's rules (Web defaults) --------------------------------------------------
    // A missing or null field is left unset (and filtered out above); a field of the wrong kind rejects the whole file.

    private class BadFile : Exception()

    private class RawFile(val version: Int, val theatres: List<RawEntry?>?)

    private class RawEntry(val id: String?, val name: String?, val url: String?)

    private fun read(root: JsonElement): RawFile? {
        if (root is JsonNull) return null
        if (root !is JsonObject) throw BadFile()
        val version = when (val v = root.field("version")) {
            null -> 0
            is JsonPrimitive -> if (v.isString) throw BadFile() else v.intOrNull ?: throw BadFile()
            else -> throw BadFile()
        }
        val theatres = when (val t = root.field("theatres")) {
            null, is JsonNull -> null
            is JsonArray -> t.map { e ->
                when (e) {
                    is JsonNull -> null
                    is JsonObject -> RawEntry(e.stringField("id"), e.stringField("name"), e.stringField("url"))
                    else -> throw BadFile()
                }
            }
            else -> throw BadFile()
        }
        return RawFile(version, theatres)
    }

    /** Property names are matched case-insensitively, as JsonSerializerDefaults.Web does. */
    private fun JsonObject.field(name: String): JsonElement? =
        this[name] ?: entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    private fun JsonObject.stringField(name: String): String? = when (val v = field(name)) {
        null, is JsonNull -> null
        is JsonPrimitive -> if (v.isString) v.content else throw BadFile()
        else -> throw BadFile()
    }
}
