package me.sriharan.kino

import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.MainScope
import me.sriharan.kino.update.ApkInstaller
import me.sriharan.kino.update.UpdateController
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

    /** This build's version (versionName, from kinoVersion in gradle.properties). */
    val version: String by lazy {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }
        info.versionName ?: "0.0.0"
    }

    /** The in-app updater, for as long as Kino runs (checks, the update dialog, the download and install). */
    val updates: UpdateController by lazy { UpdateController(MainScope(), http, prefs, ApkInstaller(this), version) }

    /** What the media notification's buttons do while a screen is open (PlaybackService). */
    @Volatile
    var screenActions: me.sriharan.kino.player.PlaybackService.Actions? = null

    /** Where the last good theatre list is cached. */
    val kinoDir: File get() = filesDir
}
