package app.diandu

import org.junit.Assert.assertEquals
import org.junit.Test

class LookupHistoryTest {
    @Test fun reopeningAWordMovesItToTheFrontWithoutDuplicates() {
        assertEquals(listOf("桌子", "字", "電話"),
            recentLookups(listOf("字", "桌子", "電話"), "桌子"))
    }

    @Test fun addingAWordDropsOnlyTheOldestAtCapacity() {
        val full = List(LOOKUP_HISTORY_LIMIT) { it.toString() }
        assertEquals(listOf("桌子") + full.dropLast(1), recentLookups(full, "桌子"))
    }
}
