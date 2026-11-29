package famiro.hub

import android.util.Log
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Source
import famiro.core.Mailbox
import famiro.core.SlotCount
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Date

class Relay(private val db: FirebaseFirestore, private val homeId: String) {
    private val counts = mutableMapOf<String, SlotCount?>()
    private val writing = Mutex()

    fun onCommand(clientId: String, handle: (String) -> Unit): ListenerRegistration =
        listen(Mailbox.command(homeId, clientId), handle)

    fun onPairing(handle: (String) -> Unit): ListenerRegistration =
        listen(Mailbox.pairing(homeId), handle)

    suspend fun reply(clientId: String, envelope: String) {
        writing.withLock {
            val ref = doc(Mailbox.reply(homeId, clientId))
            val known = if (counts.containsKey(ref.id)) counts[ref.id] else stored(ref)
            try {
                write(ref, envelope, known)
            } catch (e: FirebaseFirestoreException) {
                if (e.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
                write(ref, envelope, stored(ref))
            }
        }
    }

    suspend fun offer(id: String, sealed: String) {
        doc(id).set(mapOf("env" to sealed, "expireAt" to Timestamp(Date(System.currentTimeMillis() + Mailbox.TTL_MS)))).await()
    }

    suspend fun withdraw(id: String) {
        doc(id).delete().await()
    }

    suspend fun clear(clientId: String) {
        writing.withLock {
            doc(Mailbox.command(homeId, clientId)).delete().await()
            doc(Mailbox.reply(homeId, clientId)).delete().await()
            counts.remove(Mailbox.reply(homeId, clientId))
        }
    }

    suspend fun stat(home: String, platform: String) {
        db.collection(Mailbox.STATS).document().set(mapOf("home" to home, "platform" to platform, "day" to today())).await()
    }

    private suspend fun write(ref: DocumentReference, envelope: String, last: SlotCount?) {
        val next = SlotCount.next(last, today())
        if (next == null) {
            Log.w(TAG, "daily write limit reached for ${ref.id}")
            return
        }
        ref.set(next.fields(envelope)).await()
        counts[ref.id] = next
    }

    private suspend fun stored(ref: DocumentReference): SlotCount? {
        val snapshot = ref.get(Source.SERVER).await()
        return SlotCount.of(snapshot.getString("day"), snapshot.getLong("n")).also { counts[ref.id] = it }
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
