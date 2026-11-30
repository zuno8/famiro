package famiro.core

import java.security.MessageDigest

object PairingCode {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val LENGTH = 10

    fun generate(): String {
        val bytes = Crypto.randomBytes(LENGTH)
        return String(CharArray(LENGTH) { ALPHABET[bytes[it].toInt() and 31] })
    }

    fun display(code: String): String = code.chunked(5).joinToString("-")

    fun normalize(input: String): String? {
        val cleaned = input.uppercase()
            .filterNot { it == '-' || it.isWhitespace() }
            .map {
                when (it) {
                    'O' -> '0'
                    'I', 'L' -> '1'
                    else -> it
                }
            }
            .joinToString("")
        if (cleaned.length != LENGTH || cleaned.any { it !in ALPHABET }) return null
        return cleaned
    }

    fun id(code: String): String = B64.encode(digest("famiro/1 code-id|$code").copyOf(16))

    fun mailboxId(code: String): String = "${id(code)}_o"

    fun seal(offer: PairingOffer, code: String): String {
        val nonce = Crypto.randomBytes(Crypto.NONCE_BYTES)
        val ciphertext = Crypto.seal(key(code), nonce, AAD, offer.toUri().toByteArray())
        return "${B64.encode(nonce)}.${B64.encode(ciphertext)}"
    }

    fun open(sealed: String, code: String): PairingOffer? {
        val parts = sealed.split(".")
        if (parts.size != 2) return null
        return try {
            val plain = Crypto.open(key(code), B64.decode(parts[0]), AAD, B64.decode(parts[1]))
            PairingOffer.parse(plain.decodeToString())
        } catch (e: ProtocolException) {
            null
        }
    }

    private val AAD = "famiro/1 code".toByteArray()

    private fun key(code: String): ByteArray = digest("famiro/1 code-key|$code")

    private fun digest(text: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
}
