package me.sriharan.kino.core.net

import kotlinx.coroutines.runBlocking
import me.sriharan.kino.core.net.Stub.delay
import me.sriharan.kino.core.net.Stub.host
import me.sriharan.kino.core.net.Stub.json
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.Collections
import kotlin.time.Duration.Companion.milliseconds

class TheatreDirectoryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val cacheFile: File get() = File(tmp.root, "kino-tests/servers.json")

    private val url = "https://directory.test/servers.json".toHttpUrl()

    private val two = """
        { "version": 1, "theatres": [
          { "id": "aurora", "name": "Aurora", "url": "https://kino-aurora.example.workers.dev" },
          { "id": "nova",   "name": "Nova",   "url": "https://kino-nova.example.workers.dev" } ] }
    """.trimIndent()

    @Test
    fun live_list_is_used_and_cached() = runBlocking {
        val list = TheatreDirectory.load(Stub.client { it.json(two) }, url, cacheFile)
        assertEquals(DirectorySource.LIVE, list.source)
        assertEquals(listOf("aurora", "nova"), list.theatres.map { it.id })
        assertTrue(cacheFile.exists())
    }

    @Test
    fun falls_back_to_cache_then_bundled() = runBlocking {
        val offline = Stub.client { throw IOException("offline") }

        val bundled = TheatreDirectory.load(offline, url, cacheFile)
        assertEquals(DirectorySource.BUNDLED, bundled.source)
        assertEquals(TheatreDirectory.bundled.theatres, bundled.theatres)

        TheatreDirectory.load(Stub.client { it.json(two) }, url, cacheFile)
        val cached = TheatreDirectory.load(offline, url, cacheFile)
        assertEquals(DirectorySource.CACHED, cached.source)
        assertEquals(2, cached.theatres.size)
    }

    @Test
    fun next_address_is_tried_when_the_first_is_unreachable() = runBlocking {
        val old = "https://old-directory.test/servers.json".toHttpUrl()
        val asked = Collections.synchronizedList(mutableListOf<String>())
        val http = Stub.client {
            asked.add(it.host)
            if (it.request().url == old) it.json(two) else throw IOException("no such host")
        }
        val list = TheatreDirectory.load(http, listOf(url, old), cacheFile)
        assertEquals(DirectorySource.LIVE, list.source)
        assertEquals(2, list.theatres.size)
        assertEquals(listOf("directory.test", "old-directory.test"), asked.toList())
    }

    @Test
    fun bad_live_file_does_not_overwrite_good_cache() = runBlocking {
        TheatreDirectory.load(Stub.client { it.json(two) }, url, cacheFile)
        val list = TheatreDirectory.load(Stub.client { it.json("<html>captive portal</html>") }, url, cacheFile)
        assertEquals(DirectorySource.CACHED, list.source)
        assertTrue(cacheFile.readText().contains("nova"))
    }

    @Test
    fun rejects_unusable_files() {
        for (json in listOf(
            """{ "version": 2, "theatres": [ { "id": "a", "name": "A", "url": "https://a.test" } ] }""", // unknown version
            """{ "version": 1, "theatres": [] }""",
            """{ "version": 1, "theatres": [ { "id": "a", "name": "A", "url": "http://a.test" } ] }""", // plain http
            "not json",
        )) assertNull(json, TheatreDirectory.parse(json))
    }

    @Test
    fun drops_invalid_and_duplicate_entries_but_keeps_the_rest() {
        val f = TheatreDirectory.parse(
            """
            { "version": 1, "theatres": [
              { "id": "a", "name": "A", "url": "https://a.test" },
              { "id": "a", "name": "A again", "url": "https://a2.test" },
              { "id": "",  "name": "No id", "url": "https://b.test" },
              { "id": "c", "name": "C", "url": "ftp://c.test" },
              { "id": "local", "name": "Local", "url": "http://127.0.0.1:8787" } ] }
            """
        )
        assertNotNull(f)
        assertEquals(listOf("a", "local"), f!!.theatres.map { it.id })
    }
}

class TheatreNetworkTest {
    private val theatres = listOf(
        TheatreEntry("aurora", "Aurora", "https://aurora.test"),
        TheatreEntry("nova", "Nova", "https://nova.test"),
        TheatreEntry("orion", "Orion", "https://orion.test"),
    )

    private val resolved = """{ "code": "ABC234", "screenId": "s1", "name": "Movie", "visibility": "public", "requiresPassword": false }"""

    private fun info(id: String, status: String = "ok", min: Int = 1, max: Int = 1) =
        """{ "id": "$id", "name": "$id", "protocol": $max, "minProtocol": $min, "status": "$status", "time": 0 }"""

    @Test
    fun resolve_finds_the_code_on_whichever_theatre_has_it() = runBlocking {
        val http = Stub.client {
            when (it.host) {
                "aurora.test" -> it.json("""{"error":{"code":"not_found"}}""", 404)
                "nova.test" -> { it.delay(50); it.json(resolved) }
                else -> throw IOException("down")
            }
        }
        val net = TheatreNetwork(theatres, http)

        val (found, _) = net.resolve("ABC234")
        assertNotNull(found)
        assertEquals("nova", found!!.theatre.id)
        assertEquals("s1", found.screen.screenId)
    }

    @Test
    fun resolve_reports_unreachable_theatres_when_not_found() = runBlocking {
        val http = Stub.client { if (it.host == "orion.test") throw IOException("down") else it.json("{}", 404) }
        val net = TheatreNetwork(theatres, http)

        val (found, unreachable) = net.resolve("ZZZZZZ")
        assertNull(found)
        assertEquals(1, unreachable)
    }

    @Test
    fun slow_theatre_times_out_without_blocking() = runBlocking {
        val http = Stub.client {
            if (it.host == "orion.test") it.delay(30_000)
            it.json(info(it.host.split('.')[0]))
        }
        val net = TheatreNetwork(theatres, http, timeout = 200.milliseconds)

        val start = System.nanoTime()
        val probes = net.probeAll()
        assertTrue((System.nanoTime() - start) / 1e9 < 5)
        assertEquals("timed out", probes[2].failure)
    }

    @Test
    fun fastest_skips_unhealthy_and_incompatible_theatres() = runBlocking {
        val http = Stub.client {
            it.json(
                when (it.host) {
                    "aurora.test" -> info("aurora", status = "quota_exhausted")
                    "nova.test" -> info("nova", min = 2, max = 2) // needs a newer client
                    else -> info("orion")
                }
            )
        }
        val probes = TheatreNetwork(theatres, http).probeAll()

        assertEquals("orion", TheatreNetwork.fastest(probes)?.theatre?.id)
        assertFalse(probes[0].usable)
        assertFalse(probes[1].usable)
    }
}
