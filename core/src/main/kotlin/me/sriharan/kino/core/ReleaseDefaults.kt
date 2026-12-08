package me.sriharan.kino.core

/**
 * What is on before the viewer chooses (C-20.8), as Windows' `ReleaseDefaults` and the web's `PRODUCTION_DEFAULTS`.
 * Releases show only the media, the controls and the interactions; the diagnosis aids (the sync details over the video)
 * are off until turned on in Picture and sound. The diagnostics log is recorded either way.
 */
object ReleaseDefaults {
    /** Production defaults (owner decision, 2026-12-07; on in every client). */
    const val PRODUCTION: Boolean = true

    /** Sync details over the video when the viewer hasn't chosen. */
    const val SHOW_SYNC_DETAILS: Boolean = !PRODUCTION
}
