package me.sriharan.kino.core.media

import me.sriharan.kino.core.protocol.ItemTracks
import me.sriharan.kino.core.protocol.TrackPolicy

/** The two parts of an item's tracks for everyone: its wire name and libmpv's track type. */
enum class TrackPart(val wire: String, val type: String) {
    Audio("audio", "audio"),
    Subtitle("subtitle", "sub"),
    ;

    fun of(t: ItemTracks?): TrackPolicy? = when (this) {
        Audio -> t?.audio
        Subtitle -> t?.subtitle
    }
}

/** One part as set for everyone (protocol §9.2 `Part`), parsed. */
data class TrackRule(val default: TrackChoice?, val allowed: List<TrackChoice>?, val rev: Long, val by: String) {
    companion object {
        fun of(p: TrackPolicy?): TrackRule? = p?.let {
            TrackRule(TrackMatch.parse(it.default), it.allowed?.mapNotNull(TrackMatch::parse), it.rev, it.by ?: "Someone")
        }
    }
}

/** What applying a part decides: a track (or Off) of this device to select, or null to keep; and a notice, or null. */
data class TrackOutcome(val select: TrackChoice?, val notice: String?)

/** What the Audio and Subtitles sheets say about a part, and which of this device's tracks the lock leaves. */
data class TrackPartView(
    /** `For everyone: {label} (chosen by {by})`. */
    val forEveryone: String? = null,
    /** `Viewers may choose: {labels}`. */
    val mayChoose: String? = null,
    /** The tracks a viewer may pick here; null: any (no lock, the lock doesn't apply here, or this viewer may set it). */
    val allowed: AllowedSet? = null,
    /** Who set the lock that disables the other tracks. */
    val lockedBy: String? = null,
    /** `Locked for viewers` (holders of tracks.control, who aren't held), or the lock-doesn't-apply note. */
    val note: String? = null,
) {
    /** A choice the viewer may make: anything without a lock; a track or Off in the allowed set; never a file. */
    fun allows(choice: TrackChoice?): Boolean = allowed == null || (choice != null && allowed.allows(choice))
}

/**
 * Tracks for everyone on this device (docs §13.8, wiki Reference-Subtitles-View-and-Storage §3.4): per item and part,
 * the last `rev` applied and the viewer's own pick with the `rev` it was made under, kept for the session. The app asks
 * [loaded] when an item's file loads (also after a reconnect or a reload) and [updated] for every `item` or `playlist`
 * message about the loaded item; each says what to select and what to tell the viewer. Choices it returns are this
 * device's tracks ([TrackChoice.Track] with this device's index) or Off.
 */
class TracksForEveryone {
    private data class Own(val choice: TrackChoice, val rev: Long?)
    private class State(var applied: Long? = null, var own: Own? = null)

    private val states = HashMap<Pair<String, TrackPart>, State>()
    private val expectingOwn = HashSet<Pair<String, TrackPart>>()

    private fun state(id: String, part: TrackPart) = states.getOrPut(id to part) { State() }

    /** The viewer picked [choice] (a track of this device, Off, or null for a file of their own) for [itemId]. */
    fun picked(itemId: String, part: TrackPart, choice: TrackChoice?, rule: TrackRule?) {
        state(itemId, part).own = choice?.let { Own(it, rule?.rev) }
    }

    /** The viewer's own pick for the item, if any (re-applied when it loads with nothing set for everyone). */
    fun ownPick(itemId: String, part: TrackPart): TrackChoice? = states[itemId to part]?.own?.choice

    fun appliedRev(itemId: String, part: TrackPart): Long? = states[itemId to part]?.applied

    /** This device sent [part] for [itemId]: the change that comes back is its own, so no notice. */
    fun sent(itemId: String, part: TrackPart) {
        expectingOwn += itemId to part
    }

    fun clear() {
        states.clear()
        expectingOwn.clear()
    }

    /**
     * The item's file loaded. [current]: what plays now among the tracks that come with the video (null: a file of the
     * viewer's own, or nothing). [holder]: this viewer has `tracks.control`, so a lock doesn't hold them.
     */
    fun loaded(itemId: String, part: TrackPart, rule: TrackRule?, tracks: List<TrackDesc>, current: TrackChoice?, holder: Boolean): TrackOutcome {
        val st = state(itemId, part)
        if (rule == null) {
            st.applied = null
            return TrackOutcome(st.own?.choice, null)
        }
        st.applied = rule.rev
        val allowed = lockHere(rule, tracks, holder)
        val own = st.own
        if (own != null && own.rev == rule.rev && (allowed == null || allowed.allows(own.choice))) return TrackOutcome(own.choice, null)
        return apply(part, rule, tracks, current, allowed, announce = false)
    }

