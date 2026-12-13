package me.sriharan.kino

import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.MainScope
import me.sriharan.kino.update.ApkInstaller
import me.sriharan.kino.update.UpdateController
import me.sriharan.kino.core.identity.DeviceIdentity
import me.sriharan.kino.core.identity.Profiles
import me.sriharan.kino.data.LocalPrefs
import me.sriharan.kino.data.ProfileStore
import me.sriharan.kino.data.UpdatePrefs
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** App-wide services: one HTTP client, the profile's identity and saved preferences, and the updater. */
class KinoApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // The run's log file first, so even a crash while starting is written (Android 0.5.0).
        AppLog.start(this)
    }

    /** 10 s per call, as Windows' HttpClient for the theatre list; theatre calls add their own 3 s limits. */
    val http: OkHttpClient by lazy { OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build() }

    /** Which profile is in use (C-3.9): its own device key, name, screens and settings. Switching restarts the activity. */
    val profiles: ProfileStore by lazy { ProfileStore(this) }

    /** The profile this run of the activity uses; read once per activity (MainActivity sets it before the UI). */
    val profile: String get() = profiles.current

    private var loaded: Triple<String, DeviceIdentity, LocalPrefs>? = null

    private fun forProfile(): Triple<String, DeviceIdentity, LocalPrefs> = synchronized(this) {
        val p = profile
        loaded?.takeIf { it.first == p } ?: Triple(p, DeviceIdentity.loadOrCreate(Profiles.folder(filesDir, p)), LocalPrefs(this, p)).also { loaded = it }
    }

    /**
     * The profile's device key, in the app's private files (`device.key`, or `profiles/<name>/device.key`), never
     * backed up (data_extraction_rules.xml).
     */
    val identity: DeviceIdentity get() = forProfile().second

    val prefs: LocalPrefs get() = forProfile().third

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
    val updates: UpdateController by lazy { UpdateController(MainScope(), http, UpdatePrefs(this), ApkInstaller(this), version) }

    /** What the media notification's buttons do while a screen is open (PlaybackService). */
    @Volatile
    var screenActions: me.sriharan.kino.player.PlaybackService.Actions? = null

    /** Where the last good theatre list is cached (shared by every profile, as Windows' servers.json). */
    val kinoDir: File get() = filesDir
}
