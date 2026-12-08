package app.diandu

internal data class SearchResult(val isSentence: Boolean, val words: List<SentenceWord>)

internal data class SentenceWord(val text: String, val entry: DictEntry?)

/** Longest dictionary match at each position, without crossing punctuation or spaces. */
internal fun sentenceWords(
    text: String,
    maxWordLength: Int,
    lookup: (String) -> DictEntry?,
): List<SentenceWord> {
    val chars = wordCharacters(text)
    val cached = mutableMapOf<String, DictEntry?>()
    val words = mutableListOf<SentenceWord>()
    var start = 0
    while (start < chars.size) {
        val codePoint = chars[start].codePointAt(0)
        if (Character.UnicodeScript.of(codePoint) != Character.UnicodeScript.HAN) {
            start++
            continue
        }

        var end = start + 1
        while (end < minOf(start + maxWordLength, chars.size) &&
            Character.UnicodeScript.of(chars[end].codePointAt(0)) == Character.UnicodeScript.HAN
        ) {
            end++
        }

        var match: SentenceWord? = null
        while (end > start) {
            val word = chars.subList(start, end).joinToString("")
            val entry = if (cached.containsKey(word)) cached[word] else lookup(word).also {
                cached[word] = it
            }
            if (entry != null) {
                match = SentenceWord(word, entry)
                break
            }
            end--
        }
        words.add(match ?: SentenceWord(chars[start], null))
        start = if (match == null) start + 1 else end
    }
    return words
}
