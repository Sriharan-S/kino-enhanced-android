package me.sriharan.kino.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import me.sriharan.kino.core.identity.DeviceIdentity
import me.sriharan.kino.core.net.ConnectionClosed
import me.sriharan.kino.core.net.ScreenConnection
import me.sriharan.kino.core.net.TheatreApi
import me.sriharan.kino.core.net.TheatreException
import me.sriharan.kino.core.protocol.ChatMessage
import me.sriharan.kino.core.protocol.CoHostInfo
import me.sriharan.kino.core.protocol.CreateScreenRequest
import me.sriharan.kino.core.protocol.CreateScreenResponse
import me.sriharan.kino.core.protocol.Gif
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.protocol.ProtocolInfo
import me.sriharan.kino.core.protocol.Reaction
import me.sriharan.kino.core.protocol.ReadyCheck
import me.sriharan.kino.core.protocol.ResolveResponse
import me.sriharan.kino.core.protocol.Role
import me.sriharan.kino.core.protocol.ScreenInfo
import me.sriharan.kino.core.protocol.ServerError
import me.sriharan.kino.core.protocol.ServerMessage
import me.sriharan.kino.core.protocol.SubMeta
import me.sriharan.kino.core.protocol.ViewerInfo
import me.sriharan.kino.core.protocol.Welcome
import me.sriharan.kino.core.sync.ClockSync
import me.sriharan.kino.core.sync.Playback
import me.sriharan.kino.core.sync.StatusReporter
import me.sriharan.kino.core.sync.SyncEngine
import me.sriharan.kino.core.sync.SyncSettings
import me.sriharan.kino.core.sync.SyncStatus
import me.sriharan.kino.core.sync.SyncZone
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.TimeSource

/** One-off things that happen in a session (state lives in the session's StateFlows). */
sealed interface SessionEvent {
    /** A chat line arrived (not one already in a welcome snapshot). */
    data class ChatReceived(val message: ChatMessage) : SessionEvent

    /** The whole chat history was replaced (on reconnecting). */
    data object ChatReset : SessionEvent

    data class ReactionReceived(val reaction: Reaction) : SessionEvent

    /** The theatre refused a command or reported a problem. */
    data class Error(val error: ServerError) : SessionEvent

    /** The connection dropped; playback continues locally while reconnecting. */
    data object Reconnecting : SessionEvent

    data object Reconnected : SessionEvent

    /** The session is over: rejected, kicked, banned, closed, replaced, or reconnecting gave up. */
    data class Closed(val reason: String) : SessionEvent
}

/**
 * A viewer's live session in one screen: connection (with automatic reconnect), clock sync and the sync engine loop.
 * Ported from the Windows client's `ScreenSession` (the web client's `session.ts` matches it).
 *
 * State is in [StateFlow]s, updated as the theatre sends it; one-off happenings are [events]. Collect [events] before
 * acting on the session: a [SharedFlow] drops what is emitted while nobody collects (as an event with no handler).
 *
 * Concurrency: the session owns a [CoroutineScope] on a single-threaded view of [Dispatchers.Default]. Everything that
 * changes the session's state runs there, one thing at a time and in arrival order: received messages, connection
 * closes, the welcome, the tick loop, clock bursts and reconnecting. Messages arrive on OkHttp's reader thread and are
 * queued to it, except pongs, which are timed and recorded on arrival ([ClockSync] is thread-safe), so a busy queue
 * can't add to the measured round trip. Commands may be called from any thread. [close] cancels the scope.
 *
 * @param localNow The monotonic clock (ms) clock sync runs on. On Android pass one that keeps counting while the device
 *   sleeps (`SystemClock.elapsedRealtimeNanos`); `System.nanoTime` stops then, which would hide a sleep from the gap
 *   check (C-11.23) and leave the clock offset stale.
 */
