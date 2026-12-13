package me.sriharan.kino.ui.screen

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import me.sriharan.kino.core.chat.ChatRules
import me.sriharan.kino.core.chat.EmojiEntry
import me.sriharan.kino.core.chat.Reactions
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.input.ImeAction
import me.sriharan.kino.core.protocol.ChatMessage
import me.sriharan.kino.ui.KinoIcons
import me.sriharan.kino.ui.theme.LocalKinoColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** "20:14", or "8:14 PM" when the phone uses 12-hour time; local time, no clock correction (§2.6). */
fun chatTime(at: Double, is24Hour: Boolean, zone: ZoneId = ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(at.toLong()).atZone(zone).format(if (is24Hour) TIME_24 else TIME_12)

private val TIME_24 = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private val TIME_12 = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())

/** The viewers list's badge for someone muted or hidden here (§8.3). */
fun quietBadge(quiet: String): String = if (quiet == ChatRules.HIDE) "chat hidden" else "pop-ups muted"

/** The Chat tab's label: "Chat" and, while there are unread messages, a pill with the number ("99+" above 99) (§4). */
@Composable
fun ChatTabLabel(unread: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Chat")
        if (unread > 0) {
            Badge(Modifier.padding(start = 6.dp).semantics { contentDescription = "$unread unread" }) { Text(ChatRules.unreadText(unread)) }
        }
    }
}

/**
 * A message's menu, and the viewers list's (§8.3): their name, then the two choices as toggles. Choosing one replaces
 * the other; choosing it again undoes it.
 */
@Composable
fun QuietMenuItems(name: String, quiet: String?, showName: Boolean = true, onSet: (String?) -> Unit) {
    if (showName) DropdownMenuItem(text = { Text(name, style = MaterialTheme.typography.titleSmall) }, onClick = {}, enabled = false)
    QuietToggle("Mute chat pop-ups (only for you)", quiet == ChatRules.MUTE) { onSet(if (quiet == ChatRules.MUTE) null else ChatRules.MUTE) }
    QuietToggle("Hide their chat (only for you)", quiet == ChatRules.HIDE) { onSet(if (quiet == ChatRules.HIDE) null else ChatRules.HIDE) }
}

@Composable
private fun QuietToggle(label: String, on: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        onClick = onClick,
        trailingIcon = { if (on) Icon(KinoIcons.check, null) },
        modifier = Modifier.semantics { stateDescription = if (on) "On" else "Off" },
    )
}

/**
 * The Chat tab (wiki Reference-Chat-and-Notices §3): the messages, the line about hidden people, the in-chat notice,
 * the GIF picker when open, the reaction bar, then the input with GIF and Send.
 */
