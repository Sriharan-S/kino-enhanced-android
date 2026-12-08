package me.sriharan.kino.core.updates

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import me.sriharan.kino.core.net.fetch
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

/** Why an update couldn't be downloaded or installed; the message is a sentence for the user. */
class UpdateException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * The in-app updater's platform-neutral half (the Windows client's Updater.cs): picks this device's file from a
 * release, downloads it from the repository's releases only, and checks it against the release's SHA256SUMS.txt.
 * Installing it is the platform's job (Android: a PackageInstaller session).
 */
object Updater {
    const val SUMS_NAME = "SHA256SUMS.txt"

    /** A download that gets no data for this long fails (rather than hanging on a dead connection). */
    val STALL_TIMEOUT: Duration = 30.seconds

    /** The processor types Android releases are built for (the release workflow's APKs). */
    val ANDROID_ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

    /** The release file for one processor type: "Kino-0.2.0-arm64-v8a.apk", or null for a type there's no APK for. */
    fun apkName(version: String, abi: String): String? = if (abi in ANDROID_ABIS) "Kino-$version-$abi.apk" else null

    /**
     * The APK this device updates from: the first of its [supportedAbis] (Android's Build.SUPPORTED_ABIS, most
     * preferred first) that the release carries, or null.
     */
    fun apkFor(release: Updates.Release, supportedAbis: List<String>): String? =
        supportedAbis.firstNotNullOfOrNull { abi -> apkName(release.version, abi)?.takeIf { release.find(it) != null } }

    /** Only files attached to this repository's releases are downloaded (GitHub then redirects to its storage). */
    fun isTrustedUrl(url: String, repository: String): Boolean {
        val u = url.toHttpUrlOrNull() ?: return false
        return u.isHttps && u.port == HttpUrl.defaultPort(u.scheme) && u.username.isEmpty() && u.password.isEmpty() &&
            u.host.equals("github.com", ignoreCase = true) &&
            u.encodedPath.startsWith("/$repository/releases/download/", ignoreCase = true)
    }

    /** Reads "hash  name" lines (sha256sum's format; "hash *name" too). Names are matched without case. */
    fun parseSums(text: String): Map<String, String> {
        val sums = sortedMapOf<String, String>(String.CASE_INSENSITIVE_ORDER)
        for (raw in text.split('\n')) {
            val line = raw.trim()
            val space = line.indexOf(' ')
            if (space != 64) continue
            val hash = line.substring(0, 64).lowercase()
            if (!hash.all { it in '0'..'9' || it in 'a'..'f' }) continue
            val name = line.substring(space).trimStart(' ', '*')
            if (name.isNotEmpty()) sums[name] = hash
        }
        return sums
    }

