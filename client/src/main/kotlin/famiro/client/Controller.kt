package famiro.client

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.google.firebase.FirebaseException
import famiro.core.ClientSession
import famiro.core.DoorState
import famiro.core.ErrorCode
import famiro.core.KeyPair
import famiro.core.Mailbox
import famiro.core.Op
import famiro.core.PairingCode
import famiro.core.PairingOffer
import famiro.core.Platform
import famiro.core.Reply
import famiro.core.ResultCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

enum class Problem { CODE_NOT_FOUND, REVOKED, OFFLINE, NOT_SYNCED, APP, NOT_CONFIRMED, BUSY, BAD_CODE, PAIR_FAILED, NETWORK }

data class UiState(
    val paired: Boolean,
    val door: DoorState = DoorState.UNKNOWN,
    val busy: Boolean = false,
    val problem: Problem? = null,
    val updatedAt: Long? = null,
)

class Controller(private val context: Context, private val scope: CoroutineScope) {
    private val store = ClientStore(context)
    private val mailbox = MailboxClient(context)
    private var paired: Paired? = store.paired()

    private val _state = MutableStateFlow(UiState(paired = paired != null))
    val state: StateFlow<UiState> = _state

    fun refresh() = run(Op.STATUS)

    fun toggle() {
        when (_state.value.door) {
            DoorState.LOCKED -> run(Op.UNLOCK)
            DoorState.UNLOCKED -> run(Op.LOCK)
            DoorState.UNKNOWN -> Unit
        }
    }

    fun pair(uri: String) {
        if (_state.value.busy) return
        val offer = PairingOffer.parse(uri) ?: return _state.update { it.copy(problem = Problem.BAD_CODE) }
        pair(offer)
    }

    fun pairWithCode(input: String) {
        if (_state.value.busy) return
        val code = PairingCode.normalize(input) ?: return _state.update { it.copy(problem = Problem.BAD_CODE) }
        _state.update { it.copy(busy = true, problem = null) }
        scope.launch {
            val offer = try {
                mailbox.read(PairingCode.mailboxId(code))?.let { PairingCode.open(it, code) }
            } catch (e: FirebaseException) {
                return@launch _state.update { it.copy(busy = false, problem = Problem.NETWORK) }
            }
            _state.update { it.copy(busy = false) }
            if (offer == null) return@launch _state.update { it.copy(problem = Problem.CODE_NOT_FOUND) }
            pair(offer)
        }
    }

    private fun pair(offer: PairingOffer) {
        val keys = KeyPair.generate()
        val session = ClientSession(keys, offer.homeId, offer.hubPublic)
        _state.update { it.copy(busy = true, problem = null) }
        scope.launch {
            val ack = try {
                withTimeoutOrNull(PAIR_TIMEOUT_MS) {
                    mailbox.put(Mailbox.pairing(offer.homeId), ClientSession.pairingRequest(offer, keys, deviceName(), Platform.ANDROID))
                    mailbox.await(session.replyId, PAIR_TIMEOUT_MS) { session.reply(it, 0) }
                }
            } catch (e: FirebaseException) {
                return@launch _state.update { it.copy(busy = false, problem = Problem.NETWORK) }
            }
            if (ack?.result != ResultCode.OK) {
                return@launch _state.update { it.copy(busy = false, problem = Problem.PAIR_FAILED) }
            }
            val fresh = Paired(offer.homeId, offer.hubPublic, keys)
            store.save(fresh)
            paired = fresh
            _state.value = UiState(paired = true)
            refresh()
        }
    }

    private fun forget() {
        store.forget()
        paired = null
        _state.value = UiState(paired = false, problem = Problem.REVOKED)
    }

    private fun run(op: Op) {
        val current = paired ?: return
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, problem = null) }
        scope.launch {
            val reply = try {
                send(current, op)
            } catch (e: FirebaseException) {
                return@launch _state.update { apply(it, op, null).copy(problem = Problem.NETWORK) }
            }
            if (reply?.error == ErrorCode.REVOKED) return@launch forget()
            _state.update { apply(it, op, reply) }
        }
    }

    private suspend fun send(current: Paired, op: Op): Reply? = coroutineScope {
        val session = current.session()
        val seq = store.nextSeq()
        val command = session.command(op, seq, System.currentTimeMillis())
        mailbox.put(session.commandId, command)
        val reply = async { mailbox.await(session.replyId, REPLY_TIMEOUT_MS) { session.reply(it, seq) } }
        val unclaimed = async {
            delay(PICKUP_MS)
            mailbox.withdraw(session.commandId, command)
        }
        select {
            reply.onAwait { it }
            unclaimed.onAwait { taken -> if (taken) null else reply.await() }
        }.also {
            reply.cancel()
            unclaimed.cancel()
        }
    }

    private fun apply(state: UiState, op: Op, reply: Reply?): UiState {
        val problem = if (reply == null) Problem.OFFLINE else reply.error?.let(::problemOf)
        if (op !in DOOR_OPS) return state.copy(busy = false, problem = problem)
        val door = reply?.state ?: DoorState.UNKNOWN
        return state.copy(
            busy = false,
            door = door,
            problem = problem,
            updatedAt = if (door == DoorState.UNKNOWN) null else System.currentTimeMillis(),
        )
    }

    private fun problemOf(code: String): Problem = when (code) {
        ErrorCode.NOT_SYNCED -> Problem.NOT_SYNCED
        ErrorCode.APP_UNAVAILABLE -> Problem.APP
        ErrorCode.NOT_CONFIRMED -> Problem.NOT_CONFIRMED
        ErrorCode.BUSY -> Problem.BUSY
        else -> Problem.APP
    }

    private fun deviceName(): String =
        (Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) ?: Build.MODEL).take(NAME_MAX)

    companion object {
        private const val REPLY_TIMEOUT_MS = 15_000L
        private const val PICKUP_MS = 5_000L
        private val DOOR_OPS = setOf(Op.STATUS, Op.LOCK, Op.UNLOCK)
        private const val PAIR_TIMEOUT_MS = 5 * 60_000L
        private const val NAME_MAX = 40
    }
}
