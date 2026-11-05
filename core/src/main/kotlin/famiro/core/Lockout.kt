package famiro.core

interface LockoutStore {
    var failures: Int
    var lastFailure: Long
}

class Lockout(
    private val store: LockoutStore,
    private val clock: () -> Long,
    private val freeTries: Int = 3,
    private val baseMs: Long = 30_000,
    private val maxMs: Long = 15 * 60_000,
) {
    fun remainingMs(): Long {
        val extra = store.failures - freeTries - 1
        if (extra < 0) return 0
        val now = clock()
        if (now < store.lastFailure) store.lastFailure = now
        val wait = minOf(baseMs shl minOf(extra, 30), maxMs)
        return maxOf(0, store.lastFailure + wait - now)
    }

    fun fail() {
        store.failures += 1
        store.lastFailure = clock()
    }

    fun succeed() {
        store.failures = 0
    }
}
