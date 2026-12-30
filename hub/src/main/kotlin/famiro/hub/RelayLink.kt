package famiro.hub

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Keeps the relay process running: binds it, and binds it again whenever it is gone. */
class RelayLink(private val context: Context, private val scope: CoroutineScope, private val door: IDoor) {
    private var connection: ServiceConnection? = null
    private var relay: IBinder? = null

    fun start() {
        scope.launch {
            while (isActive) {
                if (relay?.isBinderAlive != true) rebind()
                delay(CHECK_MS)
            }
        }
    }

    fun stop() {
        connection?.let(context::unbindService)
        connection = null
        relay = null
    }

    private fun rebind() {
        stop()
        val fresh = Connection()
        connection = fresh
        val bound = context.bindService(
            Intent(context, RelayService::class.java),
            fresh,
            Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT,
        )
        if (!bound) Log.w(TAG, "relay bind refused")
    }

    private inner class Connection : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            if (connection !== this) return
            try {
                IRelay.Stub.asInterface(service).attach(door)
                relay = service
            } catch (e: RemoteException) {
                Log.w(TAG, "relay died while attaching", e)
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            if (connection === this) relay = null
        }
    }

    companion object {
        private const val TAG = "famiro"
        private const val CHECK_MS = 15_000L
    }
}
