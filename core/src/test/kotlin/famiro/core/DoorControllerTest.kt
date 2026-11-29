package famiro.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class FakeScreen(
    var state: ScreenState,
    private val visible: Boolean = true,
    private val syncAfterReads: Int = 0,
    private val ignoredTaps: Int = 0,
    private val blindAfterTap: Boolean = false,
    private val tapMisses: Boolean = false,
    private var covered: Boolean = false,
    private val openMs: Long = 0,
) : LockScreen {
    var taps = 0
    var dismissals = 0
    var opens = 0
    private var reads = 0

    override suspend fun open(): Boolean {
        opens++
        delay(openMs)
        return visible
    }

    override suspend fun read(): ScreenState {
        reads++
        if (blindAfterTap && taps > 0) return ScreenState.NOT_SYNCED
        return if (reads <= syncAfterReads) ScreenState.NOT_SYNCED else state
    }

    override suspend fun tapToggle(): Boolean {
        if (tapMisses || covered) return false
        taps++
        if (taps <= ignoredTaps) return true
        state = if (state == ScreenState.LOCKED) ScreenState.UNLOCKED else ScreenState.LOCKED
        return true
    }

    override suspend fun dismiss() {
        dismissals++
        covered = false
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
    fun statusReportsNotSyncedWithinTheBudget() = runTest {
        val screen = FakeScreen(ScreenState.NOT_SYNCED)
        assertEquals(Outcome(DoorState.UNKNOWN, ErrorCode.NOT_SYNCED), controller(screen).status())
        assertEquals(DoorTiming().budgetMs, currentTime)
    }

    @Test
    fun slowAppStopsAtTheBudget() = runTest {
        val screen = FakeScreen(ScreenState.LOCKED, openMs = 60_000)
        assertEquals(Outcome(DoorState.UNKNOWN, ErrorCode.APP_UNAVAILABLE), controller(screen).ensure(DoorState.UNLOCKED))
        assertEquals(DoorTiming().budgetMs, currentTime)
        assertEquals(0, screen.taps)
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
    fun missedTapFailsWithoutWaiting() = runTest {
        val screen = FakeScreen(ScreenState.UNLOCKED, tapMisses = true)
        assertEquals(Outcome(DoorState.UNKNOWN, ErrorCode.APP_UNAVAILABLE), controller(screen).ensure(DoorState.LOCKED))
        assertEquals(1, screen.dismissals)
        assertEquals(0L, currentTime)
    }

    @Test
    fun coveredButtonIsUncoveredAndTappedOnce() = runTest {
        val screen = FakeScreen(ScreenState.UNLOCKED, covered = true)
        assertEquals(Outcome(DoorState.LOCKED), controller(screen).ensure(DoorState.LOCKED))
        assertEquals(1, screen.dismissals)
        assertEquals(1, screen.taps)
    }

    @Test
    fun ignoredTapIsNotConfirmedAndNeverRetried() = runTest {
        val screen = FakeScreen(ScreenState.UNLOCKED, ignoredTaps = 1)
        assertEquals(Outcome(DoorState.UNKNOWN, ErrorCode.NOT_CONFIRMED), controller(screen).ensure(DoorState.LOCKED))
        assertEquals(1, screen.taps)
        assertEquals(DoorTiming().budgetMs, currentTime)
    }

    @Test
    fun unreadableAfterTapIsUnknownNotTheOldState() = runTest {
        val screen = FakeScreen(ScreenState.LOCKED, blindAfterTap = true)
        assertEquals(DoorState.UNKNOWN, controller(screen).ensure(DoorState.UNLOCKED).state)
        assertEquals(1, screen.taps)
    }

    @Test
    fun secondActuationWithinTheCooldownIsBusy() = runTest {
        val screen = FakeScreen(ScreenState.LOCKED)
        val door = controller(screen)
        door.ensure(DoorState.UNLOCKED)
        assertEquals(Outcome(DoorState.UNKNOWN, ErrorCode.BUSY), door.ensure(DoorState.LOCKED))
        assertEquals(1, screen.taps)
    }

    @Test
    fun actuationAfterTheCooldownTaps() = runTest {
        val screen = FakeScreen(ScreenState.LOCKED)
        val door = controller(screen)
        door.ensure(DoorState.UNLOCKED)
        advanceTimeBy(DoorTiming().cooldownMs)
        assertEquals(Outcome(DoorState.LOCKED), door.ensure(DoorState.LOCKED))
        assertEquals(2, screen.taps)
    }
}
