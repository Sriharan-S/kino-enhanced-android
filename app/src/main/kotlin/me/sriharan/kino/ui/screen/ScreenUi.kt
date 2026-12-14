package me.sriharan.kino.ui.screen

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import kotlinx.coroutines.delay
import me.sriharan.kino.core.NoticeStack
import me.sriharan.kino.core.chat.ChatPops
import me.sriharan.kino.core.chat.ChatRules
import me.sriharan.kino.core.media.LocalFile
import me.sriharan.kino.core.media.MatchKind
import me.sriharan.kino.core.media.MediaMatch
import me.sriharan.kino.core.media.OwnLinks
import me.sriharan.kino.core.media.RelativeSeek
import me.sriharan.kino.core.media.ResumePositions
import me.sriharan.kino.core.media.Shortcut
import me.sriharan.kino.core.media.ShortcutAction
import me.sriharan.kino.core.media.Solo
import me.sriharan.kino.core.media.VideoTaps
import me.sriharan.kino.core.protocol.ChatMessage
import me.sriharan.kino.core.protocol.CoHostInfo
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.core.protocol.ReadyCheck
import me.sriharan.kino.core.protocol.Role
import me.sriharan.kino.core.protocol.ScreenInfo
import me.sriharan.kino.core.protocol.ViewerInfo
import me.sriharan.kino.core.sync.SyncZone
import me.sriharan.kino.ui.KinoIcons
import me.sriharan.kino.ui.adaptive.BackStep
import me.sriharan.kino.ui.adaptive.LocalWindowClass
import me.sriharan.kino.ui.adaptive.PanelTab
import me.sriharan.kino.ui.adaptive.PlayerLayout
import me.sriharan.kino.ui.adaptive.PlayerMode
import me.sriharan.kino.ui.adaptive.WindowClass
import me.sriharan.kino.ui.adaptive.windowClass
import me.sriharan.kino.ui.design.CountBadge
import me.sriharan.kino.ui.design.CountTab
import me.sriharan.kino.ui.design.EmptyState
import me.sriharan.kino.ui.design.RoomPill
import me.sriharan.kino.ui.player.PlayerChrome
import me.sriharan.kino.ui.player.PlayerScaffold
import me.sriharan.kino.ui.player.rememberPlayerChrome
import me.sriharan.kino.ui.theme.LocalKinoColors
import me.sriharan.kino.ui.theme.Motion
import me.sriharan.kino.ui.theme.OnVideo
import me.sriharan.kino.ui.theme.Space
import kotlin.math.roundToInt

/** Everything the player shows, as plain values (so it can be rendered with sample data). */
data class ScreenUiState(
    val screenName: String,
    val theatreName: String,
    val code: String,
    val item: Item?,
    val playlist: List<Item>,
    val mapping: Map<String, LocalFile>,
    val viewers: List<ViewerInfo>,
    val selfId: String?,
    val chat: List<ChatMessage>,
    val position: Double?,
    val duration: Double?,
    val playing: Boolean,
    val zone: SyncZone,
    val pingMs: Double?,
    val reconnecting: Boolean,
    val canToggle: Boolean,
    val canSeek: Boolean,
    val canAdd: Boolean,
    val canChat: Boolean,
    val error: String?,
    /** Notices (C-19.4): at most 3, timed ones go by themselves, sticky ones have Dismiss (or their action). */
    val notices: List<NoticeStack.Notice> = emptyList(),
    /** What is being done right now ("Reading 2 of 5: …"), shown with the notices. */
    val progress: String? = null,
    /** Fullscreen: a phone in landscape, or the fullscreen button on a larger window (wiki Reference-Android-Design §2.5). */
    val fullscreen: Boolean = false,
    /** `playlist.add_external`: Add a link… (§4.4). */
    val canAddLink: Boolean = false,
    /** The stored position the resume banner offers (Reference-Playlist-and-Media §11), or null. */
    val resumeOffer: Double? = null,
    val isPrivate: Boolean = false,
    /** Chat beyond the messages: permissions, quiet people, unread, pop-ups, reactions, the GIF picker. */
    val chatUi: ChatUiState = ChatUiState(),
    /** Subtitles, audio track, picture and sound, and the sync details (MediaUi.kt). */
    val media: MediaUiState = MediaUiState(),
    // People, roles and screen settings (PeopleUi.kt, RolesUi.kt, SettingsUi.kt, Banners.kt).
    val roles: List<Role> = emptyList(),
    val coHosts: List<CoHostInfo> = emptyList(),
    val screen: ScreenInfo? = null,
    val ready: ReadyCheck? = null,
    /** Names the screen waits for ("wait for everyone"), or null. */
    val hold: List<String>? = null,
    /** The theatre's clock now (ms), for the ready check's countdown. */
    val theatreNowMs: Double = 0.0,
    /** A refused people or settings action's reason, until dismissed. */
    val actionError: String? = null,
    /** The theatre has `name.set` (C-3.2): your own Viewers row offers Change name…. */
    val canRename: Boolean = false,
    /** What the player waits for: the spinner in the middle of the video (Windows 0.6.1). */
    val busy: Busy = Busy.None,
    /** This viewer's own links for link items (item id → its name; C-14.13). */
    val ownLinks: Map<String, String> = emptyMap(),
    /** Match my files… is reading files: its buttons show a spinner (Windows 0.6.1). */
    val matching: Boolean = false,
    /** Playing alone (outside a screen, docs §13.9): the same player without the screen's parts; null in a screen. */
    val alone: AloneInfo? = null,
)

/** What only the player alone shows: its title line, the resumed toast. */
data class AloneInfo(
    val title: String,
    /** A link's server is being asked for its name ("Checking the link…" under the title). */
    val checking: Boolean = false,
    /** "Resumed at m:ss" for 5 s after a resume, with Start over. */
    val resumedAt: Double? = null,
)

/** What the player waits for (wiki Reference-Player-Layout §14.1): nothing, a file or link opening, or data or a seek. */
enum class Busy { None, Loading, Buffering }