@Composable
internal fun ChatTab(state: ScreenUiState, actions: ScreenActions) {
    val chat = state.chatUi
    val ca = actions.chat
    var text by rememberSaveable { mutableStateOf("") }
    val visible = remember(state.chat, chat.quiet) { state.chat.filter { it.isSystem || chat.quiet[it.from] != ChatRules.HIDE } }
    val hidden = state.chat.size - visible.size
    val hiddenLine = ChatRules.hiddenLine(hidden)
    val count = maxOf(visible.size, 1) + (if (hiddenLine != null) 1 else 0)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = count - 1)
    val scope = rememberCoroutineScope()
    // As the web: the newest stays in view only while the reader is at the bottom (§3.5).
    val atEnd by remember { derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= list.layoutInfo.totalItemsCount - 2 } }
    LaunchedEffect(visible.lastOrNull()?.id) { if (atEnd) list.animateScrollToItem(count - 1) }
    // The keyboard coming up shrinks the list: keep the newest message in view above the input.
    val typing = keyboardShown()
    LaunchedEffect(typing) { if (typing) list.scrollToItem(count - 1) }
    val hostId = state.viewers.firstOrNull { it.isHost }?.id

    Column {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = list,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (visible.isEmpty()) item(key = "empty") {
                Text(
                    "No messages yet. Say hello!",
                    Modifier.fillMaxWidth().padding(top = 24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            itemsIndexed(visible, key = { _, m -> m.id }) { i, m ->
                val mine = m.from != null && m.from == state.selfId
                MessageRow(
                    m,
                    continuation = ChatRules.isContinuation(visible.getOrNull(i - 1), m),
                    mine = mine,
                    nameColour = when {
                        mine -> MaterialTheme.colorScheme.primary
                        m.from != null && m.from == hostId -> LocalKinoColors.current.host
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                    is24Hour = chat.is24Hour,
                    quiet = chat.quiet[m.from],
                    onQuiet = { q -> m.from?.let { ca.setQuiet(it, q) } },
                )
            }
            if (hiddenLine != null) item(key = "hidden") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(hiddenLine, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = ca.showAllHidden) { Text("Show them") }
                }
            }
        }
        chat.notice?.let {
            Text(it, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        // The picker lies where the reaction bar is, as the web's card covers the bottom of the panel (§3.1).
        when {
            chat.gifs != null && chat.gifSearch -> GifPicker(chat.gifs, ca)
            chat.emoji != null -> EmojiPicker(chat.emoji, ca)
            else -> ReactionBar(chat, ca)
        }
        val allowed = chat.canSend && !chat.muted
        val gifsAllowed = chat.canGif && !chat.muted
        val cleaned = ChatRules.clean(text)
        val send = {
            if (allowed && cleaned.isNotEmpty()) {
                actions.sendChat(text)
                text = ""
                scope.launch { list.animateScrollToItem(count - 1) }
            }
        }
        Row(Modifier.padding(start = 4.dp, end = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            // No GIF search without the build's GIPHY key; the message box keeps its place (12 dp, as without it).
            if (chat.gifSearch) {
                IconButton(onClick = { if (chat.gifs == null) ca.openGifs() else ca.closeGifs() }, enabled = gifsAllowed) {
                    Icon(KinoIcons.gif, if (gifsAllowed) "Send a GIF" else "You can't send GIFs here")
                }
            } else {
                Spacer(Modifier.width(8.dp))
            }
            TextField(
                value = text,
                onValueChange = { text = it.take(ChatRules.MAX_CHARS) },
                enabled = allowed,
                placeholder = {
                    Text(
                        when {
                            chat.muted -> "You are muted in this screen."
                            !chat.canSend -> "You can't chat in this screen."
                            else -> "Message"
                        },
                    )
                },
                supportingText = if (text.length > ChatRules.COUNTER_AFTER) {
                    { Text("${ChatRules.MAX_CHARS - text.length} left") }
                } else null,
                shape = RoundedCornerShape(24.dp),
                maxLines = 4,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.weight(1f),
            )
            FilledIconButton(onClick = send, enabled = allowed && cleaned.isNotEmpty(), modifier = Modifier.padding(start = 8.dp)) {
                Icon(KinoIcons.send, "Send")
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageRow(
    m: ChatMessage,
    continuation: Boolean,
    mine: Boolean,
    nameColour: Color,
    is24Hour: Boolean,
    quiet: String?,
    onQuiet: (String?) -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (m.isSystem) {
        // Centred, italic and quiet, with the time after it (web, §3.4).
        Text(
            buildAnnotatedString {
                append(m.text ?: "")
                withStyle(SpanStyle(fontStyle = FontStyle.Normal, fontSize = 11.sp)) { append("  " + chatTime(m.at, is24Hour)) }
            },
            Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodySmall,
            fontStyle = FontStyle.Italic,
            color = muted,
            textAlign = TextAlign.Center,
        )
        return
    }
    var menu by remember { mutableStateOf(false) }
    val canMenu = !mine && m.from != null
    Box {
        Column(
            Modifier.fillMaxWidth().then(
                if (canMenu) Modifier.combinedClickable(onClickLabel = null, onLongClickLabel = "Mute or hide ${m.name ?: ""}", onLongClick = { menu = true }, onClick = {})
                else Modifier,
            ),
        ) {
            if (!continuation) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(m.name ?: "", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = nameColour)
                    Text("  " + chatTime(m.at, is24Hour), style = MaterialTheme.typography.labelSmall, color = muted)
                }
            }
            m.text?.takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            m.gif?.let { g ->
                if (ChatRules.isGifLink(g.url)) {
                    // Its own shape within 220 × 180, never enlarged (web, §3.4).
                    val (w, h) = ChatRules.fitGif(g.width, g.height, 220.0, 180.0, enlarge = false)
                    GifImage(
                        g.url, g.title ?: "GIF",
                        Modifier.padding(top = 4.dp).size(w.dp, h.dp).clip(RoundedCornerShape(8.dp)),
                        ContentScale.Fit,
                    )
                } else {
                    Text(ChatRules.GIF_NOT_SHOWN, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = muted)
                }
            }
        }
        if (canMenu) {
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                QuietMenuItems(m.name ?: "", quiet) { onQuiet(it); menu = false }
            }
        }
    }
}

/**
 * The quick bar (§6.2): the eight reactions this profile sends most (the legacy eight for a new profile), spread across
 * the tab between the messages and the input, then More reactions (the emoji picker) where the theatre lists
 * `react.emoji` and you may react.
 */
@Composable
private fun ReactionBar(chat: ChatUiState, ca: ChatActions) {
    val enabled = chat.canReact && !chat.muted
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        for (emoji in chat.quickBar) {
            TextButton(
                onClick = { ca.react(emoji) },
                enabled = enabled,
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.weight(1f).semantics { contentDescription = if (enabled) "React $emoji" else "You can't react here" },
            ) {
                // Colour emoji ignore the disabled content colour, so they fade by hand.
                Text(emoji, fontSize = 20.sp, modifier = Modifier.alpha(if (enabled) 1f else 0.38f))
            }
        }
        if (chat.anyEmoji && enabled) {
            IconButton(onClick = ca.openEmoji, modifier = Modifier.weight(1f)) { Icon(KinoIcons.emoji, "More reactions") }
        }
    }
}

/**
 * The emoji picker (§6.2), where the reaction bar is (as the GIF picker): Reactions, the six skin tones, a search by
 * name (every word starts a word of the name; Send on the keyboard sends the first match), the nine categories, then
 * every group's emoji. A pick sends it, counts it and closes the picker.
 */
@Composable
private fun EmojiPicker(e: EmojiPickerState, ca: ChatActions) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).fillMaxWidth().heightIn(max = 360.dp)
            .semantics { contentDescription = "Reactions" },
    ) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Reactions", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                IconButton(onClick = ca.closeEmoji) { Icon(KinoIcons.close, "Close") }
            }
            Column(Modifier.padding(end = 8.dp)) { EmojiPickerBody(e, ca) }
        }
    }
}

