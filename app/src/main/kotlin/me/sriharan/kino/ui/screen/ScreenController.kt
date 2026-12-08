package me.sriharan.kino.ui.screen

import android.net.Uri
import androidx.core.net.toUri
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import me.sriharan.kino.KinoApplication
import me.sriharan.kino.core.ScreenSession
import me.sriharan.kino.core.SessionEnd
import me.sriharan.kino.core.SessionEvent
import me.sriharan.kino.core.media.LocalFile
import me.sriharan.kino.core.media.MatchKind
import me.sriharan.kino.core.media.MediaMatch
import me.sriharan.kino.core.net.ResolvedScreen
import me.sriharan.kino.core.net.TheatreApi
import me.sriharan.kino.core.net.TheatreEntry
import me.sriharan.kino.core.protocol.CreateScreenRequest
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.data.MediaPrefs
import me.sriharan.kino.player.MediaProbe
import me.sriharan.kino.player.MpvPlayer
import me.sriharan.kino.player.PlaybackService
import me.sriharan.kino.ui.friendlyError
import me.sriharan.kino.ui.lobby.SessionStarter
import kotlin.math.max
import kotlin.math.round

/**
 * The screen this device is in: the session, the player, and which of this device's files plays for each item (wiki
 * Reference-Playlist-and-Media §5 and §9). It is the lobby's [SessionStarter].
 */
class ScreenController(private val app: KinoApplication) : ViewModel(), SessionStarter {
    val player = MpvPlayer(app)

    /** Subtitles, audio track, picture and sound (MediaController.kt). */
    val media = MediaController(app, player, MediaPrefs(app), viewModelScope)

    private val _session = MutableStateFlow<ScreenSession?>(null)
    val session: StateFlow<ScreenSession?> = _session.asStateFlow()

    private val _theatre = MutableStateFlow<TheatreEntry?>(null)
    val theatre: StateFlow<TheatreEntry?> = _theatre.asStateFlow()

    /** Why the last screen ended, for the lobby's message card. */
    private val _ended = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val ended: SharedFlow<String> = _ended.asSharedFlow()

    /** Every file this device offered for the screen (added, matched or picked), by content address. */
    private val _candidates = MutableStateFlow<List<LocalFile>>(emptyList())

    /** Files picked for an item by hand (item id → file), forgotten when the item leaves the playlist. */
    private val _manual = MutableStateFlow<Map<String, LocalFile>>(emptyMap())

    /** Item id → this device's file for it (§5.2). */
    private val _mapping = MutableStateFlow<Map<String, LocalFile>>(emptyMap())
    val mapping: StateFlow<Map<String, LocalFile>> = _mapping.asStateFlow()

    /** A short notice under the video (adding files, matching). */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private var attached: Job? = null
    private var loading: Pair<String, String>? = null // item id, source
    private var loaded: Pair<String, String>? = null

    /** A clock that keeps counting while the phone sleeps, so the sleep shows as a gap (C-11.23). */
    private val localNow: () -> Double = { SystemClock.elapsedRealtimeNanos() / 1e6 }

    // ---- Joining and leaving (the lobby calls these) -------------------------------------------

    override suspend fun join(found: ResolvedScreen, name: String, password: String?) {
        leave(sendReason = false)
        val s = ScreenSession.joinResolved(found.api, app.identity, player, found.screen, name, password, localNow)
        attach(s, found.theatre)
    }

    override suspend fun create(api: TheatreApi, theatre: TheatreEntry, req: CreateScreenRequest, name: String) {
        leave(sendReason = false)
        val (s, created) = ScreenSession.create(api, app.identity, player, req, name, localNow)
        app.prefs.rememberScreen(created.screenId)
        attach(s, theatre)
    }

    /** Leave button: back to the lobby. */
    fun leaveNow() {
        viewModelScope.launch { leave(sendReason = false) }
    }

