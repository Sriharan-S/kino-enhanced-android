@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package me.sriharan.kino.ui.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.union
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.sriharan.kino.core.ScreenSession
import me.sriharan.kino.core.people.People
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.core.protocol.Role
import me.sriharan.kino.ui.KinoIcons

// ---- A full-screen page (Material's full-screen dialog, for phones) ----------------------------------

/** A page (Screen settings, Roles, Overrides): full screen on a phone held upright, a wide side sheet otherwise (§5). */
@Composable
fun PeoplePage(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    me.sriharan.kino.ui.design.KinoSheet(me.sriharan.kino.ui.design.SheetKind.Page, onDismiss) { content() }
}

/** The page: a top line with close (or back), the title and an action, then the scrolling form. */
@Composable
fun PageScaffold(
    title: String,
    onClose: () -> Unit,
    closeIcon: ImageVector = KinoIcons.close,
    closeLabel: String = "Done",
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color.Transparent) {
        Column(Modifier.windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.safeDrawing.union(androidx.compose.foundation.layout.WindowInsets.ime))) {
            Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(closeIcon, closeLabel) }
                Spacer(Modifier.width(4.dp))
                Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 1)
                action?.invoke()
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
        }
    }
}

@Composable
fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun GroupHeading(text: String) {
    Text(text, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

// ---- Roles (§8) -------------------------------------------------------------------------------------

/** Which role the page is editing: [id] null is a new role. */
data class RoleEdit(val id: String?)

@Composable
fun RolesDialog(state: ScreenUiState, p: PeopleActions, onClose: () -> Unit) {
    var editing by remember { mutableStateOf<RoleEdit?>(null) }
    PeoplePage(onDismiss = { if (editing != null) editing = null else onClose() }) {
        RolesContent(state, p, onClose, editing) { editing = it }
    }
}

/** The roles list, or the editor when [editing] is set. */
@Composable
fun RolesContent(state: ScreenUiState, p: PeopleActions, onClose: () -> Unit, editing: RoleEdit?, onEdit: (RoleEdit?) -> Unit) {
    if (editing != null) {
        val role = editing.id?.let { id -> state.roles.firstOrNull { it.id == id } }
        if (editing.id != null && role == null) {
            LaunchedEffect(editing) { onEdit(null) } // deleted meanwhile
            return
        }
        RoleEditor(state, role, p, onDone = { onEdit(null) })
        return
    }
    var deleting by remember { mutableStateOf<Role?>(null) }
    val me = state.self
    val canManage = state.can(Permissions.ROLES_MANAGE)
    val full = state.roles.count { !it.builtin } >= People.MAX_CUSTOM_ROLES
    PageScaffold("Roles", onClose) {
        Hint(
            if (canManage) "Higher roles rank above lower ones. You can edit roles below your own rank."
            else "Only people with the “Create and edit roles” permission can change roles.",
        )
        ErrorLine(state.actionError)
        for (r in state.roles.sortedByDescending { it.position }) {
            val access = People.access(me, r, state.roles)
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ColourDot(roleColour(r.colour), 10)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(r.name, style = MaterialTheme.typography.titleSmall)
                            if (!access.editable && canManage) {
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    KinoIcons.lock,
                                    if (r.id == Permissions.COHOST_ROLE) "The Co-host role is fixed" else "Ranks at or above you",
                                    Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Text(People.roleDetail(r), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { onEdit(RoleEdit(r.id)) }) { Text(if (access.editable) "Edit" else "View") }
                    if (access.deletable) IconButton(onClick = { deleting = r }) { Icon(KinoIcons.close, "Delete ${r.name}") }
                }
            }
        }
        if (canManage) {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = { onEdit(RoleEdit(null)) }, enabled = !full) {
                    Icon(KinoIcons.add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("New role")
                }
                if (full) {
                    Spacer(Modifier.width(12.dp))
                    Hint("At most ${People.MAX_CUSTOM_ROLES} roles.")
                }
            }
        }
    }
    deleting?.let { r ->
        ConfirmDialog(
            title = "Delete role", text = "Delete the role “${r.name}”? It is removed from everyone who has it.", confirm = "Delete",
            onConfirm = { p.deleteRole(r.id); deleting = null }, onDismiss = { deleting = null },
        )
    }
}

