package me.sriharan.kino.ui.lobby

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.sriharan.kino.core.identity.Profiles
import me.sriharan.kino.core.protocol.CreateScreenRequest
import me.sriharan.kino.data.LocalPrefs
import me.sriharan.kino.ui.Busy
import me.sriharan.kino.ui.BusyLabel
import me.sriharan.kino.ui.KinoIcons
import me.sriharan.kino.ui.design.CheckRow
import me.sriharan.kino.ui.design.KinoSheet
import me.sriharan.kino.ui.design.RadioRow
import me.sriharan.kino.ui.design.SheetHeader
import me.sriharan.kino.ui.design.SheetKind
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

/** A form's buttons at its end: Cancel and the main one (wiki Reference-Android-Design §5). */
@Composable
fun FormButtons(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically, content = content)
}

/**
 * Your name (the web's texts), and under it this phone's profile (C-3.9) with **Switch…** when [onProfiles] is given.
 * A Form: a bottom sheet over the keyboard on a phone held upright, a dialog otherwise.
 */
@Composable
fun NameDialog(current: String, onSave: (String) -> Unit, onDismiss: () -> Unit, profile: String = Profiles.DEFAULT, onProfiles: (() -> Unit)? = null) {
    KinoSheet(SheetKind.Form, onDismiss) { NameContent(current, onSave, onDismiss, profile, onProfiles) }
}

@Composable
fun NameContent(current: String, onSave: (String) -> Unit, onDismiss: () -> Unit, profile: String = Profiles.DEFAULT, onProfiles: (() -> Unit)? = null) {
    var name by rememberSaveable { mutableStateOf(current) }
    val ok = name.trim().isNotEmpty()
    Column {
        SheetHeader("Your name", "Shown to others in the screen. Up to 32 characters.")
        Spacer(Modifier.size(12.dp))
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(LocalPrefs.MAX_NAME_LENGTH) },
            label = { Text("Name") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (ok) onSave(name) }),
            modifier = Modifier.fillMaxWidth(),
        )
        if (onProfiles != null) {
            HorizontalDivider(Modifier.padding(top = 20.dp, bottom = 8.dp))
            ProfileRow(profile, onProfiles)
        }
        FormButtons {
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Button(onClick = { onSave(name) }, enabled = ok) { Text("Save") }
        }
    }
}

/** The name form's last row: `Profile`, the profile's name, **Switch…**. */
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
@Composable
fun ProfileDialog(current: String, profiles: List<String>, onSwitch: (String) -> Unit, onDismiss: () -> Unit) {
    KinoSheet(SheetKind.Form, onDismiss) { ProfileCard(current, profiles, onSwitch, onDismiss) }
}

