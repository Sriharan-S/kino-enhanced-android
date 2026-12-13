package me.sriharan.kino.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.sriharan.kino.core.Diag
import me.sriharan.kino.core.updates.SemVer
import me.sriharan.kino.core.updates.UpdateException
import me.sriharan.kino.core.updates.Updater
import me.sriharan.kino.core.updates.Updates
import okhttp3.OkHttpClient
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/** What the updater remembers (LocalPrefs). */
interface UpdateStore {
    /** "Skip this version": that version is never offered by itself again. */
    var skippedVersion: String?

    /** The version that last ran here, for "Kino updated to <v>" once. */
    var lastVersion: String?
}

/** Android's half of an update (ApkInstaller); a stand-in in the tests. */
interface UpdatePlatform {
    /** This device's processor types, most preferred first (Build.SUPPORTED_ABIS). */
    val abis: List<String>

    /** Where updates are downloaded (cacheDir/updates); emptied at the next start. */
    val folder: File

    /** Whether the user lets Kino install apps (PackageManager.canRequestPackageInstalls). */
    fun canInstall(): Boolean

    /** Hands the verified APK to Android's installer; the outcome arrives at [UpdateController.installFinished]. */
    suspend fun install(apk: File)
}

/** How Android's installer ended (UpdateReceiver). */
sealed interface InstallOutcome {
    data object Installed : InstallOutcome
    data object Cancelled : InstallOutcome
    data class Failed(val message: String) : InstallOutcome
}

/** The lobby's update card (Windows' update bar). */
data class UpdateNotice(val kind: Kind, val title: String, val message: String, val action: Action? = null) {
    /** REQUIRED: a theatre needs a newer Kino (C-19.5). */
    enum class Kind { INFO, SUCCESS, WARNING, REQUIRED }

    sealed interface Action {
        val label: String

        /** "Update": the update dialog. */
        data object Offer : Action {
            override val label = "Update"
        }

        /** "What's new" after an update: the release notes in Kino ([UpdateController.whatsNew]), else Kino's download page. */
        data object WhatsNew : Action {
            override val label = "What's new"
        }

        /** "Get Kino": the download page, when no newer release is known yet (C-19.5). */
        data class Download(val url: String) : Action {
            override val label = "Get Kino"
        }
    }
}

/** The update dialog's stages: offer → (permission) → downloading → installing, or → failed. */
sealed interface UpdateDialog {
    val version: String

    data class Offer(
        override val version: String,
        val current: String,
        val notes: String,
        val page: String,
        /** Opened from the lobby's button or card: no "Skip this version". */
        val manual: Boolean,
        /** Why this device can't update from the release (then the button opens the release page). */
        val cantUpdate: String? = null,
    ) : UpdateDialog

    /** Android needs "Install unknown apps" for Kino first. */
    data class Permission(override val version: String) : UpdateDialog

    /** [fraction] null until the size is known. */
    data class Downloading(override val version: String, val fraction: Float? = null) : UpdateDialog

    data class Installing(override val version: String) : UpdateDialog

    data class Failed(override val version: String, val message: String, val page: String) : UpdateDialog

    /** "What's new" after an update: this version's release notes, as plain text. */
    data class Notes(override val version: String, val notes: String) : UpdateDialog
}

data class UpdateUiState(
    val current: String = "",
    /** A newer release's version, once a check found one. */
    val available: String? = null,
    val checking: Boolean = false,
    val notice: UpdateNotice? = null,
    val dialog: UpdateDialog? = null,
) {
    /** The lobby footer: "Kino 0.1.0", or "Kino 0.1.0 · 0.2.0 available". */
    val versionLine: String get() = "Kino $current" + (available?.let { " · $it available" } ?: "")
}

/**
 * The in-app updater (wiki Reference-Lobby-and-Screens §17; Windows' MainWindow.Updates.cs). Checks GitHub 5 s after
 * start and every 6 hours; a newer release shows a card in the lobby and, once per version and launch, the update
 * dialog — only in the lobby, so it never interrupts a film. "Update now" downloads the APK for this device's
 * processor type, checks it against SHA256SUMS.txt and hands it to Android's installer.
 */
