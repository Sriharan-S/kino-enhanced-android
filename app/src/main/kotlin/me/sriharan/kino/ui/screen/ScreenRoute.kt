package me.sriharan.kino.ui.screen

import me.sriharan.kino.core.people.HostLeave
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.text.format.DateFormat
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.launch
import me.sriharan.kino.BuildConfig
import me.sriharan.kino.KinoApplication
import me.sriharan.kino.core.InviteLink
import me.sriharan.kino.core.ScreenSession
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.data.ChatPrefs
import me.sriharan.kino.player.MpvPlayer
import me.sriharan.kino.player.YouTubePlayer

/** The video, drawn by libmpv into a SurfaceView. */
@Composable
fun VideoSurface(player: MpvPlayer, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            SurfaceView(context).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(h: SurfaceHolder) = player.attachSurface(h.surface)
                    override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) = player.surfaceSize(width, height)
                    override fun surfaceDestroyed(h: SurfaceHolder) = player.detachSurface()
                })
            }
        },
    )
}

/**
 * The YouTube player's WebView (wiki Reference-Playlist-and-Media §14.4). Unless YouTube's own controls are on, a layer
 * over it takes every touch, so taps reach Kino's video area and never YouTube.
 */
@Composable
fun YouTubeView(player: YouTubePlayer, controls: Boolean, modifier: Modifier = Modifier) {
    val web by player.viewFlow.collectAsStateWithLifecycle()
    Box(modifier) {
        AndroidView(
            modifier = Modifier.matchParentSize(),
            factory = { context -> FrameLayout(context) },
            update = { host ->
                val v = web
                if (v == null) {
                    host.removeAllViews()
                } else if (v.parent !== host) {
                    (v.parent as? ViewGroup)?.removeView(v)
                    host.removeAllViews()
                    host.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
            },
            onRelease = { host -> host.removeAllViews() }, // the WebView lives on with the screen, not this view
        )
        if (!controls) {
            Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
        }
    }
}

/** The media types the file pickers offer (any video or audio; libmpv plays practically every format). */
private val MEDIA_TYPES = arrayOf("video/*", "audio/*")

/** Open files… and Match my files…: media, and subtitle files picked with them for "Next to the video" (C-17.2). */
private val FILE_TYPES = MEDIA_TYPES + arrayOf("application/x-subrip", "text/vtt", "text/x-ssa", "text/x-ass")

/**
 * In a screen: collects the session and the player into [ScreenUiState] and the actions into [ScreenActions], and shows
 * the screen's own forms (Add a link, Use my own link, Invite, the host's leave question). [PlayerRoute] draws them.
 */
@Composable
private fun screenState(controller: ScreenController, s: ScreenSession, fullscreen: Boolean, toggleFullscreen: () -> Unit): Pair<ScreenUiState, ScreenActions> {
    val scope = rememberCoroutineScope()
    val screen by s.screen.collectAsStateWithLifecycle()
    val theatre by controller.theatre.collectAsStateWithLifecycle()
    val code by s.code.collectAsStateWithLifecycle()
    val item by s.currentItem.collectAsStateWithLifecycle()
    val playlist by s.playlist.collectAsStateWithLifecycle()
    val mapping by controller.mapping.collectAsStateWithLifecycle()
    val viewers by s.viewers.collectAsStateWithLifecycle()
    val self by s.self.collectAsStateWithLifecycle()
    val features by s.features.collectAsStateWithLifecycle()
    val chat by s.chat.collectAsStateWithLifecycle()
    val status by s.status.collectAsStateWithLifecycle()
    val reconnecting by s.reconnecting.collectAsStateWithLifecycle()
    // The time and errors come from whichever player is current: libmpv, or YouTube's for a YouTube item (§9.1).
    val youTube by controller.youTubeActive.collectAsStateWithLifecycle()
    val youTubeControls by controller.youTubeControls.collectAsStateWithLifecycle()
    val mpvPosition by controller.player.positionFlow.collectAsStateWithLifecycle()
    val mpvDuration by controller.player.durationFlow.collectAsStateWithLifecycle()
    val mpvError by controller.player.errorFlow.collectAsStateWithLifecycle()
    val ytPosition by controller.youtube.positionFlow.collectAsStateWithLifecycle()
    val ytDuration by controller.youtube.durationFlow.collectAsStateWithLifecycle()
    val ytError by controller.youtube.errorFlow.collectAsStateWithLifecycle()
    val paused by controller.pausedFlow.collectAsStateWithLifecycle(true)
    val position = if (youTube) ytPosition else mpvPosition
    val duration = if (youTube) ytDuration else mpvDuration
    val error = if (youTube) ytError else mpvError
    val notices by controller.notices.collectAsStateWithLifecycle()
    val progress by controller.progress.collectAsStateWithLifecycle()
    val resumeOffer by controller.resumeOffer.collectAsStateWithLifecycle()
    val media by controller.media.ui.collectAsStateWithLifecycle()
    // Any file: subtitle files rarely have a MIME type the picker knows; the extension is checked after (§1.2).
    val pickSubtitle = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) controller.media.loadSubtitle(uri)
    }
    val people = rememberPeople(s)

    var pickingFor by remember { mutableStateOf<Item?>(null) }
    val openFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        controller.addFiles(uris)
    }
    // Add folder… and Match a folder… (§4.2, §5.3): the system's folder picker; Match my files…: several files.
    var folderAdds by remember { mutableStateOf(true) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        if (tree != null) controller.offerFolder(tree, folderAdds)
    }
    val matchFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        controller.matchFiles(uris)
    }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val target = pickingFor
        pickingFor = null
        if (uri != null && target != null) controller.pickFor(target, uri)
    }

    val context = LocalContext.current
    // Chat beyond the messages (pop-ups, reactions, unread, mute and hide here, GIFs), for as long as this session lasts.
    val chatModel = remember(s) { ChatModel(s, ChatPrefs(context, (context.applicationContext as KinoApplication).profile), (context.applicationContext as KinoApplication).http, scope, BuildConfig.GIPHY_API_KEY) }
    LaunchedEffect(chatModel) { chatModel.run() }
    val chatUi by chatModel.state.collectAsStateWithLifecycle()
    // The host is asked before leaving (Windows 0.6.1): who takes over, or when the screen closes; everyone else just goes.
    var askLeave by remember { mutableStateOf(false) }
    val leave: () -> Unit = {
        if (self?.isHost == true) {
            askLeave = true
        } else {
            controller.leaveNow()
        }
    }
    if (askLeave) {
        ConfirmDialog(
            title = HostLeave.TITLE, text = HostLeave.textFor(people.coHosts, viewers, self?.id), confirm = HostLeave.YES,
            onConfirm = { askLeave = false; controller.leaveNow() }, onDismiss = { askLeave = false },
        )
    }

    val saveDiag = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
        if (uri != null) controller.saveDiagnostics(uri)
    }
    var addingLink by remember { mutableStateOf(false) }
    // While a link is checked the dialog stays, the pressed button showing a spinner (Windows 0.6.1); a refusal (a
    // Drive file that isn't public…) shows in it.
    var linkBusy by remember { mutableStateOf<Boolean?>(null) }
    var linkError by remember { mutableStateOf<String?>(null) }
    if (addingLink) {
        AddLinkDialog(
            canAdd = s.can(Permissions.PLAYLIST_ADD_EXTERNAL),
            onAdd = { text, openNow ->
                linkBusy = openNow
                linkError = null
                controller.addLink(text, openNow) { why ->
                    linkBusy = null
                    linkError = why
                    if (why == null) addingLink = false
                }
            },
            onDismiss = { addingLink = false; linkError = null },
            busy = linkBusy, error = linkError,
        )
    }
    // Use my own link… for a link item (C-14.13): the same dialog, with Use this link.
    var ownLinkFor by remember { mutableStateOf<me.sriharan.kino.core.protocol.Item?>(null) }
    ownLinkFor?.let { target ->
        AddLinkDialog(
            canAdd = true,
            onAdd = { text, _ ->
                linkBusy = false
                linkError = null
                controller.setOwnLink(target, text) { why ->
                    linkBusy = null
                    linkError = why
                    if (why == null) ownLinkFor = null
                }
            },
            onDismiss = { ownLinkFor = null; linkError = null },
            busy = linkBusy, error = linkError, ownFor = target.name,
        )
    }
    val ownLinks by controller.ownLinks.collectAsStateWithLifecycle()
    val matching by controller.matching.collectAsStateWithLifecycle()

    var inviting by remember { mutableStateOf(false) }
    val theatreId = theatre?.id
    // Only screen.invite holders see the code (C-6.11, protocol §4.5): losing it closes the invite at once.
    val canInvite = self?.can(Permissions.SCREEN_INVITE) == true
    LaunchedEffect(canInvite) { if (!canInvite) inviting = false }
    if (inviting && canInvite && theatreId != null) {
        val link = InviteLink(theatreId, code)
        val isPrivate = screen?.isPrivate == true
        val message = inviteMessage(link, isPrivate)
        InviteDialog(
            link, isPrivate,
            onShare = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message)
                context.startActivity(Intent.createChooser(send, "Invite people"))
            },
            onCopy = {
                val clip = context.getSystemService(ClipboardManager::class.java)
                clip?.setPrimaryClip(ClipData.newPlainText("Kino invite", message))
            },
            onDismiss = { inviting = false },
            onCopyCode = {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Kino code", link.code))
            },
        )
    }

    val busy by controller.busy.collectAsStateWithLifecycle()
    val state = ScreenUiState(
        screenName = screen?.name ?: "",
        theatreName = theatre?.name ?: "",
        code = code,
        item = item,
        playlist = playlist,
        mapping = mapping,
        viewers = viewers,
        selfId = self?.id,
        chat = chat,
        position = position,
        duration = duration,
        playing = !paused,
        zone = status.zone,
        pingMs = self?.rtt,
        reconnecting = reconnecting,
        canToggle = s.can(Permissions.PLAYBACK_TOGGLE),
        canSeek = s.can(Permissions.PLAYBACK_SEEK),
        canAdd = s.can(Permissions.PLAYLIST_ADD),
        canAddLink = s.can(Permissions.PLAYLIST_ADD_EXTERNAL),
        resumeOffer = resumeOffer,
        canChat = s.can(Permissions.CHAT_SEND) && self?.muted != true,
        error = error,
        notices = notices,
        progress = progress,
        fullscreen = fullscreen,
        isPrivate = screen?.isPrivate == true,
        chatUi = chatUi.copy(is24Hour = DateFormat.is24HourFormat(context)),
        media = media.copy(isHost = self?.isHost == true, drift = status.drift, rate = status.rate, youTubeControls = youTubeControls),
        roles = people.roles,
        coHosts = people.coHosts,
        screen = screen,
        ready = people.ready,
        hold = people.hold,
        theatreNowMs = people.theatreNowMs,
        actionError = people.error,
        canRename = me.sriharan.kino.core.protocol.ProtocolInfo.Features.NAME_SET in features,
        busy = busy,
        ownLinks = ownLinks.mapValues { it.value.name },
        matching = matching,
    )
    val m = controller.media
    return state to ScreenActions(
            leave = leave,
            togglePlay = controller::togglePlay,
            seekTo = controller::seekTo,
            seekBy = controller::seekBy,
            openFiles = { openFiles.launch(FILE_TYPES) },
            addFolder = { folderAdds = true; pickFolder.launch(null) },
            matchFiles = { matchFiles.launch(FILE_TYPES) },
            matchFolder = { folderAdds = false; pickFolder.launch(null) },
            pickFor = { target -> pickingFor = target; pickOne.launch(MEDIA_TYPES) },
            playItem = { target -> if (s.can(Permissions.PLAYBACK_SKIP)) scope.launch { runCatching { s.playItem(target.id) } } },
            sendChat = chatModel::send,
            dismissNotice = controller::dismissNotice,
            toggleFullscreen = toggleFullscreen,
            noticeAction = controller::noticeAction,
            invite = { if (canInvite) inviting = true },
            rename = controller::rename,
            addLink = { addingLink = true },
            useOwnLink = { ownLinkFor = it },
            useSharedLink = controller::useSharedLink,
            skip = controller::skip,
            saveDiagnostics = { saveDiag.launch(controller.diagnosticsFileName()) },
            resumeFrom = controller::resumeFromOffer,
            dismissResume = controller::dismissResumeOffer,
            chat = chatModel.actions,
            media = MediaActions(
                chooseSubtitle = m::chooseSubtitle,
                loadSubtitleFile = { pickSubtitle.launch(arrayOf("*/*")) },
                setShareSubs = m::setShare,
                unshareSubtitle = m::unshare,
                setSubOffset = m::setSubtitleOffset,
                setSubStyle = m::setSubtitleStyle,
                selectAudio = m::selectAudio,
                setView = m::setView,
                setPerFile = m::rememberForFile,
                resetView = m::resetView,
                setSyncOffset = m::setSyncOffset,
                setShowSyncDetails = m::setShowSyncDetails,
                setVolume = m::setVolume,
                nudgeVolume = m::nudgeVolume,
                toggleMute = m::toggleMute,
                answerBoost = m::answerBoost,
                setYouTubeControls = controller::setYouTubeControls,
                chapterPictures = controller::chapterPictures,
                seekChapter = controller::seekTo,
                toggleRemaining = m::toggleRemaining,
                setTracks = m::setTracks,
                setYouTubeQuality = m::setYouTubeQuality,
            ),
            people = people.actions,
        )
}


