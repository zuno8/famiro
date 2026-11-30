package famiro.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class SlotRefused(cause: Throwable? = null) : Exception("slot write refused", cause)

interface SlotStore {
    suspend fun count(id: String): SlotCount?
    suspend fun write(id: String, fields: Map<String, Any>)
}

class SlotWriter(private val store: SlotStore, private val today: () -> String) {
    private val counts = mutableMapOf<String, SlotCount?>()
    private val writing = Mutex()

    suspend fun write(id: String, env: String): Boolean = writing.withLock {
        val known = if (counts.containsKey(id)) counts[id] else store.count(id)
        try {
            put(id, env, known)
        } catch (e: SlotRefused) {
            put(id, env, store.count(id))
        }
    }

    suspend fun forget(id: String) {
        writing.withLock { counts.remove(id) }
    }

    private suspend fun put(id: String, env: String, last: SlotCount?): Boolean {
        val next = SlotCount.next(last, today()) ?: return false
        store.write(id, next.fields(env))
        counts[id] = next
        return true
    }
}
