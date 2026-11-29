package famiro.core

import kotlin.test.Test
import kotlin.test.assertEquals

class MemorySeqStore : SeqStore {
    private val seqs = mutableMapOf<String, Long>()
    override fun last(clientId: String): Long? = seqs[clientId]
    override fun save(clientId: String, seq: Long) {
        seqs[clientId] = seq
    }
}

class ReplayGuardTest {
    private val guard = ReplayGuard(MemorySeqStore())
    private val now = 1_763_870_000_000L

    @Test
    fun increasingSequenceIsFresh() {
        assertEquals(Admission.FRESH, guard.admit("a", Command(Op.LOCK, 1, now), now))
        assertEquals(Admission.FRESH, guard.admit("a", Command(Op.LOCK, 2, now), now))
    }

    @Test
    fun repeatedSequenceIsReplayed() {
        guard.admit("a", Command(Op.UNLOCK, 5, now), now)
        assertEquals(Admission.REPLAYED, guard.admit("a", Command(Op.UNLOCK, 5, now), now))
        assertEquals(Admission.REPLAYED, guard.admit("a", Command(Op.UNLOCK, 4, now), now))
    }

    @Test
    fun clientsHaveSeparateCounters() {
        assertEquals(Admission.FRESH, guard.admit("a", Command(Op.LOCK, 9, now), now))
        assertEquals(Admission.FRESH, guard.admit("b", Command(Op.LOCK, 1, now), now))
    }

    @Test
    fun stampsWithinFiveSecondsAreFresh() {
        assertEquals(Admission.FRESH, guard.admit("a", Command(Op.LOCK, 1, now - 5_000), now))
        assertEquals(Admission.FRESH, guard.admit("a", Command(Op.LOCK, 2, now + 5_000), now))
    }

    @Test
    fun olderOrFutureStampIsStale() {
        assertEquals(Admission.STALE, guard.admit("a", Command(Op.LOCK, 1, now - 5_001), now))
        assertEquals(Admission.STALE, guard.admit("a", Command(Op.LOCK, 2, now + 5_001), now))
    }

    @Test
    fun staleCommandIsAnsweredOnce() {
        val old = Command(Op.UNLOCK, 3, now - 120_000)
        assertEquals(Admission.STALE, guard.admit("a", old, now))
        assertEquals(Admission.REPLAYED, guard.admit("a", old, now))
        assertEquals(Admission.FRESH, guard.admit("a", Command(Op.UNLOCK, 4, now), now))
    }
}
