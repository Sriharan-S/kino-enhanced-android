package me.sriharan.kino.core.sync

/**
 * The player the sync engine drives: libmpv for files and links, the YouTube player for YouTube items (wiki
 * Reference-Playlist-and-Media §9.1). The app switches [active] when the current item's kind changes. Port of Windows'
 * `PlaybackSwitch`.
 */
class PlaybackSwitch(initial: Playback) : Playback {
    @Volatile
    var active: Playback = initial

    /**
     * Make it a screen (docs §13.9): while what played alone becomes the new screen's first item, the engine reads the
     * player but can't pause, seek or speed it, so the empty screen's paused anchor at 0 (and the first item's own,
     * paused at 0) never reach it. The app holds it from just before the screen is created until the theatre's anchor
     * is the one it asked for (the player's position, playing or paused), then the engine drives as usual.
     */
    @Volatile
    var held: Boolean = false

    override val position: Double? get() = active.position
    override val mediaDuration: Double? get() = active.mediaDuration
    override val isPaused: Boolean get() = active.isPaused
    override val isBuffering: Boolean get() = active.isBuffering
    override fun setPaused(paused: Boolean) { if (!held) active.setPaused(paused) }
    override fun seek(seconds: Double) { if (!held) active.seek(seconds) }
    override fun setSpeed(speed: Double) { if (!held) active.setSpeed(speed) }
}
