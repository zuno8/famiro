package famiro.core

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SlotWriterTest {
    private var today = "2026-11-30"

    private class FakeSlots : SlotStore {
        val slots = mutableMapOf<String, Map<String, Any>>()
        var reads = 0
        var refuse = 0

        override suspend fun count(id: String): SlotCount? {
            reads++
            val slot = slots[id] ?: return null
            return SlotCount.of(slot["day"] as String, (slot["n"] as Int).toLong())
        }

        override suspend fun write(id: String, fields: Map<String, Any>) {
            if (refuse > 0) {
                refuse--
                throw SlotRefused()
            }
            val next = SlotCount.next(count(id).also { reads-- }, fields["day"] as String)
            if (next != SlotCount(fields["day"] as String, fields["n"] as Int)) throw SlotRefused()
            slots[id] = fields
        }
    }

    private val store = FakeSlots()
    private val writer = SlotWriter(store) { today }

    @Test
    fun readsTheStoredCountOnlyOnce() = runTest {
        store.slots["a"] = SlotCount(today, 7).fields("old")
        assertTrue(writer.write("a", "x"))
        assertTrue(writer.write("a", "y"))
        assertEquals(1, store.reads)
        assertEquals(SlotCount(today, 9).fields("y"), store.slots["a"])
    }

    @Test
    fun aNewDayStartsAtOne() = runTest {
        writer.write("a", "x")
        today = "2026-12-01"
        writer.write("a", "y")
        assertEquals(SlotCount("2026-12-01", 1).fields("y"), store.slots["a"])
    }

    @Test
    fun aRefusedWriteRereadsAndTriesOnceMore() = runTest {
        writer.write("a", "x")
        store.slots["a"] = SlotCount(today, 5).fields("other")
        assertTrue(writer.write("a", "y"))
        assertEquals(SlotCount(today, 6).fields("y"), store.slots["a"])
    }

    @Test
    fun aSecondRefusalIsThrown() = runTest {
        store.refuse = 2
        assertFailsWith<SlotRefused> { writer.write("a", "x") }
    }

    @Test
    fun theDailyLimitWritesNothing() = runTest {
        store.slots["a"] = SlotCount(today, SlotCount.DAILY_WRITES).fields("old")
        assertFalse(writer.write("a", "x"))
        assertEquals("old", store.slots["a"]?.get("env"))
    }

    @Test
    fun forgetMakesTheNextWriteReadAgain() = runTest {
        writer.write("a", "x")
        writer.forget("a")
        store.slots.remove("a")
        writer.write("a", "y")
        assertEquals(2, store.reads)
        assertEquals(SlotCount(today, 1).fields("y"), store.slots["a"])
    }
}
