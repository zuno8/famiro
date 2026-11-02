package famiro.cli

import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.client.j2se.BufferedImageLuminanceSource
import com.google.zxing.common.HybridBinarizer
import famiro.core.B64
import famiro.core.Channel
import famiro.core.Command
import famiro.core.Direction
import famiro.core.Envelope
import famiro.core.KeyPair
import famiro.core.Mailbox
import famiro.core.Op
import famiro.core.Pairing
import famiro.core.PairingOffer
import famiro.core.PairingRequest
import famiro.core.ProtocolException
import famiro.core.Reply
import famiro.core.ResultCode
import famiro.core.WireJson
import java.io.File
import javax.imageio.ImageIO
import kotlin.system.exitProcess

private const val USAGE = """usage:
  famiro pair <famiro://pair?... | qr.png> <device name>
  famiro status | lock | unlock

env: FAMIRO_PROJECT, FAMIRO_DATABASE, FAMIRO_API_KEY, FAMIRO_STATE (default ~/.famiro/client.json)"""

private const val REPLY_TIMEOUT_MS = 150_000L
private const val POLL_MS = 1_000L

fun main(args: Array<String>) {
    val project = System.getenv("FAMIRO_PROJECT") ?: fail(USAGE)
    val database = System.getenv("FAMIRO_DATABASE") ?: fail(USAGE)
    val apiKey = System.getenv("FAMIRO_API_KEY") ?: fail(USAGE)
    val stateFile = StateFile(File(System.getenv("FAMIRO_STATE") ?: "${System.getProperty("user.home")}/.famiro/client.json"))
    val rest = FirestoreRest(project, apiKey, database)
    when (args.firstOrNull()) {
        "pair" -> pair(rest, stateFile, args.getOrNull(1) ?: fail(USAGE), args.getOrNull(2) ?: fail(USAGE))
        "status" -> send(rest, stateFile, Op.STATUS)
        "lock" -> send(rest, stateFile, Op.LOCK)
        "unlock" -> send(rest, stateFile, Op.UNLOCK)
        else -> fail(USAGE)
    }
}

private fun pair(rest: FirestoreRest, stateFile: StateFile, source: String, name: String) {
    val offer = PairingOffer.parse(if (source.startsWith("famiro://")) source else readQr(File(source)))
        ?: fail("not a famiro pairing code")
    val keys = KeyPair.generate()
    val session = rest.signUp()
    val request = Pairing.request(offer, keys, name)
    val state = ClientState(B64.encode(keys.privateKey), session.uid, session.refreshToken, offer.homeId, B64.encode(offer.hubPublic))
    stateFile.save(state)
    rest.put(session, Mailbox.pairing(offer.homeId), WireJson.encodeToString(PairingRequest.serializer(), request))
    println("waiting for the hub to confirm…")
    val ack = awaitReply(rest, session, state, 0) ?: fail("no confirmation from the hub")
    println(if (ack.result == ResultCode.OK) "paired" else "pairing failed")
}

private fun send(rest: FirestoreRest, stateFile: StateFile, op: Op) {
    val saved = stateFile.load() ?: fail("not paired; run: famiro pair …")
    val session = rest.refresh(saved.uid, saved.refreshToken)
    val seq = maxOf(saved.seq + 1, System.currentTimeMillis())
    val state = saved.copy(refreshToken = session.refreshToken, seq = seq)
    stateFile.save(state)
    val channel = channel(state)
    val command = Command(op, seq, System.currentTimeMillis())
    val envelope = channel.seal(Direction.C2H, WireJson.encodeToString(Command.serializer(), command).toByteArray())
    rest.put(session, Mailbox.command(state.home, channel.clientId), WireJson.encodeToString(Envelope.serializer(), envelope))
    val reply = awaitReply(rest, session, state, seq) ?: fail("no reply from the hub")
    println(listOfNotNull(reply.state.name.lowercase(), reply.error).joinToString(" · "))
    if (reply.error != null) exitProcess(2)
}

private fun awaitReply(rest: FirestoreRest, session: Session, state: ClientState, seq: Long): Reply? {
    val channel = channel(state)
    val id = Mailbox.reply(state.home, channel.clientId)
    val deadline = System.currentTimeMillis() + REPLY_TIMEOUT_MS
    while (System.currentTimeMillis() < deadline) {
        val reply = rest.take(session, id)?.let { open(channel, it) }
        if (reply != null && reply.seq == seq) return reply
        Thread.sleep(POLL_MS)
    }
    return null
}

private fun open(channel: Channel, env: String): Reply? = try {
    val envelope = WireJson.decodeFromString(Envelope.serializer(), env)
    WireJson.decodeFromString(Reply.serializer(), channel.open(envelope, Direction.H2C).decodeToString())
} catch (e: ProtocolException) {
    null
} catch (e: IllegalArgumentException) {
    null
}

private fun channel(state: ClientState): Channel =
    Channel.forClient(KeyPair.fromPrivate(B64.decode(state.privateKey)), state.home, B64.decode(state.hubKey))

private fun readQr(file: File): String {
    val image = ImageIO.read(file) ?: fail("cannot read ${file.path}")
    val bitmap = BinaryBitmap(HybridBinarizer(BufferedImageLuminanceSource(image)))
    return MultiFormatReader().decode(bitmap).text
}

private fun fail(message: String): Nothing {
    System.err.println(message)
    exitProcess(1)
}
