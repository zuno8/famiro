package famiro.cli

import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.client.j2se.BufferedImageLuminanceSource
import com.google.zxing.common.HybridBinarizer
import famiro.core.B64
import famiro.core.ClientSession
import famiro.core.KeyPair
import famiro.core.License
import famiro.core.LicenseClaims
import famiro.core.Mailbox
import famiro.core.Op
import famiro.core.PairingCode
import famiro.core.PairingOffer
import famiro.core.Platform
import famiro.core.Reply
import famiro.core.ResultCode
import java.io.File
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.system.exitProcess

private const val USAGE = """usage:
  famiro pair <famiro://pair?... | qr.png | hub code> <device name>
  famiro status | lock | unlock
  famiro invite                ask the hub for a code another phone can pair with remotely
  famiro approve-reset         approve the hub's pending admin password reset
  famiro license <key.pem>     sign a license for the paired home and send it to the hub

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
        "invite" -> send(rest, stateFile, Op.INVITE)
        "approve-reset" -> approveReset(rest, stateFile)
        "license" -> license(rest, stateFile, File(args.getOrNull(1) ?: fail(USAGE)))
        else -> fail(USAGE)
    }
}

private fun pair(rest: FirestoreRest, stateFile: StateFile, source: String, name: String) {
    val firebase = rest.signUp()
    val code = PairingCode.normalize(source)
    val offer = when {
        source.startsWith("famiro://") -> PairingOffer.parse(source)
        code != null -> rest.read(firebase, PairingCode.mailboxId(code))?.let { PairingCode.open(it, code) }
        else -> PairingOffer.parse(readQr(File(source)))
    } ?: fail("not a famiro pairing code, or it expired")
    val keys = KeyPair.generate()
    val state = ClientState(B64.encode(keys.privateKey), firebase.uid, firebase.refreshToken, offer.homeId, B64.encode(offer.hubPublic))
    stateFile.save(state)
    rest.put(firebase, Mailbox.pairing(offer.homeId), ClientSession.pairingRequest(offer, keys, name, Platform.OTHER))
    println("waiting for the hub to confirm…")
    val ack = awaitReply(rest, firebase, session(state), 0) ?: fail("no confirmation from the hub")
    println(if (ack.result == ResultCode.OK) "paired" else "pairing failed")
}

private fun license(rest: FirestoreRest, stateFile: StateFile, keyFile: File) {
    val saved = stateFile.load() ?: fail("not paired; run: famiro pair …")
    val seed = Base64.getMimeDecoder().decode(keyFile.readLines().filterNot { it.startsWith("-----") }.joinToString("")).takeLast(32)
    val claims = LicenseClaims(License.homeHash(saved.home), License.PRODUCT, System.currentTimeMillis())
    send(rest, stateFile, Op.LICENSE, License.sign(claims, seed.toByteArray()))
}

private fun send(rest: FirestoreRest, stateFile: StateFile, op: Op, license: String? = null) {
    val saved = stateFile.load() ?: fail("not paired; run: famiro pair …")
    val firebase = rest.refresh(saved.uid, saved.refreshToken)
    val seq = ClientSession.nextSeq(saved.seq, System.currentTimeMillis())
    val state = saved.copy(refreshToken = firebase.refreshToken, seq = seq)
    stateFile.save(state)
    val session = session(state)
    rest.put(firebase, session.commandId, session.command(op, seq, System.currentTimeMillis(), license = license))
    val reply = awaitReply(rest, firebase, session, seq) ?: fail("no reply from the hub")
    val paid = if (reply.paid) "paid" else "unpaid"
    println(listOfNotNull(reply.state.name.lowercase(), reply.error, paid, reply.hub?.let { "hub $it" }, reply.update?.let { "update $it" }).joinToString(" · "))
    reply.invite?.let { println("pair with ${it.code} or ${it.uri}") }
    if (reply.error != null) exitProcess(2)
}

private fun approveReset(rest: FirestoreRest, stateFile: StateFile) {
    val saved = stateFile.load() ?: fail("not paired; run: famiro pair …")
    val firebase = rest.refresh(saved.uid, saved.refreshToken)
    val session = session(saved)
    val request = rest.take(firebase, session.requestId)?.let { session.resetRequest(it, System.currentTimeMillis()) }
        ?: fail("no reset request from the hub")
    println("hub code ${request.code}")
    val seq = ClientSession.nextSeq(saved.seq, System.currentTimeMillis())
    stateFile.save(saved.copy(refreshToken = firebase.refreshToken, seq = seq))
    rest.put(firebase, session.commandId, session.command(Op.APPROVE_RESET, seq, System.currentTimeMillis(), request.ref))
    val reply = awaitReply(rest, firebase, session, seq) ?: fail("no reply from the hub")
    println(reply.error ?: "approved")
}

private fun awaitReply(rest: FirestoreRest, firebase: Session, session: ClientSession, seq: Long): Reply? {
    val deadline = System.currentTimeMillis() + REPLY_TIMEOUT_MS
    while (System.currentTimeMillis() < deadline) {
        val reply = rest.take(firebase, session.replyId)?.let { session.reply(it, seq) }
        if (reply != null) return reply
        Thread.sleep(POLL_MS)
    }
    return null
}

private fun session(state: ClientState): ClientSession =
    ClientSession(KeyPair.fromPrivate(B64.decode(state.privateKey)), state.home, B64.decode(state.hubKey))

private fun readQr(file: File): String {
    val image = ImageIO.read(file) ?: fail("cannot read ${file.path}")
    val bitmap = BinaryBitmap(HybridBinarizer(BufferedImageLuminanceSource(image)))
    return MultiFormatReader().decode(bitmap).text
}

private fun fail(message: String): Nothing {
    System.err.println(message)
    exitProcess(1)
}
