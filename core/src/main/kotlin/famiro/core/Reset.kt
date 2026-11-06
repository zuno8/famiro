package famiro.core

class PendingReset(val clientId: String, val ref: String, val code: String, val expiresAt: Long)

class ResetDesk(private val clock: () -> Long, private val ttlMs: Long = 5 * 60_000) {
    var pending: PendingReset? = null
        private set

    fun open(clientId: String): PendingReset {
        val digits = Crypto.randomBytes(4).fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xff) } % 10_000
        return PendingReset(
            clientId = clientId,
            ref = B64.encode(Crypto.randomBytes(16)),
            code = digits.toString().padStart(4, '0'),
            expiresAt = clock() + ttlMs,
        ).also { pending = it }
    }

    fun answer(clientId: String, ref: String?): Boolean {
        val current = pending ?: return false
        if (current.clientId != clientId || current.ref != ref) return false
        pending = null
        return clock() <= current.expiresAt
    }

    fun cancel() {
        pending = null
    }

    fun seal(hub: KeyPair, homeId: String, clientPublic: ByteArray, request: PendingReset): Envelope {
        val body = ResetRequest(request.ref, request.code, clock())
        return Channel.forHub(hub, homeId, clientPublic)
            .seal(Direction.H2C, WireJson.encodeToString(ResetRequest.serializer(), body).toByteArray())
    }
}
