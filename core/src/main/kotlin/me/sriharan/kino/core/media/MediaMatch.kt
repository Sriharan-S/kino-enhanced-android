package me.sriharan.kino.core.media

import me.sriharan.kino.core.protocol.Item
import java.text.Collator
import java.util.TreeSet
import kotlin.math.abs
import kotlin.math.max

/**
 * A media file on this device. Its path never leaves the device; only name and duration are shared (§13.2). On Android
 * the path is a content:// address, which says nothing about the file's name: [displayName] gives it.
 */
data class LocalFile(val path: String, val duration: Double?, val displayName: String? = null) {
    /** [displayName], else the part after the last '/' or '\' (as Path.GetFileName on Windows). */
    val name: String get() = displayName ?: path.substring(path.lastIndexOfAny(charArrayOf('/', '\\')) + 1)
}

/** How a viewer's file compares with the host's (§13.5). The host's file is the reference. */
enum class MatchKind {
    /** Duration within tolerance and the same name. */
    MATCH,

    /** Duration within tolerance, different name: almost certainly the same video. */
    LIKELY_MATCH,

    /** Duration differs. Shown as a warning; never blocks playback. */
    MISMATCH,
}

/** File matching for local playlist items: natural sort, the §13.5 check, and auto-mapping (§13.4). */
object MediaMatch {
    /** Media extensions offered when adding a folder (libmpv plays far more; this keeps folders tidy). Ignores case. */
    val mediaExtensions: Set<String> = TreeSet(String.CASE_INSENSITIVE_ORDER).apply {
        addAll(
            listOf(
                ".mkv", ".mp4", ".m4v", ".avi", ".mov", ".webm", ".wmv", ".flv", ".ts", ".m2ts", ".mts", ".mpg", ".mpeg",
                ".ogv", ".3gp", ".vob", ".divx", ".rmvb", ".mp3", ".flac", ".m4a", ".aac", ".ogg", ".opus", ".wav",
            )
        )
    }

    /** Same video if durations differ by at most max(2 s, 0.5% of the host's duration). */
    fun tolerance(hostDuration: Double): Double = max(2.0, hostDuration * 0.005)

    fun durationMatches(host: Double?, local: Double?): Boolean =
        host != null && local != null && abs(host - local) <= tolerance(host)

    /** Ignores case and extension, and treats runs of whitespace, '.', '_' and '-' as one space. */
    fun normaliseName(name: String): String {
        val ext = extensionOf(name)
        val stem = if (ext.length in 2..6 && ' ' !in ext) name.substring(0, name.length - ext.length) else name
        val sb = StringBuilder(stem.length)
        var gap = false
        for (c in stem) {
            val ch = c.lowercaseChar()
            if (ch.isWhitespace() || ch == '.' || ch == '_' || ch == '-') {
                gap = sb.isNotEmpty()
                continue
            }
            if (gap) sb.append(' ')
            gap = false
            sb.append(ch)
        }
        return sb.toString()
    }

    /** Path.GetExtension: from the last '.' after the last separator, empty if none or if the name ends with '.'. */
    private fun extensionOf(path: String): String {
        for (i in path.indices.reversed()) {
            val ch = path[i]
            if (ch == '.') return if (i != path.length - 1) path.substring(i) else ""
            if (ch == '/' || ch == '\\') break
        }
        return ""
    }

    fun nameMatches(a: String, b: String): Boolean = normaliseName(a) == normaliseName(b)

    /** Duration first, then name. An unknown duration on either side counts as a mismatch only if names differ. */
    fun compare(hostItem: Item, file: LocalFile): MatchKind {
        val nameOk = nameMatches(hostItem.name, file.name)
        if (hostItem.duration == null || file.duration == null) return if (nameOk) MatchKind.MATCH else MatchKind.MISMATCH
        val durationOk = durationMatches(hostItem.duration, file.duration)
        return if (durationOk) (if (nameOk) MatchKind.MATCH else MatchKind.LIKELY_MATCH) else MatchKind.MISMATCH
    }

