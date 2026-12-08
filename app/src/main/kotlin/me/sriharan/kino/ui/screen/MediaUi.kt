package me.sriharan.kino.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import me.sriharan.kino.core.ReleaseDefaults
import me.sriharan.kino.core.media.FitMode
import me.sriharan.kino.core.media.MediaTrack
import me.sriharan.kino.core.media.PlayerPrefs
import me.sriharan.kino.core.media.SubChoice
import me.sriharan.kino.core.media.SubOption
import me.sriharan.kino.core.media.SubtitleStyle
import me.sriharan.kino.core.media.ViewSettings
import me.sriharan.kino.core.sync.SyncReadout
import me.sriharan.kino.core.sync.SyncZone
import me.sriharan.kino.ui.KinoIcons
import java.util.Locale
import kotlin.math.roundToInt

/** What the Subtitles, Audio track and Picture and sound sheets and the sync details show (plain values). */
data class MediaUiState(
    /** A file or link item is current (not YouTube): subtitles and the picture apply. */
    val available: Boolean = false,
    /** A YouTube item is current: the Audio track sheet holds only the YouTube controls switch (§14.3). */
    val youTube: Boolean = false,
    /** YouTube's own controls are shown on this device. */
    val youTubeControls: Boolean = false,
    /** Its file is loaded here, so its tracks are known and it can be remembered. */
    val loaded: Boolean = false,
    val subOptions: List<SubOption> = listOf(SubOption(SubChoice.Off, "Off")),
    val subShown: SubChoice = SubChoice.Off,
    val canShareSubs: Boolean = false,
    val shareSubs: Boolean = false,
    /** The chosen shared file's name when this viewer may stop sharing it. */
    val unshareName: String? = null,
    val subStatus: String? = null,
    val subOffsetMs: Double = 0.0,
    val subOffsetEnabled: Boolean = false,
    val subStyle: SubtitleStyle = SubtitleStyle(),
    val audioTracks: List<MediaTrack> = emptyList(),
    val view: ViewSettings = ViewSettings(),
    val perFile: Boolean = false,
    val canReset: Boolean = false,
    val syncOffsetMs: Double = 0.0,
    val inScreen: Boolean = true,
    val showSyncDetails: Boolean = ReleaseDefaults.SHOW_SYNC_DETAILS,
    val volume: Double = 100.0,
    val boostAccepted: Boolean = false,
    val muted: Boolean = false,
    val askBoost: Boolean = false,
    /** For the sync details: this viewer's role, the drift (s) and the playback rate. */
    val isHost: Boolean = false,
    val drift: Double = 0.0,
    val rate: Double = 1.0,
) {
    /** Subtitles are on (the button is highlighted, as on the web). */
    val subtitlesOn: Boolean get() = subShown != SubChoice.Off

    /** Picture and sound is highlighted while the offset isn't 0 or the picture isn't Kino's own (as on the web). */
    val pictureChanged: Boolean get() = syncOffsetMs != 0.0 || !view.isDefault
}

class MediaActions(
    val chooseSubtitle: (SubChoice) -> Unit = {},
    val loadSubtitleFile: () -> Unit = {},
    val setShareSubs: (Boolean) -> Unit = {},
    val unshareSubtitle: () -> Unit = {},
    val setSubOffset: (Double) -> Unit = {},
    val setSubStyle: (SubtitleStyle) -> Unit = {},
    val selectAudio: (Int) -> Unit = {},
    val setView: (ViewSettings) -> Unit = {},
    val setPerFile: (Boolean) -> Unit = {},
    val resetView: () -> Unit = {},
    val setSyncOffset: (Double) -> Unit = {},
    val setShowSyncDetails: (Boolean) -> Unit = {},
    val setVolume: (Double) -> Unit = {},
    val toggleMute: () -> Unit = {},
    val answerBoost: (Boolean) -> Unit = {},
    val setYouTubeControls: (Boolean) -> Unit = {},
)

enum class MediaSheet { Subtitles, Audio, PictureAndSound }

