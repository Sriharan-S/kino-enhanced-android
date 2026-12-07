package me.sriharan.kino

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import me.sriharan.kino.core.net.ResolvedScreen
import me.sriharan.kino.core.net.TheatreApi
import me.sriharan.kino.core.net.TheatreEntry
import me.sriharan.kino.core.protocol.CreateScreenRequest
import me.sriharan.kino.ui.lobby.LobbyActions
import me.sriharan.kino.ui.lobby.LobbyScreen
import me.sriharan.kino.ui.lobby.LobbyViewModel
import me.sriharan.kino.ui.lobby.SessionStarter
import me.sriharan.kino.ui.theme.KinoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { KinoTheme { KinoApp(application as KinoApplication) } }
    }
}

/** Until the screen session is ported, joining and creating say so. */
private object NotYetStarter : SessionStarter {
    override suspend fun join(found: ResolvedScreen, name: String, password: String?) =
        throw UnsupportedOperationException("Found “${found.screen.name}” on ${found.theatre.name}. Joining comes in the next build.")

    override suspend fun create(api: TheatreApi, theatre: TheatreEntry, req: CreateScreenRequest, name: String) =
        throw UnsupportedOperationException("Creating screens comes in the next build.")
}

/** The app's root: the lobby for now; the screen comes with the session. */
@Composable
fun KinoApp(app: KinoApplication) {
    val lobby: LobbyViewModel = viewModel(
        factory = viewModelFactory { initializer { LobbyViewModel(app.http, app.prefs, app.kinoDir, NotYetStarter) } },
    )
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
