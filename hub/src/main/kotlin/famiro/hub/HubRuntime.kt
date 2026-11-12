package famiro.hub

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import famiro.core.B64
import famiro.core.CommandHandler
import famiro.core.DoorController
import famiro.core.Envelope
import famiro.core.Licensing
import famiro.core.Outcome
import famiro.core.PairedClient
import famiro.core.PairingCode
import famiro.core.Invite
import famiro.core.License
import famiro.core.Pairing
import famiro.core.PairingCandidate
import famiro.core.PairingRequest
import famiro.core.PairingWindow
import famiro.core.ReplayGuard
import famiro.core.ResetDesk
import famiro.core.WireJson
import famiro.core.pairingAck
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.SerializationException

class PendingPairing(val candidate: PairingCandidate)

sealed interface Recovery {
    data object Idle : Recovery
    data class Waiting(val device: String, val code: String) : Recovery
    data object Approved : Recovery
    data object Declined : Recovery
    data object Expired : Recovery
}

class HubRuntime(
    private val context: Context,
    door: DoorController,
    private val scope: CoroutineScope,
    onOutcome: (Outcome) -> Unit,
) {
    val store = HubStore(context)
    private val clock = System::currentTimeMillis
    private val window = PairingWindow(store.keyPair, store.homeId, clock)
    private val invites = PairingWindow(store.keyPair, store.homeId, clock)
    private val resets = ResetDesk(clock)
    private val handler = CommandHandler(
        store.keyPair, store.homeId, store, ReplayGuard(store), door, clock, onOutcome, store::revokedKey, resets, ::onResetAnswer,
        onAdmitted = store::markUsed,
        licensing = Licensing(B64.decode(BuildConfig.LICENSE_PUBLIC_KEY), store.homeId, store),
        version = BuildConfig.VERSION_NAME,
        invites = ::openInvite,
    )
    private val listeners = mutableMapOf<String, ListenerRegistration>()
    private var relay: Relay? = null

    private val _pending = MutableStateFlow<PendingPairing?>(null)
    val pending: StateFlow<PendingPairing?> = _pending

    private val _recovery = MutableStateFlow<Recovery>(Recovery.Idle)
    val recovery: StateFlow<Recovery> = _recovery

    private val _online = MutableStateFlow(false)
    val online: StateFlow<Boolean> = _online

    fun start() {
        scope.launch {
            try {
                connect()
            } catch (e: Exception) {
                Log.e(TAG, "relay start failed", e)
            }
        }
    }

    fun stop() {
        listeners.values.forEach { it.remove() }
        listeners.clear()
        _online.value = false
    }

    private var offerId: String? = null
    private var inviteId: String? = null

    fun openPairing(): Pair<String, String> {
        val offer = window.open()
        val code = PairingCode.generate()
        withdrawOffer()
        val id = PairingCode.mailboxId(code)
        offerId = id
        scope.launch { relay?.offer(id, PairingCode.seal(offer, code)) }
        return offer.toUri() to PairingCode.display(code)
    }

    private fun openInvite(): Invite? {
        val relay = relay ?: return null
        val offer = invites.open()
        val code = PairingCode.generate()
        val id = PairingCode.mailboxId(code)
        inviteId?.let { old -> scope.launch { relay.withdraw(old) } }
        inviteId = id
        scope.launch { relay.offer(id, PairingCode.seal(offer, code)) }
        return Invite(offer.toUri(), PairingCode.display(code))
    }

    private fun closeInvite() {
        invites.close()
        val id = inviteId ?: return
        inviteId = null
        scope.launch { relay?.withdraw(id) }
    }

    fun closePairing() {
        window.close()
        _pending.value = null
        withdrawOffer()
    }

    private fun withdrawOffer() {
        val id = offerId ?: return
        offerId = null
        scope.launch { relay?.withdraw(id) }
    }

    fun confirm(pairing: PendingPairing, name: String): PairedClient {
        closePairing()
        return admit(pairing.candidate, name)
    }

    private fun admit(candidate: PairingCandidate, name: String): PairedClient {
        val client = candidate.toClient().let { PairedClient(it.clientId, it.publicKey, name) }
        store.addClient(client)
        val relay = relay ?: return client
        listenTo(relay, client.clientId)
        scope.launch {
            relay.reply(client.clientId, encode(pairingAck(store.keyPair, store.homeId, client, clock())))
            relay.stat(License.homeHash(store.homeId), candidate.platform)
        }
        return client
    }

    fun startRecovery(client: PairedClient) {
        val relay = relay ?: return
        val pending = resets.open(client.clientId)
        _recovery.value = Recovery.Waiting(client.name, pending.code)
        scope.launch {
            relay.request(client.clientId, encode(resets.seal(store.keyPair, store.homeId, client.publicKey, pending)))
            delay(pending.expiresAt - clock())
            if (resets.pending === pending) {
                resets.cancel()
                _recovery.value = Recovery.Expired
                relay.clearRequest(client.clientId)
            }
        }
    }

    fun endRecovery() {
        val pending = resets.pending
        resets.cancel()
        _recovery.value = Recovery.Idle
        pending?.let { scope.launch { relay?.clearRequest(it.clientId) } }
    }

    private fun onResetAnswer(approved: Boolean) {
        if (approved) store.clearAdminPassword()
        _recovery.value = if (approved) Recovery.Approved else Recovery.Declined
    }

    fun rename(client: PairedClient, name: String) {
        store.renameClient(client.clientId, name)
    }

    fun revoke(client: PairedClient) {
        store.removeClient(client.clientId)
        scope.launch { relay?.clear(client.clientId) }
    }

    private suspend fun connect() {
        val app = firebaseApp()
        val auth = FirebaseAuth.getInstance(app)
        auth.currentUser ?: auth.signInAnonymously().await().user ?: return
        val relay = Relay(FirebaseFirestore.getInstance(app, BuildConfig.FIRESTORE_DATABASE), store.homeId)
        this.relay = relay
        listeners[PAIRING] = relay.onPairing(::onPairing)
        (store.clients() + store.revoked()).forEach { listenTo(relay, it.clientId) }
        _online.value = true
        Log.i(TAG, "relay online")
    }

    private fun listenTo(relay: Relay, clientId: String) {
        listeners.remove(clientId)?.remove()
        listeners[clientId] = relay.onCommand(clientId, ::onCommand)
    }

    private fun onCommand(text: String) {
        scope.launch {
            val relay = relay ?: return@launch
            val envelope = decode(text) ?: return@launch
            val reply = handler.handle(envelope) ?: return@launch
            relay.reply(envelope.client, encode(reply))
        }
    }

    private fun onPairing(text: String) {
        val request = try {
            WireJson.decodeFromString(PairingRequest.serializer(), text)
        } catch (e: SerializationException) {
            return
        } catch (e: IllegalArgumentException) {
            return
        }
        val candidate = Pairing.open(request, store.keyPair, store.homeId) ?: return
        if (invites.check(candidate)) {
            closeInvite()
            admit(candidate, candidate.name)
            return
        }
        if (!window.check(candidate)) return
        _pending.value = PendingPairing(candidate)
    }

    private fun decode(text: String?): Envelope? = try {
        text?.let { WireJson.decodeFromString(Envelope.serializer(), it) }
    } catch (e: SerializationException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    private fun encode(envelope: Envelope): String = WireJson.encodeToString(Envelope.serializer(), envelope)

    private fun firebaseApp(): FirebaseApp {
        FirebaseApp.getApps(context).firstOrNull { it.name == APP_NAME }?.let { return it }
        val options = FirebaseOptions.Builder()
            .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
            .setApplicationId(BuildConfig.FIREBASE_APP_ID)
            .setApiKey(BuildConfig.FIREBASE_API_KEY)
            .build()
        return FirebaseApp.initializeApp(context, options, APP_NAME)
    }

    companion object {
        private const val TAG = "famiro"
        private const val APP_NAME = "famiro"
        private const val PAIRING = "pairing"
    }
}
