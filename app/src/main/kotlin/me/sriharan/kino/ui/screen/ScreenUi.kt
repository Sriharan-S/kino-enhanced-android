package me.sriharan.kino.ui.screen

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.sriharan.kino.core.media.LocalFile
import me.sriharan.kino.core.media.MatchKind
import me.sriharan.kino.core.media.MediaMatch
import me.sriharan.kino.core.protocol.ChatMessage
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.protocol.ViewerInfo
import me.sriharan.kino.core.sync.SyncZone
import me.sriharan.kino.ui.KinoIcons
import me.sriharan.kino.ui.theme.LocalKinoColors
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Everything the screen shows, as plain values (so it can be rendered with sample data). */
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
    val notice: String?,
    /** Landscape, or the fullscreen button: the video fills the display and the controls fade (§11). */
    val fullscreen: Boolean = false,
    val isPrivate: Boolean = false,
    /** Subtitles, audio track, picture and sound, and the sync details (MediaUi.kt). */
    val media: MediaUiState = MediaUiState(),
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
    val dismissNotice: () -> Unit,
    val toggleFullscreen: () -> Unit = {},
    val invite: () -> Unit = {},
    val media: MediaActions = MediaActions(),
)

/** hh:mm:ss, as every Kino client shows times (C-12.12). */
fun clock(seconds: Double?): String {
    if (seconds == null || !seconds.isFinite()) return "--:--:--"
    val t = seconds.toLong().coerceAtLeast(0)
    return "%02d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60)
}

/** The screen in portrait: video on top, its controls, then the Viewers, Playlist and Chat tabs (C-23.6.3). */
@Composable
fun ScreenUi(
    state: ScreenUiState,
    actions: ScreenActions,
    initialTab: Int = 1,
    initialSheet: MediaSheet? = null,
    video: @Composable () -> Unit,
) {
    var sheet by rememberSaveable { mutableStateOf(initialSheet) }
    MediaSheetHost(sheet, { sheet = null }, state.media, actions.media)
    if (state.fullscreen) return FullscreenUi(state, actions, sheet != null, { sheet = it }, video)
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.statusBarsPadding().imePadding()) {
            TopLine(state, actions)
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                video()
                SyncDetails(state.media, state.zone, state.pingMs, Modifier.padding(8.dp))
                VideoMessage(state, actions)
            }
            Controls(state, actions) { sheet = it }
            state.notice?.let { Notice(it, actions.dismissNotice) }
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(tab == 0, { tab = 0 }, text = { Text("Viewers ${state.viewers.size}") })
                Tab(tab == 1, { tab = 1 }, text = { Text("Playlist ${state.playlist.size}") })
                Tab(tab == 2, { tab = 2 }, text = { Text("Chat") })
            }
            Box(Modifier.weight(1f)) {
                when (tab) {
                    0 -> ViewersTab(state, actions)
                    1 -> PlaylistTab(state, actions)
                    else -> ChatTab(state, actions)
                }
            }
        }
    }
}

/** How long the fullscreen controls stay after the last tap while playing (Windows and the web: 3000 ms). */
const val HIDE_CONTROLS_MS = 3000L

/**
 * Fullscreen (landscape): the video fills the display; the top line and the controls lie over it on a flat 60% black
 * scrim (no gradient) and fade 3 s after the last tap while playing. A tap only brings them back (as on the web); the
 * screen pausing brings them back and keeps them (wiki Reference-Player-Layout §11).
 */
@Composable
private fun FullscreenUi(
    state: ScreenUiState,
    actions: ScreenActions,
    sheetOpen: Boolean,
    openSheet: (MediaSheet) -> Unit,
    video: @Composable () -> Unit,
) {
    var shown by remember { mutableStateOf(true) }
    var lastInput by remember { mutableLongStateOf(0L) }
    LaunchedEffect(state.playing, lastInput, shown, sheetOpen) {
        if (!state.playing || sheetOpen) { // the bars don't fade while a sheet is open (as the web's pop-ups)
            shown = true
        } else if (shown) {
            delay(HIDE_CONTROLS_MS)
            shown = false
        }
    }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(if (shown) 100 else 200), label = "controls")
    Box(
        Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
            detectTapGestures { shown = true; lastInput = System.nanoTime() }
        },
    ) {
        video()
        // Under the top bar while it shows (Windows: y 16 + the bar's height).
        SyncDetails(state.media, state.zone, state.pingMs, Modifier.padding(start = 16.dp, top = if (shown) 72.dp else 16.dp))
        VideoMessage(state, actions)
        if (alpha > 0f) {
            Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().alpha(alpha).background(Scrim)) {
                CompositionLocalProvider(LocalContentColor provides Color.White) { TopLine(state, actions) }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().alpha(alpha).background(Scrim).padding(bottom = 8.dp)) {
                CompositionLocalProvider(LocalContentColor provides Color.White) { Controls(state, actions, onScrim = true, openSheet = openSheet) }
            }
        }
    }
}

