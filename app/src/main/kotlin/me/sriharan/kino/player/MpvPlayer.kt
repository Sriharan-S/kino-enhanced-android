package me.sriharan.kino.player

import android.content.Context
import android.net.Uri
import android.view.Surface
import dev.jdtech.mpv.MPVLib
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.sriharan.kino.core.Diag
import me.sriharan.kino.core.sync.Playback
import java.util.Locale
import kotlin.math.abs

/**
 * One libmpv instance (ported from the Windows client's MpvPlayer; same options where Android allows). Renders into a
 * Surface given by [attachSurface]. libmpv's client API is thread-safe, so [Playback] members may be called from any
 * thread; property changes arrive on mpv's event thread and are published as StateFlows.
 */
class MpvPlayer(context: Context) : Playback {
    private val mpv: MPVLib = MPVLib.create(context.applicationContext) ?: error("libmpv couldn't start on this device")
    private val resolver = context.applicationContext.contentResolver

    private val _position = MutableStateFlow<Double?>(null)
    private val _duration = MutableStateFlow<Double?>(null)
    private val _paused = MutableStateFlow(true)
    private val _buffering = MutableStateFlow(false)
    private val _eof = MutableStateFlow(false)
    private val _error = MutableStateFlow<String?>(null)
    private val _loads = MutableStateFlow(0)

    /** Seconds into the loaded file, or null when nothing is loaded. */
    val positionFlow: StateFlow<Double?> = _position.asStateFlow()
    val durationFlow: StateFlow<Double?> = _duration.asStateFlow()
    val pausedFlow: StateFlow<Boolean> = _paused.asStateFlow()
    val bufferingFlow: StateFlow<Boolean> = _buffering.asStateFlow()
    val eofFlow: StateFlow<Boolean> = _eof.asStateFlow()

    /** The last load or playback error, cleared by the next load. */
    val errorFlow: StateFlow<String?> = _error.asStateFlow()

    /** Counts files loaded (mpv's FILE_LOADED), so a waiting load can tell it finished. */
    val loadsFlow: StateFlow<Int> = _loads.asStateFlow()

    private var loggedSpeed = 1.0

    init {
        // Options before init. Android draws through a Surface (gpu, OpenGL ES) and decodes with MediaCodec where it
        // can, falling back to software (C-15.1).
        mpv.setOptionString("vo", "gpu")
        mpv.setOptionString("gpu-context", "android")
        mpv.setOptionString("opengl-es", "yes")
        mpv.setOptionString("hwdec", "mediacodec,mediacodec-copy")
        mpv.setOptionString("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
        mpv.setOptionString("ao", "audiotrack,opensles")
        mpv.setOptionString("keep-open", "yes") // stay on the last frame at the end; the sync engine decides what's next
        mpv.setOptionString("audio-pitch-correction", "yes") // speed changes without a pitch shift (scaletempo2)
        mpv.setOptionString("volume-max", "200")
        mpv.setOptionString("input-default-bindings", "no") // Kino owns all input
        mpv.setOptionString("osc", "no")
        mpv.setOptionString("osd-level", "0")
        mpv.setOptionString("hr-seek", "yes") // exact seeks
        mpv.setOptionString("force-window", "no")
        mpv.setOptionString("idle", "yes")
        mpv.setOptionString("ytdl", "no")
        mpv.init()
        mpv.setOptionString("force-window", "yes") // a window once a surface is attached
        mpv.requestLogMessages("warn")

        mpv.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("duration", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("paused-for-cache", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("eof-reached", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        mpv.addObserver(object : MPVLib.EventObserver {
            override fun eventProperty(property: String, value: Double) {
                when (property) {
                    "time-pos" -> _position.value = value
                    "duration" -> _duration.value = value.takeIf { it > 0 && it.isFinite() }
                }
            }

            override fun eventProperty(property: String, value: Boolean) {
                when (property) {
                    "pause" -> _paused.value = value
                    "paused-for-cache" -> _buffering.value = value
                    "eof-reached" -> _eof.value = value
                }
            }

            override fun eventEndFile(reason: Int, error: Int) {
                if (reason == MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_ERROR) {
                    _error.value = "This file couldn't be played. Try another copy of it."
                    Diag.add("player", "end file: error $error")
                }
            }

            override fun event(eventId: Int) {
                if (eventId == MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED) {
                    Diag.add("player", "file loaded")
                    _loads.value++
                }
            }
        })
    }

    // ---- Surface ---------------------------------------------------------------------------

    fun attachSurface(surface: Surface) {
        mpv.attachSurface(surface)
        mpv.setPropertyString("vo", "gpu")
    }

    fun surfaceSize(width: Int, height: Int) = mpv.setPropertyString("android-surface-size", "${width}x$height")

    fun detachSurface() {
        mpv.setPropertyString("vo", "null")
        mpv.detachSurface()
    }

    // ---- Loading ---------------------------------------------------------------------------

    /** Loads a picked file (content:// or file://) or a link. */
    fun load(uri: Uri) {
        _error.value = null
        _duration.value = null
        _position.value = null
        val target = when (uri.scheme) {
            "content" -> runCatching { resolver.openFileDescriptor(uri, "r")?.use { it.detachFd() } }.getOrNull()?.let { "fdclose://$it" } // mpv closes it
            "file" -> uri.path
            else -> uri.toString()
        }
        if (target == null) {
            _error.value = "Kino can't open this file any more. Pick it again."
            return
        }
        Diag.add("player", if (uri.scheme == "http" || uri.scheme == "https") "load a link" else "load a file")
        mpv.command(arrayOf("loadfile", target, "replace"))
    }

    fun stop() {
        mpv.command(arrayOf("stop"))
        _position.value = null
        _duration.value = null
    }

    // ---- Playback (the sync engine's view of the player) -------------------------------------

    override val position: Double? get() = _position.value
    override val mediaDuration: Double? get() = _duration.value
    override val isPaused: Boolean get() = _paused.value
    override val isBuffering: Boolean get() = _buffering.value

    override fun setPaused(paused: Boolean) {
        if (paused != _paused.value) Diag.add("player", "${if (paused) "pause" else "play"} at ${fmt(position, 3)}")
        _paused.value = paused // optimistic; the observed property confirms it shortly after
        mpv.setPropertyBoolean("pause", paused)
    }

    override fun seek(seconds: Double) {
        Diag.add("player", "seek ${fmt(position, 3)} → ${fmt(seconds, 3)}")
        mpv.command(arrayOf("seek", String.format(Locale.ROOT, "%.3f", seconds), "absolute+exact"))
    }

    /** Playback rate. The sync engine uses fine steps (e.g. 0.95 to 1.05); pitch is kept. */
    override fun setSpeed(speed: Double) {
        if (abs(speed - loggedSpeed) >= 0.005 || (speed == 1.0 && loggedSpeed != 1.0)) {
            Diag.add("player", "speed ${fmt(speed, 4)}")
            loggedSpeed = speed
        }
        mpv.setPropertyDouble("speed", speed)
    }

    fun setVolume(percent: Double) = mpv.setPropertyDouble("volume", percent)

    /** Muted while another app has the audio (a call, a voice note); playback carries on, in sync. */
    fun setFocusMuted(muted: Boolean) = mpv.setPropertyBoolean("mute", muted)

    fun destroy() {
        runCatching { mpv.destroy() }
    }

    private fun fmt(v: Double?, digits: Int) = if (v == null) "–" else String.format(Locale.ROOT, "%.${digits}f", v)
}
