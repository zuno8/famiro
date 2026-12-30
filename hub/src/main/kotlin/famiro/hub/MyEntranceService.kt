package famiro.hub

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import famiro.core.DoorController
import famiro.core.DoorState
import famiro.core.Outcome
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Runs in its own process with no Google code: Android kills every process that loaded Play services
 * when Play services updates, and may never restart an accessibility service that died that way.
 */
class MyEntranceService : AccessibilityService() {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e -> Log.e(TAG, "door task failed", e) },
    )
    private var link: RelayLink? = null

    override fun onServiceConnected() {
        if (link != null) return
        val controller = DoorController(AwakeScreen(MyEntranceScreen(this), this), SystemClock::elapsedRealtime)
        link = RelayLink(this, scope, door(controller)).also { it.start() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        link?.stop()
        scope.cancel()
        super.onDestroy()
    }

    private fun door(controller: DoorController) = object : IDoor.Stub() {
        override fun run(target: String, result: IDoorResult) {
            scope.launch {
                val outcome = when (val state = DoorState.valueOf(target)) {
                    DoorState.UNKNOWN -> controller.status()
                    else -> controller.ensure(state)
                }
                answer(outcome, result)
            }
        }
    }

    private fun answer(outcome: Outcome, result: IDoorResult) {
        Log.i(TAG, "outcome ${outcome.state} ${outcome.error ?: "ok"}")
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        try {
            result.done(outcome.state.name, outcome.error)
        } catch (e: RemoteException) {
            Log.w(TAG, "relay gone before the outcome", e)
        }
    }

    companion object {
        private const val TAG = "famiro"
    }
}
