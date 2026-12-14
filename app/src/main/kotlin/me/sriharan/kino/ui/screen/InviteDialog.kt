package me.sriharan.kino.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.sriharan.kino.core.InviteLink


/** The message an invite shares, as Windows words it (wiki Reference-Lobby-and-Screens §13.1). */
fun inviteMessage(link: InviteLink, isPrivate: Boolean): String =
    if (isPrivate) "Join my screen on Kino: ${link.webLink} (code ${link.code}; ask me for the password)"
    else "Join my screen on Kino: ${link.webLink} (code ${link.code})"

/**
 * Invite people (wiki Reference-Android-Design §5, a Form): the code big (28/36 mono, 0.14 em) with Copy code, the
 * link with Copy link, Share… (Android's share sheet), and for a private screen the password reminder.
 */
@Composable
fun InviteDialog(link: InviteLink, isPrivate: Boolean, onShare: () -> Unit, onCopy: () -> Unit, onDismiss: () -> Unit, onCopyCode: () -> Unit = onCopy) {
    me.sriharan.kino.ui.design.KinoSheet(me.sriharan.kino.ui.design.SheetKind.Form, onDismiss) {
        InviteContent(link, isPrivate, onShare, onCopy, onDismiss, onCopyCode)
    }
}

@Composable
fun InviteContent(link: InviteLink, isPrivate: Boolean, onShare: () -> Unit, onCopy: () -> Unit, onDismiss: () -> Unit, onCopyCode: () -> Unit = onCopy) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        me.sriharan.kino.ui.design.SheetHeader("Invite people", "Anyone with the code or the link can join.")
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Screen code", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        link.code, Modifier.semantics { contentDescription = "Screen code " + link.code.toList().joinToString(" ") },
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp, lineHeight = 36.sp),
                        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, letterSpacing = (28 * 0.14).sp,
                    )
                }
                FilledTonalButton(onClick = onCopyCode) { Text("Copy code") }
            }
        }
        Text("Invite link (opens the Kino app, or the browser)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(link.webLink, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
            TextButton(onClick = onCopy) { Text("Copy link") }
        }
        if (isPrivate) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(me.sriharan.kino.ui.KinoIcons.lock, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.tertiary)
                Spacer(Modifier.width(8.dp))
                Text("This screen is private: people also need its password.", style = MaterialTheme.typography.bodyMedium)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(onClick = onDismiss) { Text("Done") }
            Button(onClick = onShare) {
                Icon(me.sriharan.kino.ui.KinoIcons.share, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Share…")
            }
        }
    }
}
