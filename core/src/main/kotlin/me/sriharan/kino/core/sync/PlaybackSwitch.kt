package me.sriharan.kino.core.sync

/**
 * The player the sync engine drives: libmpv for files and links, the YouTube player for YouTube items (wiki
 * Reference-Playlist-and-Media §9.1). The app switches [active] when the current item's kind changes. Port of Windows'
 * `PlaybackSwitch`.
 */
class PlaybackSwitch(initial: Playback) : Playback {
    @Volatile
    var active: Playback = initial

    override val position: Double? get() = active.position
    override val mediaDuration: Double? get() = active.mediaDuration
    override val isPaused: Boolean get() = active.isPaused
    override val isBuffering: Boolean get() = active.isBuffering
    override fun setPaused(paused: Boolean) = active.setPaused(paused)
    override fun seek(seconds: Double) = active.seek(seconds)
    override fun setSpeed(speed: Double) = active.setSpeed(speed)
}
