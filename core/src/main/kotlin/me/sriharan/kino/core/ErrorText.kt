package me.sriharan.kino.core

import me.sriharan.kino.core.protocol.Permissions

/**
 * Plain-language text for a theatre's `error` in a screen (C-19.1; Windows' `ErrorText.Describe`, the web's
 * `describeError`): the theatre's words as a sentence, with the two codes people meet most made readable.
 */
object ErrorText {
    private const val NO_PERMISSION = "you don't have permission: "

    /**
     * @param code `rate_limited`, `forbidden`, `bad_request`…
     * @param message the theatre's message, e.g. "slow down a little" (chat, reactions, name changes: "Slow down a
     *   little.") or "you don't have permission: chat.gif".
     */
    fun describe(code: String?, message: String?): String {
        val said = sentence(message ?: "")
        return when (code) {
            "rate_limited" -> said.ifEmpty { "Too many attempts. Try again in a minute." }
            "forbidden" -> {
                // "you don't have permission: chat.gif" names a key; say what it is instead.
                if (message != null && message.startsWith(NO_PERMISSION, ignoreCase = true)) {
                    val key = message.substring(NO_PERMISSION.length).trim()
                    val label = Permissions.catalogue.firstOrNull { it.key == key }?.label
                    if (label == null) "You don't have permission to do that." else "You don't have permission to do that ($label)."
                } else {
                    said.ifEmpty { "You don't have permission to do that." }
                }
            }
            else -> said.ifEmpty { code ?: "" }
        }
    }

    /** "private screens need a password" → "Private screens need a password." */
    fun sentence(text: String): String {
        val t = text.trim()
        if (t.isEmpty()) return t
        val s = t[0].uppercaseChar() + t.substring(1)
        return if (s.last() in ".!?)") s else "$s."
    }
}
