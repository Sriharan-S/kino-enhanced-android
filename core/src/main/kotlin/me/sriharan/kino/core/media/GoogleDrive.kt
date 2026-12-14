package me.sriharan.kino.core.media

import me.sriharan.kino.core.Diag
import me.sriharan.kino.core.log.KinoLog
import me.sriharan.kino.core.log.LogText
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.net.URLDecoder
import java.net.URLEncoder

/** What a Google Drive link turned out to be once its server was asked ([GoogleDrive.classify]). */
enum class DriveOutcome {
    /** The file itself (or nothing against it): add the converted link. */
    FILE,

    /** A sign-in or "request access" page: the file isn't shared with "Anyone with the link". */
    NOT_PUBLIC,

    /** "Quota exceeded" / "Too many users have viewed or downloaded this file recently". */
    DOWNLOAD_LIMIT,

    /** The "can't scan this file for viruses" page, and Kino couldn't confirm the download. */
    VIRUS_SCAN,

    /** The file isn't there (404, or Drive's "doesn't exist" page). */
    NOT_FOUND,

    /** Some other web page instead of the file. */
    WEB_PAGE,
}

/**
 * Google Drive links (Windows 0.6.0/0.6.1, C-14.12; wiki Reference-Playlist-and-Media §4.4): a share link
 * ("…/file/d/<id>/view", "…/preview", "open?id=<id>", "uc?id=<id>&export=download", on drive.google.com or
 * docs.google.com) opens Drive's web page, which no player can play. Kino turns it into Drive's direct download link,
 * `https://drive.usercontent.google.com/download?id=<id>&export=download&confirm=t` (with the `resourcekey` if the share
 * link had one), probes that "as a browser would" ([LinkProbe.userAgentFor]), and shares that link, so every client
 * plays it. When Drive answers with a page instead of the file, [classify] says why in plain words.
 */
object GoogleDrive {
    const val NOT_PUBLIC_TEXT =
        "This Google Drive file isn't public. In Google Drive, share it with \"Anyone with the link\" (Viewer), then add the link again."
    const val DOWNLOAD_LIMIT_TEXT =
        "Google Drive won't serve this file right now (download limit). Try again later, or use a copy of the file somewhere else."
    const val VIRUS_SCAN_TEXT =
        "Google Drive wants a confirmation before it downloads this file (it's too big to scan for viruses), and Kino couldn't confirm it. Try the link again later."
    const val NOT_FOUND_TEXT = "This Google Drive file doesn't exist or was deleted. Check the link."
    const val WEB_PAGE_TEXT =
        "Google Drive answered with a web page instead of the video. Check that the link is to a video file shared with \"Anyone with the link\"."
    const val FOLDER_TEXT = "That's a Google Drive folder. Add a link to one video file in it instead."

    /** The name when Drive gives none. */
    const val FALLBACK_NAME = "Google Drive video"

    /** How much of a page Drive sends back is read to tell why (its title and words are near the start). */
    const val PAGE_BYTES = 64 * 1024

    /** The whole probe's limit for a Drive link (Windows: 6 s). */
    const val TIMEOUT_MS = 6000L

    private val idPattern = Regex("^[A-Za-z0-9_-]{10,200}$")

    /** "/file/d/<id>", also with a "/u/0" account part before it. */
    private val filePath = Regex("^/(?:file/)?(?:u/\\d+/)?(?:file/)?d/([A-Za-z0-9_-]+)(?:/|$)")

    private fun isDriveHost(host: String) = host.equals("drive.google.com", true) || host.equals("docs.google.com", true)

    /** A link on Google Drive's own hosts (the share page or the direct download host). */
    fun isDrive(url: String): Boolean {
        val u = url.trim().toHttpUrlOrNull() ?: return false
        return isDriveHost(u.host) || u.host.equals("drive.usercontent.google.com", true)
    }

    /** A Drive folder link ("…/drive/folders/<id>"), which isn't one file. */
    fun isFolder(url: String): Boolean {
        val u = url.trim().toHttpUrlOrNull() ?: return false
        return isDriveHost(u.host) && u.encodedPath.contains("/folders/")
    }

    /**
     * The direct download link for a Drive share link, or null when [url] isn't a Drive file link (other sites, folders,
     * Docs documents, and the direct host itself, which is used as it is).
     */
    fun directLink(url: String): String? {
        val u = url.trim().toHttpUrlOrNull() ?: return null
        if (!isDriveHost(u.host)) return null
        val query = query(u.encodedQuery)
        val path = u.encodedPath
        val m = filePath.find(path)
        val id = when {
            m != null -> m.groupValues[1]
            path == "/open" || path == "/uc" || path == "/u/0/uc" || path == "/u/0/open" -> query["id"]
            else -> null
        }
        if (id == null || !idPattern.matches(id)) return null
        var link = "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t"
        val key = query["resourcekey"]
        if (!key.isNullOrEmpty()) link += "&resourcekey=${URLEncoder.encode(key, "UTF-8").replace("+", "%20")}"
        return link
    }

