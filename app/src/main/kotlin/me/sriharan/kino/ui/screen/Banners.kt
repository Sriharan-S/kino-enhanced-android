@file:OptIn(ExperimentalMaterial3Api::class)

package me.sriharan.kino.ui.screen

import me.sriharan.kino.core.media.OwnLinks
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.sriharan.kino.core.people.People
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.ui.KinoIcons

/** How long a ready check's result stays (Windows and the web: 5 s). */
const val READY_RESULT_MS = 5000L

/**
 * The banners at the top of the video (wiki Reference-Chat-and-Notices §9-§10): "wait for everyone" with Resume
 * anyway, and the ready check with its answers and tally. Both show together, as on the web.
 */
@Composable
fun PeopleBanners(state: ScreenUiState, actions: ScreenActions, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 12.dp).widthIn(max = 480.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        state.hold?.takeIf { it.isNotEmpty() }?.let { names ->
            Banner {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(People.holdText(names), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (state.canToggle) TextButton(onClick = actions.people.releaseHold) { Text("Resume anyway") }
                }
            }
        }
        ReadyBanner(state, actions.people)
    }
}

@Composable
private fun Banner(content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) { content() }
    }
}

/** "<by> asks: ready?" with Ready / Not yet (changeable, yours marked), "n of m ready · s s"; then the result for 5 s. */
@Composable
private fun ReadyBanner(state: ScreenUiState, p: PeopleActions) {
    val r = state.ready
    // A check that finished before this view opened (as in the welcome) isn't announced again.
    var seen by remember { mutableStateOf(r?.takeIf { it.done }?.id) }
    var result by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(r?.id, r?.done) {
        if (r != null && r.done && seen != r.id) {
            seen = r.id
            result = People.readyResult(People.tally(r, state.viewers))
            delay(READY_RESULT_MS)
            result = null
        }
    }
    if (r != null && !r.done) {
        val t = People.tally(r, state.viewers)
        val mine = state.selfId?.let { r.answers[it] }
        Banner {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(r.by) }
                    append(" asks: ready?")
                },
                Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "${t.ready} of ${t.of} ready · ${People.secondsLeft(r, state.theatreNowMs)} s",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Answer("Ready", mine == true) { p.answerReady(r.id, true) }
                Answer("Not yet", mine == false) { p.answerReady(r.id, false) }
            }
        }
    } else {
        result?.let { Banner { Text(it, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium) } }
    }
}

/** Your current answer is filled with a check mark (as the web); the other is outlined. */
@Composable
private fun Answer(label: String, chosen: Boolean, onClick: () -> Unit) {
    if (chosen) {
        Button(onClick = onClick) {
            Icon(KinoIcons.check, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label)
        }
    } else {
        OutlinedButton(onClick = onClick) { Text(label) }
    }
}

// ---- The playlist row's menu ----------------------------------------------------------------------

private data class ItemAction(val label: String, val icon: ImageVector, val rotation: Float, val danger: Boolean, val run: () -> Unit)

/** Windows' item menu (wiki Reference-Playlist-and-Media), minus what the row already offers (choosing your file). */
private fun itemActions(state: ScreenUiState, item: Item, actions: ScreenActions): List<ItemAction> {
    val index = state.playlist.indexOfFirst { it.id == item.id }
    val p = actions.people
    return buildList {
        if (state.can(Permissions.PLAYBACK_SKIP) && item.id != state.item?.id) add(ItemAction("Play now", KinoIcons.play, 0f, false) { actions.playItem(item) })
        if (state.can(Permissions.PLAYLIST_REORDER)) {
            if (index > 0) add(ItemAction("Move up", KinoIcons.arrowBack, 90f, false) { p.moveItem(item.id, index - 1) })
            if (index >= 0 && index < state.playlist.size - 1) add(ItemAction("Move down", KinoIcons.arrowBack, -90f, false) { p.moveItem(item.id, index + 1) })
        }
        // Your own link for a link item (Windows 0.6.0, C-14.13): for everyone, only on this device.
        if (!item.isLocal && !item.isYouTube) {
            val own = item.id in state.ownLinks
            add(ItemAction(if (own) OwnLinks.USE_ANOTHER else OwnLinks.USE, KinoIcons.link, 0f, false) { actions.useOwnLink(item) })
            if (own) add(ItemAction(OwnLinks.USE_SHARED, KinoIcons.undock, 0f, false) { actions.useSharedLink(item) })
        }
        if (state.can(Permissions.PLAYLIST_REMOVE)) add(ItemAction("Remove from playlist", KinoIcons.close, 0f, true) { p.removeItem(item.id) })
    }
}

/** The row's ⋯ button, shown when you may do anything to the item. */
@Composable
fun PlaylistItemMenuButton(state: ScreenUiState, item: Item, actions: ScreenActions) {
    if (itemActions(state, item, actions).isEmpty()) return
    val overlays = LocalPeopleOverlays.current
    IconButton(onClick = { overlays.open = PeopleOverlay.PlaylistItem(item.id) }) { Icon(KinoIcons.more, "Actions for ${item.name}") }
}

@Composable
fun PlaylistItemSheet(state: ScreenUiState, item: Item, actions: ScreenActions, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        PlaylistItemContent(state, item, actions, onDismiss)
    }
}

@Composable
fun PlaylistItemContent(state: ScreenUiState, item: Item, actions: ScreenActions, onDismiss: () -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 12.dp)) {
        Text(item.name, Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        val list = itemActions(state, item, actions)
        if (list.isEmpty()) Text("No actions available", Modifier.padding(horizontal = 24.dp, vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        list.forEachIndexed { i, a ->
            if (a.danger && i > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SheetRow(a.label, a.icon, a.rotation, a.danger) { a.run(); onDismiss() }
        }
    }
}
