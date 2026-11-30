package famiro.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeParseException

@Serializable
enum class LicenseState {
    @SerialName("paid") PAID,
    @SerialName("free") FREE,
}

@Serializable
data class LicenseClaims(
    val home: String,
    val product: String,
    val state: LicenseState,
    val until: String? = null,
    val issued: Long,
) {
    fun allows(today: LocalDate): Boolean = when (state) {
        LicenseState.PAID -> true
        LicenseState.FREE -> untilDate()?.let { !today.isAfter(it) } == true
    }

    private fun untilDate(): LocalDate? = try {
        until?.let(LocalDate::parse)
    } catch (e: DateTimeParseException) {
        null
    }
}

object FreePeriod {
    const val WARNING_DAYS = 30L

    fun display(until: String): String = until.replace('-', '/')

    fun endingSoon(until: String, today: LocalDate): Boolean = try {
        !today.plusDays(WARNING_DAYS).isBefore(LocalDate.parse(until))
    } catch (e: DateTimeParseException) {
        false
    }
}

interface LicenseStore {
    var license: String?
}

object License {
    const val PRODUCT = "famiro"

    fun homeHash(homeId: String): String = B64.encode(MessageDigest.getInstance("SHA-256").digest(homeId.toByteArray()))

    fun sign(claims: LicenseClaims, privateKey: ByteArray): String {
        val payload = WireJson.encodeToString(LicenseClaims.serializer(), claims).toByteArray()
        val signer = Ed25519Signer()
        signer.init(true, Ed25519PrivateKeyParameters(privateKey, 0))
        signer.update(payload, 0, payload.size)
        return "${B64.encode(payload)}.${B64.encode(signer.generateSignature())}"
    }

    fun read(token: String, homeId: String, publicKey: ByteArray): LicenseClaims? {
        val parts = token.split(".")
        if (parts.size != 2) return null
        val claims = try {
            val payload = B64.decode(parts[0])
            if (!signatureValid(payload, B64.decode(parts[1]), publicKey)) return null
            WireJson.decodeFromString(LicenseClaims.serializer(), payload.decodeToString())
        } catch (e: ProtocolException) {
            return null
        } catch (e: SerializationException) {
            return null
        } catch (e: IllegalArgumentException) {
            return null
        }
        return claims.takeIf { it.product == PRODUCT && it.home == homeHash(homeId) }
    }

    private fun signatureValid(payload: ByteArray, signature: ByteArray, publicKey: ByteArray): Boolean {
        val verifier = Ed25519Signer()
        verifier.init(false, Ed25519PublicKeyParameters(publicKey, 0))
        verifier.update(payload, 0, payload.size)
        return verifier.verifySignature(signature)
    }
}

class Licensing(
    private val publicKey: ByteArray,
    private val homeId: String,
    private val store: LicenseStore,
    private val clock: () -> Long,
) {
    val paid: Boolean get() = current() != null

    val until: String? get() = current()?.takeIf { it.state == LicenseState.FREE }?.until

    fun install(token: String): Boolean {
        if (valid(token) == null) return false
        store.license = token
        return true
    }

    fun clear() {
        store.license = null
    }

    private fun current(): LicenseClaims? = store.license?.let(::valid)

    private fun valid(token: String): LicenseClaims? =
        License.read(token, homeId, publicKey)?.takeIf { it.allows(today()) }

    private fun today(): LocalDate = Instant.ofEpochMilli(clock()).atZone(ZoneOffset.UTC).toLocalDate()
}
