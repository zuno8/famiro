package famiro.core

class Channel private constructor(
    private val homeId: String,
    val clientId: String,
    private val keys: SessionKeys,
) {
    fun seal(direction: Direction, plaintext: ByteArray): Envelope {
        val nonce = Crypto.randomBytes(Crypto.NONCE_BYTES)
        val ciphertext = Crypto.seal(keys.of(direction), nonce, aad(direction), plaintext)
        return Envelope(
            v = PROTOCOL_VERSION,
            home = homeId,
            client = clientId,
            dir = direction.wire,
            n = B64.encode(nonce),
            ct = B64.encode(ciphertext),
        )
    }

    fun open(envelope: Envelope, direction: Direction): ByteArray {
        if (envelope.v != PROTOCOL_VERSION) throw ProtocolException("unsupported version")
        if (envelope.home != homeId || envelope.client != clientId) throw ProtocolException("wrong channel")
        if (envelope.dir != direction.wire) throw ProtocolException("wrong direction")
        return Crypto.open(keys.of(direction), B64.decode(envelope.n), aad(direction), B64.decode(envelope.ct))
    }

    private fun aad(direction: Direction): ByteArray =
        "famiro/1|$homeId|$clientId|${direction.wire}".toByteArray()

    companion object {
        fun forHub(hub: KeyPair, homeId: String, clientPublic: ByteArray) = Channel(
            homeId,
            Crypto.clientId(clientPublic),
            Crypto.sessionKeys(hub.privateKey, clientPublic, B64.decode(homeId)),
        )

        fun forClient(client: KeyPair, homeId: String, hubPublic: ByteArray) = Channel(
            homeId,
            Crypto.clientId(client.publicKey),
            Crypto.sessionKeys(client.privateKey, hubPublic, B64.decode(homeId)),
        )
    }
}
