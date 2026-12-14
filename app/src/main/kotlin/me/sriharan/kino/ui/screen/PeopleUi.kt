@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package me.sriharan.kino.ui.screen

import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import me.sriharan.kino.ui.DeviceIcons
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.sriharan.kino.core.ScreenSession
import me.sriharan.kino.core.chat.ChatRules
import me.sriharan.kino.core.people.People
import me.sriharan.kino.core.people.People.Action
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.core.protocol.Role
import me.sriharan.kino.core.protocol.ViewerInfo
import me.sriharan.kino.ui.KinoIcons
import me.sriharan.kino.ui.lobby.NameDialog
import me.sriharan.kino.ui.theme.LocalKinoColors
import kotlin.math.roundToInt

/**
 * What the people, roles and settings pages may send (wiki Reference-People-and-Roles, Reference-Lobby-and-Screens
 * §13). Every one defaults to doing nothing, so screenshots and older callers need none of them.
 */
class PeopleActions(
    val mute: (viewer: String, muted: Boolean) -> Unit = { _, _ -> },
    val kick: (viewer: String) -> Unit = {},
    val ban: (viewer: String) -> Unit = {},
    val setCoHost: (viewer: String, coHost: Boolean) -> Unit = { _, _ -> },
    val moveCoHost: (viewer: String, delta: Int) -> Unit = { _, _ -> },
    val transferHost: (viewer: String) -> Unit = {},
    val assignRole: (viewer: String, role: String, assigned: Boolean) -> Unit = { _, _, _ -> },
    val setOverrides: (viewer: String, allow: List<String>, deny: List<String>) -> Unit = { _, _, _ -> },
    val createRole: (name: String, colour: String?, permissions: List<String>, position: Int) -> Unit = { _, _, _, _ -> },
    /** Details null: the Viewer role, whose permissions alone change. */
    val updateRole: (id: String, permissions: List<String>, details: ScreenSession.RoleDetails?) -> Unit = { _, _, _ -> },
    val deleteRole: (id: String) -> Unit = {},
    val saveSettings: (People.SettingsChange) -> Unit = {},
    val regenerateCode: () -> Unit = {},
    val closeScreen: () -> Unit = {},
    val startReadyCheck: () -> Unit = {},
    val answerReady: (id: Long, ready: Boolean) -> Unit = { _, _ -> },
    val releaseHold: () -> Unit = {},
    val removeItem: (id: String) -> Unit = {},
    val moveItem: (id: String, to: Int) -> Unit = { _, _ -> },
    val dismissError: () -> Unit = {},
)

/** This viewer's own entry (roles, co-host place and permissions change during a session). */
val ScreenUiState.self: ViewerInfo? get() = viewers.firstOrNull { it.id == selfId }

/** For showing or hiding controls; the theatre enforces permissions regardless. */
fun ScreenUiState.can(permission: String): Boolean = self?.can(permission) == true

/** The sheet or page open over the screen (one at a time). */
sealed interface PeopleOverlay {
    data object Settings : PeopleOverlay
    data object Roles : PeopleOverlay
    data class Viewer(val id: String, val away: Boolean = false) : PeopleOverlay
    data class Overrides(val id: String) : PeopleOverlay
    data class ConfirmBan(val id: String, val name: String) : PeopleOverlay
    data class ConfirmHost(val id: String, val name: String) : PeopleOverlay
    data class PlaylistItem(val id: String) : PeopleOverlay

    /** Change name… (C-3.2): the lobby's name dialog. */
    data object Rename : PeopleOverlay
}

@Stable
class PeopleOverlays {
    var open by mutableStateOf<PeopleOverlay?>(null)
}

val LocalPeopleOverlays = staticCompositionLocalOf { PeopleOverlays() }