/** The player alone's own actions (docs §13.9). */
class AlonePlayerActions(
    /** Lobby (and Back): the lobby in front; it pauses. */
    val toLobby: () -> Unit = {},
    /** Open a file: replaces what plays alone. */
    val openFile: () -> Unit = {},
    /** Make it a screen: the Create sheet; the screen starts with this at the current position. */
    val makeScreen: () -> Unit = {},
    /** The resumed toast's Start over. */
    val startOver: () -> Unit = {},
)

class ScreenActions(
    val leave: () -> Unit,
    val togglePlay: () -> Unit,
    val seekTo: (Double) -> Unit,
    val seekBy: (Double) -> Unit,
    val openFiles: () -> Unit,
    val pickFor: (Item) -> Unit,
    val playItem: (Item) -> Unit,
    val sendChat: (String) -> Unit,
    val dismissNotice: (Long) -> Unit,
    val toggleFullscreen: () -> Unit = {},
    /** Opens the Add a link dialog. */
    val addLink: () -> Unit = {},
    /** N / P: next or previous item (`playback.skip`). */
    val skip: (next: Boolean) -> Unit = {},
    /** Screen settings' Save diagnostics… (§8.2). */
    val saveDiagnostics: () -> Unit = {},
    /** The resume banner's Resume from (a seek for everyone) and ✕. */
    val resumeFrom: () -> Unit = {},
    val dismissResume: () -> Unit = {},
    /** Add folder… (with playlist.add): the folder's videos, not its subfolders (§4.2). */
    val addFolder: () -> Unit = {},
    /** Match my files… and Match a folder… (everyone): your copies, matched without adding (§5.3). */
    val matchFiles: () -> Unit = {},
    val matchFolder: () -> Unit = {},
    val invite: () -> Unit = {},
    /** Change name…'s Save (C-3.2): keeps the name for this profile and sends `name.set`. */
    val rename: (String) -> Unit = {},
    /** Use my own link… for a link item (opens the dialog), and Use the shared link (C-14.13). */
    val useOwnLink: (Item) -> Unit = {},
    val useSharedLink: (Item) -> Unit = {},
    /** A notice's own action (Play alone instead, docs §13.9). */
    val noticeAction: (Long) -> Unit = {},
    val chat: ChatActions = ChatActions(),
    val media: MediaActions = MediaActions(),
    val people: PeopleActions = PeopleActions(),
    val alone: AlonePlayerActions = AlonePlayerActions(),
)

/** hh:mm:ss, as every Kino client shows times (C-12.12). */
fun clock(seconds: Double?): String = me.sriharan.kino.core.media.TimeText.clock(seconds)

/**
 * The player, for a screen and for playing alone (wiki Reference-Android-Design §2): one [PlayerScaffold] whose mode
 * comes from the window (stacked on a phone held upright, immersive in landscape or fullscreen, a supporting pane on a
 * wide window, tabletop on a half-folded foldable). Stateless: everything comes from [state] and goes to [actions];
 * which sheet, panel and tab is open is the [PlayerChrome] it remembers.
 */
@Composable
fun ScreenUi(
    state: ScreenUiState,
    actions: ScreenActions,
    initialTab: Int = 1,
    initialSheet: MediaSheet? = null,
    video: @Composable () -> Unit,
) {
    val overlays = remember { PeopleOverlays() }
    val keySeek = remember { RelativeSeek(SystemClock::uptimeMillis) }
    val window = windowClass()
    val chrome = rememberPlayerChrome(PanelTab.entries[initialTab.coerceIn(0, 2)], initialSheet)
    val mode = PlayerLayout.mode(window, state.fullscreen)
    val alone = state.alone != null
    CompositionLocalProvider(
        LocalPeopleOverlays provides overlays, LocalWindowClass provides window,
        // No Surface at the root (the video is black in immersive): the content colour is set here.
        LocalContentColor provides if (mode == PlayerMode.Immersive) OnVideo.content else MaterialTheme.colorScheme.onSurface,
    ) {
        // Back (§4): sheets and pages close themselves first (they are on top); then the side sheet, fullscreen, and
        // alone the lobby or in a screen leaving (the host is asked).
        BackHandler {
            when (PlayerLayout.back(mode == PlayerMode.Immersive && chrome.panel != null, state.fullscreen, alone)) {
                BackStep.ClosePanel -> chrome.panel = null
                BackStep.ExitFullscreen -> actions.toggleFullscreen()
                BackStep.ShowLobby -> actions.alone.toLobby()
                BackStep.Leave -> actions.leave()
            }
        }
        Box(
            Modifier.fillMaxSize().background(if (mode == PlayerMode.Immersive) Color.Black else MaterialTheme.colorScheme.surface)
                .playerKeys(state.fullscreen) { s, repeat -> shortcut(s, repeat, state, actions, keySeek) },
        ) {
            PlayerBody(state, actions, chrome, mode, window, overlays, video)
            MediaSheetHost(chrome.sheet, { chrome.sheet = null }, state.media, actions.media)
            if (!alone) PeopleOverlayHost(state, actions)
        }
    }
}

/** A keyboard shortcut (wiki Reference-Player-Layout §13), with the permissions the buttons have; alone, no permission. */
private fun shortcut(s: Shortcut, repeat: Boolean, state: ScreenUiState, actions: ScreenActions, keySeek: RelativeSeek): Boolean {
    val alone = state.alone != null
    when (s.action) {
        ShortcutAction.None -> Unit // a held toggle: swallowed
        ShortcutAction.TogglePlay -> if (state.canToggle && state.item != null) actions.togglePlay()
        ShortcutAction.Seek -> if (state.canSeek && (!repeat || keySeek.repeatAllowed())) actions.seekBy(s.seconds)
        ShortcutAction.VolumeUp -> actions.media.nudgeVolume(1)
        ShortcutAction.VolumeDown -> actions.media.nudgeVolume(-1)
        ShortcutAction.ToggleMute -> actions.media.toggleMute()
        ShortcutAction.ToggleFullscreen -> actions.toggleFullscreen()
        ShortcutAction.ExitFullscreen -> if (state.fullscreen) actions.toggleFullscreen()
        ShortcutAction.Next -> if (!alone) actions.skip(true)
        ShortcutAction.Previous -> if (!alone) actions.skip(false)
        ShortcutAction.Restart -> if (state.canSeek) actions.seekTo(0.0)
    }
    return true
}

