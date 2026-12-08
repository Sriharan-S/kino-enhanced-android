package me.sriharan.kino

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import me.sriharan.kino.ui.lobby.AloneActions
import me.sriharan.kino.ui.lobby.AloneUiState
import me.sriharan.kino.ui.lobby.LobbyActions
import me.sriharan.kino.ui.lobby.LobbyScreen
import me.sriharan.kino.ui.lobby.LobbyViewModel
import me.sriharan.kino.ui.lobby.UpdateActions
import me.sriharan.kino.ui.screen.ScreenController
import me.sriharan.kino.ui.screen.ScreenRoute
import me.sriharan.kino.ui.solo.SoloRoute
import me.sriharan.kino.ui.theme.KinoTheme

class MainActivity : ComponentActivity() {
    /** An invite link this activity was opened with (kino://join/… or the invite page), until the lobby takes it. */
    private val invites = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) invites.value = intent?.dataString
        (application as KinoApplication).updates.start()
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
    val updates = app.updates
    val updateState by updates.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // The update dialog offers itself only in the lobby (wiki Reference-Lobby-and-Screens §17).
    val inLobby = session == null
    LaunchedEffect(inLobby) { updates.setInLobby(inLobby) }
    // Back from Android's "Install unknown apps" page: the update carries on if it was allowed.
    LifecycleResumeEffect(updates) {
        updates.resumed()
        onPauseOrDispose {}
    }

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

    // Watch alone (wiki Reference-Playlist-and-Media §15): Open a file plays it here, outside any screen.
    val solo by controller.solo.collectAsStateWithLifecycle()
    val openAlone = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) controller.openAlone(uri)
    }
    val s = session
    if (s != null) {
        ScreenRoute(controller, s)
        return
    }
    if (solo?.shown == true) {
        SoloRoute(controller) { openAlone.launch(arrayOf("video/*", "audio/*")) }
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
        updateState,
        UpdateActions(
            check = updates::checkNow,
            offer = updates::offer,
            updateNow = updates::updateNow,
            skip = updates::skip,
            close = updates::closeDialog,
            cancel = updates::cancelDownload,
            openSettings = { openInstallSettings(context) },
            dismissNotice = updates::dismissNotice,
        ),
        AloneUiState(solo?.title, solo?.isFile == true),
        AloneActions(
            openFile = { openAlone.launch(arrayOf("video/*", "audio/*")) },
            playLink = controller::playLinkAlone,
            backToVideo = controller::backToVideo,
            close = controller::closeAlone,
        ),
    )
}

/** Android's "Install unknown apps" page for Kino (the app's details page where a device has none). */
private fun openInstallSettings(context: Context) {
    val uri = "package:${context.packageName}".toUri()
    try {
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, uri))
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri))
    }
}
