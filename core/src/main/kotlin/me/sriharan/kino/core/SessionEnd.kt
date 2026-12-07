package me.sriharan.kino.core

/** What the lobby says when a screen ends for you (C-19.2): kicked, banned, closed, replaced or given up on. */
object SessionEnd {
    /**
     * @param reason the screen session's Closed reason: an error code ("closed", "kicked", "full"…), the theatre's close
     * reason for a newer connection ("replaced by a newer connection"), or "couldn't reconnect (…)".
     */
    fun describe(reason: String): String = when {
        reason.startsWith("couldn't reconnect") ->
            "The connection to the screen dropped and couldn't be restored within a minute."
        reason.contains("replaced", ignoreCase = true) ->
            "You opened this screen again somewhere else with the same profile, so this window left it."
        reason == "closed" || reason == "not_found" -> "The screen has closed."
        reason == "kicked" -> "You were removed from the screen."
        reason == "banned" -> "You're banned from this screen."
        reason == "full" -> "The screen is full."
        reason == "update_required" -> "This version of Kino is too old for the theatre. Download the latest version."
        else -> "You left the screen ($reason)."
    }
}
