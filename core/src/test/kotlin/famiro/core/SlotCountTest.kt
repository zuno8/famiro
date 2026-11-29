package famiro.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SlotCountTest {
    private val today = "2026-11-29"

    @Test
    fun firstWriteOfTheDayIsOne() {
        assertEquals(SlotCount(today, 1), SlotCount.next(null, today))
        assertEquals(SlotCount(today, 1), SlotCount.next(SlotCount("2026-11-28", 200), today))
    }

    @Test
    fun laterWritesCountUp() {
        assertEquals(SlotCount(today, 8), SlotCount.next(SlotCount(today, 7), today))
    }

    @Test
    fun theDailyLimitStopsWrites() {
        assertEquals(SlotCount(today, 200), SlotCount.next(SlotCount(today, 199), today))
        assertNull(SlotCount.next(SlotCount(today, 200), today))
    }

    @Test
    fun aStoredDayAheadOfTheLocalClockWins() {
        assertEquals(SlotCount("2026-11-30", 4), SlotCount.next(SlotCount("2026-11-30", 3), today))
    }

    @Test
    fun fieldsAreTheSlotDocument() {
        assertEquals(mapOf("env" to "e", "day" to today, "n" to 3), SlotCount(today, 3).fields("e"))
    }

    @Test
    fun storedFieldsReadBack() {
        assertEquals(SlotCount(today, 3), SlotCount.of(today, 3L))
        assertNull(SlotCount.of(null, 3L))
        assertNull(SlotCount.of(today, null))
    }
}
