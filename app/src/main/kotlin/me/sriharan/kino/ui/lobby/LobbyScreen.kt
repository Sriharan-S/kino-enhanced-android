package me.sriharan.kino.ui.lobby

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.sriharan.kino.R
import me.sriharan.kino.core.identity.Profiles
import me.sriharan.kino.core.lobby.LobbyEntry
import me.sriharan.kino.core.lobby.LobbyQuery
import me.sriharan.kino.core.lobby.LobbySort
import me.sriharan.kino.core.lobby.TheatreStatus
import me.sriharan.kino.core.lobby.VisibilityFilter
import me.sriharan.kino.ui.Busy
import me.sriharan.kino.ui.BusyLabel
import me.sriharan.kino.ui.KinoIcons
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import me.sriharan.kino.ui.theme.LocalKinoColors
import me.sriharan.kino.update.UpdateUiState
import kotlin.math.roundToInt

/** Actions the lobby screen asks for. */
class LobbyActions(
    val setQuery: (LobbyQuery) -> Unit,
    val refresh: () -> Unit,
    val join: (String) -> Unit,
    val joinEntry: (LobbyEntry) -> Unit,
    val setName: (String) -> Unit,
    val dismissMessage: () -> Unit,
    val submitPassword: (String) -> Unit,
    val cancelPassword: () -> Unit,
    val create: (CreateForm) -> Unit,
    /** Restarts Kino in another profile (C-3.9). */
    val switchProfile: (String) -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LobbyScreen(
    state: LobbyUiState,
    actions: LobbyActions,
    updates: UpdateUiState = UpdateUiState(),
    updateActions: UpdateActions = UpdateActions(),
    alone: AloneUiState = AloneUiState(),
    aloneActions: AloneActions = AloneActions(),
) {
    var nameDialog by rememberSaveable { mutableStateOf(false) }
    var createDialog by rememberSaveable { mutableStateOf(false) }
    var aboutDialog by rememberSaveable { mutableStateOf(false) }
    var profileDialog by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.kino_logo), null, Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)))
                        Spacer(Modifier.width(12.dp))
                        Text("Kino", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        // Another profile than the default is named, as Windows' title `Kino — <name>` (C-3.9).
                        if (state.profile != Profiles.DEFAULT) {
                            Spacer(Modifier.width(8.dp))
                            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = CircleShape, modifier = Modifier.semantics { contentDescription = "Profile ${state.profile}" }) {
                                Text(state.profile, Modifier.padding(horizontal = 10.dp, vertical = 2.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                },
                actions = {
                    TextButton(onClick = { nameDialog = true }, modifier = Modifier.semantics { contentDescription = "Change your name" }) {
                        Icon(KinoIcons.person, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(state.name.ifEmpty { "Set your name" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { Headline() }
            updates.notice?.let { notice -> item { UpdateNoticeCard(notice, updateActions) } }
            state.message?.let { msg -> item { MessageCard(msg, actions.dismissMessage) } }
            item { StartCard(enabled = state.theatres != null && state.working == null, busy = state.working == LobbyViewModel.CREATE) { createDialog = true } }
            item { JoinCard(enabled = state.theatres != null && state.working == null, busy = state.working == LobbyViewModel.JOIN_CARD, onJoin = actions.join) }
            item { AloneRow(alone, aloneActions) }
            item { ScreensHeader(state.refreshing, actions.refresh) }
            item { Filters(state, actions.setQuery) }
            if (state.statuses.isNotEmpty()) item { TheatreChips(state) }
            val entries = state.entries
            when {
                state.lobbies == null -> item { EmptyBox("Looking for screens…") }
                entries.isEmpty() && state.filtered -> item { EmptyBox("No screens match.") }
                entries.isEmpty() -> item { EmptyBox("No public screens right now. Create one!") }
                else -> items(entries, key = { it.key }) { e ->
                    ScreenRow(e, joining = state.working == e.key, canJoin = state.working == null, error = state.rowErrors[e.key]) { actions.joinEntry(e) }
                }
            }
            item {
                Column(Modifier.padding(top = 8.dp)) {
                    Text(
                        "Kino syncs playback only; video never leaves your device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (updates.current.isNotEmpty()) VersionFooter(updates, updateActions.check)
                    TextButton(onClick = { aboutDialog = true }) { Text("About") }
                }
            }
        }
    }

    if (nameDialog) {
        NameDialog(
            state.name, onSave = { actions.setName(it); nameDialog = false }, onDismiss = { nameDialog = false },
            profile = state.profile, onProfiles = { nameDialog = false; profileDialog = true },
        )
    }
    if (profileDialog) ProfileDialog(state.profile, state.profiles, onSwitch = { profileDialog = false; actions.switchProfile(it) }, onDismiss = { profileDialog = false })
    if (createDialog) CreateDialog(state, onCreate = { actions.create(it); createDialog = false }, onDismiss = { createDialog = false })
    if (aboutDialog) AboutDialog(updates.current.ifEmpty { "?" }, onClose = { aboutDialog = false })
    state.password?.let { PasswordDialog(it, actions.submitPassword, actions.cancelPassword) }
    state.busy?.let { BusyDialog(it) }
    // The update dialog shows only here, in the lobby (never in a screen), and not over a join in progress.
    if (state.busy == null) updates.dialog?.let { UpdateDialogUi(it, updateActions) }
}

@Composable
private fun Headline() {
    Column(Modifier.padding(top = 8.dp)) {
        Text(
            "Watch together, in sync.",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(8.dp))
        Text("Everyone plays their own copy; Kino keeps you in step. Nothing is uploaded.", style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun MessageCard(text: String, onDismiss: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(KinoIcons.info, null)
            Spacer(Modifier.width(12.dp))
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onDismiss) { Text("Dismiss") }
        }
    }
}

@Composable
private fun ActionCard(title: String, text: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.fillMaxWidth().padding(24.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            content()
        }
    }
}

@Composable
private fun StartCard(enabled: Boolean, busy: Boolean = false, onCreate: () -> Unit) {
    ActionCard("Start a screen", "Pick a name; invite people with a code or a link.") {
        Button(onClick = onCreate, enabled = enabled, modifier = Modifier.height(56.dp), contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
            if (!busy) {
                Icon(KinoIcons.add, null)
                Spacer(Modifier.width(8.dp))
            }
            // A small spinner and "Creating…" while it creates (Windows 0.6.1).
            BusyLabel("Create a screen", busy, Busy.CREATING)
        }
    }
}

@Composable
private fun JoinCard(enabled: Boolean, busy: Boolean = false, onJoin: (String) -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    val canJoin = enabled && code.isNotBlank()
    ActionCard("Join one", "Type the 6-letter code, or paste an invite link.") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextField(
                value = code,
                onValueChange = { code = it.take(300) },
                placeholder = { Text("CODE or link") },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace, letterSpacing = 2.sp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (canJoin) onJoin(code) }),
                modifier = Modifier.weight(1f).semantics { contentDescription = "Screen code or invite link" },
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { onJoin(code) }, enabled = canJoin, modifier = Modifier.height(56.dp)) { BusyLabel("Join", busy, Busy.JOINING) }
        }
    }
}

@Composable
private fun ScreensHeader(refreshing: Boolean, onRefresh: () -> Unit) {
    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Screens", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        IconButton(onClick = onRefresh, enabled = !refreshing) { Icon(KinoIcons.refresh, "Refresh") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Filters(state: LobbyUiState, setQuery: (LobbyQuery) -> Unit) {
    val q = state.query
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextField(
            value = q.search,
            onValueChange = { setQuery(q.copy(search = it)) },
            placeholder = { Text("Search screens, hosts or codes") },
            leadingIcon = { Icon(KinoIcons.search, null) },
            singleLine = true,
            shape = CircleShape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip(
                "Which screens",
                listOf(VisibilityFilter.ALL to "All screens", VisibilityFilter.PUBLIC to "Public", VisibilityFilter.PRIVATE to "Private"),
                q.visibility,
            ) { setQuery(q.copy(visibility = it)) }
            ChoiceChip(
                "Theatre",
                listOf<Pair<String?, String>>(null to "All theatres") + (state.theatres ?: emptyList()).map { it.id to it.name },
                q.theatreId,
            ) { setQuery(q.copy(theatreId = it)) }
            ChoiceChip(
                "Sort by",
                listOf(LobbySort.VIEWERS to "Most viewers", LobbySort.PING to "Lowest ping", LobbySort.NAME to "Name"),
                q.sort,
            ) { setQuery(q.copy(sort = it)) }
        }
    }
}

