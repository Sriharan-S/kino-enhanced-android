package me.sriharan.kino.ui.lobby

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.sriharan.kino.core.InviteLink
import me.sriharan.kino.core.identity.Profiles
import me.sriharan.kino.core.lobby.LobbyEntry
import me.sriharan.kino.core.lobby.LobbyQuery
import me.sriharan.kino.core.lobby.LobbyView
import me.sriharan.kino.core.lobby.TheatreStatus
import me.sriharan.kino.core.net.ResolvedScreen
import me.sriharan.kino.core.net.TheatreApi
import me.sriharan.kino.core.net.TheatreDirectory
import me.sriharan.kino.core.net.TheatreEntry
import me.sriharan.kino.core.net.TheatreException
import me.sriharan.kino.core.net.TheatreLobby
import me.sriharan.kino.core.net.TheatreNetwork
import me.sriharan.kino.core.net.TheatreProbe
import me.sriharan.kino.core.protocol.CreateScreenRequest
import me.sriharan.kino.core.protocol.ProtocolInfo
import me.sriharan.kino.data.LocalPrefs
import me.sriharan.kino.ui.friendlyError
import okhttp3.OkHttpClient
import java.io.File

/** Starts a session (the screen session, once joined or created). The lobby only finds the screen and asks. */
interface SessionStarter {
    suspend fun join(found: ResolvedScreen, name: String, password: String?)
    suspend fun create(api: TheatreApi, theatre: TheatreEntry, req: CreateScreenRequest, name: String)

    /**
     * Already in that screen? Matched by the screen's id, never by code: the code a viewer without `screen.invite` has
     * may be a retired one (C-6.11, protocol §4.5).
     */
    fun isIn(theatreId: String, screenId: String): Boolean = false
}

/** A private screen waiting for its password (wiki Reference-Lobby-and-Screens §9.2). */
data class PasswordPrompt(val found: ResolvedScreen, val error: String? = null)

data class LobbyUiState(
    /** Null until the theatre list is loaded. */
    val theatres: List<TheatreEntry>? = null,
    /** Latest probe per theatre id. */
    val probes: Map<String, TheatreProbe> = emptyMap(),
    /** Null until the first lobby fetch returns. */
    val lobbies: List<TheatreLobby>? = null,
    val query: LobbyQuery = LobbyQuery(),
    val name: String = "",
    /** The message card: join errors, end-of-session reasons. */
    val message: String? = null,
    /** The busy card: "Looking for CODE…", "Joining <name>…" (an invite opened from outside). */
    val busy: String? = null,
    /**
     * What a button is doing (Windows 0.6.1): a screen row's key ("Joining…" on its Join), [JOIN_CARD] (the code's
     * Join) or [CREATE] (Create a screen). The other Join buttons wait meanwhile.
     */
    val working: String? = null,
    /** Why joining a row failed, under that row (row key → reason), until it is tried again. */
    val rowErrors: Map<String, String> = emptyMap(),
    val password: PasswordPrompt? = null,
    val refreshing: Boolean = false,
    /** The profile in use and the profiles on this phone (C-3.9); filled in by the app's root, not the view model. */
    val profile: String = Profiles.DEFAULT,
    val profiles: List<String> = listOf(Profiles.DEFAULT),
    /** The last screen created here: Create a screen starts from its name and visibility (docs §13.9). */
    val lastScreenName: String = "",
    val lastScreenPrivate: Boolean = false,
) {
    /** Windows: the latest probe RTT of a usable theatre, else that theatre's last /lobby request time. */
    private val pings: Map<String, Double>
        get() = probes.values.filter { it.usable && it.rttMs != null }.associate { it.theatre.id to it.rttMs!! }

    val entries: List<LobbyEntry> get() = lobbies?.let { LobbyView.apply(LobbyView.merge(it, pings), query) } ?: emptyList()
    val statuses: List<TheatreStatus> get() = lobbies?.let { LobbyView.statuses(it, pings) } ?: emptyList()
    val filtered: Boolean get() = query.search.isNotBlank() || query.theatreId != null || query.visibility != LobbyQuery().visibility

    /** Every theatre probed, none usable. */
    val noneUsable: Boolean get() = theatres != null && theatres.isNotEmpty() && probes.size == theatres.size && probes.values.none { it.usable }
    val fastest: TheatreProbe? get() = TheatreNetwork.fastest(probes.values)

    /** The probe's problem for the create dialog and the theatre chips, as the web words it. */
    fun problem(theatre: TheatreEntry): String? {
        val p = probes[theatre.id] ?: return null
        val info = p.info ?: return if (p.failure != null) "unavailable (${p.failure})" else "unavailable"
        return when {
            info.minProtocol > ProtocolInfo.VERSION -> "needs a newer version of Kino (update the app)"
            info.protocol < ProtocolInfo.VERSION -> "out of date (runs an older protocol)"
            info.status != "ok" -> "unavailable (${info.status})"
            else -> null
        }
    }
}

