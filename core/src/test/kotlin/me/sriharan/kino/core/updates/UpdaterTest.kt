package me.sriharan.kino.core.updates

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import me.sriharan.kino.core.net.Stub
import me.sriharan.kino.core.net.Stub.json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * The Windows client's UpdaterTests, for Android's APKs and repository. The portable-copy tests have no Android
 * counterpart (an APK is installed by Android's PackageInstaller, in the app).
 */
class UpdaterTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val repo = Updates.ANDROID_REPOSITORY
    private val base = "https://github.com/Sriharan-S/kino-enhanced-android/releases/download/v0.2.0/"
    private val apk = "Kino-0.2.0-arm64-v8a.apk"
    private val dir: File get() = File(tmp.root, "updates")

    @Test
    fun each_device_updates_from_its_own_processor_type() {
        assertEquals("Kino-0.2.0-arm64-v8a.apk", Updater.apkName("0.2.0", "arm64-v8a"))
        assertEquals("Kino-0.2.0-x86.apk", Updater.apkName("0.2.0", "x86"))
        assertNull(Updater.apkName("0.2.0", "mips"))

        fun release(vararg abis: String) = Updates.Release(
            "0.2.0", base, "",
            abis.map { Updates.Asset("Kino-0.2.0-$it.apk", "$base/Kino-0.2.0-$it.apk", 1) },
        )
        val all = release(*Updater.ANDROID_ABIS.toTypedArray())
        assertEquals("Kino-0.2.0-arm64-v8a.apk", Updater.apkFor(all, listOf("arm64-v8a", "armeabi-v7a", "armeabi")))
        assertEquals("Kino-0.2.0-x86_64.apk", Updater.apkFor(all, listOf("x86_64", "x86", "arm64-v8a")))
        // A type the release lacks falls back through the device's list.
        assertEquals("Kino-0.2.0-armeabi-v7a.apk", Updater.apkFor(release("armeabi-v7a"), listOf("arm64-v8a", "armeabi-v7a", "armeabi")))
        assertNull(Updater.apkFor(release("x86"), listOf("arm64-v8a", "armeabi-v7a")))
        assertNull(Updater.apkFor(all, listOf("mips")))
    }

    @Test
    fun downloads_only_from_the_repository_releases() {
        val cases = listOf(
            "${base}Kino-0.2.0-arm64-v8a.apk" to true,
            "http://github.com/Sriharan-S/kino-enhanced-android/releases/download/v0.2.0/Kino-0.2.0-arm64-v8a.apk" to false,
            "https://github.com/someone-else/kino-enhanced-android/releases/download/v0.2.0/Kino-0.2.0-arm64-v8a.apk" to false,
            "https://evil.example/Sriharan-S/kino-enhanced-android/releases/download/v0.2.0/Kino-0.2.0-arm64-v8a.apk" to false,
            "https://github.com:8443/Sriharan-S/kino-enhanced-android/releases/download/v0.2.0/Kino-0.2.0-arm64-v8a.apk" to false,
            "https://user@github.com/Sriharan-S/kino-enhanced-android/releases/download/v0.2.0/Kino-0.2.0-arm64-v8a.apk" to false,
            // Not in the Windows tests: the Windows repository's files are not Android's.
            "https://github.com/Sriharan-S/kino-enhanced-windows/releases/download/v0.2.0/Kino-Setup-x64.exe" to false,
        )
        for ((url, trusted) in cases) assertEquals(url, trusted, Updater.isTrustedUrl(url, repo))
    }

    @Test
    fun checksums_are_read_in_sha256sum_format() {
        val a = "a".repeat(64)
        val b = "B".repeat(64)
        val sums = Updater.parseSums("$a  Kino-0.2.0-arm64-v8a.apk\r\n$b *Kino-0.2.0-x86.apk\nnot a line\n${a.take(10)}  short.apk\n")
        assertEquals(2, sums.size)
        assertEquals(a, sums["kino-0.2.0-ARM64-v8a.apk"])
        assertEquals("b".repeat(64), sums["Kino-0.2.0-x86.apk"])
    }

    @Test
    fun release_notes_lose_their_markdown() {
        val notes = Updater.plainNotes("## 0.2.0\r\n\r\n### Added\n- **Updates** install from the app (`Check for updates`).\n  - nested [link](https://x.test)\n\n\n\nEnd")
        assertEquals("0.2.0\n\nAdded\n• Updates install from the app (Check for updates).\n  • nested link\n\nEnd", notes)
        assertTrue(Updater.plainNotes("x".repeat(5000)).endsWith("…"))
    }

    @Test
    fun a_release_lists_its_notes_and_files() {
        val json = """
            {"tag_name":"v0.2.0","html_url":"https://github.com/x/y/releases/tag/v0.2.0","draft":false,"prerelease":false,
             "body":"- fixed things","assets":[{"name":"$apk","browser_download_url":"$base$apk","size":42},
             {"name":"broken"}]}
        """.trimIndent()
        val release = Updates.parse(Json.parseToJsonElement(json), "0.1.0", repo)!!
        assertEquals("- fixed things", release.notes)
        val asset = release.assets.single()
        assertEquals(42L, asset.size)
        assertSame(asset, release.find("kino-0.2.0-ARM64-v8a.apk"))
    }

    @Test
    fun a_failed_check_is_told_apart_from_up_to_date() = runBlocking {
        val offline = Stub.client { throw IOException("offline") }
        assertTrue(Updates.check(offline, repo, "0.1.0").failed)
        val error = Stub.client { it.json("{}", 403) } // rate limit
        assertTrue(Updates.check(error, repo, "0.1.0").failed)
        val none = Stub.client { it.json("{}", 404) }
        assertFalse(Updates.check(none, repo, "0.1.0").failed)
        val same = Stub.client { it.json("""{"tag_name":"v0.1.0"}""") }
        val check = Updates.check(same, repo, "0.1.0")
        assertFalse(check.failed)
        assertNull(check.newer)
        // Not in the Windows tests: an answer that isn't a release is a failed check, not an error.
        assertTrue(Updates.check(Stub.client { it.json("<html>captive portal</html>") }, repo, "0.1.0").failed)
        assertTrue(Updates.check(Stub.client { it.json("""{"tag_name":"v0.2.0","draft":"maybe"}""") }, repo, "0.1.0").failed)
    }

    private val payload = "k".repeat(300_000).toByteArray()

    private fun release(assetUrl: String? = null) = Updates.Release(
        "0.2.0", base, "",
        listOf(
            Updates.Asset(apk, assetUrl ?: base + apk, payload.size.toLong()),
            Updates.Asset(Updater.SUMS_NAME, base + Updater.SUMS_NAME, 0),
        ),
    )

    private fun Interceptor.Chain.bytes(data: ByteArray, status: Int = 200): Response =
        Response.Builder().request(request()).protocol(Protocol.HTTP_1_1).code(status).message("").body(data.toResponseBody()).build()

    private fun server(sums: String): OkHttpClient = Stub.client {
        if (it.request().url.encodedPath.endsWith(Updater.SUMS_NAME)) it.bytes(sums.toByteArray()) else it.bytes(payload)
    }

    private fun sha(data: ByteArray): String = Updater.hex(MessageDigest.getInstance("SHA-256").digest(data))

    private suspend fun expectFailure(block: suspend () -> Unit): UpdateException {
        try {
            block()
        } catch (e: UpdateException) {
            return e
        }
        fail("expected an UpdateException")
        throw AssertionError()
    }

    @Test
    fun a_download_that_matches_its_checksum_is_kept() = runBlocking {
        val progress = mutableListOf<Double>()
        val file = Updater.download(server("${sha(payload)}  $apk\n"), release(), apk, dir, repo, { synchronized(progress) { progress += it } })
        assertArrayEquals(payload, file.readBytes())
        assertEquals(1.0, progress.last(), 0.0)
        assertFalse(File(file.path + ".part").exists())
    }

    @Test
    fun a_download_that_does_not_match_is_thrown_away() = runBlocking {
        val e = expectFailure { Updater.download(server("${"0".repeat(64)}  $apk\n"), release(), apk, dir, repo) }
        assertTrue(e.message!!, e.message!!.contains("checksum"))
        assertEquals(0, dir.listFiles()?.size ?: 0)
    }

    @Test
    fun missing_checksums_or_foreign_links_stop_the_update() = runBlocking {
        val http = server("${sha(payload)}  Something-else.apk\n")
        val unlisted = expectFailure { Updater.download(http, release(), apk, dir, repo) }
        assertTrue(unlisted.message!!.contains("don't list"))
        val foreign = expectFailure { Updater.download(http, release("https://evil.example/$apk"), apk, dir, repo) }
        assertTrue(foreign.message!!.contains("release page"))
        val noSums = Updates.Release("0.2.0", base, "", listOf(Updates.Asset(apk, base + apk, 1)))
        expectFailure { Updater.download(http, noSums, apk, dir, repo) }
        Unit
    }

    @Test
    fun a_refused_download_says_what_the_server_answered() = runBlocking {
        val blocked = Stub.client { it.bytes(ByteArray(0), 403) }
        val e = expectFailure { Updater.download(blocked, release(), apk, dir, repo) }
        assertTrue(e.message!!.contains("403"))
        assertTrue(e.message!!.contains("proxy"))
        assertEquals("Couldn't download the update: the server answered 404.", Updater.refused(404))
    }

    // ---- Not in the Windows tests: a real (loopback) connection that stalls or is cancelled ----------------------

    /** The release's github.com links answered by a local server, so the client's socket timeouts apply. */
    private fun MockWebServer.client(): OkHttpClient = Stub.client { chain ->
        chain.proceed(chain.request().newBuilder().url(url(chain.request().url.encodedPath)).build())
    }

    private fun MockWebServer.serve(sums: String, body: MockResponse) {
        enqueue(MockResponse.Builder().body(sums).build())
        enqueue(body)
    }

    @Test
    fun a_download_that_stops_receiving_fails() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            // 1000 bytes, then nothing for 5 s: longer than the (shortened) stall timeout.
            server.serve("${sha(payload)}  $apk\n", MockResponse.Builder().body(Buffer().write(payload)).throttleBody(1000, 5, TimeUnit.SECONDS).build())
            val e = expectFailure { Updater.download(server.client(), release(), apk, dir, repo, stallTimeout = 300.milliseconds) }
            assertEquals(Updater.STALLED, e.message)
            assertEquals(0, dir.listFiles()?.size ?: 0)
        }
    }

    @Test
    fun a_cancelled_download_keeps_nothing() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.serve("${sha(payload)}  $apk\n", MockResponse.Builder().body(Buffer().write(payload)).throttleBody(10_000, 1, TimeUnit.SECONDS).build())
            val started = CompletableDeferred<Unit>()
            val job = async { Updater.download(server.client(), release(), apk, dir, repo, { started.complete(Unit) }) }
            withTimeout(5.seconds) { started.await() }
            job.cancel()
            try {
                job.await()
                fail("expected a cancellation")
            } catch (_: CancellationException) {
            }
            assertEquals(0, dir.listFiles()?.size ?: 0)
        }
    }
}
