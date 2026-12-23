package app.diandu

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderNavigationTest {
    @Test fun forwardAfterShrinkingFromEitherTapStartsAtSecondCharacter() {
        val text = "桌子中文"
        val order = text.indices.map { CharRef(0, it) }
        fun find(index: Int, forward: Boolean) = Dictionary.findWord(text, index, forward) { word ->
            if (word in setOf("桌子", "桌", "子", "中文"))
                listOf(DictEntry(word, word, "", emptyList())) else emptyList()
        }!!
        for (tap in 0..1) {
            val full = find(tap, false)
            assertEquals("桌子", full.word)
            val shortened = full.copy(word = "桌", length = 1)
            val next = stepTarget(order, order[tap], shortened, 1)!!
            assertEquals(1, next.index)
            val second = find(next.index, true)
            assertEquals("子", second.word)
            assertEquals("中文", find(stepTarget(order, next, second, 1)!!.index, true).word)
        }
    }
}
