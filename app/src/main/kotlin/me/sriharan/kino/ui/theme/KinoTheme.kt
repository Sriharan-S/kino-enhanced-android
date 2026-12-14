package me.sriharan.kino.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import me.sriharan.kino.R

/** Lexend, the original Kino's typeface, as one variable font (weights 300 to 700). */
@OptIn(ExperimentalTextApi::class)
val Lexend = FontFamily(
    listOf(300, 400, 500, 600, 700).map { w ->
        Font(R.font.lexend, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
    },
)

/** Material 3's type scale in Lexend. */
private val KinoTypography: Typography = Typography().let { t ->
    fun TextStyle.lexend() = copy(fontFamily = Lexend)
    Typography(
        displayLarge = t.displayLarge.lexend(), displayMedium = t.displayMedium.lexend(), displaySmall = t.displaySmall.lexend(),
        headlineLarge = t.headlineLarge.lexend(), headlineMedium = t.headlineMedium.lexend(), headlineSmall = t.headlineSmall.lexend(),
        titleLarge = t.titleLarge.lexend(), titleMedium = t.titleMedium.lexend(), titleSmall = t.titleSmall.lexend(),
        bodyLarge = t.bodyLarge.lexend(), bodyMedium = t.bodyMedium.lexend(), bodySmall = t.bodySmall.lexend(),
        labelLarge = t.labelLarge.lexend(), labelMedium = t.labelMedium.lexend(), labelSmall = t.labelSmall.lexend(),
    )
}

/** Kino's own roles (status colours, fixed roles), next to MaterialTheme.colorScheme. */
val LocalKinoColors = staticCompositionLocalOf { KinoDarkExtraColors }

/**
 * Kino's theme: the original Kino's colours (no gradients), following the system's dark or light setting, with Lexend
 * and Material's shape scale. Dynamic colour (Material You) is off on purpose: Kino looks the same on every phone and on
 * Windows and the web (wiki Reference-Android-Design §7).
 */
@Composable
fun KinoTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalKinoColors provides if (dark) KinoDarkExtraColors else KinoLightExtraColors) {
        MaterialTheme(
            colorScheme = if (dark) KinoDarkColors else KinoLightColors,
            typography = KinoTypography,
            shapes = KinoShapes,
            content = content,
        )
    }
}
