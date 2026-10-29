package famiro.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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
    fun increasingSequenceIsAdmitted() {
        assertTrue(guard.admit("a", Command(Op.LOCK, 1, now), now))
        assertTrue(guard.admit("a", Command(Op.LOCK, 2, now), now))
    }

    @Test
    fun repeatedSequenceIsRejected() {
        assertTrue(guard.admit("a", Command(Op.UNLOCK, 5, now), now))
        assertFalse(guard.admit("a", Command(Op.UNLOCK, 5, now), now))
        assertFalse(guard.admit("a", Command(Op.UNLOCK, 4, now), now))
    }

    @Test
    fun clientsHaveSeparateCounters() {
        assertTrue(guard.admit("a", Command(Op.LOCK, 9, now), now))
        assertTrue(guard.admit("b", Command(Op.LOCK, 1, now), now))
    }

    @Test
    fun staleOrFutureTimestampIsRejected() {
        assertFalse(guard.admit("a", Command(Op.LOCK, 1, now - 60_001), now))
        assertFalse(guard.admit("a", Command(Op.LOCK, 1, now + 60_001), now))
    }

    @Test
    fun rejectedTimestampDoesNotConsumeTheSequence() {
        assertFalse(guard.admit("a", Command(Op.LOCK, 3, now - 120_000), now))
        assertTrue(guard.admit("a", Command(Op.LOCK, 3, now), now))
    }
}
