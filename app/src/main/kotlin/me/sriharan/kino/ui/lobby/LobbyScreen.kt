package me.sriharan.kino.ui.lobby

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.SupportingPaneScaffold
import androidx.compose.material3.adaptive.layout.SupportingPaneScaffoldDefaults
import androidx.compose.material3.adaptive.layout.SupportingPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.calculateThreePaneScaffoldValue
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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
import me.sriharan.kino.ui.adaptive.WindowClass
import me.sriharan.kino.ui.adaptive.windowClass
import me.sriharan.kino.ui.theme.LocalKinoColors
import me.sriharan.kino.ui.theme.Sizes
import me.sriharan.kino.ui.theme.Space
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
    /** About (a destination of its own, wiki Reference-Android-Design §4); null shows it as a dialog. */
    val about: (() -> Unit)? = null,
)

/**
 * The lobby (wiki Reference-Android-Design §3): a top app bar (Kino, the profile, your name, ⋮ with Check for updates
 * and About); one Start card (Create a screen, the code or link with Join, Watch alone); then the screens with search,
 * filters and the theatres' health. On a phone held upright it is one column, Create and the code visible without
 * scrolling at 360 × 640 (C-23.7.1); from 600 dp wide (a phone on its side, tablets, foldables) the Start card is a
 * supporting pane beside the screens (Material's SupportingPaneScaffold).
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi::class)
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
    val window = windowClass()
    val twoPanes = window.widthDp >= WindowClass.COMPACT_MAX
    val canStart = state.theatres != null && state.working == null

    Scaffold(
        topBar = {
            LobbyTopBar(state, updates, onName = { nameDialog = true }, onCheck = updateActions.check, onAbout = { actions.about?.invoke() ?: run { aboutDialog = true } })
        },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { padding ->
        val margin = window.marginDp.dp
        val start: @Composable () -> Unit = {
            StartCard(state, canStart, onCreate = { createDialog = true }, onJoin = actions.join, alone = alone, aloneActions = aloneActions)
        }
        val notices: LazyListScope.() -> Unit = {
            updates.notice?.let { notice -> item(key = "update") { UpdateNoticeCard(notice, updateActions) } }
            state.message?.let { msg -> item(key = "message") { MessageCard(msg, actions.dismissMessage) } }
        }
        if (!twoPanes) {
            LazyColumn(
                Modifier.fillMaxSize().testTag("lobby-list"),
                contentPadding = PaddingValues(start = margin, end = margin, top = padding.calculateTopPadding() + Space.s, bottom = padding.calculateBottomPadding() + Space.xxl),
                verticalArrangement = Arrangement.spacedBy(Space.m),
            ) {
                notices()
                item(key = "start") { start() }
                screens(state, actions, updates, updateActions)
            }
        } else {
            val directive = PaneScaffoldDirective(
                maxHorizontalPartitions = 2, horizontalPartitionSpacerSize = Space.xl,
                maxVerticalPartitions = 1, verticalPartitionSpacerSize = 0.dp,
                defaultPanePreferredWidth = if (window.widthDp >= WindowClass.MEDIUM_MAX) Sizes.paneWidth else Sizes.startPaneMedium,
                excludedBounds = emptyList(),
            )
            val value = calculateThreePaneScaffoldValue(directive.maxHorizontalPartitions, SupportingPaneScaffoldDefaults.adaptStrategies(), currentDestination = null)
            SupportingPaneScaffold(
                directive = directive,
                value = value,
                modifier = Modifier.padding(top = padding.calculateTopPadding()).padding(horizontal = margin),
                mainPane = {
                    AnimatedPane {
                        LazyColumn(
                            Modifier.fillMaxSize().testTag("lobby-list"),
                            contentPadding = PaddingValues(top = Space.s, bottom = padding.calculateBottomPadding() + Space.xxl),
                            verticalArrangement = Arrangement.spacedBy(Space.m),
                        ) {
                            if (value[SupportingPaneScaffoldRole.Supporting] != PaneAdaptedValue.Expanded) item(key = "start") { start() }
                            screens(state, actions, updates, updateActions)
                        }
                    }
                },
                supportingPane = {
                    AnimatedPane {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = Space.s, bottom = padding.calculateBottomPadding() + Space.xxl),
                            verticalArrangement = Arrangement.spacedBy(Space.m),
                        ) {
                            notices()
                            item(key = "start") { start() }
                        }
                    }
                },
            )
        }
    }

    if (nameDialog) {
        NameDialog(
            state.name, onSave = { actions.setName(it); nameDialog = false }, onDismiss = { nameDialog = false },
            profile = state.profile, onProfiles = { nameDialog = false; profileDialog = true },
        )
    }
    if (profileDialog) ProfileDialog(state.profile, state.profiles, onSwitch = { profileDialog = false; actions.switchProfile(it) }, onDismiss = { profileDialog = false })
    if (createDialog) {
        CreateDialog(
            state, onCreate = { actions.create(it); createDialog = false }, onDismiss = { createDialog = false },
            startsWith = alone.title?.let { StartsWith(it, alone.at) },
        )
    }
    if (aboutDialog) AboutDialog(updates.current.ifEmpty { "?" }, onClose = { aboutDialog = false })
    state.password?.let { PasswordDialog(it, actions.submitPassword, actions.cancelPassword) }
    state.busy?.let { BusyDialog(it) }
    // The update dialog shows only here, in the lobby (never in a screen), and not over a join in progress.
    if (state.busy == null) updates.dialog?.let { UpdateDialogUi(it, updateActions) }
}

/** Kino's top app bar in the lobby: the logo and name, the profile, your name, and ⋮ (Check for updates, About). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LobbyTopBar(state: LobbyUiState, updates: UpdateUiState, onName: () -> Unit, onCheck: () -> Unit, onAbout: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.kino_logo), null, Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)))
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
            AssistChip(
                onClick = onName,
                label = { Text(state.name.ifEmpty { "Set your name" }, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp)) },
                leadingIcon = { Icon(KinoIcons.person, null, Modifier.size(18.dp)) },
                modifier = Modifier.semantics { contentDescription = "Change your name" },
            )
            Box {
                IconButton(onClick = { menu = true }) { Icon(KinoIcons.more, "More options") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(if (updates.checking) "Checking…" else "Check for updates") }, enabled = !updates.checking,
                        leadingIcon = { Icon(KinoIcons.refresh, null) }, onClick = { menu = false; onCheck() },
                    )
                    DropdownMenuItem(text = { Text("About") }, leadingIcon = { Icon(KinoIcons.info, null) }, onClick = { menu = false; onAbout() })
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
    )
}

/** The screens: the header with refresh, search, filters, the theatres' health, the list or its state, the footer. */
private fun LazyListScope.screens(state: LobbyUiState, actions: LobbyActions, updates: UpdateUiState, updateActions: UpdateActions) {
    item(key = "header") { ScreensHeader(state.refreshing, actions.refresh) }
    item(key = "filters") { Filters(state, actions.setQuery) }
    if (state.statuses.isNotEmpty()) item(key = "theatres") { TheatreChips(state) }
    val entries = state.entries
    when {
        state.lobbies == null -> item(key = "empty") { EmptyBox("Looking for screens…") }
        entries.isEmpty() && state.filtered -> item(key = "empty") { EmptyBox("No screens match.") }
        entries.isEmpty() -> item(key = "empty") { EmptyBox("No public screens right now. Create one!") }
        else -> items(entries, key = { it.key }) { e ->
            ScreenRow(e, joining = state.working == e.key, canJoin = state.working == null, error = state.rowErrors[e.key]) { actions.joinEntry(e) }
        }
    }
    item(key = "footer") {
        Column(Modifier.padding(top = Space.s)) {
            Text("Kino syncs playback only; video never leaves your device.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (updates.current.isNotEmpty()) VersionFooter(updates, updateActions.check)
        }
    }
}

@Composable
private fun MessageCard(text: String, onDismiss: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.large) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(KinoIcons.info, null)
            Spacer(Modifier.width(12.dp))
            Text(text, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onDismiss) { Text("Dismiss") }
        }
    }
}

