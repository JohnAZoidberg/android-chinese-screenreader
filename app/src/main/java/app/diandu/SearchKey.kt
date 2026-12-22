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

private val germanWord = Regex("[a-zäöüß]+")

internal fun germanKey(text: String): String =
    Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFC).replace("ß", "ss")

/** Keep the best matching sense for each word, excluding usage examples. */
internal fun germanTerms(definitions: String): Map<String, Pair<Int, String>> {
    val terms = mutableMapOf<String, Pair<Int, String>>()
    for (definition in definitions.split('/')) {
        val gloss = definition.substringBefore("Bsp.:").trimEnd(' ', ';')
        for (sense in gloss.split(';', ',')) {
            val key = germanKey(sense.substringBefore('(').trim())
            for (match in germanWord.findAll(key)) {
                val rank = when {
                    match.value == key -> 0
                    match.range.first == 0 -> 1
                    else -> 2
                }
                if (rank < (terms[match.value]?.first ?: 3)) terms[match.value] = rank to gloss
            }
        }
    }
    return terms
}
