package me.sriharan.kino.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import me.sriharan.kino.core.media.LinkItems
import me.sriharan.kino.core.media.YouTube

/**
 * Add a link (wiki Reference-Playlist-and-Media §4.4, the web's dialog): a direct video link or a YouTube video.
 * **Add** puts it at the end; **Open now** plays it after the current item. With nothing playing, either plays it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddLinkDialog(canAdd: Boolean, onAdd: (text: String, openNow: Boolean) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    BasicAlertDialog(onDismissRequest = onDismiss) {
        AddLinkCard(text, { text = it }, canAdd, onAdd, onDismiss)
    }
}

/** The dialog's card: title, help, the link, and Cancel · Open now · Add. */
@Composable
fun AddLinkCard(text: String, onText: (String) -> Unit, canAdd: Boolean, onAdd: (String, Boolean) -> Unit, onDismiss: () -> Unit) {
    val youTube = YouTube.videoId(text) != null
    val valid = canAdd && LinkItems.isAddable(text)
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Add a link", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
            Text(
                "A direct video link (MP4, WebM…) or a YouTube video. Everyone streams it from the source.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = text,
                onValueChange = onText,
                placeholder = { Text("https://…") },
                singleLine = true,
                enabled = canAdd,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (valid) onAdd(text, false) }),
                modifier = Modifier.fillMaxWidth().testTag("addLinkText"),
            )
            if (!canAdd) {
                Text("You don't have permission to add links in this screen.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (youTube) {
                Text("It plays in YouTube's own player, so YouTube's rules apply (some owners don't allow other sites).", style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End)) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                TextButton(onClick = { onAdd(text, true) }, enabled = valid) { Text("Open now") }
                Button(onClick = { onAdd(text, false) }, enabled = valid, modifier = Modifier.testTag("addLinkAdd")) { Text("Add") }
            }
        }
    }
}