class ScreenSession(
    player: Playback,
    settings: SyncSettings? = null,
    localNow: () -> Double = { ClockSync.monotonicMs() },
) {
    private val settings: SyncSettings = settings ?: SyncSettings.Default

    @OptIn(ExperimentalCoroutinesApi::class)
    private val dispatcher = Dispatchers.Default.limitedParallelism(1, "ScreenSession")
    private val logFailures = CoroutineExceptionHandler { _, e ->
        // A fire-and-forget task that failed (as an unobserved Task on Windows): log it, don't crash the app.
        Diag.add("session", "${e.javaClass.simpleName}: ${e.message}")
    }
    private val scope = CoroutineScope(SupervisorJob() + dispatcher + logFailures)

    /** Closes connections a newer one replaced. Never cancelled: each close ends within a few seconds. */
    private val leftovers = CoroutineScope(SupervisorJob() + Dispatchers.Default + logFailures)

    /** Received messages and closes, handled on [dispatcher] in arrival order. */
    private val inbox = Channel<() -> Unit>(Channel.UNLIMITED)

    @Volatile
    private var conn = ScreenConnection()
    val clock = ClockSync(localNow)

    @Volatile
    private var loop: Job? = null
    private val disposed = AtomicBoolean(false)

    // Needed to reconnect.
    private var api: TheatreApi? = null
    private var identity: DeviceIdentity? = null

    /** The screen's id (stable across new codes): what this device's per-screen choices are kept by. */
    @Volatile
    var screenId: String = ""
        private set

    /** The name sent in `hello` (joins and reconnects) and `name.set`. */
    @Volatile
    private var name = ""

    /** The name this session joins and reconnects with ([setName] changes it). */
    val displayName: String get() = name

    val engine: SyncEngine = SyncEngine(player, { clock.theatreNowMs }, { clock.localNowMs }, this.settings).apply { enabled = false }

    private val _code = MutableStateFlow("")
    val code: StateFlow<String> = _code.asStateFlow()

    @Volatile
    var joined: Welcome? = null
        private set

    private val _screen = MutableStateFlow<ScreenInfo?>(null)
    val screen: StateFlow<ScreenInfo?> = _screen.asStateFlow()

    private val _currentItem = MutableStateFlow<Item?>(null)
    val currentItem: StateFlow<Item?> = _currentItem.asStateFlow()

    private val _playlist = MutableStateFlow<List<Item>>(emptyList())
    val playlist: StateFlow<List<Item>> = _playlist.asStateFlow()

    private val _subs = MutableStateFlow<List<SubMeta>>(emptyList())

    /** Subtitle files shared in this screen (per item). */
    val subs: StateFlow<List<SubMeta>> = _subs.asStateFlow()

    private val _hold = MutableStateFlow<List<String>?>(null)

    /** Names the screen is paused for under "wait for everyone", or null (spec §14.10). */
    val hold: StateFlow<List<String>?> = _hold.asStateFlow()

    private val _ready = MutableStateFlow<ReadyCheck?>(null)

    /** The current or last ready check (spec §14.14). */
    val ready: StateFlow<ReadyCheck?> = _ready.asStateFlow()

    /** Set by the app when this viewer's file differs from the host's; reported as "mismatch". */
    @Volatile
    var fileMismatch: Boolean = false

    private var statusReporter = StatusReporter()

    private val _chat = MutableStateFlow<List<ChatMessage>>(emptyList())

    /** Recent chat, oldest first (the theatre keeps the last 100). */
    val chat: StateFlow<List<ChatMessage>> = _chat.asStateFlow()

    private val _viewers = MutableStateFlow<List<ViewerInfo>>(emptyList())
    val viewers: StateFlow<List<ViewerInfo>> = _viewers.asStateFlow()

    private val _roles = MutableStateFlow<List<Role>>(emptyList())
    val roles: StateFlow<List<Role>> = _roles.asStateFlow()

    private val _coHosts = MutableStateFlow<List<CoHostInfo>>(emptyList())

    /** Co-hosts in priority order, including ones who aren't present. */
    val coHosts: StateFlow<List<CoHostInfo>> = _coHosts.asStateFlow()

    private val _self = MutableStateFlow<ViewerInfo?>(null)

    /** This viewer's current entry. Roles, co-host status and permissions change during a session. */
    val self: StateFlow<ViewerInfo?> = _self.asStateFlow()

    private val _status = MutableStateFlow(engine.status)

    /** The sync engine's status, every tick. */
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    private val _reconnecting = MutableStateFlow(false)

    /** True while the connection has dropped and the session is trying to get back in. */
    val reconnecting: StateFlow<Boolean> = _reconnecting.asStateFlow()
    val isReconnecting: Boolean get() = _reconnecting.value

    private val _events = MutableSharedFlow<SessionEvent>(extraBufferCapacity = Channel.UNLIMITED)
    val events: SharedFlow<SessionEvent> = _events.asSharedFlow()

    val isHost: Boolean get() = self.value?.isHost == true

    /** The host, or the acting host while the host is away: re-anchors instead of being corrected. */
    val isTimelineAuthority: Boolean get() = self.value?.isTimelineAuthority == true

    /** Convenience for enabling controls. The theatre enforces permissions regardless. */
    fun can(permission: String): Boolean = self.value?.can(permission) == true

    private val _features = MutableStateFlow<List<String>>(emptyList())

    /** Additive features of this screen's theatre (from the welcome; empty on older theatres). */
    val features: StateFlow<List<String>> = _features.asStateFlow()

    /** The theatre lists [feature] ([ProtocolInfo.Features]). */
    fun supports(feature: String): Boolean = feature in _features.value

    /**
     * May this viewer see and share the code (C-6.11, protocol §4.5)? The same check whatever the theatre sends: older
     * theatres send everyone the current code, but only `screen.invite` holders are shown it.
     */
    val canInvite: Boolean get() = can(me.sriharan.kino.core.protocol.Permissions.SCREEN_INVITE)

    private fun emit(event: SessionEvent) {
        _events.tryEmit(event)
    }

    private suspend fun joinOrDispose(
        api: TheatreApi, identity: DeviceIdentity, code: String, screenId: String, name: String, password: String?, claim: String?,
    ) {
        try {
            withContext(dispatcher) {
                this@ScreenSession.api = api
                this@ScreenSession.identity = identity
                this@ScreenSession.screenId = screenId
                this@ScreenSession.name = name
                _code.value = code

                connect(password, claim, notify = false) // the welcome is applied as it arrives
                dropAfterWelcomeForTest?.invoke(this@ScreenSession)

                // Clock-sync burst before the engine starts acting on anchors (it stays disabled until then).
                pingBurst(this@ScreenSession.settings.burstSamples)

                // The connection may have closed during the burst (§14.3). If the theatre ended it (kicked, closed,
                // replaced), the join fails with that reason; a plain drop reconnects as usual once the loop runs.
                closedWhileJoining?.takeIf { it.isFinal }?.let { final ->
                    throw TheatreException(0, "connection closed (${final.reason})", if (final.status == 4001) final.reason else null)
                }
                engine.enabled = true
                loop = scope.launch { runLoop() }
                closedWhileJoining?.let { pending ->
                    closedWhileJoining = null
                    handleClose(pending)
                }
            }
        } catch (e: Throwable) {
            withContext(NonCancellable) { close() }
            throw e
        }
    }

    /**
     * Opens a fresh connection, sends hello and waits for the welcome. Rejections throw with their error code.
     * The welcome is applied in the message order, before anything the theatre sent after it.
     */
    private suspend fun connect(password: String?, claim: String?, notify: Boolean): Welcome {
        val c = ScreenConnection()
        val welcome = CompletableDeferred<Welcome>()
        c.onMessage = { msg ->
            if (msg is ServerMessage.PongMsg) {
                val t1 = clock.localNowMs // on arrival: queueing must not count as round trip
                if (c === conn) clock.addSample(msg.data.t0, msg.data.ts, t1)
            } else {
                inbox.trySend { handle(c, msg, welcome, notify) }
            }
        }
        c.onClosed = { info ->
            // A rejection closes with 4001 and the error code as the reason; fail the join at once instead of timing out.
            val failure = TheatreException(0, "connection closed (${info.reason})", if (info.status == 4001) info.reason else null)
            if (!scope.isActive) welcome.completeExceptionally(failure) // closing: nothing is handled any more
            inbox.trySend {
                welcome.completeExceptionally(failure)
                onConnectionClosed(c, info)
            }
        }

        val old = conn
        conn = c
        if (old !== c) leftovers.launch { old.close() } // fire and forget, as on Windows; finishes even while closing

        c.connect(api!!.webSocketUrl(code.value))
        c.send(
            "hello", obj(
                "protocol" to ProtocolInfo.VERSION,
                "token" to identity!!.tokenFor(screenId),
                "name" to name,
                "device" to Kino.DEVICE,
                "password" to password,
                "claim" to claim,
            )
        )
        val w = withTimeoutOrNull(10.seconds) { welcome.await() }
        if (w == null) {
            welcome.cancel()
            throw TimeoutException("The operation has timed out.")
        }
        return w
    }

    private fun handle(c: ScreenConnection, msg: ServerMessage, welcome: CompletableDeferred<Welcome>, notify: Boolean) {
        if (msg is ServerMessage.WelcomeMsg) {
            if (welcome.complete(msg.data)) applyWelcome(msg.data, notify)
        } else if (msg is ServerMessage.ErrorMsg && !welcome.isCompleted) {
            welcome.completeExceptionally(TheatreException(0, msg.data.message, msg.data.code))
        }
        if (c === conn) onMessage(msg)
    }

    private fun applyWelcome(w: Welcome, notify: Boolean) {
        joined = w
        _features.value = w.features
        _screen.value = w.screen
        _code.value = w.screen.code
        _currentItem.value = w.item
        _playlist.value = w.playlist
        _subs.value = w.subs
        _hold.value = w.hold
        _ready.value = w.ready
        statusReporter = StatusReporter() // the theatre starts us at "sync" again
        _chat.value = w.chat.toList()
        _roles.value = w.roles
        _coHosts.value = w.coHosts
        setViewers(w.viewers, w.self)
        engine.applyAnchor(w.anchor)
        // The other state flows have their new values already (a flow emits only what changed).
        if (notify) emit(SessionEvent.ChatReset)
    }

    private fun onConnectionClosed(c: ScreenConnection, info: ConnectionClosed) {
        if (c !== conn || disposed.get()) return // stale socket, or leaving
        if (loop == null) {
            // Still joining: before the welcome the join fails by itself; after it, the join handles this when the clock
            // burst ends (it used to be dropped, leaving a session that looked joined but was offline).
            closedWhileJoining = info
            return
        }
        handleClose(info)
    }

    /** A close by the theatre (kicked, closed, replaced) ends the session; a drop reconnects. */
    private fun handleClose(info: ConnectionClosed) {
        if (info.isFinal) {
            emitClosed(info.reason)
            return
        }
        if (!_reconnecting.value) {
            _reconnecting.value = true
            scope.launch { reconnectLoop(info.reason) }
        }
    }

    /**
     * Network drop: keep playing on the last anchor and rejoin with the same token (no password needed: the theatre
     * remembers us). Gives up after [RECONNECT_WINDOW], or at once on a real rejection.
     */
    /** A close that arrived between the welcome and the loop starting (on the session's thread). */
    private var closedWhileJoining: ConnectionClosed? = null
    private val closedRaised = AtomicBoolean(false)

    /** [SessionEvent.Closed] once: a refused reconnect closes the socket (4001) and fails the reconnect, and both used to
     *  report it. */
    private fun emitClosed(reason: String) {
        if (closedRaised.compareAndSet(false, true)) emit(SessionEvent.Closed(reason))
    }

    private suspend fun reconnectLoop(firstReason: String) {
        var reason = firstReason
        emit(SessionEvent.Reconnecting)
        val started = TimeSource.Monotonic.markNow()
        var attempt = 0
        while (!disposed.get() && started.elapsedNow() < RECONNECT_WINDOW) {
            try {
                delay(RECONNECT_DELAYS[min(attempt, RECONNECT_DELAYS.size - 1)])
                connect(null, null, notify = true)
                _reconnecting.value = false
                emit(SessionEvent.Reconnected)
                scope.launch { pingBurst(settings.burstSamples) } // a full burst, as on joining (§14.3; the web does the same)
                return
            } catch (e: CancellationException) {
                throw e // closing
            } catch (e: Exception) {
                // A rejection by the theatre (status 0, with a code) or a screen that's gone ends it; anything else retries.
                if (e is TheatreException && ((e.status == 0 && e.code != null) || e.status == 404)) {
                    _reconnecting.value = false
                    if (!disposed.get()) emitClosed(e.code ?: "closed") // banned, closed, full…
                    return
                }
                if (disposed.get()) return
                reason = e.message ?: e.javaClass.simpleName // still offline; try again
            }
            attempt++
        }
        _reconnecting.value = false
        if (!disposed.get()) emitClosed("couldn't reconnect ($reason)")
    }

    // ---- Commands (the theatre validates permissions) ---------------------------------

    private fun send(type: String, data: JsonElement? = null) = conn.send(type, data)

    suspend fun play() = send("play")
    suspend fun pause() = send("pause")
    suspend fun seek(seconds: Double) = send("seek", obj("to" to seconds))

    // Every name sent is safe ([NewItem.safe]): the theatre refuses an empty or over-long one.
    suspend fun loadLocal(fileName: String, duration: Double?) = load(NewItem.local(fileName, duration))

    suspend fun loadUrl(url: String, name: String, duration: Double?) = load(NewItem.link(url, name, duration))

    /** Open now for a YouTube video: [url] is its watch page ([me.sriharan.kino.core.media.YouTube.watchUrl]). */
    suspend fun loadYouTube(url: String, name: String) = load(NewItem("youtube", name, null, url))

    private suspend fun load(item: NewItem) = item.safe().let {
        send("load", obj("kind" to it.kind, "name" to it.name, "duration" to it.duration, "url" to it.url))
    }

    // ---- Display name (C-3.2) -------------------------------------------------------------------

    /**
     * Changes your name in the screen now, on theatres with `name.set` (C-3.2); later `hello`s (reconnects) carry it
     * too. False when the theatre can't (the name then applies from the next join) or nothing is left of the name. An
     * unchanged name isn't sent (the theatre would ignore it).
     */
    suspend fun setName(newName: String): Boolean {
        val clean = cleanName(newName) ?: return false
        if (!supports(ProtocolInfo.Features.NAME_SET)) return false
        if (clean == name) return true
        name = clean
        send("name.set", obj("name" to clean))
        return true
    }

    // ---- Playlist (§13) ----------------------------------------------------------------------

    /**
     * A playlist entry to add. Local files share only their name and duration, never the path. Its name is made safe when
     * it is sent ([safe]).
     */
    data class NewItem(val kind: String, val name: String, val duration: Double?, val url: String? = null) {
        /**
         * The item with a name the theatre takes (Windows 0.4.1, wiki Reference-Playlist-and-Media §4.4): cleaned, never
         * empty, at most 260 characters for a local file (its name, so matching is unchanged) and 200 for a link (else
         * the link's own name, [me.sriharan.kino.core.media.LinkName.forUrl]) or a YouTube title.
         */
        fun safe(): NewItem {
            val n = me.sriharan.kino.core.media.LinkName
            val clean = when (kind) {
                "local" -> n.safe(name, "Video file", n.THEATRE_MAX_LENGTH)
                "url" -> n.clean(name) ?: n.forUrl(url ?: "")
                "youtube" -> n.safe(name, "YouTube video")
                else -> n.safe(name, "Video")
            }
            return if (clean == name) this else copy(name = clean)
        }

        companion object {
            fun local(fileName: String, duration: Double?) = NewItem("local", fileName, duration)
            fun link(url: String, name: String, duration: Double? = null) = NewItem("url", name, duration, url)

            /** The watch page of [videoId] ([me.sriharan.kino.core.media.YouTube.watchUrl]). */
            fun youTube(videoId: String, name: String, duration: Double? = null) =
                NewItem("youtube", name, duration, me.sriharan.kino.core.media.YouTube.watchUrl(videoId))
        }
    }

    suspend fun addToPlaylist(items: Iterable<NewItem>, at: Int? = null) = send(
        "playlist.add",
        obj("items" to items.map { it.safe() }.map { obj("kind" to it.kind, "name" to it.name, "duration" to it.duration, "url" to it.url) }, "at" to at),
    )

    suspend fun removeItem(itemId: String) = send("playlist.remove", obj("id" to itemId))
    suspend fun moveItem(itemId: String, to: Int) = send("playlist.move", obj("id" to itemId, "to" to to))
    suspend fun playItem(itemId: String) = send("playlist.play", obj("id" to itemId))

    /** YouTube items end when everyone has finished (spec §14.13): report that this player reached the end. */
    suspend fun reportEnded(itemId: String) = send("item.ended", obj("id" to itemId))

    suspend fun skip(next: Boolean) = send("skip", obj("direction" to if (next) "next" else "previous"))

    suspend fun setAutoAdvance(on: Boolean) = send("settings.update", obj("autoAdvance" to on))

    // ---- Chat (§18) ------------------------------------------------------------------------------

    suspend fun sendChat(text: String) = send("chat.send", obj("text" to text))

    /** Only the GIF's URL (and size) is sent; the theatre accepts URLs from GIF services only. */
    suspend fun sendGif(gif: Gif) =
        send("chat.gif", obj("url" to gif.url, "width" to gif.width, "height" to gif.height, "title" to gif.title))

    suspend fun react(emoji: String) = send("react", obj("emoji" to emoji))

    // ---- Subtitles (§17) ----------------------------------------------------------------------------

    /** Shares a subtitle file for an item with everyone (needs `subtitles.share`). Only the file's name and contents are sent. */
    suspend fun shareSubtitle(itemId: String, path: String): SubMeta {
        val format = subtitleFormatOf(path) ?: throw TheatreException(400, "subtitles must be .srt, .vtt, .ass or .ssa")
        val content = withContext(Dispatchers.IO) { File(path).readBytes() }
        return api!!.uploadSubtitle(code.value, identity!!.tokenFor(screenId), itemId, fileNameOf(path), format, content)
    }

    /**
     * As [shareSubtitle] for a file the app has already read (on Android, one picked through the system's document
     * picker, which gives a name and a stream rather than a path).
     */
    suspend fun shareSubtitle(itemId: String, fileName: String, content: ByteArray): SubMeta {
        val format = subtitleFormatOf(fileName) ?: throw TheatreException(400, "subtitles must be .srt, .vtt, .ass or .ssa")
        return api!!.uploadSubtitle(code.value, identity!!.tokenFor(screenId), itemId, fileNameOf(fileName), format, content)
    }

    suspend fun downloadSubtitle(sub: SubMeta): ByteArray =
        api!!.downloadSubtitle(code.value, identity!!.tokenFor(screenId), sub.id)

    suspend fun unshareSubtitle(id: String) = send("subs.unshare", obj("id" to id))

    /**
     * Tracks for everyone (`item.tracks`, docs §13.8, protocol §4.6): sets one part of an item, `audio` or `subtitle`, to a
     * default and/or a lock (each a track as this device describes it, or "off" for subtitles), or clears it with
     * [default] and [allowed] both null. Needs `tracks.control` and the feature; the theatre validates the rest.
     */
    suspend fun setItemTracks(itemId: String, part: me.sriharan.kino.core.media.TrackPart, default: me.sriharan.kino.core.media.TrackChoice?, allowed: List<me.sriharan.kino.core.media.TrackChoice>?) {
        val value: JsonElement = if (default == null && allowed == null) JsonNull else JsonObject(
            mapOf(
                "default" to (default?.let(me.sriharan.kino.core.media.TrackMatch::toJson) ?: JsonNull),
                "allowed" to (allowed?.let { JsonArray(it.map(me.sriharan.kino.core.media.TrackMatch::toJson)) } ?: JsonNull),
            ),
        )
        // The nulls matter here (a cleared part, any track allowed), so they are kept.
        conn.send("item.tracks", JsonObject(mapOf("id" to JsonPrimitive(itemId), part.wire to value)), keepNulls = true)
    }

    /** The host gives a link its length once the player knows it, so the screen can end it (C-14.3). */
    suspend fun setItemDuration(id: String, duration: Double) = send("item.duration", obj("id" to id, "duration" to duration))

    // ---- Buffering policy and ready check --------------------------------------------------------

    /** "Resume anyway" while the screen waits for someone (needs `playback.toggle`). */
    suspend fun releaseHold() = send("hold.release")

    suspend fun startReadyCheck() = send("ready.start")
    suspend fun answerReady(id: Long, ready: Boolean) = send("ready.answer", obj("id" to id, "ready" to ready))

    suspend fun setBufferingPolicy(waitForEveryone: Boolean) =
        send("settings.update", obj("bufferingPolicy" to if (waitForEveryone) "wait" else "keep"))

    // ---- Screen settings & invites -------------------------------------------------------

    /** Changes screen settings (`screen.settings`). Only the given fields change; a password is needed to go private. */
    suspend fun updateSettings(
        name: String? = null, isPrivate: Boolean? = null, password: String? = null, hidden: Boolean? = null,
        maxViewers: Int? = null, showDevices: Boolean? = null,
        /** Only where the theatre has `lobby.nowPlaying` ([ScreenInfo.showNowPlaying] not null), C-4.8. */
        showNowPlaying: Boolean? = null,
        /** Only where the theatre has `youtube.quality`: "auto" or a height (sent as a number), docs §6.3. */
        youtubeQuality: String? = null,
    ) = send(
        "settings.update", obj(
            "name" to name,
            "visibility" to isPrivate?.let { if (it) "private" else "public" },
            "password" to if (password.isNullOrEmpty()) null else password,
            "hidden" to hidden,
            "maxViewers" to maxViewers,
            "showDevices" to showDevices,
            "showNowPlaying" to showNowPlaying,
            "youtubeQuality" to youtubeQuality?.let(me.sriharan.kino.core.media.YouTubeQuality::wireValue),
        )
    )

    /** New screen code (`screen.invite`); the old code and links stop working. */
    suspend fun regenerateCode() = send("code.regenerate")

    // ---- Roles, moderation, host actions (theatre checks permissions and hierarchy) ------------

    suspend fun createRole(name: String, colour: String?, permissions: Iterable<String>, position: Int? = null) =
        send("roles.create", obj("name" to name, "colour" to colour, "permissions" to permissions.toList(), "position" to position))

    /** A custom role's name, colour (null clears it) and rank, for [updateRole]. */
    data class RoleDetails(val name: String, val colour: String?, val position: Int)

    /** Custom roles: name, colour (null clears it), permissions and rank. The Viewer role: permissions only. */
    suspend fun updateRole(id: String, permissions: Iterable<String>, details: RoleDetails? = null) {
        // An explicit null colour is sent (keepNulls), as the Windows client's dictionary does.
        val data = linkedMapOf<String, Any?>("id" to id, "permissions" to permissions.toList())
        if (details != null) {
            data["name"] = details.name
            data["colour"] = details.colour
            data["position"] = details.position
        }
        conn.send("roles.update", toJson(data), keepNulls = true)
    }

    suspend fun deleteRole(id: String) = send("roles.delete", obj("id" to id))

    suspend fun assignRole(viewerId: String, roleId: String, assigned: Boolean) =
        send("roles.assign", obj("viewer" to viewerId, "role" to roleId, "assigned" to assigned))

    suspend fun setOverrides(viewerId: String, allow: Iterable<String>, deny: Iterable<String>) =
        send("viewer.overrides", obj("viewer" to viewerId, "allow" to allow.toList(), "deny" to deny.toList()))

    suspend fun mute(viewerId: String, muted: Boolean) = send("viewer.mute", obj("viewer" to viewerId, "muted" to muted))
    suspend fun kick(viewerId: String) = send("viewer.kick", obj("viewer" to viewerId))
    suspend fun ban(viewerId: String) = send("viewer.ban", obj("viewer" to viewerId))

    /** Host only: co-hosts in priority order. */
    suspend fun setCoHosts(viewerIds: Iterable<String>) = send("cohosts.set", obj("viewers" to viewerIds.toList()))

    suspend fun transferHost(viewerId: String) = send("host.transfer", obj("viewer" to viewerId))
    suspend fun closeScreen() = send("screen.close")

    /** Host only: adds a co-host at the lowest priority, or removes one. Keeps co-hosts who aren't present. */
    suspend fun setCoHost(viewerId: String, coHost: Boolean) {
        val ids = coHosts.value.map { it.id }.filter { it != viewerId }.toMutableList()
        if (coHost) ids.add(viewerId)
        setCoHosts(ids)
    }

    /** Host only: moves a co-host up (-1) or down (+1) in priority. */
    suspend fun moveCoHost(viewerId: String, delta: Int) {
        val ids = coHosts.value.map { it.id }.toMutableList()
        val i = ids.indexOf(viewerId)
        val j = i + delta
        if (i < 0 || j < 0 || j >= ids.size) return
        ids[i] = ids[j].also { ids[j] = ids[i] }
        setCoHosts(ids)
    }

    // ---- Internals -------------------------------------------------------------------

    private fun setViewers(viewers: List<ViewerInfo>, self: ViewerInfo?) {
        _viewers.value = viewers
        val myId = self?.id ?: joined?.self?.id
        _self.value = viewers.firstOrNull { it.id == myId } ?: self ?: _self.value
        // Becoming acting host (or handing control back) switches the engine between correcting and re-anchoring.
    }

    private var lastViewersLog: String? = null
    private var lastZone: SyncZone? = null

    /** What arrived, for the diagnostics log (C-19.8): no chat, no names of files. */
    private fun logMessage(msg: ServerMessage) {
        when (msg) {
            is ServerMessage.PongMsg, is ServerMessage.ChatMsg, is ServerMessage.ReactMsg, is ServerMessage.RolesMsg -> return
            is ServerMessage.AnchorMsg -> Diag.add("recv", "anchor ${Diag.short(msg.data)} theatreNow=${fixed(clock.theatreNowMs, 0)}")
            is ServerMessage.ItemMsg -> Diag.add("recv", msg.data?.let { "item ${it.id} ${it.kind} duration=${number(it.duration)}" } ?: "item none")
            is ServerMessage.PlaylistMsg -> Diag.add("recv", "playlist ${msg.data.joinToString(" ") { "${it.id}:${it.kind}:${number(it.duration)}" }}")
            is ServerMessage.SubsMsg -> Diag.add("recv", "subs ${msg.data.size}")
            is ServerMessage.ViewersMsg -> {
                val line = msg.data.joinToString(" ") { x ->
                    val tag = if (x.isHost) "(host)" else if (x.actingHost) "(acting)" else ""
                    "${x.id.take(6)}$tag:${x.device ?: ""}:${x.status}:${if (x.connected) "on" else "away"}"
                }
                if (line == lastViewersLog) return
                lastViewersLog = line
                Diag.add("recv", "viewers $line")
            }
            else -> Diag.add("recv", "${msg.javaClass.simpleName.replace("Msg", "").lowercase(Locale.ROOT)} ${Diag.short(logged(msg), 200)}")
        }
    }

    private fun onMessage(msg: ServerMessage) {
        logMessage(msg)
        when (msg) {
            is ServerMessage.PongMsg -> {} // recorded on arrival, on the reader thread (see connect)
            // Safe before clock sync completes: the engine stays disabled until then.
            is ServerMessage.AnchorMsg -> engine.applyAnchor(msg.data)
            is ServerMessage.PlaylistMsg -> _playlist.value = msg.data
            is ServerMessage.ChatMsg -> {
                val chat = _chat.value
                if (chat.any { it.id == msg.data.id }) return // already in a welcome snapshot
                _chat.value = (chat + msg.data).let { if (it.size > 100) it.drop(1) else it }
                emit(SessionEvent.ChatReceived(msg.data))
            }
            is ServerMessage.SubsMsg -> _subs.value = msg.data
            is ServerMessage.HoldMsg -> _hold.value = msg.data
            is ServerMessage.ReadyMsg -> _ready.value = msg.data
            is ServerMessage.ReactMsg -> emit(SessionEvent.ReactionReceived(msg.data))
            is ServerMessage.ItemMsg -> _currentItem.value = msg.data
            is ServerMessage.ViewersMsg -> setViewers(msg.data, null)
            is ServerMessage.RolesMsg -> _roles.value = msg.data
            is ServerMessage.CoHostsMsg -> _coHosts.value = msg.data
            is ServerMessage.ScreenMsg -> {
                _screen.value = msg.data
                _code.value = msg.data.code
            }
            is ServerMessage.ErrorMsg -> emit(SessionEvent.Error(msg.data))
            is ServerMessage.WelcomeMsg, is ServerMessage.Unknown -> {}
        }
    }

    private val bursting = AtomicBoolean(false)

    /** Clock bursts started (one at a time; a request while one runs is dropped). */
    @Volatile
    internal var burstsRun: Int = 0
        private set

    /**
     * One clock-sync round at a time, as the web does: a gap burst, the 2-minute re-sync and the burst after a reconnect
     * could otherwise overlap (a burst waits between pings) and mix their samples into one commit.
     */
    private suspend fun pingBurst(samples: Int) {
        if (!bursting.compareAndSet(false, true)) return
        try {
            burstsRun++
            runBurst(samples)
        } finally {
            bursting.set(false)
        }
    }

    private suspend fun runBurst(samples: Int) {
        repeat(samples) {
            conn.send("ping", obj("t0" to clock.localNowMs - pingHeadStartForTestMs))
            delay(settings.burstInterval)
        }
        delay(500) // let the last pongs arrive

        // A re-sync round that saw the RTT jump (C-11.4): don't let it move the clock; measure the new path fully.
        val pending = clock.pendingRttMs
        if (samples < settings.burstSamples && clock.isSynced && ClockSync.rttJumped(pending, clock.rttMs) &&
            clock.localNowMs - lastRttJumpBurst >= SyncSettings.RTT_JUMP_COOLDOWN.toDouble(DurationUnit.MILLISECONDS)
        ) {
            lastRttJumpBurst = clock.localNowMs
            rttJumpBursts++
            Diag.add("clock", "rtt jumped to ${fixed(pending, 1)} ms (was ${fixed(clock.rttMs, 1)}): full burst")
            clock.discardSamples()
            runBurst(settings.burstSamples) // inside this round, so the guard stays held
            return
        }
        if (clock.commit()) {
            Diag.add("clock", "offset=${fixed(clock.offset, 1)} rtt=${fixed(clock.rttMs, 1)}")
            conn.send("rtt", obj("value" to Math.rint(clock.rttMs * 10) / 10)) // Math.Round(x, 1): to even, as .NET
        }
    }

    /** Test hook: the next tick comes this much later than it did, as after a sleep (bits of a Double). */
    private val tickGapForTest = AtomicLong(0.0.toRawBits())

    /** Test hook: the next tick comes this much later than it did, as after a sleep. */
    internal fun simulateTickGap(ms: Double) = tickGapForTest.set(ms.toRawBits())

    private var lastRttJumpBurst = Double.NEGATIVE_INFINITY

    /** Full clock bursts run because a re-sync round saw the RTT jump (C-11.4). */
    @Volatile
    internal var rttJumpBursts: Int = 0
        private set

    /**
     * Tests only: each ping claims it left this much earlier, so the measured path is this much longer (a local
     * theatre answers in about 1 ms, which could never count as an RTT jump).
     */
    @Volatile
    internal var pingHeadStartForTestMs: Double = 0.0

    /** Test hook: runs one re-sync round now, as the 2-minute timer does. */
    internal suspend fun resyncNow() = withContext(dispatcher) { pingBurst(settings.resyncSamples) }

    /** Full clock bursts run because of a tick gap (C-11.23). */
    @Volatile
    internal var gapBursts: Int = 0
        private set

    private suspend fun runLoop() {
        // As .NET's PeriodicTimer: ticks on a fixed schedule; after a stall, one tick at once, then on schedule again.
        val tickMs = settings.tick.toDouble(DurationUnit.MILLISECONDS)
        var last = clock.localNowMs
        var lastResync = last
        var next = last + tickMs

        while (true) {
            val wait = next - clock.localNowMs
            if (wait > 0) delay(wait.milliseconds)
            next += tickMs
            if (next <= clock.localNowMs) next = clock.localNowMs + tickMs

            val now = clock.localNowMs
            val gap = now - last + Double.fromBits(tickGapForTest.getAndSet(0.0.toRawBits()))
            engine.tick(engineStep(gap))
            last = now
            if (gap > 1000) Diag.add("tick", "late by ${fixed(gap, 0)} ms")
            // The clock may have jumped while the device slept, and the connection may have survived it (a short
            // suspend, a lock): re-sync the clock fully, as on joining, rather than wait for the next re-sync.
            if (gap > GAP_MS && !isReconnecting) {
                lastResync = now
                gapBursts++
                scope.launch { pingBurst(settings.burstSamples) }
            }
            val st = engine.status
            if (st.zone != lastZone) {
                Diag.add("zone", "${lastZone?.toString() ?: "none"} → ${st.zone} drift=${fixed(st.drift, 3)} rate=${fixed(st.rate, 4)}")
                lastZone = st.zone
            }
            _status.value = st
            if (!isReconnecting) {
                val report = statusReporter.update(st.zone, fileMismatch, now, st.drift)
                if (report != null) conn.send("status", obj("value" to report))
            }

            if (!isReconnecting && now - lastResync >= settings.resyncEvery.toDouble(DurationUnit.MILLISECONDS)) {
                lastResync = now
                scope.launch { pingBurst(settings.resyncSamples) }
            }
        }
    }

    /** Test hook: simulates a network drop, which should trigger a silent reconnect. */
    internal fun simulateNetworkDrop() = conn.abort()

    /** Leaves the screen. Sends `leave` first so the theatre frees the seat at once (no reconnect grace). Idempotent. */
    suspend fun close() {
        if (!disposed.compareAndSet(false, true)) return
        withContext(NonCancellable) {
            val loopJob = loop
            val c = conn
            if (loopJob != null && c.isOpen) c.send("leave")
            engine.enabled = false // the player is no longer driven by this screen (as the web)
            scope.cancel()
            inbox.close()
            if (loopJob != null) withTimeoutOrNull(1000) { loopJob.join() }
            conn.close()
        }
    }

    init {
        scope.launch {
            for (handle in inbox) {
                try {
                    handle()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Diag.add("session", "handling a message failed: ${e.javaClass.simpleName}: ${e.message}")
                }
            }
        }
    }

    companion object {
        /** Test hook: runs right after the welcome of a join (e.g. to drop the connection during its clock burst). */
        @Volatile
        internal var dropAfterWelcomeForTest: ((ScreenSession) -> Unit)? = null

        /** How long to keep trying after the connection drops. Matches the theatre's reconnect grace. */
        val RECONNECT_WINDOW: Duration = 60.seconds

        private val RECONNECT_DELAYS = listOf(300.milliseconds, 1.seconds, 2.seconds, 3.seconds, 5.seconds)

        /** The fixed reaction set (spec §18). */
        val REACTIONS: List<String> = listOf("👍", "❤️", "😂", "😮", "😢", "🔥", "👏", "🎉")

        val SUBTITLE_FORMATS: List<String> = listOf("srt", "vtt", "ass", "ssa")

        /** A tick this late means the device slept, was locked into a suspend, or the app froze (§14.11; as the web). */
        const val GAP_MS = 3000.0

        /** The engine's step for a tick: capped at 1 s, so a long gap isn't one huge correction step. */
        fun engineStep(elapsedMs: Double): Double = min(max(elapsedMs, 0.0), 1000.0) / 1000.0

        /** "srt", "vtt", "ass" or "ssa" from the file name, or null if it isn't a supported subtitle file. */
        fun subtitleFormatOf(path: String): String? {
            val name = fileNameOf(path)
            val dot = name.lastIndexOf('.')
            val ext = if (dot < 0) "" else name.substring(dot + 1).lowercase(Locale.ROOT)
            return if (ext in SUBTITLE_FORMATS) ext else null
        }

        /** Path.GetFileName: the part after the last `/` or `\` (either, as on Windows). */
        private fun fileNameOf(path: String): String = path.substring(max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1)

        /** Creates a screen on the theatre and joins it as host. */
        suspend fun create(
            api: TheatreApi, identity: DeviceIdentity, player: Playback, req: CreateScreenRequest, displayName: String,
            localNow: () -> Double = { ClockSync.monotonicMs() },
        ): Pair<ScreenSession, CreateScreenResponse> {
            val created = api.createScreen(req)
            val session = ScreenSession(player, localNow = localNow)
            session.joinOrDispose(api, identity, created.code, created.screenId, displayName, password = null, claim = created.claim)
            return Pair(session, created)
        }

        /** Resolves a code and joins the screen. */
        suspend fun joinByCode(
            api: TheatreApi, identity: DeviceIdentity, player: Playback, code: String, displayName: String, password: String? = null,
        ): ScreenSession {
            val resolved = api.resolve(code) ?: throw TheatreException(404, "screen not found")
            return joinResolved(api, identity, player, resolved, displayName, password)
        }

        /** Joins a screen that has already been resolved (e.g. by [me.sriharan.kino.core.net.TheatreNetwork.resolve]). */
        suspend fun joinResolved(
            api: TheatreApi, identity: DeviceIdentity, player: Playback, resolved: ResolveResponse, displayName: String,
            password: String? = null,
            localNow: () -> Double = { ClockSync.monotonicMs() },
        ): ScreenSession {
            val session = ScreenSession(player, localNow = localNow)
            session.joinOrDispose(api, identity, resolved.code, resolved.screenId, displayName, password, claim = null)
            return session
        }

        /** The theatre's longest display name (`LIMITS.displayName`). */
        const val MAX_NAME_LENGTH = 32

        /** JavaScript's `\s` (the theatre cleans names with it): ASCII white space and the Unicode spaces. */
        private val WHITESPACE = Regex("[\\s\u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000\ufeff]+")
        private val CONTROL = Regex("[\u0000-\u001f\u007f]")

        /**
         * A display name as the theatre keeps it (`cleanName` in theatre/src/protocol.ts; Windows' `CleanName`): control
         * characters dropped, runs of white space made one space, trimmed, then cut to 32 characters (never inside a
         * surrogate pair) and trimmed again. Null when nothing is left.
         */
        fun cleanName(raw: String?): String? {
            if (raw == null) return null
            var t = WHITESPACE.replace(CONTROL.replace(raw, ""), " ").trim()
            if (t.length > MAX_NAME_LENGTH) {
                val cut = if (Character.isHighSurrogate(t[MAX_NAME_LENGTH - 1])) MAX_NAME_LENGTH - 1 else MAX_NAME_LENGTH
                t = t.substring(0, cut).trimEnd()
            }
            return t.ifEmpty { null }
        }

        /** Formats as .NET's "0", "0.0"… custom formats. */
        private fun fixed(v: Double, decimals: Int): String = String.format(Locale.ROOT, "%.${decimals}f", v)

        /** A nullable number as .NET interpolates it: empty for null, no ".0" for whole numbers. */
        private fun number(v: Double?): String = when {
            v == null -> ""
            v == Math.rint(v) && !v.isInfinite() && kotlin.math.abs(v) < 1e15 -> v.toLong().toString()
            else -> v.toString()
        }

        /** A message's body for the log, as System.Text.Json writes the Windows record: `{"data": …}`. */
        private fun logged(msg: ServerMessage): JsonElement {
            val j = ProtocolInfo.json
            val data: JsonElement = when (msg) {
                is ServerMessage.WelcomeMsg -> j.encodeToJsonElement(msg.data)
                is ServerMessage.CoHostsMsg -> j.encodeToJsonElement(msg.data)
                is ServerMessage.ScreenMsg -> j.encodeToJsonElement(msg.data)
                is ServerMessage.ReadyMsg -> msg.data?.let { j.encodeToJsonElement(it) } ?: JsonNull
                is ServerMessage.HoldMsg -> msg.data?.let { j.encodeToJsonElement(it) } ?: JsonNull
                is ServerMessage.ErrorMsg -> j.encodeToJsonElement(msg.data)
                is ServerMessage.Unknown -> return JsonObject(mapOf("type" to JsonPrimitive(msg.type)))
                else -> JsonNull
            }
            return if (data is JsonNull) JsonObject(emptyMap()) else JsonObject(mapOf("data" to data))
        }

        /** An anonymous object, as the Windows client sends: null fields are left out when sending. */
        private fun obj(vararg fields: Pair<String, Any?>): JsonObject = JsonObject(fields.associate { (k, v) -> k to toJson(v) })

        private fun toJson(v: Any?): JsonElement = when (v) {
            null -> JsonNull
            is JsonElement -> v
            is String -> JsonPrimitive(v)
            is Number -> JsonPrimitive(v)
            is Boolean -> JsonPrimitive(v)
            is Map<*, *> -> JsonObject(v.entries.associate { (k, x) -> k.toString() to toJson(x) })
            is Iterable<*> -> JsonArray(v.map(::toJson))
            else -> throw IllegalArgumentException("can't send a ${v.javaClass.simpleName}")
        }
    }
}
