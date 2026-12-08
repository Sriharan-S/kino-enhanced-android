package me.sriharan.kino.ui.lobby

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.sriharan.kino.core.identity.Profiles
import me.sriharan.kino.core.protocol.CreateScreenRequest
import me.sriharan.kino.data.LocalPrefs
import kotlin.math.roundToInt

/** The create dialog's answers (wiki Reference-Lobby-and-Screens §7.2). [theatreId] null is Automatic. */
data class CreateForm(
    val name: String,
    val private: Boolean,
    val password: String,
    val hidden: Boolean,
    val maxViewers: Int,
    val theatreId: String?,
) {
    /** Password and hidden only for private screens; max viewers 2 to 25. */
    fun request(): CreateScreenRequest = if (private) {
        CreateScreenRequest(name.trim(), "private", password, hidden, maxViewers.coerceIn(2, 25))
    } else {
        CreateScreenRequest(name.trim(), "public", maxViewers = maxViewers.coerceIn(2, 25))
    }
}

/**
 * The name dialog (the web's texts), and under it this phone's profile (C-3.9) with **Switch…** when [onProfiles] is
 * given.
 */
@Composable
fun NameDialog(current: String, onSave: (String) -> Unit, onDismiss: () -> Unit, profile: String = Profiles.DEFAULT, onProfiles: (() -> Unit)? = null) {
    var name by rememberSaveable { mutableStateOf(current) }
    val ok = name.trim().isNotEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Your name") },
        text = {
            Column {
                Text("Shown to others in the screen. Up to 32 characters.")
                Spacer(Modifier.size(12.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(LocalPrefs.MAX_NAME_LENGTH) },
                    placeholder = { Text("Name") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (ok) onSave(name) }),
                )
                if (onProfiles != null) {
                    HorizontalDivider(Modifier.padding(top = 20.dp, bottom = 8.dp))
                    ProfileRow(profile, onProfiles)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name) }, enabled = ok) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The name dialog's last row: `Profile`, the profile's name, **Switch…**. */
@Composable
fun ProfileRow(profile: String, onProfiles: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Profile", style = MaterialTheme.typography.labelLarge)
            Text(Profiles.label(profile), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onProfiles) { Text("Switch…") }
    }
}

/**
 * Profiles (C-3.9): each is a separate viewer on this phone, as Windows' `--profile` and the web's `?profile=`. Pick
 * one, or type a new name; **Switch** restarts Kino in it (Android runs one Kino at a time).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileDialog(current: String, profiles: List<String>, onSwitch: (String) -> Unit, onDismiss: () -> Unit) {
    BasicAlertDialog(onDismissRequest = onDismiss) { ProfileCard(current, profiles, onSwitch, onDismiss) }
}

/** The dialog's card (a card of its own, so it can be rendered in tests: a text field in a dialog window never idles). */
@Composable
fun ProfileCard(current: String, profiles: List<String>, onSwitch: (String) -> Unit, onDismiss: () -> Unit) {
    var picked by rememberSaveable { mutableStateOf(current) }
    var typed by rememberSaveable { mutableStateOf("") }
    val fresh = Profiles.clean(typed)
    val badName = typed.isNotBlank() && (fresh == null || fresh == Profiles.DEFAULT)
    val target = if (typed.isNotBlank()) fresh?.takeIf { it != Profiles.DEFAULT } else picked
    val canSwitch = target != null && target != current
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(24.dp).verticalScroll(rememberScrollState())) {
            Text("Profiles", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 16.dp))
            Text(
                "Each profile is a separate viewer on this phone, with its own name, screens and settings. Switching restarts Kino.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(8.dp))
            Column(Modifier.selectableGroup()) {
                profiles.forEach { p ->
                    val on = typed.isBlank() && picked == p
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = on, role = Role.RadioButton) { picked = p; typed = "" },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = on, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(Profiles.label(p) + if (p == current) " (in use)" else "", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 12.dp))
                    }
                }
            }
            Spacer(Modifier.size(8.dp))
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = it.take(Profiles.MAX_LENGTH) },
                label = { Text("New profile") },
                placeholder = { Text("e.g. 2") },
                singleLine = true,
                isError = badName,
                supportingText = { Text("Letters, digits, - and _ (up to ${Profiles.MAX_LENGTH}).") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (canSwitch) target?.let(onSwitch) }),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                TextButton(onClick = { target?.let(onSwitch) }, enabled = canSwitch) { Text("Switch") }
            }
        }
    }
}

