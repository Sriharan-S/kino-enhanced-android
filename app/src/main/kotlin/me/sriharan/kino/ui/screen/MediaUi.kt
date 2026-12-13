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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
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
import me.sriharan.kino.core.media.ChapterRow
import me.sriharan.kino.core.media.Chapters
import me.sriharan.kino.core.media.FitMode
import me.sriharan.kino.core.media.MediaTrack
import me.sriharan.kino.core.media.PlayerPrefs
import me.sriharan.kino.core.media.SubChoice
import me.sriharan.kino.core.media.SubOption
import me.sriharan.kino.core.media.SubtitleOptions
import me.sriharan.kino.core.media.TrackChoice
import me.sriharan.kino.core.media.TrackPart
import me.sriharan.kino.core.media.SubtitleStyle
import me.sriharan.kino.core.media.VolumeRules
import me.sriharan.kino.core.media.YouTubeQuality
import me.sriharan.kino.core.media.ViewSettings
import me.sriharan.kino.core.sync.SyncReadout
import me.sriharan.kino.core.sync.SyncZone
import me.sriharan.kino.ui.KinoIcons
import java.util.Locale
import kotlin.math.roundToInt

/** What the Subtitles, Audio and Picture sheets and the sync details show (plain values). */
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
    /** Which of the timing and look apply to what is shown (Windows 0.6.0); the rest are disabled with the reason. */
    val subApplies: SubtitleOptions = SubtitleOptions.ALL,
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
    /** "Volume 85%", "Volume 150% (boost)" or "Muted" for a moment after a change (C-16.9). */
    val volumeIndicator: String? = null,
    /** For the sync details: this viewer's role, the drift (s) and the playback rate. */
    val isHost: Boolean = false,
    val drift: Double = 0.0,
    val rate: Double = 1.0,
    // ---- Chapters, the time, permissions (lead, 0.5.0) ----
    /** The item's chapters (C-12.16), the one playing (-1 before the first) and the pictures taken so far. */
    val chapters: List<ChapterRow> = emptyList(),
    val chapterNow: Int = -1,
    /** Chapter index → the picture's file and its shape. */
    val chapterThumbs: Map<Int, Pair<String, Double>> = emptyMap(),
    /** The picture's shape, for the placeholders until the pictures are there. */
    val videoAspect: Double? = null,
    /** The seek row's left time shows the time remaining (C-12.15). */
    val showRemaining: Boolean = false,
    /** `playback.seek`: a chapter tap seeks for everyone. */
    val canSeek: Boolean = false,
    // ---- Tracks for everyone (feature tracks.control, TracksUi.kt) ----
    val tracksForEveryone: TracksUiState = TracksUiState(),
    // ---- Native YouTube (docs §15.6) --------------------------------------------------------------
    /** A YouTube item plays in Kino's own player (libmpv); [youTube] is YouTube's player (the fallback). */
    val youTubeNative: Boolean = false,
    /** The Picture sheet's Quality part while a YouTube item plays natively; null otherwise. */
    val youTubeQuality: YouTubeQualityUi? = null,
) {
    /** Subtitles are on (the button is highlighted, as on the web). */
    val subtitlesOn: Boolean get() = subShown != SubChoice.Off

    /** Picture is highlighted while the picture isn't Kino's own (as on the web). */
    val pictureChanged: Boolean get() = !view.isDefault

    /** Audio is highlighted while the personal sync offset isn't 0 or the volume is boosted. */
    val audioChanged: Boolean get() = syncOffsetMs != 0.0 || VolumeRules.isBoost(volume)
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
    /** ↑ / ↓ on a keyboard: 5% steps that stop at 100% until the boost is allowed. */
    val nudgeVolume: (Int) -> Unit = {},
    val toggleMute: () -> Unit = {},
    val answerBoost: (Boolean) -> Unit = {},
    val setYouTubeControls: (Boolean) -> Unit = {},
    /** The Chapters list: its pictures, and a tap on a row (a seek for everyone). */
    val chapterPictures: () -> Unit = {},
    val seekChapter: (Double) -> Unit = {},
    /** A tap on the left time: elapsed or remaining. */
    val toggleRemaining: () -> Unit = {},
    /** Tracks for everyone (TracksUi.kt): a part's default and lock with this device's tracks, or both null to clear. */
    val setTracks: (TrackPart, TrackChoice?, List<TrackChoice>?) -> Unit = { _, _, _ -> },
    /** The viewer's own YouTube quality (Picture sheet), kept on the device. */
    val setYouTubeQuality: (YouTubeQuality.Choice) -> Unit = {},
)

