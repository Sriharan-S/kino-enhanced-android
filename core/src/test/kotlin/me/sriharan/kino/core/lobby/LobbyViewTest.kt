package me.sriharan.kino.core.lobby

import kotlinx.coroutines.runBlocking
import me.sriharan.kino.core.net.Stub
import me.sriharan.kino.core.net.Stub.host
import me.sriharan.kino.core.net.Stub.json
import me.sriharan.kino.core.net.TheatreEntry
import me.sriharan.kino.core.net.TheatreLobby
import me.sriharan.kino.core.net.TheatreNetwork
import me.sriharan.kino.core.protocol.LobbyScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class LobbyViewTest {
    private val aurora = TheatreEntry("aurora", "Aurora", "https://aurora.test")
    private val nova = TheatreEntry("nova", "Nova", "https://nova.test")
    private val orion = TheatreEntry("orion", "Orion", "https://orion.test")

    private fun s(code: String, name: String, viewers: Int, vis: String = "public", max: Int = 10, host: String? = "Sam") =
        LobbyScreen(code, name, vis, viewers, max, host)

    private fun sample(): List<LobbyEntry> = LobbyView.merge(
        listOf(
            TheatreLobby(aurora, listOf(s("AAAAAA", "Movie night", 3), s("BBBBBB", "Anime club", 7, "private")), 40.0, null),
            TheatreLobby(nova, listOf(s("CCCCCC", "movie marathon", 10, max = 10), s("DDDDDD", "Quiet room", 1, host = "Alex")), 120.0, null),
            TheatreLobby(orion, emptyList(), null, "timed out"),
        )
    )

    @Test
    fun merges_all_available_theatres_and_skips_failed_ones() {
        val all = sample()
        assertEquals(4, all.size)
        assertEquals(2, all.count { it.theatre.id == "nova" })
        assertEquals(40.0, all.first { it.theatre.id == "aurora" }.pingMs!!, 0.0)
    }

    @Test
    fun known_pings_override_request_time() {
        val all = LobbyView.merge(listOf(TheatreLobby(aurora, listOf(s("AAAAAA", "x", 1)), 900.0, null)), mapOf("aurora" to 35.0))
        assertEquals(35.0, all[0].pingMs!!, 0.0)
    }

    @Test
    fun default_sort_is_most_viewers_with_full_screens_last() {
        val codes = LobbyView.apply(sample(), LobbyQuery()).map { it.screen.code }
        assertEquals(listOf("BBBBBB", "AAAAAA", "DDDDDD", "CCCCCC"), codes) // CCCCCC is full (10/10)
    }

    @Test
    fun sorts_by_ping_and_name() {
        val byPing = LobbyView.apply(sample(), LobbyQuery(sort = LobbySort.PING)).map { it.theatre.id }
        assertEquals(listOf("aurora", "aurora", "nova", "nova"), byPing)

        val byName = LobbyView.apply(sample(), LobbyQuery(sort = LobbySort.NAME)).map { it.screen.name }
        assertEquals(listOf("Anime club", "movie marathon", "Movie night", "Quiet room"), byName) // case-insensitive
    }

    @Test
    fun searches_name_host_and_code() {
        for ((search, expected) in listOf(
            "movie" to 2, // name, case-insensitive
            "alex" to 1, // host name
            "dddddd" to 1, // exact code
            "DDD" to 0, // partial codes don't match
            "  " to 4,
        )) assertEquals("'$search'", expected, LobbyView.apply(sample(), LobbyQuery(search = search)).size)
    }

    @Test
    fun filters_by_visibility_and_theatre() {
        assertEquals(1, LobbyView.apply(sample(), LobbyQuery(visibility = VisibilityFilter.PRIVATE)).size)
        assertEquals(3, LobbyView.apply(sample(), LobbyQuery(visibility = VisibilityFilter.PUBLIC)).size)
        assertTrue(LobbyView.apply(sample(), LobbyQuery(theatreId = "nova")).all { it.theatre.id == "nova" })
    }

    @Test
    fun statuses_report_unavailable_theatres() {
        val st = LobbyView.statuses(
            listOf(
                TheatreLobby(aurora, emptyList(), 40.0, null),
                TheatreLobby(orion, emptyList(), null, "timed out"),
            )
        )
        assertEquals(40.0, st[0].pingMs!!, 0.0)
        assertEquals("timed out", st[1].failure)
        assertNull(st[1].pingMs)
    }

    /** C-4.8: "Now playing: <title>" when the listing has one, and the search matches it. */
    @Test
    fun now_playing_shows_on_the_row_and_the_search_finds_it() {
        val playing = LobbyEntry(aurora, s("EEEEEE", "Film club", 2).copy(nowPlaying = "The Third Man (1949).mkv"), 40.0)
        val none = LobbyEntry(aurora, s("FFFFFF", "Quiet", 1).copy(nowPlaying = null), 40.0)
        val blank = LobbyEntry(aurora, s("GGGGGG", "Blank", 1).copy(nowPlaying = "  "), 40.0)
        assertEquals("Now playing: The Third Man (1949).mkv", playing.nowPlaying)
        assertNull(none.nowPlaying)
        assertNull(blank.nowPlaying)
        val found = LobbyView.apply(listOf(playing, none, blank), LobbyQuery(search = "third man"))
        assertEquals(listOf("EEEEEE"), found.map { it.screen.code })
    }
}

class LobbyNetworkTest {
    @Test
    fun lobby_fetch_survives_a_down_theatre() = runBlocking {
        val theatres = listOf(TheatreEntry("aurora", "Aurora", "https://aurora.test"), TheatreEntry("orion", "Orion", "https://orion.test"))
        val http = Stub.client {
            if (it.host == "orion.test") throw IOException("down")
            it.json(
                """
                { "theatre": { "id": "aurora", "name": "Aurora" },
                  "screens": [ { "code": "AAAAAA", "name": "Movie", "visibility": "public", "viewers": 2, "maxViewers": 10, "host": "Sam" } ] }
                """
            )
        }

        val lobbies = TheatreNetwork(theatres, http).lobbyAll()

        assertTrue(lobbies[0].available)
        assertEquals(1, lobbies[0].screens.size)
        assertFalse(lobbies[1].available)
        assertEquals(1, LobbyView.merge(lobbies).size)
    }
}
