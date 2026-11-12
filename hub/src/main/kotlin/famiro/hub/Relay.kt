package famiro.hub

import android.util.Log
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import famiro.core.Mailbox
import kotlinx.coroutines.tasks.await
import java.util.Date

class Relay(private val db: FirebaseFirestore, private val homeId: String) {

    fun onCommand(clientId: String, handle: (String) -> Unit): ListenerRegistration =
        listen(Mailbox.command(homeId, clientId), handle)

    fun onPairing(handle: (String) -> Unit): ListenerRegistration =
        listen(Mailbox.pairing(homeId), handle)

    suspend fun reply(clientId: String, envelope: String) {
        doc(Mailbox.reply(homeId, clientId))
            .set(mapOf("env" to envelope, "expireAt" to Timestamp(Date(System.currentTimeMillis() + Mailbox.TTL_MS))))
            .await()
    }

    suspend fun offer(id: String, sealed: String) {
        doc(id).set(mapOf("env" to sealed, "expireAt" to Timestamp(Date(System.currentTimeMillis() + Mailbox.TTL_MS)))).await()
    }

    suspend fun withdraw(id: String) {
        doc(id).delete().await()
    }

    suspend fun request(clientId: String, envelope: String) {
        doc(Mailbox.request(homeId, clientId))
            .set(mapOf("env" to envelope, "expireAt" to Timestamp(Date(System.currentTimeMillis() + Mailbox.TTL_MS))))
            .await()
    }

    suspend fun clearRequest(clientId: String) {
        doc(Mailbox.request(homeId, clientId)).delete().await()
    }

    suspend fun clear(clientId: String) {
        doc(Mailbox.command(homeId, clientId)).delete().await()
        doc(Mailbox.reply(homeId, clientId)).delete().await()
    }

    suspend fun stat(home: String, platform: String) {
        val day = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString()
        db.collection(Mailbox.STATS).document().set(mapOf("home" to home, "platform" to platform, "day" to day)).await()
    }

    private fun listen(id: String, handle: (String) -> Unit): ListenerRegistration =
        doc(id).addSnapshotListener { snapshot, error ->
            if (error != null) {
                Log.w(TAG, "listen $id failed", error)
                return@addSnapshotListener
            }
            if (snapshot == null || !snapshot.exists() || snapshot.metadata.hasPendingWrites()) return@addSnapshotListener
            val envelope = snapshot.getString("env") ?: return@addSnapshotListener
            snapshot.reference.delete()
            handle(envelope)
        }

    private fun doc(id: String) = db.collection(Mailbox.COLLECTION).document(id)

    companion object {
        private const val TAG = "famiro"
    }
}
