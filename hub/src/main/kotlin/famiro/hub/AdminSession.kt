package famiro.hub

import android.os.SystemClock

object AdminSession {
    private const val GRACE_MS = 5 * 60_000L
    private var confirmedAt: Long? = null

    fun confirm() {
        confirmedAt = SystemClock.elapsedRealtime()
    }

    fun clear() {
        confirmedAt = null
    }

    fun trusted(): Boolean {
        val at = confirmedAt ?: return false
        return SystemClock.elapsedRealtime() - at < GRACE_MS
    }
}
