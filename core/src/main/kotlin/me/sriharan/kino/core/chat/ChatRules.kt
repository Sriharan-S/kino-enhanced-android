package me.sriharan.kino.core.chat

import me.sriharan.kino.core.protocol.ChatMessage
import me.sriharan.kino.core.protocol.Gif
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Chat's rules, as the theatre, Windows and the web apply them (wiki Reference-Chat-and-Notices). Port of the web's
 * `core/chat.ts` and the Windows client's `Kino.Core.Chat`, plus the pop-up, unread and grouping rules of
 * `MainWindow.Chat.cs`.
 */
object ChatRules {
    /** A message is 1–500 UTF-16 code units after cleaning (§1). */
    const val MAX_CHARS = 500

    /** "n left" shows once more than this many characters are typed (web, §3.2). */
    const val COUNTER_AFTER = 400

    /** At most this many reactions float over the video at once (§6.3). */
    const val MAX_REACTIONS = 6

    /** A reaction rises and fades out over 3 s (§6.3). */
    const val REACTION_MS = 3000L

    /** At most this many chat pop-ups at once; a 4th removes the oldest (§7.2). */
    const val MAX_POPS = 3

    /** A text pop-up stays 6 s, a GIF pop-up 8 s (§7.2). */
    const val POP_TEXT_MS = 6000L
    const val POP_GIF_MS = 8000L

    /** A message from the same sender within 120 s of their last one is shown without its header (Windows, §3.4). */
    const val CONTINUATION_MS = 120_000.0

    /** The in-chat notice: shown 4 s, for errors within 3 s of a chat action (web, §12.3). */
    const val NOTICE_MS = 4000L
    const val NOTICE_WINDOW_MS = 3000L

    /** The local quiet values (§8): no pop-ups, or not shown at all. */
    const val MUTE = "mute"
    const val HIDE = "hide"

    /**
     * What the theatre will accept (§2.3): `\r\n` and `\r` become `\n`, control characters go (newlines kept, tabs
     * removed), three or more newlines become two, then trimmed.
     */
    fun clean(text: String): String =
        text.replace("\r\n", "\n").replace('\r', '\n')
            .replace(CONTROL, "")
            .replace(BLANK_RUN, "\n\n")
            .trim()

    private val CONTROL = Regex("[\\u0000-\\u0009\\u000B-\\u001F\\u007F]")
    private val BLANK_RUN = Regex("\n{3,}")
    private val GIPHY_MEDIA = Regex("^media[0-9]?\\.giphy\\.com$")
    private val OTHER_HOSTS = setOf("i.giphy.com", "media.tenor.com", "c.tenor.com", "static.klipy.com")

    /**
     * The theatre's allow-list (§5.3): an absolute https URL, no user name or password, the default port, and a GIPHY,
     * Tenor or KLIPY media host. Parsed as a WHATWG URL would be (OkHttp's HttpUrl), so `:443` counts as the default.
     */
    fun isGifLink(text: String): Boolean {
        val t = text.trim()
        if (!t.startsWith("https://", ignoreCase = true)) return false
        val u = t.toHttpUrlOrNull() ?: return false
        return u.scheme == "https" && u.encodedUsername.isEmpty() && u.encodedPassword.isEmpty() && u.port == 443 &&
            (GIPHY_MEDIA.matches(u.host) || u.host in OTHER_HOSTS)
    }

    /** A GIF link pasted into chat, sent as a GIF with no size or title (§5.3). */
    fun gifFromLink(url: String): Gif = Gif(url.trim(), null, null, null)

    /**
     * A GIF's size in a box: its own shape scaled to fit [maxW] × [maxH] (enlarged too unless [enlarge] is false), or the
     * whole box when the size isn't known. Windows' `PopGifSize` with 180 × 130 (§7.5); the web's chat GIF with
     * 220 × 180, never enlarged (§3.4).
     */
    fun fitGif(width: Int?, height: Int?, maxW: Double, maxH: Double, enlarge: Boolean = true): Pair<Double, Double> {
        if (width == null || height == null || width <= 0 || height <= 0) return maxW to maxH
        var scale = min(maxW / width, maxH / height)
        if (!enlarge) scale = min(1.0, scale)
        return (width * scale).roundToInt().toDouble() to (height * scale).roundToInt().toDouble()
    }

    /** "n message(s) from people you hid." for the non-system messages of hidden senders, or null for none (§8.3). */
    fun hiddenLine(count: Int): String? = when (count) {
        0 -> null
        1 -> "1 message from people you hid."
        else -> "$count messages from people you hid."
    }

    /** Shown without its header: the previous row is a non-system message from the same sender, under 120 s before. */
    fun isContinuation(previous: ChatMessage?, m: ChatMessage): Boolean =
        previous != null && !previous.isSystem && !m.isSystem && previous.from == m.from && m.at - previous.at < CONTINUATION_MS

    /**
     * Whether a live message pops up over the video (§7.1): someone else's text or GIF, from someone neither muted nor
     * hidden here, while the chat isn't in view.
     */
    fun pops(m: ChatMessage, selfId: String?, quiet: String?, chatInView: Boolean): Boolean =
        !m.isSystem && m.from != null && m.from != selfId && quiet == null && !chatInView

    /** Whether a live message adds to the unread count (§4): not system, not yours, not hidden, chat not in view. */
    fun countsUnread(m: ChatMessage, selfId: String?, quiet: String?, chatInView: Boolean): Boolean =
        !m.isSystem && m.from != selfId && quiet != HIDE && !chatInView

    /** The unread pill's text: the number, "99+" above 99 (web, §4). */
    fun unreadText(count: Int): String = if (count > 99) "99+" else count.toString()

    /** How far a reaction rises over its 3 s, in dp (Windows: 40, §6.3). */
    const val REACTION_RISE_DP = 40f

    /** A reaction's opacity [seconds] after it arrived: in over 0.3 s, held to 2.4 s, out by 3 s (Windows' keyframes). */
    fun reactionOpacity(seconds: Float): Float = when {
        seconds <= 0f -> 0f
        seconds < 0.3f -> seconds / 0.3f
        seconds <= 2.4f -> 1f
        seconds < 3f -> (3f - seconds) / 0.6f
        else -> 0f
    }

    /** How far up it has risen (dp): quadratic ease-out over 3 s; none when animations are off (Windows, §6.3). */
    fun reactionRise(seconds: Float, animations: Boolean = true): Float {
        if (!animations) return 0f
        val p = (seconds / 3f).coerceIn(0f, 1f)
        return REACTION_RISE_DP * (1 - (1 - p) * (1 - p))
    }

    /** What a pop-up or the chat list says for a GIF it won't show (web, §3.4 and §7.4). */
    const val GIF_NOT_SHOWN = "(a GIF from a host Kino doesn't show)"
    const val SENT_A_GIF = "sent a GIF"
}
