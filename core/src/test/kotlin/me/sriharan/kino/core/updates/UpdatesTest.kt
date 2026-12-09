package me.sriharan.kino.core.updates

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import me.sriharan.kino.core.net.Stub
import me.sriharan.kino.core.net.Stub.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import kotlin.math.sign

/** The Windows client's UpdatesTests, for the Android repository. */
class UpdatesTest {
    private val repo = Updates.ANDROID_REPOSITORY

    @Test
    fun semver_precedence() {
        val cases = listOf(
            Triple("0.1.0", "0.2.0", -1),
            Triple("v1.0.0", "0.9.9", 1),
            Triple("1.0.0-beta.1", "1.0.0", -1), // a release beats its pre-releases
            Triple("1.0.0-beta.2", "1.0.0-beta.10", -1), // numeric identifiers compare as numbers
            Triple("1.0.0-alpha", "1.0.0-beta", -1),
            Triple("1.0.0-rc.1", "1.0.0-rc.1.1", -1),
            Triple("1.2.3+abc", "1.2.3", 0), // build metadata is ignored
            Triple("garbage", "0.0.1", -1),
        )
        for ((a, b, expected) in cases) assertEquals("$a vs $b", expected, SemVer.compare(a, b).sign)
    }

    private fun check(json: String, current: String): Updates.Release? = Updates.parse(Json.parseToJsonElement(json), current, repo)

    @Test
    fun only_newer_stable_releases_count() {
        val page = "https://github.com/Sriharan-S/kino-enhanced-android/releases/tag/v0.2.0"
        val newer = check("""{"tag_name":"v0.2.0","html_url":"$page","draft":false,"prerelease":false}""", "0.1.0")
        assertEquals("0.2.0", newer?.version)
        assertEquals(page, newer?.page)

        assertNull(check("""{"tag_name":"v0.1.0","draft":false,"prerelease":false}""", "0.1.0")) // same
        assertNull(check("""{"tag_name":"v0.0.9","draft":false,"prerelease":false}""", "0.1.0")) // older
        assertNull(check("""{"tag_name":"v0.3.0-beta.1","draft":false,"prerelease":true}""", "0.1.0")) // pre-release
        assertNull(check("""{"tag_name":"nightly","draft":false,"prerelease":false}""", "0.1.0")) // not a version
    }

    @Test
    fun network_problems_mean_no_update_rather_than_an_error() = runBlocking {
        val http = Stub.client { throw IOException("offline") }
        assertNull(Updates.newerRelease(http, repo, "0.1.0"))
        val notFound = Stub.client { it.json("{}", 404) }
        assertNull(Updates.newerRelease(notFound, repo, "0.1.0")) // before the first release
    }

    /** "What's new" after an update: one version's release by its tag, whether or not it is newer. */
    @Test
    fun one_versions_release_by_its_tag() = runBlocking {
        var asked: okhttp3.Request? = null
        val http = Stub.client {
            asked = it.request()
            it.json("""{"tag_name":"v0.1.0","html_url":"https://github.com/x/y/releases/tag/v0.1.0","body":"- notes"}""")
        }
        val r = Updates.release(http, repo, "0.1.0")
        assertEquals("https://api.github.com/repos/Sriharan-S/kino-enhanced-android/releases/tags/v0.1.0", asked?.url.toString())
        assertEquals("0.1.0", r?.version)
        assertEquals("- notes", r?.notes)
        assertNull(Updates.release(Stub.client { it.json("{}", 404) }, repo, "0.1.0"))
        assertNull(Updates.release(Stub.client { throw IOException("offline") }, repo, "0.1.0"))
        assertNull(Updates.release(Stub.client { it.json("""{"tag_name":"v0.2.0"}""") }, repo, "0.1.0")) // another version
        assertNull(Updates.release(Stub.client { it.json("""{"tag_name":"v0.1.0","prerelease":true}""") }, repo, "0.1.0"))
        assertEquals("https://kino.sriharan.me/download#android", Updates.DOWNLOAD_PAGE)
    }

    /** Not in the Windows tests: the check asks this repository's latest release, as Kino. */
    @Test
    fun asks_the_repository_latest_release() = runBlocking {
        var asked: okhttp3.Request? = null
        val http = Stub.client { asked = it.request(); it.json("""{"tag_name":"v0.1.0"}""") }
        Updates.check(http, repo, "0.1.0")
        assertEquals("https://api.github.com/repos/Sriharan-S/kino-enhanced-android/releases/latest", asked?.url.toString())
        assertEquals("Kino/0.1.0", asked?.header("User-Agent"))
        assertEquals("application/vnd.github+json", asked?.header("Accept"))
    }
}