/**
 * Start watching (one card): **Create a screen** (filled, full width), the code or invite link with **Join**, and
 * Watch alone (Open a file, Play a link; or what plays alone).
 */
@Composable
private fun StartCard(state: LobbyUiState, enabled: Boolean, onCreate: () -> Unit, onJoin: (String) -> Unit, alone: AloneUiState, aloneActions: AloneActions) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.l), verticalArrangement = Arrangement.spacedBy(Space.m)) {
            Text("Watch together, in sync", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.semantics { heading() })
            Button(
                onClick = onCreate, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
            ) {
                if (state.working != LobbyViewModel.CREATE) {
                    Icon(KinoIcons.add, null)
                    Spacer(Modifier.width(8.dp))
                }
                // A small spinner and "Creating…" while it creates (Windows 0.6.1).
                BusyLabel("Create a screen", state.working == LobbyViewModel.CREATE, Busy.CREATING)
            }
            JoinRow(enabled, state.working == LobbyViewModel.JOIN_CARD, onJoin)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            AloneRow(alone, aloneActions)
        }
    }
}

/** The code (6 letters, upper-cased as typed) or a pasted invite link, and Join. */
@Composable
private fun JoinRow(enabled: Boolean, busy: Boolean, onJoin: (String) -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    val canJoin = enabled && code.isNotBlank()
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = code,
            onValueChange = { code = it.take(300) },
            placeholder = { Text("CODE or link") },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace, letterSpacing = 2.sp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { if (canJoin) onJoin(code) }),
            shape = CircleShape,
            modifier = Modifier.weight(1f).semantics { contentDescription = "Screen code or invite link" },
        )
        Spacer(Modifier.width(8.dp))
        FilledTonalButton(onClick = { onJoin(code) }, enabled = canJoin, modifier = Modifier.heightIn(min = 56.dp)) { BusyLabel("Join", busy, Busy.JOINING) }
    }
}

@Composable
private fun ScreensHeader(refreshing: Boolean, onRefresh: () -> Unit) {
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Screens", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).semantics { heading() })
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
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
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
        shape = MaterialTheme.shapes.large,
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
