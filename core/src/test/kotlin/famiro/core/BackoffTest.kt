package famiro.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BackoffTest {
    private var now = 0L
    private val backoff = Backoff({ now })

    private fun failAfterWait(): Long {
        now += backoff.remainingMs()
        backoff.fail()
        return backoff.remainingMs()
    }

    @Test
    fun nothingIsHeldBeforeAFailure() {
        assertEquals(0, backoff.remainingMs())
        assertNull(backoff.remainingSeconds())
    }

    @Test
    fun waitDoublesUpToFiveMinutes() {
        assertEquals(listOf(30_000L, 60_000, 120_000, 240_000, 300_000, 300_000), List(6) { failAfterWait() })
    }

    @Test
    fun successStartsOver() {
        failAfterWait()
        failAfterWait()
        backoff.reset()
        assertEquals(0, backoff.remainingMs())
        assertEquals(30_000, failAfterWait())
    }

    @Test
    fun secondsRoundUp() {
        backoff.fail()
        now += 29_500
        assertEquals(1, backoff.remainingSeconds())
        now += 500
        assertNull(backoff.remainingSeconds())
    }
}
