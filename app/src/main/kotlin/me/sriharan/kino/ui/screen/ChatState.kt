package me.sriharan.kino.ui.screen

import me.sriharan.kino.core.chat.EmojiCatalog
import me.sriharan.kino.core.chat.GifResult
import me.sriharan.kino.core.chat.Reactions
import me.sriharan.kino.core.protocol.ChatMessage
import me.sriharan.kino.core.protocol.Gif
import me.sriharan.kino.core.protocol.Reaction

/**
 * What the chat shows beyond the messages themselves (wiki Reference-Chat-and-Notices): who may send, whose chat is
 * quiet here, the unread count, the pop-ups and reactions over the video, the in-chat notice and the GIF picker. Plain
 * values, so it renders with sample data; [ChatModel] keeps it for a live screen.
 */
data class ChatUiState(
    /** `chat.send`, `chat.gif` and `chat.react` (§3.3). */
    val canSend: Boolean = true,
    val canGif: Boolean = true,
    val canReact: Boolean = true,
    /** A moderator's chat-mute (`self.muted`): nothing can be sent, the theatre enforces it (§3.3). */
    val muted: Boolean = false,
    /** Viewer id → "mute" or "hide", on this device only (§8). */
    val quiet: Map<String, String> = emptyMap(),
    val unread: Int = 0,
    /** Oldest first, newest at the bottom of the stack (§7.2). */
    val pops: List<ChatPop> = emptyList(),
    val reactions: List<FloatingReaction> = emptyList(),
    /** A red line under the reactions after a chat action fails (web, §12.3). */
    val notice: String? = null,
    /** This build has a GIPHY key: the GIF button shows (§5). Without one, pasted and received GIFs still work. */
    val gifSearch: Boolean = true,
    /** Null while the picker is closed. */
    val gifs: GifPickerState? = null,
    /** Times as the phone's 12/24-hour setting says (the web follows the locale, §2.6). */
    val is24Hour: Boolean = true,
    /** The quick bar (§6.2): the 8 this profile sends most, filled with the legacy 8; worked out on entering and after a picker pick. */
    val quickBar: List<String> = Reactions.LEGACY,
    /** The theatre lists `react.emoji`: any single emoji may be sent, and More reactions opens the picker. */
    val anyEmoji: Boolean = false,
    /** Null while the emoji picker is closed. */
    val emoji: EmojiPickerState? = null,
)

/**
 * The emoji picker (§6.2): the list once read ([catalog], null while it loads), the search, and the skin tone
 * (0 none, 1–5 light to dark, kept per profile).
 */
data class EmojiPickerState(
    val catalog: EmojiCatalog? = null,
    val query: String = "",
    val tone: Int = 0,
)

/** A message popped up over the video; [key] is unique per pop-up. */
data class ChatPop(val key: Long, val message: ChatMessage)

/** A reaction in flight; [spot] (0–1) picks where along the bottom of the video it rises. */
data class FloatingReaction(val key: Long, val reaction: Reaction, val spot: Float)

/** The GIF picker (§5.2). [message] is "No GIFs found." or an error. */
data class GifPickerState(
    val query: String = "",
    val loading: Boolean = false,
    val results: List<GifResult> = emptyList(),
    val message: String? = null,
)

/** What the chat can do. Every one has a default, so screens and tests pass only what they use. */
class ChatActions(
    val react: (String) -> Unit = {},
    /** Mute ("mute"), hide ("hide") or undo (null) someone's chat on this device. */
    val setQuiet: (viewerId: String, quiet: String?) -> Unit = { _, _ -> },
    /** "Show them": everyone hidden in this screen is shown again. */
    val showAllHidden: () -> Unit = {},
    /** The Chat tab is (or stops being) what the reader sees: no pop-ups and no unread count meanwhile. */
    val inView: (Boolean) -> Unit = {},
    /** A pop-up was tapped: clear them all and the unread count (the screen opens the Chat tab). */
    val openChat: () -> Unit = {},
    val openGifs: () -> Unit = {},
    val closeGifs: () -> Unit = {},
    val searchGifs: (String) -> Unit = {},
    val sendGif: (Gif) -> Unit = {},
    /** More reactions: opens or closes the emoji picker. */
    val openEmoji: () -> Unit = {},
    val closeEmoji: () -> Unit = {},
    val searchEmoji: (String) -> Unit = {},
    val setTone: (Int) -> Unit = {},
    /** A pick in the picker: sends it, counts it, closes the picker and works out the quick bar again. */
    val pickEmoji: (String) -> Unit = {},
)
