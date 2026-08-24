package app.diandu

import org.junit.Assert.assertEquals
import org.junit.Test

class ZhuyinTest {
    @Test fun basics() {
        assertEquals("ㄓㄨㄥ ㄍㄨㄛˊ", Zhuyin.renderToString("Zhong1 guo2"))
        assertEquals("ㄋㄧˇ ㄏㄠˇ", Zhuyin.renderToString("ni3 hao3"))
        assertEquals("ㄊㄞˊ ㄨㄢ", Zhuyin.renderToString("Tai2 wan1"))
    }

    @Test fun inherentVowelSyllables() {
        // zhi/chi/shi/ri/zi/ci/si carry the vowel in the initial
        assertEquals("ㄕˋ", Zhuyin.renderToString("shi4"))
        assertEquals("ㄖˋ", Zhuyin.renderToString("ri4"))
        assertEquals("ㄗˋ", Zhuyin.renderToString("zi4"))
    }

    @Test fun uAfterJqxIsUmlaut() {
        assertEquals("ㄐㄩㄣ", Zhuyin.renderToString("jun1"))
        assertEquals("ㄑㄩˊ", Zhuyin.renderToString("qu2"))
        assertEquals("ㄒㄩㄥˊ", Zhuyin.renderToString("xiong2"))
        // but iu after j is NOT ü
        assertEquals("ㄐㄧㄡˇ", Zhuyin.renderToString("jiu3"))
    }

    @Test fun umlautFinals() {
        assertEquals("ㄋㄩˇ", Zhuyin.renderToString("nu:3"))
        assertEquals("ㄌㄩˋ", Zhuyin.renderToString("lu:4"))
        assertEquals("ㄩㄝˋ", Zhuyin.renderToString("yue4"))
    }

    @Test fun standaloneSyllables() {
        assertEquals("ㄨㄟˋ", Zhuyin.renderToString("wei4"))
        assertEquals("ㄧㄥ", Zhuyin.renderToString("ying1"))
        assertEquals("ㄩㄥˋ", Zhuyin.renderToString("yong4"))
        assertEquals("ㄦˋ", Zhuyin.renderToString("er4"))
        assertEquals("ㄨㄥ", Zhuyin.renderToString("weng1"))
    }

    @Test fun neutralTone() {
        assertEquals("˙ㄇㄚ", Zhuyin.renderToString("ma5"))
        // erhua suffix takes no neutral dot
        assertEquals("ㄏㄨㄚ ㄦ", Zhuyin.renderToString("hua1 r5"))
    }

    @Test fun contractedFinals() {
        assertEquals("ㄌㄧㄡˋ", Zhuyin.renderToString("liu4"))
        assertEquals("ㄕㄨㄟˇ", Zhuyin.renderToString("shui3"))
        assertEquals("ㄌㄨㄣˊ", Zhuyin.renderToString("lun2"))
        assertEquals("ㄍㄨㄥ", Zhuyin.renderToString("gong1"))
    }

    @Test fun tonesReported() {
        assertEquals(listOf(2, 1), Zhuyin.render("Tai2 wan1").map { it.tone })
    }
}