    /** Release notes as plain text for a dialog: no Markdown marks, bullets as "•", at most 4000 characters. */
    fun plainNotes(markdown: String): String {
        val sb = StringBuilder()
        for (raw in markdown.replace("\r", "").split('\n')) {
            var line = raw.trimEnd()
            val trimmed = line.trimStart()
            if (trimmed.startsWith('#')) line = trimmed.trimStart('#').trim()
            else if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) {
                line = " ".repeat(minOf(line.length - trimmed.length, 8)) + "• " + trimmed.substring(2)
            }
            line = line.replace("**", "").replace("`", "")
            sb.append(line).append('\n')
        }
        var text = Regex("\\n{3,}").replace(sb.toString(), "\n\n").trim()
        text = Regex("\\[([^\\]]+)\\]\\([^)]+\\)").replace(text, "$1") // [text](link) → text
        return if (text.length <= 4000) text else text.substring(0, 4000).trimEnd() + "…"
    }

    const val CONNECTION_FAILED = "Couldn't download the update. Check your connection and try again."
    const val STALLED = "The download stopped. Check your connection and try again."
    const val CHECKSUM_MISMATCH = "The downloaded file doesn't match the release's checksum, so it wasn't used. Try again."

    /**
     * Downloads [assetName] of [release] into [folder] (as "<name>.part" until checked) and checks its SHA-256 against
     * the release's checksums. Returns the file. Throws [UpdateException] (or CancellationException). [progress] is
     * called with 0..1, from a background thread.
     */
    suspend fun download(
        http: OkHttpClient,
        release: Updates.Release,
        assetName: String,
        folder: File,
        repository: String,
        progress: ((Double) -> Unit)? = null,
        stallTimeout: Duration = STALL_TIMEOUT,
    ): File {
        val asset = release.find(assetName) ?: throw UpdateException("This release has no $assetName.")
        val sumsAsset = release.find(SUMS_NAME) ?: throw UpdateException("This release has no checksums, so it can't be checked.")
        if (!isTrustedUrl(asset.url, repository) || !isTrustedUrl(sumsAsset.url, repository)) {
            throw UpdateException("The release's download links aren't on Kino's release page.")
        }
        // No limit on the whole call (an APK takes a while); a read that waits longer than the stall timeout fails.
        val client = http.newBuilder().callTimeout(java.time.Duration.ZERO).readTimeout(stallTimeout.toJavaDuration()).build()

        val sums = try {
            client.fetch(Request.Builder().url(sumsAsset.url).build())
        } catch (e: IOException) {
            throw UpdateException(CONNECTION_FAILED, e)
        }
        if (!sums.isSuccessful) throw UpdateException(refused(sums.code))
        val expected = parseSums(sums.text)[assetName] ?: throw UpdateException("The release's checksums don't list $assetName.")

        val file = File(folder, assetName)
        val partial = File(folder, "$assetName.part")
        try {
            val call = client.newCall(Request.Builder().url(asset.url).build())
            val actual = call.blocking { receive(call, partial, asset.size, progress) }
            if (actual != expected) throw UpdateException(CHECKSUM_MISMATCH)
            try {
                Files.move(partial.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (e: IOException) {
                throw UpdateException("Couldn't save the update: ${e.message}", e)
            }
            return file
        } finally {
            partial.delete()
        }
    }

    /** Streams the response into [partial]; returns its SHA-256 (lower-case hex). Runs on a background thread. */
    private fun receive(call: Call, partial: File, size: Long, progress: ((Double) -> Unit)?): String {
        fun network(e: IOException): Exception = when {
            call.isCanceled() -> CancellationException("cancelled")
            e is SocketTimeoutException -> UpdateException(STALLED, e)
            else -> UpdateException(CONNECTION_FAILED, e)
        }
        val response = try { call.execute() } catch (e: IOException) { throw network(e) }
        response.use { res ->
            if (!res.isSuccessful) throw UpdateException(refused(res.code))
            val body = res.body
            val total = body.contentLength().takeIf { it > 0 } ?: size
            val digest = MessageDigest.getInstance("SHA-256")
            val output = try {
                partial.parentFile?.mkdirs()
                FileOutputStream(partial)
            } catch (e: IOException) {
                throw UpdateException("Couldn't save the update: ${e.message}", e)
            }
            output.use { out ->
                val input = body.byteStream()
                val buffer = ByteArray(81920)
                var done = 0L
                var lastReport = -1.0
                while (true) {
                    val n = try { input.read(buffer) } catch (e: IOException) { throw network(e) }
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                    try {
                        out.write(buffer, 0, n)
                    } catch (e: IOException) {
                        throw UpdateException("Couldn't save the update: ${e.message}", e)
                    }
                    done += n
                    if (total > 0) {
                        val fraction = minOf(1.0, done.toDouble() / total)
                        if (fraction - lastReport >= 0.01 || fraction == 1.0) {
                            progress?.invoke(fraction)
                            lastReport = fraction
                        }
                    }
                }
            }
            return hex(digest.digest())
        }
    }

    internal fun hex(bytes: ByteArray): String {
        val digits = "0123456789abcdef"
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) sb.append(digits[(b.toInt() shr 4) and 0xF]).append(digits[b.toInt() and 0xF])
        return sb.toString()
    }

    /** Runs blocking work with [this] call on a background thread; cancelling the coroutine cancels the call. */
    private suspend fun <T> Call.blocking(work: () -> T): T = coroutineScope {
        val result = async(Dispatchers.IO) { work() }
        try {
            result.await()
        } catch (e: CancellationException) {
            cancel()
            throw e
        }
    }

    /** A refusal names the answer: a firewall or proxy that blocks GitHub's files answers 403. */
    internal fun refused(status: Int): String =
        "Couldn't download the update: the server answered $status" +
            (if (status == 403) " (blocked; a firewall or proxy on this network may not allow GitHub downloads)" else "") + "."
}
