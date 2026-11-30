package famiro.hub

import android.util.Log
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Source
import famiro.core.Mailbox
import famiro.core.SlotCount
import famiro.core.SlotRefused
import famiro.core.SlotStore
import famiro.core.SlotWriter
import kotlinx.coroutines.tasks.await
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Date

class Relay(private val db: FirebaseFirestore, private val homeId: String) : SlotStore {
    private val slots = SlotWriter(this) { today() }

    fun onCommand(clientId: String, handle: (String) -> Unit): ListenerRegistration =
        listen(Mailbox.command(homeId, clientId), handle)

    fun onPairing(handle: (String) -> Unit): ListenerRegistration =
        listen(Mailbox.pairing(homeId), handle)

    suspend fun reply(clientId: String, envelope: String) {
        val id = Mailbox.reply(homeId, clientId)
        if (!slots.write(id, envelope)) Log.w(TAG, "daily write limit reached for $id")
    }

    suspend fun offer(id: String, sealed: String) {
        doc(id).set(mapOf("env" to sealed, "expireAt" to Timestamp(Date(System.currentTimeMillis() + Mailbox.TTL_MS)))).await()
    }

    suspend fun withdraw(id: String) {
        doc(id).delete().await()
    }

    suspend fun clear(clientId: String) {
        doc(Mailbox.command(homeId, clientId)).delete().await()
        doc(Mailbox.reply(homeId, clientId)).delete().await()
        slots.forget(Mailbox.reply(homeId, clientId))
    }

    suspend fun stat(home: String, platform: String) {
        db.collection(Mailbox.STATS).document().set(mapOf("home" to home, "platform" to platform, "day" to today())).await()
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

    private fun today(): String = LocalDate.now(ZoneOffset.UTC).toString()

    private fun listen(id: String, handle: (String) -> Unit): ListenerRegistration =
        doc(id).addSnapshotListener { snapshot, error ->
            if (error != null) {
                Log.w(TAG, "listen $id failed", error)
                return@addSnapshotListener
            }
            if (snapshot == null || !snapshot.exists() || snapshot.metadata.hasPendingWrites()) return@addSnapshotListener
            handle(snapshot.getString("env") ?: return@addSnapshotListener)
        }

    private fun doc(id: String) = db.collection(Mailbox.COLLECTION).document(id)

    companion object {
        private const val TAG = "famiro"
    }
}
