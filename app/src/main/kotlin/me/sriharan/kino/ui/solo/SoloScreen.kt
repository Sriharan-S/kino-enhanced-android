package me.sriharan.kino.ui.solo

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import me.sriharan.kino.core.media.ShortcutAction
import me.sriharan.kino.core.media.Shortcuts
import me.sriharan.kino.core.media.Solo
import me.sriharan.kino.ui.screen.playerKeys
import me.sriharan.kino.core.media.LinkProbe
import me.sriharan.kino.ui.KinoIcons
import me.sriharan.kino.ui.screen.ScreenController
import me.sriharan.kino.ui.screen.VideoSurface
import me.sriharan.kino.ui.screen.clock

/** What the player alone shows (wiki Reference-Playlist-and-Media §15, Reference-Player-Layout "alone"). */
data class SoloUiState(
    val title: String,
    val position: Double?,
    val duration: Double?,
    val playing: Boolean,
    val error: String? = null,
    val resumedAt: Double? = null,
    val landscape: Boolean = false,
    /** A link's server is being asked for its name. */
    val checking: Boolean = false,
)

class SoloActions(
    val toggle: () -> Unit = {},
    val seekTo: (Double) -> Unit = {},
    val seekBy: (Double) -> Unit = {},
    val startOver: () -> Unit = {},
    val lobby: () -> Unit = {},
    val openAnother: () -> Unit = {},
    val volumeBy: (Double) -> Unit = {},
    val toggleMute: () -> Unit = {},
)

/** Collects the player into [SoloUiState]; Back shows the lobby (it pauses, as the web). */
@Composable
fun SoloRoute(controller: ScreenController, openAnother: () -> Unit) {
    val solo by controller.solo.collectAsStateWithLifecycle()
    val position by controller.player.positionFlow.collectAsStateWithLifecycle()
    val duration by controller.player.durationFlow.collectAsStateWithLifecycle()
    val paused by controller.player.pausedFlow.collectAsStateWithLifecycle()
    val error by controller.player.errorFlow.collectAsStateWithLifecycle()
    val s = solo ?: return
    val view = LocalView.current
    DisposableEffect(paused) {
        view.keepScreenOn = !paused
        onDispose { view.keepScreenOn = false }
    }
    BackHandler { controller.showLobbyFromSolo() }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    SoloScreen(
        SoloUiState(s.title, position, duration, !paused, error, s.resumedAt, landscape, s.checking),
        SoloActions(
            toggle = controller::soloToggle,
            seekTo = controller::soloSeekTo,
            seekBy = controller::soloSeekBy,
            startOver = controller::soloStartOver,
            lobby = controller::showLobbyFromSolo,
            openAnother = openAnother,
            volumeBy = { d -> controller.media.setVolume((controller.media.ui.value.volume + d).coerceAtLeast(0.0)) },
            toggleMute = controller.media::toggleMute,
        ),
    ) { VideoSurface(controller.player, Modifier) }
}

/** The video with a top bar (the title, Open a file, Lobby) and the seek row and buttons; no side panel. */
@Composable
fun SoloScreen(state: SoloUiState, actions: SoloActions, video: @Composable () -> Unit) {
    // Alone every shortcut acts on this player, no permission needed; N and P do nothing (§13).
    val keys = Modifier.playerKeys(fullscreen = false) { s, _ ->
        when (s.action) {
            ShortcutAction.TogglePlay -> actions.toggle()
            ShortcutAction.Seek -> actions.seekBy(s.seconds)
            ShortcutAction.Restart -> actions.seekTo(0.0)
            ShortcutAction.VolumeUp -> actions.volumeBy(Shortcuts.VOLUME_STEP)
            ShortcutAction.VolumeDown -> actions.volumeBy(-Shortcuts.VOLUME_STEP)
            ShortcutAction.ToggleMute -> actions.toggleMute()
            else -> Unit
        }
        true
    }
    Surface(Modifier.fillMaxSize().then(keys), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.statusBarsPadding().windowInsetsPadding(me.sriharan.kino.ui.screen.BottomInsets)) {
            Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = actions.lobby) { Icon(KinoIcons.leave, "Lobby") }
                Column(Modifier.weight(1f)) {
                    Text(state.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (state.checking) LinkProbe.CHECKING else "Playing alone", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = actions.openAnother) { Text("Open a file") }
            }
            val videoBox = if (state.landscape) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            // A tap on the video does nothing alone either (C-12.14, as Windows 0.5.0): the play button plays or pauses.
            Box(videoBox.background(Color.Black)) {
                video()
                state.error?.let { e ->
                    Column(
                        Modifier.fillMaxSize().background(Color(0xB8050610)).padding(20.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Can't play here", style = MaterialTheme.typography.titleMedium, color = Color.White, textAlign = TextAlign.Center)
                        Text(e, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFE6E1E9), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                        TextButton(onClick = actions.openAnother, modifier = Modifier.padding(top = 8.dp)) { Text("Open another file…") }
                    }
                }
            }
            SoloControls(state, actions)
            state.resumedAt?.let { at ->
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(Solo.resumedNotice(at), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = actions.startOver) { Text("Start over") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SoloControls(state: SoloUiState, actions: SoloActions) {
    val duration = state.duration
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableStateOf(0.0) }
    Column(Modifier.padding(horizontal = 12.dp)) {
        // The same slim seek row as in a screen: the times beside the bar.
        val label = MaterialTheme.typography.labelMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
        Row(Modifier.fillMaxWidth().height(me.sriharan.kino.ui.screen.SEEK_VISUAL_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
            Text(clock(if (dragging) dragValue else state.position), Modifier.padding(horizontal = 4.dp), style = label)
            me.sriharan.kino.ui.screen.SeekBar(
                value = (if (dragging) dragValue else state.position) ?: 0.0,
                max = duration ?: 1.0,
                enabled = duration != null,
                onDrag = { dragging = true; dragValue = it },
                onDone = { dragging = false; actions.seekTo(it) },
                played = MaterialTheme.colorScheme.primary,
                rest = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
            )
            Text(clock(duration), Modifier.padding(horizontal = 4.dp), style = label)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { actions.seekBy(-10.0) }) { Icon(KinoIcons.back10, "Back 10 seconds") }
            FilledIconButton(
                onClick = actions.toggle,
                shape = if (state.playing) CircleShape else RoundedCornerShape(16.dp),
                modifier = Modifier.padding(horizontal = 8.dp).size(56.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) { Icon(if (state.playing) KinoIcons.pause else KinoIcons.play, if (state.playing) "Pause" else "Play", Modifier.size(28.dp)) }
            IconButton(onClick = { actions.seekBy(10.0) }) { Icon(KinoIcons.forward10, "Forward 10 seconds") }
        }
    }
}
