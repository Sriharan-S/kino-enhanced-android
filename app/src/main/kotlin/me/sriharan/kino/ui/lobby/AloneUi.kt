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
)

class AloneActions(
    val openFile: () -> Unit = {},
    val playLink: (String) -> Unit = {},
    val backToVideo: () -> Unit = {},
    val close: () -> Unit = {},
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AloneRow(state: AloneUiState, actions: AloneActions) {
    var linkDialog by rememberSaveable { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(KinoIcons.movie, null, Modifier.padding(end = 12.dp).size(20.dp), tint = MaterialTheme.colorScheme.tertiary)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                val title = state.title
                if (title == null) {
                    Text("Watch alone:", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = actions.openFile) {
                        Icon(KinoIcons.file, null, Modifier.size(18.dp))
                        Text("Open a file", Modifier.padding(start = 8.dp))
                    }
                    OutlinedButton(onClick = { linkDialog = true }) {
                        Icon(KinoIcons.link, null, Modifier.size(18.dp))
                        Text("Play a link", Modifier.padding(start = 8.dp))
                    }
                } else {
                    Text("Playing alone:", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 240.dp),
                    )
                    FilledTonalButton(onClick = actions.backToVideo) { Text("Back to video") }
                    TextButton(onClick = actions.close) { Text("Close") }
                    if (state.isFile) {
                        Text("A screen you create now starts with it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (linkDialog) PlayLinkDialog(onPlay = { linkDialog = false; actions.playLink(it) }, onDismiss = { linkDialog = false })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayLinkDialog(onPlay: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    BasicAlertDialog(onDismissRequest = onDismiss) { PlayLinkCard(text, { text = it }, onPlay, onDismiss) }
}

/** The Play a link dialog's card (the web's): YouTube is refused, since it plays only in a screen. */
@Composable
fun PlayLinkCard(text: String, onText: (String) -> Unit, onPlay: (String) -> Unit, onDismiss: () -> Unit) {
    val (ok, error) = Solo.check(text)
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Play a link", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
            Text(
                "A direct link to a video or audio file (MP4, WebM…). It plays only here, streamed from the source.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = text,
                onValueChange = onText,
                placeholder = { Text("https://…") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (ok) onPlay(text) }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Link" },
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Button(onClick = { onPlay(text) }, enabled = ok) { Text("Play") }
            }
        }
    }
}
