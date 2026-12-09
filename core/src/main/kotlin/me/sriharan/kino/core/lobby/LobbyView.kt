package me.sriharan.kino.core.lobby

import me.sriharan.kino.core.net.TheatreEntry
import me.sriharan.kino.core.net.TheatreLobby
import me.sriharan.kino.core.protocol.LobbyScreen
import java.text.Collator

/** One row of the unified lobby: a screen plus the theatre it lives on (spec §10.2). */
data class LobbyEntry(val theatre: TheatreEntry, val screen: LobbyScreen, val pingMs: Double?) {
    val isPrivate: Boolean get() = screen.visibility == "private"
    val isFull: Boolean get() = screen.viewers >= screen.maxViewers

    /** Stable identity across refreshes: codes are unique within a theatre. */
    val key: String get() = "${theatre.id}/${screen.code}"

    /** `Now playing: <title>` while the host shows it (public screens, C-4.8), else null. */
    val nowPlaying: String? get() = screen.nowPlaying?.takeIf { it.isNotBlank() }?.let { "Now playing: $it" }
}

enum class LobbySort { VIEWERS, PING, NAME }

enum class VisibilityFilter { ALL, PUBLIC, PRIVATE }

data class LobbyQuery(
    val search: String = "",
    val visibility: VisibilityFilter = VisibilityFilter.ALL,
    val theatreId: String? = null,
    val sort: LobbySort = LobbySort.VIEWERS,
)

/** Theatre-level status for the lobby's status strip. */
data class TheatreStatus(val theatre: TheatreEntry, val pingMs: Double?, val failure: String?)

/** Merges per-theatre lobby results and applies search, filters and sort. Pure, so it is unit tested. */
object LobbyView {
    /** @param pings best known ping per theatre id. Used when a theatre's own request time is unknown. */
    fun merge(lobbies: Iterable<TheatreLobby>, pings: Map<String, Double>? = null): List<LobbyEntry> =
        lobbies
            .filter { it.available }
            .flatMap { l -> l.screens.map { s -> LobbyEntry(l.theatre, s, ping(l, pings)) } }

    fun statuses(lobbies: Iterable<TheatreLobby>, pings: Map<String, Double>? = null): List<TheatreStatus> =
        lobbies.map { l -> TheatreStatus(l.theatre, if (l.available) ping(l, pings) else null, l.failure) }

    private fun ping(l: TheatreLobby, pings: Map<String, Double>?): Double? = pings?.get(l.theatre.id) ?: l.requestMs

    fun apply(entries: Iterable<LobbyEntry>, q: LobbyQuery): List<LobbyEntry> {
        val search = q.search.trim()
        val filtered = entries.filter { e ->
            (q.visibility == VisibilityFilter.ALL || e.isPrivate == (q.visibility == VisibilityFilter.PRIVATE)) &&
                (q.theatreId == null || e.theatre.id == q.theatreId) &&
                (search.isEmpty() ||
                    e.screen.name.contains(search, ignoreCase = true) ||
                    (e.screen.host?.contains(search, ignoreCase = true) ?: false) ||
                    (e.screen.nowPlaying?.contains(search, ignoreCase = true) ?: false) || // C-4.8
                    e.screen.code.equals(search, ignoreCase = true))
        }

        val byName = currentCultureIgnoreCase()
        // Ties break by name, then key, so the order is stable between refreshes.
        val first: Comparator<LobbyEntry> = when (q.sort) {
            LobbySort.PING -> compareBy { it.pingMs ?: Double.MAX_VALUE }
            LobbySort.NAME -> Comparator { a, b -> byName.compare(a.screen.name, b.screen.name) }
            LobbySort.VIEWERS -> compareBy<LobbyEntry> { it.isFull }.thenByDescending { it.screen.viewers }
        }
        return filtered.sortedWith(
            first
                .thenComparator { a, b -> byName.compare(a.screen.name, b.screen.name) }
                .thenComparator { a, b -> a.key.compareTo(b.key) }
        )
    }

    /** StringComparer.CurrentCultureIgnoreCase: the device locale's collation, case ignored (accents still count). */
    internal fun currentCultureIgnoreCase(): Collator = Collator.getInstance().apply { strength = Collator.SECONDARY }
}
