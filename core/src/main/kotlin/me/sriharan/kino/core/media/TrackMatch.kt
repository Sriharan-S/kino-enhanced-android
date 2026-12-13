package me.sriharan.kino.core.media

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.util.Locale

/**
 * A track as the setter's player describes it for tracks for everyone (docs §13.8, protocol `Item.tracks`): its place
 * among the tracks of its kind that come with the video (from 1), and what is known of it.
 */
data class TrackDesc(
    val index: Int,
    val lang: String? = null,
    val title: String? = null,
    val codec: String? = null,
    val channels: Int? = null,
    val forced: Boolean? = null,
)

/** A choice for everyone: Off (subtitles only) or a described track. */
sealed interface TrackChoice {
    data object Off : TrackChoice
    data class Track(val desc: TrackDesc) : TrackChoice
}

/** A lock as it applies on this device: the indexes of this device's tracks that may be picked, and whether Off may. */
data class AllowedSet(val indexes: Set<Int>, val off: Boolean) {
    fun allows(choice: TrackChoice): Boolean = when (choice) {
        TrackChoice.Off -> off
        is TrackChoice.Track -> choice.desc.index in indexes
    }
}

/**
 * Matching a described track to this device's tracks (docs §13.8 "Matching", wiki Reference-Subtitles-View-and-Storage
 * §3.4), the same in every client and checked against the shared vectors in `protocol/track-vectors` (C-12.18).
 */
object TrackMatch {
    /** Libmpv's own tracks that come with the video: not files the viewer or someone else added. */
    val fromTheFile: (MediaTrack) -> Boolean = { !it.external }

    /**
     * This device's tracks of [type] ("audio" or "sub") that can be chosen for everyone, in the player's order, each
     * with its description ([TrackDesc.index] from 1). [comesWithVideo] decides which count: by default libmpv's
     * non-external tracks; natively played YouTube passes its captions and audio languages too (they are external
     * tracks in libmpv but come with the video, §3.4).
     */
    fun describe(tracks: List<MediaTrack>, type: String, comesWithVideo: (MediaTrack) -> Boolean = fromTheFile): List<Pair<MediaTrack, TrackDesc>> =
        tracks.filter { it.type == type && comesWithVideo(it) }.mapIndexed { i, t ->
            t to TrackDesc(
                index = i + 1,
                lang = t.lang?.trim()?.takeIf { it.isNotEmpty() && !it.equals("und", ignoreCase = true) && LANG.matches(it) && it.length <= 16 },
                title = t.title?.trim()?.replace(SPACES, " ")?.takeIf { it.isNotEmpty() }?.take(100),
                codec = t.codec?.trim()?.takeIf { CODEC.matches(it) },
                channels = if (type == "audio") t.channels?.takeIf { it in 1..64 } else null,
                forced = if (type == "sub") t.forced else null,
            )
        }

    /** Primary subtag, lower case, ISO 639-2 → 639-1 where one exists; und/mul/zxx/empty → null. */
    fun norm(tag: String?): String? {
        val primary = tag?.trim()?.substringBefore('-')?.substringBefore('_')?.lowercase(Locale.ROOT) ?: return null
        if (primary.isEmpty() || primary in NO_LANGUAGE) return null
        return ISO639_2_TO_1[primary] ?: primary
    }

    /** The whole tag in lower case with its primary subtag normalised ("pt-BR" → "pt-br", "por" → "pt"). */
    fun fullTag(tag: String?): String? {
        val p = norm(tag) ?: return null
        val rest = tag!!.trim().lowercase(Locale.ROOT).replace('_', '-').substringAfter('-', "")
        return if (rest.isEmpty()) p else "$p-$rest"
    }

    /** Titles compare without case and with whitespace runs collapsed, trimmed. */
    fun sameTitle(a: String?, b: String?): Boolean {
        if (a == null || b == null) return false
        return a.trim().replace(SPACES, " ").lowercase(Locale.ROOT) == b.trim().replace(SPACES, " ").lowercase(Locale.ROOT)
    }

    private fun score(t: TrackDesc, r: TrackDesc): Int {
        var s = 0
        if (t.title != null && r.title != null && sameTitle(t.title, r.title)) s += 4
        if (t.codec != null && r.codec != null && t.codec.equals(r.codec, ignoreCase = true)) s += 2
        if (t.channels != null && r.channels != null && t.channels == r.channels) s += 2
        if (t.forced != null && r.forced != null && t.forced == r.forced) s += 1
        val ft = fullTag(t.lang)
        if (ft != null && ft == fullTag(r.lang)) s += 1
        if (t.index == r.index) s += 1
        return s
    }

    /** The track of [tracks] that [want] means: Off for Off, the best candidate, or null (no match). */
    fun match(want: TrackChoice, tracks: List<TrackDesc>): TrackChoice? {
        val r = when (want) {
            TrackChoice.Off -> return TrackChoice.Off
            is TrackChoice.Track -> want.desc
        }
        val lang = norm(r.lang)
        val candidates = when {
            lang != null -> tracks.filter { norm(it.lang) == lang }.ifEmpty {
                tracks.filter { norm(it.lang) == null && sameTitle(it.title, r.title) }
            }
            r.title != null -> tracks.filter { sameTitle(it.title, r.title) }
            else -> tracks.filter { it.index == r.index }
        }
        val best = candidates.sortedWith(compareByDescending<TrackDesc> { score(it, r) }.thenBy { it.index }).firstOrNull() ?: return null
        return TrackChoice.Track(best)
    }

