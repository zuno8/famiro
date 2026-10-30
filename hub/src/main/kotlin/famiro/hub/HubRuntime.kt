package famiro.hub

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import famiro.core.B64
import famiro.core.CommandHandler
import famiro.core.DoorController
import famiro.core.Envelope
import famiro.core.PairedClient
import famiro.core.PairingRequest
import famiro.core.PairingWindow
import famiro.core.ProtocolException
import famiro.core.ReplayGuard
import famiro.core.WireJson
import famiro.core.pairingAck
import famiro.core.toClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.SerializationException

class PendingPairing(val request: PairingRequest, val uid: String)

class HubRuntime(private val context: Context, door: DoorController, private val scope: CoroutineScope) {
    val store = HubStore(context)
    private val clock = System::currentTimeMillis
    private val window = PairingWindow(store.keyPair, store.homeId, clock)
    private val handler = CommandHandler(store.keyPair, store.homeId, store, ReplayGuard(store), door, clock)
    private val listeners = mutableListOf<ListenerRegistration>()
    private var relay: Relay? = null

    private val _pending = MutableStateFlow<PendingPairing?>(null)
    val pending: StateFlow<PendingPairing?> = _pending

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
        listeners.forEach { it.remove() }
        listeners.clear()
        _online.value = false
    }

    fun openPairing(): String = window.open().toUri()

    fun closePairing() {
        window.close()
        _pending.value = null
    }

    fun confirm(pairing: PendingPairing) {
        window.close()
        _pending.value = null
        val client = try {
            pairing.request.toClient(pairing.uid)
        } catch (e: ProtocolException) {
            return
        }
        store.addClient(client)
        scope.launch {
            val relay = relay ?: return@launch
            publishHome(relay)
            relay.reply(client.uid, encode(pairingAck(store.keyPair, store.homeId, client, clock())))
        }
    }

    fun revoke(client: PairedClient) {
        store.removeClient(client.clientId)
        scope.launch { relay?.let { publishHome(it) } }
    }

    private suspend fun connect() {
        val app = firebaseApp()
        val auth = FirebaseAuth.getInstance(app)
        val user = auth.currentUser ?: auth.signInAnonymously().await().user ?: return
        val relay = Relay(FirebaseFirestore.getInstance(app, BuildConfig.FIRESTORE_DATABASE), user.uid, store.homeId)
        publishHome(relay)
        this.relay = relay
        listeners += relay.onCommands(::onCommand)
        listeners += relay.onPairings(::onPairing)
        _online.value = true
        Log.i(TAG, "relay online")
    }

    private suspend fun publishHome(relay: Relay) {
        relay.publishHome(B64.encode(store.keyPair.publicKey), store.clients().map { it.uid }.distinct())
    }

    private fun onCommand(doc: DocumentSnapshot) {
        scope.launch {
            val relay = relay ?: return@launch
            relay.delete(doc.reference)
            val envelope = decode(doc.getString("env")) ?: return@launch
            val client = store.client(envelope.client) ?: return@launch
            val reply = handler.handle(envelope) ?: return@launch
            relay.reply(client.uid, encode(reply))
        }
    }

    private fun onPairing(doc: DocumentSnapshot) {
        scope.launch {
            relay?.delete(doc.reference)
            val request = PairingRequest(
                home = doc.getString("home") ?: return@launch,
                pub = doc.getString("pub") ?: return@launch,
                name = doc.getString("name") ?: return@launch,
                mac = doc.getString("mac") ?: return@launch,
            )
            val uid = doc.getString("uid") ?: return@launch
            if (!window.check(request)) return@launch
            _pending.value = PendingPairing(request, uid)
        }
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
    }
}