    /**
     * Maps local playlist items to candidate files: duration first, then name (§13.4). Each file is used once. Items
     * already in [existing] keep their mapping. Items with no acceptable file stay unmapped.
     */
    fun autoMap(
        items: Iterable<Item>,
        candidates: Collection<LocalFile>,
        existing: Map<String, LocalFile>? = null,
    ): Map<String, LocalFile> {
        val map = LinkedHashMap<String, LocalFile>()
        val used = TreeSet(String.CASE_INSENSITIVE_ORDER)
        val local = items.filter { it.isLocal }

        for (item in local) {
            val kept = existing?.get(item.id) ?: continue
            map[item.id] = kept
            used.add(kept.path)
        }

        // Best matches first, so a weaker match can't take a file that is a perfect match for a later item.
        class Pair(val item: Item, val file: LocalFile, val score: Int, val gap: Double)
        val pairs = local
            .filter { it.id !in map }
            .flatMap { item -> candidates.map { file -> Pair(item, file, score(item, file), durationGap(item, file)) } }
            .filter { it.score > 0 }
            .sortedWith(compareByDescending<Pair> { it.score }.thenBy { it.gap })

        for (p in pairs) {
            if (p.item.id in map || p.file.path in used) continue
            map[p.item.id] = p.file
            used.add(p.file.path)
        }
        return map
    }

    /**
     * Files that are already on the playlist, so adding them again would duplicate an item: those mapped to an item of
     * the same name. A file that matches only by length is added (another episode can be as long as one with no copy
     * here; a duplicate can be removed, a file that silently isn't added can't be noticed). Paths compare ignoring case.
     */
    fun alreadyOnPlaylist(items: Iterable<Item>, mapping: Map<String, LocalFile>): Set<String> {
        val names = LinkedHashMap<String, String>()
        for (i in items) if (i.isLocal) {
            require(i.id !in names) { "An item with the same key has already been added. Key: ${i.id}" }
            names[i.id] = i.name
        }
        return mapping.entries
            .filter { (id, file) -> names[id]?.let { n -> nameMatches(n, file.name) } == true }
            .mapTo(TreeSet(String.CASE_INSENSITIVE_ORDER)) { it.value.path }
    }

    /** 3 = duration and name, 2 = duration only, 1 = name only (shown as a mismatch), 0 = no match. */
    private fun score(item: Item, file: LocalFile): Int {
        val name = nameMatches(item.name, file.name)
        val duration = durationMatches(item.duration, file.duration)
        return if (duration && name) 3 else if (duration) 2 else if (name) 1 else 0
    }

    private fun durationGap(item: Item, file: LocalFile): Double =
        if (item.duration != null && file.duration != null) abs(item.duration - file.duration) else Double.MAX_VALUE

    /** A–Z with numbers compared by value ("EP 2" before "EP 10"), ignoring case (§13.3). */
    fun naturalCompare(a: String?, b: String?): Int {
        if (a === b) return 0
        if (a == null) return -1
        if (b == null) return 1
        var collator: Collator? = null
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (a[i].isAsciiDigit() && b[j].isAsciiDigit()) {
                val si = i
                val sj = j
                while (i < a.length && a[i].isAsciiDigit()) i++
                while (j < b.length && b[j].isAsciiDigit()) j++
                val da = a.substring(si, i).trimStart('0')
                val db = b.substring(sj, j).trimStart('0')
                if (da.length != db.length) return da.length.compareTo(db.length)
                val c = da.compareTo(db)
                if (c != 0) return c.coerceIn(-1, 1)
                continue
            }
            // One character each, by the device locale's collation, case ignored (CurrentCulture, IgnoreCase).
            val col = collator ?: Collator.getInstance().apply { strength = Collator.SECONDARY }.also { collator = it }
            val cc = col.compare(a[i].toString(), b[j].toString())
            if (cc != 0) return cc
            i++
            j++
        }
        return (a.length - i).compareTo(b.length - j)
    }

    val naturalComparer: Comparator<String?> = Comparator(::naturalCompare)

    private fun Char.isAsciiDigit(): Boolean = this in '0'..'9'
}
