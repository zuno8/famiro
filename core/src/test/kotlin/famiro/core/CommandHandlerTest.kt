package famiro.core

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CommandHandlerTest {
    private val hub = KeyPair.generate()
    private val client = KeyPair.generate()
    private val homeId = B64.encode(Crypto.randomBytes(Pairing.HOME_ID_BYTES))
    private val paired = mutableMapOf(Crypto.clientId(client.publicKey) to client.publicKey)
    private val clientChannel = Channel.forClient(client, homeId, hub.publicKey)

    private val outcomes = mutableListOf<Outcome>()
    private val removed = mutableMapOf<String, ByteArray>()
    private val admitted = mutableListOf<String>()

    private fun TestScope.handler(screen: FakeScreen) = CommandHandler(
        hub = hub,
        homeId = homeId,
        allowlist = { paired[it] },
        replay = ReplayGuard(MemorySeqStore()),
        door = DoorController(screen, { currentTime }),
        clock = { currentTime },
        onOutcome = outcomes::add,
        revoked = { removed[it] },
        onAdmitted = admitted::add,
        version = "1.2.3",
        update = { "1.3.0" },
    )

    private fun TestScope.command(
        op: Op,
        seq: Long,
        channel: Channel = clientChannel,
        ts: Long = currentTime,
    ): Envelope =
        channel.seal(Direction.C2H, WireJson.encodeToString(Command.serializer(), Command(op, seq, ts)).toByteArray())

    private fun reply(envelope: Envelope): Reply =
        WireJson.decodeFromString(Reply.serializer(), clientChannel.open(envelope, Direction.H2C).decodeToString())

    @Test
    fun unlockRoundTrip() = runTest {
        val screen = FakeScreen(ScreenState.LOCKED)
        val answer = reply(handler(screen).handle(command(Op.UNLOCK, 1))!!)
        assertEquals(Reply(1, ResultCode.OK, DoorState.UNLOCKED, null, answer.ts, hub = "1.2.3", update = "1.3.0"), answer)
        assertEquals(1, screen.taps)
    }

    @Test
    fun errorsAreReported() = runTest {
        val answer = reply(handler(FakeScreen(ScreenState.NOT_SYNCED)).handle(command(Op.STATUS, 1))!!)
        assertEquals(ResultCode.ERROR, answer.result)
        assertEquals(ErrorCode.NOT_SYNCED, answer.error)
    }

    @Test
    fun replayedCommandIsDropped() = runTest {
        val screen = FakeScreen(ScreenState.LOCKED)
        val hubHandler = handler(screen)
        val unlock = command(Op.UNLOCK, 1)
        hubHandler.handle(unlock)
        assertNull(hubHandler.handle(unlock))
        assertEquals(1, screen.taps)
        assertEquals(listOf(Crypto.clientId(client.publicKey)), admitted)
    }

    @Test
    fun staleCommandIsRefusedWithoutTouchingTheDoor() = runTest {
        advanceTimeBy(60_000)
        val screen = FakeScreen(ScreenState.LOCKED)
        val hubHandler = handler(screen)
        val answer = reply(hubHandler.handle(command(Op.UNLOCK, 1, ts = currentTime - 5_001))!!)
        assertEquals(ErrorCode.STALE, answer.error)
        assertEquals(currentTime, answer.ts)
        assertEquals(0, screen.taps)
        assertEquals(emptyList(), admitted)
        assertNull(hubHandler.handle(command(Op.UNLOCK, 1, ts = currentTime - 5_001)))
    }

    @Test
    fun unreachableLockHoldsCommandsWithoutOpeningTheApp() = runTest {
        val screen = FakeScreen(ScreenState.NOT_SYNCED)
        val hubHandler = handler(screen)
        val failed = reply(hubHandler.handle(command(Op.STATUS, 1))!!)
        assertEquals(ErrorCode.NOT_SYNCED, failed.error)
        assertEquals(30, failed.retry)

        screen.state = ScreenState.LOCKED
        advanceTimeBy(10_000)
        val held = reply(hubHandler.handle(command(Op.UNLOCK, 2))!!)
        assertEquals(ErrorCode.NOT_SYNCED, held.error)
        assertEquals(20, held.retry)
        assertEquals(1, screen.opens)
        assertEquals(0, screen.taps)

        advanceTimeBy(20_001)
        val recovered = reply(hubHandler.handle(command(Op.STATUS, 3))!!)
        assertEquals(DoorState.LOCKED, recovered.state)
        assertNull(recovered.retry)
        assertEquals(2, screen.opens)
    }

    @Test
    fun repeatedFailureDoublesTheHold() = runTest {
        val hubHandler = handler(FakeScreen(ScreenState.LOCKED, visible = false))
        assertEquals(30, reply(hubHandler.handle(command(Op.STATUS, 1))!!).retry)
        advanceTimeBy(30_001)
        val again = reply(hubHandler.handle(command(Op.STATUS, 2))!!)
        assertEquals(ErrorCode.APP_UNAVAILABLE, again.error)
        assertEquals(60, again.retry)
    }

    @Test
    fun otherErrorsDoNotHoldCommands() = runTest {
        val screen = FakeScreen(ScreenState.LOCKED)
        val hubHandler = handler(screen)
        hubHandler.handle(command(Op.UNLOCK, 1))
        val busy = reply(hubHandler.handle(command(Op.LOCK, 2))!!)
        assertEquals(ErrorCode.BUSY, busy.error)
        assertNull(busy.retry)
        assertEquals(DoorState.UNLOCKED, reply(hubHandler.handle(command(Op.STATUS, 3))!!).state)
    }

    @Test
    fun unpairedClientIsDropped() = runTest {
        val stranger = Channel.forClient(KeyPair.generate(), homeId, hub.publicKey)
        val screen = FakeScreen(ScreenState.LOCKED)
        assertNull(handler(screen).handle(command(Op.UNLOCK, 1, stranger)))
        assertEquals(0, screen.taps)
    }

    @Test
    fun revokedClientIsDropped() = runTest {
        val screen = FakeScreen(ScreenState.LOCKED)
        val hubHandler = handler(screen)
        paired.clear()
        assertNull(hubHandler.handle(command(Op.UNLOCK, 1)))
        assertEquals(0, screen.taps)
    }

    @Test
    fun garbageIsDropped() = runTest {
        val envelope = clientChannel.seal(Direction.C2H, "not json".toByteArray())
        assertNull(handler(FakeScreen(ScreenState.LOCKED)).handle(envelope))
        assertEquals(emptyList(), admitted)
    }

    @Test
    fun outcomesAreReportedToTheHub() = runTest {
        handler(FakeScreen(ScreenState.LOCKED)).handle(command(Op.UNLOCK, 1))
        assertEquals(listOf(Outcome(DoorState.UNLOCKED)), outcomes)
    }

    @Test
    fun droppedCommandsReportNothing() = runTest {
        handler(FakeScreen(ScreenState.LOCKED)).handle(command(Op.UNLOCK, 1, Channel.forClient(KeyPair.generate(), homeId, hub.publicKey)))
        assertEquals(emptyList(), outcomes)
    }

    @Test
    fun removedClientIsToldItWasRevoked() = runTest {
        val screen = FakeScreen(ScreenState.LOCKED)
        val hubHandler = handler(screen)
        removed.putAll(paired)
        paired.clear()
        val answer = reply(hubHandler.handle(command(Op.UNLOCK, 1))!!)
        assertEquals(ErrorCode.REVOKED, answer.error)
        assertEquals(1L, answer.seq)
        assertEquals(0, screen.taps)
    }

    @Test
    fun staleCommandFromRemovedClientGetsNoAnswer() = runTest {
        val old = command(Op.UNLOCK, 1)
        advanceTimeBy(61_000)
        removed.putAll(paired)
        paired.clear()
        assertNull(handler(FakeScreen(ScreenState.LOCKED)).handle(old))
    }
}
