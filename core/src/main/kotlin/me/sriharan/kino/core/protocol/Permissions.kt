package me.sriharan.kino.core.protocol

/** Permission keys (wiki docs §8.1), with labels for the UI. The theatre is the enforcer. */
object Permissions {
    const val PLAYBACK_TOGGLE = "playback.toggle"
    const val PLAYBACK_SEEK = "playback.seek"
    const val PLAYBACK_SKIP = "playback.skip"
    const val PLAYLIST_ADD = "playlist.add"
    const val PLAYLIST_ADD_EXTERNAL = "playlist.add_external"
    const val PLAYLIST_REMOVE = "playlist.remove"
    const val PLAYLIST_REORDER = "playlist.reorder"
    const val SUBTITLES_SHARE = "subtitles.share"

    /** Choose the audio and subtitle tracks for everyone, and lock which ones viewers may pick (docs §13.8, 2026-12-13). */
    const val TRACKS_CONTROL = "tracks.control"
    const val READY_CHECK = "screen.ready_check"
    const val SCREEN_SETTINGS = "screen.settings"
    const val SCREEN_INVITE = "screen.invite"
    const val CHAT_SEND = "chat.send"
    const val CHAT_GIF = "chat.gif"
    const val CHAT_REACT = "chat.react"
    const val VIEWERS_MUTE = "viewers.mute"
    const val VIEWERS_KICK = "viewers.kick"
    const val VIEWERS_BAN = "viewers.ban"
    const val ROLES_ASSIGN = "roles.assign"
    const val ROLES_MANAGE = "roles.manage"

    const val COHOST_ROLE = "cohost"
    const val VIEWER_ROLE = "viewer"

    data class Entry(val group: String, val key: String, val label: String)

    /** All permissions in catalogue order, grouped for display. */
    val catalogue: List<Entry> = listOf(
        Entry("Playback", PLAYBACK_TOGGLE, "Play and pause"),
        Entry("Playback", PLAYBACK_SEEK, "Seek"),
        Entry("Playback", PLAYBACK_SKIP, "Next / previous item"),
        Entry("Playlist", PLAYLIST_ADD, "Add local files"),
        Entry("Playlist", PLAYLIST_ADD_EXTERNAL, "Add YouTube / links"),
        Entry("Playlist", PLAYLIST_REMOVE, "Remove items"),
        Entry("Playlist", PLAYLIST_REORDER, "Reorder items"),
        Entry("Screen", SUBTITLES_SHARE, "Share subtitles"),
        Entry("Screen", TRACKS_CONTROL, "Choose tracks for everyone"),
        Entry("Screen", READY_CHECK, "Start a ready check"),
        Entry("Screen", SCREEN_SETTINGS, "Edit screen settings"),
        Entry("Screen", SCREEN_INVITE, "See and regenerate the invite code"),
        Entry("Chat", CHAT_SEND, "Send messages"),
        Entry("Chat", CHAT_GIF, "Send GIFs"),
        Entry("Chat", CHAT_REACT, "Send reactions"),
        Entry("Moderation", VIEWERS_MUTE, "Chat-mute viewers"),
        Entry("Moderation", VIEWERS_KICK, "Kick viewers"),
        Entry("Moderation", VIEWERS_BAN, "Ban viewers"),
        Entry("Roles", ROLES_ASSIGN, "Assign roles"),
        Entry("Roles", ROLES_MANAGE, "Create and edit roles, set overrides"),
    )

    const val HOST_RANK = 1000
    const val COHOST_RANK = 900

    /** Same ranking as the theatre: host 1000, co-host / acting host 900, else highest custom role, else 0. */
    fun rankOf(v: ViewerInfo, roles: Iterable<Role>): Int = when {
        v.isHost -> HOST_RANK
        v.coHost != null || v.actingHost -> COHOST_RANK
        else -> roles.filter { !it.builtin && it.id in v.roles }.maxOfOrNull { it.position } ?: 0
    }
}
