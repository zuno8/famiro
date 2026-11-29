package famiro.core

class Backoff(
    private val clock: () -> Long,
    private val firstMs: Long = FIRST_MS,
    private val maxMs: Long = MAX_MS,
) {
    private var waitMs = 0L
    private var untilMs = 0L

    fun fail() {
        waitMs = if (waitMs == 0L) firstMs else minOf(waitMs * 2, maxMs)
        untilMs = clock() + waitMs
    }

    fun reset() {
        waitMs = 0
        untilMs = 0
    }

    fun remainingMs(): Long = maxOf(0, untilMs - clock())

    fun remainingSeconds(): Int? = remainingMs().takeIf { it > 0 }?.let { ((it + 999) / 1000).toInt() }

    companion object {
        const val FIRST_MS = 30_000L
        const val MAX_MS = 5 * 60_000L
    }
}