    /** An `item` or `playlist` message: [rule] is the loaded item's part now. Null when nothing changes here. */
    fun updated(itemId: String, part: TrackPart, rule: TrackRule?, tracks: List<TrackDesc>, current: TrackChoice?, holder: Boolean): TrackOutcome? {
        val st = state(itemId, part)
        if (rule == null) {
            // Cleared: everyone is free again and keeps the track they have.
            st.applied = null
            return null
        }
        if (st.applied != null && rule.rev <= st.applied!!) return null
        st.applied = rule.rev
        val mine = expectingOwn.remove(itemId to part)
        val outcome = apply(part, rule, tracks, current, lockHere(rule, tracks, holder), announce = !mine)
        return outcome.takeIf { it.select != null || it.notice != null }
    }

    /** The lock as it holds this viewer: null without one, when nothing of it is in this copy, or for a holder. */
    private fun lockHere(rule: TrackRule, tracks: List<TrackDesc>, holder: Boolean): AllowedSet? =
        if (holder) null else rule.allowed?.let { TrackMatch.allowedSet(it, tracks) }

    private fun apply(part: TrackPart, rule: TrackRule, tracks: List<TrackDesc>, current: TrackChoice?, allowed: AllowedSet?, announce: Boolean): TrackOutcome {
        val noLockHere = rule.allowed != null && TrackMatch.allowedSet(rule.allowed, tracks) == null
        val notes = mutableListOf<String>()
        var select: TrackChoice? = null
        val default = rule.default
        if (default != null) {
            val m = TrackMatch.match(default, tracks)
            if (m != null) {
                select = m
                if (announce) notes += chose(part, rule.by, TrackMatch.label(default))
            } else {
                notes += noMatch(part, TrackMatch.label(default))
            }
        }
        if (select == null && allowed != null && !(current != null && allowed.allows(current))) {
            // A lock and a track outside it: the first allowed entry this copy has.
            val first = rule.allowed!!.firstNotNullOfOrNull { e -> TrackMatch.match(e, tracks)?.takeIf { allowed.allows(it) } }
            if (first != null) {
                select = first
                if (announce) notes += limited(part, rule.by, TrackMatch.label(first))
            }
        }
        if (noLockHere) notes += lockMissing(part)
        return TrackOutcome(select, notes.joinToString(" ").ifEmpty { null })
    }

    companion object {
        fun chose(part: TrackPart, by: String, label: String) = when (part) {
            TrackPart.Audio -> "$by chose the audio track for everyone: $label"
            TrackPart.Subtitle -> "$by chose the subtitles for everyone: $label"
        }

        fun limited(part: TrackPart, by: String, label: String) = when (part) {
            TrackPart.Audio -> "$by limited the audio tracks; switched to $label"
            TrackPart.Subtitle -> "$by limited the subtitles; switched to $label"
        }

        fun noMatch(part: TrackPart, label: String) = when (part) {
            TrackPart.Audio -> "Your copy doesn't have the audio track chosen for everyone ($label), so Kino kept its own choice."
            TrackPart.Subtitle -> "Your copy doesn't have the subtitles chosen for everyone ($label), so Kino kept its own choice."
        }

        fun lockMissing(part: TrackPart) = when (part) {
            TrackPart.Audio -> "None of the audio tracks allowed for everyone are in your copy, so you can pick any."
            TrackPart.Subtitle -> "None of the subtitles allowed for everyone are in your copy, so you can pick any."
        }

        const val LOCKED_FOR_VIEWERS = "Locked for viewers"

        /** What the sheets show for a part on this device ([holder]: this viewer has `tracks.control`). */
        fun view(part: TrackPart, rule: TrackRule?, tracks: List<TrackDesc>, holder: Boolean): TrackPartView {
            if (rule == null) return TrackPartView()
            val forEveryone = rule.default?.let { "For everyone: ${TrackMatch.label(it)} (chosen by ${rule.by})" }
            val list = rule.allowed ?: return TrackPartView(forEveryone)
            val mayChoose = "Viewers may choose: " + list.joinToString(", ") { TrackMatch.label(it) }
            val here = TrackMatch.allowedSet(list, tracks)
            return when {
                holder -> TrackPartView(forEveryone, mayChoose, note = LOCKED_FOR_VIEWERS)
                here == null -> TrackPartView(forEveryone, mayChoose, note = lockMissing(part))
                else -> TrackPartView(forEveryone, mayChoose, allowed = here, lockedBy = rule.by)
            }
        }
    }
}
