package app.diandu

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchKeyTest {
    @Test fun numberedMarkedAndUnmarkedPinyinMatch() {
        listOf("zhuo1 zi5", "zhuō zi", "ZHUOZI", "zhuō-zi").forEach {
            assertEquals("zhuozi", pinyinSearchKey(it))
        }
        assertEquals("xian", pinyinSearchKey("xī’ān"))
    }

    @Test fun umlautInputVariantsMatch() {
        listOf("lü4", "lǜ", "lu:4", "lv").forEach {
            assertEquals("lv", pinyinSearchKey(it))
        }
        assertEquals("lu", pinyinSearchKey("lù"))
    }

    @Test fun charactersKeepSupplementaryIdeographsIntact() {
        assertEquals(listOf("桌", "𠮷", "子"), wordCharacters("桌𠮷子"))
    }
}
