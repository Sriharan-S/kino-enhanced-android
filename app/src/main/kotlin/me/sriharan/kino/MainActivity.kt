package me.sriharan.kino

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import me.sriharan.kino.ui.lobby.LobbyActions
import me.sriharan.kino.ui.lobby.LobbyScreen
import me.sriharan.kino.ui.lobby.LobbyViewModel
import me.sriharan.kino.ui.screen.ScreenController
import me.sriharan.kino.ui.screen.ScreenRoute
import me.sriharan.kino.ui.theme.KinoTheme

class MainActivity : ComponentActivity() {
    /** An invite link this activity was opened with (kino://join/… or the invite page), until the lobby takes it. */
    private val invites = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) invites.value = intent?.dataString
        setContent { KinoTheme { KinoApp(application as KinoApplication, invites) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        invites.value = intent.dataString
    }
}

/** The app's root: the screen while in one, else the lobby. */
@Composable
fun KinoApp(app: KinoApplication, invites: MutableStateFlow<String?> = MutableStateFlow(null)) {
    val controller: ScreenController = viewModel(factory = viewModelFactory { initializer { ScreenController(app) } })
    val lobby: LobbyViewModel = viewModel(
        factory = viewModelFactory { initializer { LobbyViewModel(app.http, app.prefs, app.kinoDir, controller) } },
    )
    val session by controller.session.collectAsStateWithLifecycle()

    // A screen that ends (kicked, closed, a reconnect that gave up) returns to the lobby with the reason (C-19.2).
    LaunchedEffect(controller) { controller.ended.collect { lobby.showMessage(it) } }
    // An invite from outside: join it (leaving any current screen), as Windows does with kino:// (§9.3).
    LaunchedEffect(lobby) {
        invites.collect { link ->
            if (link != null) {
                invites.value = null
                lobby.openInvite(link)
            }
        }
    }

    val s = session
    if (s != null) {
        ScreenRoute(controller, s)
        return
    }
    val state by lobby.state.collectAsStateWithLifecycle()
    // The lobby refreshes every 15 s only while it is on screen (wiki Reference-Lobby-and-Screens §3.3).
    LifecycleResumeEffect(lobby) {
        lobby.startAutoRefresh()
        onPauseOrDispose { lobby.stopAutoRefresh() }
    }
    LobbyScreen(
        state,
        LobbyActions(
            setQuery = lobby::setQuery,
            refresh = lobby::refreshNow,
            join = lobby::joinFromText,
            joinEntry = lobby::joinEntry,
            setName = lobby::setName,
            dismissMessage = lobby::dismissMessage,
            submitPassword = lobby::submitPassword,
            cancelPassword = lobby::cancelPassword,
            create = { form -> lobby.create(form.request(), form.theatreId) },
        ),
    )
}
