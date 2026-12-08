package me.sriharan.kino.update

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.IntentCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.sriharan.kino.KinoApplication
import me.sriharan.kino.core.updates.UpdateException
import java.io.File
import java.io.IOException

/**
 * Installs a verified APK with a PackageInstaller session. Android asks the user to confirm (UpdateReceiver starts
 * its confirmation screen), then replaces Kino, which closes it.
 */
class ApkInstaller(private val context: Context) : UpdatePlatform {
    override val abis: List<String> get() = Build.SUPPORTED_ABIS.toList()

    override val folder: File get() = File(context.cacheDir, "updates")

    override fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    override suspend fun install(apk: File) = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
        }
        val id = try {
            installer.createSession(params)
        } catch (e: IOException) {
            throw UpdateException("Couldn't start installing the update: ${e.message}", e)
        }
        try {
            installer.openSession(id).use { session ->
                session.openWrite("kino.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val intent = Intent(context, UpdateReceiver::class.java).setPackage(context.packageName)
                // Mutable: the installer adds the status to it.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
            }
        } catch (e: IOException) {
            installer.abandonQuietly(id)
            throw UpdateException("Couldn't install the update: ${e.message}", e)
        } catch (e: SecurityException) {
            installer.abandonQuietly(id)
            throw UpdateException("Couldn't install the update: ${e.message}", e)
        }
        apk.delete() // the session has its own copy
        Unit
    }

    private fun PackageInstaller.abandonQuietly(id: Int) {
        try {
            abandonSession(id)
        } catch (_: SecurityException) {
        }
    }
}

/** The session's status: the confirmation screen to show, or how the install ended. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val updates = (context.applicationContext as KinoApplication).updates
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
            if (confirm != null) {
                try {
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: ActivityNotFoundException) {
                    updates.installFinished(InstallOutcome.Failed("Android couldn't ask you to confirm the update."))
                }
                return
            }
        }
        updates.installFinished(installOutcome(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)))
    }
}

/** A session status as the dialog words it. */
fun installOutcome(status: Int, detail: String?): InstallOutcome = when (status) {
    PackageInstaller.STATUS_SUCCESS -> InstallOutcome.Installed
    PackageInstaller.STATUS_FAILURE_ABORTED -> InstallOutcome.Cancelled
    PackageInstaller.STATUS_FAILURE_STORAGE -> InstallOutcome.Failed("There isn't enough free space on this device for the update.")
    PackageInstaller.STATUS_FAILURE_CONFLICT -> InstallOutcome.Failed(
        "Android couldn't install the update over this copy of Kino; it may be signed differently (as test builds are).",
    )
    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> InstallOutcome.Failed("The update doesn't work on this device.")
    PackageInstaller.STATUS_FAILURE_INVALID -> InstallOutcome.Failed("Android says the update file is invalid.")
    PackageInstaller.STATUS_FAILURE_BLOCKED -> InstallOutcome.Failed("Android blocked the update.")
    else -> InstallOutcome.Failed("Android couldn't install the update" + (detail?.takeIf { it.isNotBlank() }?.let { ": ${it.trim().trimEnd('.')}" } ?: "") + ".")
}
