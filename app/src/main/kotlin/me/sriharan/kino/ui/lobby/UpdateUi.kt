package me.sriharan.kino.ui.lobby

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import me.sriharan.kino.ui.KinoIcons
import me.sriharan.kino.ui.theme.LocalKinoColors
import me.sriharan.kino.update.UpdateController
import me.sriharan.kino.update.UpdateDialog
import me.sriharan.kino.update.UpdateNotice
import me.sriharan.kino.update.UpdateUiState
import kotlin.math.roundToInt

/** What the update card, footer and dialog ask for (UpdateController; openSettings opens Android's settings page). */
class UpdateActions(
    val check: () -> Unit = {},
    val offer: () -> Unit = {},
    val updateNow: () -> Unit = {},
    val skip: () -> Unit = {},
    val close: () -> Unit = {},
    val cancel: () -> Unit = {},
    val openSettings: () -> Unit = {},
    val dismissNotice: () -> Unit = {},
    /** "What's new": shows the notes in Kino and returns true, or false when they aren't known (the download page opens). */
    val whatsNew: () -> Boolean = { false },
)

/** The lobby's update card (Windows' update bar): available, updated, up to date, or couldn't check. */
@Composable
fun UpdateNoticeCard(notice: UpdateNotice, actions: UpdateActions) {
    val uri = LocalUriHandler.current
    val kino = LocalKinoColors.current
    val (icon, tint) = when (notice.kind) {
        UpdateNotice.Kind.INFO -> KinoIcons.info to MaterialTheme.colorScheme.primary
        UpdateNotice.Kind.SUCCESS -> KinoIcons.check to kino.success
        UpdateNotice.Kind.WARNING -> KinoIcons.wifiOff to kino.warning
        UpdateNotice.Kind.REQUIRED -> KinoIcons.refresh to kino.warning
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = tint)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(notice.title, style = MaterialTheme.typography.titleSmall)
                Text(notice.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            notice.action?.let { action ->
                TextButton(onClick = {
                    when (action) {
                        UpdateNotice.Action.Offer -> actions.offer()
                        UpdateNotice.Action.WhatsNew -> if (!actions.whatsNew()) uri.openUri(UpdateController.DOWNLOAD_PAGE)
                        is UpdateNotice.Action.Download -> uri.openUri(action.url)
                    }
                }) { Text(action.label) }
            }
            IconButton(onClick = actions.dismissNotice) { Icon(KinoIcons.close, "Dismiss") }
        }
    }
}

/** The lobby footer's version line and "Check for updates" ("Checking…" while it checks). */
@Composable
fun VersionFooter(updates: UpdateUiState, onCheck: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            updates.versionLine,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(4.dp))
        // A small spinner in the button while it checks (Windows 0.6.1).
        TextButton(onClick = onCheck, enabled = !updates.checking) {
            me.sriharan.kino.ui.BusyLabel("Check for updates", updates.checking, me.sriharan.kino.ui.Busy.CHECKING)
        }
    }
}

/** One dialog for the whole update: offer → (Android's permission) → downloading → installing, or → failed. */
@Composable
fun UpdateDialogUi(dialog: UpdateDialog, actions: UpdateActions) {
    val uri = LocalUriHandler.current
    when (dialog) {
        is UpdateDialog.Offer -> AlertDialog(
            onDismissRequest = actions.close,
            title = { Text("Kino ${dialog.version} is available") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("You have ${dialog.current}.")
                    if (dialog.notes.isNotEmpty()) {
                        Text("What's new", style = MaterialTheme.typography.titleSmall)
                        Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                            SelectionContainer { Text(dialog.notes, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                    dialog.cantUpdate?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            },
            confirmButton = {
                if (dialog.cantUpdate == null) {
                    TextButton(onClick = actions.updateNow) { Text("Update now") }
                } else {
                    TextButton(onClick = { uri.openUri(dialog.page); actions.close() }) { Text("Open download page") }
                }
            },
            dismissButton = {
                // AlertDialog's button row lays these out right to left: "Skip this version", "Later", then "Update now".
                TextButton(onClick = actions.close) { Text("Later") }
                if (!dialog.manual) TextButton(onClick = actions.skip) { Text("Skip this version") }
            },
        )

        is UpdateDialog.Permission -> AlertDialog(
            onDismissRequest = actions.close,
            title = { Text("Allow Kino to install updates") },
            text = {
                Text(
                    "Android asks before an app installs anything, its own updates too. In the settings that open, turn on " +
                        "“Allow from this source” for Kino, then come back: the update carries on by itself.",
                )
            },
            confirmButton = { TextButton(onClick = actions.openSettings) { Text("Open settings") } },
            dismissButton = { TextButton(onClick = actions.close) { Text("Cancel") } },
        )

        is UpdateDialog.Downloading -> AlertDialog(
            onDismissRequest = actions.cancel, // Back cancels, as Esc does on Windows; a tap outside doesn't
            properties = DialogProperties(dismissOnClickOutside = false),
            title = { Text("Updating to Kino ${dialog.version}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val f = dialog.fraction
                    Text(if (f == null) "Downloading…" else "Downloading… ${(f * 100).roundToInt()}%")
                    if (f == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton(onClick = actions.cancel) { Text("Cancel") } },
        )

        is UpdateDialog.Installing -> AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            title = { Text("Updating to Kino ${dialog.version}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Confirm the update when Android asks. Kino closes while it installs; open it again afterwards.")
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton(onClick = actions.close) { Text("Close") } },
        )

        is UpdateDialog.Failed -> AlertDialog(
            onDismissRequest = actions.close,
            title = { Text("Couldn't update Kino") },
            text = { Text(dialog.message + "\n\nYou can also download the new version from Kino's download page.") },
            confirmButton = { TextButton(onClick = { uri.openUri(dialog.page); actions.close() }) { Text("Open download page") } },
            dismissButton = { TextButton(onClick = actions.close) { Text("Close") } },
        )

        is UpdateDialog.Notes -> AlertDialog(
            onDismissRequest = actions.close,
            title = { Text("What's new in Kino ${dialog.version}") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    SelectionContainer { Text(dialog.notes, style = MaterialTheme.typography.bodyMedium) }
                }
            },
            confirmButton = { TextButton(onClick = actions.close) { Text("Close") } },
        )
    }
}
