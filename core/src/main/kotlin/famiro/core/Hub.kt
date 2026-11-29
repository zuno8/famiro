package famiro.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.SerializationException
import kotlin.math.abs

fun interface Allowlist {
    fun publicKey(clientId: String): ByteArray?
}

class CommandHandler(
    private val hub: KeyPair,
    private val homeId: String,
    private val allowlist: Allowlist,
    private val replay: ReplayGuard,
    private val door: DoorController,
    private val clock: () -> Long,
    private val onOutcome: (Outcome) -> Unit = {},
    private val revoked: Allowlist = Allowlist { null },
    private val onAdmitted: (clientId: String) -> Unit = {},
    private val licensing: Licensing? = null,
    private val version: String? = null,
    private val update: () -> String? = { null },
) {
    private val running = Mutex()
    private val backoff = Backoff(clock)
    private var backoffError: String? = null

    suspend fun handle(envelope: Envelope): Envelope? {
        val clientPublic = allowlist.publicKey(envelope.client) ?: return revokedReply(envelope)
        val channel = Channel.forHub(hub, homeId, clientPublic)
        val command = decode(channel, envelope) ?: return null
        when (replay.admit(envelope.client, command, clock())) {
            Admission.REPLAYED -> return null
            Admission.STALE -> return seal(channel, command, Outcome(DoorState.UNKNOWN, ErrorCode.STALE))
            Admission.FRESH -> onAdmitted(envelope.client)
        }
        if (command.op == Op.LICENSE) {
            return seal(channel, command, installLicense(command))
        }
        if (command.op != Op.STATUS && licensing?.paid == false) {
            return seal(channel, command, Outcome(DoorState.UNKNOWN, ErrorCode.NOT_PAID))
        }

        val held = backoffError?.takeIf { backoff.remainingMs() > 0 }
        if (held != null) {
            return seal(channel, command, Outcome(DoorState.UNKNOWN, held))
        }

        val outcome = if (running.tryLock()) {
            try {
                run(command.op).also(::track).also(onOutcome)
            } finally {
                running.unlock()
            }
        } else {
            Outcome(DoorState.UNKNOWN, ErrorCode.BUSY)
        }

        return seal(channel, command, outcome)
    }

    private fun track(outcome: Outcome) {
        when (outcome.error) {
            null -> {
                backoff.reset()
                backoffError = null
            }
            ErrorCode.APP_UNAVAILABLE, ErrorCode.NOT_SYNCED -> {
                backoff.fail()
                backoffError = outcome.error
            }
        }
    }

    private fun installLicense(command: Command): Outcome {
        val token = command.license ?: return Outcome(DoorState.UNKNOWN, ErrorCode.BAD_LICENSE)
        if (licensing?.install(token) != true) return Outcome(DoorState.UNKNOWN, ErrorCode.BAD_LICENSE)
        return Outcome(DoorState.UNKNOWN)
    }

    private fun revokedReply(envelope: Envelope): Envelope? {
        val key = revoked.publicKey(envelope.client) ?: return null
        val channel = Channel.forHub(hub, homeId, key)
        val command = decode(channel, envelope) ?: return null
        if (abs(clock() - command.ts) > REVOKED_WINDOW_MS) return null
        return seal(channel, command, Outcome(DoorState.UNKNOWN, ErrorCode.REVOKED))
    }

    private fun seal(channel: Channel, command: Command, outcome: Outcome): Envelope {
        val reply = Reply(
            seq = command.seq,
            result = if (outcome.error == null) ResultCode.OK else ResultCode.ERROR,
            state = outcome.state,
            error = outcome.error,
            retry = backoff.remainingSeconds(),
            ts = clock(),
            paid = licensing?.paid == true,
            until = licensing?.until,
            hub = version,
            update = update(),
        )
        return channel.seal(Direction.H2C, WireJson.encodeToString(Reply.serializer(), reply).toByteArray())
    }

    private fun decode(channel: Channel, envelope: Envelope): Command? = try {
        WireJson.decodeFromString(Command.serializer(), channel.open(envelope, Direction.C2H).decodeToString())
    } catch (e: ProtocolException) {
        null
    } catch (e: SerializationException) {
        null
    }

    companion object {
        private const val REVOKED_WINDOW_MS = 60_000L
    }

    private suspend fun run(op: Op): Outcome = when (op) {
        Op.STATUS -> door.status()
        Op.LOCK -> door.ensure(DoorState.LOCKED)
        Op.UNLOCK -> door.ensure(DoorState.UNLOCKED)
        Op.LICENSE -> Outcome(DoorState.UNKNOWN)
    }
}

fun pairingAck(hub: KeyPair, homeId: String, client: PairedClient, nowMs: Long): Envelope {
    val reply = Reply(seq = 0, result = ResultCode.OK, state = DoorState.UNKNOWN, ts = nowMs)
    return Channel.forHub(hub, homeId, client.publicKey)
        .seal(Direction.H2C, WireJson.encodeToString(Reply.serializer(), reply).toByteArray())
}
