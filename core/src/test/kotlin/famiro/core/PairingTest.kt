package famiro.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PairingTest {
    private val hub = KeyPair.generate()
    private val client = KeyPair.generate()
    private val homeId = B64.encode(Crypto.randomBytes(Pairing.HOME_ID_BYTES))
    private var now = 1_000L
    private val window = PairingWindow(hub, homeId, { now })

    @Test
    fun offerSurvivesTheQrRoundTrip() {
        val offer = window.open()
        val parsed = PairingOffer.parse(offer.toUri())!!
        assertEquals(homeId, parsed.homeId)
        assertContentEquals(hub.publicKey, parsed.hubPublic)
        assertContentEquals(offer.secret, parsed.secret)
    }

    @Test
    fun foreignUrisAreIgnored() {
        assertNull(PairingOffer.parse("https://pair?h=a&k=b&s=c"))
        assertNull(PairingOffer.parse("famiro://pair?h=a"))
        assertNull(PairingOffer.parse("famiro://pair?h=a&k=!!&s=c"))
    }

    @Test
    fun requestFromTheQrIsAccepted() {
        val offer = PairingOffer.parse(window.open().toUri())!!
        assertTrue(window.check(Pairing.request(offer, client, "Khai's iPhone")))
    }

    @Test
    fun swappedClientKeyIsRejected() {
        val request = Pairing.request(window.open(), client, "phone")
        val swapped = request.copy(pub = B64.encode(KeyPair.generate().publicKey))
        assertFalse(window.check(swapped))
    }

    @Test
    fun renamedRequestIsRejected() {
        val request = Pairing.request(window.open(), client, "phone")
        assertFalse(window.check(request.copy(name = "attacker")))
    }

    @Test
    fun expiredWindowRejects() {
        val request = Pairing.request(window.open(), client, "phone")
        now += 5 * 60_000 + 1
        assertFalse(window.check(request))
    }

    @Test
    fun closedWindowRejects() {
        val request = Pairing.request(window.open(), client, "phone")
        window.close()
        assertFalse(window.check(request))
    }

    @Test
    fun reopeningInvalidatesTheOldSecret() {
        val request = Pairing.request(window.open(), client, "phone")
        window.open()
        assertFalse(window.check(request))
    }

    @Test
    fun acceptedRequestBecomesAClientTheHubCanTalkTo() {
        val offer = window.open()
        val request = Pairing.request(offer, client, "phone")
        val paired = request.toClient("uid-1")
        assertEquals(Crypto.clientId(client.publicKey), paired.clientId)
        val ack = pairingAck(hub, homeId, paired, now)
        val reply = WireJson.decodeFromString(
            Reply.serializer(),
            Channel.forClient(client, homeId, offer.hubPublic).open(ack, Direction.H2C).decodeToString(),
        )
        assertEquals(Reply(0, ResultCode.OK, DoorState.UNKNOWN, null, now), reply)
    }

    @Test
    fun malformedKeyIsRefused() {
        val request = Pairing.request(window.open(), client, "phone").copy(pub = B64.encode(ByteArray(5)))
        assertFailsWith<ProtocolException> { request.toClient("uid-1") }
    }
}
