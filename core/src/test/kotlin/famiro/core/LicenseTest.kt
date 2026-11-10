package famiro.core

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LicenseTest {
    private val signing = Ed25519PrivateKeyParameters(Crypto.random)
    private val publicKey = signing.generatePublicKey().encoded
    private val homeId = B64.encode(Crypto.randomBytes(Pairing.HOME_ID_BYTES))
    private val claims = LicenseClaims(License.homeHash(homeId), License.PRODUCT, 1_763_870_000_000L)

    @Test
    fun signedLicenseVerifies() {
        assertTrue(License.verify(License.sign(claims, signing.encoded), homeId, publicKey))
    }

    @Test
    fun otherHomeIsRejected() {
        val token = License.sign(claims, signing.encoded)
        assertFalse(License.verify(token, B64.encode(Crypto.randomBytes(Pairing.HOME_ID_BYTES)), publicKey))
    }

    @Test
    fun otherSignerIsRejected() {
        val token = License.sign(claims, Ed25519PrivateKeyParameters(Crypto.random).encoded)
        assertFalse(License.verify(token, homeId, publicKey))
    }

    @Test
    fun otherProductIsRejected() {
        val token = License.sign(claims.copy(product = "other"), signing.encoded)
        assertFalse(License.verify(token, homeId, publicKey))
    }

    @Test
    fun tamperedPayloadIsRejected() {
        val signature = License.sign(claims, signing.encoded).substringAfter(".")
        val forged = WireJson.encodeToString(LicenseClaims.serializer(), claims.copy(issued = 0)).toByteArray()
        assertFalse(License.verify("${B64.encode(forged)}.$signature", homeId, publicKey))
    }

    @Test
    fun garbageIsRejected() {
        listOf("", "x", "a.b.c", "!!!.???", "${B64.encode("{}".toByteArray())}.${B64.encode(ByteArray(64))}").forEach {
            assertFalse(License.verify(it, homeId, publicKey), it)
        }
    }

    @Test
    fun licensingKeepsOnlyValidTokens() {
        val store = object : LicenseStore {
            override var license: String? = null
        }
        val licensing = Licensing(publicKey, homeId, store)
        assertFalse(licensing.install("bad"))
        assertFalse(licensing.paid)
        assertTrue(licensing.install(License.sign(claims, signing.encoded)))
        assertTrue(licensing.paid)
    }
}
