package famiro.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PairingCodeTest {
    private val offer = PairingOffer(B64.encode(Crypto.randomBytes(16)), KeyPair.generate().publicKey, Crypto.randomBytes(16), "pass")

    @Test
    fun codesAreTenCharactersFromTheAlphabet() {
        val code = PairingCode.generate()
        assertEquals(code, PairingCode.normalize(code))
    }

    @Test
    fun displayAndTypingMistakesNormalize() {
        val code = "K7QM2XW9RD"
        assertEquals("K7QM2-XW9RD", PairingCode.display(code))
        assertEquals(code, PairingCode.normalize(" k7qm2-xw9rd "))
        assertEquals("01234ABCDE", PairingCode.normalize("OI234abcde"))
        assertEquals("1111111111", PairingCode.normalize("LLLLLiiiii"))
    }

    @Test
    fun wrongLengthOrCharactersAreRejected() {
        assertNull(PairingCode.normalize("K7QM2"))
        assertNull(PairingCode.normalize("K7QM2XW9RDX"))
        assertNull(PairingCode.normalize("K7QM2XW9R!"))
        assertNull(PairingCode.normalize("K7QM2XW9RU"))
    }

    @Test
    fun offerRoundTripsThroughTheCode() {
        val code = PairingCode.generate()
        val opened = PairingCode.open(PairingCode.seal(offer, code), code)!!
        assertEquals(offer.homeId, opened.homeId)
        assertContentEquals(offer.hubPublic, opened.hubPublic)
        assertContentEquals(offer.secret, opened.secret)
    }

    @Test
    fun anotherCodeCannotOpenTheOffer() {
        val sealed = PairingCode.seal(offer, "K7QM2XW9RD")
        assertNull(PairingCode.open(sealed, "K7QM2XW9RE"))
        assertNull(PairingCode.open("garbage", "K7QM2XW9RD"))
    }

    @Test
    fun mailboxIdFitsTheRulesAndHidesTheCode() {
        val id = PairingCode.mailboxId("K7QM2XW9RD")
        assertTrue(Regex("^[A-Za-z0-9_-]{22}_o$").matches(id))
        assertNotEquals(PairingCode.mailboxId("K7QM2XW9RE"), id)
    }
}
