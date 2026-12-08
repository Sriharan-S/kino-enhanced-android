package me.sriharan.kino.core.chat

/**
 * A viewer's colour in chat pop-ups (owner design 2026-12-08, the same on Windows, the web and Android): eight fixed
 * colours, picked by a 32-bit FNV-1a hash of the viewer id's UTF-16 units, mod 8. No viewer id (a system message): 0.
 * Port of the web's `src/core/chatColors.ts`.
 */
object ChatColors {
    /** ARGB: #CFBDFF, #FFB1C8, #FFB4A1, #FFC774, #C5E17A, #7FDBB6, #83CFFF, #B9C8FF. */
    val PALETTE: LongArray = longArrayOf(
        0xFFCFBDFF, 0xFFFFB1C8, 0xFFFFB4A1, 0xFFFFC774, 0xFFC5E17A, 0xFF7FDBB6, 0xFF83CFFF, 0xFFB9C8FF,
    )

    /** The avatar's initial and text colour on it: #141218. */
    const val ON_AVATAR: Long = 0xFF141218

    /** 32-bit FNV-1a over the UTF-16 units of [id]. */
    fun hash(id: String): UInt {
        var h = 0x811C9DC5u
        for (c in id) {
            h = h xor c.code.toUInt()
            h *= 0x01000193u
        }
        return h
    }

    /** The palette index for [viewerId] (0 when there is none). */
    fun index(viewerId: String?): Int = if (viewerId.isNullOrEmpty()) 0 else (hash(viewerId) % PALETTE.size.toUInt()).toInt()

    fun colour(viewerId: String?): Long = PALETTE[index(viewerId)]

    /** The first letter or digit of [name], upper-cased, or "?". */
    fun initial(name: String?): String {
        val s = name ?: return "?"
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            if (Character.isLetterOrDigit(cp)) return String(Character.toChars(cp)).uppercase()
            i += Character.charCount(cp)
        }
        return "?"
    }
}