/** The player's sheets: Picture and sound was split into Picture and Audio (Windows 0.6.0, owner 2026-12-13). */
enum class MediaSheet { Subtitles, Audio, Picture, Chapters }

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
            MediaSheet.Picture -> PictureSheet(m, a)
            MediaSheet.Chapters -> ChaptersSheet(m, a, onDone)
        }
    }
}

// ---- Subtitles (wiki Reference-Subtitles-View-and-Storage §1.8) -------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubtitlesSheet(m: MediaUiState, a: MediaActions) {
    SheetTitle("Subtitles")
    Label("Show")
    // The one showing is ticked; picking it again does nothing (Windows 0.6.2: never applied again by itself).
    m.subOptions.forEach { RadioRow(it.label, it.choice == m.subShown, enabled = m.tracksForEveryone.subEnabled(it.choice)) { if (it.choice != m.subShown) a.chooseSubtitle(it.choice) } }
    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
        OutlinedButton(onClick = a.loadSubtitleFile, enabled = m.subApplies.source && m.tracksForEveryone.subFilesAllowed) { Text("Load a file…") }
        if (m.canShareSubs) CheckRow("Also share with viewers", m.shareSubs, a.setShareSubs, Modifier)
    }
    m.unshareName?.let {
        TextButton(onClick = a.unshareSubtitle) { Text("Stop sharing this file") }
        Muted("Removes it for everyone; anyone showing it goes back to Off")
    }
    m.subStatus?.let { Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
    TracksForEveryonePart(TrackPart.Subtitle, m.tracksForEveryone, a.setTracks)
    Muted("Only on this device", Modifier.padding(top = 8.dp))
    val ok = m.subApplies
    // Only what applies to the subtitles shown is on; the reason says why the rest is off (Windows 0.6.0).
    ok.reason?.let { Muted(it, Modifier.padding(top = 4.dp)) }
    Rule()

    val timing = ok.timing && m.subOffsetEnabled
    ValueRow("Timing (+ = later)", if (m.subOffsetMs == 0.0) "+0.0 s" else String.format(Locale.ROOT, "%+.1f s", m.subOffsetMs / 1000), enabled = timing)
    KinoSlider(m.subOffsetMs.toFloat(), { a.setSubOffset(round(it.toDouble(), 100.0)) }, -10_000f..10_000f, "Timing in milliseconds", timing)
    NudgeRow(
        enabled = timing, minus = "−0.1 s", plus = "+0.1 s",
        onMinus = { a.setSubOffset(m.subOffsetMs - 100) }, onPlus = { a.setSubOffset(m.subOffsetMs + 100) },
        resetEnabled = timing && m.subOffsetMs != 0.0, onReset = { a.setSubOffset(0.0) },
    )
    Rule()

    val st = m.subStyle
    ValueRow("Size", "${st.size.roundToInt()}", enabled = ok.size)
    KinoSlider(st.size.toFloat(), { a.setSubStyle(st.copy(size = it.roundToInt().toDouble())) }, SubtitleStyle.MIN_SIZE.toFloat()..SubtitleStyle.MAX_SIZE.toFloat(), "Subtitle size", ok.size)
    Label("Colour", enabled = ok.text)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SubtitleStyle.COLOURS.forEach { (label, hex) ->
            FilterChip(
                selected = st.colour == hex,
                onClick = { a.setSubStyle(st.copy(colour = hex)) },
                label = { Text(label) },
                leadingIcon = { Swatch(hex) },
                enabled = ok.text,
            )
        }
    }
    ValueRow("Outline", SubtitleStyle.num(st.outline), enabled = ok.text)
    KinoSlider(st.outline.toFloat(), { a.setSubStyle(st.copy(outline = round(it.toDouble(), 0.5))) }, 0f..SubtitleStyle.MAX_OUTLINE.toFloat(), "Outline width", ok.text)
    SheetSwitch("Background box", st.background, enabled = ok.text) { a.setSubStyle(st.copy(background = it)) }
    ValueRow("Box opacity", "${(st.backgroundOpacity * 100).roundToInt()}%", enabled = ok.text && st.background)
    KinoSlider((st.backgroundOpacity * 100).toFloat(), { a.setSubStyle(st.copy(backgroundOpacity = it.roundToInt() / 100.0)) }, 0f..100f, "Box opacity", ok.text && st.background)
    ValueRow("Position (100 = bottom)", "${st.position.roundToInt()}", enabled = ok.position)
    KinoSlider(st.position.toFloat(), { a.setSubStyle(st.copy(position = it.roundToInt().toDouble())) }, 0f..100f, "Subtitle position", ok.position)
}

