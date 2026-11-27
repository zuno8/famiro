package famiro.client

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseOptions
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import famiro.core.Mailbox
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Date

class MailboxClient(private val context: Context) {
    private var db: FirebaseFirestore? = null

    suspend fun put(id: String, text: String) {
        doc(id).set(
            mapOf("env" to text, "expireAt" to Timestamp(Date(System.currentTimeMillis() + Mailbox.TTL_MS))),
        ).await()
    }

    suspend fun <T : Any> await(id: String, timeoutMs: Long, accept: (String) -> T?): T? {
        val ref = doc(id)
        return withTimeoutOrNull(timeoutMs) {
            callbackFlow {
                val registration = ref.addSnapshotListener { snapshot, _ ->
                    if (snapshot == null || !snapshot.exists() || snapshot.metadata.hasPendingWrites()) return@addSnapshotListener
                    val text = snapshot.getString("env") ?: return@addSnapshotListener
                    take(snapshot.reference, text)
                    trySend(text)
                }
                awaitClose { registration.remove() }
            }.mapNotNull(accept).first()
        }
    }

    suspend fun read(id: String): String? = doc(id).get().await().takeIf { it.exists() }?.getString("env")

    suspend fun withdraw(id: String, text: String): Boolean =
        try {
            take(doc(id), text).await()
        } catch (e: FirebaseException) {
            false
        }

    private fun take(ref: DocumentReference, text: String) =
        ref.firestore.runTransaction { transaction ->
            val current = transaction.get(ref).getString("env") == text
            if (current) transaction.delete(ref)
            current
        }

    private suspend fun doc(id: String) = firestore().collection(Mailbox.COLLECTION).document(id)

    private suspend fun firestore(): FirebaseFirestore {
        db?.let { return it }
        val app = FirebaseApp.getApps(context).firstOrNull { it.name == APP_NAME }
            ?: FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                    .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                    .setApiKey(BuildConfig.FIREBASE_API_KEY)
                    .build(),
                APP_NAME,
            )
        val auth = FirebaseAuth.getInstance(app)
        if (auth.currentUser == null) auth.signInAnonymously().await()
        return FirebaseFirestore.getInstance(app, BuildConfig.FIRESTORE_DATABASE).also { db = it }
    }

    companion object {
        private const val APP_NAME = "famiro"
    }
}
