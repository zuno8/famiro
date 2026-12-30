package famiro.client

import famiro.core.DoorState
import famiro.core.ErrorCode
import famiro.core.Reply
import famiro.core.ResultCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class UiStateTest {
    private val now = 1_000L
    private val shown = UiState(paired = true, door = DoorState.LOCKED, busy = true, updatedAt = 500L, update = "1.2.0")

    private fun reply(state: DoorState, error: String? = null, update: String? = null) =
        Reply(
            seq = 1,
            result = if (error == null) ResultCode.OK else ResultCode.ERROR,
            state = state,
            error = error,
            ts = now,
            update = update,
        )

    @Test
    fun okReplyShowsItsStateAndTime() {
        val next = shown.after(reply(DoorState.UNLOCKED), now)
        assertEquals(DoorState.UNLOCKED, next.door)
        assertEquals(now, next.updatedAt)
        assertNull(next.problem)
        assertFalse(next.busy)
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
    fun noReplyMeansOfflineAndUnknownButKeepsUpdate() {
        val next = shown.after(null, now)
        assertEquals(Problem.OFFLINE, next.problem)
        assertEquals(DoorState.UNKNOWN, next.door)
        assertNull(next.updatedAt)
        assertEquals("1.2.0", next.update)
    }

    @Test
    fun hubErrorsMapToProblemsAndUnknownState() {
        val cases = mapOf(
            ErrorCode.NOT_SYNCED to Problem.NOT_SYNCED,
            ErrorCode.NOT_CONFIRMED to Problem.NOT_CONFIRMED,
            ErrorCode.BUSY to Problem.BUSY,
            ErrorCode.APP_UNAVAILABLE to Problem.APP,
        )
        for ((code, problem) in cases) {
            val next = shown.after(reply(DoorState.UNKNOWN, code), now)
            assertEquals(problem, next.problem, code)
            assertEquals(DoorState.UNKNOWN, next.door, code)
            assertNull(next.updatedAt, code)
        }
    }
}
