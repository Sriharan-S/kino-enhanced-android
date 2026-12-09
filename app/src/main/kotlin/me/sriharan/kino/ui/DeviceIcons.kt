package me.sriharan.kino.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * The viewers' platform icons (C-10.3): the web's monochrome 16 × 16 drawings (kino-enhanced-web `Viewers.tsx`
 * `DeviceIcon`): the Windows logo, Tux, the Android robot and a globe. Tinted by Icon().
 */
object DeviceIcons {
    private val windows by lazy { icon("windows", "M1 2.5 6.5 1.7v5.6H1zm6.5-.9L15 .5v6.8H7.5zM1 8.7h5.5v5.6L1 13.5zm6.5 0H15v6.8l-7.5-1.1z") }
    private val android by lazy {
        icon(
            "android",
            "M4.6 5.4h6.8v6.1a.9.9 0 0 1-.9.9H10v2a.9.9 0 0 1-1.8 0v-2H7.8v2a.9.9 0 0 1-1.8 0v-2h-.5a.9.9 0 0 1-.9-.9zM3 5.6a.8.8 0 0 1 1.6 0v3.8a.8.8 0 0 1-1.6 0zm9.4 0a.8.8 0 0 1 1.6 0v3.8a.8.8 0 0 1-1.6 0zM4.7 4.8a3.4 3.4 0 0 1 6.6 0zM5.2 1l.9 1.5M10.8 1l-.9 1.5",
            stroke = true,
        )
    }
    private val linux by lazy {
        icon(
            "linux",
            "M8 1c1.7 0 2.6 1.4 2.6 3.2 0 1 .3 1.6.9 2.5.8 1.2 1.6 2.6 1.6 4.3 0 .5-.1.9-.4 1.2l.9 1.1c.3.4 0 .9-.5.9H10.6a2.7 2.7 0 0 1-5.2 0H2.9c-.5 0-.8-.5-.5-.9l.9-1.1c-.3-.3-.4-.7-.4-1.2 0-1.7.8-3.1 1.6-4.3.6-.9.9-1.5.9-2.5C5.4 2.4 6.3 1 8 1zm-1 3.2a.6.6 0 1 0 0 1.2.6.6 0 0 0 0-1.2zm2 0a.6.6 0 1 0 0 1.2.6.6 0 0 0 0-1.2z",
        )
    }
    private val web by lazy {
        icon(
            "web",
            "M8 1a7 7 0 1 0 0 14A7 7 0 0 0 8 1zm4.9 6.3h-2.3a11 11 0 0 0-.8-3.9 5.6 5.6 0 0 1 3.1 3.9zM8 2.5c.6.8 1.1 2.4 1.2 4.8H6.8C6.9 4.9 7.4 3.3 8 2.5zM6.2 3.4a11 11 0 0 0-.8 3.9H3.1a5.6 5.6 0 0 1 3.1-3.9zM3.1 8.7h2.3c.1 1.5.4 2.9.8 3.9a5.6 5.6 0 0 1-3.1-3.9zM8 13.5c-.6-.8-1.1-2.4-1.2-4.8h2.4c-.1 2.4-.6 4-1.2 4.8zm1.8-.9c.4-1 .7-2.4.8-3.9h2.3a5.6 5.6 0 0 1-3.1 3.9z",
        )
    }

    /** The icon for a `hello.device` value, or null for one Kino doesn't know (shown as text instead). */
    fun forDevice(device: String?): ImageVector? = when (device) {
        "windows" -> windows
        "android" -> android
        "linux" -> linux
        "web" -> web
        else -> null
    }

    private fun icon(name: String, d: String, stroke: Boolean = false): ImageVector =
        ImageVector.Builder(name, 16.dp, 16.dp, 16f, 16f).apply {
            addPath(
                PathParser().parsePathString(d).toNodes(),
                fill = SolidColor(Color.Black),
                stroke = if (stroke) SolidColor(Color.Black) else null,
                strokeLineWidth = if (stroke) 0.4f else 0f,
            )
        }.build()
}
