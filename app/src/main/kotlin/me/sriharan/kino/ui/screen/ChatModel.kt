package me.sriharan.kino.ui.screen

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import me.sriharan.kino.core.ScreenSession
import me.sriharan.kino.core.SessionEvent
import me.sriharan.kino.core.chat.ChatRules
import me.sriharan.kino.core.chat.GiphyClient
import me.sriharan.kino.core.chat.GiphyKeyRejectedException
import me.sriharan.kino.core.net.HttpStatusException
import me.sriharan.kino.core.protocol.ChatMessage
import me.sriharan.kino.core.protocol.Gif
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.core.protocol.Reaction
import me.sriharan.kino.core.protocol.ServerError
import me.sriharan.kino.core.protocol.ViewerInfo
import me.sriharan.kino.data.ChatPrefs
import me.sriharan.kino.ui.sentence
import okhttp3.OkHttpClient
import java.io.IOException
import kotlin.random.Random

/**
 * The chat of one live screen beyond its message list (wiki Reference-Chat-and-Notices §2–§8, §12.3): sending, the
 * unread count, pop-ups and reactions over the video, muting or hiding people on this device, the in-chat notice and
 * GIF search. Lives as long as the session; [run] collects it while the screen is shown.
 *
 * [giphyKey] is the build's GIPHY key (`BuildConfig.GIPHY_API_KEY`, from the `GIPHY_API_KEY` repository secret);
 * without one there is no GIF search, and pasted or received GIFs work as ever.
 */
