package app.diandu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ToneColorsTest {
    @Test fun tonePerCharacter() {
        assertEquals(listOf(1, 5), ToneColors.tonesFor("桌子", "zhuo1 zi5"))
        assertEquals(listOf(4, 1, 2, 3), ToneColors.tonesFor("四聲同語", "si4 sheng1 tong2 yu3"))
    }

    @Test fun nonSyllablesHaveNoTone() {
        assertEquals(listOf(3, 1, 0, 0), ToneColors.tonesFor("卡拉OK", "ka3 la1 O K"))
    }

    @Test fun supplementaryCharactersCountOnce() {
        assertEquals(listOf(2), ToneColors.tonesFor("𠮷", "ji2"))
    }

    @Test fun mismatchedLengthIsNull() {
        assertNull(ToneColors.tonesFor("桌子", "zhuo1"))
    }

    @Test fun colorsByTone() {
        assertEquals(0xFFEF5350.toInt(), ToneColors.color(1, dark = true, fallback = 0))
        assertEquals(7, ToneColors.color(0, dark = false, fallback = 7))
    }
}
