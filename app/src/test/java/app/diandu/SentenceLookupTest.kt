package app.diandu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceLookupTest {
    @Test fun bilingualLookupKeepsBothSourcesAndSingleLanguageMatches() {
        val en = DictEntry("水", "水", "shui3", listOf("water"))
        val de = en.copy(defs = listOf("Wasser"))
        val both = bilingualEntries(listOf(en), listOf(de))
        assertEquals(listOf(en.copy(language = "EN"), de.copy(language = "DE")), both)
        assertEquals(both.takeLast(1), bilingualEntries(emptyList(), listOf(de)))
        assertEquals(both.take(1), bilingualEntries(listOf(en), emptyList()))
    }

    private val vocabulary = setOf("我", "喜歡", "喜", "學", "中文", "文", "桌子", "桌", "子")

    private fun split(text: String) = sentenceWords(text, 8) { word ->
        if (word in vocabulary) listOf(DictEntry(word, word, "", emptyList())) else emptyList()
    }

    @Test fun matchesLongestWordsInSentenceOrder() {
        assertEquals(listOf("我", "喜歡", "學", "中文"), split("我喜歡學中文。").map { it.text })
    }

    @Test fun punctuationPreventsJoiningAndRepeatedWordsStayInOrder() {
        assertEquals(listOf("桌", "子", "桌子", "桌子"), split("桌、子，桌子和桌子")
            .filter { it.entries.isNotEmpty() }.map { it.text })
    }

    @Test fun unknownSupplementaryCharacterStaysWholeAndLatinTextIsSkipped() {
        val words = split("𠮷 Android 中文")
        assertEquals(listOf("𠮷", "中文"), words.map { it.text })
        assertTrue(words.first().entries.isEmpty())
    }

    @Test fun sentenceRetainsAllReadingsAndShowsLexicalMeaningFirst() {
        val surname = DictEntry("查", "查", "Zha1", listOf("surname Zha"))
        val verb = DictEntry("查", "查", "cha2", listOf("to research", "to check", "to investigate"))
        val variant = DictEntry("查", "查", "zha1", listOf("variant of 楂[zha1]"))
        val entries = listOf(surname, verb, variant)
        val word = sentenceWords("查。", 8) { if (it == "查") entries else emptyList() }.single()
        assertEquals(entries, word.entries)
        assertEquals(listOf(
            ReadingPreview("cha2", verb.defs),
            ReadingPreview("Zha1", surname.defs + variant.defs)
        ), readingPreviews(word.entries))
    }

    @Test fun differentTonesRemainSeparateReadings() {
        val readings = readingPreviews(listOf(
            DictEntry("了", "了", "le5", listOf("completed action marker")),
            DictEntry("了", "了", "liao3", listOf("to finish")),
            DictEntry("了", "了", "liao4", listOf("to look out"))
        ))
        assertEquals(listOf("le5", "liao3", "liao4"), readings.map { it.pinyin })
    }
}
