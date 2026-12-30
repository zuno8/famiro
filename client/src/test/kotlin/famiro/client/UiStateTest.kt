package famiro.client

import famiro.core.DoorState
import famiro.core.ErrorCode
import famiro.core.Reply
import famiro.core.ResultCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UiStateTest {
    private val now = 1_000L
    private val shown = UiState(paired = true, door = DoorState.LOCKED, busy = true, updatedAt = 500L, paid = true, update = "1.2.0")

    private fun reply(state: DoorState, error: String? = null, paid: Boolean = true, update: String? = null, until: String? = null) =
        Reply(
            seq = 1,
            result = if (error == null) ResultCode.OK else ResultCode.ERROR,
            state = state,
            error = error,
            ts = now,
            paid = paid,
            until = until,
            update = update,
        )

    @Test
    fun okReplyShowsItsStateAndTime() {
        val next = shown.after(reply(DoorState.UNLOCKED), now)
        assertEquals(DoorState.UNLOCKED, next.door)
        assertEquals(now, next.updatedAt)
        assertNull(next.problem)
        assertFalse(next.busy)
        assertTrue(next.paid)
        assertNull(next.update)
    }

    @Test
    fun lastReplyAndHubVersionSurviveSilence() {
        val answered = shown.after(reply(DoorState.LOCKED).copy(hub = "0.1.1"), now)
        val silent = answered.after(null, now + 5_000)
        assertEquals("0.1.1", silent.hub)
        assertEquals(now, silent.lastReply)
    }

    @Test
    fun noReplyMeansOfflineAndUnknownButKeepsPaidAndUpdate() {
        val next = shown.after(null, now)
        assertEquals(Problem.OFFLINE, next.problem)
        assertEquals(DoorState.UNKNOWN, next.door)
        assertNull(next.updatedAt)
        assertTrue(next.paid)
        assertEquals("1.2.0", next.update)
    }

    @Test
    fun notPaidRefusalKeepsTheShownStateWithoutAProblem() {
        val next = shown.after(reply(DoorState.UNKNOWN, ErrorCode.NOT_PAID, paid = false), now)
        assertEquals(DoorState.LOCKED, next.door)
        assertEquals(500L, next.updatedAt)
        assertNull(next.problem)
        assertFalse(next.paid)
        assertFalse(next.busy)
    }

    @Test
    fun hubErrorsMapToProblemsAndUnknownState() {
        val cases = mapOf(
            ErrorCode.NOT_SYNCED to Problem.NOT_SYNCED,
            ErrorCode.NOT_CONFIRMED to Problem.NOT_CONFIRMED,
            ErrorCode.BUSY to Problem.BUSY,
            ErrorCode.APP_UNAVAILABLE to Problem.APP,
            ErrorCode.BAD_LICENSE to Problem.APP,
        )
        for ((code, problem) in cases) {
            val next = shown.after(reply(DoorState.UNKNOWN, code), now)
            assertEquals(problem, next.problem, code)
            assertEquals(DoorState.UNKNOWN, next.door, code)
            assertNull(next.updatedAt, code)
        }
    }

    @Test
    fun unpaidStatusReplyStillShowsTheState() {
        val next = UiState(paired = true, busy = true).after(reply(DoorState.LOCKED, paid = false, update = "2.0.0"), now)
        assertEquals(DoorState.LOCKED, next.door)
        assertFalse(next.paid)
        assertEquals("2.0.0", next.update)
    }

    @Test
    fun freeReplyCarriesItsEndDateAndAPaidOneClearsIt() {
        val free = shown.after(reply(DoorState.LOCKED, until = "2027-06-30"), now)
        assertEquals("2027-06-30", free.until)
        assertEquals("2027-06-30", free.after(null, now).until)
        assertNull(free.after(reply(DoorState.LOCKED), now).until)
    }
}
