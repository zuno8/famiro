package famiro.core

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LicenseTest {
    private val signing = Ed25519PrivateKeyParameters(Crypto.random)
    private val publicKey = signing.generatePublicKey().encoded
    private val homeId = B64.encode(Crypto.randomBytes(Pairing.HOME_ID_BYTES))
    private val paid = LicenseClaims(License.homeHash(homeId), License.PRODUCT, LicenseState.PAID, issued = 1_763_870_000_000L)
    private val free = paid.copy(state = LicenseState.FREE, until = "2027-06-30")

    private fun millis(day: String, hour: Int = 0): Long =
        LocalDate.parse(day).atStartOfDay(ZoneOffset.UTC).plusHours(hour.toLong()).toInstant().toEpochMilli()

    private val store = object : LicenseStore {
        override var license: String? = null
    }

    private fun licensing(day: String, hour: Int = 0) = Licensing(publicKey, homeId, store) { millis(day, hour) }

    @Test
    fun signedLicenseReadsBack() {
        assertEquals(paid, License.read(License.sign(paid, signing.encoded), homeId, publicKey))
        assertEquals(free, License.read(License.sign(free, signing.encoded), homeId, publicKey))
    }

    @Test
    fun signedBytesKeepTheFieldOrder() {
        val payload = License.sign(free, signing.encoded).substringBefore(".")
        assertEquals(
            """{"home":"${paid.home}","product":"famiro","state":"free","until":"2027-06-30","issued":1763870000000}""",
            B64.decode(payload).decodeToString(),
        )
        val paidPayload = License.sign(paid, signing.encoded).substringBefore(".")
        assertEquals(
            """{"home":"${paid.home}","product":"famiro","state":"paid","issued":1763870000000}""",
            B64.decode(paidPayload).decodeToString(),
        )
    }

    @Test
    fun otherHomeIsRejected() {
        val token = License.sign(paid, signing.encoded)
        assertNull(License.read(token, B64.encode(Crypto.randomBytes(Pairing.HOME_ID_BYTES)), publicKey))
    }

    @Test
    fun otherSignerIsRejected() {
        val token = License.sign(paid, Ed25519PrivateKeyParameters(Crypto.random).encoded)
        assertNull(License.read(token, homeId, publicKey))
    }

    @Test
    fun otherProductIsRejected() {
        assertNull(License.read(License.sign(paid.copy(product = "other"), signing.encoded), homeId, publicKey))
    }

    @Test
    fun tamperedPayloadIsRejected() {
        val signature = License.sign(free, signing.encoded).substringAfter(".")
        val forged = WireJson.encodeToString(LicenseClaims.serializer(), free.copy(until = "2099-12-31")).toByteArray()
        assertNull(License.read("${B64.encode(forged)}.$signature", homeId, publicKey))
    }

    @Test
    fun payloadWithoutStateIsRejected() {
        val old = """{"home":"${paid.home}","product":"famiro","issued":1}""".toByteArray()
        val signer = Ed25519Signer().apply {
            init(true, signing)
            update(old, 0, old.size)
        }
        assertNull(License.read("${B64.encode(old)}.${B64.encode(signer.generateSignature())}", homeId, publicKey))
    }

    @Test
    fun garbageIsRejected() {
        listOf("", "x", "a.b.c", "!!!.???", "${B64.encode("{}".toByteArray())}.${B64.encode(ByteArray(64))}").forEach {
            assertNull(License.read(it, homeId, publicKey), it)
        }
    }

    @Test
    fun paidAllowsAnyDay() {
        assertTrue(paid.allows(LocalDate.parse("2099-01-01")))
    }

    @Test
    fun freeAllowsUpToAndIncludingItsLastDay() {
        assertTrue(free.allows(LocalDate.parse("2026-11-29")))
        assertTrue(free.allows(LocalDate.parse("2027-06-30")))
        assertFalse(free.allows(LocalDate.parse("2027-07-01")))
    }

    @Test
    fun freeWithoutAValidDateAllowsNothing() {
        assertFalse(free.copy(until = null).allows(LocalDate.parse("2026-11-29")))
        assertFalse(free.copy(until = "June").allows(LocalDate.parse("2026-11-29")))
    }

    @Test
    fun licensingKeepsOnlyValidTokens() {
        val licensing = licensing("2026-11-29")
        assertFalse(licensing.install("bad"))
        assertFalse(licensing.paid)
        assertTrue(licensing.install(License.sign(paid, signing.encoded)))
        assertTrue(licensing.paid)
        assertNull(licensing.until)
    }

    @Test
    fun freeLicenseShowsItsEndDate() {
        val licensing = licensing("2026-11-29")
        assertTrue(licensing.install(License.sign(free, signing.encoded)))
        assertTrue(licensing.paid)
        assertEquals("2027-06-30", licensing.until)
    }

    @Test
    fun freeLicenseEndsAfterItsLastUtcDay() {
        store.license = License.sign(free, signing.encoded)
        assertTrue(licensing("2027-06-30", hour = 23).paid)
        val after = licensing("2027-07-01")
        assertFalse(after.paid)
        assertNull(after.until)
    }

    @Test
    fun expiredFreeLicenseIsNotInstalled() {
        val licensing = licensing("2027-07-01")
        assertFalse(licensing.install(License.sign(free, signing.encoded)))
        assertNull(store.license)
    }

    @Test
    fun freePeriodShowsSlashesAndWarnsInItsLast30Days() {
        assertEquals("2027/06/30", FreePeriod.display("2027-06-30"))
        assertFalse(FreePeriod.endingSoon("2027-06-30", LocalDate.parse("2027-05-30")))
        assertTrue(FreePeriod.endingSoon("2027-06-30", LocalDate.parse("2027-05-31")))
        assertTrue(FreePeriod.endingSoon("2027-06-30", LocalDate.parse("2027-06-30")))
        assertFalse(FreePeriod.endingSoon("June", LocalDate.parse("2027-06-30")))
    }
}
