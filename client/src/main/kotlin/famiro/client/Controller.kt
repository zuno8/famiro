package famiro.client

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.google.firebase.FirebaseException
import com.google.firebase.firestore.FirebaseFirestoreException
import famiro.core.Backoff
import famiro.core.ClientSession
import famiro.core.DoorState
import famiro.core.ErrorCode
import famiro.core.FamiroApi
import famiro.core.HubClock
import famiro.core.KeyPair
import famiro.core.Op
import famiro.core.PairingCode
import famiro.core.PairingOffer
import famiro.core.Platform
import famiro.core.Reply
import famiro.core.ResultCode
import famiro.core.SlotRefused
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class Controller(private val context: Context, private val scope: CoroutineScope) {
    private val store = ClientStore(context)
    private val clock = HubClock(store.offset())
    private val mailbox = MailboxClient(context) { clock.now(System.currentTimeMillis()) }
    private val api = FamiroApi(BuildConfig.LICENSE_SERVER)
    private var paired: Paired? = store.paired()
    private val replies = MutableSharedFlow<String>(extraBufferCapacity = REPLY_BUFFER)
    private var listening: Job? = null
    private val silence = Backoff(System::currentTimeMillis)
    private var hold: Job? = null

    private val _state = MutableStateFlow(UiState(paired = paired != null, lastReply = store.lastReply()))
    val state: StateFlow<UiState> = _state

    fun start() {
        val current = paired ?: return
        if (listening?.isActive == true) return
        listening = scope.launch {
            try {
                mailbox.listen(current.session().replyId).collect { replies.emit(it) }
            } catch (e: FirebaseFirestoreException) {
                listening = null
                if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) forget()
            } catch (e: FirebaseException) {
                listening = null
            }
        }
    }

    fun stop() {
        listening?.cancel()
        listening = null
    }

    fun refresh() = run(Op.STATUS)

    fun autoRefresh() {
        if (silence.remainingMs() > 0 || _state.value.held) return
        refresh()
    }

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

    fun pairWithCode(input: String, turnstile: String) {
        if (_state.value.busy) return
        val code = PairingCode.normalize(input) ?: return _state.update { it.copy(problem = Problem.BAD_CODE) }
        _state.update { it.copy(busy = true, problem = null) }
        scope.launch {
            val answer = api.offer(PairingCode.id(code), turnstile)
                ?: return@launch _state.update { it.copy(busy = false, problem = Problem.NETWORK) }
            _state.update { it.copy(busy = false) }
            val offer = answer.string("sealed")?.let { PairingCode.open(it, code) }
                ?: return@launch _state.update { it.copy(problem = Problem.CODE_NOT_FOUND) }
            pair(offer)
        }
    }

    private fun pair(offer: PairingOffer) {
        val keys = KeyPair.generate()
        val session = ClientSession(keys, offer.homeId, offer.hubPublic)
        _state.update { it.copy(busy = true, problem = null) }
        scope.launch {
            val request = ClientSession.pairingRequest(offer, keys, deviceName(), Platform.ANDROID)
            val answer = api.pair(offer.pass, offer.homeId, request, Platform.ANDROID)
                ?: return@launch _state.update { it.copy(busy = false, problem = Problem.NETWORK) }
            val token = answer.string("token")
                ?: return@launch _state.update { it.copy(busy = false, problem = Problem.CODE_NOT_FOUND) }
            stop()
            val ack = try {
                mailbox.signIn(token)
                withTimeoutOrNull(PAIR_TIMEOUT_MS) {
                    mailbox.listen(session.replyId).mapNotNull { session.reply(it, 0) }.first()
                }
            } catch (e: FirebaseException) {
                return@launch _state.update { it.copy(busy = false, problem = Problem.NETWORK) }
            }
            if (ack?.result != ResultCode.OK) {
                return@launch _state.update { it.copy(busy = false, problem = Problem.PAIR_FAILED) }
            }
            val fresh = Paired(offer.homeId, offer.hubPublic, keys)
            store.save(fresh)
            learn(ack)
            paired = fresh
            _state.value = UiState(paired = true)
            start()
            refresh()
        }
    }

    private fun forget() {
        stop()
        mailbox.signOut()
        store.forget()
        paired = null
        _state.value = UiState(paired = false, problem = Problem.REVOKED)
    }

    private fun run(op: Op) {
        val current = paired ?: return
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, problem = null) }
        start()
        scope.launch {
            val reply = try {
                send(current, op)
            } catch (e: SlotRefused) {
                return@launch forget()
            } catch (e: FirebaseException) {
                silence.fail()
                return@launch _state.update { it.after(null, System.currentTimeMillis()).copy(problem = Problem.NETWORK) }
            }
            if (reply?.error == ErrorCode.REVOKED) return@launch forget()
            if (reply == null) silence.fail() else silence.reset()
            holdFor(reply?.retry)
            _state.update { it.after(reply, System.currentTimeMillis()) }
        }
    }

    private fun holdFor(seconds: Int?) {
        hold?.cancel()
        if (seconds == null) return _state.update { it.copy(held = false) }
        _state.update { it.copy(held = true) }
        hold = scope.launch {
            delay(seconds * 1_000L)
            _state.update { it.copy(held = false) }
        }
    }

    private suspend fun send(current: Paired, op: Op): Reply? {
        val first = exchange(current, op)
        if (first?.error != ErrorCode.STALE) return first
        return exchange(current, op)
    }

    private suspend fun exchange(current: Paired, op: Op): Reply? = coroutineScope {
        val session = current.session()
        val seq = store.nextSeq()
        val reply = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(REPLY_TIMEOUT_MS) { replies.mapNotNull { session.reply(it, seq) }.first() }
        }
        if (!mailbox.send(session.commandId, session.command(op, seq, clock.now(System.currentTimeMillis())))) {
            reply.cancel()
            return@coroutineScope null
        }
        reply.await()?.also(::learn)
    }

    private fun learn(reply: Reply) {
        val now = System.currentTimeMillis()
        clock.learn(reply, now)
        store.saveReply(clock.offsetMs, now)
    }

    private fun deviceName(): String =
        (Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) ?: Build.MODEL).take(NAME_MAX)

    companion object {
        private const val REPLY_TIMEOUT_MS = 15_000L
        private const val REPLY_BUFFER = 8
        private const val PAIR_TIMEOUT_MS = 5 * 60_000L
        private const val NAME_MAX = 40
    }
}