/**
 * The player destination (wiki Reference-Android-Design §2, §4, §9): a screen or what plays alone, drawn by one
 * [ScreenUi] call so the video surface carries on when alone becomes a screen (Make it a screen, docs §13.9) and when
 * the window changes. It decides fullscreen (a phone rotates; a larger window goes immersive in place), hides the
 * system bars while immersive, keeps the display awake while playing, and releases the orientation lock on leaving.
 */
// The read-through to the controller below is on purpose: the collected values drive recomposition, the direct read
// only bridges the frame between them (StateFlowValueCalledInComposition).
@SuppressLint("SourceLockedOrientationActivity", "StateFlowValueCalledInComposition")
@Composable
fun PlayerRoute(controller: ScreenController, lobby: me.sriharan.kino.ui.lobby.LobbyViewModel, openFile: () -> Unit) {
    val session by controller.session.collectAsStateWithLifecycle()
    val solo by controller.solo.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? Activity
    val window = me.sriharan.kino.ui.adaptive.windowClass()
    var inPlace by rememberSaveable { mutableStateOf(false) }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val fullscreen = if (window.isPhone) landscape else inPlace
    val toggleFullscreen: () -> Unit = {
        if (window.isPhone) {
            activity?.requestedOrientation = if (fullscreen) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else inPlace = !inPlace
    }
    val immersive = me.sriharan.kino.ui.adaptive.PlayerLayout.mode(window, fullscreen) == me.sriharan.kino.ui.adaptive.PlayerMode.Immersive
    val view = LocalView.current
    DisposableEffect(immersive) {
        activity?.window?.let { w ->
            val insets = WindowCompat.getInsetsController(w, view)
            if (immersive) {
                insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                insets.hide(WindowInsetsCompat.Type.systemBars())
            } else insets.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { }
    }
    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let { WindowCompat.getInsetsController(it, view).show(WindowInsetsCompat.Type.systemBars()) }
        }
    }
    val paused by controller.pausedFlow.collectAsStateWithLifecycle(true)
    // The display stays awake while it plays (docs §16: Windows through libmpv, the web a wake lock).
    DisposableEffect(paused) {
        view.keepScreenOn = !paused
        onDispose { view.keepScreenOn = false }
    }

    // Make it a screen (docs §13.9): the Create form over the player; on success the session starts and this same
    // player carries on as the screen's.
    var making by rememberSaveable { mutableStateOf(false) }
    val lobbyState by lobby.state.collectAsStateWithLifecycle()
    // Read through to the controller too: Make it a screen clears what plays alone and starts the session in one step,
    // and two collected flows can land in different frames; the player must never drop out between them.
    val s = session ?: controller.session.value
    val pair = if (s != null) {
        screenState(controller, s, fullscreen, toggleFullscreen)
    } else {
        val alone = solo ?: controller.solo.value ?: return
        aloneState(controller, alone, fullscreen, toggleFullscreen, openFile, makeScreen = { lobby.dismissMessage(); making = true })
    }
    LaunchedEffect(s) { if (s != null) making = false }
    if (making && s == null) {
        val alone = solo
        me.sriharan.kino.ui.lobby.CreateDialog(
            lobbyState,
            onCreate = { form -> lobby.create(form.request(), form.theatreId) },
            onDismiss = { making = false; lobby.dismissMessage() },
            startsWith = alone?.let { me.sriharan.kino.ui.lobby.StartsWith(it.title, controller.player.position) },
            error = lobbyState.message,
        )
    }
    val youTube by controller.youTubeActive.collectAsStateWithLifecycle()
    val youTubeControls by controller.youTubeControls.collectAsStateWithLifecycle()
    ScreenUi(pair.first, pair.second, video = { if (youTube && s != null) YouTubeView(controller.youtube, youTubeControls) else VideoSurface(controller.player, Modifier) })
}