@Composable
private fun Swatch(hex: String) {
    val c = Color(hex.toColorInt())
    Box(Modifier.size(16.dp).background(c, CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
}

// ---- Audio (wiki Reference-Player-Layout §9; Windows 0.6.0: the tracks, the sync offset and the volume) ----------

@Composable
private fun AudioSheet(m: MediaUiState, a: MediaActions, onDone: () -> Unit) {
    SheetTitle("Audio")
    if (m.youTube) {
        // YouTube's player: its gear sets quality and captions (§14.3).
        SheetSwitch("YouTube's own controls (quality, captions)", m.youTubeControls) { a.setYouTubeControls(it); onDone() }
    } else if (m.audioTracks.isEmpty()) {
        RadioRow(if (m.available) "No audio track." else "Nothing is playing.", selected = false, enabled = false) {}
    } else {
        val one = m.audioTracks.size == 1
        // The track playing is ticked; picking it again does nothing (Windows 0.6.2). The sheet stays open.
        m.audioTracks.forEach { t -> RadioRow(t.label, t.selected, enabled = !one && m.tracksForEveryone.audioEnabled(t.id)) { if (!t.selected) a.selectAudio(t.id) } }
    }
    if (!m.youTube) TracksForEveryonePart(TrackPart.Audio, m.tracksForEveryone, a.setTracks)
    Rule()

    if (m.inScreen) {
        ValueRow("Personal sync offset", offsetText(m.syncOffsetMs))
        KinoSlider(m.syncOffsetMs.toFloat(), { a.setSyncOffset(round(it.toDouble(), 10.0)) }, -2000f..2000f, "Offset in milliseconds")
        NudgeRow(
            enabled = true, minus = "−50", plus = "+50",
            onMinus = { a.setSyncOffset(m.syncOffsetMs - 50) }, onPlus = { a.setSyncOffset(m.syncOffsetMs + 50) },
            resetEnabled = m.syncOffsetMs != 0.0, onReset = { a.setSyncOffset(0.0) },
        )
        Muted("Plays you a little later (+) or earlier (−) than the others, e.g. +200 for Bluetooth headphones. Only for you, never sent.")
    } else {
        Muted("The personal sync offset is only for screens.")
    }
    Rule()

    val boosted = VolumeRules.isBoost(m.volume)
    val caution = me.sriharan.kino.ui.theme.LocalKinoColors.current.warning
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Volume", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    "${m.volume.roundToInt()}%${if (boosted) " (boost)" else ""}", style = MaterialTheme.typography.labelLarge,
                    color = if (boosted) caution else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            VolumeSlider(m.volume, a.setVolume, caution)
        }
        IconToggleButton(checked = m.muted, onCheckedChange = { a.toggleMute() }) {
            Icon(volumeIcon(m), if (m.muted) "Unmute" else "Mute")
        }
    }
    Muted("Kino's own level, on top of the phone's volume buttons. 100–200% is a boost: it can distort the sound, so Kino asks each time it starts.")
}

