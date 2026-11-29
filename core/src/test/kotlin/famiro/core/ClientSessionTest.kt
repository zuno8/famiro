package famiro.core

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ClientSessionTest {
    private val hub = KeyPair.generate()
    private val client = KeyPair.generate()
    private val homeId = B64.encode(Crypto.randomBytes(Pairing.HOME_ID_BYTES))
    private val session = ClientSession(client, homeId, hub.publicKey)
    private val now = 1_763_870_000_000L

    private fun handler(screen: FakeScreen) = CommandHandler(
        hub = hub,
        homeId = homeId,
        allowlist = { if (it == session.clientId) client.publicKey else null },
        replay = ReplayGuard(MemorySeqStore()),
        door = DoorController(screen, { 0L }),
        clock = { now },
    )

    @Test
    fun mailboxIdsCarryHomeAndClient() {
        assertEquals("${homeId}_c_${session.clientId}", session.commandId)
        assertEquals("${homeId}_r_${session.clientId}", session.replyId)
    }

    @Test
    fun commandRoundTripsThroughTheHub() = runTest {
        val text = session.command(Op.STATUS, 7, now)
        val envelope = WireJson.decodeFromString(Envelope.serializer(), text)
        val answer = handler(FakeScreen(ScreenState.LOCKED)).handle(envelope)!!
        val reply = session.reply(WireJson.encodeToString(Envelope.serializer(), answer), 7)!!
        assertEquals(DoorState.LOCKED, reply.state)
    }

    @Test
    fun replyForAnotherSequenceIsIgnored() = runTest {
        val envelope = WireJson.decodeFromString(Envelope.serializer(), session.command(Op.STATUS, 7, now))
        val answer = handler(FakeScreen(ScreenState.LOCKED)).handle(envelope)!!
        assertNull(session.reply(WireJson.encodeToString(Envelope.serializer(), answer), 8))
    }

    @Test
    fun garbageReplyIsIgnored() {
        assertNull(session.reply("not json", 1))
        assertNull(session.reply("""{"v":1,"home":"x","client":"y","dir":"h2c","n":"AA","ct":"AA"}""", 1))
    }

    @Test
    fun sequenceNeverGoesBackwards() {
        assertEquals(now, ClientSession.nextSeq(5, now))
        assertEquals(now + 1, ClientSession.nextSeq(now, now))
    }

    @Test
    fun hubClockStampsCommandsInHubTime() = runTest {
        val hubAhead = 42_000L
        val local = now - hubAhead
        val clock = HubClock()
        val stale = WireJson.decodeFromString(Envelope.serializer(), session.command(Op.STATUS, 1, clock.now(local)))
        val hubHandler = handler(FakeScreen(ScreenState.LOCKED))
        val refused = session.reply(WireJson.encodeToString(Envelope.serializer(), hubHandler.handle(stale)!!), 1)!!
        assertEquals(ErrorCode.STALE, refused.error)

        clock.learn(refused, local)
        assertEquals(hubAhead, clock.offsetMs)
        val fresh = WireJson.decodeFromString(Envelope.serializer(), session.command(Op.STATUS, 2, clock.now(local)))
        val reply = session.reply(WireJson.encodeToString(Envelope.serializer(), hubHandler.handle(fresh)!!), 2)!!
        assertEquals(DoorState.LOCKED, reply.state)
    }
}