/**
 * Taps on the video (wiki Reference-Player-Layout §12): a single tap never plays or pauses (C-12.14); in immersive it
 * shows or hides the bars ([onTap]). A double tap on the left or right third seeks 10 s (with `playback.seek`, C-12.8,
 * [VideoTaps]), elsewhere it toggles fullscreen. Buttons and overlays keep their taps.
 */
@Composable
private fun Modifier.videoTaps(state: ScreenUiState, actions: ScreenActions, onTap: () -> Unit = {}): Modifier {
    val current by rememberUpdatedState(state)
    val act by rememberUpdatedState(actions)
    val tap by rememberUpdatedState(onTap)
    return pointerInput(Unit) {
        detectTapGestures(
            onTap = { tap() },
            onDoubleTap = { at ->
                val t = VideoTaps.doubleTap(at.x, size.width.toFloat(), current.canSeek, current.item != null)
                val seek = VideoTaps.seekOf(t)
                if (seek != null) act.seekBy(seek) else act.toggleFullscreen()
            },
        )
    }
}

/** The navigation bar or the keyboard below, whichever is taller, and the navigation bar at the sides. */
internal val BottomInsets: WindowInsets
    @Composable get() = WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)

/** Tests can say the keyboard is up (Robolectric has no keyboard). */
internal val LocalKeyboardShown = staticCompositionLocalOf<Boolean?> { null }

/** Whether the on-screen keyboard is up. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun keyboardShown(): Boolean = LocalKeyboardShown.current ?: WindowInsets.isImeVisible

/** How long the fullscreen controls stay after the last tap while playing (Windows and the web: 3000 ms). */
const val HIDE_CONTROLS_MS = 3000L

/** The player's slots in [PlayerScaffold], with what each mode needs (§2.6). */
@Composable
private fun PlayerBody(
    state: ScreenUiState,
    actions: ScreenActions,
    chrome: PlayerChrome,
    mode: PlayerMode,
    window: WindowClass,
    overlays: PeopleOverlays,
    video: @Composable () -> Unit,
) {
    val alone = state.alone != null
    val immersive = mode == PlayerMode.Immersive
    val sheetOpen = chrome.sheet != null || overlays.open != null
    // The chat is in view on its tab, in the pane, or in the immersive side sheet: otherwise messages pop up and count
    // as unread (wiki Reference-Chat-and-Notices §4, §7.1).
    val chatInView = !alone && when (mode) {
        PlayerMode.Immersive -> chrome.panel == PanelTab.Chat
        PlayerMode.Supporting -> !chrome.paneHidden && chrome.tab == PanelTab.Chat
        else -> chrome.tab == PanelTab.Chat
    }
    LaunchedEffect(chatInView) { actions.chat.inView(chatInView) }
    val openChat = {
        if (immersive) chrome.panel = PanelTab.Chat else {
            chrome.tab = PanelTab.Chat
            chrome.paneHidden = false
        }
        actions.chat.openChat()
    }
    val pickPanel: (PanelTab?) -> Unit = { p -> if (p == PanelTab.Chat) openChat() else chrome.panel = p }
    // Immersive bars: shown, then gone 3 s after the last tap while playing; they stay while paused or with a sheet open.
    var shown by remember { mutableStateOf(true) }
    var lastInput by remember { mutableLongStateOf(0L) }
    LaunchedEffect(immersive, state.playing, lastInput, shown, sheetOpen) {
        if (!immersive || !state.playing || sheetOpen) shown = true
        else if (shown) {
            delay(HIDE_CONTROLS_MS)
            shown = false
        }
    }
    val alpha by animateFloatAsState(if (shown || !immersive) 1f else 0f, tween(if (shown) Motion.BARS_IN_MS else Motion.BARS_OUT_MS), label = "bars")
    var barHeight by remember { mutableIntStateOf(0) }
    var topHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    // While typing in Chat on a stacked phone, only the video, the messages and the input stay (owner report 2026-12-08).
    val typing = keyboardShown() && chatInView && (mode == PlayerMode.Stacked || mode == PlayerMode.Tabletop)
    val panelTabs = if (immersive && !alone) PanelTabs(chrome.panel, pickPanel) else null
    val bottomInset = WindowInsets.navigationBars.getBottom(density)
    val insetsModifier = if (immersive) Modifier else Modifier.windowInsetsPadding(
        WindowInsets.statusBars.union(WindowInsets.displayCutout).union(WindowInsets.navigationBars).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
    )
    PlayerScaffold(
        mode = mode,
        modifier = Modifier.fillMaxSize().then(insetsModifier),
        videoAspect = state.media.videoAspect,
        sidePanelOpen = chrome.panel != null && !alone,
        paneShown = !alone && !chrome.paneHidden,
        hingeTopPx = window.hingeTopDp?.let { with(density) { it.dp.roundToPx() } },
        bottomInsetPx = bottomInset,
        video = {
            VideoArea(
                state, actions, mode, video, openChat,
                barsShown = immersive && shown, topPx = topHeight, barPx = barHeight,
                onTap = {
                    if (immersive) {
                        shown = !shown || !state.playing || sheetOpen
                        lastInput = System.nanoTime()
                    }
                },
            )
        },
        topBar = {
            if (immersive) {
                if (alpha > 0f) {
                    Box(Modifier.fillMaxWidth().alpha(alpha).background(OnVideo.scrim).onSizeChanged { topHeight = it.height }) {
                        CompositionLocalProvider(LocalContentColor provides OnVideo.content) {
                            PlayerTopBar(state, actions, chrome, mode, window, onVideo = true, Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)))
                        }
                    }
                }
            } else if (!typing) PlayerTopBar(state, actions, chrome, mode, window, onVideo = false)
        },
        controls = {
            if (immersive) {
                if (alpha > 0f) {
                    Column(
                        Modifier.fillMaxWidth().alpha(alpha).testTag("fullscreen-controls").background(OnVideo.scrim)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                            .padding(bottom = 4.dp).onSizeChanged { barHeight = it.height },
                    ) {
                        CompositionLocalProvider(LocalContentColor provides OnVideo.content) {
                            Controls(state, actions, onScrim = true, openSheet = { chrome.sheet = it }, panel = panelTabs)
                        }
                    }
                }
            } else if (!typing) Controls(state, actions, openSheet = { chrome.sheet = it })
        },
        extras = { if (!immersive && !typing) Extras(state, actions) },
        pane = {
            when {
                alone -> if (mode == PlayerMode.Stacked || mode == PlayerMode.Tabletop) AloneCard(state, actions)
                immersive -> chrome.panel?.let { p -> SidePanel(state, actions, p) { chrome.panel = null } }
                else -> PanelArea(state, actions, chrome, mode, openChat, showTabs = !typing)
            }
        },
    )
}

