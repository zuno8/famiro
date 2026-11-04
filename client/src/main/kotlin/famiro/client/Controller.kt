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
import famiro.core.PairingOffer
import famiro.core.Reply
import famiro.core.ResultCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class Problem { OFFLINE, NOT_SYNCED, APP, NOT_CONFIRMED, BUSY, BAD_CODE, PAIR_FAILED, NETWORK }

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

    fun pair(code: String) {
        if (_state.value.busy) return
        val offer = PairingOffer.parse(code) ?: return _state.update { it.copy(problem = Problem.BAD_CODE) }
        val keys = KeyPair.generate()
        val session = ClientSession(keys, offer.homeId, offer.hubPublic)
        _state.update { it.copy(busy = true, problem = null) }
        scope.launch {
            val ack = try {
                withTimeoutOrNull(PAIR_TIMEOUT_MS) {
                    mailbox.put(Mailbox.pairing(offer.homeId), ClientSession.pairingRequest(offer, keys, deviceName()))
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
        _state.value = UiState(paired = false)
    }

    private fun run(op: Op) {
        val current = paired ?: return
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, problem = null) }
        scope.launch {
            val reply = try {
                send(current, op)
            } catch (e: FirebaseException) {
                return@launch _state.update { it.copy(busy = false, problem = Problem.NETWORK) }
            }
            if (reply?.error == ErrorCode.REVOKED) return@launch forget()
            _state.update { apply(it, reply) }
        }
    }

    private suspend fun send(current: Paired, op: Op): Reply? = withTimeoutOrNull(REPLY_TIMEOUT_MS) {
        val session = current.session()
        val seq = store.nextSeq()
        mailbox.put(session.commandId, session.command(op, seq, System.currentTimeMillis()))
        mailbox.await(session.replyId, REPLY_TIMEOUT_MS) { session.reply(it, seq) }
    }

    private fun apply(state: UiState, reply: Reply?): UiState {
        if (reply == null) return state.copy(busy = false, problem = Problem.OFFLINE)
        val door = if (reply.state == DoorState.UNKNOWN) state.door else reply.state
        return state.copy(
            busy = false,
            door = door,
            problem = reply.error?.let(::problemOf),
            updatedAt = if (reply.state == DoorState.UNKNOWN) state.updatedAt else System.currentTimeMillis(),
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
        private const val REPLY_TIMEOUT_MS = 90_000L
        private const val PAIR_TIMEOUT_MS = 5 * 60_000L
        private const val NAME_MAX = 40
    }
}