    private suspend fun leave(sendReason: Boolean, reason: String? = null) {
        val s = _session.value ?: return
        app.screenActions = null
        PlaybackService.stop(app)
        attached?.cancel()
        attached = null
        _session.value = null
        _theatre.value = null
        s.close()
        media.detach()
        player.stop()
        loading = null
        loaded = null
        _candidates.value = emptyList()
        _manual.value = emptyMap() // item ids are per screen
        _mapping.value = emptyMap()
        _notice.value = null
        if (sendReason && reason != null) _ended.tryEmit(reason)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun attach(s: ScreenSession, theatre: TheatreEntry) {
        s.engine.requireLoadedItem = true
        _session.value = s
        _theatre.value = theatre
        media.attach(s)
        attached = viewModelScope.launch {
            launch {
                s.events.collect { e ->
                    if (e is SessionEvent.Closed) leave(sendReason = true, reason = SessionEnd.describe(e.reason))
                }
            }
            // Re-match after every playlist change and every new candidate (§5).
            launch {
                combine(s.playlist, _candidates, _manual) { items, files, manual ->
                    val ids = items.map { it.id }.toSet()
                    val keep = manual.filterKeys { it in ids }
                    MediaMatch.autoMap(items, files, keep)
                }.collect { _mapping.value = it }
            }
            launch { combine(s.currentItem, _mapping) { item, map -> item to map }.collect { (item, map) -> ensureLoaded(s, item, map) } }
            launch { player.loadsFlow.collect { onFileLoaded(s) } }
            // The media notification: what plays and in which screen, kept up to date (wiki Reference-Player-Layout §19).
            launch {
                combine(s.currentItem, s.screen, player.pausedFlow) { item, screen, paused -> Triple(item, screen, paused) }
                    .collect { (item, screen, paused) ->
                        PlaybackService.update(app, item?.name ?: screen?.name ?: "Kino", "${screen?.name ?: s.code.value} · ${theatre.name}", !paused)
                    }
            }
        }
        app.screenActions = object : PlaybackService.Actions {
            override fun toggle() = togglePlay()
            override fun skip(next: Boolean) {
                viewModelScope.launch { runCatching { s.skip(next) } }
            }
            override fun muteForFocus(muted: Boolean) = player.setFocusMuted(muted)
        }
    }

    /** §9.1: which source plays for the current item; the engine drives the player only once it is loaded. */
    private fun ensureLoaded(s: ScreenSession, item: Item?, map: Map<String, LocalFile>) {
        if (item == null) {
            s.engine.loadedItemId = null
            s.fileMismatch = false
            return
        }
        val source: String? = when {
            item.isLocal -> map[item.id]?.path
            item.isYouTube -> null // YouTube on Android comes later
            else -> item.url
        }
        s.fileMismatch = item.isLocal && map[item.id]?.let { MediaMatch.compare(item, it) == MatchKind.MISMATCH } == true
        if (source == null) {
            s.engine.loadedItemId = null
            return
        }
        val key = item.id to source
        if (loading == key) return
        if (loaded?.second == source && player.mediaDuration != null) {
            loaded = key
            s.engine.loadedItemId = item.id
            media.onFileLoaded(item)
            return
        }
        loading = key
        s.engine.loadedItemId = null
        player.setPaused(true)
        player.load(source.toUri())
    }

    private fun onFileLoaded(s: ScreenSession) {
        val key = loading ?: return
        val item = s.currentItem.value
        loading = null
        if (item == null || item.id != key.first) {
            ensureLoaded(s, item, _mapping.value)
            return
        }
        loaded = key
        s.engine.loadedItemId = item.id
        media.onFileLoaded(item)
        // A link added without a length gets it from the host's player, so the screen can end it (§13).
        val d = player.mediaDuration
        if (!item.isLocal && item.duration == null && d != null && s.isTimelineAuthority) {
            viewModelScope.launch { s.setItemDuration(item.id, round(d * 1000) / 1000) }
        }
    }

    // ---- Controls ----------------------------------------------------------------------------

    fun togglePlay() {
        val s = _session.value ?: return
        viewModelScope.launch { runCatching { if (s.engine.anchor?.isPlaying == true) s.pause() else s.play() } }
    }

    fun seekTo(seconds: Double) {
        val s = _session.value ?: return
        viewModelScope.launch { runCatching { s.seek(max(0.0, seconds)) } }
    }

    fun seekBy(delta: Double) = seekTo((player.position ?: 0.0) + delta)

    /** Open files…: adds them to the playlist (as Windows); with no item playing, the first one plays. */
    fun addFiles(uris: List<Uri>) {
        val s = _session.value ?: return
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _notice.value = if (uris.size == 1) "Reading the file…" else "Reading ${uris.size} files…"
            val files = uris.map { MediaProbe.probe(app, it) }
            _candidates.value = (_candidates.value + files).distinctBy { it.path }
            if (!s.can(Permissions.PLAYLIST_ADD)) {
                _notice.value = "Matched ${matched(s)} of ${s.playlist.value.count { it.isLocal }} items."
                return@launch
            }
            val already = MediaMatch.alreadyOnPlaylist(s.playlist.value, _mapping.value)
            val fresh = files.filter { it.path !in already }
            try {
                s.addToPlaylist(fresh.map { ScreenSession.NewItem("local", it.name, it.duration) })
                val skipped = files.size - fresh.size
                _notice.value = when {
                    fresh.isEmpty() -> "Already on the playlist."
                    skipped > 0 -> "Added ${fresh.size}; $skipped already on the playlist."
                    else -> null
                }
            } catch (e: Exception) {
                _notice.value = friendlyError(e)
            }
        }
    }

    /** Choose my file…: this file plays for [item] on this device. */
    fun pickFor(item: Item, uri: Uri) {
        viewModelScope.launch {
            val file = MediaProbe.probe(app, uri)
            _candidates.value = (_candidates.value + file).distinctBy { it.path }
            _manual.value = _manual.value + (item.id to file)
            _notice.value = if (MediaMatch.compare(item, file) == MatchKind.MISMATCH) {
                "⚠ ${file.name} isn't the same length as the host's file. It will play anyway, but may drift out of step."
            } else null
        }
    }

    fun dismissNotice() {
        _notice.value = null
    }

    private fun matched(s: ScreenSession) = s.playlist.value.count { it.isLocal && it.id in _mapping.value }

    override fun onCleared() {
        val s = _session.value
        _session.value = null
        if (s != null) kotlinx.coroutines.runBlocking { s.close() }
        player.destroy()
    }
}