/** A filter chip that opens a menu of choices (the web's filter-chip selects). */
@Composable
private fun <T> ChoiceChip(name: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = options.firstOrNull { it.first == selected }?.second ?: options.first().second
    Box {
        FilterChip(
            selected = selected != options.first().first,
            onClick = { open = true },
            label = { Text(label) },
            modifier = Modifier.semantics { contentDescription = "$name: $label" },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { onSelect(value); open = false })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TheatreChips(state: LobbyUiState) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.statuses.forEach { s -> TheatreChip(s, state) }
    }
}

@Composable
private fun TheatreChip(s: TheatreStatus, state: LobbyUiState) {
    val probe = state.probes[s.theatre.id]
    val problem = state.problem(s.theatre) ?: s.failure?.let { "unavailable ($it)" }
    val kino = LocalKinoColors.current
    val dot = when {
        probe == null && s.failure == null && s.pingMs == null -> MaterialTheme.colorScheme.outline
        problem == null -> kino.success
        else -> MaterialTheme.colorScheme.error
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(8.dp)) {
        Row(Modifier.height(32.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(8.dp))
            val tail = problem ?: s.pingMs?.let { "${it.roundToInt()} ms" }
            Text(s.theatre.name + (tail?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun EmptyBox(text: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth()) {
        Text(text, Modifier.padding(24.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * One screen in the list (Windows 0.6.1): its own **Join** button instead of the whole row being tappable. While it
 * joins, the button shows a small spinner and "Joining…" (the other rows' buttons wait); a failure shows under it.
 */
@Composable
private fun ScreenRow(e: LobbyEntry, joining: Boolean = false, canJoin: Boolean = true, error: String? = null, onJoin: () -> Unit) {
    val full = e.isFull
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().alpha(if (full) 0.6f else 1f),
    ) {
        Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (e.isPrivate) {
                            Icon(KinoIcons.lock, "Private screen", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.tertiary)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(e.screen.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val parts = listOfNotNull(e.screen.host?.let { "Hosted by $it" }, e.theatre.name, e.pingMs?.let { "${it.roundToInt()} ms" })
                    Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // What's playing, while the host shows it (public screens, C-4.8): one line; TalkBack reads the whole title.
                    e.nowPlaying?.let { line ->
                        Text(
                            line, Modifier.testTag("now-playing"),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(KinoIcons.viewers, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (full) "Full" else "${e.screen.viewers}/${e.screen.maxViewers}", style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.semantics { contentDescription = if (full) "Full" else "${e.screen.viewers} of ${e.screen.maxViewers} viewers" },
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = onJoin,
                    enabled = !full && canJoin,
                    modifier = Modifier.semantics { contentDescription = if (joining) "Joining ${e.screen.name}" else "Join ${e.screen.name}" },
                ) { BusyLabel(if (full) "Full" else "Join", joining, Busy.JOINING) }
            }
            error?.let {
                Text(
                    it, Modifier.padding(top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
