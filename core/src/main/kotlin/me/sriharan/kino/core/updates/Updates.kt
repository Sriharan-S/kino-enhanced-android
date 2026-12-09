package me.sriharan.kino.core.updates

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.longOrNull
import me.sriharan.kino.core.net.fetch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Release versions and the update check (the Windows client's Updates.cs). Releases are published on a repository's
 * GitHub Releases page; the newest stable one is "latest" (pre-releases such as 0.2.0-beta.1 never are). The
 * repository is a parameter: Android's is [ANDROID_REPOSITORY].
 */
object Updates {
    const val ANDROID_REPOSITORY = "Sriharan-S/kino-enhanced-android"

    /**
     * Where people are sent for a release (Open download page, Get Kino, What's new without notes): Kino's own download
     * page, on Android's section. Never github.com: downloads go through kino.sriharan.me (wiki
     * Reference-Lobby-and-Screens §17). Release notes are shown in Kino itself.
     */
    const val DOWNLOAD_PAGE = "https://kino.sriharan.me/download#android"

    fun latestReleasePage(repository: String): String = "https://github.com/$repository/releases/latest"

    private fun latestApi(repository: String): String = "https://api.github.com/repos/$repository/releases/latest"

    private fun tagApi(repository: String, version: String): String = "https://api.github.com/repos/$repository/releases/tags/v$version"

    /** A file attached to a release (an APK, the checksums). */
    data class Asset(val name: String, val url: String, val size: Long)

    /** A release: its version, page, notes (the CHANGELOG section, Markdown) and files. */
    data class Release(val version: String, val page: String, val notes: String = "", val assets: List<Asset> = emptyList()) {
        fun find(name: String): Asset? = assets.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }

    /** The result of one check: a newer release, none (up to date), or [failed] (no answer). */
    data class Check(val newer: Release?, val failed: Boolean)

    /** The latest stable release if it is newer than [current], else null. Never throws for network errors. */
    suspend fun newerRelease(http: OkHttpClient, repository: String, current: String): Release? =
        check(http, repository, current).newer

    /** Asks GitHub for the latest stable release. Never throws for network errors ([Check.failed]). */
    suspend fun check(http: OkHttpClient, repository: String, current: String): Check {
        return try {
            val req = Request.Builder()
                .url(latestApi(repository))
                .header("User-Agent", "Kino/$current")
                .header("Accept", "application/vnd.github+json")
                .build()
            val res = http.fetch(req)
            if (res.code == 404) return Check(null, false) // before the first release
            if (!res.isSuccessful) return Check(null, true)
            Check(parse(Json.parseToJsonElement(res.text), current, repository), false)
        } catch (e: IOException) {
            Check(null, true)
        } catch (e: IllegalArgumentException) { // not JSON (SerializationException), or a value of the wrong kind
            Check(null, true)
        } catch (e: IllegalStateException) {
            Check(null, true)
        }
    }

    /**
     * One version's stable release (its notes, for "What's new" after an update), or null: none, a draft or
     * pre-release, or no answer. Never throws for network errors.
     */
    suspend fun release(http: OkHttpClient, repository: String, version: String, current: String = version): Release? {
        return try {
            val req = Request.Builder()
                .url(tagApi(repository, version))
                .header("User-Agent", "Kino/$current")
                .header("Accept", "application/vnd.github+json")
                .build()
            val res = http.fetch(req)
            if (!res.isSuccessful) return null
            parse(Json.parseToJsonElement(res.text), null, repository)?.takeIf { SemVer.compare(it.version, version) == 0 }
        } catch (e: IOException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        } catch (e: IllegalStateException) {
            null
        }
    }

    /** A stable release from GitHub's JSON; with [current], only one newer than it. */
    internal fun parse(release: JsonElement, current: String?, repository: String): Release? {
        val o = release as? JsonObject ?: throw IllegalArgumentException("not an object")
        if (o.bool("draft")) return null
        if (o.bool("prerelease")) return null
        val tag = o.string("tag_name")
        val url = o.string("html_url")
        if (tag == null || SemVer.parse(tag) == null || (current != null && SemVer.compare(tag, current) <= 0)) return null
        val notes = o.string("body") ?: ""
        val assets = mutableListOf<Asset>()
        (o["assets"] as? JsonArray)?.forEach { a ->
            val obj = a as? JsonObject ?: return@forEach
            val name = obj.string("name")
            val link = obj.string("browser_download_url")
            val size = (obj["size"] as? JsonPrimitive)?.longOrNull ?: 0
            if (name != null && link != null && link.toHttpUrlOrNull() != null) assets += Asset(name, link, size)
        }
        val page = url?.takeIf { it.toHttpUrlOrNull() != null } ?: latestReleasePage(repository)
        return Release(tag.trimStart('v', 'V'), page, notes, assets)
    }

    private fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.boolean ?: false

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}

/** Semantic Versioning 2.0 precedence (build metadata ignored). */
data class SemVer(val major: Int, val minor: Int, val patch: Int, val pre: List<String>) {
    companion object {
        fun parse(text: String): SemVer? {
            val s = text.trim().trimStart('v', 'V').split('+')[0]
            val head = s.split('-', limit = 2)
            val nums = head[0].split('.')
            if (nums.size != 3) return null
            val a = nums[0].toIntOrNull() ?: return null
            val b = nums[1].toIntOrNull() ?: return null
            val c = nums[2].toIntOrNull() ?: return null
            return SemVer(a, b, c, if (head.size > 1) head[1].split('.') else emptyList())
        }

        /** Negative if a < b. Unparseable versions sort lowest. */
        fun compare(a: String, b: String): Int {
            val x = parse(a)
            val y = parse(b)
            if (x == null || y == null) return (x != null).compareTo(y != null)
            var c = x.major.compareTo(y.major)
            if (c == 0) c = x.minor.compareTo(y.minor)
            if (c == 0) c = x.patch.compareTo(y.patch)
            if (c != 0) return c
            if (x.pre.isEmpty() || y.pre.isEmpty()) return y.pre.size.compareTo(x.pre.size) // a release beats its pre-releases
            for (i in 0 until minOf(x.pre.size, y.pre.size)) {
                val ix = x.pre[i].toIntOrNull()
                val iy = y.pre[i].toIntOrNull()
                c = when {
                    ix != null && iy != null -> ix.compareTo(iy)
                    ix != null -> -1
                    iy != null -> 1
                    else -> x.pre[i].compareTo(y.pre[i])
                }
                if (c != 0) return c
            }
            return x.pre.size.compareTo(y.pre.size)
        }
    }
}
