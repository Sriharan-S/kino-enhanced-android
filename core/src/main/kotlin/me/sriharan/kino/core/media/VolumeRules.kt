package me.sriharan.kino.core.media

import java.util.Locale
import kotlin.math.roundToLong

/** What a volume change ends as: the volume to use, and whether to ask about the boost first. */
data class VolumeChange(val volume: Double, val warn: Boolean)

/**
 * Volume and boost (Windows 0.6.0 `VolumeRules`, owner request 2026-12-13, spec §16). 0–100% is the normal range;
 * 100–200% is the boost zone. Going above 100% needs the warning accepted once per run (each time Kino starts; up to
 * Android 0.4.2 it was asked once for ever). The slider asks when dragged past 100%; the keyboard's ↑/↓ stop at 100%
 * until then. A volume saved above 100% starts at 100%.
 */
object VolumeRules {
    const val NORMAL = 100.0
    const val MAX = 200.0
    const val STEP = 5.0

    /** How long the indicator over the video stays after a change (Windows: 1.5 s). */
    const val INDICATOR_MS = 1500L

    const val WARNING_TITLE = "Boost the volume above 100%?"
    const val WARNING =
        "Above 100% can distort the sound and, with headphones or earphones, harm your hearing or your speakers. Turn your system volume down first."
    const val BOOST_ANYWAY = "Boost anyway"
    const val KEEP = "Keep at 100%"

    fun isBoost(volume: Double): Boolean = volume > NORMAL + 0.001

    /** The slider asked for [requested]: above 100% without this run's yes, it stays at 100% and asks. */
    fun slider(requested: Double, boostAccepted: Boolean): VolumeChange {
        val v = clamp(requested)
        return if (isBoost(v) && !boostAccepted) VolumeChange(NORMAL, warn = true) else VolumeChange(v, false)
    }

    /** "Boost anyway": the value dragged to, on the 5% grid, at least 105%. */
    fun boostTo(requested: Double): Double =
        (Math.round(clamp(requested) / STEP) * STEP).coerceIn(NORMAL + STEP, MAX)

    /** ↑ / ↓: [steps] of 5% on the 5% grid, stopping at 100% unless boost was accepted this run (never a question). */
    fun nudge(current: Double, steps: Int, boostAccepted: Boolean): Double {
        val target = Math.round((clamp(current) + steps * STEP) / STEP) * STEP
        val ceiling = if (boostAccepted || isBoost(current)) MAX else NORMAL
        if (steps > 0 && current >= ceiling) return clamp(current)
        return target.coerceIn(0.0, ceiling)
    }

    /** The volume to start with: the saved one, but never boosted. */
    fun atStart(saved: Double): Double = if (saved.isFinite()) saved.coerceIn(0.0, NORMAL) else NORMAL

    /** The indicator over the video: "Volume 85%", "Volume 150% (boost)", or "Muted". */
    fun indicator(volume: Double, muted: Boolean): String = when {
        muted -> "Muted"
        isBoost(volume) -> String.format(Locale.ROOT, "Volume %d%% (boost)", volume.roundToLong())
        else -> String.format(Locale.ROOT, "Volume %d%%", clamp(volume).roundToLong())
    }

    private fun clamp(v: Double) = if (v.isFinite()) v.coerceIn(0.0, MAX) else NORMAL
}