/** The side panel's tabs in immersive's bottom bar: which is open (null: none) and what picking one does. */
class PanelTabs(val open: PanelTab?, val pick: (PanelTab?) -> Unit)

/**
 * The video and what lies over it (§2.6): the attention glow, the spinner, the volume indicator, the sync details,
 * what the video says, the people banners, chat pop-ups and reactions (bottom right), and in immersive the notices
 * and the resume offer.
 */
@Composable
private fun VideoArea(
    state: ScreenUiState,
    actions: ScreenActions,
    mode: PlayerMode,
    video: @Composable () -> Unit,
    openChat: () -> Unit,
    barsShown: Boolean,
    topPx: Int,
    barPx: Int,
    onTap: () -> Unit,
) {
    val immersive = mode == PlayerMode.Immersive
    val alone = state.alone != null
    val density = LocalDensity.current
    val topDp = with(density) { if (barsShown) topPx.toDp() else 0.dp }
    val barDp = with(density) { if (barsShown) barPx.toDp() else 0.dp }
    val chatTop by animateDpAsState(topDp, tween(Motion.BARS_OUT_MS), label = "chatTop")
    val chatInset by animateDpAsState(barDp, tween(Motion.BARS_OUT_MS), label = "chatInset")
    var area by remember { mutableStateOf(IntSize.Zero) }
    Box(Modifier.fillMaxSize().background(Color.Black).testTag("video").onSizeChanged { area = it }.videoTaps(state, actions, onTap)) {
        video()
        // The attention glow on the video's edge (§7.3) where the pop-ups can be missed: immersive and the wide layout.
        if (!alone && mode != PlayerMode.Stacked) AttentionGlow(state.chatUi.pops, rememberAnimationsOn())
        BusyIndicator(state.busy, Modifier.align(Alignment.Center))
        val corner = Modifier.padding(start = 12.dp, top = 12.dp + topDp)
        VolumeIndicator(state.media.volumeIndicator, Modifier.align(Alignment.TopStart).then(corner))
        if (!alone) SyncDetails(state.media, state.zone, state.pingMs, corner)
        VideoMessage(state, actions)
        if (alone) return@Box
        var popsSize by remember { mutableStateOf(IntSize.Zero) }
        var noticesHeight by remember { mutableIntStateOf(0) }
        ChatOverlay(state.chatUi, actions.chat, openChat, bottomInset = chatInset, topInset = chatTop, fullscreen = immersive) { popsSize = it }
        PeopleBanners(state, actions, Modifier.align(Alignment.TopCenter).padding(top = 8.dp + topDp))
        if (immersive) {
            // Notices bottom right, above the bar and above the chat pop-ups, never over them (Reference-Chat-and-Notices
            // §7.6); left of the pop-ups when they don't fit above (ChatPops.noticesPlace).
            val place = with(density) {
                val pops = if (state.chatUi.pops.isEmpty()) IntSize.Zero else popsSize
                ChatPops.noticesPlace(
                    areaWidth = area.width.toDp().value, freeHeight = (area.height.toDp() - chatTop - chatInset).value,
                    popsWidth = pops.width.toDp().value, popsHeight = pops.height.toDp().value, noticesHeight = noticesHeight.toDp().value,
                )
            }
            Notices(
                state, actions,
                Modifier.align(Alignment.BottomEnd).padding(end = place.end.dp, bottom = chatInset + place.bottom.dp)
                    .widthIn(max = if (area.width == 0) 320.dp else min(320.dp, with(density) { area.width.toDp() } - place.end.dp - ChatPops.MARGIN.dp))
                    .onSizeChanged { noticesHeight = it.height },
                onVideo = true,
            )
            state.resumeOffer?.let {
                ResumeOffer(it, actions, Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = chatInset + 12.dp).widthIn(max = 360.dp))
            }
        }
    }
}

/**
 * The top bar (§2.1–2.4): Leave (or Lobby alone), the title and the room pill (or "Playing alone"), then Invite and
 * Screen settings; alone, Open a file and Make it a screen (in the ⋮ menu on a compact window, docs §13.9); on the wide
 * layout, the button that hides or shows the pane.
 */
