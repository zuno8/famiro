package famiro.hub

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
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

class RelayService : Service() {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e -> Log.e(TAG, "hub task failed", e) },
    )

    private val binder = object : IRelay.Stub() {
        override fun attach(door: IDoor) {
            try {
                door.asBinder().linkToDeath({ doors.compareAndSet(door, null) }, 0)
                doors.value = door
            } catch (e: RemoteException) {
                Log.w(TAG, "door died while attaching", e)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val door = RemoteDoor { doors.value }
        scope.launch {
            Account.of(applicationContext).state.map { it.uid }.distinctUntilChanged().collect { uid ->
                runtimes.value?.stop()
                runtimes.value = uid?.let { HubRuntime(applicationContext, door, scope, ::record, it).apply { start() } }
            }
        }
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onDestroy() {
        doors.value = null
        runtimes.value?.stop()
        runtimes.value = null
        scope.cancel()
        super.onDestroy()
    }

    private fun record(outcome: Outcome) {
        lastDoor.value = DoorView(
            state = outcome.state,
            error = outcome.error,
            checkedAt = if (outcome.state == DoorState.UNKNOWN) null else System.currentTimeMillis(),
        )
    }

    companion object {
        private const val TAG = "famiro"

        val lastDoor = MutableStateFlow(DoorView())

        val doors = MutableStateFlow<IDoor?>(null)

        val runtimes = MutableStateFlow<HubRuntime?>(null)
    }
}
