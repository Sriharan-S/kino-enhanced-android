package me.sriharan.kino.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.sriharan.kino.core.media.SubChoice
import me.sriharan.kino.core.media.TrackChoice
import me.sriharan.kino.core.media.TrackDesc
import me.sriharan.kino.core.media.TrackMatch
import me.sriharan.kino.core.media.TrackPart
import me.sriharan.kino.core.media.TrackPartView
import me.sriharan.kino.core.media.TrackRule

/**
 * Tracks for everyone in the Audio and Subtitles sheets (docs §13.8, wiki Reference-Subtitles-View-and-Storage §3.4):
 * what is set and the lock as it holds this viewer, and for holders of `tracks.control` the part that sets it. Tracks
 * are this device's tracks that come with the video, by libmpv id and with their description.
 */
data class TracksUiState(
    val audio: TrackPartView = TrackPartView(),
    val subtitle: TrackPartView = TrackPartView(),
    /** This viewer has `tracks.control`, the theatre lists the feature, and the item's file is loaded here. */
    val canSet: Boolean = false,
    val audioTracks: List<Pair<Int, TrackDesc>> = emptyList(),
    val subTracks: List<Pair<Int, TrackDesc>> = emptyList(),
    val audioRule: TrackRule? = null,
    val subRule: TrackRule? = null,
    /** The theatre's refusal of the last change, shown under its part. */
    val audioError: String? = null,
    val subError: String? = null,
) {
    fun view(part: TrackPart) = if (part == TrackPart.Audio) audio else subtitle
    fun tracks(part: TrackPart) = if (part == TrackPart.Audio) audioTracks else subTracks
    fun rule(part: TrackPart) = if (part == TrackPart.Audio) audioRule else subRule
    fun error(part: TrackPart) = if (part == TrackPart.Audio) audioError else subError

    /** An audio track (libmpv id) the lock lets this viewer pick. */
    fun audioEnabled(mpvId: Int): Boolean {
        if (audio.allowed == null) return true
        val d = audioTracks.firstOrNull { it.first == mpvId }?.second ?: return false
        return audio.allows(TrackChoice.Track(d))
    }

    /** A subtitle option the lock lets this viewer pick: Off, a track of the file, or (without a lock) a file. */
    fun subEnabled(choice: SubChoice): Boolean {
        if (subtitle.allowed == null) return true
        return when (choice) {
            SubChoice.Off -> subtitle.allows(TrackChoice.Off)
            is SubChoice.Embedded -> subTracks.firstOrNull { it.first == choice.trackId }?.second?.let { subtitle.allows(TrackChoice.Track(it)) } ?: false
            else -> false
        }
    }

    /** Load a file…, your file, next to the video and shared files: not under a subtitle lock. */
    val subFilesAllowed: Boolean get() = subtitle.allowed == null
}

/** The lines every viewer sees under a part's list, and for holders the part that sets it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TracksForEveryonePart(part: TrackPart, t: TracksUiState, set: (TrackPart, TrackChoice?, List<TrackChoice>?) -> Unit) {
    val v = t.view(part)
    val lines = listOfNotNull(
        v.forEveryone,
        v.mayChoose,
        v.lockedBy?.let { "Other tracks: locked by $it" },
        v.note,
    )
    if (lines.isNotEmpty()) Column(Modifier.padding(top = 8.dp)) {
        lines.forEach { TrackNote(it) }
    }
    val tracks = t.tracks(part)
    if (!t.canSet || tracks.isEmpty()) return
    val subs = part == TrackPart.Subtitle
    val rule = t.rule(part)
    // The part as set now, on this device's tracks (an entry this copy doesn't have can't be kept: it isn't listed).
    val descs = tracks.map { it.second }
    fun local(c: TrackChoice?): TrackChoice? = c?.let { TrackMatch.match(it, descs) }
    // What can be chosen: each track by its index here, and Off for subtitles.
    val options: List<TrackChoice> = tracks.map { TrackChoice.Track(it.second) } + if (subs) listOf(TrackChoice.Off) else emptyList()
    val key = rule?.rev
    var default by remember(part, key, descs) { mutableStateOf(local(rule?.default)) }
    var only by remember(part, key, descs) { mutableStateOf(rule?.allowed != null) }
    var checked by remember(part, key, descs) { mutableStateOf(rule?.allowed?.mapNotNull { local(it) }?.toSet() ?: emptySet()) }

    HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
    Text("For everyone", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    TrackNote("Everyone switches to the default at once, then may change it within what you allow.")
    TrackLabel("Default for everyone")
    TrackRadio("No default", default == null) { default = null }
    options.forEach { o -> TrackRadio(TrackMatch.label(o), default == o) { default = o } }
    TrackLabel("Viewers may choose")
    TrackRadio("Any track", !only) { only = false }
    TrackRadio("Only these", only) { only = true }
    if (only) options.forEach { o ->
        TrackCheck(TrackMatch.label(o), o in checked) { on -> checked = if (on) checked + o else checked - o }
    }
    // The default must be one of the tracks allowed (checked here, so the theatre's error never shows).
    val problem = when {
        default == null && !only -> "Choose a default or the tracks viewers may choose."
        only && checked.isEmpty() -> "Tick at least one track."
        only && default != null && default !in checked -> "The default must be one of the tracks viewers may choose."
        else -> null
    }
    problem?.let { TrackNote(it) }
    t.error(part)?.let { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
        FilledTonalButton(
            onClick = { set(part, default, if (only) options.filter { it in checked } else null) },
            enabled = problem == null,
        ) { Text("Apply to everyone") }
        TextButton(onClick = { set(part, null, null) }, enabled = rule != null) { Text("Let everyone choose") }
    }
}

@Composable
private fun TrackNote(text: String) {
    Text(text, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun TrackLabel(text: String) {
    Text(text, Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun TrackRadio(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun TrackCheck(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox, onValueChange = onChange).padding(start = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
