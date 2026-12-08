package me.sriharan.kino.core.media

import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** How the picture fills the video area (wiki Reference-Subtitles-View-and-Storage §2.1). */
@Serializable
enum class FitMode(val label: String) {
    Fit("Fit"), FitWidth("Fit width"), FitHeight("Fit height"), Stretch("Stretch"), Fill("Fill (crop)")
}

/** Zoom, pan, aspect and fit: local only, never sent (§2). The personal sync offset is kept apart ([PlayerPrefs]). */
@Serializable
data class ViewSettings(
    /** 1.0 = 100%; 0.5–4.0 in 5% steps. */
    val zoom: Double = 1.0,
    /** −1..1; 0 = centred. Positive shows more of the right / the bottom. Only while zoomed in. */
    val panX: Double = 0.0,
    val panY: Double = 0.0,
    /** "original" or one of [ASPECTS]. */
    val aspect: String = "original",
    val fit: FitMode = FitMode.Fit,
) {
    /** Clamped; zoom on 5% steps; pan saved as 0 at 100% or less (as Windows). */
    fun clamped(): ViewSettings {
        val z = (zoom.finiteOr(1.0).coerceIn(MIN_ZOOM, MAX_ZOOM) * 20).roundToInt() / 20.0
        return copy(
            zoom = z,
            panX = if (z > 1.0) panX.finiteOr(0.0).coerceIn(-1.0, 1.0) else 0.0,
            panY = if (z > 1.0) panY.finiteOr(0.0).coerceIn(-1.0, 1.0) else 0.0,
            aspect = if (aspect in ASPECTS) aspect else "original",
        )
    }

    /** Kino's own picture: 100%, centred, Original, Fit. */
    val isDefault: Boolean get() = clamped() == ViewSettings()

    companion object {
        const val MIN_ZOOM = 0.5
        const val MAX_ZOOM = 4.0
        val ASPECTS: List<String> = listOf("original", "16:9", "4:3", "21:9", "2.35:1", "1:1")

        fun aspectLabel(aspect: String) = if (aspect == "original") "Original" else aspect
    }
}

/** Maps [ViewSettings] onto libmpv's video properties (§2.3). Pure, so it is unit tested. */
object ViewMath {
    /** libmpv's `video-zoom` is log2-scaled: 0 = 100%, 1 = 200%, −1 = 50%. */
    fun mpvZoom(zoom: Double): Double = log2(zoom.coerceIn(ViewSettings.MIN_ZOOM, ViewSettings.MAX_ZOOM))

    /** `keepaspect` and `panscan`: Fit width / height letterbox or crop depending on the picture's and area's shapes. */
    fun fitProperties(fit: FitMode, videoAspect: Double, areaAspect: Double): Pair<Boolean, Double> {
        val wider = videoAspect >= areaAspect
        return when (fit) {
            FitMode.Stretch -> false to 0.0
            FitMode.Fill -> true to 1.0
            FitMode.FitWidth -> true to if (wider) 0.0 else 1.0
            FitMode.FitHeight -> true to if (wider) 1.0 else 0.0
            FitMode.Fit -> true to 0.0
        }
    }

    /** "original" → "-1" (no override); otherwise the ratio as libmpv takes it. */
    fun mpvAspect(aspect: String): String = if (aspect == "original") "-1" else aspect

    /** "16:9" → 1.777…; null for "original" or anything unreadable. */
    fun aspectOf(ratio: String): Double? {
        val parts = ratio.split(":")
        if (parts.size != 2) return null
        val w = parts[0].toDoubleOrNull() ?: return null
        val h = parts[1].toDoubleOrNull() ?: return null
        return if (w > 0 && h > 0) w / h else null
    }

    /** The picture's size in an area [w] × [h] before zoom, as the web computes it (`view.ts`). */
    fun pictureBox(fit: FitMode, videoAspect: Double, w: Double, h: Double): Pair<Double, Double> = when (fit) {
        FitMode.Fit -> min(w, h * videoAspect).let { it to it / videoAspect }
        FitMode.Fill -> max(w, h * videoAspect).let { it to it / videoAspect }
        FitMode.FitWidth -> w to w / videoAspect
        FitMode.FitHeight -> h * videoAspect to h
        FitMode.Stretch -> w to h
    }

    /**
     * libmpv's `video-pan-x` / `video-pan-y` for the web's pan rule (the checklist's choice, §12): the picture moves by
     * at most its overhang, and positive shows more of the right / bottom. libmpv's unit is a fraction of the scaled
     * picture, positive moving it right / down, hence the sign and the division.
     */
    fun mpvPan(v: ViewSettings, videoAspect: Double, w: Double, h: Double): Pair<Double, Double> {
        val c = v.clamped()
        if (w <= 0 || h <= 0 || videoAspect <= 0) return 0.0 to 0.0
        val (bw0, bh0) = pictureBox(c.fit, videoAspect, w, h)
        val bw = bw0 * c.zoom
        val bh = bh0 * c.zoom
        val x = if (bw > 0) -c.panX * max(0.0, (bw - w) / 2) / bw else 0.0
        val y = if (bh > 0) -c.panY * max(0.0, (bh - h) / 2) / bh else 0.0
        return (x + 0.0) to (y + 0.0) // + 0.0 turns −0 into 0
    }

    /** "0.####", invariant. */
    fun num(v: Double): String {
        val s = String.format(Locale.ROOT, "%.4f", v).trimEnd('0').trimEnd('.')
        return if (s == "-0") "0" else s
    }
}
