package famiro.hub

import android.util.Log
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.tasks.await
import java.util.Date

class Relay(private val db: FirebaseFirestore, private val hubUid: String, private val homeId: String) {

    suspend fun publishHome(hubKey: String, members: List<String>) {
        db.collection(HOMES).document(homeId)
            .set(mapOf("hubUid" to hubUid, "hubKey" to hubKey, "members" to members))
            .await()
    }

    fun onCommands(handle: (DocumentSnapshot) -> Unit): ListenerRegistration = listen(COMMANDS, handle)

    fun onPairings(handle: (DocumentSnapshot) -> Unit): ListenerRegistration = listen(PAIRINGS, handle)

    suspend fun reply(uid: String, envelope: String) {
        db.collection(REPLIES).add(
            mapOf("home" to homeId, "uid" to uid, "env" to envelope, "expireAt" to expiry()),
        ).await()
    }

    suspend fun delete(ref: DocumentReference) {
        ref.delete().await()
    }

    private fun listen(collection: String, handle: (DocumentSnapshot) -> Unit): ListenerRegistration =
        db.collection(collection).whereEqualTo("hubUid", hubUid).addSnapshotListener { snapshot, error ->
            if (error != null) {
                Log.w(TAG, "listen $collection failed", error)
                return@addSnapshotListener
            }
            snapshot?.documentChanges
                ?.filter { it.type == DocumentChange.Type.ADDED }
                ?.forEach { handle(it.document) }
        }

    private fun expiry() = Timestamp(Date(System.currentTimeMillis() + EXPIRY_MS))

    companion object {
        const val DATABASE = "famiro"
        private const val TAG = "famiro"
        private const val HOMES = "homes"
        private const val COMMANDS = "commands"
        private const val PAIRINGS = "pairings"
        private const val REPLIES = "replies"
        private const val EXPIRY_MS = 24 * 3600_000L
    }
}
