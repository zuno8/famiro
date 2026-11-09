package famiro.core

import java.net.URI

class PairingOffer(val homeId: String, val hubPublic: ByteArray, val secret: ByteArray) {
    fun toUri(): String = "famiro://pair?h=$homeId&k=${B64.encode(hubPublic)}&s=${B64.encode(secret)}"

    companion object {
        fun parse(uri: String): PairingOffer? {
            val parsed = runCatching { URI(uri) }.getOrNull() ?: return null
            if (parsed.scheme != "famiro" || parsed.host != "pair") return null
            val params = parsed.rawQuery.orEmpty().split("&")
                .mapNotNull { it.split("=", limit = 2).takeIf { kv -> kv.size == 2 } }
                .associate { (k, v) -> k to v }
            val home = params["h"] ?: return null
            val hub = params["k"] ?: return null
            val secret = params["s"] ?: return null
            return runCatching { PairingOffer(home, B64.decode(hub), B64.decode(secret)) }.getOrNull()
        }
    }
}

object Pairing {
    const val SECRET_BYTES = 16
    const val HOME_ID_BYTES = 16

    fun request(offer: PairingOffer, client: KeyPair, name: String): PairingRequest {
        val pub = B64.encode(client.publicKey)
        return PairingRequest(offer.homeId, pub, name, B64.encode(mac(offer.secret, offer.homeId, pub, name)))
    }

    fun verify(request: PairingRequest, homeId: String, secret: ByteArray): Boolean {
        if (request.home != homeId) return false
        val given = runCatching { B64.decode(request.mac) }.getOrNull() ?: return false
        return Crypto.constantTimeEquals(given, mac(secret, request.home, request.pub, request.name))
    }

    private fun mac(secret: ByteArray, home: String, pub: String, name: String): ByteArray =
        Crypto.hmac(secret, "famiro/1 pair|$home|$pub|$name".toByteArray())
}

class PairingWindow(
    private val hub: KeyPair,
    private val homeId: String,
    private val clock: () -> Long,
    private val ttlMs: Long = 5 * 60_000,
) {
    private var secret: ByteArray? = null
    private var expiresAt = 0L

    fun open(): PairingOffer {
        val fresh = Crypto.randomBytes(Pairing.SECRET_BYTES)
        secret = fresh
        expiresAt = clock() + ttlMs
        return PairingOffer(homeId, hub.publicKey, fresh)
    }

    fun check(request: PairingRequest): Boolean {
        val current = secret ?: return false
        if (clock() > expiresAt) {
            close()
            return false
        }
        return Pairing.verify(request, homeId, current)
    }

    fun close() {
        secret = null
    }
}

class PairedClient(
    val clientId: String,
    val publicKey: ByteArray,
    val name: String,
    val addedAt: Long? = null,
    val lastUsedAt: Long? = null,
)

fun PairingRequest.toClient(): PairedClient {
    val key = B64.decode(pub)
    if (key.size != Crypto.KEY_BYTES) throw ProtocolException("bad public key")
    return PairedClient(Crypto.clientId(key), key, name)
}
