package famiro.core

import kotlinx.serialization.SerializationException
import java.net.URI

class PairingOffer(val homeId: String, val hubPublic: ByteArray, val secret: ByteArray, val pass: String) {
    fun toUri(): String = "famiro://pair?h=$homeId&k=${B64.encode(hubPublic)}&s=${B64.encode(secret)}&p=$pass"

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
            val pass = params["p"] ?: return null
            return runCatching { PairingOffer(home, B64.decode(hub), B64.decode(secret), pass) }.getOrNull()
        }
    }
}

object Platform {
    const val IOS = "ios"
    const val ANDROID = "android"
    const val OTHER = "other"

    fun of(value: String?): String = if (value == IOS || value == ANDROID) value else OTHER
}

class PairingCandidate(val publicKey: ByteArray, val name: String, val platform: String, val mac: ByteArray) {
    fun toClient(): PairedClient = PairedClient(Crypto.clientId(publicKey), publicKey, name, platform = platform)
}

object Pairing {
    const val SECRET_BYTES = 16
    const val HOME_ID_BYTES = 16
    const val NAME_MAX = 40

    fun request(offer: PairingOffer, client: KeyPair, name: String, platform: String): PairingRequest {
        val pub = B64.encode(client.publicKey)
        val hello = PairingHello(name, platform, B64.encode(mac(offer.secret, offer.homeId, pub, name, platform)))
        val channel = Channel.forClient(client, offer.homeId, offer.hubPublic)
        val plaintext = WireJson.encodeToString(PairingHello.serializer(), hello).toByteArray()
        return PairingRequest(pub, channel.seal(Direction.C2H, plaintext))
    }

    fun open(request: PairingRequest, hub: KeyPair, homeId: String): PairingCandidate? = try {
        val key = B64.decode(request.pub)
        val channel = Channel.forHub(hub, homeId, key)
        val hello = WireJson.decodeFromString(PairingHello.serializer(), channel.open(request.env, Direction.C2H).decodeToString())
        PairingCandidate(key, hello.name.take(NAME_MAX), Platform.of(hello.platform), B64.decode(hello.mac))
    } catch (e: ProtocolException) {
        null
    } catch (e: SerializationException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    fun verify(candidate: PairingCandidate, homeId: String, secret: ByteArray): Boolean {
        val expected = mac(secret, homeId, B64.encode(candidate.publicKey), candidate.name, candidate.platform)
        return Crypto.constantTimeEquals(candidate.mac, expected)
    }

    private fun mac(secret: ByteArray, home: String, pub: String, name: String, platform: String): ByteArray =
        Crypto.hmac(secret, "famiro/1 pair|$home|$pub|$name|$platform".toByteArray())
}

class PairingWindow(
    private val hub: KeyPair,
    private val homeId: String,
    private val clock: () -> Long,
    private val ttlMs: Long = 5 * 60_000,
) {
    private var secret: ByteArray? = null
    private var expiresAt = 0L

    fun open(pass: String): PairingOffer {
        val fresh = Crypto.randomBytes(Pairing.SECRET_BYTES)
        secret = fresh
        expiresAt = clock() + ttlMs
        return PairingOffer(homeId, hub.publicKey, fresh, pass)
    }

    fun check(candidate: PairingCandidate): Boolean {
        val current = secret ?: return false
        if (clock() > expiresAt) {
            close()
            return false
        }
        return Pairing.verify(candidate, homeId, current)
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
    val platform: String = Platform.OTHER,
)
