package famiro.cli

import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.client.j2se.BufferedImageLuminanceSource
import com.google.zxing.common.HybridBinarizer
import famiro.core.B64
import famiro.core.ClientSession
import famiro.core.Crypto
import famiro.core.FamiroApi
import famiro.core.ErrorCode
import famiro.core.HubClock
import famiro.core.KeyPair
import famiro.core.License
import famiro.core.LicenseClaims
import famiro.core.LicenseState
import famiro.core.Op
import famiro.core.PairingOffer
import famiro.core.Platform
import famiro.core.Reply
import famiro.core.ResultCode
import famiro.core.SlotCount
import famiro.core.SlotStore
import famiro.core.SlotWriter
import kotlinx.coroutines.runBlocking
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.system.exitProcess

private const val USAGE = """usage:
  famiro pair <famiro://pair?... | qr.png> <device name>
  famiro status | lock | unlock
  famiro license <key.pem>     sign a license for the paired home and send it to the hub

env: FAMIRO_PROJECT, FAMIRO_DATABASE, FAMIRO_API_KEY, FAMIRO_API (famiro-api base), FAMIRO_STATE (default ~/.famiro/client.json)"""

private const val REPLY_TIMEOUT_MS = 15_000L
private const val PAIR_TIMEOUT_MS = 5 * 60_000L
private const val POLL_MS = 1_000L

fun main(args: Array<String>) {
    val project = System.getenv("FAMIRO_PROJECT") ?: fail(USAGE)
    val database = System.getenv("FAMIRO_DATABASE") ?: fail(USAGE)
    val apiKey = System.getenv("FAMIRO_API_KEY") ?: fail(USAGE)
    val stateFile = StateFile(File(System.getenv("FAMIRO_STATE") ?: "${System.getProperty("user.home")}/.famiro/client.json"))
    val rest = FirestoreRest(project, apiKey, database)
    when (args.firstOrNull()) {
        "pair" -> pair(rest, FamiroApi(System.getenv("FAMIRO_API") ?: fail(USAGE)), stateFile, args.getOrNull(1) ?: fail(USAGE), args.getOrNull(2) ?: fail(USAGE))
        "status" -> send(rest, stateFile, Op.STATUS)
        "lock" -> send(rest, stateFile, Op.LOCK)
        "unlock" -> send(rest, stateFile, Op.UNLOCK)
        "license" -> license(rest, stateFile, File(args.getOrNull(1) ?: fail(USAGE)))
        else -> fail(USAGE)
    }
}

private fun pair(rest: FirestoreRest, api: FamiroApi, stateFile: StateFile, source: String, name: String) {
    val offer = (if (source.startsWith("famiro://")) PairingOffer.parse(source) else PairingOffer.parse(readQr(File(source))))
        ?: fail("not a famiro pairing link or QR")
    val keys = KeyPair.generate()
    val request = ClientSession.pairingRequest(offer, keys, name, Platform.OTHER)
    val answer = runBlocking { api.pair(offer.pass, offer.homeId, request, Platform.OTHER) } ?: fail("famiro-api unreachable")
    val token = answer.string("token") ?: fail("pairing refused: ${answer.error}")
    val firebase = rest.signIn(Crypto.clientId(keys.publicKey), token)
    val state = ClientState(B64.encode(keys.privateKey), firebase.uid, firebase.refreshToken, offer.homeId, B64.encode(offer.hubPublic))
    stateFile.save(state)
    println("waiting for the hub to confirm…")
    val ack = awaitReply(rest, firebase, session(state), 0, PAIR_TIMEOUT_MS) ?: fail("no confirmation from the hub")
    stateFile.save(state.copy(offset = HubClock().apply { learn(ack, System.currentTimeMillis()) }.offsetMs))
    println(if (ack.result == ResultCode.OK) "paired" else "pairing failed")
}

private fun license(rest: FirestoreRest, stateFile: StateFile, keyFile: File) {
    val saved = stateFile.load() ?: fail("not paired; run: famiro pair …")
    val seed = Base64.getMimeDecoder().decode(keyFile.readLines().filterNot { it.startsWith("-----") }.joinToString("")).takeLast(32)
    val claims = LicenseClaims(License.homeHash(saved.home), License.PRODUCT, LicenseState.PAID, issued = System.currentTimeMillis())
    send(rest, stateFile, Op.LICENSE, License.sign(claims, seed.toByteArray()))
}

private fun send(rest: FirestoreRest, stateFile: StateFile, op: Op, license: String? = null) {
    val saved = stateFile.load() ?: fail("not paired; run: famiro pair …")
    val firebase = rest.refresh(saved.uid, saved.refreshToken)
    stateFile.save(saved.copy(refreshToken = firebase.refreshToken))
    val clock = HubClock(saved.offset)
    val slots = SlotWriter(RestSlots(rest, firebase)) { utcDay(clock.now(System.currentTimeMillis())) }
    val first = exchange(rest, firebase, stateFile, slots, clock, op, license)
    val reply = (if (first?.error == ErrorCode.STALE) exchange(rest, firebase, stateFile, slots, clock, op, license) else first)
        ?: fail("no reply from the hub")
    val paid = when {
        !reply.paid -> "unpaid"
        reply.until != null -> "free until ${reply.until}"
        else -> "paid"
    }
    println(
        listOfNotNull(
            reply.state.name.lowercase(),
            reply.error,
            reply.retry?.let { "retry in ${it}s" },
            paid,
            reply.hub?.let { "hub $it" },
            reply.update?.let { "update $it" },
        ).joinToString(" · "),
    )
    if (reply.error != null) exitProcess(2)
}

private fun exchange(
    rest: FirestoreRest,
    firebase: Session,
    stateFile: StateFile,
    slots: SlotWriter,
    clock: HubClock,
    op: Op,
    license: String?,
): Reply? {
    val saved = stateFile.load() ?: fail("not paired; run: famiro pair …")
    val seq = ClientSession.nextSeq(saved.seq, System.currentTimeMillis())
    stateFile.save(saved.copy(seq = seq))
    val session = session(saved)
    val command = session.command(op, seq, clock.now(System.currentTimeMillis()), license = license)
    if (!runBlocking { slots.write(session.commandId, command) }) fail("daily command limit reached")
    val reply = awaitReply(rest, firebase, session, seq) ?: return null
    clock.learn(reply, System.currentTimeMillis())
    stateFile.load()?.let { stateFile.save(it.copy(offset = clock.offsetMs)) }
    return reply
}

private class RestSlots(private val rest: FirestoreRest, private val firebase: Session) : SlotStore {
    override suspend fun count(id: String): SlotCount? = rest.count(firebase, id)

    override suspend fun write(id: String, fields: Map<String, Any>) = rest.write(firebase, id, fields)
}

private fun utcDay(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()

private fun awaitReply(
    rest: FirestoreRest,
    firebase: Session,
    session: ClientSession,
    seq: Long,
    timeoutMs: Long = REPLY_TIMEOUT_MS,
): Reply? {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        val reply = rest.read(firebase, session.replyId)?.let { session.reply(it, seq) }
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
