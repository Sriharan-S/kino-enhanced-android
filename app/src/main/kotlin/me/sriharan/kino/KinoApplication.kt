package me.sriharan.kino

import android.app.Application
import me.sriharan.kino.core.identity.DeviceIdentity
import me.sriharan.kino.data.LocalPrefs
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** App-wide services: one HTTP client, this device's identity, and the saved preferences. */
class KinoApplication : Application() {
    /** 10 s per call, as Windows' HttpClient for the theatre list; theatre calls add their own 3 s limits. */
    val http: OkHttpClient by lazy { OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build() }

    /** The device key lives in the app's private files and is never backed up (data_extraction_rules.xml). */
    val identity: DeviceIdentity by lazy { DeviceIdentity.loadOrCreate(filesDir) }

    val prefs: LocalPrefs by lazy { LocalPrefs(this) }

    /** What the media notification's buttons do while a screen is open (PlaybackService). */
    @Volatile
    var screenActions: me.sriharan.kino.player.PlaybackService.Actions? = null

    /** Where the last good theatre list is cached. */
    val kinoDir: File get() = filesDir
}