    /**
     * What Drive's answer means. A file (or an answer that says nothing) is [DriveOutcome.FILE]; a page is told apart by
     * where it ended up (accounts.google.com is a sign-in) and by its words ([LinkAnswer.page]).
     */
    fun classify(answer: LinkAnswer): DriveOutcome {
        if (answer.kind == LinkKind.REFUSED) {
            return when (answer.status) {
                404, 410 -> DriveOutcome.NOT_FOUND
                401, 403 -> if (answer.page?.let(::isLimitPage) == true) DriveOutcome.DOWNLOAD_LIMIT else DriveOutcome.NOT_PUBLIC
                429 -> DriveOutcome.DOWNLOAD_LIMIT
                else -> DriveOutcome.FILE // something else: libmpv tries, and a failure says why then
            }
        }
        if (answer.kind != LinkKind.WEB_PAGE) return DriveOutcome.FILE
        if (answer.finalUrl?.toHttpUrlOrNull()?.host.equals("accounts.google.com", true)) return DriveOutcome.NOT_PUBLIC
        val page = answer.page ?: ""
        if (isLimitPage(page)) return DriveOutcome.DOWNLOAD_LIMIT
        if (listOf("Virus scan warning", "can't scan this file for viruses", "can&#39;t scan this file for viruses", "scan this file for viruses", "uc-download-link")
                .any { page.contains(it, true) }
        ) return DriveOutcome.VIRUS_SCAN
        if (listOf("accounts.google.com/ServiceLogin", "<title>Sign in", "You need access", "Request access", "you need permission").any { page.contains(it, true) }) {
            return DriveOutcome.NOT_PUBLIC
        }
        if (listOf("does not exist", "doesn't exist", "doesn&#39;t exist").any { page.contains(it, true) }) return DriveOutcome.NOT_FOUND
        return DriveOutcome.WEB_PAGE
    }

    private fun isLimitPage(page: String) =
        listOf("Quota exceeded", "Too many users have viewed or downloaded this file", "download quota", "exceeded the download").any { page.contains(it, true) }

    private val form = Regex(
        "<form\\b[^>]*\\baction\\s*=\\s*[\"'](https://drive\\.usercontent\\.google\\.com/download)[\"'][^>]*>(.*?)</form>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val input = Regex("<input\\b[^>]*>", RegexOption.IGNORE_CASE)

    /**
     * The download link in a virus-scan page's form ("Download anyway"), or null. Drive's page posts to
     * drive.usercontent.google.com/download with hidden id, export, confirm and uuid fields; any attribute order and
     * either quote.
     */
    fun confirmLink(page: String): String? {
        val f = form.find(page) ?: return null
        val pairs = mutableListOf<Pair<String, String>>()
        for (i in input.findAll(f.groupValues[2])) {
            if (!attribute(i.value, "type").equals("hidden", true)) continue
            val name = attribute(i.value, "name")?.takeIf { it.isNotEmpty() } ?: continue
            pairs += htmlDecode(name) to htmlDecode(attribute(i.value, "value") ?: "")
        }
        if (pairs.none { it.first == "id" && idPattern.matches(it.second) }) return null
        return f.groupValues[1] + "?" + pairs.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun attribute(tag: String, name: String): String? {
        val m = Regex("\\b$name\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", RegexOption.IGNORE_CASE).find(tag) ?: return null
        return m.groups[1]?.value ?: m.groups[2]?.value ?: m.groups[3]?.value
    }

    private fun htmlDecode(s: String) = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")

    /** A Drive link resolved: the link to share, what the probe found, and what it means. */
    data class Resolved(val url: String, val answer: LinkAnswer, val outcome: DriveOutcome) {
        /** Why it can't be added, in plain words; null when it can. */
        val problem: String? get() = explain(outcome)
    }

    /**
     * Converts a Drive share link ([directLink]) and probes the direct link (HEAD, then a ranged GET, at most
     * [timeoutMs], reading up to [PAGE_BYTES] of a page). A virus-scan page with a usable "Download anyway" form is
     * followed once. Null when [url] isn't a Drive file link.
     */
    suspend fun resolve(http: OkHttpClient, url: String, timeoutMs: Long = TIMEOUT_MS): Resolved? {
        val direct = directLink(url) ?: return null
        log("share link ${LogText.url(url)} → ${LogText.url(direct)}")
        val answer = LinkProbe.probe(http, direct, timeoutMs, PAGE_BYTES)
        val outcome = classify(answer)
        log("Drive answered: $outcome (${answer.kind}${answer.status?.let { " $it" } ?: ""}, ended at ${LogText.host(answer.finalUrl)})")
        if (outcome == DriveOutcome.VIRUS_SCAN && answer.page != null) {
            val confirm = confirmLink(answer.page)
            if (confirm != null) {
                log("virus-scan page: confirming with ${LogText.url(confirm)}")
                val second = LinkProbe.probe(http, confirm, timeoutMs, PAGE_BYTES)
                val then = classify(second)
                log("after confirming: $then")
                if (then == DriveOutcome.FILE) return Resolved(confirm, second, then)
            } else {
                KinoLog.warn("drive", "a virus-scan page without a form Kino can read")
            }
        }
        return Resolved(direct, answer, outcome)
    }

    private fun log(text: String) = Diag.add("drive", text)

    /** The plain-words reason for an outcome, or null for a file. */
    fun explain(outcome: DriveOutcome): String? = when (outcome) {
        DriveOutcome.NOT_PUBLIC -> NOT_PUBLIC_TEXT
        DriveOutcome.DOWNLOAD_LIMIT -> DOWNLOAD_LIMIT_TEXT
        DriveOutcome.VIRUS_SCAN -> VIRUS_SCAN_TEXT
        DriveOutcome.NOT_FOUND -> NOT_FOUND_TEXT
        DriveOutcome.WEB_PAGE -> WEB_PAGE_TEXT
        DriveOutcome.FILE -> null
    }

    private fun query(encoded: String?): Map<String, String> {
        val d = sortedMapOf<String, String>(String.CASE_INSENSITIVE_ORDER)
        for (part in (encoded ?: "").split('&').filter { it.isNotEmpty() }) {
            val eq = part.indexOf('=')
            val k = if (eq < 0) part else part.substring(0, eq)
            val v = if (eq < 0) "" else part.substring(eq + 1)
            runCatching { URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8") }.getOrNull()?.let { (dk, dv) -> d.putIfAbsent(dk, dv) }
        }
        return d
    }
}