/** 0–200% with the boost zone marked: a tick at 100% and the track past it in the caution colour (Windows 0.6.0). */
@Composable
private fun VolumeSlider(volume: Double, set: (Double) -> Unit, caution: Color) {
    Box {
        KinoSlider(volume.toFloat(), { set(it.roundToInt().toDouble()) }, 0f..PlayerPrefs.MAX_BOOSTED_VOLUME.toFloat(), "Volume")
        // The boost zone: the right half of the track (the thumb is 20 dp wide, so the track runs 10 dp in from each end).
        Row(Modifier.matchParentSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            Box(Modifier.width(2.dp).height(12.dp).background(caution))
            Box(Modifier.weight(1f).height(2.dp).background(caution.copy(alpha = 0.6f)))
        }
    }
}

// ---- Picture (wiki Reference-Subtitles-View-and-Storage §2, §5; Reference-Player-Layout §8) -------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PictureSheet(m: MediaUiState, a: MediaActions) {
    SheetTitle("Picture")
    Muted("Only on this device. Unless remembered for this file, they are your defaults for every file.")
    m.youTubeQuality?.let { YouTubeQualityPart(it, a.setYouTubeQuality) }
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
    } else {
        Muted(if (m.youTube) "YouTube's player shows the picture its own way." else "Nothing is playing.", Modifier.padding(top = 8.dp))
    }
    if (m.inScreen) {
        Rule()
        SheetSwitch("Show sync details over the video", m.showSyncDetails, onChange = a.setShowSyncDetails)
    }
}

fun volumeIcon(m: MediaUiState) = when {
    m.muted || m.volume <= 0 -> KinoIcons.volumeMuted
    m.volume < 50 -> KinoIcons.volumeLow
    else -> KinoIcons.volumeHigh
}

/** `+120 ms` / `-80 ms` / `0 ms`. */
fun offsetText(ms: Double): String = if (ms == 0.0) "0 ms" else String.format(Locale.ROOT, "%+d ms", ms.roundToInt())