@Composable
private fun PlayerTopBar(
    state: ScreenUiState,
    actions: ScreenActions,
    chrome: PlayerChrome,
    mode: PlayerMode,
    window: WindowClass,
    onVideo: Boolean,
    modifier: Modifier = Modifier,
) {
    val overlays = LocalPeopleOverlays.current
    val alone = state.alone
    val inline = mode == PlayerMode.Immersive || mode == PlayerMode.Supporting
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = if (alone != null) actions.alone.toLobby else actions.leave) {
            Icon(KinoIcons.arrowBack, if (alone != null) "Lobby" else "Leave")
        }
        if (alone != null) {
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(alone.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (alone.checking) me.sriharan.kino.core.media.LinkProbe.CHECKING else "Playing alone",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (onVideo) OnVideo.contentSoft else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (window.width == me.sriharan.kino.ui.adaptive.WidthClass.Compact && !inline) {
                AloneMenu(actions)
            } else {
                IconButton(onClick = actions.alone.openFile) { Icon(KinoIcons.file, "Open a file") }
                FilledTonalButton(onClick = actions.alone.makeScreen, modifier = Modifier.padding(horizontal = 4.dp)) {
                    Icon(KinoIcons.add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(MAKE_IT_A_SCREEN)
                }
            }
            return@Row
        }
        val pill = roomPill(state.screenName, state.theatreName, state.pingMs)
        Column(Modifier.weight(1f).padding(start = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (inline) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(state.item?.name ?: state.screenName, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(8.dp))
                    if (state.reconnecting) ReconnectingLine() else RoomPill(pill, Modifier.widthIn(max = 280.dp), onVideo = onVideo)
                }
            } else {
                Text(state.item?.name ?: state.screenName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (state.reconnecting) ReconnectingLine() else RoomPill(pill, Modifier.widthIn(max = 280.dp))
            }
        }
        if (state.can(Permissions.SCREEN_INVITE)) IconButton(onClick = actions.invite) { Icon(KinoIcons.invite, "Invite people") }
        // Screen settings, shown to everyone (read-only without permission), as on the web.
        IconButton(onClick = { overlays.open = PeopleOverlay.Settings }) { Icon(KinoIcons.settings, "Screen settings") }
        if (mode == PlayerMode.Supporting) {
            IconButton(onClick = { chrome.paneHidden = !chrome.paneHidden }) {
                Icon(if (chrome.paneHidden) KinoIcons.dock else KinoIcons.undock, if (chrome.paneHidden) "Show the side panel" else "Hide the side panel")
            }
        }
    }
}

/** The Make it a screen label (docs §13.9). */
const val MAKE_IT_A_SCREEN = "Make it a screen"

@Composable
private fun ReconnectingLine() {
    Text("Reconnecting… (playback continues)", style = MaterialTheme.typography.bodySmall, color = LocalKinoColors.current.warning, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Alone on a compact window: ⋮ holds Open a file and Make it a screen (docs §13.9). */
@Composable
private fun AloneMenu(actions: ScreenActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(KinoIcons.more, "More options") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(MAKE_IT_A_SCREEN) }, leadingIcon = { Icon(KinoIcons.add, null) }, onClick = { open = false; actions.alone.makeScreen() })
            DropdownMenuItem(text = { Text("Open a file") }, leadingIcon = { Icon(KinoIcons.file, null) }, onClick = { open = false; actions.alone.openFile() })
        }
    }
}

/**
 * Alone, under the controls on a phone held upright: the resumed toast, and the card that offers Make it a screen
 * (docs §13.9: the screen starts here, at the current position).
 */
@Composable
private fun AloneCard(state: ScreenUiState, actions: ScreenActions) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).windowInsetsPadding(BottomInsets).padding(Space.l), verticalArrangement = Arrangement.spacedBy(Space.m)) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(Space.xl), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                Icon(KinoIcons.viewers, null, tint = MaterialTheme.colorScheme.primary)
                Text("Watch this with others", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Make it a screen: it starts with this ${if (state.item?.isLocal == false) "link" else "file"}" +
                        (state.position?.let { " at ${clock(it)}" } ?: "") + ". Invite people with a code or a link; each plays their own copy.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = actions.alone.makeScreen, modifier = Modifier.padding(top = Space.s).heightIn(min = 48.dp)) {
                    Icon(KinoIcons.add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(MAKE_IT_A_SCREEN)
                }
            }
        }
        OutlinedButton(onClick = actions.alone.openFile) {
            Icon(KinoIcons.file, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Open another file")
        }
    }
}

/** Under the controls (stacked, tabletop, the wide layout): the resumed toast alone, the notices, the resume offer. */
@Composable
private fun Extras(state: ScreenUiState, actions: ScreenActions) {
    Column(Modifier.fillMaxWidth()) {
        state.alone?.resumedAt?.let { at ->
            Notice(Solo.resumedNotice(at), null, false, action = "Start over" to actions.alone.startOver)
        }
        Notices(state, actions)
        if (state.alone == null) state.resumeOffer?.let { ResumeOffer(it, actions, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
    }
}

/**
 * The panels (Viewers, Playlist, Chat) under the controls (stacked, tabletop) or in the wide layout's pane: the tabs
 * with their badges, then the open one; the navigation bar and the keyboard below.
 */
@Composable
private fun PanelArea(state: ScreenUiState, actions: ScreenActions, chrome: PlayerChrome, mode: PlayerMode, openChat: () -> Unit, showTabs: Boolean = true) {
    val pane = mode == PlayerMode.Supporting
    Surface(Modifier.fillMaxSize(), color = if (pane) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surface) {
        Column(Modifier.windowInsetsPadding(if (pane) BottomInsets.union(WindowInsets.statusBars.only(WindowInsetsSides.Top)) else BottomInsets)) {
            if (showTabs) PanelTabRow(state, chrome.tab) { t -> if (t == PanelTab.Chat) openChat() else chrome.tab = t }
            Box(Modifier.weight(1f)) { PanelContent(state, actions, chrome.tab) }
        }
    }
}

/** The three tabs with icon, label and badge: the viewer count, the playlist's length, unread chat (§8). */
@Composable
private fun PanelTabRow(state: ScreenUiState, selected: PanelTab, pick: (PanelTab) -> Unit) {
    PrimaryTabRow(selectedTabIndex = selected.ordinal, containerColor = Color.Transparent) {
        CountTab(selected == PanelTab.Viewers, { pick(PanelTab.Viewers) }, KinoIcons.viewers, "Viewers", state.viewers.size)
        CountTab(selected == PanelTab.Playlist, { pick(PanelTab.Playlist) }, KinoIcons.playlist, "Playlist", state.playlist.size)
        CountTab(selected == PanelTab.Chat, { pick(PanelTab.Chat) }, KinoIcons.chat, "Chat", state.chatUi.unread, alert = true)
    }
}

@Composable
private fun PanelContent(state: ScreenUiState, actions: ScreenActions, tab: PanelTab) {
    when (tab) {
        PanelTab.Viewers -> PeopleList(state, actions)
        PanelTab.Playlist -> PlaylistTab(state, actions)
        PanelTab.Chat -> ChatTab(state, actions)
    }
}

/**
 * Immersive's side sheet (§2.2): beside the video (it narrows; nothing covers the picture), a header with the tab's
 * name and ✕, then the tab as in portrait. The keyboard pushes only its input up.
 */
@Composable
private fun SidePanel(state: ScreenUiState, actions: ScreenActions, panel: PanelTab, close: () -> Unit) {
    Surface(Modifier.fillMaxSize().testTag("side-panel"), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.windowInsetsPadding(WindowInsets.ime.union(WindowInsets.safeDrawing).only(WindowInsetsSides.Vertical + WindowInsetsSides.End))) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(panel.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = close) { Icon(KinoIcons.close, "Close the side panel") }
            }
            Box(Modifier.weight(1f)) { PanelContent(state, actions, panel) }
        }
    }
}

