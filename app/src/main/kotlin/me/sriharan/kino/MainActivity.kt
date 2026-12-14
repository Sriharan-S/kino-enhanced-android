package me.sriharan.kino

import android.app.Activity
import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.net.toUri
import kotlinx.coroutines.flow.MutableStateFlow
import me.sriharan.kino.core.identity.Profiles
import me.sriharan.kino.ui.app.KinoApp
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
        receive(intent)
    }

    /** What another app handed the running Kino (also the device tests' way in, as Open with delivers it). */
    fun receive(intent: Intent) {
        val r = Received.from(intent)
        // What came in, without names or addresses: the action, the address's scheme and type, what Kino made of it.
        me.sriharan.kino.core.log.KinoLog.ui("received ${intent.action?.substringAfterLast('.')} ${intent.data?.scheme ?: "-"} ${intent.type ?: "-"} → ${r?.javaClass?.simpleName ?: "nothing"}")
        received.value = r
    }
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
internal fun openInstallSettings(context: Context) {
    val uri = "package:${context.packageName}".toUri()
    try {
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, uri))
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri))
    }
}
