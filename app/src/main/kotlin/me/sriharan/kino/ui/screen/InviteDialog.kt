package me.sriharan.kino.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.sriharan.kino.core.InviteLink

/** The message an invite shares, as Windows words it (wiki Reference-Lobby-and-Screens §13.1). */
fun inviteMessage(link: InviteLink, isPrivate: Boolean): String =
    if (isPrivate) "Join my screen on Kino: ${link.webLink} (code ${link.code}; ask me for the password)"
    else "Join my screen on Kino: ${link.webLink} (code ${link.code})"

/** Invite people: the code, the link, and Android's share sheet or the clipboard. */
@Composable
fun InviteDialog(link: InviteLink, isPrivate: Boolean, onShare: () -> Unit, onCopy: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Invite people") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Screen code", style = MaterialTheme.typography.labelLarge)
                Text(link.code, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, letterSpacing = 4.sp)
                Text("Invite link (opens the Kino app, or the browser)", style = MaterialTheme.typography.labelLarge)
                Text(link.webLink, style = MaterialTheme.typography.bodyMedium)
                if (isPrivate) Text("This screen is private: people also need its password.", style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = onShare) { Text("Share…") } },
        dismissButton = {
            TextButton(onClick = onCopy) { Text("Copy link") }
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}
