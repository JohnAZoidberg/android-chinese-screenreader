package app.diandu

import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan

/** Tone colors: 1 red, 2 green, 3 blue, 4 purple, 5 (neutral) gray. */
object ToneColors {
    private val DARK = intArrayOf(
        0xFFEF5350.toInt(), 0xFF66BB6A.toInt(), 0xFF42A5F5.toInt(),
        0xFFBA68C8.toInt(), 0xFFB0BEC5.toInt(),
    )
    private val LIGHT = intArrayOf(
        0xFFD32F2F.toInt(), 0xFF2E7D32.toInt(), 0xFF1565C0.toInt(),
        0xFF8E24AA.toInt(), 0xFF78909C.toInt(),
    )

    /** Color for tone 1–5, or [fallback] for anything else. */
    fun color(tone: Int, dark: Boolean, fallback: Int): Int =
        if (tone in 1..5) (if (dark) DARK else LIGHT)[tone - 1] else fallback

    /** Tone of each character of [word], from its numbered pinyin, or null
     *  when the syllables don't line up one-to-one with the characters. */
    fun tonesFor(word: String, numberedPinyin: String): List<Int>? {
        val syllables = Pinyin.render(numberedPinyin)
        return if (syllables.size == word.codePointCount(0, word.length)) syllables.map { it.tone }
        else null
    }

    /** [word] with each character colored by its tone; unchanged if the
     *  pronunciation doesn't align with the characters. */
    fun colorize(word: String, numberedPinyin: String?, dark: Boolean, fallback: Int): CharSequence {
        val tones = numberedPinyin?.let { tonesFor(word, it) } ?: return word
        val out = SpannableString(word)
        var i = 0
        for (tone in tones) {
            val end = word.offsetByCodePoints(i, 1)
            out.setSpan(ForegroundColorSpan(color(tone, dark, fallback)), i, end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            i = end
        }
        return out
    }
}
