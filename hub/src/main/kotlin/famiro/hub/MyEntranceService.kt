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

class MyEntranceService : AccessibilityService() {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e -> Log.e(TAG, "hub task failed", e) },
    )
    private lateinit var door: DoorController
    lateinit var runtime: HubRuntime
        private set

    override fun onServiceConnected() {
        if (::runtime.isInitialized) return
        door = DoorController(AwakeScreen(MyEntranceScreen(this), this), SystemClock::elapsedRealtime)
        runtime = HubRuntime(applicationContext, door, scope, ::record)
        runtime.start()
        running.value = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        running.value = null
        if (::runtime.isInitialized) runtime.stop()
        scope.cancel()
        super.onDestroy()
    }

    private fun record(outcome: Outcome) {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        lastDoor.value = DoorView(
            state = if (outcome.state == DoorState.UNKNOWN) lastDoor.value.state else outcome.state,
            error = outcome.error,
            checkedAt = if (outcome.error == null) System.currentTimeMillis() else lastDoor.value.checkedAt,
        )
    }

    companion object {
        val lastDoor = MutableStateFlow(DoorView())

        private const val TAG = "famiro"

        val running = MutableStateFlow<MyEntranceService?>(null)

        val current: MyEntranceService? get() = running.value
    }
}