/** The room pill's text: "Movie night · Aurora · 42 ms" ("– ms" before the first measure). */
fun roomPill(screen: String, theatre: String, pingMs: Double?): String =
    listOf(screen, theatre, pingMs?.let { "${it.roundToInt()} ms" } ?: "– ms").filter { it.isNotBlank() }.joinToString(" · ")

/** What the video area says (wiki Reference-Playlist-and-Media §9.2). */
@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun VideoMessage(state: ScreenUiState, actions: ScreenActions) {
    val item = state.item
    var second: Pair<String, () -> Unit>? = null
    val (title, body, button) = when {
        // Alone (docs §13.9): only a file or link that can't play is said.
        state.alone != null -> if (state.error != null) Triple("Can't play here", state.error, "Open another file…" to actions.alone.openFile) else return
        item == null && (state.canAdd || state.canAddLink) -> {
            // As the web's overlay: Open files… (with playlist.add) and Add a link… (with playlist.add_external).
            if (state.canAdd && state.canAddLink) second = "Add a link…" to actions.addLink
            Triple(
                "Pick something to watch",
                if (state.canAddLink) "Open a video file from this phone, or add a link. Everyone plays their own copy." else "Open a video file from this phone. Everyone plays their own copy.",
                if (state.canAdd) "Open files…" to actions.openFiles else "Add a link…" to actions.addLink,
            )
        }
        item == null -> Triple("Waiting for the host", "Nothing is playing yet.", null)
        state.error != null -> Triple(
            "Can't play here", state.error,
            when {
                item.isLocal -> "Choose another copy…" to { actions.pickFor(item) }
                // A link that didn't play (Windows 0.6.0): play another link of your own, or go back to the shared one.
                item.isYouTube -> null
                item.id in state.ownLinks -> OwnLinks.USE_SHARED to { actions.useSharedLink(item) }
                else -> OwnLinks.USE to { actions.useOwnLink(item) }
            },
        )
        item.isLocal && item.id !in state.mapping ->
            Triple("Choose your copy", "${item.name}${item.duration?.let { " · ${clock(it)}" } ?: ""}\nKino never sends video. Pick your own copy of this file.", "Choose file…" to { actions.pickFor(item) })
        state.zone == SyncZone.Waiting -> Triple(null, "Your copy has ended. Waiting for the others…", null)
        state.zone == SyncZone.NoFile -> Triple(null, "Loading “${item.name}”…", null)
        else -> return
    }
    Column(
        Modifier.fillMaxSize().background(OnVideo.veil).padding(20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        title?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = Color.White, textAlign = TextAlign.Center) }
        Text(body, style = MaterialTheme.typography.bodyMedium, color = OnVideo.contentSoft, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        // The two buttons wrap on a narrow video (a small phone in portrait), so neither is squeezed out.
        FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            button?.let { (label, onClick) -> Button(onClick = onClick) { Text(label) } }
            second?.let { (label, onClick) -> OutlinedButton(onClick = onClick) { Text(label) } }
        }
    }
}

/**
 * The controls under the video (portrait) or over its bottom edge (fullscreen). Owner request 2026-12-13: fullscreen's
 * bottom controls took most of a phone's landscape screen (Material's tall slider, the times on their own line, a 56 dp
 * button), so they are now one slim seek row (the times beside a 3 dp bar, [SeekBar]) and one row of buttons, 48 dp
 * touch targets throughout ([fullscreenControlsHeight]: 76 dp, 21% of a 360 dp landscape phone). Below 560 dp wide the
 * buttons take 40 dp, and below 460 dp the 10-second skips go (the seek bar stays), so no button is squeezed out.
 */
@Composable
private fun Controls(state: ScreenUiState, actions: ScreenActions, onScrim: Boolean = false, openSheet: (MediaSheet) -> Unit, panel: PanelTabs? = null) {
    BoxWithConstraints {
        val compact = maxWidth < 560.dp
        val skips = maxWidth >= 460.dp
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides if (compact) 40.dp else 48.dp) {
            Column(Modifier.padding(horizontal = if (onScrim) 8.dp else 12.dp)) {
                SeekRow(state, actions, onScrim)
                ButtonRow(state, actions, onScrim, openSheet, panel, compact, skips)
            }
        }
    }
}