/** The fullscreen bars' flat scrim: black at 60%, as on Windows and the web. */
private val Scrim = Color(0x99000000)

@Composable
private fun TopLine(state: ScreenUiState, actions: ScreenActions) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = actions.leave) { Icon(KinoIcons.leave, "Leave") }
        Column(Modifier.weight(1f)) {
            Text(state.item?.name ?: state.screenName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val line = if (state.reconnecting) "Reconnecting… (playback continues)" else "${state.screenName} · ${state.theatreName}"
            Text(
                line,
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    state.reconnecting -> LocalKinoColors.current.warning
                    state.fullscreen -> Color(0xFFE6E1E9)
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // The room pill: viewers and ping, as on Windows and the web.
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = CircleShape) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(KinoIcons.viewers, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("${state.viewers.size}", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.size(8.dp).clip(CircleShape).background(bandColour(state.pingMs)))
                Spacer(Modifier.width(4.dp))
                Text(state.pingMs?.let { "${it.roundToInt()} ms" } ?: "– ms", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** Good ≤ 100 ms, fair ≤ 250 ms, poor above (wiki Reference-Lobby-and-Screens §3.4). */
@Composable
private fun bandColour(ms: Double?): Color {
    val k = LocalKinoColors.current
    return when {
        ms == null -> MaterialTheme.colorScheme.outline
        ms <= 100 -> k.latencyGood
        ms <= 250 -> k.latencyFair
        else -> k.latencyPoor
    }
}

/** What the video area says (wiki Reference-Playlist-and-Media §9.2). */
@Composable
private fun VideoMessage(state: ScreenUiState, actions: ScreenActions) {
    val item = state.item
    val (title, body, button) = when {
        item == null && state.canAdd -> Triple("Pick something to watch", "Open a video file from this phone. Everyone plays their own copy.", "Open files…" to actions.openFiles)
        item == null -> Triple("Waiting for the host", "Nothing is playing yet.", null)
        state.error != null -> Triple("Can't play here", state.error, if (item.isLocal) "Choose another copy…" to { actions.pickFor(item) } else null)
        item.isYouTube -> Triple("YouTube isn't on Android yet", "This item plays on Windows and on the web for now.", null)
        item.isLocal && item.id !in state.mapping ->
            Triple("Choose your copy", "${item.name}${item.duration?.let { " · ${clock(it)}" } ?: ""}\nKino never sends video. Pick your own copy of this file.", "Choose file…" to { actions.pickFor(item) })
        state.zone == SyncZone.Waiting -> Triple(null, "Your copy has ended. Waiting for the others…", null)
        state.zone == SyncZone.NoFile -> Triple(null, "Loading “${item.name}”…", null)
        else -> return
    }
    Column(
        Modifier.fillMaxSize().background(Color(0xB8050610)).padding(20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        title?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = Color.White, textAlign = TextAlign.Center) }
        Text(body, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFE6E1E9), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        button?.let { (label, onClick) -> Button(onClick = onClick, modifier = Modifier.padding(top = 12.dp)) { Text(label) } }
    }
}

@Composable
private fun Controls(state: ScreenUiState, actions: ScreenActions, onScrim: Boolean = false, openSheet: (MediaSheet) -> Unit) {
    val duration = state.duration ?: state.item?.duration
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(state.position) { if (!dragging) dragValue = (state.position ?: 0.0).toFloat() }
    Column(Modifier.padding(horizontal = 16.dp)) {
        Slider(
            value = dragValue.coerceIn(0f, (duration ?: 1.0).toFloat().coerceAtLeast(1f)),
            onValueChange = { dragging = true; dragValue = it },
            onValueChangeFinished = { dragging = false; actions.seekTo(dragValue.toDouble()) },
            valueRange = 0f..(duration ?: 1.0).toFloat().coerceAtLeast(1f),
            enabled = state.canSeek && duration != null,
            // The played part in primary, the rest quiet (as the web's seek bar), not Material's orchid default.
            colors = SliderDefaults.colors(
                inactiveTrackColor = if (onScrim) Color.White.copy(alpha = 0.3f) else MaterialTheme.colorScheme.surfaceContainerHighest,
                disabledInactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
            modifier = Modifier.semantics { contentDescription = "Position" },
        )
        Row(Modifier.padding(horizontal = 4.dp)) {
            Text(clock(if (dragging) dragValue.toDouble() else state.position), style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.weight(1f))
            Text(clock(duration), style = MaterialTheme.typography.labelMedium)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            SubtitlesButton(state.media, openSheet)
            AudioTrackButton(state.media, openSheet)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { actions.seekBy(-10.0) }, enabled = state.canSeek) { Icon(KinoIcons.back10, "Back 10 seconds") }
            FilledIconButton(
                onClick = actions.togglePlay,
                enabled = state.canToggle && state.item != null,
                shape = if (state.playing) CircleShape else RoundedCornerShape(16.dp),
                modifier = Modifier.size(56.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) { Icon(if (state.playing) KinoIcons.pause else KinoIcons.play, if (state.playing) "Pause" else "Play", Modifier.size(28.dp)) }
            IconButton(onClick = { actions.seekBy(10.0) }, enabled = state.canSeek) { Icon(KinoIcons.forward10, "Forward 10 seconds") }
            Spacer(Modifier.weight(1f))
            PictureSoundButton(state.media, openSheet)
            IconButton(onClick = actions.toggleFullscreen) {
                Icon(
                    if (state.fullscreen) KinoIcons.exitFullScreen else KinoIcons.fullScreen,
                    if (state.fullscreen) "Exit fullscreen" else "Fullscreen",
                )
            }
        }
    }
}

@Composable
private fun Notice(text: String, onDismiss: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onDismiss) { Text("OK") }
        }
    }
}

@Composable
private fun ViewersTab(state: ScreenUiState, actions: ScreenActions) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            OutlinedButton(onClick = actions.invite) {
                Icon(KinoIcons.invite, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Invite…")
            }
        }
        items(state.viewers, key = { it.id }) { v ->
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(v.name, style = MaterialTheme.typography.titleSmall)
                        if (v.id == state.selfId) Tag("you")
                        when {
                            v.isHost -> Tag("host")
                            v.actingHost -> Tag("acting host")
                            v.coHost != null -> Tag("co-host #${v.coHost}")
                        }
                    }
                    val status = when {
                        !v.connected -> "away"
                        v.status == "sync" -> "in sync"
                        v.status == "nofile" -> "no file"
                        else -> v.status
                    }
                    Text(listOfNotNull(status, v.rtt?.let { "${it.roundToInt()} ms" }, v.device).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Tag(text: String) {
    Spacer(Modifier.width(8.dp))
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(6.dp)) {
        Text(text, Modifier.padding(horizontal = 6.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun PlaylistTab(state: ScreenUiState, actions: ScreenActions) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.canAdd) item {
            OutlinedButton(onClick = actions.openFiles) {
                Icon(KinoIcons.file, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Open files…")
            }
        }
        if (state.playlist.isEmpty()) item {
            Text("The playlist is empty.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(state.playlist, key = { it.id }) { item ->
            val current = item.id == state.item?.id
            Surface(
                onClick = { actions.playItem(item) },
                color = if (current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = if (current) FontWeight.SemiBold else null)
                        val (detail, caution) = rowDetail(item, state.mapping[item.id])
                        Text(detail, style = MaterialTheme.typography.bodySmall,
                            color = if (caution) LocalKinoColors.current.warning else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (item.isLocal) {
                        TextButton(onClick = { actions.pickFor(item) }) { Text(if (item.id in state.mapping) "Change" else "Choose…") }
                    }
                }
            }
        }
    }
}

/** The row's second line, as Windows writes it (wiki Reference-Playlist-and-Media §5.4); true when it is a caution. */
private fun rowDetail(item: Item, file: LocalFile?): Pair<String, Boolean> {
    val len = item.duration?.let { "${clock(it)} · " } ?: ""
    if (!item.isLocal) return (len + if (item.isYouTube) "YouTube" else "link") to false
    if (file == null) return "${len}Pick your file" to true
    return when (MediaMatch.compare(item, file)) {
        MatchKind.MATCH -> "$len✓ your copy" to false
        MatchKind.LIKELY_MATCH -> "$len✓ same length, different name: ${file.name}" to false
        MatchKind.MISMATCH -> "$len⚠ length differs: yours ${file.duration?.let(::clock) ?: "unknown"} (${file.name})" to true
    }
}

@Composable
private fun ChatTab(state: ScreenUiState, actions: ScreenActions) {
    var text by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    LaunchedEffect(state.chat.size) { if (state.chat.isNotEmpty()) list.animateScrollToItem(state.chat.size - 1) }
    Column {
        LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(state.chat, key = { it.id }) { m ->
                if (m.isSystem) {
                    Text(m.text ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Column {
                        Text(m.name ?: "", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Text(m.text ?: (if (m.gif != null) "GIF" else ""), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        if (state.canChat) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextField(
                    value = text,
                    onValueChange = { text = it.take(500) },
                    placeholder = { Text("Message") },
                    shape = CircleShape,
                    singleLine = true,
                    colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { if (text.isNotBlank()) { actions.sendChat(text.trim()); text = "" } }),
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { if (text.isNotBlank()) { actions.sendChat(text.trim()); text = "" } }, enabled = text.isNotBlank()) {
                    Icon(KinoIcons.send, "Send")
                }
            }
        }
    }
}
