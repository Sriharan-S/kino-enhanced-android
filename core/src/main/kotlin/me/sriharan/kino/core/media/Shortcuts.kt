package me.sriharan.kino.core.media

/** What has keyboard focus, as far as player shortcuts are concerned (Windows' `ShortcutFocus`). */
enum class ShortcutFocus {
    /** Nothing in particular (the player, a panel, a label): every shortcut applies. */
    Other,

    /** Text entry or a drop-down: it takes every key, so no shortcut applies. */
    Text,

    /** A button, switch or tab: Space and Enter press it instead. */
    Button,

    /** A list, menu, radio group or a slider other than the seek bar: it keeps the arrows, Home, Space and Enter. */
    OwnsArrows,
}

enum class ShortcutAction { None, TogglePlay, Seek, VolumeUp, VolumeDown, ToggleMute, ToggleFullscreen, ExitFullscreen, Next, Previous, Restart }

/** A resolved shortcut; [seconds] is the relative seek for [ShortcutAction.Seek]. */
data class Shortcut(val action: ShortcutAction, val seconds: Double = 0.0)

/**
 * Player keyboard shortcuts (wiki Reference-Player-Layout §13, roadmap C-12.7), a port of Windows' `Shortcuts`: Space or K
 * play/pause, ←/→ 5 s, J/L 10 s, ↑/↓ volume, M mute, F or F11 fullscreen, Esc leave fullscreen, N/P next and previous,
 * Home restart. Held toggles don't repeat (seeks and volume do).
 */
object Shortcuts {
    /** Volume step for ↑/↓, in percent. */
    const val VOLUME_STEP = 5.0

    /**
     * @param key the key's name as Windows names it ("Space", "K", "Left", "Escape", "F11", …).
     * @return the shortcut, or null when the key isn't one here and should go to the focused control.
     */
    fun resolve(key: String, focus: ShortcutFocus, repeat: Boolean, fullscreen: Boolean): Shortcut? {
        if (focus == ShortcutFocus.Text) return null
        if (focus == ShortcutFocus.Button && (key == "Space" || key == "Enter")) return null
        if (focus == ShortcutFocus.OwnsArrows && key in setOf("Left", "Right", "Up", "Down", "Home", "Space", "Enter")) return null
        fun toggle(a: ShortcutAction) = Shortcut(if (repeat) ShortcutAction.None else a)
        return when (key) {
            "Space", "K" -> toggle(ShortcutAction.TogglePlay)
            "Left" -> Shortcut(ShortcutAction.Seek, -5.0)
            "Right" -> Shortcut(ShortcutAction.Seek, 5.0)
            "J" -> Shortcut(ShortcutAction.Seek, -10.0)
            "L" -> Shortcut(ShortcutAction.Seek, 10.0)
            "Up" -> Shortcut(ShortcutAction.VolumeUp)
            "Down" -> Shortcut(ShortcutAction.VolumeDown)
            "M" -> toggle(ShortcutAction.ToggleMute)
            "F", "F11" -> toggle(ShortcutAction.ToggleFullscreen)
            "Escape" -> if (fullscreen) toggle(ShortcutAction.ExitFullscreen) else null
            "N" -> toggle(ShortcutAction.Next)
            "P" -> toggle(ShortcutAction.Previous)
            "Home" -> toggle(ShortcutAction.Restart)
            else -> null
        }
    }
}

/**
 * Relative seeks from keys and the ±10 s buttons (§13): a held arrow repeats at most every [REPEAT_MS]; a seek within
 * [BUILD_MS] of the last one builds on its target (the theatre's anchor and the player catch up a moment later).
 * Not thread-safe; the UI thread uses it.
 */
class RelativeSeek(private val now: () -> Long) {
    private var lastTarget: Double? = null
    private var lastAt = Long.MIN_VALUE / 2
    private var lastRepeatAt = Long.MIN_VALUE / 2

    /** Whether a held key's repeat may seek now (at most every [REPEAT_MS]). */
    fun repeatAllowed(): Boolean {
        val t = now()
        if (t - lastRepeatAt < REPEAT_MS) return false
        lastRepeatAt = t
        return true
    }

    /** The target for a seek of [delta] from [position]: from the last target when that was under [BUILD_MS] ago. */
    fun target(position: Double, delta: Double, duration: Double? = null): Double {
        val t = now()
        val base = lastTarget?.takeIf { t - lastAt < BUILD_MS } ?: position
        var next = (base + delta).coerceAtLeast(0.0)
        if (duration != null && duration.isFinite() && duration > 0) next = next.coerceAtMost(duration)
        lastTarget = next
        lastAt = t
        return next
    }

    /** Home, or any absolute seek: the next relative seek builds on [to]. */
    fun absolute(to: Double) {
        lastTarget = to
        lastAt = now()
    }

    companion object {
        const val REPEAT_MS = 250L
        const val BUILD_MS = 2000L
    }
}
