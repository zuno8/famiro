package famiro.hub

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import famiro.core.DoorController
import famiro.core.Outcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MyEntranceService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var door: DoorController

    override fun onServiceConnected() {
        door = DoorController(MyEntranceScreen(this), SystemClock::elapsedRealtime)
        current = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        current = null
        scope.cancel()
        super.onDestroy()
    }

    fun checkStatus(onDone: (Outcome) -> Unit) {
        scope.launch {
            val outcome = awake { door.status() }
            Log.i(TAG, "status: $outcome")
            onDone(outcome)
        }
    }

    private suspend fun <T> awake(block: suspend () -> T): T {
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        @Suppress("DEPRECATION")
        val lock = power.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "famiro:door",
        )
        lock.acquire(WAKE_LIMIT_MS)
        try {
            return block()
        } finally {
            if (lock.isHeld) lock.release()
        }
    }

    companion object {
        private const val TAG = "famiro"
        private const val WAKE_LIMIT_MS = 3 * 60_000L

        var current: MyEntranceService? = null
            private set
    }
}
