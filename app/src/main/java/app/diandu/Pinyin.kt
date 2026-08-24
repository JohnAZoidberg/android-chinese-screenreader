package app.diandu

/**
 * Converts CC-CEDICT numbered pinyin ("Zhong1 guo2", "lu:4 shi1") into
 * diacritic form ("Zhōng guó", "lǜ shī"), keeping the tone of each syllable
 * so it can be colored.
 */
object Pinyin {

    /** One rendered syllable: display text plus tone 1–5 (0 = not a pinyin syllable). */
    data class Syllable(val text: String, val tone: Int)

    private val MARKS = mapOf(
        'a' to "āáǎà", 'e' to "ēéěè", 'i' to "īíǐì",
        'o' to "ōóǒò", 'u' to "ūúǔù", 'ü' to "ǖǘǚǜ",
        'A' to "ĀÁǍÀ", 'E' to "ĒÉĚÈ", 'I' to "ĪÍǏÌ",
        'O' to "ŌÓǑÒ", 'U' to "ŪÚǓÙ", 'Ü' to "ǕǗǙǛ",
    )

    private val SYLLABLE_RE = Regex("""([a-zA-ZüÜ:]+)([1-5])""")

    fun render(numbered: String): List<Syllable> =
        numbered.trim().split(Regex("\\s+")).map { token ->
            val m = SYLLABLE_RE.matchEntire(token)
            if (m == null) {
                Syllable(token, 0)
            } else {
                val tone = m.groupValues[2].toInt()
                val body = m.groupValues[1].replace("u:", "ü").replace("U:", "Ü")
                Syllable(applyTone(body, tone), tone)
            }
        }

    fun renderToString(numbered: String): String =
        render(numbered).joinToString(" ") { it.text }

    private fun applyTone(syllable: String, tone: Int): String {
        if (tone == 5) return syllable // neutral tone, no mark
        val idx = markIndex(syllable) ?: return syllable
        val marked = MARKS[syllable[idx]]?.get(tone - 1) ?: return syllable
        return syllable.substring(0, idx) + marked + syllable.substring(idx + 1)
    }

    /** Standard placement: a > e > (o of "ou") > last vowel. */
    private fun markIndex(syllable: String): Int? {
        val lower = syllable.lowercase()
        lower.indexOf('a').let { if (it >= 0) return it }
        lower.indexOf('e').let { if (it >= 0) return it }
        lower.indexOf("ou").let { if (it >= 0) return it }
        return lower.indexOfLast { it in "iouü" }.takeIf { it >= 0 }
    }
}