class ChatModel(
    private val s: ScreenSession,
    private val prefs: ChatPrefs,
    private val http: OkHttpClient,
    private val scope: CoroutineScope,
    private val giphyKey: String?,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    private val screenId = s.screenId
    private val _state = MutableStateFlow(ChatUiState(quiet = prefs.quiet.forScreen(screenId), gifSearch = !giphyKey.isNullOrBlank()))
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private var inView = false
    private var nextKey = 0L
    private var lastChatAction = Long.MIN_VALUE / 2
    private var gifJob: Job? = null
    private var noticeJob: Job? = null

    val actions = ChatActions(
        react = ::react,
        setQuiet = ::setQuiet,
        showAllHidden = ::showAllHidden,
        inView = ::setInView,
        openChat = ::openChat,
        openGifs = ::openGifs,
        closeGifs = ::closeGifs,
        searchGifs = ::searchGifs,
        sendGif = ::sendGif,
    )

    /** Follows the session: permissions and chat-mute, live messages, reactions and errors. */
    suspend fun run(): Unit = coroutineScope {
        launch { s.self.collect(::onSelf) }
        s.events.collect { e ->
            when (e) {
                is SessionEvent.ChatReceived -> onMessage(e.message)
                is SessionEvent.ReactionReceived -> onReaction(e.reaction)
                is SessionEvent.Error -> onError(e.error)
                else -> Unit
            }
        }
    }

    private fun onSelf(self: ViewerInfo?) = _state.update {
        it.copy(
            canSend = self?.can(Permissions.CHAT_SEND) == true,
            canGif = self?.can(Permissions.CHAT_GIF) == true,
            canReact = self?.can(Permissions.CHAT_REACT) == true,
            muted = self?.muted == true,
        )
    }

    // ---- Live messages, pop-ups and reactions ----------------------------------------------------

    private fun onMessage(m: ChatMessage) {
        val self = s.self.value?.id
        val quiet = prefs.quiet.quietOf(screenId, m.from)
        if (ChatRules.countsUnread(m, self, quiet, inView)) _state.update { it.copy(unread = it.unread + 1) }
        if (!ChatRules.pops(m, self, quiet, inView)) return
        val pop = ChatPop(nextKey++, m)
        _state.update { it.copy(pops = (it.pops + pop).takeLast(ChatRules.MAX_POPS)) }
        scope.launch {
            delay(if (m.gif != null) ChatRules.POP_GIF_MS else ChatRules.POP_TEXT_MS)
            _state.update { st -> st.copy(pops = st.pops.filter { it.key != pop.key }) }
        }
    }

    /** Someone you hid: not shown. Muted pop-ups still show reactions (§6.1). */
    private fun onReaction(r: Reaction) {
        if (prefs.quiet.hidden(screenId, r.from)) return
        val f = FloatingReaction(nextKey++, r, Random.nextFloat())
        _state.update { it.copy(reactions = (it.reactions + f).takeLast(ChatRules.MAX_REACTIONS)) }
        scope.launch {
            delay(ChatRules.REACTION_MS)
            _state.update { st -> st.copy(reactions = st.reactions.filter { it.key != f.key }) }
        }
    }

    /** An error within 3 s of a chat action shows under the reactions for 4 s (web, §12.3). */
    private fun onError(e: ServerError) {
        if (clock() - lastChatAction > ChatRules.NOTICE_WINDOW_MS) return
        val text = if (e.code == "rate_limited") "Slow down a little." else sentence(e.message.ifBlank { e.code })
        _state.update { it.copy(notice = text) }
        noticeJob?.cancel()
        noticeJob = scope.launch {
            delay(ChatRules.NOTICE_MS)
            _state.update { it.copy(notice = null) }
        }
    }

    private fun setInView(visible: Boolean) {
        inView = visible
        if (visible) _state.update { it.copy(unread = 0) }
    }

    private fun openChat() = _state.update { it.copy(pops = emptyList(), unread = 0) }

    // ---- Sending ---------------------------------------------------------------------------------

    /**
     * Cleans the text as the theatre does and sends nothing when it's empty (web, §2.3); a message that is one allowed
     * GIF link is sent as a GIF when GIFs are allowed (§5.3). The theatre echoes it back; nothing is shown before.
     */
    fun send(text: String) {
        val t = ChatRules.clean(text)
        if (t.isEmpty()) return
        lastChatAction = clock()
        scope.launch {
            runCatching {
                if (ChatRules.isGifLink(t) && s.can(Permissions.CHAT_GIF)) s.sendGif(ChatRules.gifFromLink(t)) else s.sendChat(t)
            }
        }
    }

    private fun react(emoji: String) {
        lastChatAction = clock()
        scope.launch { runCatching { s.react(emoji) } }
    }

    private fun sendGif(gif: Gif) {
        closeGifs()
        lastChatAction = clock()
        scope.launch { runCatching { s.sendGif(gif) } }
    }

    // ---- Mute or hide, only here (§8) -------------------------------------------------------------

    private fun setQuiet(viewerId: String, quiet: String?) {
        prefs.quiet.set(screenId, viewerId, quiet)
        prefs.saveQuiet()
        _state.update { st ->
            st.copy(
                quiet = prefs.quiet.forScreen(screenId),
                // Their pop-ups that are showing go at once.
                pops = if (quiet == null) st.pops else st.pops.filter { it.message.from != viewerId },
            )
        }
    }

    private fun showAllHidden() {
        prefs.quiet.showAllHidden(screenId)
        prefs.saveQuiet()
        _state.update { it.copy(quiet = prefs.quiet.forScreen(screenId)) }
    }

    // ---- GIF search (§5) --------------------------------------------------------------------------

    private fun openGifs() {
        _state.update { it.copy(gifs = GifPickerState()) }
        load("", debounce = false)
    }

    private fun closeGifs() {
        gifJob?.cancel()
        _state.update { it.copy(gifs = null) }
    }

    /** As the web: 350 ms after the last change, trending at once when the box is empty; the last search is cancelled. */
    private fun searchGifs(query: String) {
        _state.update { it.copy(gifs = it.gifs?.copy(query = query)) }
        load(query, debounce = query.isNotBlank())
    }

    private fun load(query: String, debounce: Boolean) {
        gifJob?.cancel()
        val key = giphyKey?.takeIf { it.isNotBlank() } ?: return
        gifJob = scope.launch {
            if (debounce) delay(350)
            setGifs { it.copy(loading = true, message = null) }
            val next = try {
                val results = GiphyClient(key, http).find(query)
                GifPickerState(query, false, results, if (results.isEmpty()) "No GIFs found." else null)
            } catch (_: GiphyKeyRejectedException) {
                // The build's key, so nothing the user can fix: as a failed search (§5.2).
                GifPickerState(query, false, emptyList(), UNAVAILABLE)
            } catch (e: HttpStatusException) {
                GifPickerState(query, false, emptyList(), "GIPHY search failed (${e.status}).")
            } catch (_: IOException) {
                GifPickerState(query, false, emptyList(), COULD_NOT_REACH)
            } catch (_: SerializationException) {
                GifPickerState(query, false, emptyList(), COULD_NOT_REACH)
            }
            // A newer query typed meanwhile wins (this one would have been cancelled; this keeps it so).
            setGifs { if (it.query == query) next else it }
        }
    }

    private inline fun setGifs(change: (GifPickerState) -> GifPickerState) =
        _state.update { st -> st.gifs?.let { st.copy(gifs = change(it)) } ?: st }

    private companion object {
        /** Windows' text for a network, timeout or JSON failure (§5.2). */
        const val COULD_NOT_REACH = "Couldn't reach GIPHY. You can paste a GIF link into the message box instead."

        /** GIPHY refused the build's key. */
        const val UNAVAILABLE = "GIF search isn't available right now. You can paste a GIF link into the message box instead."
    }
}
