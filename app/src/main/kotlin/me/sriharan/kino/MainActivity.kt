package me.sriharan.kino

import android.app.Activity
import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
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
import me.sriharan.kino.core.identity.Profiles
import me.sriharan.kino.core.media.Incoming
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
    /** What another app handed Kino (an invite, files, shared text), until the app's root takes it (C-13.6). */
    private val received = MutableStateFlow<Received?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as KinoApplication
        // A profile given at launch, as Windows' --profile (C-3.9): `adb shell am start -n me.sriharan.kino/.MainActivity
        // --es profile 2`. It stays in use until it is changed in the lobby.
        if (savedInstanceState == null) intent?.getStringExtra(EXTRA_PROFILE)?.let { app.profiles.use(it) }
        showProfileInRecents(this, app.profile)
        enableEdgeToEdge()
        if (savedInstanceState == null) received.value = Received.from(intent)
        (application as KinoApplication).updates.start()
        setContent { KinoTheme { KinoApp(application as KinoApplication, received) } }
    }

    // Kino is one task (singleTask): a share or "Open with" while it runs arrives here, in the running screen.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        received.value = Received.from(intent)
    }
}

/** The app's root: the screen while in one, else the lobby. */
@Composable
fun KinoApp(app: KinoApplication, received: MutableStateFlow<Received?> = MutableStateFlow(null)) {
    val controller: ScreenController = viewModel(factory = viewModelFactory { initializer { ScreenController(app) } })
    val lobby: LobbyViewModel = viewModel(
        factory = viewModelFactory { initializer { LobbyViewModel(app.http, app.prefs, app.kinoDir, controller, app.updates::updateRequired) } },
    )
    val session by controller.session.collectAsStateWithLifecycle()
    val updates = app.updates
    val updateState by updates.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // The update dialog offers itself only in the lobby (wiki Reference-Lobby-and-Screens §17).
    val inLobby = session == null
    LaunchedEffect(inLobby) {
        updates.setInLobby(inLobby)
        if (inLobby) lobby.reloadName() // Change name… in the screen saved a new one (C-3.2)
    }
    // Back from Android's "Install unknown apps" page: the update carries on if it was allowed.
    LifecycleResumeEffect(updates) {
        updates.resumed()
        onPauseOrDispose {}
    }

    // A screen that ends (kicked, closed, a reconnect that gave up) returns to the lobby with the reason (C-19.2).
    LaunchedEffect(controller) { controller.ended.collect { lobby.showMessage(it) } }
    // From another app (C-13.6): an invite joins (leaving any current screen), as Windows does with kino:// (§9.3);
    // files go to the screen as a drop does on Windows, or play alone; a shared link is added or played; shared text
    // with an invite in it joins.
    LaunchedEffect(lobby) {
        received.collect { r ->
            if (r == null) return@collect
            received.value = null
            when (r) {
                is Received.Invite -> lobby.openInvite(r.text)
                is Received.Files -> controller.receiveFiles(r.uris, lobby::showMessage)
                is Received.Text -> when (val t = Incoming.text(r.text)) {
                    is Incoming.Text.Invite -> lobby.openInvite("${t.link.theatreId}/${t.link.code}")
                    is Incoming.Text.Link -> controller.receiveLink(t.url, lobby::showMessage)
                    null -> if (controller.session.value != null) controller.say(Incoming.NOTHING_IN_TEXT) else lobby.showMessage(Incoming.NOTHING_IN_TEXT)
                }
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
        state.copy(profile = app.profile, profiles = app.profiles.all),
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
            switchProfile = { p -> (context as? Activity)?.let { switchProfile(it, app, p) } },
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
            whatsNew = updates::whatsNew,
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

/** The launch extra that picks a profile (C-3.9). */
const val EXTRA_PROFILE = "profile"

/**
 * Switches to [profile] (made if new) and starts Kino again in it: the activity, its screen controller and player are
 * replaced, so nothing of the old profile's identity or settings stays in use. Only offered in the lobby.
 */
fun switchProfile(activity: Activity, app: KinoApplication, profile: String) {
    if (!app.profiles.use(profile)) return
    activity.startActivity(Intent(activity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
}

/** Android's recent apps name the profile as Windows' title does: `Kino — <name>` (just `Kino` for the default). */
private fun showProfileInRecents(activity: Activity, profile: String) {
    if (profile == Profiles.DEFAULT) return
    val title = Profiles.title(profile)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        activity.setTaskDescription(ActivityManager.TaskDescription.Builder().setLabel(title).build())
    } else {
        @Suppress("DEPRECATION")
        activity.setTaskDescription(ActivityManager.TaskDescription(title))
    }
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
