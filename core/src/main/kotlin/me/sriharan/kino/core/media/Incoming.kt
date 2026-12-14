package me.sriharan.kino.core.media

import me.sriharan.kino.core.InviteLink

/**
 * Files and links that reach Kino from other apps (C-13.6, Android's form of "drag files in"): **Open with Kino** and
 * **Share** to Kino. Files follow Windows' drop rules (wiki Reference-Playlist-and-Media §7.1, `DropPlan`), with its
 * texts; shared text is an invite, a link, or nothing Kino can use.
 */
object Incoming {
    enum class Action { None, PlayHere, UseAsCopy, Add, OpenNow, Match }

    /**
     * Windows' `DropPlan.For`, first rule that applies: no media files → nothing; not in a screen → play the first one
     * here, alone; one file while the current item is a local one with no file here → use it as your copy; with
     * `playlist.add` → add (files already on the playlist are only matched), or, for one file [opened] with Kino (docs
     * §13.9, Windows' `OpenMedia` in a screen), Open now (a file already on the playlist is played); otherwise → match
     * only (and one file that matches nothing offers Play alone instead, [offerAlone]).
     */
    fun decide(mediaFiles: Int, inScreen: Boolean, currentNeedsFile: Boolean, canAdd: Boolean, opened: Boolean = false): Action = when {
        mediaFiles == 0 -> Action.None
        !inScreen -> Action.PlayHere
        mediaFiles == 1 && currentNeedsFile -> Action.UseAsCopy
        canAdd -> if (opened && mediaFiles == 1) Action.OpenNow else Action.Add
        else -> Action.Match
    }

    /**
     * Matched only (no `playlist.add`): one file that is now no item's file can't play for everyone, so the notice
     * [cantPlayForEveryone] offers [PLAY_ALONE_INSTEAD] (docs §13.9). Several files keep the plain `Matched m of l`.
     */
    fun offerAlone(mediaFiles: Int, matchedAny: Boolean): Boolean = mediaFiles == 1 && !matchedAny

    /** The sticky notice for a file opened or shared in a screen that it can't join (with [PLAY_ALONE_INSTEAD]). */
    fun cantPlayForEveryone(file: String) = "$file can't play for everyone: you can't add to this screen's playlist."

    /** The notice's button: leaves the screen (no question: a host can always add) and plays the file alone. */
    const val PLAY_ALONE_INSTEAD = "Play alone instead"

    const val NOTHING = "Nothing to add: share video or audio files with Kino (or a link)."
    const val NOT_MEDIA = "Those aren't video or audio files."
    const val NOTHING_IN_TEXT = "Kino can open video links and invites; there's neither in what was shared."
    const val NO_LINK_PERMISSION = "You don't have permission to add links in this screen."

    fun usingAsCopy(file: String, item: String) = "Using $file as your copy of $item."

    /** After adding (Windows' drop texts): [added] new items, [already] files that were on the playlist (only matched). */
    fun added(added: Int, already: Int, firstName: String): String = when {
        added == 0 && already == 1 -> "Already on the playlist: matched as your copy."
        added == 0 -> "Already on the playlist: matched as your copies."
        already == 0 && added == 1 -> "Added $firstName."
        already == 0 -> "Added $added files."
        else -> "Added $added ${if (added == 1) "file" else "files"}; $already already on the playlist."
    }

    fun addedLink(name: String) = "Added $name to the playlist."

    /** What a shared text is. */
    sealed interface Text {
        data class Invite(val link: InviteLink) : Text
        data class Link(val url: String) : Text
    }

    private val url = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /**
     * An invite (any form Kino's join box takes, also inside a longer message), else the first http(s) link in it (apps
     * share "Title https://…"), with trailing punctuation left out; else null.
     */
    fun text(shared: String?): Text? {
        val t = shared?.trim().orEmpty()
        if (t.isEmpty()) return null
        InviteLink.tryParse(t)?.let { return Text.Invite(it) }
        val links = url.findAll(t).map { it.value.trimEnd('.', ',', ')', ';', '!', '?') }.toList()
        links.firstNotNullOfOrNull { InviteLink.tryParse(it) }?.let { return Text.Invite(it) }
        return links.firstOrNull()?.let { Text.Link(it) }
    }
}
