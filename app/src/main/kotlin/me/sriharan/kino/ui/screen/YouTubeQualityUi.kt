package me.sriharan.kino.ui.screen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.sriharan.kino.core.media.YouTubeQuality
import me.sriharan.kino.ui.KinoIcons

/** What the Picture sheet's Quality part shows while a YouTube item plays natively (docs §15.6). */
data class YouTubeQualityUi(
    /** The screen's setting (a height), or null for Auto. */
    val screen: Int?,
    val choice: YouTubeQuality.Choice,
    /** The heights the video has, highest first. */
    val heights: List<Int>,
    /** "Quality: 1080p (screen default)" and the others ([YouTubeQuality.status]). */
    val status: String,
)

/**
 * The viewer's own YouTube quality (wiki Reference-Subtitles-View-and-Storage §3.5): a `Quality` drop-down with
 * `Screen default ({n}p)`, `Auto (this device decides)` and each height the video has, highest first, and the status
 * line. Kept on this device for every screen and video; a change reloads the stream where the screen is.
 */
@Composable
fun YouTubeQualityPart(q: YouTubeQualityUi, choose: (YouTubeQuality.Choice) -> Unit) {
    val choices = YouTubeQuality.pickerChoices(q.screen, q.heights)
    val current = choices.firstOrNull { it.first == q.choice }?.second
        ?: (q.choice as? YouTubeQuality.Choice.Height)?.let { YouTubeQuality.label(it.height) } ?: choices.first().second
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 12.dp)) {
        Text("Quality", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Box(Modifier.padding(top = 4.dp)) {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Quality: $current" }) {
                Text(current, Modifier.weight(1f))
                Icon(KinoIcons.more, null)
            }
            DropdownMenu(open, { open = false }) {
                choices.forEach { (choice, label) ->
                    DropdownMenuItem(
                        text = { Text(label, fontWeight = if (choice == q.choice) FontWeight.SemiBold else null) },
                        onClick = {
                            open = false
                            if (choice != q.choice) choose(choice)
                        },
                    )
                }
            }
        }
        Text(q.status, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