@Composable
private fun EmojiPickerBody(e: EmojiPickerState, ca: ChatActions) {
    val catalog = e.catalog
    val results = remember(catalog, e.query) { catalog?.search(e.query) ?: emptyList() }
    val pick = { entry: EmojiEntry -> ca.pickEmoji(Reactions.withTone(entry, e.tone)) }
    // Skin tones: a raised hand without a tone, then light to dark; the chosen one is outlined.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Reactions.TONES.forEachIndexed { i, tone ->
            val on = i == e.tone
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(8.dp))
                    .then(if (on) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)) else Modifier)
                    .clickable(onClickLabel = Reactions.TONE_NAMES[i]) { ca.setTone(i) }
                    .semantics { contentDescription = Reactions.TONE_NAMES[i]; selected = on },
                contentAlignment = Alignment.Center,
            ) { Text("✋$tone", fontSize = 20.sp) }
        }
    }
    TextField(
        value = e.query,
        onValueChange = ca.searchEmoji,
        placeholder = { Text("Search emoji by name") },
        leadingIcon = { Icon(KinoIcons.search, null) },
        singleLine = true,
        shape = RoundedCornerShape(24.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { results.firstOrNull()?.let(pick) }),
        colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    )
    if (catalog == null) {
        Text("Loading…", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    if (e.query.isBlank()) {
        // The nine categories, each shown by its first emoji: a tap scrolls to its heading.
        val starts = remember(catalog) { catalog.groups.runningFold(0) { at, g -> at + 1 + g.emoji.size } }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            catalog.groups.forEachIndexed { i, g ->
                Box(
                    Modifier.weight(1f).height(40.dp).clickable(onClickLabel = g.name) { scope.launch { grid.scrollToItem(starts[i]) } }
                        .semantics { contentDescription = g.name },
                    contentAlignment = Alignment.Center,
                ) { Text(g.emoji.first().emoji, fontSize = 18.sp) }
            }
        }
    } else if (results.isEmpty()) {
        Text(
            "No emoji called “${e.query.trim()}”.", Modifier.padding(vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(44.dp),
        state = grid,
        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 220.dp).padding(top = 4.dp),
    ) {
        if (e.query.isBlank()) {
            for (g in catalog.groups) {
                item(key = "h:" + g.name, span = { GridItemSpan(maxLineSpan) }) {
                    Text(g.name, Modifier.padding(top = 8.dp, bottom = 4.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(g.emoji, key = { it.emoji }) { EmojiCell(it, e.tone, pick) }
            }
        } else {
            items(results, key = { it.emoji }) { EmojiCell(it, e.tone, pick) }
        }
    }
}

@Composable
private fun EmojiCell(entry: EmojiEntry, tone: Int, pick: (EmojiEntry) -> Unit) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "React") { pick(entry) }
            .semantics { contentDescription = entry.name },
        contentAlignment = Alignment.Center,
    ) { Text(Reactions.withTone(entry, tone), fontSize = 24.sp) }
}

/** The GIF picker (§5.2): search, with the results in three columns. */
@Composable
private fun GifPicker(g: GifPickerState, ca: ChatActions) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).fillMaxWidth().heightIn(max = 340.dp)
            .semantics { contentDescription = "Send a GIF" },
    ) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("GIFs", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                IconButton(onClick = ca.closeGifs) { Icon(KinoIcons.close, "Close") }
            }
            Column(Modifier.padding(end = 8.dp)) { GifSearch(g, ca) }
        }
    }
}

@Composable
private fun GifSearch(g: GifPickerState, ca: ChatActions) {
    TextField(
        value = g.query,
        onValueChange = ca.searchGifs,
        placeholder = { Text("Search GIPHY (trending when empty)") },
        leadingIcon = { Icon(KinoIcons.search, null) },
        singleLine = true,
        shape = RoundedCornerShape(24.dp),
        colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
        modifier = Modifier.fillMaxWidth(),
    )
    val status = if (g.loading) "Loading…" else g.message
    status?.let {
        Text(
            it, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodySmall,
            color = if (g.loading || it == "No GIFs found.") MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        )
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 200.dp).padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(g.results, key = { it.gif.url }) { r ->
            Box(
                Modifier.height(88.dp).clip(RoundedCornerShape(8.dp))
                    .clickable(onClickLabel = "Send") { ca.sendGif(r.gif) },
            ) {
                GifImage(r.previewUrl, r.gif.title ?: "GIF", Modifier.fillMaxSize(), ContentScale.Crop)
            }
        }
    }
    Text(
        "Powered by GIPHY", Modifier.fillMaxWidth().padding(top = 4.dp),
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End,
    )
}
