package famiro.hub

import android.accessibilityservice.AccessibilityService
import android.content.Intent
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MyEntranceService : AccessibilityService() {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e -> Log.e(TAG, "hub task failed", e) },
    )
    private var door: DoorController? = null

    val runtime: HubRuntime? get() = runtimes.value

    override fun onServiceConnected() {
        if (door != null) return
        val controller = DoorController(AwakeScreen(MyEntranceScreen(this), this), SystemClock::elapsedRealtime)
        door = controller
        running.value = this
        scope.launch {
            Account.of(applicationContext).state.map { it.uid }.distinctUntilChanged().collect { uid ->
                runtimes.value?.stop()
                runtimes.value = uid?.let { HubRuntime(applicationContext, controller, scope, ::record, it).apply { start() } }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        running.value = null
        runtimes.value?.stop()
        runtimes.value = null
        scope.cancel()
        super.onDestroy()
    }

    private fun record(outcome: Outcome) {
        Log.i(TAG, "outcome ${outcome.state} ${outcome.error ?: "ok"}")
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        lastDoor.value = DoorView(
            state = outcome.state,
            error = outcome.error,
            checkedAt = if (outcome.state == DoorState.UNKNOWN) null else System.currentTimeMillis(),
        )
    }

    companion object {
        val lastDoor = MutableStateFlow(DoorView())

        private const val TAG = "famiro"

        val running = MutableStateFlow<MyEntranceService?>(null)

        val runtimes = MutableStateFlow<HubRuntime?>(null)

        val current: MyEntranceService? get() = running.value
    }
}