/**
 * Playing alone (wiki Reference-Playlist-and-Media §15.3, docs §13.9): the same player with no theatre; every
 * control acts on this player, no permission needed; Picture, Audio and Subtitles act on what plays here.
 */
@Composable
private fun aloneState(
    controller: ScreenController,
    solo: ScreenController.SoloState,
    fullscreen: Boolean,
    toggleFullscreen: () -> Unit,
    openFile: () -> Unit,
    makeScreen: () -> Unit,
): Pair<ScreenUiState, ScreenActions> {
    val position by controller.player.positionFlow.collectAsStateWithLifecycle()
    val duration by controller.player.durationFlow.collectAsStateWithLifecycle()
    val paused by controller.player.pausedFlow.collectAsStateWithLifecycle()
    val error by controller.player.errorFlow.collectAsStateWithLifecycle()
    val busy by controller.busy.collectAsStateWithLifecycle()
    val media by controller.media.ui.collectAsStateWithLifecycle()
    val pickSubtitle = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) controller.media.loadSubtitle(uri)
    }
    val item = Item("alone", if (solo.isFile) "local" else "url", solo.title, duration, solo.uri.toString().takeIf { !solo.isFile })
    val state = ScreenUiState(
        screenName = "", theatreName = "", code = "", item = item, playlist = emptyList(), mapping = emptyMap(),
        viewers = emptyList(), selfId = null, chat = emptyList(), position = position, duration = duration,
        playing = !paused, zone = me.sriharan.kino.core.sync.SyncZone.InSync, pingMs = null, reconnecting = false,
        canToggle = true, canSeek = duration != null, canAdd = false, canChat = false, error = error,
        fullscreen = fullscreen, busy = busy,
        media = media.copy(inScreen = false, canSeek = true),
        alone = AloneInfo(solo.title, solo.checking, solo.resumedAt),
    )
    val m = controller.media
    val actions = ScreenActions(
        leave = controller::showLobbyFromSolo,
        togglePlay = controller::soloToggle,
        seekTo = controller::soloSeekTo,
        seekBy = controller::soloSeekBy,
        openFiles = openFile,
        pickFor = {},
        playItem = {},
        sendChat = {},
        dismissNotice = {},
        toggleFullscreen = toggleFullscreen,
        media = MediaActions(
            chooseSubtitle = m::chooseSubtitle,
            loadSubtitleFile = { pickSubtitle.launch(arrayOf("*/*")) },
            setSubOffset = m::setSubtitleOffset,
            setSubStyle = m::setSubtitleStyle,
            selectAudio = m::selectAudio,
            setView = m::setView,
            setPerFile = m::rememberForFile,
            resetView = m::resetView,
            setVolume = m::setVolume,
            nudgeVolume = m::nudgeVolume,
            toggleMute = m::toggleMute,
            answerBoost = m::answerBoost,
            chapterPictures = controller::chapterPictures,
            seekChapter = controller::soloSeekTo,
            toggleRemaining = m::toggleRemaining,
        ),
        alone = AlonePlayerActions(
            toLobby = controller::showLobbyFromSolo,
            openFile = openFile,
            makeScreen = makeScreen,
            startOver = controller::soloStartOver,
        ),
    )
    return state to actions
}
