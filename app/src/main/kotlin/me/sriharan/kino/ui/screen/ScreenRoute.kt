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
 * Collects the session and the player into [ScreenUiState] and shows [ScreenUi]. The fullscreen button locks the
 * orientation it asks for (as video players do); leaving the screen releases it.
 */
@SuppressLint("SourceLockedOrientationActivity")
@Composable
fun ScreenRoute(controller: ScreenController, s: ScreenSession) {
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

    // Landscape is fullscreen; the button locks the orientation it asks for until the screen is left.
    val context = LocalContext.current
    val activity = context as? Activity
    // Chat beyond the messages (pop-ups, reactions, unread, mute and hide here, GIFs), for as long as this session lasts.
    val chatModel = remember(s) { ChatModel(s, ChatPrefs(context, (context.applicationContext as KinoApplication).profile), (context.applicationContext as KinoApplication).http, scope, BuildConfig.GIPHY_API_KEY) }
    LaunchedEffect(chatModel) { chatModel.run() }
    val chatUi by chatModel.state.collectAsStateWithLifecycle()
    val fullscreen = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val view = LocalView.current
    DisposableEffect(fullscreen) {
        val window = activity?.window
        if (window != null) {
            val insets = WindowCompat.getInsetsController(window, view)
            if (fullscreen) {
                insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                insets.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                insets.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose { }
    }
    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let { WindowCompat.getInsetsController(it, view).show(WindowInsetsCompat.Type.systemBars()) }
        }
    }
    // The display stays awake while the screen plays (docs §16: Windows through libmpv, the web a wake lock).
    DisposableEffect(paused) {
        view.keepScreenOn = !paused
        onDispose { view.keepScreenOn = false }
    }

    // Back leaves fullscreen first, then the screen.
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
    BackHandler {
        if (fullscreen) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        else leave()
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
    ScreenUi(
        state,
        ScreenActions(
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
            toggleFullscreen = {
                activity?.requestedOrientation =
                    if (fullscreen) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            },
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
        ),
        video = { if (youTube) YouTubeView(controller.youtube, youTubeControls) else VideoSurface(controller.player, Modifier) },
    )
}