/** The lobby (wiki Reference-Lobby-and-Screens §3 to §9): theatres, screens, join and create. */
class LobbyViewModel(
    private val http: OkHttpClient,
    private val prefs: LocalPrefs,
    private val dataDir: File,
    private val starter: SessionStarter,
    /** A theatre refused this version (C-19.5): the updater offers the update. */
    private val updateRequired: () -> Unit = {},
) : ViewModel() {
    private val _state = MutableStateFlow(LobbyUiState(name = prefs.displayName ?: "", lastScreenName = prefs.lastScreenName ?: "", lastScreenPrivate = prefs.lastScreenPrivate))
    val state: StateFlow<LobbyUiState> = _state.asStateFlow()

    private var network: TheatreNetwork? = null
    private var lastProbeAt = 0L
    private var refreshJob: Job? = null

    /** An invite opened before the theatre list loaded; joined once it has. */
    private var pendingInvite: InviteLink? = null

    /** An invite opened from outside the app (kino:// or the invite page). Returns false if it isn't one. */
    fun openInvite(text: String): Boolean {
        val link = InviteLink.tryParse(text) ?: return false
        if (network == null) pendingInvite = link else viewModelScope.launch { joinInvite(link) }
        return true
    }

    init {
        viewModelScope.launch {
            val list = TheatreDirectory.load(http, listOf(TheatreDirectory.defaultUrl, TheatreDirectory.fallbackUrl), TheatreDirectory.defaultCacheFile(dataDir))
            network = TheatreNetwork(list.theatres, http)
            _state.update { it.copy(theatres = list.theatres) }
            pendingInvite?.let { link ->
                pendingInvite = null
                joinInvite(link)
            }
            refresh(probe = true)
        }
    }

    /** The lobby is shown: refresh now (probing if no ping is known yet), then the lobby every 15 s (§3.3). */
    fun startAutoRefresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            if (network != null) refresh(probe = _state.value.probes.isEmpty())
            while (true) {
                delay(AUTO_REFRESH_MS)
                refresh(probe = false)
            }
        }
    }

    fun stopAutoRefresh() {
        refreshJob?.cancel()
        refreshJob = null
    }

    /** Refresh button: probe and lobby. Overlapping refreshes are skipped. */
    fun refreshNow() {
        viewModelScope.launch { refresh(probe = true) }
    }

    private suspend fun refresh(probe: Boolean) {
        val net = network ?: return
        if (_state.value.refreshing) return
        _state.update { it.copy(refreshing = true) }
        try {
            val probes = if (probe) viewModelScope.async { net.probeAll() } else null
            val lobbies = net.lobbyAll()
            val p = probes?.await()
            if (p != null) lastProbeAt = System.currentTimeMillis()
            _state.update { s ->
                s.copy(lobbies = lobbies, probes = p?.associateBy { it.theatre.id } ?: s.probes)
            }
        } finally {
            _state.update { it.copy(refreshing = false) }
        }
    }

    fun setQuery(q: LobbyQuery) = _state.update { it.copy(query = q) }

    fun setName(name: String) {
        prefs.displayName = name
        _state.update { it.copy(name = prefs.displayName ?: "") }
    }

    /** Back in the lobby: the name may have changed in the screen (Change name…, C-3.2). */
    fun reloadName() = _state.update { it.copy(name = prefs.displayName ?: "") }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    fun showMessage(text: String) = _state.update { it.copy(message = text) }

    /** Join button or Enter: an invite link joins that screen; a code is looked up on every theatre (§9.1). */
    fun joinFromText(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return showMessage("Enter a screen code.")
        if (_state.value.working != null) return
        val link = InviteLink.tryParse(t)
        viewModelScope.launch {
            working(JOIN_CARD) { if (link != null) joinInvite(link) else joinByCode(InviteLink.normaliseCode(t)) }
        }
    }

    /**
     * A row's Join (Windows 0.6.1): resolve on that theatre; its button shows a spinner and "Joining…" (the other Join
     * buttons wait), and why it failed (full, closed, unreachable, refused) shows under that row.
     */
    fun joinEntry(e: LobbyEntry) {
        if (_state.value.working != null) return
        if (e.isFull) return rowError(e.key, "“${e.screen.name}” is full.")
        val net = network ?: return
        viewModelScope.launch {
            working(e.key) {
                busy("Looking for ${e.screen.code}…") {
                    val screen = net.api(e.theatre).resolve(e.screen.code)
                    if (screen == null) {
                        rowError(e.key, "“${e.screen.name}” has closed.")
                        refresh(probe = false)
                    } else {
                        beginJoin(ResolvedScreen(net.api(e.theatre), e.theatre, screen))
                    }
                }
            }
        }
    }

    private fun rowError(key: String, text: String) = _state.update { it.copy(rowErrors = it.rowErrors + (key to text)) }

    /** While [block] runs, [what]'s button shows its spinner and no busy card shows; a failure goes under a row. */
    private suspend fun working(what: String, block: suspend () -> Unit) {
        _state.update { it.copy(working = what, rowErrors = it.rowErrors - what, message = null) }
        try {
            block()
        } finally {
            _state.update { it.copy(working = null) }
        }
    }

    private suspend fun joinByCode(code: String) {
        val net = network ?: return showMessage("The theatre list is still loading.")
        busy("Looking for $code…") {
            val (found, unreachable) = net.resolve(code)
            when {
                found != null -> beginJoin(found)
                unreachable > 0 -> showMessage(
                    "No screen with code $code ($unreachable theatre${if (unreachable == 1) " is" else "s are"} unreachable, so it may be there).",
                )
                else -> showMessage("No screen with code $code.")
            }
        }
    }

    /** An invite names its theatre; one not in the list is looked for everywhere (§9.3). */
    private suspend fun joinInvite(link: InviteLink) {
        val net = network ?: return showMessage("The theatre list is still loading.")
        val theatre = net.theatres.firstOrNull { it.id == link.theatreId } ?: return joinByCode(link.code)
        busy("Looking for ${link.code}…") {
            val screen = net.api(theatre).resolve(link.code)
            if (screen == null) showMessage("That invite has expired: there's no screen ${link.code} on ${theatre.name}.")
            else beginJoin(ResolvedScreen(net.api(theatre), theatre, screen))
        }
    }

    /** Public screens join straight away; private ones ask for the password, unless this device is a member (§9.5). */
    private suspend fun beginJoin(found: ResolvedScreen) {
        // An invite to the screen you're in (opened from another app): stay, as Windows does, rather than rejoin.
        if (starter.isIn(found.theatre.id, found.screen.screenId)) return
        if (!found.screen.requiresPassword) {
            join(found, null)
            return
        }
        // Joined before (or created here): the theatre lets members back in without the password (C-6.8). If it
        // doesn't any more, ask for it as usual; any other failure is shown.
        if (prefs.isMember(found.screen.screenId) && join(found, null, askOnWrongPassword = true) != JoinOutcome.WRONG_PASSWORD) return
        _state.update { it.copy(password = PasswordPrompt(found)) }
    }

    fun submitPassword(password: String) {
        val prompt = _state.value.password ?: return
        if (password.trim().isEmpty()) return _state.update { it.copy(password = prompt.copy(error = "Enter the password.")) }
        viewModelScope.launch { join(prompt.found, password) }
    }

    fun cancelPassword() = _state.update { it.copy(password = null) }

    private enum class JoinOutcome { OK, WRONG_PASSWORD, FAILED }

    private suspend fun join(found: ResolvedScreen, password: String?, askOnWrongPassword: Boolean = false): JoinOutcome {
        var outcome = JoinOutcome.FAILED
        busy("Joining ${found.screen.name}…") {
            try {
                starter.join(found, displayName(), password)
                prefs.rememberScreen(found.screen.screenId)
                _state.update { it.copy(password = null) }
                outcome = JoinOutcome.OK
            } catch (e: TheatreException) {
                when {
                    e.code == "wrong_password" && askOnWrongPassword -> outcome = JoinOutcome.WRONG_PASSWORD // prompt next
                    e.code == "wrong_password" && _state.value.password != null ->
                        _state.update { it.copy(password = it.password?.copy(error = "Wrong password.")) }
                    else -> throw e
                }
            }
        }
        return outcome
    }

    /** The create dialog's Create (§7.2): the chosen theatre, or the fastest usable one. */
    fun create(req: CreateScreenRequest, theatreId: String?) {
        val net = network ?: return showMessage("The theatre list is still loading.")
        if (_state.value.working != null) return
        viewModelScope.launch {
            working(CREATE) {
            busy("Creating your screen…") {
                if (System.currentTimeMillis() - lastProbeAt > REPROBE_MS) refresh(probe = true)
                val s = _state.value
                val theatre = if (theatreId != null) net.theatres.first { it.id == theatreId } else s.fastest?.theatre
                if (theatre == null) return@busy showMessage("No theatre is reachable right now.")
                s.problem(theatre)?.let { return@busy showMessage("${theatre.name} is unavailable right now ($it).") }
                starter.create(net.api(theatre), theatre, req, displayName())
                prefs.lastScreenName = req.name
                prefs.lastScreenPrivate = req.visibility == "private"
                _state.update { it.copy(lastScreenName = req.name, lastScreenPrivate = req.visibility == "private") }
            }
            }
        }
    }

    /** An empty name joins as "Viewer" (not saved), as on Windows. */
    private fun displayName(): String = prefs.displayName ?: "Viewer"

    /**
     * Runs [block] with the busy card (an invite opened from outside), or, while a button is [LobbyUiState.working],
     * with that button's spinner instead. A failure is the message card's, or that row's.
     */
    private suspend fun busy(text: String, block: suspend () -> Unit) {
        val button = _state.value.working
        if (button == null) _state.update { it.copy(busy = text, message = null) }
        try {
            block()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val why = friendlyError(e)
            if (button != null && button != JOIN_CARD && button != CREATE) rowError(button, why) else showMessage(why)
            if (e is TheatreException && e.code == "update_required") updateRequired()
        } finally {
            if (button == null) _state.update { it.copy(busy = null) }
        }
    }

    companion object {
        /** [LobbyUiState.working] for the Join card's button and for Create a screen. */
        const val JOIN_CARD = "join-card"
        const val CREATE = "create"
        const val AUTO_REFRESH_MS = 15_000L
        const val REPROBE_MS = 60_000L
    }
}