/** Shows whichever people sheet, page or confirmation is open. */
@Composable
fun PeopleOverlayHost(state: ScreenUiState, actions: ScreenActions) {
    val overlays = LocalPeopleOverlays.current
    val close = { overlays.open = null }
    val p = actions.people
    when (val o = overlays.open) {
        null -> {}
        PeopleOverlay.Settings -> SettingsDialog(state, p, close, actions.saveDiagnostics, leave = { close(); actions.leave() })
        PeopleOverlay.Roles -> RolesDialog(state, p, close)
        is PeopleOverlay.Overrides -> OverridesDialog(state, o.id, p, close)
        is PeopleOverlay.Viewer -> {
            val target = state.viewers.firstOrNull { it.id == o.id }
                ?: People.awayCoHosts(state.viewers, state.coHosts).firstOrNull { it.id == o.id }?.let { awayViewer(it) }
            if (target == null) LaunchedEffect(o) { close() } // they left
            else ViewerActionsSheet(state, target, o.away, onDismiss = close, onQuiet = { q -> actions.chat.setQuiet(target.id, q) }) { a -> runAction(a, target, actions, overlays) }
        }
        is PeopleOverlay.ConfirmBan -> ConfirmDialog(
            title = "Ban", text = "Ban ${o.name} from this screen? They can't come back.", confirm = "Ban",
            onConfirm = { p.ban(o.id); close() }, onDismiss = close,
        )
        is PeopleOverlay.ConfirmHost -> ConfirmDialog(
            title = "Make host", text = "Make ${o.name} the host? You become co-host #1.", confirm = "Make host",
            onConfirm = { p.transferHost(o.id); close() }, onDismiss = close,
        )
        is PeopleOverlay.PlaylistItem -> {
            val item = state.playlist.firstOrNull { it.id == o.id }
            if (item == null) LaunchedEffect(o) { close() } else PlaylistItemSheet(state, item, actions, close)
        }
        PeopleOverlay.Rename -> {
            val me = state.self
            if (!state.canRename || me == null) LaunchedEffect(o) { close() }
            else NameDialog(me.name, onSave = { name -> close(); actions.rename(name) }, onDismiss = close)
        }
    }
}

private fun awayViewer(a: People.AwayCoHost) = ViewerInfo(a.id, a.name, coHost = a.place, connected = false)

/** Runs a sheet item. Ban and Make host ask first; Permissions… opens the overrides page; roles keep the sheet open. */
private fun runAction(a: Action, v: ViewerInfo, actions: ScreenActions, overlays: PeopleOverlays) {
    val p = actions.people
    overlays.open = when (a) {
        Action.MakeCoHost -> null.also { p.setCoHost(v.id, true) }
        Action.RemoveCoHost -> null.also { p.setCoHost(v.id, false) }
        Action.MoveUp -> null.also { p.moveCoHost(v.id, -1) }
        Action.MoveDown -> null.also { p.moveCoHost(v.id, 1) }
        Action.MakeHost -> PeopleOverlay.ConfirmHost(v.id, v.name)
        is Action.ToggleRole -> overlays.open.also { p.assignRole(v.id, a.role.id, !a.assigned) }
        Action.Permissions -> PeopleOverlay.Overrides(v.id)
        Action.Mute -> null.also { p.mute(v.id, true) }
        Action.Unmute -> null.also { p.mute(v.id, false) }
        Action.Kick -> null.also { p.kick(v.id) }
        Action.Ban -> PeopleOverlay.ConfirmBan(v.id, v.name)
    }
}

// ---- Colours ---------------------------------------------------------------------------------------

/** A role's `#rrggbb`, or null. */
fun roleColour(hex: String?): Color? {
    if (hex == null || hex.length != 7 || hex[0] != '#') return null
    return hex.substring(1).toLongOrNull(16)?.let { Color(0xFF000000 or it) }
}

@Composable
private fun dotColour(v: ViewerInfo, roles: List<Role>): Color = when (val d = People.dotColour(v, roles)) {
    People.DotColour.Host -> MaterialTheme.colorScheme.primary // the brand purple, as Windows
    People.DotColour.None -> MaterialTheme.colorScheme.outline
    is People.DotColour.Hex -> roleColour(d.hex) ?: MaterialTheme.colorScheme.outline
}

@Composable
fun ColourDot(colour: Color?, size: Int = 8) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(colour ?: MaterialTheme.colorScheme.outline))
}

@Composable
private fun bandColour(band: People.Band?): Color {
    val k = LocalKinoColors.current
    return when (band) {
        null -> MaterialTheme.colorScheme.outline
        People.Band.Good -> k.latencyGood
        People.Band.Fair -> k.latencyFair
        People.Band.Poor -> k.latencyPoor
    }
}

