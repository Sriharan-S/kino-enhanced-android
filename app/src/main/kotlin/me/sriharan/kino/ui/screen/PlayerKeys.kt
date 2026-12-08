package me.sriharan.kino.ui.screen

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import me.sriharan.kino.core.media.Shortcut
import me.sriharan.kino.core.media.ShortcutFocus
import me.sriharan.kino.core.media.Shortcuts

/** Compose's keys under Windows' names, for [Shortcuts.resolve]. */
private val NAMES = mapOf(
    Key.Spacebar to "Space", Key.K to "K", Key.DirectionLeft to "Left", Key.DirectionRight to "Right",
    Key.J to "J", Key.L to "L", Key.DirectionUp to "Up", Key.DirectionDown to "Down", Key.M to "M", Key.F to "F",
    Key.F11 to "F11", Key.Escape to "Escape", Key.N to "N", Key.P to "P", Key.MoveHome to "Home", Key.Enter to "Enter",
)

/**
 * Player keyboard shortcuts on a hardware keyboard (wiki Reference-Player-Layout §13). The keys reach this only when the
 * focused control didn't take them: a text field keeps every key it types, a button Space and Enter, a slider or list its
 * arrows, so the focus rules hold by themselves. The area takes focus when it appears, so the keys work at once.
 * [handle] returns false for a shortcut that doesn't apply here (the key goes on).
 */
@Composable
fun Modifier.playerKeys(fullscreen: Boolean, handle: (Shortcut, repeat: Boolean) -> Boolean): Modifier {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    return this
        .focusRequester(focus)
        .onKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
            if (e.isCtrlPressed || e.isAltPressed || e.isMetaPressed) return@onKeyEvent false
            val name = NAMES[e.key] ?: return@onKeyEvent false
            val repeat = e.nativeKeyEvent.repeatCount > 0
            val s = Shortcuts.resolve(name, ShortcutFocus.Other, repeat, fullscreen) ?: return@onKeyEvent false
            handle(s, repeat)
        }
        .focusable()
}
