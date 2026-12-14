package me.sriharan.kino.core.media

import me.sriharan.kino.core.protocol.SubMeta
import java.util.Locale

/**
 * One of the loaded file's tracks, as libmpv lists them ("audio", "video" or "sub"). The raw description (language,
 * title, codec, channels, forced) is kept for tracks for everyone (wiki Reference-Subtitles-View-and-Storage §3.4) and
 * to tell picture subtitles apart ([SubtitleStyle.isPictureCodec]).
 */
data class MediaTrack(
    val id: Int,
    val type: String,
    val label: String,
    val selected: Boolean,
    val external: Boolean = false,
    val lang: String? = null,
    val title: String? = null,
    val codec: String? = null,
    val channels: Int? = null,
    val forced: Boolean? = null,
    /** An external track libmpv reads from a link (YouTube's captions and audio languages), not a file on the device. */
    val remote: Boolean = false,
) {
    companion object {
        /** `title · LANG · codec · {n} ch`, the empty parts left out, else `Track {id}` (as Windows). */
        fun label(id: Int, title: String?, lang: String?, codec: String?, channels: Int?): String {
            val parts = listOf(title, lang?.uppercase(Locale.ROOT), codec, channels?.let { "$it ch" }).filter { !it.isNullOrBlank() }
            return if (parts.isEmpty()) "Track $id" else parts.joinToString(" · ")
        }
    }
}

/** What a viewer shows for one item (§1.4): kept in memory per item, never sent. */
sealed interface SubChoice {
    data object Off : SubChoice

    /** A text track inside the video file. */
    data class Embedded(val trackId: Int) : SubChoice

    /** A file someone shared with the screen. */
    data class Shared(val id: String) : SubChoice

    /** This viewer's own file: its name, and where the app keeps its copy. */
    data class Own(val name: String, val path: String) : SubChoice

    /**
     * A same-named subtitle file that came with the video (C-17.2): picked with it, in its folder, or shared to Kino
     * with it. Offered, never turned on by itself; choosing it loads it as [Own]. [ref] is where to read it (a URI).
     */
    data class Beside(val name: String, val ref: String) : SubChoice
}

/** Same-named subtitle files (C-17.2, the web's `matchesVideo`, wiki Reference-Subtitles-View-and-Storage §1.2). */
object BesideSubtitles {
    /** The subtitle formats Kino reads, by extension. */
    val extensions = setOf(".srt", ".vtt", ".ass", ".ssa")

    fun isSubtitle(name: String): Boolean {
        val dot = name.lastIndexOf('.')
        return dot >= 0 && name.substring(dot).lowercase() in extensions
    }

    private val language = Regex("\\.[a-z]{2,3}(-[a-z]{2})?$")

    private fun base(name: String) = name.replace(Regex("\\.[^.]+$"), "").lowercase()

    /**
     * `Film.srt`, `film.EN.srt` and `Film.pt-br.srt` belong to `Film.mkv`; `Film.eng.forced.srt` and
     * `Film.English.srt` don't: the bases (without the last extension, lower case) are equal, or are once one trailing
     * `.xx`, `.xxx`, `.xx-yy` or `.xxx-yy` is taken off the subtitle's.
     */
    fun matchesVideo(subName: String, videoName: String): Boolean {
        val sub = base(subName)
        val video = base(videoName)
        return sub == video || sub.replace(language, "") == video
    }

    /** The first kept file that belongs to [videoName] (the web keeps them in the order they came). */
    fun <T> forVideo(kept: List<Pair<String, T>>, videoName: String?): Pair<String, T>? =
        videoName?.let { v -> kept.firstOrNull { isSubtitle(it.first) && matchesVideo(it.first, v) } }

    /** Keeps [new] files after [kept]; a file with the same name as a kept one replaces it (the web's rule). */
    fun <T> keep(kept: List<Pair<String, T>>, new: List<Pair<String, T>>): List<Pair<String, T>> {
        val names = new.map { it.first }.toSet()
        return kept.filter { it.first !in names } + new.distinctBy { it.first }
    }
}

data class SubOption(val choice: SubChoice, val label: String)

/** The Subtitles sheet's rules (wiki Reference-Subtitles-View-and-Storage §1.2–§1.5), pure so they are tested. */
object SubtitleChoices {
    /**
     * Off · In the file: {label} (each) · Shared by {fromName}: {name} (each, this item) · Next to the video: {name}
     * (hidden once it is your file) · Your file: {name}.
     */
    fun options(
        tracks: List<MediaTrack>,
        shared: List<SubMeta>,
        itemId: String?,
        own: SubChoice.Own?,
        beside: SubChoice.Beside? = null,
    ): List<SubOption> = buildList {
        add(SubOption(SubChoice.Off, "Off"))
        tracks.filter { it.type == "sub" && !it.external }.forEach { add(SubOption(SubChoice.Embedded(it.id), "In the file: ${it.label}")) }
        if (itemId != null) shared.filter { it.itemId == itemId }.forEach { add(SubOption(SubChoice.Shared(it.id), "Shared by ${it.fromName}: ${it.name}")) }
        if (beside != null && beside.name != own?.name) add(SubOption(beside, "Next to the video: ${beside.name}"))
        own?.let { add(SubOption(it, "Your file: ${it.name}")) }
    }

    /**
     * What the list marks as chosen: the viewer's choice, or with none yet what libmpv selected by itself if that is an
     * embedded track (e.g. a default one), else Off (as Windows).
     */
    fun shown(choice: SubChoice?, tracks: List<MediaTrack>): SubChoice {
        if (choice != null) return choice
        val auto = tracks.firstOrNull { it.type == "sub" && it.selected && !it.external }
        return auto?.let { SubChoice.Embedded(it.id) } ?: SubChoice.Off
    }

    /** Choices of shared files that have left the screen's list fall back to Off (§1.3). */
    fun dropRemoved(choices: Map<String, SubChoice>, subs: List<SubMeta>): Map<String, SubChoice> {
        val ids = subs.map { it.id }.toSet()
        return choices.mapValues { (_, c) -> if (c is SubChoice.Shared && c.id !in ids) SubChoice.Off else c }
    }

    /**
     * Where the timing offset is kept: per subtitle file, by its name (the roadmap's C-17.10, as the web); an embedded
     * track by the video's media key and its track id. Off has none (the control is disabled).
     */
    fun offsetKey(choice: SubChoice, subs: List<SubMeta>, mediaKey: String?): String? = when (choice) {
        SubChoice.Off -> null
        is SubChoice.Own -> "file:${choice.name}"
        is SubChoice.Beside -> "file:${choice.name}"
        is SubChoice.Shared -> subs.firstOrNull { it.id == choice.id }?.let { "file:${it.name}" }
        is SubChoice.Embedded -> mediaKey?.let { "track:$it#${choice.trackId}" }
    }

    /** The chosen shared file may be unshared by its sharer, or by anyone with `subtitles.share` (the theatre checks rank). */
    fun unshareable(choice: SubChoice, subs: List<SubMeta>, selfId: String?, canShare: Boolean): SubMeta? {
        if (choice !is SubChoice.Shared) return null
        val meta = subs.firstOrNull { it.id == choice.id } ?: return null
        return if ((selfId != null && meta.from == selfId) || canShare) meta else null
    }
}