    /** A lock on this device: every allowed entry's match (+ Off); null when nothing matched (the lock doesn't apply). */
    fun allowedSet(allowed: List<TrackChoice>, tracks: List<TrackDesc>): AllowedSet? {
        val matches = allowed.mapNotNull { match(it, tracks) }
        val indexes = matches.filterIsInstance<TrackChoice.Track>().map { it.desc.index }.toSortedSet()
        val off = TrackChoice.Off in matches
        return if (indexes.isEmpty() && !off) null else AllowedSet(indexes, off)
    }

    /** `title · LANG · codec · {n} ch`, `· Forced` for forced subtitles, `Track {index}`, or `Off`. */
    fun label(choice: TrackChoice): String {
        val d = when (choice) {
            TrackChoice.Off -> return "Off"
            is TrackChoice.Track -> choice.desc
        }
        val parts = listOfNotNull(d.title, d.lang?.uppercase(Locale.ROOT), d.codec, d.channels?.let { "$it ch" })
            .filter { it.isNotBlank() }.toMutableList()
        if (d.forced == true) parts += "Forced"
        return if (parts.isEmpty()) "Track ${d.index}" else parts.joinToString(" · ")
    }

    // ---- JSON (protocol §9.2) ------------------------------------------------------------------

    /** A choice from the protocol: `"off"` or a track object; anything else is null. */
    fun parse(e: JsonElement?): TrackChoice? {
        if (e == null || e is JsonNull) return null
        if (e is JsonPrimitive) return if (e.isString && e.content == "off") TrackChoice.Off else null
        if (e !is JsonObject) return null
        fun s(k: String) = (e[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val index = (e["index"] as? JsonPrimitive)?.intOrNull ?: return null
        return TrackChoice.Track(
            TrackDesc(index, s("lang"), s("title"), s("codec"), (e["channels"] as? JsonPrimitive)?.intOrNull, (e["forced"] as? JsonPrimitive)?.booleanOrNull),
        )
    }

    /** A choice as sent: `"off"` or `{ index, lang?, title?, codec?, channels?, forced? }` (absent fields left out). */
    fun toJson(choice: TrackChoice): JsonElement = when (choice) {
        TrackChoice.Off -> JsonPrimitive("off")
        is TrackChoice.Track -> JsonObject(
            buildMap {
                val d = choice.desc
                put("index", JsonPrimitive(d.index))
                d.lang?.let { put("lang", JsonPrimitive(it)) }
                d.title?.let { put("title", JsonPrimitive(it)) }
                d.codec?.let { put("codec", JsonPrimitive(it)) }
                d.channels?.let { put("channels", JsonPrimitive(it)) }
                d.forced?.let { put("forced", JsonPrimitive(it)) }
            },
        )
    }

    /** A JSON track for tests and the vectors. */
    fun parseTrack(e: JsonElement): TrackDesc = (parse(e) as TrackChoice.Track).desc

    private val SPACES = Regex("\\s+")
    private val LANG = Regex("^[A-Za-z]{1,8}(-[A-Za-z0-9]{1,8})*$")
    private val CODEC = Regex("^[A-Za-z0-9][A-Za-z0-9_.+-]{0,31}$")
    private val NO_LANGUAGE = setOf("und", "mul", "zxx", "mis")

    /** ISO 639-2 (bibliographic and terminology codes) → ISO 639-1, for every language that has a 639-1 code. */
    val ISO639_2_TO_1: Map<String, String> = """
        aar aa abk ab afr af aka ak alb sq sqi sq amh am ara ar arg an arm hy hye hy asm as ava av ave ae aym ay aze az
        bak ba bam bm baq eu eus eu bel be ben bn bis bi bod bo tib bo bos bs bre br bul bg bur my mya my cat ca ces cs
        cze cs cha ch che ce chi zh zho zh chu cu chv cv cor kw cos co cre cr cym cy wel cy dan da deu de ger de div dv
        dut nl nld nl dzo dz ell el gre el eng en epo eo est et ewe ee fao fo fas fa per fa fij fj fin fi fra fr fre fr
        fry fy ful ff geo ka kat ka gla gd gle ga glg gl glv gv grn gn guj gu hat ht hau ha heb he her hz hin hi hmo ho
        hrv hr hun hu ibo ig ice is isl is ido io iii ii iku iu ile ie ina ia ind id ipk ik ita it jav jv jpn ja kal kl
        kan kn kas ks kau kr kaz kk khm km kik ki kin rw kir ky kom kv kon kg kor ko kua kj kur ku lao lo lat la lav lv
        lim li lin ln lit lt ltz lb lub lu lug lg mac mk mkd mk mah mh mal ml mao mi mri mi mar mr may ms msa ms mlg mg
        mlt mt mon mn nau na nav nv nbl nr nde nd ndo ng nep ne nno nn nob nb nor no nya ny oci oc oji oj ori or orm om
        oss os pan pa pli pi pol pl por pt pus ps que qu roh rm ron ro rum ro run rn rus ru sag sg san sa sin si slk sk
        slo sk slv sl sme se smo sm sna sn snd sd som so sot st spa es srd sc srp sr ssw ss sun su swa sw swe sv tah ty
        tam ta tat tt tel te tgk tg tgl tl tha th tir ti ton to tsn tn tso ts tuk tk tur tr twi tw uig ug ukr uk urd ur
        uzb uz ven ve vie vi vol vo wln wa wol wo xho xh yid yi yor yo zha za zul zu
    """.trim().split(Regex("\\s+")).chunked(2).associate { (a, b) -> a to b }
}