// ---- The Viewers tab -----------------------------------------------------------------------------------

/** A small label next to a name. [dot] is a role's colour: a dot beside the text, never coloured text alone. */
@Composable
fun Badge(text: String, container: Color = MaterialTheme.colorScheme.surfaceContainerHighest, content: Color = MaterialTheme.colorScheme.onSurface, dot: Color? = null) {
    Surface(color = container, contentColor = content, shape = RoundedCornerShape(6.dp)) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
            if (dot != null) {
                ColourDot(dot, 7)
                Spacer(Modifier.width(4.dp))
            }
            Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

/** The badges after a viewer's name, in the web's order (you, host, acting host, co-host, roles by rank). */
@Composable
private fun ViewerBadges(v: ViewerInfo, state: ScreenUiState) {
    val k = LocalKinoColors.current
    if (v.id == state.selfId) Badge("you", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
    if (v.isHost) Badge("host", k.host, k.onWarning)
    if (v.actingHost) Badge("acting host", k.host, k.onWarning)
    if (v.coHost != null) Badge("co-host #${v.coHost}", dot = roleColour(state.roles.firstOrNull { it.id == Permissions.COHOST_ROLE }?.colour))
    for (r in People.customRoles(v, state.roles)) Badge(r.name, dot = roleColour(r.colour) ?: MaterialTheme.colorScheme.outline)
    // Muted or hidden only on this device (the chat's choice, wiki Reference-Chat-and-Notices).
    state.chatUi.quiet[v.id]?.let { Badge(quietBadge(it)) }
}

/** The Viewers tab: Invite…, Ready check and Roles, then everyone here (§6), then co-hosts who are away. */
@Composable
fun PeopleList(state: ScreenUiState, actions: ScreenActions) {
    val overlays = LocalPeopleOverlays.current
    val readyOpen = state.ready?.done == false
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Only for screen.invite holders (C-6.11, protocol §4.5): nobody else is shown the code.
                if (state.can(Permissions.SCREEN_INVITE)) {
                    OutlinedButton(onClick = actions.invite) {
                        Icon(KinoIcons.invite, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Invite…")
                    }
                }
                if (state.can(Permissions.READY_CHECK)) {
                    OutlinedButton(onClick = actions.people.startReadyCheck, enabled = !readyOpen) {
                        Icon(KinoIcons.readyCheck, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Ready check")
                    }
                }
                if (state.can(Permissions.ROLES_MANAGE) || state.can(Permissions.ROLES_ASSIGN)) {
                    OutlinedButton(onClick = { overlays.open = PeopleOverlay.Roles }) {
                        Icon(KinoIcons.roles, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Roles")
                    }
                }
            }
        }
        items(People.sorted(state.viewers, state.roles), key = { it.id }) { v ->
            ViewerRow(
                v, state,
                onActions = { overlays.open = PeopleOverlay.Viewer(v.id) }.takeIf { People.actions(state.self, v, state.roles, state.coHosts).isNotEmpty() },
                // Your own row, on theatres with name.set (C-3.2, the web's button).
                onRename = { overlays.open = PeopleOverlay.Rename }.takeIf { state.canRename && v.id == state.selfId },
            )
        }
        items(People.awayCoHosts(state.viewers, state.coHosts), key = { "away-${it.id}" }) { a ->
            AwayRow(a, state, onActions = { overlays.open = PeopleOverlay.Viewer(a.id, away = true) }.takeIf { state.self?.isHost == true })
        }
    }
}

/**
 * One viewer's card (Windows 0.5.0/0.6.0): colour dot, the name with the chat-muted mark and badges (host, co-host,
 * roles), the status and ping under it, and the device's icon on the right (C-10.3). A tap on someone opens what you
 * may do to them; a tap on your own card is **Change your name…** where the theatre allows it (C-3.2; the separate
 * Change name button is gone, as on Windows).
 */
@Composable
fun ViewerRow(v: ViewerInfo, state: ScreenUiState, onActions: (() -> Unit)?, onRename: (() -> Unit)? = null) {
    val onTap = onRename ?: onActions
    val tapLabel = if (onRename != null) RENAME_LABEL else "Actions for ${v.name}"
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().alpha(if (v.connected) 1f else 0.5f)
            .then(if (onTap != null) Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = tapLabel, onClick = onTap) else Modifier),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            ColourDot(dotColour(v, state.roles), 10)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    Text(v.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (v.muted) Icon(KinoIcons.mute, "Chat-muted", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    ViewerBadges(v, state)
                }
                ViewerDetail(v, state.screen?.showDevices != false)
                if (onRename != null) Text(RENAME_LABEL, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            if (state.screen?.showDevices != false) {
                Box(Modifier.padding(horizontal = 8.dp)) { DeviceIcon(v.device) }
            }
            if (onActions != null && onRename == null) {
                IconButton(onClick = onActions) { Icon(KinoIcons.more, "Actions for ${v.name}") }
            }
        }
    }
}

/** What a tap on your own card does (Windows 0.6.0). */
const val RENAME_LABEL = "Change your name…"

/**
 * The viewer's platform (C-10.3, as the web): a 14 dp monochrome icon before the name, the platform's name as its
 * accessible name and as a tooltip on a long press. Nothing for an unknown device (its name is in line 2 instead).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeviceIcon(device: String?) {
    val icon = DeviceIcons.forDevice(device) ?: return
    val label = People.deviceLabel(device) ?: return
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        Icon(icon, label, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Line 2: `🟢 in sync · ● 42 ms` (an unknown device's name after it), or `reconnecting…`. */
@Composable
private fun ViewerDetail(v: ViewerInfo, showDevices: Boolean) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.bodySmall
    // Known platforms have their icon on line 1; another value is still named here (Windows' text).
    val device = if (showDevices && DeviceIcons.forDevice(v.device) == null) People.deviceName(v.device) else null
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (!v.connected) {
            Text(listOfNotNull("reconnecting…", device).joinToString(" · "), style = style, color = muted)
            return@Row
        }
        Text(People.statusText(v.status) + " · ", style = style, color = muted)
        val band = People.band(v.rtt)
        if (band != null) {
            ColourDot(bandColour(band), 7)
            Spacer(Modifier.width(4.dp))
        }
        Text(v.rtt?.let { "${it.roundToInt()} ms" } ?: "– ms", style = style, color = muted)
        if (device != null) Text(" · $device", style = style, color = muted)
    }
}

