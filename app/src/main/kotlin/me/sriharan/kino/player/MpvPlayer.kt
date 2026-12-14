package me.sriharan.kino.player

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.view.Surface
import dev.jdtech.mpv.MPVLib
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.sriharan.kino.R
import me.sriharan.kino.core.Diag
import me.sriharan.kino.core.media.MediaTrack
import me.sriharan.kino.core.media.PlaybackProblems
import me.sriharan.kino.core.media.SubtitleStyle
import me.sriharan.kino.core.media.ViewMath
import me.sriharan.kino.core.media.ViewSettings
import me.sriharan.kino.core.media.YouTubeStreams
import me.sriharan.kino.core.sync.Playback
import java.io.File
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
    private val _seeking = MutableStateFlow(false)
    private val _coreIdle = MutableStateFlow(false)
    private val _opening = MutableStateFlow(false)
    private val _chapters = MutableStateFlow<List<Pair<Double, String?>>>(emptyList())
    private val _chapter = MutableStateFlow(-1)

    /** libmpv opens a file or link (from load until it is loaded or fails). */
    val openingFlow: StateFlow<Boolean> = _opening.asStateFlow()
    val seekingFlow: StateFlow<Boolean> = _seeking.asStateFlow()

    /** Playback has stopped by itself (waiting for data or a decoder) even though it isn't paused. */
    val coreIdleFlow: StateFlow<Boolean> = _coreIdle.asStateFlow()

    /** The loaded file's chapters (start, title), read when it loads or its chapter list changes. */
    val chaptersFlow: StateFlow<List<Pair<Double, String?>>> = _chapters.asStateFlow()

    /** libmpv's chapter number playing, or -1. */
    val chapterFlow: StateFlow<Int> = _chapter.asStateFlow()

    /** Seconds into the loaded file, or null when nothing is loaded. */
    val positionFlow: StateFlow<Double?> = _position.asStateFlow()
    val durationFlow: StateFlow<Double?> = _duration.asStateFlow()
    val pausedFlow: StateFlow<Boolean> = _paused.asStateFlow()
    val bufferingFlow: StateFlow<Boolean> = _buffering.asStateFlow()
    val eofFlow: StateFlow<Boolean> = _eof.asStateFlow()

    /** The last load or playback error, cleared by the next load. */
    val errorFlow: StateFlow<String?> = _error.asStateFlow()

    /**
     * A codec this device can't decode in the loaded file (C-15.2), named as soon as libmpv gives up on it; the rest of
     * the file may still play. Cleared by the next load.
     */
    private val _problem = MutableStateFlow<String?>(null)
    val problemFlow: StateFlow<String?> = _problem.asStateFlow()
    private val problems = PlaybackProblems()

    /** A picture has been decoded since the last load (native YouTube's 20 s check, docs §15.6). */
    private val _picture = MutableStateFlow(false)
    val pictureFlow: StateFlow<Boolean> = _picture.asStateFlow()

    /** Counts files loaded (mpv's FILE_LOADED), so a waiting load can tell it finished. */
    val loadsFlow: StateFlow<Int> = _loads.asStateFlow()

    private val _tracks = MutableStateFlow<List<MediaTrack>>(emptyList())

    /** The loaded file's audio, video and subtitle tracks, refreshed whenever libmpv's track list changes. */
    val tracksFlow: StateFlow<List<MediaTrack>> = _tracks.asStateFlow()

    private var loggedSpeed = 1.0

    /** The source loaded last is a link (http/https), for the right error text. */
    @Volatile private var isLink = false

    /** The link loaded last (null for a file), so a reason found for its failure later applies only to it. */
    @Volatile var loadedLink: String? = null
        private set

    /** libmpv errors logged for this link so far (a few are enough). */
    @Volatile private var linkErrorsLogged = 0

    /** The last picture settings and the video area's size, so a resize or a new picture applies them again. */

    @Volatile private var view = ViewSettings()
    @Volatile private var areaWidth = 0
    @Volatile private var areaHeight = 0

    // ---- Native YouTube (docs §15.6) ---------------------------------------------------------------

    /** libmpv's own user agent, put back after a YouTube stream (which needs its client's agent). */
    private var defaultUserAgent: String? = null

    /** A YouTube stream's own tracks, by address: their title and language (libmpv sees them as external files). */
    @Volatile private var youTubeTracks: Map<String, Pair<String?, String?>> = emptyMap()

    /** The YouTube load waiting for its file: the default audio and the captions to add once it is loaded. */
    @Volatile private var youTubePending: YouTubeStreams.Selection? = null

    /** Adds YouTube's captions and picks its audio off libmpv's event thread (they open network streams). */
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "kino-mpv-tracks").apply { isDaemon = true } }

    /** The loaded file is a YouTube stream: its tracks come with the video (tracks for everyone, §3.4). */
    @Volatile var youTubeLoaded = false
        private set

    init {
        // libass needs a font file of its own on Android (there is no fontconfig): mpv looks for "subfont.ttf" in its
        // config folder, as mpv-android ships it. A system font if one is readable, else Kino's own Lexend.
        val configDir = File(context.applicationContext.filesDir, "mpv")
        runCatching { ensureSubtitleFont(context.applicationContext, configDir) }
            .onFailure { Diag.add("player", "no subtitle font: ${it.javaClass.simpleName}") }
        // https links: FFmpeg's TLS has no system store on Android, so mpv gets Mozilla's CA bundle (curl's cacert.pem,
        // an asset) and verifies servers, as mpv-android does. Without the file, links still open, unverified.
        val caFile = runCatching { ensureCaBundle(context.applicationContext, configDir) }
            .onFailure { Diag.add("player", "no CA bundle: ${it.javaClass.simpleName}") }.getOrNull()
        if (caFile != null) {
            mpv.setOptionString("tls-ca-file", caFile.path)
            mpv.setOptionString("tls-verify", "yes")
        }
        mpv.setOptionString("config", "yes")
        mpv.setOptionString("config-dir", configDir.path)
        mpv.setOptionString("sub-fonts-dir", configDir.path)
        // Options before init. Android draws through a Surface (gpu, OpenGL ES) and decodes with MediaCodec where it
        // can, falling back to software (C-15.1).
        // A load waits for the first surface ([loadfile]): gpu without a surface fails the whole load ("Missing surface
        // pointer" → "No video or audio streams selected"), which a file opened with Kino hit, loading before the
        // player's SurfaceView existed (0.6.0 Open with device test). mpv-android waits the same way; switching the
        // output to gpu while a file was already loading hung the device tests.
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
        defaultUserAgent = runCatching { mpv.getPropertyString("user-agent") }.getOrNull()
        mpv.setOptionString("force-window", "yes") // a window once a surface is attached
        mpv.requestLogMessages("warn")

        mpv.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("duration", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("paused-for-cache", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("eof-reached", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("track-list", MPVLib.MpvFormat.MPV_FORMAT_NONE)
        mpv.observeProperty("video-params/aspect", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("seeking", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("core-idle", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("chapter", MPVLib.MpvFormat.MPV_FORMAT_INT64)
        mpv.observeProperty("chapter-list", MPVLib.MpvFormat.MPV_FORMAT_NONE)
        mpv.addObserver(object : MPVLib.EventObserver {
            override fun eventProperty(property: String) {
                when (property) {
                    "track-list" -> _tracks.value = readTracks()
                    "chapter-list" -> _chapters.value = chapters()
                }
            }

            override fun eventProperty(property: String, value: Long) {
                if (property == "chapter") _chapter.value = value.toInt()
            }

            override fun eventProperty(property: String, value: Double) {
                when (property) {
                    "time-pos" -> _position.value = value
                    "duration" -> _duration.value = value.takeIf { it > 0 && it.isFinite() }
                    "video-params/aspect" -> {
                        if (value > 0 && value.isFinite()) _picture.value = true
                        applyView(view) // fit width / height depend on the picture's shape
                    }
                }
            }

            override fun eventProperty(property: String, value: Boolean) {
                when (property) {
                    "pause" -> _paused.value = value
                    "paused-for-cache" -> _buffering.value = value
                    "eof-reached" -> _eof.value = value
                    "seeking" -> _seeking.value = value
                    "core-idle" -> _coreIdle.value = value
                }
            }

            override fun eventEndFile(reason: Int, error: Int) {
                _opening.value = false
                if (reason == MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_ERROR) {
                    // Names the codec when libmpv said which one failed, else what its error means (C-15.2, C-14.11).
                    _error.value = synchronized(problems) { problems.endFile(isLink, error) }
                    Diag.add("player", "end file: error $error (${if (isLink) "link" else "file"})")
                }
            }

            override fun event(eventId: Int) {
                if (eventId == MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED) {
                    Diag.add("player", "file loaded")
                    _opening.value = false
                    _chapters.value = chapters()
                    youTubePending?.let { sel ->
                        youTubePending = null
                        worker.execute { addYouTubeTracks(sel) }
                    }
                    _loads.value++
                }
            }
        })
        // libmpv's warnings and errors (warn and above): a decoder that failed names its codec (Windows' rule, §12.4).
        mpv.addLogObserver(object : MPVLib.LogObserver {
            override fun logMessage(prefix: String, level: Int, text: String) {
                if (isLink && level <= MPV_LOG_ERROR && linkErrorsLogged < 6) {
                    // Why a link failed, in the diagnostics (an HTTP status, TLS, a redirect): never the link itself.
                    linkErrorsLogged++
                    Diag.add("player", "link error ($prefix): ${text.trim().replace(LINKS, "<link>").take(200)}")
                }
                val notice = synchronized(problems) { problems.onLog(prefix, text) } ?: return
                Diag.add("player", "decoder failed ($prefix): ${text.trim()}")
                _problem.value = notice
            }
        })
    }

    // ---- Surface ---------------------------------------------------------------------------

    /** Whether a surface is attached (the picture goes to it); while detached the output is null and loads still work. */
    @Volatile var hasSurface = false
        private set

    private val loadLock = Any()
    /** Whether a surface was ever attached; until then loads wait in [pendingLoad]. */
    private var surfaceSeen = false
    private var pendingLoad: String? = null

    fun attachSurface(surface: Surface) {
        mpv.attachSurface(surface)
        mpv.setPropertyString("vo", "gpu")
        hasSurface = true
        val waiting = synchronized(loadLock) {
            surfaceSeen = true
            pendingLoad.also { pendingLoad = null }
        }
        if (waiting != null) {
            me.sriharan.kino.core.log.KinoLog.info("player", "loadfile now that the picture has a surface")
            mpv.command(arrayOf("loadfile", waiting, "replace"))
        }
    }

    /** Loads [target] now, or once the first surface is attached (see the vo option in init). */
    private fun loadfile(target: String) {
        val now = synchronized(loadLock) {
            if (surfaceSeen) true else { pendingLoad = target; false }
        }
        if (now) mpv.command(arrayOf("loadfile", target, "replace"))
        else me.sriharan.kino.core.log.KinoLog.info("player", "loadfile waits for the picture's surface")
    }

    fun surfaceSize(width: Int, height: Int) {
        mpv.setPropertyString("android-surface-size", "${width}x$height")
        areaWidth = width
        areaHeight = height
        applyView(view) // the video area changed shape (rotation, fullscreen)
    }

    fun detachSurface() {
        hasSurface = false
        mpv.setPropertyString("vo", "null")
        mpv.detachSurface()
    }

    // ---- Loading ---------------------------------------------------------------------------

    /** Loads a picked file (content:// or file://) or a link. */
    fun load(uri: Uri) {
        forgetYouTube()
        _error.value = null
        _problem.value = null
        synchronized(problems) { problems.reset() }
        linkErrorsLogged = 0
        isLink = uri.scheme == "http" || uri.scheme == "https"
        loadedLink = if (isLink) uri.toString() else null
        _duration.value = null
        _position.value = null
        _picture.value = false
        val target = when (uri.scheme) {
            // A file opened with Kino (docs §13.9) is read as a content address is, through a descriptor; mpv closes it.
            "content", "file" -> runCatching { resolver.openFileDescriptor(uri, "r")?.use { it.detachFd() } }.getOrNull()?.let { "fdclose://$it" } ?: uri.path
            else -> uri.toString()
        }
        if (target == null) {
            _error.value = "Kino can't open this file any more. Pick it again."
            return
        }
        Diag.add("player", if (uri.scheme == "http" || uri.scheme == "https") "load a link" else "load a file")
        _opening.value = true
        _chapters.value = emptyList()
        _chapter.value = -1
        // Google's hosts are asked as a browser asks them (Windows 0.6.1); every other link with libmpv's own agent.
        if (isLink) mpv.setPropertyString("user-agent", me.sriharan.kino.core.media.LinkProbe.userAgentFor(uri.toString()))
        me.sriharan.kino.core.log.KinoLog.info("player", "loadfile ${me.sriharan.kino.core.log.LogText.url(uri.toString())}")
        loadfile(target)
    }

    /**
     * Plays a YouTube video natively (docs §15.6): the picture stream, its sound beside it when the picture is DASH
     * video-only (libmpv's `audio-files`, so the sound is there from the start; the default track first), and the
     * captions added once the file is loaded (not selected: captions stay off without a choice). Every request carries
     * the user agent of the YouTube client the streams were made for ([userAgent]). Nothing of the addresses is logged.
     */
    fun loadYouTube(sel: YouTubeStreams.Selection, userAgent: String) {
        forgetYouTube()
        _error.value = null
        _problem.value = null
        synchronized(problems) { problems.reset() }
        linkErrorsLogged = 0
        isLink = true
        loadedLink = null // never asked why it failed: the fallback handles it
        _duration.value = null
        _position.value = null
        _picture.value = false
        youTubeLoaded = true
        youTubeTracks = buildMap {
            sel.audio.forEach { put(it.url, (it.trackName ?: it.lang) to it.lang) }
            sel.captions.forEach { put(it.url, it.name to it.lang) }
        }
        youTubePending = sel
        mpv.setPropertyString("user-agent", userAgent)
        for (a in sel.audio) mpv.command(arrayOf("change-list", "audio-files", "append", a.url))
        Diag.add("player", "load a YouTube stream: ${sel.video.height}p ${sel.video.codec ?: "?"}${if (sel.video.videoOnly) " + ${sel.audio.size} audio" else " (muxed)"}, ${sel.captions.size} captions")
        loadfile(sel.video.url)
    }

    /** A YouTube stream's leftovers (its sound files, its agent) don't apply to the next load. */
    private fun forgetYouTube() {
        youTubePending = null
        if (!youTubeLoaded && youTubeTracks.isEmpty()) return
        youTubeLoaded = false
        youTubeTracks = emptyMap()
        runCatching { mpv.command(arrayOf("change-list", "audio-files", "clr", "")) }
        defaultUserAgent?.let { runCatching { mpv.setPropertyString("user-agent", it) } }
    }

    /** After a YouTube file loaded: its default audio track, then its captions (each fetched by libmpv). */
    private fun addYouTubeTracks(sel: YouTubeStreams.Selection) {
        runCatching {
            sel.audio.firstOrNull()?.let { first ->
                val count = mpv.getPropertyInt("track-list/count") ?: 0
                (0 until count).firstOrNull { i ->
                    mpv.getPropertyString("track-list/$i/type") == "audio" && mpv.getPropertyString("track-list/$i/external-filename") == first.url
                }?.let { i -> mpv.getPropertyString("track-list/$i/id")?.let { mpv.setPropertyString("aid", it) } }
            }
        }
        for (c in sel.captions) {
            if (!youTubeLoaded) return
            runCatching { mpv.command(arrayOf("sub-add", c.url, "auto", c.name, c.lang)) }
                .onFailure { Diag.add("player", "caption not added: ${it.javaClass.simpleName}") }
        }
        // A caption chosen before it was added here (the item's pick, applied as soon as the file loaded, e.g. after a
        // quality change) is selected now that it exists.
        runCatching { mpv.getPropertyString("options/sid")?.takeIf { it.toIntOrNull() != null }?.let { mpv.setPropertyString("sid", it) } }
        // Their sound files are only for this load: a later load must not get them.
        runCatching { mpv.command(arrayOf("change-list", "audio-files", "clr", "")) }
    }

    /**
     * Why the link [url] didn't play, found by asking its server (C-14.11, [me.sriharan.kino.core.media.LinkProbe]):
     * replaces the general link text if that link is still the one loaded and its error still the general one.
     */
    fun explainLinkError(url: String, reason: String) {
        if (loadedLink == url && _error.value == PlaybackProblems.LINK_FAILED) _error.value = reason
    }

    fun stop() {
        synchronized(loadLock) { pendingLoad = null }
        forgetYouTube()
        _picture.value = false
        mpv.command(arrayOf("stop"))
        _opening.value = false
        _chapters.value = emptyList()
        _chapter.value = -1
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

    /** Kino's volume and whether it is muted (the viewer's or for a call): the YouTube player follows it (§14.3). */
    data class Sound(val volume: Double, val muted: Boolean)

    private val _sound = MutableStateFlow(Sound(100.0, false))
    val soundFlow: StateFlow<Sound> = _sound.asStateFlow()

    /** libmpv's volume in percent (0–200; above 100 only after the viewer accepted the boost). */
    fun setVolume(percent: Double) {
        mpv.setPropertyDouble("volume", percent)
        _sound.value = _sound.value.copy(volume = percent)
    }

    private var userMuted = false
    private var focusMuted = false

    /** The viewer's own mute (Picture and sound). */
    fun setMuted(muted: Boolean) {
        userMuted = muted
        mpv.setPropertyBoolean("mute", userMuted || focusMuted)
        _sound.value = _sound.value.copy(muted = userMuted || focusMuted)
    }

    /** Muted while another app has the audio (a call, a voice note); playback carries on, in sync. Regaining the
     *  audio doesn't undo the viewer's own mute. */
    fun setFocusMuted(muted: Boolean) {
        focusMuted = muted
        mpv.setPropertyBoolean("mute", userMuted || focusMuted)
        _sound.value = _sound.value.copy(muted = userMuted || focusMuted)
    }

    // ---- Picture (local only, wiki Reference-Subtitles-View-and-Storage §2.3) ---------------------

    /** Zoom, pan, aspect and fit, for the video area's current size; applied again when it or the picture changes. */
    fun applyView(v: ViewSettings) {
        val c = v.clamped()
        view = c
        val w = areaWidth.toDouble()
        val h = areaHeight.toDouble()
        val areaAspect = if (w > 0 && h > 0) w / h else 16.0 / 9
        val pictureAspect = ViewMath.aspectOf(c.aspect) ?: videoAspect ?: (16.0 / 9)
        val (panX, panY) = ViewMath.mpvPan(c, pictureAspect, if (w > 0) w else 1600.0, if (h > 0) h else 900.0)
        val (keep, panscan) = ViewMath.fitProperties(c.fit, pictureAspect, areaAspect)
        mpv.setPropertyString("video-zoom", ViewMath.num(ViewMath.mpvZoom(c.zoom)))
        mpv.setPropertyString("video-pan-x", ViewMath.num(panX))
        mpv.setPropertyString("video-pan-y", ViewMath.num(panY))
        mpv.setPropertyString("video-aspect-override", ViewMath.mpvAspect(c.aspect))
        mpv.setPropertyString("keepaspect", if (keep) "yes" else "no")
        mpv.setPropertyString("panscan", ViewMath.num(panscan))
    }

    /** The picture's display aspect ratio, once a video is loaded. */
    val videoAspect: Double?
        get() = runCatching { mpv.getPropertyDouble("video-params/aspect") }.getOrNull()?.takeIf { it > 0 && it.isFinite() }

    // ---- Tracks and chapters --------------------------------------------------------------------

    /** Reads libmpv's track list now (a file just loaded: its change events may come a moment later). */
    fun refreshTracks(): List<MediaTrack> = readTracks().also { _tracks.value = it }

    /** The loaded file's tracks of one type ("audio", "video", "sub"). */
    fun tracks(type: String): List<MediaTrack> = _tracks.value.filter { it.type == type }

    private fun readTracks(): List<MediaTrack> {
        val count = runCatching { mpv.getPropertyInt("track-list/count") }.getOrNull() ?: return emptyList()
        return (0 until count).mapNotNull { i ->
            fun str(name: String) = runCatching { mpv.getPropertyString("track-list/$i/$name") }.getOrNull()
            val type = str("type") ?: return@mapNotNull null
            val id = str("id")?.toIntOrNull() ?: return@mapNotNull null
            // YouTube's own audio and captions are external files to libmpv, but they come with the video (§3.4).
            val yt = str("external-filename")?.let { youTubeTracks[it] }
            val title = yt?.first ?: str("title")?.takeIf { it.isNotBlank() }
            val lang = yt?.second ?: str("lang")?.takeIf { it.isNotBlank() }
            val codec = str("codec")?.takeIf { it.isNotBlank() }
            val channels = str("demux-channel-count")?.toIntOrNull()
            val label = MediaTrack.label(id, title, lang, codec, channels)
            MediaTrack(
                id, type, label, str("selected") == "yes", yt == null && str("external") == "yes",
                lang = lang, title = title, codec = codec, channels = channels,
                forced = str("forced")?.let { it == "yes" },
                remote = str("external-filename")?.let { it.startsWith("http://") || it.startsWith("https://") } == true,
            )
        }
    }

    /** The loaded file's chapters (start in seconds, title if any), in order; empty when it has none. */
    fun chapters(): List<Pair<Double, String?>> {
        val count = runCatching { mpv.getPropertyInt("chapter-list/count") }.getOrNull() ?: return emptyList()
        return (0 until count).mapNotNull { i ->
            val t = runCatching { mpv.getPropertyDouble("chapter-list/$i/time") }.getOrNull()?.takeIf { it.isFinite() }
                ?: return@mapNotNull null
            t to runCatching { mpv.getPropertyString("chapter-list/$i/title") }.getOrNull()
        }
    }

    fun selectAudio(id: Int) = mpv.setPropertyString("aid", id.toString())

    // ---- Subtitles (wiki Reference-Subtitles-View-and-Storage §1) --------------------------------

    /**
     * Shows a subtitle file. A file already added to this load is selected again rather than added twice (Windows adds
     * a duplicate track each time, §11 #15). The file's extension tells libmpv its format.
     */
    fun showSubtitleFile(path: String) {
        val added = runCatching {
            val count = mpv.getPropertyInt("track-list/count") ?: 0
            (0 until count).firstOrNull { i ->
                mpv.getPropertyString("track-list/$i/type") == "sub" && mpv.getPropertyString("track-list/$i/external-filename") == path
            }?.let { mpv.getPropertyString("track-list/$it/id") }
        }.getOrNull()
        if (added != null) mpv.setPropertyString("sid", added) else mpv.command(arrayOf("sub-add", path, "select"))
    }

    /** Shows subtitle track [id], or none. */
    fun selectSubtitle(id: Int?) = mpv.setPropertyString("sid", id?.toString() ?: "no")

    /** Local look and timing (§1.5, §1.6). */
    fun applySubtitleStyle(style: SubtitleStyle, offsetMs: Double, picture: Boolean = false) {
        for ((name, value) in style.mpvProperties(offsetMs, picture)) mpv.setPropertyString(name, value)
    }

    fun destroy() {
        worker.shutdownNow()
        runCatching { mpv.destroy() }
    }

    private companion object {
        /** libmpv's log level for errors (MPV_LOG_LEVEL_ERROR); fatal is lower. */
        const val MPV_LOG_ERROR = 20

        /** Any URL in a log line, so the diagnostics never hold a link. */
        val LINKS = Regex("""[A-Za-z][A-Za-z0-9+.-]*://\S+""")

        /** Copies the CA bundle asset to [dir] when it is missing or differs (an app update brings a newer one). */
        fun ensureCaBundle(context: Context, dir: File): File {
            val bytes = context.assets.open(CA_ASSET).use { it.readBytes() }
            val file = File(dir, CA_ASSET)
            if (file.length() == bytes.size.toLong() && file.readBytes().contentEquals(bytes)) return file
            dir.mkdirs()
            val tmp = File(dir, "$CA_ASSET.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
            return file
        }

        /** Mozilla's CA certificates as curl publishes them (https://curl.se/ca/cacert.pem, data as of 2026-12-03). */
        const val CA_ASSET = "cacert.pem"

        /**
         * Copies a font to [dir]/subfont.ttf once: a system font if one is readable, else Kino's Lexend. A res/font
         * file is kept as it is in the APK, so it opens as a raw resource (hence the ResourceType suppression).
         */
        @SuppressLint("ResourceType")
        fun ensureSubtitleFont(context: Context, dir: File) {
            val font = File(dir, "subfont.ttf")
            if (font.length() > 0) return
            dir.mkdirs()
            val system = listOf("/system/fonts/Roboto-Regular.ttf", "/system/fonts/NotoSans-Regular.ttf", "/system/fonts/DroidSans.ttf")
                .map(::File).firstOrNull { it.canRead() && it.length() > 0 }
            val tmp = File(dir, "subfont.ttf.tmp")
            (system?.inputStream() ?: context.resources.openRawResource(R.font.lexend)).use { input ->
                tmp.outputStream().use { input.copyTo(it) }
            }
            if (!tmp.renameTo(font)) tmp.delete()
        }
    }

    private fun fmt(v: Double?, digits: Int) = if (v == null) "–" else String.format(Locale.ROOT, "%.${digits}f", v)
}
