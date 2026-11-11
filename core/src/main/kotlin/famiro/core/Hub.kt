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
    private val resets: ResetDesk? = null,
    private val onReset: (approved: Boolean) -> Unit = {},
    private val onAdmitted: (clientId: String) -> Unit = {},
    private val licensing: Licensing? = null,
    private val version: String? = null,
    private val update: () -> String? = { null },
    private val invites: () -> Invite? = { null },
) {
    private val running = Mutex()

    suspend fun handle(envelope: Envelope): Envelope? {
        val clientPublic = allowlist.publicKey(envelope.client) ?: return revokedReply(envelope)
        val channel = Channel.forHub(hub, homeId, clientPublic)
        val command = decode(channel, envelope) ?: return null
        if (!replay.admit(envelope.client, command, clock())) return null
        onAdmitted(envelope.client)
        if (command.op == Op.APPROVE_RESET || command.op == Op.DECLINE_RESET) {
            return seal(channel, command, answerReset(envelope.client, command))
        }
        if (command.op == Op.LICENSE) {
            return seal(channel, command, installLicense(command))
        }
        if (command.op == Op.INVITE) {
            val invite = invites()
            return seal(channel, command, Outcome(DoorState.UNKNOWN, if (invite == null) ErrorCode.NO_INVITE else null), invite)
        }
        if (command.op != Op.STATUS && licensing?.paid == false) {
            return seal(channel, command, Outcome(DoorState.UNKNOWN, ErrorCode.NOT_PAID))
        }

        val outcome = if (running.tryLock()) {
            try {
                run(command.op).also(onOutcome)
            } finally {
                running.unlock()
            }
        } else {
            Outcome(DoorState.UNKNOWN, ErrorCode.BUSY)
        }

        return seal(channel, command, outcome)
    }

    private fun answerReset(clientId: String, command: Command): Outcome {
        val desk = resets ?: return Outcome(DoorState.UNKNOWN, ErrorCode.NO_REQUEST)
        if (!desk.answer(clientId, command.ref)) return Outcome(DoorState.UNKNOWN, ErrorCode.NO_REQUEST)
        onReset(command.op == Op.APPROVE_RESET)
        return Outcome(DoorState.UNKNOWN)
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

    private fun seal(channel: Channel, command: Command, outcome: Outcome, invite: Invite? = null): Envelope {
        val reply = Reply(
            seq = command.seq,
            result = if (outcome.error == null) ResultCode.OK else ResultCode.ERROR,
            state = outcome.state,
            error = outcome.error,
            ts = clock(),
            paid = licensing?.paid == true,
            hub = version,
            update = update(),
            invite = invite,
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
        Op.APPROVE_RESET, Op.DECLINE_RESET, Op.LICENSE, Op.INVITE -> Outcome(DoorState.UNKNOWN, ErrorCode.NO_REQUEST)
    }
}

fun pairingAck(hub: KeyPair, homeId: String, client: PairedClient, nowMs: Long): Envelope {
    val reply = Reply(seq = 0, result = ResultCode.OK, state = DoorState.UNKNOWN, ts = nowMs)
    return Channel.forHub(hub, homeId, client.publicKey)
        .seal(Direction.H2C, WireJson.encodeToString(Reply.serializer(), reply).toByteArray())
}
