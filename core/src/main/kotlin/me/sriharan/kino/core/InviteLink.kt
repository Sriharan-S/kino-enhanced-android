package me.sriharan.kino.core

/**
 * An invite to a screen (spec §11): `kino://join/<theatreId>/<code>`, or the web form
 * `https://kino.sriharan.me/join#<theatreId>/<code>`, which opens the app.
 */
data class InviteLink(val theatreId: String, val code: String) {
    val appLink: String get() = "$SCHEME://join/$theatreId/$code"
    val webLink: String get() = "$WEB_PAGE#$theatreId/$code"

    companion object {
        const val SCHEME = "kino"
        const val WEB_PAGE = "https://kino.sriharan.me/join"

        // (?U): \s is Unicode whitespace, as in .NET.
        private val linkPattern =
            Regex("""(?U)^(?:kino://join/|https://[^/#?\s]+/(?:join/?)?#|)(?<theatre>[a-zA-Z][a-zA-Z0-9-]{1,30})/(?<code>[0-9A-Za-z]{6})/?$""")
        private val codePattern = Regex("^[0-9A-HJKMNP-TV-Z]{6}$")

        /** Parses an app link, a web link (invite page or web app), or "theatre/code". Returns null for anything else. */
        fun tryParse(text: String?): InviteLink? {
            if (text.isNullOrBlank()) return null
            val m = linkPattern.find(text.trim()) ?: return null
            val code = normaliseCode(m.groups["code"]!!.value)
            return if (codePattern.matches(code)) InviteLink(m.groups["theatre"]!!.value.lowercase(), code) else null
        }

        /**
         * Same normalisation as the theatre: upper case, and Crockford look-alikes I→1, L→1, O→0; spaces and dashes typed
         * for readability are dropped (C-6.2).
         */
        fun normaliseCode(code: String): String =
            code.filter { !it.isWhitespace() && it != '-' }
                .map { it.uppercaseChar() }.joinToString("")
                .replace('I', '1').replace('L', '1').replace('O', '0')
    }
}
