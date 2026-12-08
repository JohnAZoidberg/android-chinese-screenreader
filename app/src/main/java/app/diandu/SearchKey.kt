package app.diandu

import java.text.Normalizer
import java.util.Locale

private val umlaut = Regex("u(?:[\\u0300-\\u036f]*\\u0308|:)")
private val nonPinyin = Regex("[^a-z]")

internal fun pinyinSearchKey(text: String): String =
    Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(umlaut, "v")
        .replace(nonPinyin, "")

/** Split by Unicode code point so extension ideographs stay intact. */
internal fun wordCharacters(word: String): List<String> =
    word.codePoints().toArray().map { String(Character.toChars(it)) }
