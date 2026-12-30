package famiro.core

import org.bouncycastle.crypto.InvalidCipherTextException
import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.macs.HMac
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

class ProtocolException(message: String) : Exception(message)

object B64 {
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun encode(bytes: ByteArray): String = encoder.encodeToString(bytes)

    fun decode(text: String): ByteArray = try {
        decoder.decode(text)
    } catch (e: IllegalArgumentException) {
        throw ProtocolException("bad base64")
    }
}

class KeyPair(val privateKey: ByteArray, val publicKey: ByteArray) {
    companion object {
        fun generate(): KeyPair = fromPrivate(X25519PrivateKeyParameters(Crypto.random).encoded)

        fun fromPrivate(privateKey: ByteArray): KeyPair {
            val key = X25519PrivateKeyParameters(privateKey, 0)
            return KeyPair(privateKey.copyOf(), key.generatePublicKey().encoded)
        }
    }
}

enum class Direction(val wire: String) {
    C2H("c2h"),
    H2C("h2c"),
}

class SessionKeys(private val c2h: ByteArray, private val h2c: ByteArray) {
    fun of(direction: Direction): ByteArray = if (direction == Direction.C2H) c2h else h2c
}

object Crypto {
    const val KEY_BYTES = 32
    const val NONCE_BYTES = 12
    private const val TAG_BITS = 128

    val random = SecureRandom()

    fun randomBytes(size: Int): ByteArray = ByteArray(size).also(random::nextBytes)

    /** base64url(SHA-256(homeId)), the hub's identity on famiro-api. */
    fun homeHash(homeId: String): String = B64.encode(MessageDigest.getInstance("SHA-256").digest(homeId.toByteArray()))

    fun sessionKeys(privateKey: ByteArray, peerPublic: ByteArray, homeId: ByteArray): SessionKeys {
        val shared = sharedSecret(privateKey, peerPublic)
        return SessionKeys(
            c2h = hkdf(shared, homeId, "famiro/1 c2h"),
            h2c = hkdf(shared, homeId, "famiro/1 h2c"),
        )
    }

    fun seal(key: ByteArray, nonce: ByteArray, aad: ByteArray, plaintext: ByteArray): ByteArray {
        val cipher = aead(true, key, nonce, aad)
        val out = ByteArray(cipher.getOutputSize(plaintext.size))
        val written = cipher.processBytes(plaintext, 0, plaintext.size, out, 0)
        cipher.doFinal(out, written)
        return out
    }

    fun open(key: ByteArray, nonce: ByteArray, aad: ByteArray, ciphertext: ByteArray): ByteArray {
        val cipher = aead(false, key, nonce, aad)
        val out = ByteArray(cipher.getOutputSize(ciphertext.size))
        try {
            val written = cipher.processBytes(ciphertext, 0, ciphertext.size, out, 0)
            cipher.doFinal(out, written)
        } catch (e: InvalidCipherTextException) {
            throw ProtocolException("decrypt failed")
        }
        return out
    }

    fun hmac(key: ByteArray, message: ByteArray): ByteArray {
        val mac = HMac(SHA256Digest())
        mac.init(KeyParameter(key))
        mac.update(message, 0, message.size)
        return ByteArray(mac.macSize).also { mac.doFinal(it, 0) }
    }

    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    fun clientId(publicKey: ByteArray): String =
        B64.encode(MessageDigest.getInstance("SHA-256").digest(publicKey).copyOf(16))

    private fun sharedSecret(privateKey: ByteArray, peerPublic: ByteArray): ByteArray {
        if (peerPublic.size != KEY_BYTES) throw ProtocolException("bad public key")
        val agreement = X25519Agreement()
        agreement.init(X25519PrivateKeyParameters(privateKey, 0))
        val out = ByteArray(agreement.agreementSize)
        try {
            agreement.calculateAgreement(X25519PublicKeyParameters(peerPublic, 0), out, 0)
        } catch (e: IllegalStateException) {
            throw ProtocolException("weak public key")
        }
        return out
    }

    private fun hkdf(ikm: ByteArray, salt: ByteArray, info: String): ByteArray {
        val generator = HKDFBytesGenerator(SHA256Digest())
        generator.init(HKDFParameters(ikm, salt, info.toByteArray()))
        return ByteArray(KEY_BYTES).also { generator.generateBytes(it, 0, it.size) }
    }

    private fun aead(encrypt: Boolean, key: ByteArray, nonce: ByteArray, aad: ByteArray): ChaCha20Poly1305 {
        if (nonce.size != NONCE_BYTES) throw ProtocolException("bad nonce")
        return ChaCha20Poly1305().apply { init(encrypt, AEADParameters(KeyParameter(key), TAG_BITS, nonce, aad)) }
    }
}