/** The editor hint (Windows' texts, §8.2), checked in its order. */
private fun editorHint(role: Role?, editable: Boolean, canManage: Boolean, myRank: Int): String = when {
    role?.id == Permissions.COHOST_ROLE ->
        "Co-hosts have every permission and take over, in priority order, while the host is away. The host picks co-hosts from the viewers list."
    role?.id == Permissions.VIEWER_ROLE ->
        "Everyone in the screen has this role." + if (editable) "" else " Only viewers who can manage roles can change it."
    !canManage -> "You can see roles, but not change them."
    !editable -> "You can only edit roles ranked below your own (your rank is $myRank)."
    else -> "Viewers with this role get these permissions. You can't grant permissions you don't have."
}

/** Create, edit or view one role: name, colour and rank (custom roles), then its permissions by group. */
@Composable
private fun RoleEditor(state: ScreenUiState, role: Role?, p: PeopleActions, onDone: () -> Unit) {
    val me = state.self
    val myRank = me?.let { Permissions.rankOf(it, state.roles) } ?: 0
    val maxRank = People.maxRank(myRank)
    val access = role?.let { People.access(me, it, state.roles) } ?: People.Access(editable = true, detailsEditable = true, deletable = false)
    var name by remember(role?.id) { mutableStateOf(role?.name ?: "New role") }
    var colour by remember(role?.id) { mutableStateOf(role?.colour) }
    var position by remember(role?.id) { mutableStateOf((role?.position ?: People.defaultPosition(myRank, state.roles)).toString()) }
    var perms by remember(role?.id) { mutableStateOf(role?.permissions?.toSet() ?: emptySet()) }
    val had = role?.permissions?.toSet() ?: emptySet()
    val mine = me?.permissions?.toSet() ?: emptySet()

    val readOnly = !access.editable
    val nameOk = name.trim().length in 1..32
    val rank = position.trim().toIntOrNull()
    val rankOk = !access.detailsEditable || (rank != null && rank in People.CUSTOM_MIN..maxRank)
    val canSave = !readOnly && (!access.detailsEditable || nameOk) && rankOk
    val save = {
        val ordered = People.ordered(perms)
        when {
            role == null -> p.createRole(name.trim(), colour, ordered, rank ?: 1)
            !access.detailsEditable -> p.updateRole(role.id, ordered, null)
            else -> p.updateRole(role.id, ordered, ScreenSession.RoleDetails(name.trim(), colour, rank ?: 1))
        }
        onDone()
    }
    val title = when {
        role == null -> "New role"
        readOnly -> role.name
        else -> "Edit ${role.name}"
    }
    PageScaffold(
        title, onDone, closeIcon = KinoIcons.arrowBack, closeLabel = if (readOnly) "Back" else "Cancel",
        action = if (readOnly) null else ({ TextButton(onClick = save, enabled = canSave) { Text(if (role == null) "Create" else "Save") } }),
    ) {
        Hint(editorHint(role, access.editable, state.can(Permissions.ROLES_MANAGE), myRank))
        ErrorLine(state.actionError)
        if (access.detailsEditable) {
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(32) }, label = { Text("Name") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (!nameOk) ErrorLine("A role needs a name (1 to 32 characters).")
            Text("Colour", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelLarge)
            ColourChoice(colour) { colour = it }
            OutlinedTextField(
                value = position, onValueChange = { position = it.filter(Char::isDigit).take(3) },
                label = { Text("Rank (1 to $maxRank; higher ranks above lower)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
            )
            if (!rankOk) ErrorLine("The rank must be 1 to $maxRank.")
        }
        Text("Permissions", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelLarge)
        for (g in People.GROUPS) {
            GroupHeading(g)
            for (e in Permissions.catalogue.filter { it.group == g }) {
                val on = e.key in perms
                // You can't grant what you don't have; one the role already had may be kept or put back (as Windows).
                val enabled = !readOnly && (e.key in mine || e.key in had)
                CheckRow(
                    e.label, on, enabled,
                    note = if (!readOnly && !enabled) "You don't have this permission, so you can't grant it." else null,
                ) { perms = if (it) perms + e.key else perms - e.key }
            }
        }
    }
}

@Composable
fun CheckRow(label: String, checked: Boolean, enabled: Boolean, note: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = checked, enabled = enabled, role = SemanticsRole.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** None and Windows' presets; a colour set elsewhere (another client's palette) stays as its own choice. */
@Composable
private fun ColourChoice(selected: String?, onPick: (String?) -> Unit) {
    val choices = buildList {
        add("None" to null)
        if (selected != null && People.COLOUR_PRESETS.none { it.second == selected }) add("Current colour" to selected)
        addAll(People.COLOUR_PRESETS.drop(1))
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((label, hex) in choices) {
            val on = hex == selected
            val ring = if (on) BorderStroke(3.dp, MaterialTheme.colorScheme.onSurface) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(roleColour(hex) ?: MaterialTheme.colorScheme.surfaceContainerHighest)
                    .border(ring, CircleShape)
                    .selectable(on, role = SemanticsRole.RadioButton) { onPick(hex) }
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    on && hex != null -> Icon(KinoIcons.check, null, Modifier.size(20.dp), tint = Color.White)
                    hex == null -> Icon(KinoIcons.close, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ---- Per-viewer overrides (§8.4) ------------------------------------------------------------------------

@Composable
fun OverridesDialog(state: ScreenUiState, viewerId: String, p: PeopleActions, onClose: () -> Unit) {
    PeoplePage(onDismiss = onClose) { OverridesContent(state, viewerId, p, onClose) }
}

/** Each permission Inherit (showing what their roles give), Allow or Deny; Save replaces both lists. */
@Composable
fun OverridesContent(state: ScreenUiState, viewerId: String, p: PeopleActions, onClose: () -> Unit) {
    val target = state.viewers.firstOrNull { it.id == viewerId }
    var choices by remember(viewerId) {
        mutableStateOf(target?.let { t -> Permissions.catalogue.associate { it.key to People.initialChoice(t, it.key) } } ?: emptyMap())
    }
    if (target == null) {
        PageScaffold("Permissions", onClose, closeLabel = "Close") { Hint("That viewer has left.") }
        return
    }
    val mine = state.self?.permissions?.toSet() ?: emptySet()
    PageScaffold(
        "Permissions for ${target.name}", onClose, closeLabel = "Cancel",
        action = {
            TextButton(onClick = {
                val keys = Permissions.catalogue.map { it.key }
                p.setOverrides(
                    target.id,
                    People.keepUnknown(keys.filter { choices[it] == People.Choice.Allow }, target.allow),
                    People.keepUnknown(keys.filter { choices[it] == People.Choice.Deny }, target.deny),
                )
                onClose()
            }) { Text("Save") }
        },
    ) {
        Hint("Deny beats Allow, and Allow beats roles. Inherit uses their roles.")
        ErrorLine(state.actionError)
        for (g in People.GROUPS) {
            GroupHeading(g)
            for (e in Permissions.catalogue.filter { it.group == g }) {
                val choice = choices[e.key] ?: People.Choice.Inherit
                val canAllow = e.key in mine || e.key in target.allow
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(e.label, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Inherit (${if (People.fromRoles(target, state.roles, e.key)) "allowed" else "not allowed"})" +
                            if (canAllow) "" else " · Allow: you don't have it",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        val options = People.Choice.entries
                        options.forEachIndexed { i, c ->
                            SegmentedButton(
                                selected = choice == c,
                                onClick = { choices = choices + (e.key to c) },
                                enabled = c != People.Choice.Allow || canAllow,
                                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                                label = { Text(c.name) },
                            )
                        }
                    }
                }
            }
        }
    }
}