/** On a phone the player's menus are bottom sheets (C-23.6.3). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaSheetHost(sheet: MediaSheet?, onDismiss: () -> Unit, m: MediaUiState, a: MediaActions) {
    if (m.askBoost) BoostDialog(a.answerBoost)
    if (sheet == null) return
    // Opens fully: the sheets are tall and scroll. (rememberModalBottomSheetState is deprecated in this BOM.)
    @Suppress("DEPRECATION")
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        MediaSheetContent(sheet, m, a, onDismiss)
    }
}

@Composable
fun MediaSheetContent(sheet: MediaSheet, m: MediaUiState, a: MediaActions, onDone: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
        when (sheet) {
            MediaSheet.Subtitles -> SubtitlesSheet(m, a)
            MediaSheet.Audio -> AudioSheet(m, a, onDone)
            MediaSheet.PictureAndSound -> PictureSoundSheet(m, a)
        }
    }
}

// ---- Subtitles (wiki Reference-Subtitles-View-and-Storage §1.8) -------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubtitlesSheet(m: MediaUiState, a: MediaActions) {
    SheetTitle("Subtitles")
    Label("Show")
    m.subOptions.forEach { RadioRow(it.label, it.choice == m.subShown) { a.chooseSubtitle(it.choice) } }
    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
        OutlinedButton(onClick = a.loadSubtitleFile) { Text("Load a file…") }
        if (m.canShareSubs) CheckRow("Also share with viewers", m.shareSubs, a.setShareSubs, Modifier)
    }
    m.unshareName?.let {
        TextButton(onClick = a.unshareSubtitle) { Text("Stop sharing this file") }
        Muted("Removes it for everyone; anyone showing it goes back to Off")
    }
    m.subStatus?.let { Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
    Muted("Only on this device", Modifier.padding(top = 8.dp))
    Rule()

    ValueRow("Timing (+ = later)", if (m.subOffsetMs == 0.0) "+0.0 s" else String.format(Locale.ROOT, "%+.1f s", m.subOffsetMs / 1000))
    KinoSlider(m.subOffsetMs.toFloat(), { a.setSubOffset(round(it.toDouble(), 100.0)) }, -10_000f..10_000f, "Timing in milliseconds", m.subOffsetEnabled)
    NudgeRow(
        enabled = m.subOffsetEnabled, minus = "−0.1 s", plus = "+0.1 s",
        onMinus = { a.setSubOffset(m.subOffsetMs - 100) }, onPlus = { a.setSubOffset(m.subOffsetMs + 100) },
        resetEnabled = m.subOffsetEnabled && m.subOffsetMs != 0.0, onReset = { a.setSubOffset(0.0) },
    )
    Rule()

    val st = m.subStyle
    ValueRow("Size", "${st.size.roundToInt()}")
    KinoSlider(st.size.toFloat(), { a.setSubStyle(st.copy(size = it.roundToInt().toDouble())) }, SubtitleStyle.MIN_SIZE.toFloat()..SubtitleStyle.MAX_SIZE.toFloat(), "Subtitle size")
    Label("Colour")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SubtitleStyle.COLOURS.forEach { (label, hex) ->
            FilterChip(
                selected = st.colour == hex,
                onClick = { a.setSubStyle(st.copy(colour = hex)) },
                label = { Text(label) },
                leadingIcon = { Swatch(hex) },
            )
        }
    }
    ValueRow("Outline", SubtitleStyle.num(st.outline))
    KinoSlider(st.outline.toFloat(), { a.setSubStyle(st.copy(outline = round(it.toDouble(), 0.5))) }, 0f..SubtitleStyle.MAX_OUTLINE.toFloat(), "Outline width")
    SwitchRow("Background box", st.background) { a.setSubStyle(st.copy(background = it)) }
    ValueRow("Box opacity", "${(st.backgroundOpacity * 100).roundToInt()}%", enabled = st.background)
    KinoSlider((st.backgroundOpacity * 100).toFloat(), { a.setSubStyle(st.copy(backgroundOpacity = it.roundToInt() / 100.0)) }, 0f..100f, "Box opacity", st.background)
    ValueRow("Position (100 = bottom)", "${st.position.roundToInt()}")
    KinoSlider(st.position.toFloat(), { a.setSubStyle(st.copy(position = it.roundToInt().toDouble())) }, 0f..100f, "Subtitle position")
}

@Composable
private fun Swatch(hex: String) {
    val c = Color(hex.toColorInt())
    Box(Modifier.size(16.dp).background(c, CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
}

// ---- Audio track (wiki Reference-Player-Layout §9) ------------------------------------------------

@Composable
private fun AudioSheet(m: MediaUiState, a: MediaActions, onDone: () -> Unit) {
    SheetTitle("Audio track")
    if (m.youTube) {
        // As Windows: during YouTube items the menu has only this (its gear sets quality and captions).
        SwitchRow("Show YouTube's controls (quality, captions)", m.youTubeControls) { a.setYouTubeControls(it); onDone() }
        return
    }
    if (m.audioTracks.isEmpty()) {
        RadioRow("No audio track", selected = false, enabled = false) {}
    } else {
        val one = m.audioTracks.size == 1
        m.audioTracks.forEach { t -> RadioRow(t.label, t.selected, enabled = !one) { a.selectAudio(t.id); onDone() } }
    }
}

// ---- Picture and sound (wiki Reference-Subtitles-View-and-Storage §5, Reference-Player-Layout §7, §8) ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PictureSoundSheet(m: MediaUiState, a: MediaActions) {
    SheetTitle("Picture and sound")
    val v = m.view
    if (m.available) {
        ValueRow("Zoom", "${(v.zoom * 100).roundToInt()}%")
        KinoSlider((v.zoom * 100).toFloat(), { a.setView(v.copy(zoom = round(it.toDouble(), 5.0) / 100)) }, 50f..400f, "Zoom in percent")
        if (v.zoom > 1.0) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f)) {
                    ValueRow("Pan left–right", "${(v.panX * 100).roundToInt()}")
                    KinoSlider((v.panX * 100).toFloat(), { a.setView(v.copy(panX = it.roundToInt() / 100.0)) }, -100f..100f, "Pan left–right")
                }
                Column(Modifier.weight(1f)) {
                    ValueRow("Pan up–down", "${(v.panY * 100).roundToInt()}")
                    KinoSlider((v.panY * 100).toFloat(), { a.setView(v.copy(panY = it.roundToInt() / 100.0)) }, -100f..100f, "Pan up–down")
                }
            }
        }
        Label("Aspect")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ViewSettings.ASPECTS.forEach { r -> FilterChip(v.aspect == r, { a.setView(v.copy(aspect = r)) }, { Text(ViewSettings.aspectLabel(r)) }) }
        }
        Label("Fit")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FitMode.entries.forEach { f -> FilterChip(v.fit == f, { a.setView(v.copy(fit = f)) }, { Text(f.label) }) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            CheckRow("Remember for this file only", m.perFile, a.setPerFile, Modifier.weight(1f), enabled = m.loaded)
            TextButton(onClick = a.resetView, enabled = m.canReset) { Text("Reset to defaults") }
        }
        Muted("Only on this device. Unless remembered for this file, they are your defaults for every file.")
        Rule()
    }

    if (m.inScreen) {
        ValueRow("Personal sync offset", offsetText(m.syncOffsetMs))
        KinoSlider(m.syncOffsetMs.toFloat(), { a.setSyncOffset(round(it.toDouble(), 10.0)) }, -2000f..2000f, "Offset in milliseconds")
        NudgeRow(
            enabled = true, minus = "−50", plus = "+50",
            onMinus = { a.setSyncOffset(m.syncOffsetMs - 50) }, onPlus = { a.setSyncOffset(m.syncOffsetMs + 50) },
            resetEnabled = m.syncOffsetMs != 0.0, onReset = { a.setSyncOffset(0.0) },
        )
        Muted("Only for you, never sent. Plus plays later (for example to match Bluetooth headphones).")
        Rule()
        SwitchRow("Show sync details over the video", m.showSyncDetails, a.setShowSyncDetails)
        Rule()
    } else {
        Muted("The personal sync offset is only for screens.")
        Rule()
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            ValueRow("Volume", "${m.volume.roundToInt()}%")
            KinoSlider(m.volume.toFloat(), { a.setVolume(it.roundToInt().toDouble()) }, 0f..PlayerPrefs.MAX_BOOSTED_VOLUME.toFloat(), "Volume")
        }
        IconToggleButton(checked = m.muted, onCheckedChange = { a.toggleMute() }) {
            Icon(volumeIcon(m), if (m.muted) "Unmute" else "Mute")
        }
    }
    Muted("Kino's own level, on top of the phone's volume buttons. Above 100% only after you allow it.")
}

fun volumeIcon(m: MediaUiState) = when {
    m.muted || m.volume <= 0 -> KinoIcons.volumeMuted
    m.volume < 50 -> KinoIcons.volumeLow
    else -> KinoIcons.volumeHigh
}

/** `+120 ms` / `-80 ms` / `0 ms`. */
fun offsetText(ms: Double): String = if (ms == 0.0) "0 ms" else String.format(Locale.ROOT, "%+d ms", ms.roundToInt())

