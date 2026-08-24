package app.diandu

/**
 * Converts CC-CEDICT numbered pinyin ("Zhong1 guo2") into zhuyin/bopomofo
 * ("ㄓㄨㄥ ㄍㄨㄛˊ"). Tones: 1 unmarked, 2 ˊ, 3 ˇ, 4 ˋ, neutral prefixed ˙.
 * Falls back to diacritic pinyin for anything it cannot convert.
 */
object Zhuyin {

    fun render(numbered: String): List<Pinyin.Syllable> =
        numbered.trim().split(Regex("\\s+")).map { token ->
            val m = SYLLABLE_RE.matchEntire(token)
            if (m == null) {
                Pinyin.Syllable(token, 0)
            } else {
                val tone = m.groupValues[2].toInt()
                val body = m.groupValues[1].lowercase()
                    .replace("u:", "ü").replace('v', 'ü')
                val z = convert(body)
                if (z == null) Pinyin.render(token).first()
                else Pinyin.Syllable(decorate(z, tone, body), tone)
            }
        }

    fun renderToString(numbered: String): String =
        render(numbered).joinToString(" ") { it.text }

    private fun decorate(zhuyin: String, tone: Int, body: String): String = when (tone) {
        2 -> zhuyin + "ˊ"
        3 -> zhuyin + "ˇ"
        4 -> zhuyin + "ˋ"
        5 -> if (body == "r") zhuyin else "˙$zhuyin" // erhua ㄦ takes no dot
        else -> zhuyin
    }

    private fun convert(body: String): String? {
        STANDALONE[body]?.let { return it }
        val initial = INITIALS.firstOrNull { body.startsWith(it.first) }
            ?: return FINALS[body] // vowel-initial syllable: a, ai, ou, en, …
        var final = body.substring(initial.first.length)
        if (final.isEmpty()) return null
        // After j/q/x a written "u" is actually ü (ju = ㄐㄩ), but "iu" is not.
        if (initial.first in JQX && final[0] == 'u') final = "ü" + final.substring(1)
        // zhi/chi/shi/ri/zi/ci/si: the "i" is inherent in the initial.
        if (final == "i" && initial.first in RETROFLEX_SIBILANT) return initial.second
        return FINALS[final]?.let { initial.second + it }
    }

    private val SYLLABLE_RE = Regex("""([a-zA-ZüÜ:]+)([1-5])""")
    private val JQX = setOf("j", "q", "x")
    private val RETROFLEX_SIBILANT = setOf("zh", "ch", "sh", "r", "z", "c", "s")

    // Longest first so zh/ch/sh win over z/c/s/h.
    private val INITIALS = listOf(
        "zh" to "ㄓ", "ch" to "ㄔ", "sh" to "ㄕ",
        "b" to "ㄅ", "p" to "ㄆ", "m" to "ㄇ", "f" to "ㄈ",
        "d" to "ㄉ", "t" to "ㄊ", "n" to "ㄋ", "l" to "ㄌ",
        "g" to "ㄍ", "k" to "ㄎ", "h" to "ㄏ",
        "j" to "ㄐ", "q" to "ㄑ", "x" to "ㄒ",
        "r" to "ㄖ", "z" to "ㄗ", "c" to "ㄘ", "s" to "ㄙ",
    )

    // Whole syllables with no (written) initial: y-/w-/yu- forms, er, erhua r.
    private val STANDALONE = mapOf(
        "yi" to "ㄧ", "ya" to "ㄧㄚ", "yo" to "ㄧㄛ", "ye" to "ㄧㄝ",
        "yai" to "ㄧㄞ", "yao" to "ㄧㄠ", "you" to "ㄧㄡ", "yan" to "ㄧㄢ",
        "yin" to "ㄧㄣ", "yang" to "ㄧㄤ", "ying" to "ㄧㄥ", "yong" to "ㄩㄥ",
        "wu" to "ㄨ", "wa" to "ㄨㄚ", "wo" to "ㄨㄛ", "wai" to "ㄨㄞ",
        "wei" to "ㄨㄟ", "wan" to "ㄨㄢ", "wen" to "ㄨㄣ", "wang" to "ㄨㄤ",
        "weng" to "ㄨㄥ",
        "yu" to "ㄩ", "yue" to "ㄩㄝ", "yuan" to "ㄩㄢ", "yun" to "ㄩㄣ",
        "er" to "ㄦ", "r" to "ㄦ",
    )

    private val FINALS = mapOf(
        "a" to "ㄚ", "o" to "ㄛ", "e" to "ㄜ", "ê" to "ㄝ",
        "ai" to "ㄞ", "ei" to "ㄟ", "ao" to "ㄠ", "ou" to "ㄡ",
        "an" to "ㄢ", "en" to "ㄣ", "ang" to "ㄤ", "eng" to "ㄥ",
        "ong" to "ㄨㄥ", "er" to "ㄦ",
        "i" to "ㄧ", "ia" to "ㄧㄚ", "io" to "ㄧㄛ", "ie" to "ㄧㄝ",
        "iai" to "ㄧㄞ", "iao" to "ㄧㄠ", "iu" to "ㄧㄡ", "ian" to "ㄧㄢ",
        "in" to "ㄧㄣ", "iang" to "ㄧㄤ", "ing" to "ㄧㄥ", "iong" to "ㄩㄥ",
        "u" to "ㄨ", "ua" to "ㄨㄚ", "uo" to "ㄨㄛ", "uai" to "ㄨㄞ",
        "ui" to "ㄨㄟ", "uan" to "ㄨㄢ", "un" to "ㄨㄣ", "uang" to "ㄨㄤ",
        "ueng" to "ㄨㄥ",
        "ü" to "ㄩ", "üe" to "ㄩㄝ", "üan" to "ㄩㄢ", "ün" to "ㄩㄣ",
    )
}
