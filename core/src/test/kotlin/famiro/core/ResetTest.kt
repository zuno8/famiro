package famiro.core

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ResetTest {
    private val hub = KeyPair.generate()
    private val owner = KeyPair.generate()
    private val other = KeyPair.generate()
    private val homeId = B64.encode(Crypto.randomBytes(Pairing.HOME_ID_BYTES))
    private val ownerSession = ClientSession(owner, homeId, hub.publicKey)
    private val otherSession = ClientSession(other, homeId, hub.publicKey)
    private val keys = mapOf(ownerSession.clientId to owner.publicKey, otherSession.clientId to other.publicKey)
    private val answers = mutableListOf<Boolean>()

    private fun TestScope.setup(): Pair<ResetDesk, CommandHandler> {
        val desk = ResetDesk({ currentTime })
        val handler = CommandHandler(
            hub = hub,
            homeId = homeId,
            allowlist = { keys[it] },
            replay = ReplayGuard(MemorySeqStore()),
            door = DoorController(FakeScreen(ScreenState.LOCKED), { currentTime }),
            clock = { currentTime },
            resets = desk,
            onReset = answers::add,
        )
        return desk to handler
    }

    private suspend fun TestScope.send(handler: CommandHandler, session: ClientSession, op: Op, ref: String?, seq: Long = 1): Reply? {
        val envelope = WireJson.decodeFromString(Envelope.serializer(), session.command(op, seq, currentTime, ref))
        val answer = handler.handle(envelope) ?: return null
        return session.reply(WireJson.encodeToString(Envelope.serializer(), answer), seq)
    }

    @Test
    fun codeIsFourDigits() = runTest {
        val (desk, _) = setup()
        repeat(20) { assertTrue(Regex("^[0-9]{4}$").matches(desk.open(ownerSession.clientId).code)) }
    }

    @Test
    fun chosenDeviceReadsTheRequest() = runTest {
        val (desk, _) = setup()
        val pending = desk.open(ownerSession.clientId)
        val sealed = WireJson.encodeToString(Envelope.serializer(), desk.seal(hub, homeId, owner.publicKey, pending))
        val request = ownerSession.resetRequest(sealed, currentTime)!!
        assertEquals(pending.code, request.code)
        assertNull(otherSession.resetRequest(sealed, currentTime))
    }

    @Test
    fun approvalFromTheChosenDeviceResets() = runTest {
        val (desk, handler) = setup()
        val pending = desk.open(ownerSession.clientId)
        val reply = send(handler, ownerSession, Op.APPROVE_RESET, pending.ref)!!
        assertEquals(ResultCode.OK, reply.result)
        assertEquals(listOf(true), answers)
        assertNull(desk.pending)
    }

    @Test
    fun declineIsReported() = runTest {
        val (desk, handler) = setup()
        val pending = desk.open(ownerSession.clientId)
        send(handler, ownerSession, Op.DECLINE_RESET, pending.ref)
        assertEquals(listOf(false), answers)
    }

    @Test
    fun anotherDeviceCannotApprove() = runTest {
        val (desk, handler) = setup()
        val pending = desk.open(ownerSession.clientId)
        val reply = send(handler, otherSession, Op.APPROVE_RESET, pending.ref)!!
        assertEquals(ErrorCode.NO_REQUEST, reply.error)
        assertEquals(emptyList(), answers)
    }

    @Test
    fun wrongReferenceCannotApprove() = runTest {
        val (desk, handler) = setup()
        desk.open(ownerSession.clientId)
        assertEquals(ErrorCode.NO_REQUEST, send(handler, ownerSession, Op.APPROVE_RESET, "guess")!!.error)
        assertEquals(emptyList(), answers)
    }

    @Test
    fun expiredRequestCannotBeApproved() = runTest {
        val (desk, handler) = setup()
        val pending = desk.open(ownerSession.clientId)
        kotlinx.coroutines.delay(5 * 60_000 + 1)
        assertEquals(ErrorCode.NO_REQUEST, send(handler, ownerSession, Op.APPROVE_RESET, pending.ref)!!.error)
        assertEquals(emptyList(), answers)
    }

    @Test
    fun staleRequestIsIgnoredByTheClient() = runTest {
        val (desk, _) = setup()
        val sealed = WireJson.encodeToString(Envelope.serializer(), desk.seal(hub, homeId, owner.publicKey, desk.open(ownerSession.clientId)))
        assertNull(ownerSession.resetRequest(sealed, currentTime + 5 * 60_000 + 1))
    }
}