/** The one-time volume boost question, Windows' texts (wiki Reference-Subtitles-View-and-Storage §3.2). */
@Composable
private fun BoostDialog(answer: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = { answer(false) },
        title = { Text("Boost volume above 100%?") },
        text = { Text("Going above 100% can distort the sound and, at high levels, damage your hearing or speakers. Turn your system volume down first.") },
        confirmButton = { FilledTonalButton(onClick = { answer(true) }) { Text("Allow up to 200%") } },
        dismissButton = { TextButton(onClick = { answer(false) }) { Text("Not now") } },
    )
}

// ---- The sync details over the video (wiki Reference-Player-Layout §14.3) -----------------------------

/** Top left over the video while "Show sync details over the video" is on: `{Host|Viewer} · {zone}` and the numbers. */
@Composable
fun SyncDetails(m: MediaUiState, zone: SyncZone, pingMs: Double?, modifier: Modifier = Modifier) {
    if (!m.showSyncDetails || !m.inScreen) return
    Column(modifier.background(Color(0xB0202020), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(SyncReadout.title(m.isHost, zone, m.drift), color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Text(SyncReadout.line(m.drift, m.rate, pingMs), color = Color(0xDDFFFFFF), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
    }
}

// ---- Pieces ---------------------------------------------------------------------------------------

@Composable
private fun SheetTitle(text: String) {
    Text(text, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleLarge)
}

@Composable
private fun Label(text: String) {
    Text(text, Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Rule() = HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)

@Composable
private fun ValueRow(label: String, value: String, enabled: Boolean = true) {
    val colour = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = colour)
        Text(value, style = MaterialTheme.typography.labelLarge, color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else colour)
    }
}

/** Sliders in the sheets: the filled part in primary, the rest quiet (as the seek bar). */
@Composable
private fun KinoSlider(value: Float, onChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float>, description: String, enabled: Boolean = true) {
    Slider(
        value = value.coerceIn(range.start, range.endInclusive),
        onValueChange = onChange,
        valueRange = range,
        enabled = enabled,
        colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        modifier = Modifier.semantics { contentDescription = description },
    )
}

@Composable
private fun NudgeRow(enabled: Boolean, minus: String, plus: String, onMinus: () -> Unit, onPlus: () -> Unit, resetEnabled: Boolean, onReset: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onMinus, enabled = enabled) { Text(minus) }
        OutlinedButton(onClick = onPlus, enabled = enabled) { Text(plus) }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onReset, enabled = resetEnabled) { Text("Reset") }
    }
}

