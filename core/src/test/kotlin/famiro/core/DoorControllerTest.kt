package famiro.core

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FakeScreen(
    var state: ScreenState,
    private val visible: Boolean = true,
    private val syncAfterReads: Int = 0,
    private val ignoredTaps: Int = 0,
    private val blindAfterTap: Boolean = false,
) : LockScreen {
    var taps = 0
    private var reads = 0

    override suspend fun open(): Boolean = visible

    override suspend fun read(): ScreenState {
        reads++
        if (blindAfterTap && taps > 0) return ScreenState.NOT_SYNCED
        return if (reads <= syncAfterReads) ScreenState.NOT_SYNCED else state
    }

    override suspend fun tapToggle(): Boolean {
        taps++
        if (taps <= ignoredTaps) return true
        state = if (state == ScreenState.LOCKED) ScreenState.UNLOCKED else ScreenState.LOCKED
        return true
    }
}

class DoorControllerTest {
    private fun TestScope.controller(screen: FakeScreen) = DoorController(screen, { currentTime })

    @Test
    fun statusWaitsForSync() = runTest {
        val screen = FakeScreen(ScreenState.LOCKED, syncAfterReads = 3)
        assertEquals(Outcome(DoorState.LOCKED), controller(screen).status())
    }

    @Test
    fun statusReportsNotSyncedAfterTimeout() = runTest {
        val screen = FakeScreen(ScreenState.NOT_SYNCED)
        assertEquals(Outcome(DoorState.UNKNOWN, ErrorCode.NOT_SYNCED), controller(screen).status())
    }

    @Test
    fun missingAppIsReported() = runTest {
        val screen = FakeScreen(ScreenState.LOCKED, visible = false)
        assertEquals(Outcome(DoorState.UNKNOWN, ErrorCode.APP_UNAVAILABLE), controller(screen).ensure(DoorState.UNLOCKED))
        assertEquals(0, screen.taps)
    }

    @Test
    fun alreadyInTargetDoesNotTap() = runTest {
        val screen = FakeScreen(ScreenState.LOCKED)
        assertEquals(Outcome(DoorState.LOCKED), controller(screen).ensure(DoorState.LOCKED))
        assertEquals(0, screen.taps)
    }

    @Test
    fun unlockTapsOnce() = runTest {
        val screen = FakeScreen(ScreenState.LOCKED)
        assertEquals(Outcome(DoorState.UNLOCKED), controller(screen).ensure(DoorState.UNLOCKED))
        assertEquals(1, screen.taps)
    }

    @Test
    fun ignoredFirstTapIsRetried() = runTest {
        val screen = FakeScreen(ScreenState.UNLOCKED, ignoredTaps = 1)
        assertEquals(Outcome(DoorState.LOCKED), controller(screen).ensure(DoorState.LOCKED))
        assertEquals(2, screen.taps)
    }

    @Test
    fun givesUpAfterThreeIgnoredTaps() = runTest {
        val screen = FakeScreen(ScreenState.UNLOCKED, ignoredTaps = 99)
        assertEquals(Outcome(DoorState.UNKNOWN, ErrorCode.NOT_CONFIRMED), controller(screen).ensure(DoorState.LOCKED))
        assertEquals(3, screen.taps)
    }

    @Test
    fun unreadableAfterTapIsUnknownNotTheOldState() = runTest {
        val screen = FakeScreen(ScreenState.LOCKED, blindAfterTap = true)
        assertEquals(DoorState.UNKNOWN, controller(screen).ensure(DoorState.UNLOCKED).state)
        assertEquals(1, screen.taps)
    }

    @Test
    fun secondActuationWaitsOutTheCooldown() = runTest {
        val screen = FakeScreen(ScreenState.LOCKED)
        val door = controller(screen)
        door.ensure(DoorState.UNLOCKED)
        val firstTapAt = currentTime - 2_000
        assertEquals(Outcome(DoorState.LOCKED), door.ensure(DoorState.LOCKED))
        assertEquals(2, screen.taps)
        assertTrue(currentTime - firstTapAt >= DoorTiming().cooldownMs)
    }

    @Test
    fun retriesNeverTapInsideTheCooldown() = runTest {
        val screen = FakeScreen(ScreenState.UNLOCKED, ignoredTaps = 1)
        val start = currentTime
        assertEquals(Outcome(DoorState.LOCKED), controller(screen).ensure(DoorState.LOCKED))
        assertEquals(2, screen.taps)
        assertTrue(currentTime - start >= DoorTiming().cooldownMs)
    }
}