/** The seek row: the time (elapsed or remaining, a tap switches), the slim bar, the length; [SEEK_VISUAL_HEIGHT] tall. */
@Composable
private fun SeekRow(state: ScreenUiState, actions: ScreenActions, onScrim: Boolean) {
    val duration = state.duration ?: state.item?.duration
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableStateOf(0.0) }
    val shownAt = if (dragging) dragValue else state.position
    val remaining = state.media.showRemaining
    val label = MaterialTheme.typography.labelMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
    Row(Modifier.fillMaxWidth().height(SEEK_VISUAL_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
        Text(
            me.sriharan.kino.core.media.TimeText.left(shownAt, duration, remaining),
            Modifier.tallTouch(SEEK_VISUAL_HEIGHT)
                .clickable(onClickLabel = me.sriharan.kino.core.media.TimeText.leftAction(remaining), onClick = actions.media.toggleRemaining)
                .semantics { contentDescription = me.sriharan.kino.core.media.TimeText.leftName(remaining) }
                .padding(horizontal = 4.dp).wrapContentHeight(),
            style = label,
        )
        SeekBar(
            value = shownAt ?: 0.0,
            max = duration ?: 1.0,
            enabled = state.canSeek && duration != null,
            onDrag = { dragging = true; dragValue = it },
            onDone = { dragging = false; actions.seekTo(it) },
            // The played part in primary, the rest quiet (as the web's seek bar).
            played = MaterialTheme.colorScheme.primary,
            rest = if (onScrim) Color.White.copy(alpha = 0.3f) else MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
        )
        Text(clock(duration), Modifier.padding(horizontal = 4.dp).semantics { contentDescription = "Length " + clock(duration) }, style = label)
    }
}

/**
 * Lays the content out [visual] tall but gives it a 48 dp touch area (centred), so a control on a slim row keeps a
 * full-size target without making the row taller (Compose takes touches outside a parent's bounds).
 */
internal fun Modifier.tallTouch(visual: Dp, touch: Dp = 48.dp): Modifier = layout { measurable, constraints ->
    val t = touch.roundToPx()
    val v = visual.roundToPx()
    val p = measurable.measure(constraints.copy(minHeight = t, maxHeight = t))
    layout(p.width, v) { p.place(0, (v - t) / 2) }
}

/** The buttons: subtitles, audio, chapters · −10 s, play, +10 s · (fullscreen: the panel's tabs |) picture, fullscreen. */
@Composable
private fun ButtonRow(state: ScreenUiState, actions: ScreenActions, onScrim: Boolean, openSheet: (MediaSheet) -> Unit, panel: PanelTabs?, compact: Boolean, skips: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SubtitlesButton(state.media, openSheet)
        AudioButton(state.media, openSheet)
        ChaptersButton(state.media, openSheet, compact = compact || panel != null)
        Spacer(Modifier.weight(1f))
        if (skips) IconButton(onClick = { actions.seekBy(-10.0) }, enabled = state.canSeek) { Icon(KinoIcons.back10, "Back 10 seconds") }
        FilledIconButton(
            onClick = actions.togglePlay,
            enabled = state.canToggle && state.item != null,
            shape = if (state.playing) CircleShape else RoundedCornerShape(if (onScrim) 12.dp else 16.dp),
            // Fullscreen: 40 dp inside its 48 dp target, so the row stays one button tall; portrait keeps 56 dp.
            modifier = if (onScrim) Modifier.size(40.dp) else Modifier.size(56.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
        ) { Icon(if (state.playing) KinoIcons.pause else KinoIcons.play, if (state.playing) "Pause" else "Play", Modifier.size(if (onScrim) 24.dp else 28.dp)) }
        if (skips) IconButton(onClick = { actions.seekBy(10.0) }, enabled = state.canSeek) { Icon(KinoIcons.forward10, "Forward 10 seconds") }
        Spacer(Modifier.weight(1f))
        // Fullscreen only: the side panel's tabs, then a divider (in portrait the tab row is right below).
        if (panel != null) {
            PanelTabButtons(state, panel)
            Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(24.dp).background(LocalContentColor.current.copy(alpha = 0.3f)))
        }
        PictureButton(state.media, openSheet)
        IconButton(onClick = actions.toggleFullscreen) {
            Icon(
                if (state.fullscreen) KinoIcons.exitFullScreen else KinoIcons.fullScreen,
                if (state.fullscreen) "Exit fullscreen" else "Fullscreen",
            )
        }
    }
}

/** The fullscreen bottom bar's height: the seek row, one 48 dp row of buttons and 4 dp under it. */
val fullscreenControlsHeight: Dp = SEEK_VISUAL_HEIGHT + 48.dp + 4.dp

/**
 * The spinner in the middle of the video (Windows 0.6.1, wiki Reference-Player-Layout §14.1): a 56 dp circle of black at
 * 55% with a 32 dp white ring, shown 300 ms after the player starts waiting (so quick seeks never flash it), and after 2 s
 * "Buffering…" (or "Loading…" while a file or link opens) on a dark pill under it. Gone as soon as playback goes on;
 * takes no touches.
 */
