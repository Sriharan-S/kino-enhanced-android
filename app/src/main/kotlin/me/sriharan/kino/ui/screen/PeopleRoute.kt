package me.sriharan.kino.ui.screen

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.sriharan.kino.core.ScreenSession
import me.sriharan.kino.core.SessionEvent
import me.sriharan.kino.core.protocol.CoHostInfo
import me.sriharan.kino.core.protocol.ReadyCheck
import me.sriharan.kino.core.protocol.Role
import me.sriharan.kino.ui.sentence

/** What [ScreenRoute] needs for the people, roles and settings pages, collected from the session. */
class PeopleState(
    val roles: List<Role>,
    val coHosts: List<CoHostInfo>,
    val ready: ReadyCheck?,
    val hold: List<String>?,
    val theatreNowMs: Double,
    val error: String?,
    val actions: PeopleActions,
)

/** How long after an action a theatre rejection is shown as its answer (the web's 4 s). */
private const val ERROR_WINDOW_MS = 4000L

@Composable
fun rememberPeople(s: ScreenSession): PeopleState {
    val scope = rememberCoroutineScope()
    val roles by s.roles.collectAsStateWithLifecycle()
    val coHosts by s.coHosts.collectAsStateWithLifecycle()
    val ready by s.ready.collectAsStateWithLifecycle()
    val hold by s.hold.collectAsStateWithLifecycle()
    var error by remember(s) { mutableStateOf<String?>(null) }
    var actedAt by remember(s) { mutableLongStateOf(Long.MIN_VALUE / 2) }
    var now by remember(s) { mutableDoubleStateOf(s.clock.theatreNowMs) }

    // A rejection that answers one of these actions shows where the user is looking (§8.2, C-19.6).
    LaunchedEffect(s) {
        s.events.collect { e ->
            if (e is SessionEvent.Error && SystemClock.elapsedRealtime() - actedAt < ERROR_WINDOW_MS) error = sentence(e.error.message)
        }
    }
    // The ready check's countdown, 4 times a second while one is open.
    val open = ready?.done == false
    LaunchedEffect(s, open) {
        now = s.clock.theatreNowMs
        while (open) {
            delay(250)
            now = s.clock.theatreNowMs
        }
    }

    val actions = remember(s) {
        fun act(block: suspend ScreenSession.() -> Unit) {
            actedAt = SystemClock.elapsedRealtime()
            error = null
            scope.launch { runCatching { s.block() } }
        }
        PeopleActions(
            mute = { v, m -> act { mute(v, m) } },
            kick = { v -> act { kick(v) } },
            ban = { v -> act { ban(v) } },
            setCoHost = { v, on -> act { setCoHost(v, on) } },
            moveCoHost = { v, d -> act { moveCoHost(v, d) } },
            transferHost = { v -> act { transferHost(v) } },
            assignRole = { v, r, on -> act { assignRole(v, r, on) } },
            setOverrides = { v, allow, deny -> act { setOverrides(v, allow, deny) } },
            createRole = { name, colour, perms, position -> act { createRole(name, colour, perms, position) } },
            updateRole = { id, perms, details -> act { updateRole(id, perms, details) } },
            deleteRole = { id -> act { deleteRole(id) } },
            saveSettings = { c ->
                act {
                    // One settings.update with what changed; auto-advance and buffering on their own, as Windows.
                    if (c.hasScreenFields) updateSettings(c.name, c.isPrivate, c.password, c.hidden, c.maxViewers, c.showDevices, c.showNowPlaying, c.youtubeQuality)
                    c.autoAdvance?.let { setAutoAdvance(it) }
                    c.waitForEveryone?.let { setBufferingPolicy(it) }
                }
            },
            regenerateCode = { act { regenerateCode() } },
            closeScreen = { act { closeScreen() } },
            startReadyCheck = { act { startReadyCheck() } },
            answerReady = { id, r -> act { answerReady(id, r) } },
            releaseHold = { act { releaseHold() } },
            removeItem = { id -> act { removeItem(id) } },
            moveItem = { id, to -> act { moveItem(id, to) } },
            dismissError = { error = null },
        )
    }
    return PeopleState(roles, coHosts, ready, hold, now, error, actions)
}
