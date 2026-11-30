package famiro.client

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import famiro.core.Mailbox
import famiro.core.SlotCount
import famiro.core.SlotRefused
import famiro.core.SlotStore
import famiro.core.SlotWriter
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.time.Instant
import java.time.ZoneOffset

class MailboxClient(private val context: Context, private val now: () -> Long) : SlotStore {
    private var db: FirebaseFirestore? = null
    private val slots = SlotWriter(this) { Instant.ofEpochMilli(now()).atZone(ZoneOffset.UTC).toLocalDate().toString() }

    /** Signs in with the relay token famiro-api gave for the pairing pass, replacing any earlier sign-in. */
    suspend fun signIn(token: String) {
        auth().signInWithCustomToken(token).await()
    }

    fun signOut() {
        if (FirebaseApp.getApps(context).any { it.name == APP_NAME }) auth().signOut()
    }

    suspend fun send(id: String, text: String): Boolean = slots.write(id, text)

    fun listen(id: String): Flow<String> = callbackFlow {
        val registration = doc(id).addSnapshotListener { snapshot, error ->
            if (error != null) {
                close(error)
                return@addSnapshotListener
            }
            if (snapshot == null || !snapshot.exists() || snapshot.metadata.hasPendingWrites()) return@addSnapshotListener
            snapshot.getString("env")?.let(::trySend)
        }
        awaitClose { registration.remove() }
    }

    override suspend fun count(id: String): SlotCount? {
        val snapshot = doc(id).get(Source.SERVER).await()
        return SlotCount.of(snapshot.getString("day"), snapshot.getLong("n"))
    }

    override suspend fun write(id: String, fields: Map<String, Any>) {
        try {
            doc(id).set(fields).await()
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) throw SlotRefused(e)
            throw e
        }
    }

    private fun doc(id: String) = firestore().collection(Mailbox.COLLECTION).document(id)

    private fun firestore(): FirebaseFirestore =
        db ?: FirebaseFirestore.getInstance(app(), BuildConfig.FIRESTORE_DATABASE).also { db = it }

    private fun auth(): FirebaseAuth = FirebaseAuth.getInstance(app())

    private fun app(): FirebaseApp = FirebaseApp.getApps(context).firstOrNull { it.name == APP_NAME }
        ?: FirebaseApp.initializeApp(
            context,
            FirebaseOptions.Builder()
                .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                .setApiKey(BuildConfig.FIREBASE_API_KEY)
                .build(),
            APP_NAME,
        )

    companion object {
        private const val APP_NAME = "famiro"
    }
}
