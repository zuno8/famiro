package famiro.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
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
        val offer = window.open("pass")
        val parsed = PairingOffer.parse(offer.toUri())!!
        assertEquals(homeId, parsed.homeId)
        assertContentEquals(hub.publicKey, parsed.hubPublic)
        assertContentEquals(offer.secret, parsed.secret)
        assertEquals("pass", parsed.pass)
    }

    @Test
    fun foreignUrisAreIgnored() {
        assertNull(PairingOffer.parse("https://pair?h=a&k=b&s=c"))
        assertNull(PairingOffer.parse("famiro://pair?h=a"))
        assertNull(PairingOffer.parse("famiro://pair?h=a&k=b&s=c"))
        assertNull(PairingOffer.parse("famiro://pair?h=a&k=!!&s=c"))
    }

    private fun candidate(request: PairingRequest) = Pairing.open(request, hub, homeId)!!

    @Test
    fun requestFromTheQrIsAccepted() {
        val offer = PairingOffer.parse(window.open("pass").toUri())!!
        val opened = candidate(Pairing.request(offer, client, "Khai's iPhone", Platform.IOS))
        assertTrue(window.check(opened))
        assertEquals("Khai's iPhone", opened.name)
        assertEquals(Platform.IOS, opened.platform)
    }

    @Test
    fun requestIsCiphertextOnTheRelay() {
        val text = WireJson.encodeToString(PairingRequest.serializer(), Pairing.request(window.open("pass"), client, "Khai's iPhone", Platform.IOS))
        assertFalse(text.contains("Khai"))
        assertFalse(text.contains(Platform.IOS))
    }

    @Test
    fun unknownPlatformIsOther() {
        assertEquals(Platform.OTHER, candidate(Pairing.request(window.open("pass"), client, "phone", "windows")).platform)
    }

    @Test
    fun swappedClientKeyIsRejected() {
        val request = Pairing.request(window.open("pass"), client, "phone", Platform.ANDROID)
        assertNull(Pairing.open(request.copy(pub = B64.encode(KeyPair.generate().publicKey)), hub, homeId))
    }

    @Test
    fun requestForAnotherHubCannotBeOpened() {
        val request = Pairing.request(window.open("pass"), client, "phone", Platform.ANDROID)
        assertNull(Pairing.open(request, KeyPair.generate(), homeId))
    }

    @Test
    fun requestWithoutTheQrSecretIsRejected() {
        val forged = PairingOffer(homeId, hub.publicKey, Crypto.randomBytes(Pairing.SECRET_BYTES), "pass")
        window.open("pass")
        assertFalse(window.check(candidate(Pairing.request(forged, client, "attacker", Platform.ANDROID))))
    }

    @Test
    fun expiredWindowRejects() {
        val request = Pairing.request(window.open("pass"), client, "phone", Platform.ANDROID)
        now += 5 * 60_000 + 1
        assertFalse(window.check(candidate(request)))
    }

    @Test
    fun closedWindowRejects() {
        val request = Pairing.request(window.open("pass"), client, "phone", Platform.ANDROID)
        window.close()
        assertFalse(window.check(candidate(request)))
    }

    @Test
    fun reopeningInvalidatesTheOldSecret() {
        val request = Pairing.request(window.open("pass"), client, "phone", Platform.ANDROID)
        window.open("pass")
        assertFalse(window.check(candidate(request)))
    }

    @Test
    fun acceptedRequestBecomesAClientTheHubCanTalkTo() {
        val offer = window.open("pass")
        val paired = candidate(Pairing.request(offer, client, "phone", Platform.ANDROID)).toClient()
        assertEquals(Crypto.clientId(client.publicKey), paired.clientId)
        val ack = pairingAck(hub, homeId, paired, now)
        val reply = WireJson.decodeFromString(
            Reply.serializer(),
            Channel.forClient(client, homeId, offer.hubPublic).open(ack, Direction.H2C).decodeToString(),
        )
        assertEquals(Reply(0, ResultCode.OK, DoorState.UNKNOWN, null, now), reply)
    }
}
