package app.diandu

import org.junit.Assert.assertEquals
import org.junit.Test

class PinyinTest {
    @Test fun basicTones() {
        assertEquals("zhōng guó", Pinyin.renderToString("zhong1 guo2"))
        assertEquals("nǐ hǎo", Pinyin.renderToString("ni3 hao3"))
        assertEquals("mà", Pinyin.renderToString("ma4"))
        assertEquals("ma", Pinyin.renderToString("ma5"))
    }

    @Test fun placementRules() {
        // a wins
        assertEquals("hǎo", Pinyin.renderToString("hao3"))
        // e wins over i/u
        assertEquals("xiě", Pinyin.renderToString("xie3"))
        // ou puts the mark on o
        assertEquals("gǒu", Pinyin.renderToString("gou3"))
        // otherwise last vowel (iu -> u, ui -> i)
        assertEquals("liù", Pinyin.renderToString("liu4"))
        assertEquals("shuǐ", Pinyin.renderToString("shui3"))
    }

    @Test fun umlaut() {
        assertEquals("lǜ", Pinyin.renderToString("lu:4"))
        assertEquals("nǚ", Pinyin.renderToString("nu:3"))
    }

    @Test fun properNounsAndSeparators() {
        assertEquals("Zhōng guó", Pinyin.renderToString("Zhong1 guo2"))
        assertEquals("Mǎ kè · Bō luó", Pinyin.renderToString("Ma3 ke4 · Bo1 luo2"))
    }

    @Test fun tonesReported() {
        val syls = Pinyin.render("zhong1 guo2 ren2")
        assertEquals(listOf(1, 2, 2), syls.map { it.tone })
    }
}
