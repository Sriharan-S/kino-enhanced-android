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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.sriharan.kino.KinoApplication
import me.sriharan.kino.core.Diag
import me.sriharan.kino.core.DiagReport
import me.sriharan.kino.core.NoticeStack
import me.sriharan.kino.core.ScreenSession
import me.sriharan.kino.core.SessionEnd
import me.sriharan.kino.core.SessionEvent
import me.sriharan.kino.core.media.BesideSubtitles
import me.sriharan.kino.core.media.FolderMedia
import me.sriharan.kino.core.media.GoogleDrive
import me.sriharan.kino.core.log.KinoLog
import me.sriharan.kino.core.media.Incoming
import me.sriharan.kino.core.media.SubChoice
import me.sriharan.kino.core.media.LinkAnswer
import me.sriharan.kino.core.media.LinkItems
import me.sriharan.kino.core.media.LinkKind
import me.sriharan.kino.core.media.LinkName
import me.sriharan.kino.core.media.LinkProbe
import me.sriharan.kino.core.media.PlaybackProblems
import me.sriharan.kino.core.media.PlayerPrefs
import me.sriharan.kino.core.media.RelativeSeek
import me.sriharan.kino.core.media.ResumePositions
import me.sriharan.kino.core.media.Solo
import me.sriharan.kino.core.media.LocalFile
import me.sriharan.kino.core.media.MakeScreen
import me.sriharan.kino.core.media.MatchKind
import me.sriharan.kino.core.media.MediaMatch
import me.sriharan.kino.core.media.YouTube
import me.sriharan.kino.core.net.ResolvedScreen
import me.sriharan.kino.core.net.TheatreApi
import me.sriharan.kino.core.net.TheatreEntry
import me.sriharan.kino.core.protocol.CreateScreenRequest
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.core.sync.PlaybackSwitch
import me.sriharan.kino.core.sync.SyncSettings
import me.sriharan.kino.data.MediaPrefs
import me.sriharan.kino.data.ResumePrefs
import me.sriharan.kino.player.FolderFiles
import me.sriharan.kino.player.MediaProbe
import me.sriharan.kino.player.MpvPlayer
import me.sriharan.kino.player.PlaybackService
import me.sriharan.kino.player.YouTubePlayer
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

    /** YouTube items' player (§14); its WebView is made on the first YouTube item. */
    val youtube = YouTubePlayer(app)

    /** What the sync engine drives: libmpv, or the YouTube player while a YouTube item is current (§9.1). */
    private val playback = PlaybackSwitch(player)

    /** A YouTube item is current: the video area shows the YouTube player and the time comes from it. */
    private val _youTubeActive = MutableStateFlow(false)
    val youTubeActive: StateFlow<Boolean> = _youTubeActive.asStateFlow()

    /** YouTube's own controls on this device (the Audio track sheet's switch). */
    private val _youTubeControls = MutableStateFlow(false)
    val youTubeControls: StateFlow<Boolean> = _youTubeControls.asStateFlow()
    private var ytLoading: Pair<String, String>? = null // item id, video id (YouTube's player)

    // ---- Native YouTube (docs §15.6): libmpv with NewPipe Extractor; YouTube's player is the fallback ----------

    private val ytExtractor = me.sriharan.kino.player.YouTubeExtractor(app.http)

    /** Items that play in YouTube's player for the rest of the session, and why (item id → reason). */
    private val ytFallback = mutableMapOf<String, String>()

    /** Items whose stream failed once after it had started and were opened again natively (one retry each). */
    private val ytRetried = mutableSetOf<String>()

    /** The last extraction (video id → what was found), reused when only the quality changes. */
    private var ytFound: Pair<String, me.sriharan.kino.player.YouTubeExtractor.Found>? = null

    /** What libmpv plays for the current YouTube item. */
    private var ytSelection: me.sriharan.kino.core.media.YouTubeStreams.Selection? = null
    private var ytJob: Job? = null
    private var ytWatch: Job? = null

    /** The screen's YouTube quality (null: Auto) and the viewer's own choice; the cap they give. */
    private var ytScreenCap: Int? = me.sriharan.kino.core.media.YouTubeQuality.DEFAULT
    private var ytChoice: me.sriharan.kino.core.media.YouTubeQuality.Choice = me.sriharan.kino.core.media.YouTubeQuality.Choice.Screen
    private val ytCap: Int
        get() = me.sriharan.kino.core.media.YouTubeQuality.cap(ytScreenCap, ytChoice, displayHeight())

    /** The display's height in pixels (its short side: a phone watches fullscreen in landscape). */
    private fun displayHeight(): Int = app.resources.displayMetrics.let { minOf(it.widthPixels, it.heightPixels) }
    private var ytEndedFor: String? = null // the item this device has reported as ended (once per item, §10.2)
    private var lastItemId: String? = null

    /** Subtitles, audio track, picture and sound (MediaController.kt). */
    val media = MediaController(app, player, MediaPrefs(app, app.profile), viewModelScope).also {
        // Tracks for everyone: what changed here, and why a choice for everyone didn't apply (docs §13.8).
        it.notify = { text -> showNotice(text) }
    }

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

    /** Subtitle files that came with videos (name → URI), for "Next to the video" (C-17.2); per screen. */
    private val _beside = MutableStateFlow<List<Pair<String, String>>>(emptyList())

    /** This viewer's own links for the screen's link items (item id → link; C-14.13), kept in the profile's prefs. */
    private val _ownLinks = MutableStateFlow<Map<String, me.sriharan.kino.core.media.OwnLink>>(emptyMap())
    val ownLinks: StateFlow<Map<String, me.sriharan.kino.core.media.OwnLink>> = _ownLinks.asStateFlow()

    /** Item id → this device's file for it (§5.2). */
    private val _mapping = MutableStateFlow<Map<String, LocalFile>>(emptyMap())
    val mapping: StateFlow<Map<String, LocalFile>> = _mapping.asStateFlow()

    /** A short notice under the video (adding files, matching). */
    private val _progress = MutableStateFlow<String?>(null)

    /** What is being done right now ("Reading 2 of 5: …", "Looking up the YouTube video…"); not a notice. */
    val progress: StateFlow<String?> = _progress.asStateFlow()

    /**
     * Notices (C-19.4, Windows' toasts): timed ones go after 6 s, sticky ones (a codec, a file) stay until dismissed
     * or another item; at most 3. Theatre rejections in the screen show here too.
     */
    private val noticeStack = NoticeStack(SystemClock::uptimeMillis)
    private val _notices = MutableStateFlow<List<NoticeStack.Notice>>(emptyList())
    val notices: StateFlow<List<NoticeStack.Notice>> = _notices.asStateFlow()
    private var expiry: Job? = null

    private var attached: Job? = null
    private var loading: Pair<String, String>? = null // item id, source
    private var loaded: Pair<String, String>? = null

    // ---- Resume positions (§11) and playing alone (§15) ----------------------------------------

    private val resume = ResumePrefs(app, app.profile)

    /** Something played alone, outside a screen; [shown] is false while the lobby is in front of it. */
    data class SoloState(
        val title: String,
        val uri: Uri,
        val isFile: Boolean,
        val shown: Boolean = true,
        /** "Resumed at m:ss" for 5 s after a resume, with Start over. */
        val resumedAt: Double? = null,
        /** A link's server is being asked for its name ("Checking the link…" under the title). */
        val checking: Boolean = false,
    )

    private val _solo = MutableStateFlow<SoloState?>(null)
    val solo: StateFlow<SoloState?> = _solo.asStateFlow()
    private var soloKey: String? = null
    private var soloWasPlaying = false
    private var soloLoading = false
    private var resumedJob: Job? = null

    /**
     * Subtitle files for "Next to the video" alone (name → URI): those shared together with the video, and for a
     * `file://` video the ones in its folder when Kino may read it. A `content://` address has no folder to look in.
     */
    private var aloneBeside: List<Pair<String, String>> = emptyList()

    // ---- Make it a screen (docs §13.9) ----------------------------------------------------------

    /**
     * A YouTube link opened with Kino or shared to it outside a screen: Android can't play YouTube alone, so the next
     * screen created starts with it ([create]). Null when none waits.
     */
    private val _pendingYouTube = MutableStateFlow<String?>(null)
    val pendingYouTube: StateFlow<String?> = _pendingYouTube.asStateFlow()
    private val pendingYouTubeTitle = MutableStateFlow<String?>(null)

    /**
     * What a screen created now starts with: the waiting YouTube video's title (or `the YouTube video` while it is looked
     * up), else what plays alone; null when it would start empty. For Make it a screen's hint ([MakeScreen.startsWith]).
     */
    val makeScreenWith: StateFlow<String?> = combine(_solo, _pendingYouTube, pendingYouTubeTitle) { solo, yt, ytTitle ->
        if (yt != null) ytTitle ?: "the YouTube video" else solo?.title
    }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, null)

    /** The hand-over of what played alone to the new screen is under way: the item doesn't count as loaded yet. */
    private var handingOver = false
    private var handover: Job? = null

    /** What each notice's button does, by notice id (`Play alone instead`). */
    private val noticeActions = mutableMapOf<Long, () -> Unit>()

    /** In a screen: the stored position the bottom banner offers (§11), or null. */
    private val _resumeOffer = MutableStateFlow<Double?>(null)
    val resumeOffer: StateFlow<Double?> = _resumeOffer.asStateFlow()
    private val resumeDismissed = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            // Alone: when the file is ready, its resume position (§11).
            player.loadsFlow.collect { if (_session.value == null && soloLoading) onSoloLoaded() }
        }
        viewModelScope.launch {
            // A link that didn't play (C-14.11, alone or in a screen): its server is asked why, and a clearer reason replaces
            // the general text (a refusal with its status, a web page, no network; Windows' texts).
            player.errorFlow.collectLatest { e ->
                if (e != PlaybackProblems.LINK_FAILED) return@collectLatest
                val url = player.loadedLink ?: return@collectLatest
                val reason = runCatching {
                    if (GoogleDrive.isDrive(url)) {
                        // Drive's own reason (not public, download limit, virus scan, gone), read from its page (Windows 0.6.1).
                        val answer = LinkProbe.probe(app.http, url, GoogleDrive.TIMEOUT_MS, GoogleDrive.PAGE_BYTES)
                        GoogleDrive.explain(GoogleDrive.classify(answer)) ?: LinkProbe.explain(answer)
                    } else LinkProbe.explain(app.http, url)
                }.getOrNull() ?: return@collectLatest
                Diag.add("player", "link failed: ${reason.substringBefore(':').take(40)}")
                player.explainLinkError(url, reason)
            }
        }
        viewModelScope.launch {
            // Every 5 s: where this file or link is, alone or in a screen (§11, "When it is saved").
            while (true) {
                kotlinx.coroutines.delay(ResumePositions.SAVE_EVERY_MS)
                savePosition()
            }
        }
    }

    private fun savePosition() {
        val s = _session.value
        if (s == null) {
            val key = soloKey ?: return
            if (_solo.value == null || player.isPaused) return
            player.position?.let { resume.save(key, it, player.mediaDuration) }
            return
        }
        val item = s.currentItem.value ?: return
        if (s.engine.loadedItemId != item.id || s.engine.anchor?.isPlaying != true) return
        val pos = playback.position ?: return
        resume.save(PlayerPrefs.mediaKey(item), pos, playback.mediaDuration ?: item.duration)
    }

    /**
     * Lobby: Open a file (alone), and a file opened with Kino outside a screen (docs §13.9). It plays at once, replacing
     * what played alone; a stored position, its picture settings and a same-named subtitle file apply when it is ready.
     */
    fun openAlone(uri: Uri) = openAloneWith(uri, emptyList())

    /** [openAlone] with subtitle files that came with it (shared together), kept for "Next to the video". */
    private fun openAloneWith(uri: Uri, beside: List<Pair<String, String>>) {
        if (_session.value != null) return
        viewModelScope.launch {
            val title = MediaProbe.displayName(app, uri) ?: uri.lastPathSegment ?: "Video"
            val folder = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { folderSubtitles(uri) }
            if (_session.value != null) return@launch
            startAlone(SoloState(title, uri, isFile = true), BesideSubtitles.keep(folder, beside))
        }
    }

    /**
     * The subtitle files beside a `file://` video, when its folder can be read (Android 11 and later rarely let an app
     * read another app's folder without a storage permission, which Kino doesn't ask for). A `content://` address
     * names no folder, so nothing is found for it.
     */
    private fun folderSubtitles(uri: Uri): List<Pair<String, String>> {
        if (uri.scheme != "file") return emptyList()
        return try {
            val dir = java.io.File(uri.path ?: return emptyList()).parentFile ?: return emptyList()
            dir.listFiles().orEmpty()
                .filter { it.isFile && BesideSubtitles.isSubtitle(it.name) && it.canRead() }
                .sortedWith { a, b -> MediaMatch.naturalCompare(a.name, b.name) }
                .map { it.name to Uri.fromFile(it).toString() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Lobby: Play a link (alone); YouTube plays only in a screen (§15.2). It plays at once, titled by its path or host;
     * meanwhile its server is asked (as when a link is added, [LinkProbe]) and the file name it gives becomes the title.
     */
    fun playLinkAlone(text: String) {
        if (_session.value != null) return
        val given = Solo.link(text) ?: return
        if (YouTube.videoId(text) != null) return
        // A Drive share link plays its direct link (Windows 0.6.0); a folder can't play.
        if (GoogleDrive.isFolder(given)) return lobbyNotice(GoogleDrive.FOLDER_TEXT)
        val url = GoogleDrive.directLink(given) ?: given
        val uri = url.toUri()
        startAlone(SoloState(LinkName.forUrl(url), uri, isFile = false, checking = true))
        viewModelScope.launch {
            val answer = try {
                LinkProbe.probe(app.http, url, LinkProbe.ADD_TIMEOUT_MS)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                LinkAnswer(LinkKind.UNKNOWN)
            }
            Diag.add("media", "link alone: ${answer.kind}${if (answer.fileName == null) "" else ", named by the server"}")
            val now = _solo.value ?: return@launch
            if (now.uri != uri) return@launch // something else plays by now
            val title = if (GoogleDrive.isDrive(url) && answer.fileName == null) GoogleDrive.FALLBACK_NAME else LinkName.forUrl(url, answer.fileName)
            _solo.value = now.copy(title = title, checking = false)
        }
    }

    private fun startAlone(next: SoloState, beside: List<Pair<String, String>> = emptyList()) {
        saveSoloNow()
        player.stop()
        media.attachAlone(null)
        soloKey = null
        soloLoading = true
        aloneBeside = beside
        _pendingYouTube.value = null // what was opened last is what a new screen starts with
        pendingYouTubeTitle.value = null
        _solo.value = next
        player.load(next.uri)
        player.setPaused(false) // as Windows: it plays at once
    }

    /** What plays alone as an item for the Picture, Audio and Subtitles sheets (same key as its resume position). */
    private fun aloneItem(solo: SoloState, length: Double?) = Item(
        id = MediaController.ALONE_ID,
        kind = if (solo.isFile) "local" else "url",
        name = solo.title,
        duration = length,
        url = if (solo.isFile) null else solo.uri.toString(),
    )

    private fun onSoloLoaded() {
        val solo = _solo.value ?: return
        soloLoading = false
        val length = player.mediaDuration
        val key = if (solo.isFile) ResumePositions.keyForFile(solo.title, length) else solo.uri.toString()
        soloKey = key
        // Every local option alone (docs §13.9): picture, audio, subtitles, with a same-named file next to it.
        media.attachAlone(aloneItem(solo, length))
        media.setBeside(if (solo.isFile) BesideSubtitles.forVideo(aloneBeside, solo.title)?.let { SubChoice.Beside(it.first, it.second) } else null)
        val at = resume.value.value.soloResume(key, length) ?: return
        player.seek(at)
        _solo.value = solo.copy(resumedAt = at)
        resumedJob?.cancel()
        resumedJob = viewModelScope.launch {
            kotlinx.coroutines.delay(5000)
            _solo.value = _solo.value?.copy(resumedAt = null)
        }
    }

    private fun saveSoloNow() {
        val key = soloKey ?: return
        player.position?.let { resume.save(key, it, player.mediaDuration) }
    }

    fun soloToggle() = player.setPaused(!player.isPaused)
    fun soloSeekTo(seconds: Double) = player.seek(max(0.0, seconds))
    fun soloSeekBy(delta: Double) = soloSeekTo((player.position ?: 0.0) + delta)

    /** The toast's Start over (Windows' and the web's Home). */
    fun soloStartOver() {
        player.seek(0.0)
        _solo.value = _solo.value?.copy(resumedAt = null)
    }

    /** Lobby button: the lobby in front; it pauses, and Back to video plays on if it was playing (the web). */
    fun showLobbyFromSolo() {
        val solo = _solo.value ?: return
        saveSoloNow()
        soloWasPlaying = !player.isPaused
        player.setPaused(true)
        _solo.value = solo.copy(shown = false, resumedAt = null)
    }

    fun backToVideo() {
        val solo = _solo.value ?: return
        _solo.value = solo.copy(shown = true)
        if (soloWasPlaying) player.setPaused(false)
    }

    /** Close: stops it and empties the player. */
    fun closeAlone() {
        saveSoloNow()
        soloKey = null
        soloLoading = false
        aloneBeside = emptyList()
        _solo.value = null
        media.attachAlone(null)
        player.stop()
    }

    /**
     * Open before joining (§15): right after the join, the solo player is closed; a file goes to the screen once, as
     * Open now, added only to an empty playlist (else only matched). A link stays behind.
     */
    private fun handOverSolo(): Uri? {
        val solo = _solo.value ?: return null
        closeAlone()
        return solo.uri.takeIf { solo.isFile }
    }

    fun resumeFromOffer() {
        val s = _session.value ?: return
        val at = _resumeOffer.value ?: return
        s.currentItem.value?.let { resumeDismissed += PlayerPrefs.mediaKey(it) }
        _resumeOffer.value = null
        viewModelScope.launch { runCatching { s.seek(at) } }
    }

    fun dismissResumeOffer() {
        _session.value?.currentItem?.value?.let { resumeDismissed += PlayerPrefs.mediaKey(it) }
        _resumeOffer.value = null
    }

    /** The web's condition, checked every second: a stored position, `playback.seek`, not dismissed, under 10 s in. */
    private fun resumeOfferFor(s: ScreenSession): Double? {
        val item = s.currentItem.value ?: return null
        val key = PlayerPrefs.mediaKey(item)
        if (key in resumeDismissed || !s.can(Permissions.PLAYBACK_SEEK)) return null
        val stored = resume.value.value.positionFor(key) ?: return null
        val expected = s.engine.anchor?.expectedAt(s.clock.theatreNowMs) ?: return null
        if (expected >= ResumePositions.MIN_S) return null
        val error = if (_youTubeActive.value) youtube.errorFlow.value else player.errorFlow.value
        return if (error == null) stored else null
    }

    /** A clock that keeps counting while the phone sleeps, so the sleep shows as a gap (C-11.23). */
    private val localNow: () -> Double = { SystemClock.elapsedRealtimeNanos() / 1e6 }

    // ---- Joining and leaving (the lobby calls these) -------------------------------------------

    override fun isIn(theatreId: String, screenId: String): Boolean =
        _session.value?.screenId == screenId && _theatre.value?.id == theatreId

    override suspend fun join(found: ResolvedScreen, name: String, password: String?) {
        KinoLog.ui("join a screen on ${found.theatre.name}${if (password != null) " (with a password)" else ""}")
        leave(sendReason = false)
        val s = ScreenSession.joinResolved(found.api, app.identity, playback, found.screen, name, password, localNow)
        val carry = handOverSolo()
        clearPendingYouTube() // it was waiting for a screen of one's own
        attach(s, found.theatre)
        carry?.let { carryIntoScreen(s, it) }
    }

    /**
     * Create (and Make it a screen, docs §13.9): the new screen starts with a waiting YouTube link ([pendingYouTube]),
     * else with what plays alone, which carries on without reloading ([createCarrying]); else it starts empty. If the
     * theatre is unavailable or refuses, this throws before anything changes: what plays alone plays on.
     */
    override suspend fun create(api: TheatreApi, theatre: TheatreEntry, req: CreateScreenRequest, name: String) {
        KinoLog.ui("create a screen on ${theatre.name}")
        leave(sendReason = false)
        val solo = _solo.value
        // Only a file or link that has loaded can be adopted; one still opening (or that failed) is offered as before.
        val alone = solo?.takeIf { !soloLoading && player.mediaDuration != null && player.errorFlow.value == null }
            ?.let { MakeScreen.Alone(it.title, it.uri.toString(), it.isFile, player.mediaDuration) }
        when (val plan = MakeScreen.plan(_pendingYouTube.value, alone, player.position, player.isPaused, solo?.shown == true, soloWasPlaying)) {
            is MakeScreen.Start.Carry -> return createCarrying(api, theatre, req, name, plan)
            is MakeScreen.Start.YouTubeVideo -> {
                val (s, created) = ScreenSession.create(api, app.identity, playback, req, name, localNow)
                app.prefs.rememberScreen(created.screenId)
                if (_solo.value != null) closeAlone() // the YouTube link was opened last: what played alone stays behind
                clearPendingYouTube()
                attach(s, theatre)
                KinoLog.ui("the new screen starts with the YouTube link opened with Kino")
                addLink(plan.watchUrl, openNow = true)
            }
            null -> {
                val (s, created) = ScreenSession.create(api, app.identity, playback, req, name, localNow)
                app.prefs.rememberScreen(created.screenId)
                val carry = handOverSolo()
                attach(s, theatre)
                carry?.let { carryIntoScreen(s, it) }
            }
        }
    }

    /**
     * Make it a screen with what plays alone (docs §13.9): the engine is held off the player ([PlaybackSwitch.held])
     * from before the screen exists, so the empty screen's anchor never pauses it or takes it to 0. Once created, the
     * player is not stopped: what played alone becomes the first item (a file as a candidate of this device, so its
     * row reads ✓ your copy; a link by its address) and [ensureLoaded] adopts the loaded player instead of loading
     * it. [finishHandover] then sends `seek` to where it is and `play` if it plays, and lets the engine drive.
     */
    private suspend fun createCarrying(api: TheatreApi, theatre: TheatreEntry, req: CreateScreenRequest, name: String, plan: MakeScreen.Start.Carry) {
        saveSoloNow()
        playback.held = true
        val (s, created) = try {
            ScreenSession.create(api, app.identity, playback, req, name, localNow)
        } catch (e: Throwable) {
            playback.held = false // nothing changed: it plays on alone
            throw e
        }
        app.prefs.rememberScreen(created.screenId)
        val alone = plan.alone
        KinoLog.ui("make it a screen: the new screen starts with the ${if (alone.isFile) "file" else "link"} playing alone")
        // Alone → the screen, the player untouched; made from the lobby (which paused it), it plays on if it was playing.
        if (plan.playing && player.isPaused) player.setPaused(false)
        soloKey = null
        soloLoading = false
        resumedJob?.cancel()
        _solo.value = null
        media.handOverAlone()
        val beside = aloneBeside
        aloneBeside = emptyList()
        val file = if (alone.isFile) LocalFile(alone.address, alone.duration, alone.title) else null
        if (file != null) _candidates.value = listOf(file)
        // The source ensureLoaded will find for the item: the file's address, or the link (a Drive link is already direct).
        loaded = "" to (if (alone.isFile) alone.address else GoogleDrive.directLink(alone.address) ?: alone.address)
        handingOver = true
        attach(s, theatre)
        if (beside.isNotEmpty()) _beside.value = BesideSubtitles.keep(emptyList(), beside)
        handover = viewModelScope.launch { finishHandover(s, plan, file) }
    }

    /**
     * The rest of Make it a screen: `load` (as host: the file's name and length, or the link), and once it is the
     * current item, `seek` to where the player is now and `play` if it was playing (it is paused at 0 after `load`).
     * When the anchor is that one ([MakeScreen.settled]) the item counts as loaded and the engine takes over, closing the
     * small drift by speed. If the item never becomes current (a refusal), the screen is left and it plays on alone.
     */
    private suspend fun finishHandover(s: ScreenSession, plan: MakeScreen.Start.Carry, file: LocalFile?) {
        val alone = plan.alone
        var refusal: String? = null
        val watch = viewModelScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            s.events.collect { e -> if (e is SessionEvent.Error && refusal == null) refusal = me.sriharan.kino.ui.refusalText(e.error.code, e.error.message) }
        }
        try {
            if (file != null) s.loadLocal(alone.title, alone.duration) else s.loadUrl(alone.address, alone.title, alone.duration)
            val item = kotlinx.coroutines.withTimeoutOrNull(MakeScreen.ITEM_TIMEOUT_MS) { s.currentItem.first { it != null } }
            if (_session.value !== s) return
            if (item == null) return backToAlone(plan, refusal ?: "it wasn't added")
            if (file != null && item.isLocal) _manual.value = _manual.value + (item.id to file)
            resumeDismissed += PlayerPrefs.mediaKey(item) // it is where it was: no "You were at" offer
            val at = player.position?.takeIf { it.isFinite() } ?: plan.position
            s.seek(at)
            if (plan.playing) s.play()
            kotlinx.coroutines.withTimeoutOrNull(MakeScreen.ANCHOR_TIMEOUT_MS) {
                while (true) {
                    val a = s.engine.anchor
                    if (a != null && MakeScreen.settled(a.itemId, a.isPlaying, a.position, a.at, item.id, at, plan.playing, s.clock.theatreNowMs)) break
                    kotlinx.coroutines.delay(50)
                }
            } ?: Diag.add("media", "make it a screen: the anchor didn't settle; the engine takes over")
            handingOver = false
            if (_session.value !== s) return
            val now = s.currentItem.value
            if (now?.id == item.id && loaded?.first == item.id) s.engine.loadedItemId = item.id else ensureLoaded(s, now, _mapping.value)
        } finally {
            watch.cancel()
            handingOver = false
            playback.held = false
        }
    }

    /**
     * The screen was made but couldn't start with what played alone: it is left, the player untouched, and it plays on
     * alone as before (its resume key, options and subtitles), with the reason in the lobby's message.
     */
    private suspend fun backToAlone(plan: MakeScreen.Start.Carry, reason: String?) {
        val alone = plan.alone
        Diag.add("media", "make it a screen: the item didn't start; back to alone")
        handover = null // this is the hand-over: leaving mustn't cancel it
        leave(sendReason = false, keepPlayer = true)
        if (_session.value != null) return // another screen meanwhile
        val state = SoloState(alone.title, alone.address.toUri(), alone.isFile)
        _solo.value = state
        soloKey = if (alone.isFile) ResumePositions.keyForFile(alone.title, alone.duration) else alone.address
        media.attachAlone(aloneItem(state, alone.duration))
        lobbyNotice(MakeScreen.couldNotStart(alone.title, reason))
    }

    private fun carryIntoScreen(s: ScreenSession, uri: Uri) {
        viewModelScope.launch { offerNow(listOf(uri), add = s.playlist.value.isEmpty(), openNow = true) }
    }

    /** Leave button: back to the lobby. */
    fun leaveNow() {
        KinoLog.ui("leave the screen")
        viewModelScope.launch { leave(sendReason = false) }
    }

    /** [keepPlayer]: what plays goes on (Make it a screen that couldn't start goes back to playing alone). */
    private suspend fun leave(sendReason: Boolean, reason: String? = null, keepPlayer: Boolean = false) {
        val s = _session.value ?: return
        app.screenActions = null
        PlaybackService.stop(app)
        handover?.cancel()
        handover = null
        handingOver = false
        playback.held = false
        noticeActions.clear()
        attached?.cancel()
        attached = null
        _session.value = null
        _theatre.value = null
        s.close()
        media.detach()
        if (!keepPlayer) player.stop()
        youtube.stop()
        playback.active = player
        _youTubeActive.value = false
        ytLoading = null
        ytEndedFor = null
        forgetNativeYouTube()
        ytFallback.clear()
        ytRetried.clear()
        ytFound = null
        lastItemId = null
        loading = null
        loaded = null
        _candidates.value = emptyList()
        _beside.value = emptyList()
        _manual.value = emptyMap() // item ids are per screen
        _ownLinks.value = emptyMap()
        _mapping.value = emptyMap()
        _progress.value = null
        noticeStack.clear()
        publishNotices()
        _resumeOffer.value = null
        resumeDismissed.clear()
        if (sendReason && reason != null) _ended.tryEmit(reason)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun attach(s: ScreenSession, theatre: TheatreEntry) {
        s.engine.requireLoadedItem = true
        _session.value = s
        resumeDismissed.clear()
        _theatre.value = theatre
        media.attach(s)
        _ownLinks.value = app.prefs.ownLinks.forScreen(s.screenId)
        attached = viewModelScope.launch {
            // An item that left the playlist takes its own link with it (Windows 0.6.0).
            launch {
                s.playlist.collect { items ->
                    val ids = items.map { it.id }.toSet()
                    if (_ownLinks.value.keys.all { it in ids }) return@collect
                    app.prefs.ownLinks = app.prefs.ownLinks.keepOnly(s.screenId, ids)
                    _ownLinks.value = app.prefs.ownLinks.forScreen(s.screenId)
                }
            }
            launch {
                s.events.collect { e ->
                    if (e is SessionEvent.Closed) {
                        leave(sendReason = true, reason = SessionEnd.describe(e.reason))
                        // The theatre needs a newer Kino (C-19.5): the lobby offers the update.
                        if (e.reason == "update_required") app.updates.updateRequired()
                    }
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
            launch {
                // The YouTube quality (the screen's and the viewer's) can reload a natively played item (§15.6).
                val caps = combine(s.screen, media.youTubeChoice) { screen, choice ->
                    me.sriharan.kino.core.media.YouTubeQuality.screenCap(screen?.youtubeQuality) to choice
                }
                // Own links (C-14.13) change what plays for a link item too.
                combine(s.currentItem, _mapping, caps, _ownLinks) { item, map, cap, _ -> Triple(item, map, cap) }.collect { (item, map, cap) ->
                    ytScreenCap = cap.first
                    ytChoice = cap.second
                    ensureLoaded(s, item, map)
                }
            }
            // Native YouTube: a stream that fails is opened again once if it had started, else YouTube's player takes over;
            // its end is reported as YouTube's player's is (the screen waits for everyone, §10.2).
            launch { player.errorFlow.collect { e -> if (e != null) onNativeYouTubeError(s, e) } }
            launch {
                player.eofFlow.collect { eof ->
                    val item = s.currentItem.value
                    if (eof && item != null && item.isYouTube && item.id !in ytFallback && loaded?.first == item.id) reportEnded(s, item)
                }
            }
            launch { player.loadsFlow.collect { onFileLoaded(s) } }
            // A same-named subtitle file that came with the current item's file (C-17.2): offered under Subtitles.
            launch {
                combine(s.currentItem, _mapping, _beside) { item, map, kept ->
                    val file = item?.takeIf { it.isLocal }?.let { map[it.id] }
                    BesideSubtitles.forVideo(kept, file?.name)?.let { SubChoice.Beside(it.first, it.second) }
                }.collect { media.setBeside(it) }
            }
            // A codec this device can't decode (C-15.2): named in a notice that stays until OK or another item.
            launch { player.problemFlow.collect { p -> if (p != null) showNotice(p, sticky = true) } }
            // A theatre refusal (a missing permission, a rate limit…) as a timed notice; the end of the session (closed,
            // kicked, banned…) goes to the lobby instead.
            launch {
                s.events.collect { e ->
                    if (e is SessionEvent.Error && e.error.code !in SESSION_ENDING) showNotice(me.sriharan.kino.ui.refusalText(e.error.code, e.error.message))
                }
            }
            // YouTube (§14): the requested video is ready, reached its end or can't play here.
            launch { youtube.readyFlow.collect { onYouTubeReady(s, it) } }
            launch { youtube.endedFlow.collect { onYouTubeEnded(s, it) } }
            launch {
                youtube.errorFlow.collect { e ->
                    // Windows: the others then see "no file" for this viewer (§10.2).
                    if (e != null && s.currentItem.value?.isYouTube == true) s.engine.loadedItemId = null
                }
            }
            launch { player.soundFlow.collect { youtube.setSound(it.volume, it.muted) } }
            launch {
                while (true) {
                    _resumeOffer.value = resumeOfferFor(s)
                    kotlinx.coroutines.delay(1000)
                }
            }
            // The media notification: what plays and in which screen, kept up to date (wiki Reference-Player-Layout §19).
            launch {
                combine(s.currentItem, s.screen, pausedFlow) { item, screen, paused -> Triple(item, screen, paused) }
                    .collect { (item, screen, paused) ->
                        PlaybackService.update(app, item?.name ?: screen?.name ?: "Kino", "${screen?.name ?: "Kino"} · ${theatre.name}", !paused)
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
        if (item?.id != lastItemId) {
            lastItemId = item?.id
            // Another item: the last one's errors no longer apply (Windows clears its sticky toasts).
            noticeStack.clearSticky()
            publishNotices()
            ytEndedFor = null // the theatre forgets who ended whenever the current item changes
            forgetNativeYouTube()
        }
        if (item == null) {
            s.engine.loadedItemId = null
            s.fileMismatch = false
            useYouTube(s, false)
            return
        }
        if (item.isYouTube) {
            if (item.id in ytFallback || YouTube.videoId(item.url) == null) loadYouTube(s, item) else loadNativeYouTube(s, item)
            return
        }
        useYouTube(s, false)
        val source: String? = when {
            item.isLocal -> map[item.id]?.path
            // This viewer's own link (C-14.13), else the shared one; a Drive share link plays its direct link (0.6.1).
            else -> _ownLinks.value[item.id]?.url ?: item.url?.let { GoogleDrive.directLink(it) ?: it }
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
            // Make it a screen: it counts as loaded once the anchor is the one asked for (finishHandover).
            if (!handingOver) s.engine.loadedItemId = item.id
            media.onFileLoaded(item)
            return
        }
        loading = key
        s.engine.loadedItemId = null
        player.setPaused(true)
        player.load(source.toUri())
    }

    // ---- YouTube (§14) -------------------------------------------------------------------------

    /** Switches the engine, its settings and the video area between libmpv and the YouTube player (§9.1 steps 2–3). */
    private fun useYouTube(s: ScreenSession, on: Boolean) {
        if (_youTubeActive.value == on) return
        _youTubeActive.value = on
        if (on) {
            player.stop() // libmpv is paused and hidden while a YouTube item is current
            loading = null
            loaded = null
            playback.active = youtube
            s.engine.settings = SyncSettings.YouTube
        } else {
            youtube.stop()
            ytLoading = null
            playback.active = player
            s.engine.settings = SyncSettings.Default
        }
    }

    private fun loadYouTube(s: ScreenSession, item: Item) {
        useYouTube(s, true)
        s.fileMismatch = false
        val id = YouTube.videoId(item.url)
        if (id == null) {
            s.engine.loadedItemId = null
            youtube.cantPlay(YouTube.INVALID_LINK)
            reportEnded(s, item)
            return
        }
        if (ytLoading == item.id to id) {
            // Already asked for; it counts as loaded once the player has it.
            if (youtube.readyFlow.value == id) s.engine.loadedItemId = item.id
            return
        }
        ytLoading = item.id to id
        s.engine.loadedItemId = null
        youtube.load(id)
    }

    /**
     * Plays a YouTube item in libmpv (docs §15.6): its streams are found off the main thread (at most 25 s), the
     * picture at most [ytCap] tall with its sound is loaded like a link, and the normal sync engine drives it. An
     * extraction error, or no picture within 20 s, hands the item to YouTube's player for the session ([fallBack]).
     */
    private fun loadNativeYouTube(s: ScreenSession, item: Item) {
        useYouTube(s, false)
        s.fileMismatch = false
        val id = YouTube.videoId(item.url) ?: return
        val cap = ytCap
        val key = item.id to "youtube:$id@$cap"
        media.setYouTube(true, ytQualityUi(cap))
        if (loading == key) return
        if (loaded == key && player.mediaDuration != null) {
            s.engine.loadedItemId = item.id
            return
        }
        loading = key
        s.engine.loadedItemId = null
        player.setPaused(true)
        ytWatch?.cancel()
        ytJob?.cancel()
        ytJob = viewModelScope.launch {
            val found = ytFound?.takeIf { it.first == id }?.second ?: try {
                ytExtractor.find(id).also { ytFound = id to it }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                return@launch fallBack(s, item, me.sriharan.kino.player.YouTubeExtractor.reasonOf(e))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch fallBack(s, item, me.sriharan.kino.player.YouTubeExtractor.reasonOf(e))
            }
            if (loading != key) return@launch
            val sel = me.sriharan.kino.core.media.YouTubeStreams.select(found.videos, found.audios, found.captions, cap, found.language)
                ?: return@launch fallBack(s, item, "no stream Kino can play")
            ytSelection = sel
            media.setYouTube(true, ytQualityUi(cap))
            player.loadYouTube(sel, me.sriharan.kino.player.YouTubeExtractor.userAgentFor(sel.video.url))
            ytWatch = viewModelScope.launch {
                val shown = kotlinx.coroutines.withTimeoutOrNull(NO_PICTURE_MS) { player.pictureFlow.first { it } }
                if (shown == null && (loading == key || loaded == key) && s.currentItem.value?.id == item.id) fallBack(s, item, "no picture within 20 seconds")
            }
        }
    }

    /** The Picture sheet's Quality part for the current natively played YouTube item. */
    private fun ytQualityUi(cap: Int): YouTubeQualityUi {
        val sel = ytSelection
        return YouTubeQualityUi(
            screen = ytScreenCap,
            choice = ytChoice,
            heights = sel?.heights.orEmpty(),
            status = me.sriharan.kino.core.media.YouTubeQuality.status(ytScreenCap, ytChoice, cap, sel?.video?.height, sel?.heights?.maxOrNull()),
        )
    }

    /** A natively played YouTube stream failed: once after it had started it is opened again, else the fallback. */
    private fun onNativeYouTubeError(s: ScreenSession, error: String) {
        val item = s.currentItem.value ?: return
        if (!item.isYouTube || item.id in ytFallback || !player.youTubeLoaded) return
        val key = loaded ?: loading ?: return
        if (key.first != item.id) return
        if (player.pictureFlow.value && ytRetried.add(item.id)) {
            Diag.add("youtube", "stream dropped; opened again at the screen's position")
            ytFound = null // its addresses may have expired
            loading = null
            loaded = null
            ensureLoaded(s, item, _mapping.value)
            return
        }
        fallBack(s, item, if (player.pictureFlow.value) "the stream stopped" else "the stream didn't open")
        Diag.add("youtube", "player error: ${error.take(80)}")
    }

    /**
     * YouTube's player takes over [item] for the rest of the session (docs §15.6), with a notice and the reason in the
     * diagnostics.
     */
    private fun fallBack(s: ScreenSession, item: Item, reason: String) {
        if (item.id in ytFallback) return
        ytFallback[item.id] = reason
        Diag.add("youtube", "fallback to YouTube's player: $reason")
        showNotice("Playing this video in YouTube's own player: Kino couldn't open it directly ($reason).")
        forgetNativeYouTube()
        if (loading?.first == item.id) loading = null
        if (loaded?.first == item.id) loaded = null
        if (s.currentItem.value?.id == item.id) {
            player.stop()
            loadYouTube(s, item)
        }
    }

    /** Stops a native YouTube load in progress and its watch; the sheets no longer show its quality. */
    private fun forgetNativeYouTube() {
        ytJob?.cancel()
        ytWatch?.cancel()
        ytJob = null
        ytWatch = null
        ytSelection = null
        media.setYouTube(false, null)
    }

    private fun onYouTubeReady(s: ScreenSession, videoId: String?) {
        val item = s.currentItem.value ?: return
        if (videoId != null && item.isYouTube && ytLoading == item.id to videoId) s.engine.loadedItemId = item.id
    }

    private fun onYouTubeEnded(s: ScreenSession, videoId: String) {
        val item = s.currentItem.value ?: return
        if (item.isYouTube && YouTube.videoId(item.url) == videoId) reportEnded(s, item)
    }

    /** YouTube items end when every viewer has reported the end, or can't play it here (§10.2): once per item. */
    private fun reportEnded(s: ScreenSession, item: Item) {
        if (ytEndedFor == item.id) return
        ytEndedFor = item.id
        viewModelScope.launch { runCatching { s.reportEnded(item.id) } }
    }

    fun setYouTubeControls(on: Boolean) {
        _youTubeControls.value = on
        youtube.setControls(on)
    }

    /**
     * What the player waits for (Windows 0.6.1 `MpvPlayer.IsBusy`, wiki Reference-Player-Layout §14.1): opening a file
     * or link, or data or a seek while it should play. Never for YouTube's own player (it shows its own spinner).
     */
    val busy: StateFlow<Busy> = combine(
        combine(player.openingFlow, player.bufferingFlow, player.seekingFlow, player.coreIdleFlow) { a, b, c, d -> listOf(a, b, c, d) },
        player.pausedFlow, player.eofFlow, _youTubeActive,
    ) { (opening, cache, seeking, idle), paused, eof, yt ->
        when {
            yt -> Busy.None
            opening -> Busy.Loading
            !paused && (cache || seeking || (idle && !eof)) -> Busy.Buffering
            else -> Busy.None
        }
    }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, Busy.None)

    /** The Chapters list opened: its pictures are taken from the loaded file or link (C-12.16). */
    fun chapterPictures() {
        val source = (if (_session.value == null) _solo.value?.uri?.toString() else loaded?.second) ?: return
        media.chapterPictures(source.toUri())
    }

    /** Paused, from whichever player is current. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val pausedFlow = _youTubeActive.flatMapLatest { if (it) youtube.pausedFlow else player.pausedFlow }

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
        if (!item.isLocal && !item.isYouTube && item.duration == null && d != null && s.isTimelineAuthority) {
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
        relativeSeek.absolute(max(0.0, seconds))
        viewModelScope.launch { runCatching { s.seek(max(0.0, seconds)) } }
    }

    /** Relative seeks (keys and the ±10 s buttons) build on the last one for 2 s (§13): the anchor comes a moment later. */
    private val relativeSeek = RelativeSeek(SystemClock::uptimeMillis)

    fun seekBy(delta: Double) = seekTo(relativeSeek.target(playback.position ?: 0.0, delta, playback.mediaDuration))

    /** N / P (and the media notification): the next or previous item, with `playback.skip`. */
    fun skip(next: Boolean) {
        val s = _session.value ?: return
        if (!s.can(Permissions.PLAYBACK_SKIP)) return
        viewModelScope.launch { runCatching { s.skip(next) } }
    }

    /** Open files…: adds them to the playlist (as Windows). Without `playlist.add` they are only matched. */
    fun addFiles(uris: List<Uri>) = offer(uris, add = true)

    /** Match my files…: these files become candidates for the playlist's items; nothing is added (§5.3). */
    fun matchFiles(uris: List<Uri>) = offer(uris, add = false)

    /** Match my files… or Match a folder… is reading files (its button shows a spinner, Windows 0.6.1). */
    private val _matching = MutableStateFlow(false)
    val matching: StateFlow<Boolean> = _matching.asStateFlow()

    private inline fun <T> matchingWhile(on: Boolean, block: () -> T): T {
        if (on) _matching.value = true
        try {
            return block()
        } finally {
            if (on) _matching.value = false
        }
    }

    /** Add folder… (add) or Match a folder… (match only): the folder's top-level media files, in natural order (§4.2). */
    fun offerFolder(tree: Uri, add: Boolean) {
        viewModelScope.launch { matchingWhile(!add) {
            val listing = FolderFiles.list(app, tree)
            keepBeside(listing.subtitles.map { it.name to it.ref.toString() })
            val files = listing.media
            if (files.isEmpty()) {
                showNotice(FolderMedia.EMPTY_FOLDER)
                return@launch
            }
            offerNow(files.map { it.ref }, add, names = files.map { it.name })
        } }
    }

    private fun offer(uris: List<Uri>, add: Boolean) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            matchingWhile(!add) {
                val media = withoutSubtitles(uris)
                if (media.isNotEmpty()) offerNow(media, add) else showNotice(FolderMedia.SUBTITLES_KEPT)
            }
        }
    }

    /** Subtitle files picked with videos are kept for "Next to the video" (C-17.2); the rest are returned. */
    private suspend fun withoutSubtitles(uris: List<Uri>): List<Uri> {
        val named = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { uris.map { it to (MediaProbe.displayName(app, it) ?: "") } }
        val (subs, rest) = named.partition { BesideSubtitles.isSubtitle(it.second) }
        keepBeside(subs.map { it.second to it.first.toString() })
        return rest.map { it.first }
    }

    private fun keepBeside(files: List<Pair<String, String>>) {
        if (files.isNotEmpty() && _session.value != null) _beside.value = BesideSubtitles.keep(_beside.value, files)
    }

    /**
     * Windows' `OfferFilesAsync` (§4.1): read each file's length (a file read before in this screen is reused), keep
     * them all as candidates, then (adding, with `playlist.add`) add those not already on the playlist by the same
     * name, in chunks of 100; otherwise say how many items now have a file here.
     */
    private suspend fun offerNow(
        uris: List<Uri>, add: Boolean, names: List<String>? = null, openNow: Boolean = false, shared: Boolean = false,
        /** Only matched, and none of the files is an item's file now: this instead of `Matched m of l items.` */
        onUnmatched: (() -> Unit)? = null,
    ) {
        val s = _session.value ?: return
        val known = _candidates.value.associateBy { it.path }
        val named = uris.mapIndexed { i, u -> u to (names?.getOrNull(i) ?: MediaProbe.displayName(app, u) ?: u.lastPathSegment ?: "") }
            .sortedWith { x, y -> MediaMatch.naturalCompare(x.second, y.second) }
        val files = named.mapIndexed { i, (u, name) ->
            known[u.toString()] ?: run {
                _progress.value = FolderMedia.reading(i + 1, named.size, name)
                MediaProbe.probe(app, u)
            }
        }
        _progress.value = null
        if (_session.value !== s) return // left or switched screens meanwhile
        _candidates.value = (_candidates.value + files).distinctBy { it.path }
        val items = s.playlist.value
        val mapping = MediaMatch.autoMap(items, _candidates.value, _manual.value.filterKeys { id -> items.any { it.id == id } })
        _mapping.value = mapping
        if (!add || !s.can(Permissions.PLAYLIST_ADD)) {
            if (onUnmatched != null && files.none { f -> mapping.values.any { it.path == f.path } }) return onUnmatched()
            showNotice(FolderMedia.matched(items.count { it.isLocal && it.id in mapping }, items.count { it.isLocal }))
            return
        }
        val already = MediaMatch.alreadyOnPlaylist(items, mapping)
        val fresh = files.filter { it.path !in already }
        try {
            if (openNow && files.size == 1) {
                // Open now (the web, §4.1): one file already on the playlist is played; one new file is loaded.
                val f0 = files[0]
                if (fresh.isEmpty()) {
                    val item = items.firstOrNull { mapping[it.id]?.path == f0.path }
                    if (item != null && item.id != s.currentItem.value?.id && s.can(Permissions.PLAYBACK_SKIP)) s.playItem(item.id)
                } else {
                    s.loadLocal(f0.name, f0.duration)
                }
                return
            }
            for (chunk in fresh.chunked(100)) s.addToPlaylist(chunk.map { ScreenSession.NewItem.local(it.name, it.duration) })
            val skipped = files.size - fresh.size
            when {
                shared -> showNotice(Incoming.added(fresh.size, skipped, fresh.firstOrNull()?.name ?: "")) // Windows' drop texts
                fresh.isEmpty() -> showNotice("Already on the playlist.")
                skipped > 0 -> showNotice("Added ${fresh.size}; $skipped already on the playlist.")
            }
        } catch (e: Exception) {
            showNotice(friendlyError(e))
        }
    }

    // ---- Shared to Kino, or opened with it (C-13.6) ----------------------------------------------

    /**
     * Files shared to Kino or opened with it, as a drop on Windows (wiki Reference-Playlist-and-Media §7.1,
     * [Incoming.decide]): alone, the first plays here; in a screen one file can be your copy of the current item, or
     * they are added (with `playlist.add`) or matched. Subtitle files among them wait for their video (C-17.2).
     * [lobbyMessage] says what couldn't be used when no screen is open.
     *
     * [opened]: **Open with Kino** (docs §13.9; `Received.Files.opened`) rather than Share. Outside a screen both play
     * the file alone at once, replacing what played alone (with the subtitle files that came with it, for "Next to the
     * video"). In a screen one opened file is Open now with `playlist.add` (one already on the playlist is played); one
     * file (opened or shared) that can't be added and matches no item gets the sticky notice
     * [Incoming.cantPlayForEveryone] with **Play alone instead** ([noticeAction]).
     */
    fun receiveFiles(uris: List<Uri>, lobbyMessage: (String) -> Unit, opened: Boolean = false) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val named = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                uris.map { u -> Triple(u, MediaProbe.displayName(app, u) ?: u.lastPathSegment ?: "", runCatching { app.contentResolver.getType(u) }.getOrNull()) }
            }
            val (subs, rest) = named.partition { BesideSubtitles.isSubtitle(it.second) }
            val media = rest.filter { FolderMedia.isMedia(it.second, it.third) }.sortedWith { a, b -> MediaMatch.naturalCompare(a.second, b.second) }
            val subFiles = subs.map { it.second to it.first.toString() }
            val s = _session.value
            val item = s?.currentItem?.value
            val needsFile = item != null && item.isLocal && item.id !in _mapping.value
            val action = Incoming.decide(media.size, s != null, needsFile, s?.can(Permissions.PLAYLIST_ADD) == true, opened)
            KinoLog.ui("${if (opened) "opened" else "shared"}: ${uris.size} file(s), ${media.size} media, ${subs.size} subtitles → $action")
            when (action) {
                Incoming.Action.None -> if (s == null) lobbyMessage(Incoming.NOT_MEDIA) else {
                    keepBeside(subFiles)
                    showNotice(if (subs.isNotEmpty()) FolderMedia.SUBTITLES_KEPT else Incoming.NOTHING)
                }
                Incoming.Action.PlayHere -> {
                    KinoLog.ui("${if (opened) "opened with Kino" else "shared to Kino"}: plays alone")
                    openAloneWith(media[0].first, subFiles)
                }
                Incoming.Action.UseAsCopy -> {
                    keepBeside(subFiles)
                    pickFor(item!!, media[0].first)
                    showNotice(Incoming.usingAsCopy(media[0].second, item.name))
                }
                Incoming.Action.OpenNow -> {
                    keepBeside(subFiles)
                    offerNow(listOf(media[0].first), add = true, names = listOf(media[0].second), openNow = true)
                }
                Incoming.Action.Add -> {
                    keepBeside(subFiles)
                    offerNow(media.map { it.first }, add = true, names = media.map { it.second }, shared = true)
                }
                Incoming.Action.Match -> {
                    keepBeside(subFiles)
                    val first = media[0]
                    val offerAlone = { offerPlayAlone(first.first, first.second, subFiles) }
                    offerNow(
                        media.map { it.first }, add = false, names = media.map { it.second }, shared = true,
                        onUnmatched = offerAlone.takeIf { Incoming.offerAlone(media.size, matchedAny = false) },
                    )
                }
            }
        }
    }

    /** The sticky notice for a file that can't play for everyone here, with Play alone instead (docs §13.9). */
    private fun offerPlayAlone(uri: Uri, name: String, beside: List<Pair<String, String>>) {
        val n = noticeStack.show(Incoming.cantPlayForEveryone(name), sticky = true, action = Incoming.PLAY_ALONE_INSTEAD)
        noticeActions[n.id] = {
            KinoLog.ui("play alone instead: leave the screen")
            viewModelScope.launch {
                leave(sendReason = false)
                openAloneWith(uri, beside)
            }
        }
        publishNotices()
    }

    /** A notice's button ([NoticeStack.Notice.action]): does what it says, once, and the notice goes. */
    fun noticeAction(id: Long) {
        noticeStack.find(id) ?: return
        val action = noticeActions.remove(id)
        dismissNotice(id)
        action?.invoke()
    }

    /**
     * A link shared to Kino or opened with it (C-13.6, docs §13.9): in a screen it is added as Add a link… does (played
     * at once when nothing plays), with `playlist.add_external`; outside one it plays here alone, except YouTube, which
     * Android plays only in a screen: it waits as [pendingYouTube] and the next screen created starts with it (the UI
     * offers Make it a screen straight away).
     */
    fun receiveLink(url: String, @Suppress("UNUSED_PARAMETER") lobbyMessage: (String) -> Unit) {
        val s = _session.value
        if (s == null) {
            if (YouTube.videoId(url) != null) startWithYouTube(url) else playLinkAlone(url)
            return
        }
        if (!s.can(Permissions.PLAYLIST_ADD_EXTERNAL)) return showNotice(Incoming.NO_LINK_PERMISSION)
        addLink(url, openNow = false, announce = true)
    }

    /**
     * Make it a screen with a YouTube video (docs §13.9): the next screen created starts with it ([create]); its title
     * is looked up meanwhile for [makeScreenWith]. Not a YouTube link: nothing happens.
     */
    fun startWithYouTube(url: String) {
        val id = YouTube.videoId(url) ?: return
        KinoLog.ui("a YouTube link waits for a new screen")
        _pendingYouTube.value = url
        pendingYouTubeTitle.value = null
        viewModelScope.launch {
            val title = try {
                YouTube.title(app.http, id)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                null
            }
            if (_pendingYouTube.value == url) pendingYouTubeTitle.value = title
        }
    }

    /** The waiting YouTube link is no longer wanted (the UI's Not now, or something else opened). */
    fun clearPendingYouTube() {
        _pendingYouTube.value = null
        pendingYouTubeTitle.value = null
    }

    /** Why something opened alone can't play, in the lobby's message card. */
    private fun lobbyNotice(text: String) {
        _ended.tryEmit(text)
    }

    /** A timed notice from outside the controller (what was shared couldn't be used). */
    fun say(text: String) = showNotice(text)

    /** A notice (C-19.4): timed (6 s) unless [sticky]; the same text again restarts it. */
    private fun showNotice(text: String, sticky: Boolean = false) {
        noticeStack.show(text, sticky)
        publishNotices()
    }

    /** Publishes the stack and wakes up when the next timed notice is due. */
    private fun publishNotices() {
        _notices.value = noticeStack.items
        if (noticeActions.isNotEmpty()) noticeActions.keys.retainAll(noticeStack.items.map { it.id }.toSet())
        expiry?.cancel()
        val due = noticeStack.nextExpiry() ?: return
        expiry = viewModelScope.launch {
            kotlinx.coroutines.delay((due - SystemClock.uptimeMillis()).coerceAtLeast(0))
            noticeStack.expire()
            publishNotices()
        }
    }

    /**
     * Add a link (wiki Reference-Playlist-and-Media §4.4, as the web): a YouTube video (with its title, §14.2) or a
     * direct link (checked by [checkLink]: a Google Drive share link becomes its direct link, the server names it).
     * **Open now**, or nothing playing yet, plays it after the current item; otherwise it goes at the end. With [done]
     * (the dialog, which stays open while it checks), a refusal goes there instead of a notice; done(null) is success.
     */
    fun addLink(text: String, openNow: Boolean, announce: Boolean = false, done: ((String?) -> Unit)? = null) {
        val s = _session.value ?: return
        val t = text.trim()
        if (!LinkItems.isAddable(t)) return
        KinoLog.ui("${if (openNow) "open now" else "add"} a link: ${me.sriharan.kino.core.log.LogText.url(t)}")
        val fail: (String) -> Unit = { msg -> if (done != null) done(msg) else showNotice(msg) }
        viewModelScope.launch {
            try {
                val id = YouTube.videoId(t)
                val playNow = openNow || s.currentItem.value == null
                if (id != null) {
                    _progress.value = "Looking up the YouTube video…"
                    val name = try { YouTube.title(app.http, id) } finally { _progress.value = null }
                    if (playNow) s.loadYouTube(YouTube.watchUrl(id), name)
                    else s.addToPlaylist(listOf(ScreenSession.NewItem.youTube(id, name)))
                    if (announce) showNotice(Incoming.addedLink(name))
                } else {
                    val checked = checkLink(t, quiet = done != null)
                    if (checked is Checked.No) return@launch fail(checked.why)
                    checked as Checked.Ok
                    if (_session.value !== s) return@launch // left or switched screens meanwhile
                    if (playNow) s.loadUrl(checked.url, checked.name, null) else s.addToPlaylist(listOf(ScreenSession.NewItem.link(checked.url, checked.name)))
                    if (announce) showNotice(Incoming.addedLink(checked.name))
                }
                done?.invoke(null)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                fail(friendlyError(e))
            }
        }
    }

    /** A link checked before it is added or used: the link to share and its name, or why it can't be used. */
    private sealed interface Checked {
        data class Ok(val url: String, val name: String) : Checked
        data class No(val why: String) : Checked
    }

    /**
     * Checks a direct link (Windows 0.4.1–0.6.1, wiki Reference-Playlist-and-Media §4.4, §13.2): too long or a Drive
     * folder is refused; a Google Drive share link becomes its direct download link, which is probed "as a browser" and
     * refused with Drive's reason when Drive won't serve it ([GoogleDrive]); any other link is asked once ([LinkProbe],
     * at most 4 s) and named by the file name its server gives, else its path or host ([LinkName]). Never refused for a
     * slow or silent server: libmpv tries it, and a link that doesn't play says why then. [quiet]: no progress line (the
     * dialog shows its own spinner).
     */
    private suspend fun checkLink(url: String, quiet: Boolean = false): Checked {
        if (url.length > LinkName.THEATRE_MAX_URL) return Checked.No(LinkName.TOO_LONG)
        if (GoogleDrive.isFolder(url)) return Checked.No(GoogleDrive.FOLDER_TEXT)
        if (!quiet) _progress.value = LinkProbe.CHECKING
        try {
            val drive = try {
                GoogleDrive.resolve(app.http, url)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                null
            }
            if (drive != null) {
                drive.problem?.let { return Checked.No(it) }
                val name = drive.answer.fileName?.let { LinkName.forUrl(drive.url, it) } ?: GoogleDrive.FALLBACK_NAME
                return Checked.Ok(drive.url, name)
            }
            val answer = try {
                LinkProbe.probe(app.http, url, LinkProbe.ADD_TIMEOUT_MS)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                LinkAnswer(LinkKind.UNKNOWN)
            }
            Diag.add("media", "link added: ${answer.kind}${if (answer.fileName == null) "" else ", named by the server"}")
            return Checked.Ok(url, LinkName.forUrl(url, answer.fileName))
        } finally {
            if (!quiet) _progress.value = null
        }
    }

    // ---- Your own link for a link item (C-14.13) -------------------------------------------------

    /**
     * Use my own link…'s Use this link: checked as Add a link checks it (a YouTube link is refused), then kept for this
     * screen and item on this device; the current item reloads with it. [done] gets null, or why it can't be used.
     */
    fun setOwnLink(item: Item, text: String, done: (String?) -> Unit) {
        val s = _session.value ?: return
        val t = text.trim()
        if (YouTube.videoId(t) != null) return done(me.sriharan.kino.core.media.OwnLinks.NO_YOUTUBE)
        if (!LinkItems.isAddable(t)) return done("Enter a full https link to the video file.")
        KinoLog.ui("use my own link for a playlist row: ${me.sriharan.kino.core.log.LogText.url(t)}")
        viewModelScope.launch {
            val checked = try {
                checkLink(t, quiet = true)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Checked.No(friendlyError(e))
            }
            if (checked is Checked.No) return@launch done(checked.why)
            checked as Checked.Ok
            if (_session.value !== s) return@launch
            val link = me.sriharan.kino.core.media.OwnLink(checked.url, checked.name, System.currentTimeMillis())
            app.prefs.ownLinks = app.prefs.ownLinks.set(s.screenId, item.id, link)
            _ownLinks.value = app.prefs.ownLinks.forScreen(s.screenId)
            showNotice(me.sriharan.kino.core.media.OwnLinks.using(checked.name))
            done(null)
        }
    }

    /** Use the shared link: forgets this viewer's own link for [item]; the current item reloads with the shared one. */
    fun useSharedLink(item: Item) {
        val s = _session.value ?: return
        KinoLog.ui("use the shared link for a playlist row")
        app.prefs.ownLinks = app.prefs.ownLinks.remove(s.screenId, item.id)
        _ownLinks.value = app.prefs.ownLinks.forScreen(s.screenId)
    }

    // ---- Your name (C-3.2) -----------------------------------------------------------------------

    /**
     * Change name…'s Save: the name is this profile's from now on (as the lobby's name dialog saves it), and on theatres
     * with `name.set` it changes in the screen at once; reconnects use it too. Otherwise it applies at the next join.
     */
    fun rename(name: String) {
        val clean = ScreenSession.cleanName(name) ?: return
        app.prefs.displayName = clean
        val s = _session.value ?: return
        viewModelScope.launch { runCatching { s.setName(clean) } }
    }

    // ---- Diagnostics (wiki Reference-Subtitles-View-and-Storage §8) ---------------------------

    /** The name the save picker suggests. */
    fun diagnosticsFileName(): String = DiagReport.fileName(diagnosticsCode(), java.time.LocalDateTime.now())

    /** The code only for screen.invite holders (C-6.11), as everywhere else: "screen" instead for anyone else. */
    private fun diagnosticsCode(): String? = _session.value?.let { DiagReport.codeFor(it.canInvite, it.code.value) }

    /** Save diagnostics…: the log with Windows' header lines, written where the user chose. */
    fun saveDiagnostics(uri: Uri) {
        val s = _session.value
        viewModelScope.launch {
            val self = s?.self?.value
            val header = DiagReport.header(
                version = app.version,
                device = "Android ${android.os.Build.VERSION.RELEASE}, API ${android.os.Build.VERSION.SDK_INT}, ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
                webView = runCatching { androidx.webkit.WebViewCompat.getCurrentWebViewPackage(app)?.versionName }.getOrNull(),
                code = diagnosticsCode(),
                theatre = _theatre.value?.name,
                selfId = self?.id,
                role = DiagReport.role(s != null, self?.isHost == true, self?.actingHost == true),
                clockOffsetMs = s?.clock?.offset ?: 0.0,
                rttMs = s?.clock?.rttMs ?: Double.NaN,
                personalOffsetMs = s?.engine?.personalOffsetMs ?: 0.0,
            )
            val count = Diag.count
            val logName = me.sriharan.kino.core.log.KinoLog.file?.name
            // The run's log file (Android 0.5.0): named in the header; its end, and the previous run's end when that
            // run crashed, follow the diagnostics.
            val text = Diag.text(header + DiagReport.logLine(logName)) + kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                DiagReport.appendix(me.sriharan.kino.AppLog.previousEnd, me.sriharan.kino.AppLog.previousTail, me.sriharan.kino.AppLog.runTail(DiagReport.RUN_LOG_LINES))
            }
            val name = MediaProbe.displayName(app, uri) ?: "the file"
            val result = try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } ?: error("no output")
                }
                DiagReport.saved(count, name) + (logName?.let { " Kino's log of this run, $it, is included." } ?: "")
            } catch (e: Exception) {
                "Couldn't save the diagnostics (${e.message ?: e.javaClass.simpleName})."
            }
            showNotice(result)
        }
    }

    /** Choose my file…: this file plays for [item] on this device. */
    fun pickFor(item: Item, uri: Uri) {
        viewModelScope.launch {
            val file = MediaProbe.probe(app, uri)
            _candidates.value = (_candidates.value + file).distinctBy { it.path }
            _manual.value = _manual.value + (item.id to file)
            if (MediaMatch.compare(item, file) == MatchKind.MISMATCH) {
                showNotice("⚠ ${file.name} isn't the same length as the host's file. It will play anyway, but may drift out of step.", sticky = true)
            }
        }
    }

    fun dismissNotice(id: Long) {
        noticeStack.dismiss(id)
        publishNotices()
    }

    private companion object {
        /** Errors that end the session (shown in the lobby, not as a notice). */
        /** No picture this long after a native YouTube stream was loaded: YouTube's player takes over (§15.6). */
        const val NO_PICTURE_MS = 20_000L

        val SESSION_ENDING = setOf("closed", "kicked", "banned", "full", "wrong_password", "update_required")
    }

    override fun onCleared() {
        val s = _session.value
        _session.value = null
        if (s != null) kotlinx.coroutines.runBlocking { s.close() }
        saveSoloNow()
        player.destroy()
        youtube.destroy()
    }
}
