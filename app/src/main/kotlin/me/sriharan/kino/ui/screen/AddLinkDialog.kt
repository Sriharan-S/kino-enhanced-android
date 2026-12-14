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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import me.sriharan.kino.core.media.LinkItems
import me.sriharan.kino.core.media.OwnLinks
import me.sriharan.kino.ui.BusyLabel
import me.sriharan.kino.core.media.YouTube

/**
 * Add a link (wiki Reference-Playlist-and-Media §4.4, the web's dialog): a direct video link or a YouTube video.
 * **Add** puts it at the end; **Open now** plays it after the current item. With nothing playing, either plays it.
 * Since 0.5.0 (Windows 0.6.1) it stays open while the link is checked: the button pressed shows a small spinner and
 * "Checking…" ([busy]: true for Open now, false for Add), and a link that can't be added (a Drive file that isn't
 * public…) says why under the box ([error]) so it can be fixed. [ownFor]: the "Your own link" form of it (C-14.13),
 * with Use this link only.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddLinkDialog(
    canAdd: Boolean, onAdd: (text: String, openNow: Boolean) -> Unit, onDismiss: () -> Unit,
    busy: Boolean? = null, error: String? = null, ownFor: String? = null, initial: String = "",
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    BasicAlertDialog(onDismissRequest = { if (busy == null) onDismiss() }) {
        AddLinkCard(text, { text = it }, canAdd, onAdd, onDismiss, busy, error, ownFor)
    }
}

/** The dialog's card: title, help, the link, and Cancel · Open now · Add (or Cancel · Use this link). */
@Composable
fun AddLinkCard(
    text: String, onText: (String) -> Unit, canAdd: Boolean, onAdd: (String, Boolean) -> Unit, onDismiss: () -> Unit,
    busy: Boolean? = null, error: String? = null, ownFor: String? = null,
) {
    val youTube = YouTube.videoId(text) != null
    val valid = canAdd && LinkItems.isAddable(text) && busy == null
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(ownFor?.let(OwnLinks::title) ?: "Add a link", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
            Text(
                if (ownFor != null) "Another link to the same video (a mirror, your own copy). Only you play it; everyone stays on the same item, in step."
                else "A direct video link (MP4, WebM…) or a YouTube video. Everyone streams it from the source.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = text,
                onValueChange = onText,
                placeholder = { Text("https://…") },
                singleLine = true,
                enabled = canAdd && busy == null,
                isError = error != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (valid) onAdd(text, false) }),
                modifier = Modifier.fillMaxWidth().testTag("addLinkText"),
            )
            if (!canAdd) {
                Text("You don't have permission to add links in this screen.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (youTube && ownFor == null) {
                Text("It plays in YouTube's own player, so YouTube's rules apply (some owners don't allow other sites).", style = MaterialTheme.typography.bodySmall)
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End)) {
                TextButton(onClick = onDismiss, enabled = busy == null) { Text("Cancel") }
                if (ownFor == null) {
                    TextButton(onClick = { onAdd(text, true) }, enabled = valid) { BusyLabel("Open now", busy == true) }
                    Button(onClick = { onAdd(text, false) }, enabled = valid, modifier = Modifier.testTag("addLinkAdd")) { BusyLabel("Add", busy == false) }
                } else {
                    Button(onClick = { onAdd(text, false) }, enabled = valid, modifier = Modifier.testTag("addLinkAdd")) { BusyLabel(OwnLinks.BUTTON, busy != null) }
                }
            }
        }
    }
}
