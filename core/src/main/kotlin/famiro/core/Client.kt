package famiro.core

import kotlinx.serialization.SerializationException

class ClientSession(keys: KeyPair, val homeId: String, hubPublic: ByteArray) {
    private val channel = Channel.forClient(keys, homeId, hubPublic)

    val clientId: String get() = channel.clientId

    val commandId: String get() = Mailbox.command(homeId, clientId)

    val replyId: String get() = Mailbox.reply(homeId, clientId)

    val requestId: String get() = Mailbox.request(homeId, clientId)

    fun command(op: Op, seq: Long, nowMs: Long, ref: String? = null, license: String? = null): String {
        val plaintext = WireJson.encodeToString(Command.serializer(), Command(op, seq, nowMs, ref, license)).toByteArray()
        return WireJson.encodeToString(Envelope.serializer(), channel.seal(Direction.C2H, plaintext))
    }

    fun reply(text: String, seq: Long): Reply? = try {
        val envelope = WireJson.decodeFromString(Envelope.serializer(), text)
        val reply = WireJson.decodeFromString(Reply.serializer(), channel.open(envelope, Direction.H2C).decodeToString())
        reply.takeIf { it.seq == seq }
    } catch (e: ProtocolException) {
        null
    } catch (e: SerializationException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    fun resetRequest(text: String, nowMs: Long): ResetRequest? = try {
        val envelope = WireJson.decodeFromString(Envelope.serializer(), text)
        val request = WireJson.decodeFromString(ResetRequest.serializer(), channel.open(envelope, Direction.H2C).decodeToString())
        request.takeIf { kotlin.math.abs(nowMs - it.ts) <= REQUEST_WINDOW_MS }
    } catch (e: ProtocolException) {
        null
    } catch (e: SerializationException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    companion object {
        private const val REQUEST_WINDOW_MS = 5 * 60_000L

        fun pairingRequest(offer: PairingOffer, keys: KeyPair, name: String, platform: String): String =
            WireJson.encodeToString(PairingRequest.serializer(), Pairing.request(offer, keys, name, platform))

        fun nextSeq(last: Long, nowMs: Long): Long = maxOf(last + 1, nowMs)
    }
}