class UpdateController(
    private val scope: CoroutineScope,
    private val http: OkHttpClient,
    private val store: UpdateStore,
    private val platform: UpdatePlatform,
    val current: String,
    private val repository: String = Updates.ANDROID_REPOSITORY,
) {
    private val _state = MutableStateFlow(UpdateUiState(current))
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    private var release: Updates.Release? = null
    private var promptedVersion: String? = null // the automatic dialog shows once per version per launch
    private var inLobby = false
    private var updating = false
    private var started = false
    private var download: Job? = null

    /** This version's release notes (plain text) for "What's new" after an update, once fetched. */
    @Volatile
    private var whatsNewNotes: String? = null

    /** A theatre answered `update_required` (C-19.5): the card says so until Kino is updated or it is dismissed. */
    private var required = false

    /** Once per launch: clean up, say "Kino updated to <v>" if so, then check after [firstDelay] and every [every]. */
    fun start(firstDelay: Duration = START_DELAY, every: Duration = CHECK_EVERY) {
        if (started) return
        started = true
        platform.folder.deleteRecursively()
        showOutcome()
        scope.launch {
            delay(firstDelay) // don't compete with joining at startup
            while (true) {
                check(manual = false)
                delay(every)
            }
        }
    }

    /** After an update: "Kino updated to <v>" / "You had <old>." with "What's new", once. */
    private fun showOutcome() {
        val last = store.lastVersion
        if (last != null && SemVer.compare(current, last) > 0) {
            _state.update {
                it.copy(
                    notice = UpdateNotice(
                        UpdateNotice.Kind.SUCCESS, "Kino updated to $current", "You had $last.",
                        UpdateNotice.Action.WhatsNew,
                    ),
                )
            }
            // The notes are shown in Kino ("What's new"), so nobody is sent to GitHub for them.
            scope.launch { whatsNewNotes = Updates.release(http, repository, current)?.notes?.let(Updater::plainNotes)?.ifBlank { null } }
        }
        if (last != current) store.lastVersion = current
    }

    /**
     * The card's "What's new": this version's release notes in a dialog, true; false when they aren't known (no answer
     * from GitHub, or none written), and the caller opens [Updates.DOWNLOAD_PAGE] instead.
     */
    fun whatsNew(): Boolean {
        val notes = whatsNewNotes ?: return false
        if (_state.value.dialog == null) _state.update { it.copy(dialog = UpdateDialog.Notes(current, notes)) }
        return true
    }

    /** The lobby's "Check for updates". */
    fun checkNow() {
        scope.launch { check(manual = true) }
    }

    private suspend fun check(manual: Boolean) {
        // One check at a time (Windows 0.6.2): the automatic one shows "Checking…" too, so a tap can't start a second.
        if (updating || _state.value.checking) return
        _state.update { it.copy(checking = true) }
        val check = try {
            Updates.check(http, repository, current)
        } finally {
            _state.update { it.copy(checking = false) }
        }
        Diag.add("update", if (check.failed) "check failed" else "latest newer: ${check.newer?.version ?: "none"}")
        val newer = check.newer
        if (newer != null) {
            release = newer
            _state.update {
                it.copy(
                    available = newer.version,
                    notice = if (required) requiredNotice(newer) else UpdateNotice(UpdateNotice.Kind.INFO, "Kino ${newer.version} is available", "You have $current.", UpdateNotice.Action.Offer),
                )
            }
            // Needed to join: the dialog opens in the lobby even for a skipped version.
            if (manual || (required && inLobby)) offer() else maybeOffer()
        } else if (manual) {
            _state.update {
                it.copy(
                    notice = if (check.failed) {
                        UpdateNotice(UpdateNotice.Kind.WARNING, "Couldn't check for updates", "Check your connection and try again.")
                    } else {
                        UpdateNotice(UpdateNotice.Kind.SUCCESS, "Kino is up to date", "You have the latest version, $current.")
                    },
                )
            }
        }
    }

    /**
     * A theatre refused this version (`update_required`, C-19.5; Windows links its download page, the web says
     * "Reload the page"): the lobby's card says Kino needs updating, with **Update** (the update dialog) once a newer
     * release is known; a check starts at once if none is, and until one is found the card offers **Get Kino** (the
     * download page). The dialog opens by itself in the lobby, even for a skipped version.
     */
    fun updateRequired() {
        required = true
        val r = release
        _state.update { it.copy(notice = requiredNotice(r)) }
        if (r != null) {
            if (inLobby) offer()
        } else {
            scope.launch { check(manual = false) }
        }
    }

    private fun requiredNotice(r: Updates.Release?) = UpdateNotice(
        UpdateNotice.Kind.REQUIRED,
        "Update Kino to join",
        if (r != null) "That theatre needs a newer version than $current. Kino ${r.version} is ready to install." else "That theatre needs a newer version than $current.",
        if (r != null) UpdateNotice.Action.Offer else UpdateNotice.Action.Download(Updates.DOWNLOAD_PAGE),
    )

    /** The lobby is (or isn't) on screen; the dialog offers itself only there. */
    fun setInLobby(lobby: Boolean) {
        inLobby = lobby
        if (lobby && required && release != null) offer() else if (lobby) maybeOffer()
        else if (_state.value.dialog.let { it is UpdateDialog.Offer || it is UpdateDialog.Notes }) _state.update { it.copy(dialog = null) } // an invite opened a screen
    }

    /** The automatic dialog: only in the lobby, not for a skipped version, once per version per launch. */
    private fun maybeOffer() {
        val r = release ?: return
        if (promptedVersion == r.version || store.skippedVersion == r.version) return
        if (!inLobby || _state.value.dialog != null || updating) return
        show(r, manual = false)
    }

    /** The card's "Update" (and a manual check that found one): the dialog, without "Skip this version". */
    fun offer() {
        val r = release ?: return
        if (_state.value.dialog != null || updating) return
        show(r, manual = true)
    }

    private fun show(r: Updates.Release, manual: Boolean) {
        promptedVersion = r.version
        val cantUpdate = if (Updater.apkFor(r, platform.abis) == null || r.find(Updater.SUMS_NAME) == null) {
            "This release has no file for this device; download it from Kino's download page."
        } else null
        _state.update { it.copy(dialog = UpdateDialog.Offer(r.version, current, Updater.plainNotes(r.notes), Updates.DOWNLOAD_PAGE, manual, cantUpdate)) }
    }

    /** "Skip this version". */
    fun skip() {
        val d = _state.value.dialog as? UpdateDialog.Offer ?: return
        store.skippedVersion = d.version
        _state.update { it.copy(dialog = null) }
    }

    /** "Later", "Close", "Cancel" outside a download, or the release page was opened. */
    fun closeDialog() {
        if (_state.value.dialog is UpdateDialog.Downloading) return cancelDownload()
        if (_state.value.dialog is UpdateDialog.Installing) {
            updating = false
            Diag.add("update", "install dialog closed")
        }
        _state.update { it.copy(dialog = null) }
    }

    fun dismissNotice() {
        required = false
        _state.update { it.copy(notice = null) }
    }

    /** "Update now": asks for Android's permission first if needed, then downloads, checks and installs. */
    fun updateNow() {
        val d = _state.value.dialog
        if (d !is UpdateDialog.Offer && d !is UpdateDialog.Permission) return
        if (d is UpdateDialog.Offer && d.cantUpdate != null) return
        if (!platform.canInstall()) {
            _state.update { it.copy(dialog = UpdateDialog.Permission(d.version)) }
            return
        }
        startDownload()
    }

    /** Kino is back on screen (from Android's settings): carry on if the permission was given. */
    fun resumed() {
        if (_state.value.dialog is UpdateDialog.Permission && platform.canInstall()) startDownload()
    }

    private fun startDownload() {
        val r = release ?: return
        val apk = Updater.apkFor(r, platform.abis) ?: return
        if (updating) return
        updating = true
        _state.update { it.copy(dialog = UpdateDialog.Downloading(r.version)) }
        download = scope.launch {
            val error = try {
                val file = Updater.download(http, r, apk, platform.folder, repository, progress = { f ->
                    _state.update { s -> if (s.dialog is UpdateDialog.Downloading) s.copy(dialog = UpdateDialog.Downloading(r.version, f.toFloat())) else s }
                })
                _state.update { it.copy(dialog = UpdateDialog.Installing(r.version)) }
                Diag.add("update", "downloaded $apk ${r.version}; installing")
                platform.install(file)
                return@launch
            } catch (e: CancellationException) {
                Diag.add("update", "cancelled")
                throw e
            } catch (e: UpdateException) {
                e.message ?: "Something went wrong."
            } catch (e: Exception) {
                "Something went wrong: ${e.message}"
            }
            fail(r, error)
        }
    }

    /** The download dialog's "Cancel": nothing is changed. */
    fun cancelDownload() {
        download?.cancel()
        download = null
        updating = false
        _state.update { it.copy(dialog = null) }
    }

    /** Android's installer finished (UpdateReceiver). After a successful update Android has closed Kino already. */
    fun installFinished(outcome: InstallOutcome) {
        val r = release
        Diag.add("update", "install: $outcome")
        when (outcome) {
            InstallOutcome.Installed, InstallOutcome.Cancelled -> {
                updating = false
                _state.update { it.copy(dialog = null) }
            }
            is InstallOutcome.Failed -> if (r != null) fail(r, outcome.message)
        }
    }

    private fun fail(r: Updates.Release, error: String) {
        Diag.add("update", "failed: $error")
        updating = false
        _state.update { it.copy(dialog = UpdateDialog.Failed(r.version, error, Updates.DOWNLOAD_PAGE)) }
    }

    companion object {
        val START_DELAY = 5.seconds
        val CHECK_EVERY = 6.hours

        /** Kino's download page, opened on Android's section (downloads go through kino.sriharan.me, never GitHub). */
        const val DOWNLOAD_PAGE = Updates.DOWNLOAD_PAGE
    }
}
