package famiro.hub

import android.content.Context
import android.os.PowerManager
import famiro.core.LockScreen
import famiro.core.ScreenState

class AwakeScreen(private val screen: LockScreen, context: Context) : LockScreen {
    private val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager

    @Suppress("DEPRECATION")
    private val wake = power.newWakeLock(
        PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
        "famiro:door",
    ).apply { setReferenceCounted(false) }

    override suspend fun open(): Boolean {
        wake.acquire(WAKE_LIMIT_MS)
        return screen.open()
    }

    override suspend fun read(): ScreenState = screen.read()

    override suspend fun tapToggle(): Boolean = screen.tapToggle()

    override suspend fun dismiss() = screen.dismiss()

    companion object {
        private const val WAKE_LIMIT_MS = 2 * 60_000L
    }
}
