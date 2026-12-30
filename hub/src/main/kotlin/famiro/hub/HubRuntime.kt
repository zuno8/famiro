package famiro.hub

import android.content.Context
import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import famiro.core.B64
import famiro.core.CommandHandler
import famiro.core.Door
import famiro.core.Envelope
import famiro.core.FamiroApi
import famiro.core.Licensing
import famiro.core.Outcome
import famiro.core.PairedClient
import famiro.core.PairingCode
import famiro.core.License
import famiro.core.Pairing
import famiro.core.PairingCandidate
import famiro.core.PairingRequest
import famiro.core.PairingWindow
import famiro.core.ReplayGuard
import famiro.core.WireJson
import famiro.core.pairingAck
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

class PendingPairing(val candidate: PairingCandidate)

class HubRuntime(
    private val context: Context,
    door: Door,
    parent: CoroutineScope,
    onOutcome: (Outcome) -> Unit,
    val accountId: String,
) {
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))
    val store = HubStore(context, accountId)
    private val clock = System::currentTimeMillis
    private val window = PairingWindow(store.keyPair, store.homeId, clock)
    private val licensing = Licensing(B64.decode(BuildConfig.LICENSE_PUBLIC_KEY), store.homeId, store, clock)
    val account = Account.of(context)
    private val api = FamiroApi(BuildConfig.LICENSE_SERVER)
    private val homeHash = License.homeHash(store.homeId)
    val activator = Activator(account, api, licensing, store, homeHash)
    val updates = Updates(context, BuildConfig.UPDATE_URL)
    private val handler = CommandHandler(
        store.keyPair, store.homeId, store, ReplayGuard(store), door, clock, onOutcome, store::revokedKey,
        onAdmitted = store::markUsed,
        licensing = licensing,
        version = BuildConfig.VERSION_NAME,
        update = { updates.available.value?.version },
    )
    private val listeners = mutableMapOf<String, ListenerRegistration>()
    private var relay: Relay? = null

    private val _pending = MutableStateFlow<PendingPairing?>(null)
    val pending: StateFlow<PendingPairing?> = _pending

    private val _online = MutableStateFlow(false)
    val online: StateFlow<Boolean> = _online

    private val _registered = MutableStateFlow(store.registered)
    val registered: StateFlow<Boolean> = _registered

    fun start() {
        scope.launch {
            while (true) {
                connect()
                delay(CONNECT_RETRY_MS)
            }
        }
        scope.launch {
            while (true) {
                updates.check()
                if (account.state.value.verified && activator.dailyCheck) {
                    try {
                        activator.sync(move = false)
                    } catch (e: AccountException) {
                        Log.w(TAG, "daily license check failed", e)
                    }
                }
                delay(DAILY_MS)
            }
        }
    }

    /** Registers the hub with famiro-api, which gives the owner's account its relay sign-in, then connects. */
    suspend fun register(turnstile: String): Boolean {
        val token = account.token() ?: return false
        val answer = api.registerHub(token, homeHash, turnstile)
        if (answer?.ok != true) return false
        store.registered = true
        _registered.value = true
        connect()
        return true
    }

    fun stop() {
        closePairing()
        listeners.values.forEach { it.remove() }
        listeners.clear()
        _online.value = false
        scope.cancel()
    }

    /** Opens pairing with a one-time pass from famiro-api; the QR and the typed code both carry it. */
    suspend fun openPairing(): Pair<String, String>? {
        val token = account.token() ?: return null
        val pass = api.grant(token)?.takeIf { it.ok }?.string("pass") ?: return null
        val offer = window.open(pass)
        val code = PairingCode.generate()
        val published = api.publishOffer(token, PairingCode.id(code), PairingCode.seal(offer, code))
        if (published?.ok != true) return null
        return offer.toUri() to PairingCode.display(code)
    }

    fun closePairing() {
        window.close()
        _pending.value = null
    }

    fun confirm(pairing: PendingPairing, name: String): PairedClient {
        closePairing()
        return admit(pairing.candidate, name)
    }

    /** A request the owner turned down still added the phone to the hub's sign-in on the server; take it off. */
    fun reject(pairing: PendingPairing) {
        closePairing()
        val clientId = pairing.candidate.toClient().clientId
        scope.launch { account.token()?.let { api.revoke(it, store.homeId, clientId) } }
    }

    private fun admit(candidate: PairingCandidate, name: String): PairedClient {
        val client = candidate.toClient().let { PairedClient(it.clientId, it.publicKey, name, platform = it.platform) }
        store.addClient(client)
        scope.launch {
            account.token()
            val relay = relay ?: return@launch
            listenTo(relay, client.clientId)
            relay.reply(client.clientId, encode(pairingAck(store.keyPair, store.homeId, client, clock())))
        }
        return client
    }

    fun rename(client: PairedClient, name: String) {
        store.renameClient(client.clientId, name)
    }

    fun revoke(client: PairedClient) {
        store.removeClient(client.clientId)
        listeners.remove(client.clientId)?.remove()
        scope.launch {
            val token = account.token() ?: return@launch
            if (api.revoke(token, store.homeId, client.clientId)?.ok == true) account.token()
        }
    }

    private suspend fun connect() {
        if (relay != null || !store.registered || !account.state.value.verified) return
        try {
            account.token() ?: return
        } catch (e: AccountException) {
            Log.w(TAG, "relay sign-in failed", e)
            return
        }
        if (relay != null) return
        val relay = Relay(FirebaseFirestore.getInstance(Firebase.app(context), BuildConfig.FIRESTORE_DATABASE), store.homeId, ::disconnect)
        this.relay = relay
        listeners[PAIRING] = relay.onPairing(::onPairing)
        store.clients().forEach { listenTo(relay, it.clientId) }
        _online.value = true
        Log.i(TAG, "relay online")
    }

    /** Firestore never revives a listener that failed, so all of them go and the connect loop starts over. */
    private fun disconnect() {
        listeners.values.forEach { it.remove() }
        listeners.clear()
        relay = null
        _online.value = false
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

    companion object {
        private const val TAG = "famiro"
        private const val DAILY_MS = 24 * 60 * 60_000L
        private const val CONNECT_RETRY_MS = 30_000L
        private const val PAIRING = "pairing"
    }
}
