package me.sriharan.kino.core

/**
 * Notices in a screen (C-19.4, wiki Reference-Chat-and-Notices §12.2, Windows' toasts): a timed notice stays
 * [TIMED_MS]; a sticky one (an error that needs the viewer: a codec, a file) stays until dismissed or the item changes.
 * At most [MAX] at once: a new one removes the oldest. The same text again replaces the old one and restarts its time.
 * Not thread-safe: the screen controller uses it on the main thread.
 */
class NoticeStack(private val now: () -> Long) {
    data class Notice(val id: Long, val text: String, val sticky: Boolean, val shownAt: Long) {
        /** When a timed notice goes; null for a sticky one. */
        val until: Long? get() = if (sticky) null else shownAt + TIMED_MS
    }

    private var nextId = 1L
    var items: List<Notice> = emptyList()
        private set

    fun show(text: String, sticky: Boolean = false): Notice {
        val notice = Notice(nextId++, text, sticky, now())
        items = (items.filter { it.text != text } + notice).takeLast(MAX)
        return notice
    }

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
