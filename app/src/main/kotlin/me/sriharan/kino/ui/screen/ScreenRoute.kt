package me.sriharan.kino.ui.screen

import android.net.Uri
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.sriharan.kino.core.ScreenSession
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.player.MpvPlayer

/** The video, drawn by libmpv into a SurfaceView. */
@Composable
fun VideoSurface(player: MpvPlayer, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            SurfaceView(context).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(h: SurfaceHolder) = player.attachSurface(h.surface)
                    override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) = player.surfaceSize(width, height)
                    override fun surfaceDestroyed(h: SurfaceHolder) = player.detachSurface()
                })
            }
        },
    )
}

/** The media types the file pickers offer (any video or audio; libmpv plays practically every format). */
private val MEDIA_TYPES = arrayOf("video/*", "audio/*")

/** Collects the session and the player into [ScreenUiState] and shows [ScreenUi]. */
@Composable
fun ScreenRoute(controller: ScreenController, s: ScreenSession) {
    val scope = rememberCoroutineScope()
    val screen by s.screen.collectAsStateWithLifecycle()
    val theatre by controller.theatre.collectAsStateWithLifecycle()
    val code by s.code.collectAsStateWithLifecycle()
    val item by s.currentItem.collectAsStateWithLifecycle()
    val playlist by s.playlist.collectAsStateWithLifecycle()
    val mapping by controller.mapping.collectAsStateWithLifecycle()
    val viewers by s.viewers.collectAsStateWithLifecycle()
    val self by s.self.collectAsStateWithLifecycle()
    val chat by s.chat.collectAsStateWithLifecycle()
    val status by s.status.collectAsStateWithLifecycle()
    val reconnecting by s.reconnecting.collectAsStateWithLifecycle()
    val position by controller.player.positionFlow.collectAsStateWithLifecycle()
    val duration by controller.player.durationFlow.collectAsStateWithLifecycle()
    val paused by controller.player.pausedFlow.collectAsStateWithLifecycle()
    val error by controller.player.errorFlow.collectAsStateWithLifecycle()
    val notice by controller.notice.collectAsStateWithLifecycle()

    var pickingFor by remember { mutableStateOf<Item?>(null) }
    val openFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        controller.addFiles(uris)
    }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val target = pickingFor
        pickingFor = null
        if (uri != null && target != null) controller.pickFor(target, uri)
    }

    BackHandler { controller.leaveNow() }

    val state = ScreenUiState(
        screenName = screen?.name ?: code,
        theatreName = theatre?.name ?: "",
        code = code,
        item = item,
        playlist = playlist,
        mapping = mapping,
        viewers = viewers,
        selfId = self?.id,
        chat = chat,
        position = position,
        duration = duration,
        playing = !paused,
        zone = status.zone,
        pingMs = self?.rtt,
        reconnecting = reconnecting,
        canToggle = s.can(Permissions.PLAYBACK_TOGGLE),
        canSeek = s.can(Permissions.PLAYBACK_SEEK),
        canAdd = s.can(Permissions.PLAYLIST_ADD),
        canChat = s.can(Permissions.CHAT_SEND) && self?.muted != true,
        error = error,
        notice = notice,
    )
    ScreenUi(
        state,
        ScreenActions(
            leave = controller::leaveNow,
            togglePlay = controller::togglePlay,
            seekTo = controller::seekTo,
            seekBy = controller::seekBy,
            openFiles = { openFiles.launch(MEDIA_TYPES) },
            pickFor = { target -> pickingFor = target; pickOne.launch(MEDIA_TYPES) },
            playItem = { target -> if (s.can(Permissions.PLAYBACK_SKIP)) scope.launch { runCatching { s.playItem(target.id) } } },
            sendChat = { text -> scope.launch { runCatching { s.sendChat(text) } } },
            dismissNotice = controller::dismissNotice,
        ),
        video = { VideoSurface(controller.player, Modifier) },
    )
}