@Composable
private fun RadioRow(label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Spacer(Modifier.width(12.dp))
        Text(
            label, style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        )
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier, enabled: Boolean = true) {
    Row(
        modifier.heightIn(min = 48.dp).toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange).padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Spacer(Modifier.width(8.dp))
        Text(
            label, style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** The control row's buttons for the three sheets (wiki Reference-Player-Layout §6, right group). */
@Composable
fun SubtitlesButton(m: MediaUiState, open: (MediaSheet) -> Unit) {
    IconButton(onClick = { open(MediaSheet.Subtitles) }, enabled = m.available) {
        Icon(KinoIcons.subtitles, "Subtitles", tint = if (m.subtitlesOn && m.available) MaterialTheme.colorScheme.primary else androidx.compose.material3.LocalContentColor.current)
    }
}

@Composable
fun AudioTrackButton(m: MediaUiState, open: (MediaSheet) -> Unit) {
    IconButton(onClick = { open(MediaSheet.Audio) }, enabled = m.available || m.youTube) { Icon(KinoIcons.audioTrack, "Audio track") }
}

@Composable
fun PictureSoundButton(m: MediaUiState, open: (MediaSheet) -> Unit) {
    IconButton(onClick = { open(MediaSheet.PictureAndSound) }) {
        Icon(KinoIcons.pictureAndSound, "Picture and sound", tint = if (m.pictureChanged) MaterialTheme.colorScheme.primary else androidx.compose.material3.LocalContentColor.current)
    }
}

private fun round(v: Double, step: Double) = (v / step).roundToInt() * step

