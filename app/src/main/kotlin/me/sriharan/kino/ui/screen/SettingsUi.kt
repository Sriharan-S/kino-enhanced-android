package me.sriharan.kino.ui.screen

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.sriharan.kino.core.people.People
import me.sriharan.kino.core.DiagReport
import me.sriharan.kino.core.people.People.SettingsDraft
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.ui.KinoIcons

@Composable
fun SettingsDialog(state: ScreenUiState, p: PeopleActions, onClose: () -> Unit, saveDiagnostics: () -> Unit = {}, leave: () -> Unit = {}) {
    PeoplePage(onDismiss = onClose) { SettingsContent(state, p, onClose, saveDiagnostics, leave) }
}

/**
 * Screen settings (wiki Reference-Lobby-and-Screens §13.3, as the web): everyone sees them; changing them needs
 * `screen.settings`; the code and a new code need `screen.invite` (C-6.11); closing the screen being the host (not the
 * acting host).
 */
@Composable
fun SettingsContent(state: ScreenUiState, p: PeopleActions, onClose: () -> Unit, saveDiagnostics: () -> Unit = {}, leave: () -> Unit = {}) {
    val screen = state.screen ?: return PageScaffold("Screen settings", onClose) { Hint("Connecting…") }
    val canEdit = state.can(Permissions.SCREEN_SETTINGS)
    val canInvite = state.can(Permissions.SCREEN_INVITE)
    var draft by remember { mutableStateOf(SettingsDraft.of(screen)) }
    var dirty by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) } // text, is an error
    var confirmCode by remember { mutableStateOf(false) }
    LaunchedEffect(canInvite) { if (!canInvite) confirmCode = false }
    var confirmClose by remember { mutableStateOf(false) }

    // New settings arrived (ours after Save, or someone else's): follow them unless there are unsaved edits.
    LaunchedEffect(screen) { if (!dirty) draft = SettingsDraft.of(screen) }

    fun edit(d: SettingsDraft) {
        draft = d
        dirty = true
        message = null
    }

    val save = {
        when (val r = People.settingsChange(screen, draft)) {
            is People.SettingsResult.Invalid -> message = r.message to true
            is People.SettingsResult.Ok -> if (r.change.isEmpty) {
                message = "Nothing changed." to false
            } else {
                p.saveSettings(r.change)
                dirty = false
                draft = draft.copy(password = "")
                message = "Saved." to false
            }
        }
    }

    PageScaffold(
        "Screen settings", onClose, closeLabel = if (canEdit && dirty) "Cancel" else "Done",
        action = if (canEdit) ({ TextButton(onClick = save, enabled = dirty) { Text("Save") } }) else null,
    ) {
        if (!canEdit) Hint("Only the host or someone with permission can change these.")
        OutlinedTextField(
            value = draft.name, onValueChange = { edit(draft.copy(name = it.take(64))) }, label = { Text("Name") },
            singleLine = true, enabled = canEdit, modifier = Modifier.fillMaxWidth(),
        )
        SwitchRow("Private (needs a password)", draft.isPrivate, canEdit) { edit(draft.copy(isPrivate = it)) }
        if (draft.isPrivate) {
            OutlinedTextField(
                value = draft.password, onValueChange = { edit(draft.copy(password = it.take(128))) },
                label = { Text(if (screen.isPrivate) "New password (leave empty to keep the current one)" else "Password") },
                singleLine = true, enabled = canEdit, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
            )
            SwitchRow("Hide from the lobby (join by code or link only)", draft.hidden, canEdit) { edit(draft.copy(hidden = it)) }
        }
        OutlinedTextField(
            value = draft.maxViewers, onValueChange = { edit(draft.copy(maxViewers = it.filter(Char::isDigit).take(2))) },
            label = { Text("Max viewers (2 to 25; nobody already in is removed)") }, singleLine = true, enabled = canEdit,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
        )
        SwitchRow("Show everyone's device type", draft.showDevices, canEdit) { edit(draft.copy(showDevices = it)) }
        SwitchRow("Play the next item when one ends", draft.autoAdvance, canEdit) { edit(draft.copy(autoAdvance = it)) }
        // Only where the theatre has it (lobby.nowPlaying, C-4.8); sent only when it changed.
        draft.showNowPlaying?.let { on ->
            SwitchRow("Show what's playing in the lobby (public screens only)", on, canEdit) { edit(draft.copy(showNowPlaying = it)) }
        }
        // Only where the theatre has it (youtube.quality, docs §6.3); sent only when it changed.
        draft.youtubeQuality?.let { q -> YouTubeQualitySetting(q, canEdit) { edit(draft.copy(youtubeQuality = it)) } }
        Text("When someone is buffering", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
        RadioRow("Keep playing (they catch up)", !draft.waitForEveryone, canEdit) { edit(draft.copy(waitForEveryone = false)) }
        RadioRow("Wait for everyone", draft.waitForEveryone, canEdit) { edit(draft.copy(waitForEveryone = true)) }
        message?.let { (text, bad) ->
            if (bad) ErrorLine(text) else Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ErrorLine(state.actionError)

        // The code and New code only for screen.invite holders (C-6.11, protocol §4.5): nobody else is shown the code.
        if (canInvite) {
            GroupHeading("Screen code")
            Text(screen.code, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, letterSpacing = 4.sp)
            OutlinedButton(onClick = { confirmCode = true }) {
                Icon(KinoIcons.refresh, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("New code…")
            }
        }
        if (state.self?.isHost == true) {
            GroupHeading("Close the screen")
            // Leaving without closing it (Windows 0.6.1): asks first, saying who takes over or when it closes.
            OutlinedButton(onClick = leave, modifier = Modifier.semantics { contentDescription = "Leave without closing the screen" }) { Text(me.sriharan.kino.core.people.HostLeave.BUTTON) }
            val error = MaterialTheme.colorScheme.error
            OutlinedButton(
                onClick = { confirmClose = true },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = error),
                border = BorderStroke(1.dp, error),
            ) { Text("Close screen…") }
        }
        // Everyone can save one, for reporting a sync problem (§8.2, as Windows).
        GroupHeading("Diagnostics")
        Text(DiagReport.TEXT, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = saveDiagnostics) { Text("Save diagnostics…") }
    }
    // Losing screen.invite closes the confirmation too.
    if (confirmCode && canInvite) {
        ConfirmDialog(
            title = "New code", text = "Make a new code? The old code and links stop working.", confirm = "New code", cancel = "Keep",
            onConfirm = { if (state.can(Permissions.SCREEN_INVITE)) p.regenerateCode(); confirmCode = false }, onDismiss = { confirmCode = false },
        )
    }
    if (confirmClose) {
        ConfirmDialog(
            title = "Close screen", text = "Close the screen for everyone?", confirm = "Close it", cancel = "Keep it",
            onConfirm = { p.closeScreen(); confirmClose = false }, onDismiss = { confirmClose = false },
        )
    }
}

/**
 * The screen's YouTube quality (docs §15.6): the highest picture height for YouTube items on Kinos that play YouTube
 * themselves; Auto, 144p … 4320p (8K). Each viewer may choose otherwise in Picture.
 */
@Composable
private fun YouTubeQualitySetting(value: String, enabled: Boolean, change: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = me.sriharan.kino.core.media.YouTubeQuality.SETTINGS_CHOICES.firstOrNull { it.first == value }?.second ?: value
    Column(Modifier.padding(top = 8.dp)) {
        Text("YouTube quality", style = MaterialTheme.typography.labelLarge)
        androidx.compose.foundation.layout.Box {
            OutlinedButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Text(label, Modifier.weight(1f))
                Icon(KinoIcons.more, null)
            }
            androidx.compose.material3.DropdownMenu(open, { open = false }) {
                me.sriharan.kino.core.media.YouTubeQuality.SETTINGS_CHOICES.forEach { (v, l) ->
                    androidx.compose.material3.DropdownMenuItem(text = { Text(l) }, onClick = { open = false; change(v) })
                }
            }
        }
        Text(
            "The highest picture for YouTube videos in Kino's own player. Each viewer may choose otherwise.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f).padding(end = 16.dp), style = MaterialTheme.typography.bodyLarge)
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun RadioRow(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null, enabled = enabled)
        Spacer(Modifier.width(12.dp))
        Column { Text(label, style = MaterialTheme.typography.bodyLarge) }
    }
}
