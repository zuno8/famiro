package famiro.core

import kotlin.math.abs

interface SeqStore {
    fun last(clientId: String): Long?
    fun save(clientId: String, seq: Long)
}

class ReplayGuard(private val store: SeqStore, private val maxSkewMs: Long = 60_000) {
    fun admit(clientId: String, command: Command, nowMs: Long): Boolean {
        if (abs(nowMs - command.ts) > maxSkewMs) return false
        val last = store.last(clientId)
        if (last != null && command.seq <= last) return false
        store.save(clientId, command.seq)
        return true
    }
}
