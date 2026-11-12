package famiro.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.security.MessageDigest

@Serializable
data class LicenseClaims(val home: String, val product: String, val issued: Long)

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

    fun verify(token: String, homeId: String, publicKey: ByteArray): Boolean {
        val parts = token.split(".")
        if (parts.size != 2) return false
        val claims = try {
            val payload = B64.decode(parts[0])
            if (!signatureValid(payload, B64.decode(parts[1]), publicKey)) return false
            WireJson.decodeFromString(LicenseClaims.serializer(), payload.decodeToString())
        } catch (e: ProtocolException) {
            return false
        } catch (e: SerializationException) {
            return false
        } catch (e: IllegalArgumentException) {
            return false
        }
        return claims.product == PRODUCT && claims.home == homeHash(homeId)
    }

    private fun signatureValid(payload: ByteArray, signature: ByteArray, publicKey: ByteArray): Boolean {
        val verifier = Ed25519Signer()
        verifier.init(false, Ed25519PublicKeyParameters(publicKey, 0))
        verifier.update(payload, 0, payload.size)
        return verifier.verifySignature(signature)
    }
}

class Licensing(private val publicKey: ByteArray, private val homeId: String, private val store: LicenseStore) {
    val paid: Boolean get() = store.license?.let { License.verify(it, homeId, publicKey) } == true

    fun install(token: String): Boolean {
        if (!License.verify(token, homeId, publicKey)) return false
        store.license = token
        return true
    }

    fun clear() {
        store.license = null
    }
}
