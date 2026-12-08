package app.diandu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SentenceLookupTest {
    private val vocabulary = setOf("我", "喜歡", "喜", "學", "中文", "文", "桌子", "桌", "子")

    private fun split(text: String) = sentenceWords(text, 8) { word ->
        if (word in vocabulary) DictEntry(word, word, "", emptyList()) else null
    }

    @Test fun matchesLongestWordsInSentenceOrder() {
        assertEquals(listOf("我", "喜歡", "學", "中文"), split("我喜歡學中文。").map { it.text })
    }

    @Test fun punctuationPreventsJoiningAndRepeatedWordsStayInOrder() {
        assertEquals(listOf("桌", "子", "桌子", "桌子"), split("桌、子，桌子和桌子")
            .filter { it.entry != null }.map { it.text })
    }

    @Test fun unknownSupplementaryCharacterStaysWholeAndLatinTextIsSkipped() {
        val words = split("𠮷 Android 中文")
        assertEquals(listOf("𠮷", "中文"), words.map { it.text })
        assertNull(words.first().entry)
    }
}
