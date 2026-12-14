package me.sriharan.kino.ui.app

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import me.sriharan.kino.KinoApplication
import me.sriharan.kino.Received
import me.sriharan.kino.core.media.Incoming
import me.sriharan.kino.openInstallSettings
import me.sriharan.kino.switchProfile
import me.sriharan.kino.ui.lobby.AboutPage
import me.sriharan.kino.ui.lobby.AloneActions
import me.sriharan.kino.ui.lobby.AloneUiState
import me.sriharan.kino.ui.lobby.LobbyActions
import me.sriharan.kino.ui.lobby.LobbyScreen
import me.sriharan.kino.ui.lobby.LobbyViewModel
import me.sriharan.kino.ui.lobby.UpdateActions
import me.sriharan.kino.ui.screen.PlayerRoute
import me.sriharan.kino.ui.screen.ScreenController
import me.sriharan.kino.ui.theme.Motion

/**
 * The app's root (wiki Reference-Android-Design §4): Navigation's three destinations, Lobby (the start), Player (a
 * screen, or what plays alone) and About. Where the app is follows the session ([AppDestination]); About is pushed by
 * the lobby's menu and popped by Back.
 */
@Composable
fun KinoApp(app: KinoApplication, received: MutableStateFlow<Received?> = MutableStateFlow(null)) {
    val controller: ScreenController = viewModel(factory = viewModelFactory { initializer { ScreenController(app) } })
    val lobby: LobbyViewModel = viewModel(
        factory = viewModelFactory { initializer { LobbyViewModel(app.http, app.prefs, app.kinoDir, controller, app.updates::updateRequired) } },
    )
    val session by controller.session.collectAsStateWithLifecycle()
    val updates = app.updates
    val updateState by updates.state.collectAsStateWithLifecycle()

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
                is Received.Files -> controller.receiveFiles(r.uris, lobby::showMessage, r.opened)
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
    val nav = rememberNavController()
    val destination = AppDestination.of(session != null, solo?.shown == true)
    LaunchedEffect(destination) {
        val onPlayer = nav.currentDestination?.hasRoute<PlayerDestination>() == true
        when (destination) {
            AppDestination.Player -> if (!onPlayer) nav.navigate(PlayerDestination) { popUpTo<LobbyDestination> { inclusive = false }; launchSingleTop = true }
            AppDestination.Lobby -> {
                // A moment's grace, checked again: alone becoming a screen passes through neither for an instant.
                kotlinx.coroutines.delay(150)
                val now = AppDestination.of(controller.session.value != null, controller.solo.value?.shown == true)
                if (onPlayer && now == AppDestination.Lobby) nav.popBackStack<LobbyDestination>(inclusive = false)
            }
        }
    }
    NavHost(
        nav, startDestination = LobbyDestination,
        enterTransition = { fadeIn(tween(Motion.FADE_MS)) }, exitTransition = { fadeOut(tween(Motion.FADE_MS)) },
        popEnterTransition = { fadeIn(tween(Motion.FADE_MS)) }, popExitTransition = { fadeOut(tween(Motion.FADE_MS)) },
    ) {
        composable<LobbyDestination> { LobbyRoute(app, lobby, controller, updates, openAlone = { openAlone.launch(arrayOf("video/*", "audio/*")) }, about = { nav.navigate(AboutDestination) }) }
        composable<PlayerDestination> { PlayerRoute(controller, lobby) { openAlone.launch(arrayOf("video/*", "audio/*")) } }
        composable<AboutDestination> { AboutPage(updateState.current.ifEmpty { "?" }) { nav.popBackStack() } }
    }
}

/** The lobby destination: collects the lobby's state and draws [LobbyScreen]. */
@Composable
private fun LobbyRoute(app: KinoApplication, lobby: LobbyViewModel, controller: ScreenController, updates: me.sriharan.kino.update.UpdateController, openAlone: () -> Unit, about: () -> Unit) {
    val context = LocalContext.current
    val updateState by updates.state.collectAsStateWithLifecycle()
    val solo by controller.solo.collectAsStateWithLifecycle()
    val state by lobby.state.collectAsStateWithLifecycle()
    // A YouTube link opened or shared outside a screen (docs §13.9): Android can't play it alone, so Make it a screen
    // opens straight away; the new screen starts with it.
    val pendingYouTube by controller.pendingYouTube.collectAsStateWithLifecycle()
    val startsWith by controller.makeScreenWith.collectAsStateWithLifecycle()
    if (pendingYouTube != null) {
        me.sriharan.kino.ui.lobby.CreateDialog(
            state, onCreate = { form -> lobby.create(form.request(), form.theatreId) },
            onDismiss = { controller.clearPendingYouTube(); lobby.dismissMessage() },
            startsWith = me.sriharan.kino.ui.lobby.StartsWith(startsWith ?: "the YouTube video", null), error = state.message,
        )
    }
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
            about = about,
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
        AloneUiState(solo?.title, solo?.isFile == true, solo?.let { controller.player.position }),
        AloneActions(
            openFile = openAlone,
            playLink = controller::playLinkAlone,
            backToVideo = controller::backToVideo,
            close = controller::closeAlone,
            makeScreenWith = controller::startWithYouTube,
        ),
    )
}

/** Where the app is (§4): in a screen or playing alone (in front) → the player; otherwise the lobby. */
enum class AppDestination {
    Lobby, Player;

    companion object {
        fun of(inScreen: Boolean, aloneShown: Boolean): AppDestination = if (inScreen || aloneShown) Player else Lobby
    }
}

@Serializable object LobbyDestination
@Serializable object PlayerDestination
@Serializable object AboutDestination