/** The volume boost question, asked each run (Windows 0.6.0's texts, wiki Reference-Subtitles-View-and-Storage §3.2). */
@Composable
private fun BoostDialog(answer: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = { answer(false) },
        title = { Text(VolumeRules.WARNING_TITLE) },
        text = { Text(VolumeRules.WARNING) },
        // "Keep at 100%" is the accent (the safe choice), as on Windows.
        confirmButton = { FilledTonalButton(onClick = { answer(false) }) { Text(VolumeRules.KEEP) } },
        dismissButton = { TextButton(onClick = { answer(true) }) { Text(VolumeRules.BOOST_ANYWAY) } },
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
private fun Label(text: String, enabled: Boolean = true) {
    Text(
        text, Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
        color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
    )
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
private fun SheetSwitch(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        )
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/** The control row's buttons for the three sheets (wiki Reference-Player-Layout §6, right group). */
@Composable
fun SubtitlesButton(m: MediaUiState, open: (MediaSheet) -> Unit) {
    IconButton(onClick = { open(MediaSheet.Subtitles) }, enabled = m.available) {
        Icon(KinoIcons.subtitles, "Subtitles", tint = if (m.subtitlesOn && m.available) MaterialTheme.colorScheme.primary else androidx.compose.material3.LocalContentColor.current)
    }
}

/** Audio (the music-wave icon, Windows 0.6.0): the tracks, the personal sync offset and the volume. */
@Composable
fun AudioButton(m: MediaUiState, open: (MediaSheet) -> Unit) {
    IconButton(onClick = { open(MediaSheet.Audio) }) {
        Icon(KinoIcons.audioTrack, "Audio", tint = if (m.audioChanged) MaterialTheme.colorScheme.primary else androidx.compose.material3.LocalContentColor.current)
    }
}

/** Picture: zoom, pan, aspect, fit and the sync details. */
@Composable
fun PictureButton(m: MediaUiState, open: (MediaSheet) -> Unit) {
    IconButton(onClick = { open(MediaSheet.Picture) }) {
        Icon(KinoIcons.pictureAndSound, "Picture", tint = if (m.pictureChanged) MaterialTheme.colorScheme.primary else androidx.compose.material3.LocalContentColor.current)
    }
}

/** The Chapters button (C-12.16): the icon and the chapter playing (not in [compact] rows); only with chapters. */
@Composable
fun ChaptersButton(m: MediaUiState, open: (MediaSheet) -> Unit, compact: Boolean) {
    if (m.chapters.isEmpty()) return
    val name = Chapters.buttonName(m.chapters, m.chapterNow)
    if (compact) {
        IconButton(onClick = { open(MediaSheet.Chapters) }) { Icon(ChapterIcon, name) }
        return
    }
    TextButton(
        onClick = { open(MediaSheet.Chapters) },
        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.LocalContentColor.current),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
        modifier = Modifier.semantics { contentDescription = name },
    ) {
        Icon(ChapterIcon, null, Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            Chapters.buttonText(m.chapters, m.chapterNow), Modifier.widthIn(max = 140.dp), maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
        )
    }
}

/**
 * The Chapters list (Windows 0.6.0/0.6.1, wiki Reference-Player-Layout §9a): every chapter with its picture (160 dp wide,
 * as tall as its own shape; a placeholder in the video's shape until it's there), its time and its name; the one playing
 * in bold. A tap seeks there for everyone (with `playback.seek`) and closes the list.
 */
@Composable
private fun ChaptersSheet(m: MediaUiState, a: MediaActions, onDone: () -> Unit) {
    androidx.compose.runtime.LaunchedEffect(Unit) { a.chapterPictures() }
    SheetTitle(Chapters.title(m.chapters.size, m.canSeek))
    m.chapters.forEach { r -> ChapterRowView(r, r.index == m.chapterNow, m, if (m.canSeek) ({ a.seekChapter(r.time); onDone() }) else null) }
}

@Composable
private fun ChapterRowView(r: ChapterRow, current: Boolean, m: MediaUiState, onClick: (() -> Unit)?) {
    val thumb = m.chapterThumbs[r.index]
    val height = Chapters.thumbHeight(Chapters.THUMB_WIDTH, thumb?.second ?: m.videoAspect)
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.selectable(current, role = Role.Button, onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = r.accessibleName }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(Chapters.THUMB_WIDTH.dp).height(height.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            if (thumb != null) {
                val bitmap = androidx.compose.runtime.remember(thumb.first) { android.graphics.BitmapFactory.decodeFile(thumb.first)?.asImageBitmap() }
                if (bitmap != null) androidx.compose.foundation.Image(bitmap, null, Modifier.matchParentSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            }
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(r.timeText, style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(r.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, fontWeight = if (current) FontWeight.SemiBold else null,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

/** A chapters glyph (three bars, Material Symbols' "segment" shape), drawn here: the web's set has none. */
val ChapterIcon: androidx.compose.ui.graphics.vector.ImageVector by lazy {
    androidx.compose.ui.graphics.vector.ImageVector.Builder("chapters", 24.dp, 24.dp, 24f, 24f).apply {
        fun bar(x: Float, y: Float, w: Float) = addPath(
            androidx.compose.ui.graphics.vector.PathParser().parsePathString(
                "M${x + 1} ${y}h${w - 2}a1 1 0 0 1 0 2h-${w - 2}a1 1 0 0 1 0-2z",
            ).toNodes(),
            fill = androidx.compose.ui.graphics.SolidColor(Color.Black),
        )
        bar(3f, 6f, 18f)
        bar(9f, 11f, 12f)
        bar(3f, 16f, 18f)
    }.build()
}

private fun round(v: Double, step: Double) = (v / step).roundToInt() * step