/** A co-host on the list who is away (past their grace), as the web shows them. */
@Composable
private fun AwayRow(a: People.AwayCoHost, state: ScreenUiState, onActions: (() -> Unit)?) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().alpha(0.5f)) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            ColourDot(roleColour(state.roles.firstOrNull { it.id == Permissions.COHOST_ROLE }?.colour), 10)
            Spacer(Modifier.width(12.dp))
            Text("Away: ${a.name}", Modifier.padding(end = 6.dp), style = MaterialTheme.typography.titleSmall)
            Badge("co-host #${a.place}")
            Spacer(Modifier.weight(1f))
            if (onActions != null) IconButton(onClick = onActions) { Icon(KinoIcons.more, "Actions for ${a.name}") }
        }
    }
}

// ---- The per-viewer sheet (§7) ----------------------------------------------------------------------

@Composable
fun ViewerActionsSheet(
    state: ScreenUiState,
    target: ViewerInfo,
    away: Boolean,
    onDismiss: () -> Unit,
    onQuiet: (String?) -> Unit = {},
    onAction: (Action) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        ViewerActionsContent(state, target, away, onAction, onQuiet)
    }
}

/** The sheet's contents: the viewer, then host items, roles, Permissions…, and moderation, as Windows groups them. */
@Composable
fun ViewerActionsContent(state: ScreenUiState, target: ViewerInfo, away: Boolean, onAction: (Action) -> Unit, onQuiet: (String?) -> Unit = {}) {
    val list = People.actions(state.self, target, state.roles, state.coHosts, away)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 12.dp)) {
        Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            ColourDot(dotColour(target, state.roles), 12)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(if (away) "Away: ${target.name}" else target.name, style = MaterialTheme.typography.titleLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { ViewerBadges(target, state) }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        val quietHere = target.id != state.selfId
        if (list.isEmpty() && !quietHere) {
            Text("No actions available", Modifier.padding(horizontal = 24.dp, vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        val host = list.filter { it in setOf(Action.MakeCoHost, Action.RemoveCoHost, Action.MoveUp, Action.MoveDown, Action.MakeHost) }
        val roles = list.filterIsInstance<Action.ToggleRole>()
        val rest = list - host.toSet() - roles.toSet()
        host.forEach { SheetItem(it, onAction) }
        if (roles.isNotEmpty()) {
            SheetHeading("Roles")
            roles.forEach { r ->
                SheetRow(
                    text = r.role.name,
                    leading = {
                        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            ColourDot(roleColour(r.role.colour), 12)
                        }
                    },
                    trailing = if (r.assigned) ({ Icon(KinoIcons.check, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary) }) else null,
                    role = SemanticsRole.Checkbox,
                    description = "${r.role.name}, ${if (r.assigned) "assigned" else "not assigned"}",
                ) { onAction(r) }
            }
        }
        if (rest.isNotEmpty() && (host.isNotEmpty() || roles.isNotEmpty())) HorizontalDivider(Modifier.padding(vertical = 8.dp))
        rest.forEach { SheetItem(it, onAction) }
        // Last, as Windows' viewer menu: what only this device does; no one else is told (wiki Reference-Chat-and-Notices).
        if (quietHere) {
            if (list.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SheetHeading("Only for you")
            val quiet = state.chatUi.quiet[target.id]
            QuietRow("Mute chat pop-ups", quiet == ChatRules.MUTE) { onQuiet(if (quiet == ChatRules.MUTE) null else ChatRules.MUTE) }
            QuietRow("Hide their chat", quiet == ChatRules.HIDE) { onQuiet(if (quiet == ChatRules.HIDE) null else ChatRules.HIDE) }
        }
    }
}

@Composable
private fun QuietRow(text: String, on: Boolean, onClick: () -> Unit) = SheetRow(
    text = text,
    leading = { Icon(KinoIcons.mute, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
    trailing = if (on) ({ Icon(KinoIcons.check, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary) }) else null,
    role = SemanticsRole.Checkbox,
    description = "$text, ${if (on) "on" else "off"}",
    onClick = onClick,
)

@Composable
private fun SheetItem(a: Action, onAction: (Action) -> Unit) {
    val danger = a == Action.Kick || a == Action.Ban
    val (icon, rotation) = when (a) {
        Action.MakeCoHost, Action.RemoveCoHost -> KinoIcons.star to 0f
        Action.MoveUp -> KinoIcons.arrowBack to 90f
        Action.MoveDown -> KinoIcons.arrowBack to -90f
        Action.MakeHost -> KinoIcons.shield to 0f
        Action.Permissions -> KinoIcons.roles to 0f
        Action.Mute -> KinoIcons.mute to 0f
        Action.Unmute -> KinoIcons.chat to 0f
        Action.Kick -> KinoIcons.leave to 0f
        Action.Ban -> KinoIcons.close to 0f
        is Action.ToggleRole -> KinoIcons.roles to 0f
    }
    SheetRow(People.label(a), icon, rotation, danger) { onAction(a) }
}

@Composable
fun SheetHeading(text: String) {
    Text(text, Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
}

/** One sheet item: 56 dp high, an icon and its text; danger items in the error colour (the text says what they do). */
@Composable
fun SheetRow(text: String, icon: ImageVector, rotation: Float = 0f, danger: Boolean = false, onClick: () -> Unit) {
    val colour = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    SheetRow(text, colour, leading = { Icon(icon, null, Modifier.size(24.dp).rotate(rotation), tint = if (danger) colour else MaterialTheme.colorScheme.onSurfaceVariant) }, onClick = onClick)
}

@Composable
private fun SheetRow(
    text: String,
    colour: Color = MaterialTheme.colorScheme.onSurface,
    leading: @Composable () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    role: SemanticsRole = SemanticsRole.Button,
    description: String? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = role, onClick = onClick).padding(horizontal = 24.dp)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.width(16.dp))
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = colour)
        trailing?.invoke()
    }
}

// ---- Shared bits -----------------------------------------------------------------------------------

/** A confirmation as the web words them: title, text, Cancel and a danger-filled confirm button. */
@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit, cancel: String = "Cancel") {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
            ) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(cancel) } },
    )
}

/** An error line in a page (theatre rejections, validation). */
@Composable
fun ColumnScope.ErrorLine(text: String?) {
    if (text != null) Text(text, Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
}
