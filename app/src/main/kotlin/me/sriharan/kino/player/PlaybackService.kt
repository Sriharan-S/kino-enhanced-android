package me.sriharan.kino.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import me.sriharan.kino.KinoApplication
import me.sriharan.kino.MainActivity
import me.sriharan.kino.R

/**
 * Keeps Kino running while a screen is open and the app is in the background, with the media notification (what is
 * playing and in which screen; previous, play/pause, next), as Windows' media overlay (wiki Reference-Player-Layout
 * §19). The buttons go through the screen like the app's own, with the same permissions. Audio focus: a call or another
 * app's sound mutes Kino here and unmutes it after; nothing is paused for the others.
 */
class PlaybackService : Service() {
    private var media: MediaSession? = null
    private var focus: AudioFocusRequest? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as KinoApplication
        when (intent?.action) {
            ACTION_TOGGLE -> app.screenActions?.toggle()
            ACTION_NEXT -> app.screenActions?.skip(true)
            ACTION_PREVIOUS -> app.screenActions?.skip(false)
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        val info = intent?.let { NowPlaying(it.getStringExtra(EXTRA_TITLE) ?: "Kino", it.getStringExtra(EXTRA_SCREEN) ?: "", it.getBooleanExtra(EXTRA_PLAYING, false)) }
            ?: NowPlaying("Kino", "", false)
        show(info)
        return START_NOT_STICKY
    }

    private fun show(np: NowPlaying) {
        val session = media ?: MediaSession(this, "Kino").also { s ->
            s.setCallback(object : MediaSession.Callback() {
                override fun onPlay() { (application as KinoApplication).screenActions?.toggle() }
                override fun onPause() { (application as KinoApplication).screenActions?.toggle() }
                override fun onSkipToNext() { (application as KinoApplication).screenActions?.skip(true) }
                override fun onSkipToPrevious() { (application as KinoApplication).screenActions?.skip(false) }
            })
            s.isActive = true
            media = s
            requestFocus()
        }
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, np.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, np.screen)
                .build(),
        )
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                .setState(if (np.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build(),
        )

        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Playing in a screen", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        fun action(icon: Int, title: String, act: String, code: Int) = Notification.Action.Builder(
            Icon.createWithResource(this, icon), title,
            PendingIntent.getService(this, code, Intent(this, PlaybackService::class.java).setAction(act), PendingIntent.FLAG_IMMUTABLE),
        ).build()
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(np.title)
            .setContentText(np.screen)
            .setContentIntent(open)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(action(R.drawable.ic_skip_previous, "Previous", ACTION_PREVIOUS, 1))
            .addAction(action(if (np.playing) R.drawable.ic_pause else R.drawable.ic_play, if (np.playing) "Pause" else "Play", ACTION_TOGGLE, 2))
            .addAction(action(R.drawable.ic_skip_next, "Next", ACTION_NEXT, 3))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun requestFocus() {
        val am = getSystemService(AudioManager::class.java)
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setOnAudioFocusChangeListener { change ->
                // Muting only here keeps this viewer on the timeline; pausing would pause the screen for everyone.
                val app = application as KinoApplication
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> app.screenActions?.muteForFocus(true)
                    AudioManager.AUDIOFOCUS_GAIN -> app.screenActions?.muteForFocus(false)
                }
            }
            .build()
        am.requestAudioFocus(req)
        focus = req
    }

    override fun onDestroy() {
        focus?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        (application as KinoApplication).screenActions?.muteForFocus(false)
        media?.release()
        media = null
        super.onDestroy()
    }

    private data class NowPlaying(val title: String, val screen: String, val playing: Boolean)

    /** What the notification's buttons do; set by the screen while one is open. */
    interface Actions {
        fun toggle()
        fun skip(next: Boolean)
        fun muteForFocus(muted: Boolean)
    }

    companion object {
        private const val CHANNEL = "playback"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_TOGGLE = "me.sriharan.kino.TOGGLE"
        private const val ACTION_NEXT = "me.sriharan.kino.NEXT"
        private const val ACTION_PREVIOUS = "me.sriharan.kino.PREVIOUS"
        private const val ACTION_STOP = "me.sriharan.kino.STOP"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_SCREEN = "screen"
        private const val EXTRA_PLAYING = "playing"

        /** Shows or updates the notification (starting the service the first time). */
        fun update(context: Context, title: String, screen: String, playing: Boolean) {
            val i = Intent(context, PlaybackService::class.java)
                .putExtra(EXTRA_TITLE, title).putExtra(EXTRA_SCREEN, screen).putExtra(EXTRA_PLAYING, playing)
            context.startForegroundService(i)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PlaybackService::class.java))
        }
    }
}
