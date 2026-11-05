package famiro.core

import kotlin.test.Test
import kotlin.test.assertEquals

class LockoutTest {
    private class MemoryLockout : LockoutStore {
        override var failures = 0
        override var lastFailure = 0L
    }

    private var now = 1_000_000L
    private val lockout = Lockout(MemoryLockout(), { now })

    @Test
    fun firstThreeMistakesAreFree() {
        repeat(3) { lockout.fail() }
        assertEquals(0, lockout.remainingMs())
    }

    @Test
    fun waitDoublesAfterTheFreeTries() {
        repeat(4) { lockout.fail() }
        assertEquals(30_000, lockout.remainingMs())
        lockout.fail()
        assertEquals(60_000, lockout.remainingMs())
        lockout.fail()
        assertEquals(120_000, lockout.remainingMs())
    }

    @Test
    fun waitIsCappedAtFifteenMinutes() {
        repeat(40) { lockout.fail() }
        assertEquals(15 * 60_000L, lockout.remainingMs())
    }

    @Test
    fun waitCountsDown() {
        repeat(4) { lockout.fail() }
        now += 20_000
        assertEquals(10_000, lockout.remainingMs())
        now += 10_000
        assertEquals(0, lockout.remainingMs())
    }

    @Test
    fun successResets() {
        repeat(6) { lockout.fail() }
        lockout.succeed()
        assertEquals(0, lockout.remainingMs())
    }

    @Test
    fun clockGoingBackwardsRestartsTheWait() {
        repeat(4) { lockout.fail() }
        now -= 500_000
        assertEquals(30_000, lockout.remainingMs())
    }
}