/** The form's content (rendered on its own in tests: a text field in a dialog window never idles). */
@Composable
fun ProfileCard(current: String, profiles: List<String>, onSwitch: (String) -> Unit, onDismiss: () -> Unit) {
    var picked by rememberSaveable { mutableStateOf(current) }
    var typed by rememberSaveable { mutableStateOf("") }
    val fresh = Profiles.clean(typed)
    val badName = typed.isNotBlank() && (fresh == null || fresh == Profiles.DEFAULT)
    val target = if (typed.isNotBlank()) fresh?.takeIf { it != Profiles.DEFAULT } else picked
    val canSwitch = target != null && target != current
    Column {
        SheetHeader("Profiles", "Each profile is a separate viewer on this phone, with its own name, screens and settings. Switching restarts Kino.")
        Column(Modifier.selectableGroup().padding(top = 8.dp)) {
            profiles.forEach { p ->
                RadioRow(Profiles.label(p) + if (p == current) " (in use)" else "", typed.isBlank() && picked == p) { picked = p; typed = "" }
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
        FormButtons {
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Button(onClick = { target?.let(onSwitch) }, enabled = canSwitch) { Text("Switch") }
        }
    }
}

/**
 * What Make it a screen starts with (docs §13.9): the title and where it is, said above Create; null for a plain
 * Create a screen.
 */
data class StartsWith(val title: String, val at: Double?)

/**
 * Create a screen (wiki Reference-Lobby-and-Screens §7, Reference-Android-Design §5, C-23.7.2): the name first and
 * focused (the last screen's name and visibility to start from), Public or Private, the password and Hide from the
 * lobby only when private, max viewers 2–25, the theatre (unavailable ones can't be picked; Automatic names the
 * fastest). Create stays off, with the reason, until it can. From the player alone it is **Make it a screen**
 * ([startsWith]); [working] shows Creating… in its button and keeps the form open; [error] says why it failed.
 */
@Composable
fun CreateDialog(state: LobbyUiState, onCreate: (CreateForm) -> Unit, onDismiss: () -> Unit, startsWith: StartsWith? = null, error: String? = null) {
    val working = state.working == LobbyViewModel.CREATE
    KinoSheet(SheetKind.Form, onDismiss, dismissible = !working) {
        CreateContent(state, onCreate, onDismiss, startsWith, error)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateContent(state: LobbyUiState, onCreate: (CreateForm) -> Unit, onDismiss: () -> Unit, startsWith: StartsWith? = null, error: String? = null, focus: Boolean = true) {
    var name by rememberSaveable { mutableStateOf(state.lastScreenName) }
    var private by rememberSaveable { mutableStateOf(state.lastScreenPrivate) }
    var password by rememberSaveable { mutableStateOf("") }
    var hidden by rememberSaveable { mutableStateOf(false) }
    var max by rememberSaveable { mutableIntStateOf(10) }
    var theatreId by rememberSaveable { mutableStateOf<String?>(null) }
    var theatreMenu by remember { mutableStateOf(false) }
    val working = state.working == LobbyViewModel.CREATE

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
    val why = when {
        name.trim().isEmpty() -> "Give it a name."
        private && password.isEmpty() -> "A private screen needs a password."
        state.noneUsable -> "No theatre is available right now; try again in a moment."
        chosen != null && state.problem(chosen) != null -> "${chosen.name} is unavailable; pick another theatre."
        waiting -> "Checking theatres…"
        else -> null
    }
    val canCreate = why == null && !working
    val focuser = remember { FocusRequester() }
    if (focus) LaunchedEffect(Unit) { runCatching { focuser.requestFocus() } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SheetHeader(if (startsWith != null) "Make it a screen" else "Create a screen", "Invite people with a code or a link; everyone plays their own copy.")
        OutlinedTextField(
            value = name, onValueChange = { name = it.take(64) }, label = { Text("Name") },
            placeholder = { Text("Movie night") }, singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(focuser).testTag("createName"),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(!private, { private = false }, SegmentedButtonDefaults.itemShape(0, 2), icon = {}) { Text("Public") }
            SegmentedButton(private, { private = true }, SegmentedButtonDefaults.itemShape(1, 2), icon = { Icon(KinoIcons.lock, null, Modifier.size(18.dp)) }) { Text("Private") }
        }
        if (private) {
            OutlinedTextField(
                value = password, onValueChange = { password = it.take(128) }, label = { Text("Password") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
            )
            CheckRow("Hide from the lobby", hidden, supporting = "Join by code or link only") { hidden = it }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Max viewers", style = MaterialTheme.typography.bodyLarge)
                Text("2 to 25", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledTonalIconButton(onClick = { max = (max - 1).coerceAtLeast(2) }, enabled = max > 2) { Text("−", style = MaterialTheme.typography.titleLarge) }
            Text("$max", Modifier.width(40.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            FilledTonalIconButton(onClick = { max = (max + 1).coerceAtMost(25) }, enabled = max < 25) { Text("+", style = MaterialTheme.typography.titleLarge) }
        }
        ExposedDropdownMenuBox(expanded = theatreMenu, onExpandedChange = { theatreMenu = it }) {
            OutlinedTextField(
                value = theatreLabel, onValueChange = {}, readOnly = true, label = { Text("Theatre") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(theatreMenu) },
                modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            )
            ExposedDropdownMenu(expanded = theatreMenu, onDismissRequest = { theatreMenu = false }) {
                DropdownMenuItem(text = { Text(automatic) }, onClick = { theatreId = null; theatreMenu = false })
                theatres.forEach { t ->
                    val problem = state.problem(t)
                    val tail = problem?.let { " ($it)" } ?: state.probes[t.id]?.rttMs?.let { " (${it.roundToInt()} ms)" } ?: ""
                    DropdownMenuItem(text = { Text(t.name + tail) }, enabled = problem == null, onClick = { theatreId = t.id; theatreMenu = false })
                }
            }
        }
        startsWith?.let { s ->
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                Text(
                    "Starts with ${s.title}" + (s.at?.let { " at ${me.sriharan.kino.core.media.TimeText.clock(it)}" } ?: "") + ", playing on where it is.",
                    Modifier.padding(12.dp).fillMaxWidth(), style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        val shown = error ?: why?.takeIf { it != "Give it a name." || name.isNotEmpty() }
        shown?.let {
            Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium,
                color = if (error != null || state.noneUsable) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FormButtons {
            TextButton(onClick = onDismiss, enabled = !working) { Text("Cancel") }
            Button(
                onClick = { onCreate(CreateForm(name, private, password, hidden, max, theatreId)) },
                enabled = canCreate, modifier = Modifier.testTag("createButton"),
            ) { BusyLabel(if (waiting) "Checking theatres…" else "Create", working, Busy.CREATING) }
        }
    }
}

/** Joining a private screen (§9.2): the password, in place; a wrong one keeps the field and says so. */
@Composable
fun PasswordDialog(prompt: PasswordPrompt, onJoin: (String) -> Unit, onCancel: () -> Unit) {
    KinoSheet(SheetKind.Form, onCancel) {
        var password by remember(prompt.found.screen.screenId) { mutableStateOf("") }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SheetHeader("Join ${prompt.found.screen.name}", "This screen is private. Enter its password.")
            OutlinedTextField(
                value = password, onValueChange = { password = it.take(128) }, label = { Text("Password") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (password.isNotEmpty()) onJoin(password) }),
                isError = prompt.error != null,
                supportingText = prompt.error?.let { { Text(it) } },
                modifier = Modifier.fillMaxWidth(),
            )
            FormButtons {
                TextButton(onClick = onCancel) { Text("Cancel") }
                Button(onClick = { onJoin(password) }, enabled = password.isNotEmpty()) { Text("Join") }
            }
        }
    }
}

/** "Looking for CODE…", "Joining <name>…" (an invite opened from outside). Can't be dismissed; it goes when the work ends. */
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
