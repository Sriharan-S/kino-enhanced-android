package me.sriharan.kino.ui.lobby

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.sriharan.kino.core.media.Solo
import me.sriharan.kino.ui.KinoIcons

/** The lobby's watch-alone row (wiki Reference-Lobby-and-Screens §5 item 5): nothing open, or what is. */
data class AloneUiState(
    /** What plays alone (the file name or the link), or null when nothing does. */
    val title: String? = null,
    val isFile: Boolean = false,
    /** Where it is: a screen created now starts there (docs §13.9). */
    val at: Double? = null,
)

class AloneActions(
    val openFile: () -> Unit = {},
    val playLink: (String) -> Unit = {},
    val backToVideo: () -> Unit = {},
    val close: () -> Unit = {},
    /** A YouTube link can't play alone on Android: Make it a screen starts a screen with it (docs §13.9). */
    val makeScreenWith: ((String) -> Unit)? = null,
)

/**
 * Watch alone, inside the lobby's Start card (wiki Reference-Android-Design §3): Open a file and Play a link; or what
 * plays alone, with Back to video and Close, and that a screen created now starts with it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AloneRow(state: AloneUiState, actions: AloneActions) {
    var linkDialog by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val title = state.title
        if (title == null) {
            Text("Watch alone", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = actions.openFile) {
                    Icon(KinoIcons.file, null, Modifier.size(18.dp))
                    Text("Open a file", Modifier.padding(start = 8.dp))
                }
                OutlinedButton(onClick = { linkDialog = true }) {
                    Icon(KinoIcons.link, null, Modifier.size(18.dp))
                    Text("Play a link", Modifier.padding(start = 8.dp))
                }
            }
        } else {
            Text("Playing alone", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(KinoIcons.movie, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.tertiary)
                Text(
                    title, Modifier.padding(start = 8.dp).weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = actions.backToVideo) { Text("Back to video") }
                TextButton(onClick = actions.close) { Text("Close") }
            }
            Text("A screen you create now starts with it.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (linkDialog) PlayLinkDialog(
        onPlay = { linkDialog = false; actions.playLink(it) }, onDismiss = { linkDialog = false },
        onMakeScreen = actions.makeScreenWith?.let { go -> { url: String -> linkDialog = false; go(url) } },
    )
}

@Composable
fun PlayLinkDialog(onPlay: (String) -> Unit, onDismiss: () -> Unit, onMakeScreen: ((String) -> Unit)? = null) {
    var text by rememberSaveable { mutableStateOf("") }
    me.sriharan.kino.ui.design.KinoSheet(me.sriharan.kino.ui.design.SheetKind.Form, onDismiss) { PlayLinkCard(text, { text = it }, onPlay, onDismiss, onMakeScreen) }
}

/**
 * Play a link (the web's form): a direct link plays here; YouTube can't play alone on Android, so it says so and offers
 * Make it a screen instead ([onMakeScreen], docs §13.9).
 */
@Composable
fun PlayLinkCard(text: String, onText: (String) -> Unit, onPlay: (String) -> Unit, onDismiss: () -> Unit, onMakeScreen: ((String) -> Unit)? = null) {
    val (ok, error) = Solo.check(text)
    val youTube = me.sriharan.kino.core.media.YouTube.videoId(text) != null
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        me.sriharan.kino.ui.design.SheetHeader("Play a link", "A direct link to a video or audio file (MP4, WebM…). It plays only here, streamed from the source.")
        OutlinedTextField(
            value = text,
            onValueChange = onText,
            placeholder = { Text("https://…") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { if (ok) onPlay(text) }),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).semantics { contentDescription = "Link" },
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(onClick = onDismiss) { Text("Cancel") }
            if (youTube && onMakeScreen != null) Button(onClick = { onMakeScreen(text.trim()) }) { Text("Make it a screen") }
            else Button(onClick = { onPlay(text) }, enabled = ok) { Text("Play") }
        }
    }
}
