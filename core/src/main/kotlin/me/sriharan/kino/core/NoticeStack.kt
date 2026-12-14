package me.sriharan.kino.core

/**
 * Notices in a screen (C-19.4, wiki Reference-Chat-and-Notices §12.2, Windows' toasts): a timed notice stays
 * [TIMED_MS]; a sticky one (an error that needs the viewer: a codec, a file) stays until dismissed or the item changes.
 * At most [MAX] at once: a new one removes the oldest. The same text again replaces the old one and restarts its time.
 * A notice can carry one [Notice.action], a button's text (`Play alone instead`, docs §13.9); the screen controller
 * keeps what the button does by the notice's id, and [find] says whether that notice is still shown.
 * Not thread-safe: the screen controller uses it on the main thread.
 */
class NoticeStack(private val now: () -> Long) {
    data class Notice(val id: Long, val text: String, val sticky: Boolean, val shownAt: Long, val action: String? = null) {
        /** When a timed notice goes; null for a sticky one. */
        val until: Long? get() = if (sticky) null else shownAt + TIMED_MS
    }

    private var nextId = 1L
    var items: List<Notice> = emptyList()
        private set

    fun show(text: String, sticky: Boolean = false, action: String? = null): Notice {
        val notice = Notice(nextId++, text, sticky, now(), action)
        items = (items.filter { it.text != text } + notice).takeLast(MAX)
        return notice
    }

    /** The notice with [id] while it is shown; null once it is dismissed, expired, replaced or pushed out. */
    fun find(id: Long): Notice? = items.firstOrNull { it.id == id }

    fun dismiss(id: Long) {
        items = items.filter { it.id != id }
    }

    /** Removes the timed notices whose time is up; true if any went. */
    fun expire(): Boolean {
        val t = now()
        val kept = items.filter { n -> n.until?.let { it > t } ?: true }
        val changed = kept.size != items.size
        items = kept
        return changed
    }

    /** When the next timed notice goes, or null when none is timed. */
    fun nextExpiry(): Long? = items.mapNotNull { it.until }.minOrNull()

    /** Another item became current: its errors no longer apply (Windows' ClearStickyToasts). */
    fun clearSticky() {
        items = items.filter { !it.sticky }
    }

    fun clear() {
        items = emptyList()
    }

    companion object {
        /** Windows' 6 s (the web's toasts: 5 s; the roadmap asks for at least 5). */
        const val TIMED_MS = 6000L
        const val MAX = 3
    }
}
