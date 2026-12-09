package me.sriharan.kino

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.sriharan.kino.update.InstallOutcome
import me.sriharan.kino.update.UpdateController
import me.sriharan.kino.update.UpdateDialog
import me.sriharan.kino.update.UpdateNotice
import me.sriharan.kino.update.UpdatePlatform
import me.sriharan.kino.update.UpdateStore
import me.sriharan.kino.update.UpdateUiState
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

/**
 * The updater's rules (wiki Reference-Lobby-and-Screens §17) on the JVM: GitHub answered by a stub (no network), a
 * stand-in for Android's installer.
 */
class UpdateControllerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val base = "https://github.com/Sriharan-S/kino-enhanced-android/releases/download/v0.2.0/"
    private val apk = "Kino-0.2.0-arm64-v8a.apk"
    private val payload = "k".repeat(200_000).toByteArray()
    private val sha = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }

    private class Store(override var skippedVersion: String? = null, override var lastVersion: String? = "0.1.0") : UpdateStore

    private inner class Platform(override val abis: List<String> = listOf("arm64-v8a", "armeabi-v7a")) : UpdatePlatform {
        override val folder: File = File(tmp.root, "updates")
        var allowed = true
        val installed = mutableListOf<ByteArray>()
        override fun canInstall() = allowed
        override suspend fun install(apk: File) {
            installed += apk.readBytes()
        }
    }

    private fun releaseJson(tag: String = "v0.2.0") = """
        {"tag_name":"$tag","html_url":"https://github.com/Sriharan-S/kino-enhanced-android/releases/tag/$tag",
         "draft":false,"prerelease":false,"body":"## 0.2.0\n- **Updates** from the app",
         "assets":[{"name":"$apk","browser_download_url":"$base$apk","size":${payload.size}},
                   {"name":"SHA256SUMS.txt","browser_download_url":"${base}SHA256SUMS.txt","size":100}]}
    """.trimIndent()

    /** GitHub: the latest release, one tag's release ([tagged]), its checksums and its APK. [latest] null is offline. */
    private fun github(latest: String? = releaseJson(), sums: String = "$sha  $apk\n", tagged: String? = null): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            if (latest == null) throw IOException("offline")
            val body = when {
                path.endsWith("/releases/latest") -> latest.toByteArray()
                path.contains("/releases/tags/") -> (tagged ?: "{}").toByteArray()
                path.endsWith("SHA256SUMS.txt") -> sums.toByteArray()
                else -> payload
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/octet-stream".toMediaType())).build()
        }.build()

    private fun CoroutineScope.controller(
        http: OkHttpClient = github(),
        store: Store = Store(),
        platform: Platform = Platform(),
        current: String = "0.1.0",
    ) = UpdateController(this, http, store, platform, current)

    private suspend fun StateFlow<UpdateUiState>.until(what: (UpdateUiState) -> Boolean): UpdateUiState =
        withTimeout(5_000) { first(what) }

    /** Runs [block] with a scope on the test's thread (like the main thread), cancelled at the end. */
    private fun test(block: suspend CoroutineScope.() -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            scope.block()
        } finally {
            scope.cancel()
        }
    }

    private fun UpdateController.begin() = start(firstDelay = Duration.ZERO, every = 6.hours)

    /** A theatre refused this version (C-19.5): the card says so; the dialog opens in the lobby, even for a skipped version. */
    @Test
    fun update_required_offers_the_update() = test {
        val c = controller(store = Store(skippedVersion = "0.2.0"))
        c.setInLobby(true)
        c.updateRequired() // nothing known yet: a check starts
        val found = c.state.until { it.available != null && it.dialog != null }
        assertEquals(
            UpdateNotice(UpdateNotice.Kind.REQUIRED, "Update Kino to join", "That theatre needs a newer version than 0.1.0. Kino 0.2.0 is ready to install.", UpdateNotice.Action.Offer),
            found.notice,
        )
        assertTrue((found.dialog as UpdateDialog.Offer).manual)
        c.closeDialog()
        c.dismissNotice()
        assertNull(c.state.value.notice)
    }

    @Test
    fun update_required_with_no_release_found_links_the_download_page() = test {
        val c = controller(http = github(latest = null))
        c.updateRequired()
        val n = c.state.value.notice!!
        assertEquals("Update Kino to join", n.title)
        assertEquals("That theatre needs a newer version than 0.1.0.", n.message)
        assertEquals(UpdateNotice.Action.Download("https://kino.sriharan.me/download#android"), n.action)
        assertEquals("Get Kino", n.action!!.label)
    }

    /** Known already, in a screen: the dialog waits for the lobby. */
    @Test
    fun update_required_in_a_screen_offers_in_the_lobby() = test {
        val c = controller(store = Store(skippedVersion = "0.2.0"))
        c.begin()
        c.state.until { it.available != null }
        c.updateRequired()
        assertNull(c.state.value.dialog)
        c.setInLobby(true)
        assertTrue(c.state.value.dialog is UpdateDialog.Offer)
    }

    @Test
    fun offered_only_in_the_lobby_and_once_per_version_per_launch() = test {
        val c = controller()
        c.begin()
        val found = c.state.until { it.available != null }
        assertEquals("0.2.0", found.available)
        assertEquals("Kino 0.1.0 · 0.2.0 available", found.versionLine)
        assertEquals(UpdateNotice(UpdateNotice.Kind.INFO, "Kino 0.2.0 is available", "You have 0.1.0.", UpdateNotice.Action.Offer), found.notice)
        assertNull(found.dialog) // in a screen: not offered

        c.setInLobby(true)
        val offer = c.state.value.dialog as UpdateDialog.Offer
        assertFalse(offer.manual) // the automatic one has "Skip this version"
        assertEquals("0.1.0", offer.current)
        assertEquals("0.2.0\n• Updates from the app", offer.notes)
        assertNull(offer.cantUpdate)

        c.closeDialog() // Later
        c.setInLobby(false)
        c.setInLobby(true)
        assertNull(c.state.value.dialog) // once per launch

        c.offer() // the card's "Update"
        assertTrue((c.state.value.dialog as UpdateDialog.Offer).manual)
    }

    @Test
    fun a_skipped_version_is_remembered() = test {
        val store = Store()
        val c = controller(store = store)
        c.setInLobby(true)
        c.begin()
        c.state.until { it.dialog is UpdateDialog.Offer }
        c.skip()
        assertEquals("0.2.0", store.skippedVersion)
        assertNull(c.state.value.dialog)

        // The next launch doesn't offer it by itself; the card still does.
        val next = controller(store = store)
        next.setInLobby(true)
        next.begin()
        next.state.until { it.available != null }
        assertNull(next.state.value.dialog)
        next.offer()
        assertTrue(next.state.value.dialog is UpdateDialog.Offer)
    }

    @Test
    fun after_an_update_the_lobby_says_so_once() = test {
        val store = Store(lastVersion = "0.0.9")
        val c = controller(http = github(latest = null), store = store)
        c.start(firstDelay = 1.hours)
        val notice = c.state.value.notice!!
        assertEquals("Kino updated to 0.1.0", notice.title)
        assertEquals("You had 0.0.9.", notice.message)
        assertEquals(UpdateNotice.Action.WhatsNew, notice.action)
        assertFalse(c.whatsNew()) // offline: no notes, so the card opens Kino's download page
        assertEquals("0.1.0", store.lastVersion)

        val again = controller(http = github(latest = null), store = store)
        again.start(firstDelay = 1.hours)
        assertNull(again.state.value.notice)

        val firstRun = Store(lastVersion = null)
        controller(http = github(latest = null), store = firstRun).start(firstDelay = 1.hours)
        assertEquals("0.1.0", firstRun.lastVersion)
    }

    /** What's new after an update shows this version's notes in Kino (fetched by its tag), not a GitHub page. */
    @Test
    fun whats_new_shows_the_release_notes_in_kino() = test {
        val tagged = """{"tag_name":"v0.1.0","html_url":"https://github.com/x/y/releases/tag/v0.1.0","draft":false,"prerelease":false,
            "body":"## 0.1.0\n- **Profiles** on one phone"}"""
        val c = controller(http = github(latest = releaseJson("v0.1.0"), tagged = tagged), store = Store(lastVersion = "0.0.9"))
        c.start(firstDelay = 1.hours)
        withTimeout(5_000) { while (!c.whatsNew()) kotlinx.coroutines.delay(10) }
        val notes = c.state.value.dialog as UpdateDialog.Notes
        assertEquals("0.1.0", notes.version)
        assertTrue(notes.notes, notes.notes.contains("• Profiles on one phone"))
        c.closeDialog()
        assertNull(c.state.value.dialog)
    }

    @Test
    fun a_manual_check_says_up_to_date_or_that_it_failed() = test {
        val upToDate = controller(http = github(latest = releaseJson("v0.1.0")))
        upToDate.checkNow()
        assertEquals("Kino is up to date", upToDate.state.until { it.notice != null }.notice?.title)
        assertEquals("You have the latest version, 0.1.0.", upToDate.state.value.notice?.message)
        assertFalse(upToDate.state.value.checking)

        val offline = controller(http = github(latest = null))
        offline.checkNow()
        val failed = offline.state.until { it.notice != null }.notice!!
        assertEquals(UpdateNotice(UpdateNotice.Kind.WARNING, "Couldn't check for updates", "Check your connection and try again."), failed)

        // An automatic check that fails says nothing.
        val quiet = controller(http = github(latest = null))
        quiet.begin()
        kotlinx.coroutines.delay(200)
        assertNull(quiet.state.value.notice)

        // A manual check that finds one opens the dialog at once, without "Skip this version".
        val found = controller()
        found.checkNow()
        assertTrue((found.state.until { it.dialog != null }.dialog as UpdateDialog.Offer).manual)
    }

    @Test
    fun update_now_downloads_checks_and_installs() = test {
        val platform = Platform()
        val c = controller(platform = platform)
        c.setInLobby(true)
        c.begin()
        c.state.until { it.dialog is UpdateDialog.Offer }
        c.updateNow()
        c.state.until { it.dialog is UpdateDialog.Installing }
        withTimeout(5_000) { while (platform.installed.isEmpty()) kotlinx.coroutines.delay(10) }
        assertArrayEquals(payload, platform.installed.single())

        c.installFinished(InstallOutcome.Cancelled) // "Cancel" in Android's confirmation
        assertNull(c.state.value.dialog)

        c.offer()
        c.updateNow()
        c.state.until { it.dialog is UpdateDialog.Installing }
        c.installFinished(InstallOutcome.Failed("Android blocked the update."))
        val failed = c.state.value.dialog as UpdateDialog.Failed
        assertEquals("Android blocked the update.", failed.message)
        assertEquals("https://kino.sriharan.me/download#android", failed.page) // Kino's site, never GitHub
    }

    @Test
    fun android_permission_comes_first_and_the_update_carries_on_after_it() = test {
        val platform = Platform().apply { allowed = false }
        val c = controller(platform = platform)
        c.setInLobby(true)
        c.begin()
        c.state.until { it.dialog is UpdateDialog.Offer }
        c.updateNow()
        assertEquals(UpdateDialog.Permission("0.2.0"), c.state.value.dialog)
        c.resumed() // back without allowing it
        assertEquals(UpdateDialog.Permission("0.2.0"), c.state.value.dialog)
        platform.allowed = true
        c.resumed()
        c.state.until { it.dialog is UpdateDialog.Installing }
        withTimeout(5_000) { while (platform.installed.isEmpty()) kotlinx.coroutines.delay(10) }
    }

    @Test
    fun a_bad_download_is_not_installed() = test {
        val platform = Platform()
        val c = controller(http = github(sums = "${"0".repeat(64)}  $apk\n"), platform = platform)
        c.setInLobby(true)
        c.begin()
        c.state.until { it.dialog is UpdateDialog.Offer }
        c.updateNow()
        val failed = c.state.until { it.dialog is UpdateDialog.Failed }.dialog as UpdateDialog.Failed
        assertTrue(failed.message, failed.message.contains("checksum"))
        assertTrue(platform.installed.isEmpty())
        assertEquals(0, platform.folder.listFiles()?.size ?: 0)
    }

    @Test
    fun a_device_without_a_file_in_the_release_is_sent_to_the_download_page() = test {
        val platform = Platform(abis = listOf("x86_64", "x86"))
        val c = controller(platform = platform)
        c.setInLobby(true)
        c.begin()
        val offer = c.state.until { it.dialog is UpdateDialog.Offer }.dialog as UpdateDialog.Offer
        assertEquals("This release has no file for this device; download it from Kino's download page.", offer.cantUpdate)
        assertEquals("https://kino.sriharan.me/download#android", offer.page)
        c.updateNow()
        assertEquals(offer, c.state.value.dialog) // nothing to download
    }

    @Test
    fun cancelling_the_download_changes_nothing() = test {
        val platform = Platform()
        val c = controller(platform = platform)
        c.setInLobby(true)
        c.begin()
        c.state.until { it.dialog is UpdateDialog.Offer }
        c.updateNow()
        assertTrue(c.state.value.dialog is UpdateDialog.Downloading)
        c.cancelDownload()
        assertNull(c.state.value.dialog)
        kotlinx.coroutines.delay(200)
        assertNull(c.state.value.dialog)
        assertTrue(platform.installed.isEmpty())
    }
}
