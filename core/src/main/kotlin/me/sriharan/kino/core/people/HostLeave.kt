package me.sriharan.kino.core.people

import me.sriharan.kino.core.protocol.CoHostInfo
import me.sriharan.kino.core.protocol.ViewerInfo

/**
 * The host leaving without closing the screen (Windows 0.6.1, owner request 2026-12-13; wiki Reference-Lobby-and-Screens
 * §12.2), as the theatre handles it: the first co-host present, in priority order, stands in for the host while they're
 * away; with no co-host present the screen closes [HOST_ABSENT_MINUTES] minutes after the host left unless they come
 * back, and an empty screen closes after [EMPTY_MINUTES]. Kino asks the host first, saying which.
 */
object HostLeave {
    /** The theatre's HOST_ABSENT_TTL_MS. */
    const val HOST_ABSENT_MINUTES = 15

    /** The theatre's EMPTY_SCREEN_TTL_MS. */
    const val EMPTY_MINUTES = 5

    const val TITLE = "Leave the screen?"
    const val YES = "Leave"
    const val BUTTON = "Leave the screen…"

    /**
     * The co-host who takes over: the first in [coHosts] (priority order) who is in the screen (connected or within their
     * reconnect grace, as the theatre counts them), never [selfId].
     */
    fun takesOver(coHosts: List<CoHostInfo>, viewers: List<ViewerInfo>, selfId: String?): CoHostInfo? {
        val present = viewers.filter { it.id != selfId }.map { it.id }.toSet()
        return coHosts.firstOrNull { it.id in present }
    }

    /** The confirmation's words. */
    fun text(coHostName: String?, othersPresent: Boolean): String = when {
        !coHostName.isNullOrEmpty() -> "$coHostName will take over while you're away."
        othersPresent -> "It closes in $HOST_ABSENT_MINUTES minutes if you don't come back."
        else -> "It closes in $EMPTY_MINUTES minutes if no one comes back."
    }

    /** The words for this screen: who takes over, else when it closes. */
    fun textFor(coHosts: List<CoHostInfo>, viewers: List<ViewerInfo>, selfId: String?): String =
        text(takesOver(coHosts, viewers, selfId)?.name, viewers.any { it.id != selfId })
}
