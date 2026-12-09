package me.sriharan.kino.ui

import kotlinx.coroutines.TimeoutCancellationException
import me.sriharan.kino.core.net.TheatreException
import java.io.IOException

/** The join and create error texts, as Kino for Windows words them (wiki Reference-Lobby-and-Screens §9.6). */
fun friendlyError(e: Throwable): String = when {
    e is TheatreException && e.code == "wrong_password" -> "Wrong password."
    e is TheatreException && e.code == "full" -> "That screen is full."
    e is TheatreException && e.code == "banned" -> "You are banned from that screen."
    e is TheatreException && e.code == "closed" -> "That screen has closed."
    e is TheatreException && e.code == "update_required" -> "This version of Kino is too old for that theatre. Please update."
    e is TheatreException && e.status == 429 -> "Too many attempts. Wait a few minutes and try again."
    e is IOException || e is TimeoutCancellationException -> "Couldn't reach the theatre. Check your connection and try again."
    e is TheatreException && e.code != null -> sentence(e.message ?: "") // the theatre's own words, e.g. a limit
    else -> e.message ?: e.javaClass.simpleName
}

/** "private screens need a password" → "Private screens need a password." */
fun sentence(text: String): String {
    val t = text.trim()
    if (t.isEmpty()) return t
    val s = t[0].uppercaseChar() + t.substring(1)
    return if (s.last() in ".!?)") s else "$s."
}

/** A theatre's refusal in a screen as a notice (C-19.1): `rate_limited` → "Slow down a little.", permissions named. */
fun refusalText(code: String?, message: String?): String = me.sriharan.kino.core.ErrorText.describe(code, message)