@Composable
private fun BusyIndicator(busy: Busy, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(false) }
    var words by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        shown = false
        words = false
        if (busy == Busy.None) return@LaunchedEffect
        delay(300)
        shown = true
        delay(1700)
        words = true
    }
    if (!shown || busy == Busy.None) return
    val text = if (busy == Busy.Loading) "Loading…" else "Buffering…"
    Column(modifier.semantics { contentDescription = text; liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).background(Color(0x8C000000), CircleShape), contentAlignment = Alignment.Center) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(32.dp), color = Color.White, strokeWidth = 3.dp)
        }
        if (words) {
            Text(text, Modifier.padding(top = 8.dp).background(Color(0x8C000000), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 3.dp),
                color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** "Volume 85%", "Volume 150% (boost)" or "Muted" at the top left of the video for a moment (Windows 0.6.0, C-16.9). */
@Composable
private fun VolumeIndicator(text: String?, modifier: Modifier = Modifier) {
    if (text == null) return
    Text(
        text,
        modifier.background(Color(0xB0202020), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
        color = Color.White, style = MaterialTheme.typography.labelLarge,
    )
}

/**
 * Viewers, Playlist and Chat as icon buttons (fullscreen's bottom bar, owner request 2026-12-09, as the web and
 * Windows): one opens the side panel on it, another switches it, the open one closes it (the panel's ✕ too). Badges:
 * the viewer count, the playlist's length, unread chat (in the error colour, Material's badge). The open one is filled.
 */
@Composable
private fun PanelTabButtons(state: ScreenUiState, panel: PanelTabs) {
    val tabs = listOf(
        Triple(PanelTab.Viewers, KinoIcons.viewers, state.viewers.size),
        Triple(PanelTab.Playlist, KinoIcons.playlist, state.playlist.size),
        Triple(PanelTab.Chat, KinoIcons.chat, state.chatUi.unread),
    )
    tabs.forEach { (tab, icon, count) ->
        val on = panel.open == tab
        val chat = tab == PanelTab.Chat
        IconButton(
            onClick = { panel.pick(if (on) null else tab) },
            colors = if (on) {
                IconButtonDefaults.iconButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            } else IconButtonDefaults.iconButtonColors(),
            modifier = Modifier.semantics { selected = on },
        ) {
            BadgedBox(badge = { if (count > 0) CountBadge(count, alert = chat) }) {
                val name = when {
                    chat && count > 0 -> "Chat, $count unread"
                    count > 0 -> "${tab.title}, $count"
                    else -> tab.title
                }
                Icon(icon, name)
            }
        }
    }
}

@Composable
private fun ResumeOffer(at: Double, actions: ScreenActions, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium, modifier = modifier) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(ResumePositions.offerText(at), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            Button(onClick = actions.resumeFrom) { Text(ResumePositions.offerButton(at)) }
            IconButton(onClick = actions.dismissResume) { Icon(KinoIcons.close, "Dismiss") }
        }
    }
}

/**
 * The notice area (C-19.4): what is being done, then the notices, oldest first (at most 3). Under the controls in
 * portrait; over the video in fullscreen ([onVideo]). Nothing else writes here, so a notice stays its whole time.
 */
@Composable
private fun Notices(state: ScreenUiState, actions: ScreenActions, modifier: Modifier = Modifier, onVideo: Boolean = false) {
    if (state.progress == null && state.notices.isEmpty()) return
    Column(modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(if (onVideo) 8.dp else 0.dp)) {
        state.progress?.let { Notice(it, null, onVideo) }
        state.notices.forEach { n ->
            key(n.id) { Notice(n.text, if (n.sticky) ({ actions.dismissNotice(n.id) }) else null, onVideo, n.action?.let { label -> label to { actions.noticeAction(n.id) } }) }
        }
    }
}

/** One notice: flat, the text, and Dismiss when it stays until dismissed. */
@Composable
private fun Notice(text: String, onDismiss: (() -> Unit)?, onVideo: Boolean, action: Pair<String, () -> Unit>? = null) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = if (onVideo) Modifier else Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(Modifier.padding(start = 12.dp, end = if (onDismiss == null && action == null) 12.dp else 0.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f, fill = !onVideo).padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
            action?.let { (label, run) -> TextButton(onClick = run, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSecondaryContainer)) { Text(label) } }
            if (onDismiss != null) TextButton(onClick = onDismiss, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSecondaryContainer)) { Text("Dismiss") }
        }
    }
}

/** The Viewers tab: [PeopleList] (PeopleUi.kt). */
@Composable
private fun ViewersTab(state: ScreenUiState, actions: ScreenActions) = PeopleList(state, actions)

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun PlaylistTab(state: ScreenUiState, actions: ScreenActions) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Adding (with playlist.add / playlist.add_external) as assist chips in one row that scrolls sideways.
        if (state.canAdd || state.canAddLink) item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.canAdd) {
                    AssistChip(onClick = actions.openFiles, label = { Text("Open files…") }, leadingIcon = { Icon(KinoIcons.file, null, Modifier.size(18.dp)) })
                    AssistChip(onClick = actions.addFolder, label = { Text("Add folder…") }, leadingIcon = { Icon(KinoIcons.folder, null, Modifier.size(18.dp)) })
                }
                if (state.canAddLink) {
                    AssistChip(onClick = actions.addLink, label = { Text("Add a link…") }, leadingIcon = { Icon(KinoIcons.link, null, Modifier.size(18.dp)) })
                }
            }
        }
        // Your copies (the web's row, for everyone): match the playlist to files here without adding anything (§5.3).
        if (state.playlist.any { it.isLocal }) item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Your copies:", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = actions.matchFiles, enabled = !state.matching) {
                    me.sriharan.kino.ui.BusyLabel("Match my files…", state.matching, me.sriharan.kino.ui.Busy.MATCHING)
                }
                TextButton(onClick = actions.matchFolder, enabled = !state.matching) { Text("Match a folder…") }
            }
        }
        if (state.playlist.isEmpty()) item { EmptyState("The playlist is empty.") }
        items(state.playlist, key = { it.id }) { item ->
            val current = item.id == state.item?.id
            Surface(
                onClick = { actions.playItem(item) },
                color = if (current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
            ) {
                Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = if (current) FontWeight.SemiBold else null)
                        val (detail, caution) = rowDetail(item, state.mapping[item.id], state.ownLinks[item.id])
                        Text(detail, style = MaterialTheme.typography.bodySmall,
                            color = if (caution) LocalKinoColors.current.warning else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (item.isLocal) {
                        TextButton(onClick = { actions.pickFor(item) }) { Text(if (item.id in state.mapping) "Change" else "Choose…") }
                    }
                    PlaylistItemMenuButton(state, item, actions)
                }
            }
        }
    }
}

/** The row's second line, as Windows writes it (wiki Reference-Playlist-and-Media §5.4); true when it is a caution. */
private fun rowDetail(item: Item, file: LocalFile?, ownLink: String? = null): Pair<String, Boolean> {
    val len = item.duration?.let { "${clock(it)} · " } ?: ""
    if (ownLink != null && !item.isLocal && !item.isYouTube) return (len + OwnLinks.row(ownLink)) to false
    if (!item.isLocal) return (len + if (item.isYouTube) "YouTube" else "link") to false
    if (file == null) return "${len}Pick your file" to true
    return when (MediaMatch.compare(item, file)) {
        MatchKind.MATCH -> "$len✓ your copy" to false
        MatchKind.LIKELY_MATCH -> "$len✓ same length, different name: ${file.name}" to false
        MatchKind.MISMATCH -> "$len⚠ length differs: yours ${file.duration?.let(::clock) ?: "unknown"} (${file.name})" to true
    }
}