@Composable
fun CreateDialog(state: LobbyUiState, onCreate: (CreateForm) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var private by rememberSaveable { mutableStateOf(false) }
    var password by rememberSaveable { mutableStateOf("") }
    var hidden by rememberSaveable { mutableStateOf(false) }
    var maxText by rememberSaveable { mutableStateOf("10") }
    var theatreId by rememberSaveable { mutableStateOf<String?>(null) }
    var theatreMenu by remember { mutableStateOf(false) }

    val theatres = state.theatres ?: emptyList()
    val allProbed = theatres.isNotEmpty() && state.probes.size == theatres.size
    val fastest = state.fastest
    val chosen = theatres.firstOrNull { it.id == theatreId }
    val waiting = chosen == null && fastest == null && !allProbed
    val automatic = "Automatic" + when {
        fastest != null -> " (${fastest.theatre.name}, ${fastest.rttMs?.roundToInt()} ms)"
        !allProbed -> " (checking theatres…)"
        else -> ""
    }
    val theatreLabel = chosen?.let { t -> t.name + (state.problem(t)?.let { " ($it)" } ?: state.probes[t.id]?.rttMs?.let { " (${it.roundToInt()} ms)" } ?: "") } ?: automatic
    val canCreate = name.trim().isNotEmpty() && (!private || password.isNotEmpty()) && !state.noneUsable &&
        (chosen == null || state.problem(chosen) == null) && (chosen != null || fastest != null || allProbed)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create a screen") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(64) }, label = { Text("Name") },
                    placeholder = { Text("Movie night") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                CheckRow("Private (needs a password)", private) { private = it }
                if (private) {
                    OutlinedTextField(
                        value = password, onValueChange = { password = it.take(128) }, label = { Text("Password") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
                    )
                    CheckRow("Hide from the lobby (join by code or link only)", hidden) { hidden = it }
                }
                OutlinedTextField(
                    value = maxText,
                    onValueChange = { t -> maxText = (t.filter(Char::isDigit).toIntOrNull() ?: 2).coerceIn(2, 25).toString() },
                    label = { Text("Max viewers") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                )
                Box {
                    OutlinedButton(onClick = { theatreMenu = true }, modifier = Modifier.fillMaxWidth()) { Text("Theatre: $theatreLabel") }
                    DropdownMenu(expanded = theatreMenu, onDismissRequest = { theatreMenu = false }) {
                        DropdownMenuItem(text = { Text(automatic) }, onClick = { theatreId = null; theatreMenu = false })
                        theatres.forEach { t ->
                            val problem = state.problem(t)
                            val tail = problem?.let { " ($it)" } ?: state.probes[t.id]?.rttMs?.let { " (${it.roundToInt()} ms)" } ?: ""
                            DropdownMenuItem(text = { Text(t.name + tail) }, enabled = problem == null, onClick = { theatreId = t.id; theatreMenu = false })
                        }
                    }
                }
                if (state.noneUsable) {
                    Text("No theatre is available right now; try again in a moment.", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(CreateForm(name, private, password, hidden, maxText.toIntOrNull() ?: 10, theatreId)) },
                enabled = canCreate,
            ) { Text(if (waiting) "Checking theatres…" else "Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun CheckRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun PasswordDialog(prompt: PasswordPrompt, onJoin: (String) -> Unit, onCancel: () -> Unit) {
    var password by remember(prompt.found.screen.screenId) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Join ${prompt.found.screen.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("This screen is private. Enter its password.")
                OutlinedTextField(
                    value = password, onValueChange = { password = it.take(128) }, placeholder = { Text("Password") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { if (password.isNotEmpty()) onJoin(password) }),
                    isError = prompt.error != null,
                    supportingText = prompt.error?.let { { Text(it) } },
                )
            }
        },
        confirmButton = { TextButton(onClick = { onJoin(password) }, enabled = password.isNotEmpty()) { Text("Join") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

/** "Looking for CODE…", "Joining <name>…", "Creating your screen…". Can't be dismissed; it goes when the work ends. */
@Composable
fun BusyDialog(text: String) {
    Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                Spacer(Modifier.width(16.dp))
                Text(text, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
