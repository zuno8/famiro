package famiro.core

import kotlin.math.abs

interface SeqStore {
    fun last(clientId: String): Long?
    fun save(clientId: String, seq: Long)
}

enum class Admission { FRESH, STALE, REPLAYED }

class ReplayGuard(private val store: SeqStore, private val windowMs: Long = WINDOW_MS) {
    fun admit(clientId: String, command: Command, nowMs: Long): Admission {
        val last = store.last(clientId)
        if (last != null && command.seq <= last) return Admission.REPLAYED
        store.save(clientId, command.seq)
        if (abs(nowMs - command.ts) > windowMs) return Admission.STALE
        return Admission.FRESH
    }

    companion object {
        const val WINDOW_MS = 5_000L
    }
}
