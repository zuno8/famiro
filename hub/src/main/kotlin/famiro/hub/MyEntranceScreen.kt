package famiro.hub

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import famiro.core.LockScreen
import famiro.core.ScreenState
import kotlinx.coroutines.delay

class MyEntranceScreen(private val service: AccessibilityService) : LockScreen {

    override suspend fun open(): Boolean {
        launch(Intent.FLAG_ACTIVITY_NEW_TASK)
        repeat(BACK_OUT_TRIES) {
            delay(1_500)
            if (lockViewUp()) return true
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        }
        launch(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        repeat(RELAUNCH_TRIES) {
            delay(1_000)
            if (lockViewUp()) return true
        }
        return false
    }

    override suspend fun read(): ScreenState {
        val text = find(ID_STATUS)?.text?.toString() ?: return ScreenState.NOT_VISIBLE
        val texts = statusTexts() ?: return ScreenState.NOT_SYNCED
        return when (text) {
            texts.locked -> ScreenState.LOCKED
            texts.unlocked -> ScreenState.UNLOCKED
            else -> ScreenState.NOT_SYNCED
        }
    }

    override suspend fun tapToggle(): Boolean {
        val button = find(ID_BUTTON)
        val tapped = button?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
        if (!tapped) Log.w(TAG, "tap failed: found=${button != null} enabled=${button?.isEnabled} clickable=${button?.isClickable}")
        return tapped
    }

    override suspend fun dismiss() {
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        delay(1_000)
    }

    private fun launch(flags: Int) {
        val intent = Intent().setClassName(PACKAGE, LAUNCH_ACTIVITY).addFlags(flags)
        service.startActivity(intent)
    }

    private fun lockViewUp(): Boolean = find(ID_STATUS) != null && find(ID_BUTTON) != null

    private fun find(id: String): AccessibilityNodeInfo? =
        service.rootInActiveWindow?.findAccessibilityNodeInfosByViewId("$PACKAGE:id/$id")?.firstOrNull()

    private fun statusTexts(): StatusTexts? {
        val resources = try {
            service.packageManager.getResourcesForApplication(PACKAGE)
        } catch (e: PackageManager.NameNotFoundException) {
            return null
        }
        fun text(name: String): String? =
            resources.getIdentifier(name, "string", PACKAGE).takeIf { it != 0 }?.let(resources::getString)
        val locked = text("top_screen_message_top_closed") ?: return null
        val unlocked = text("top_screen_message_top_opned") ?: return null
        return StatusTexts(locked, unlocked)
    }

    private data class StatusTexts(val locked: String, val unlocked: String)

    companion object {
        const val PACKAGE = "jp.lixil.myentrance"
        private const val TAG = "famiro"
        private const val LAUNCH_ACTIVITY = "$PACKAGE.controller.activity.WelcomeActivity"
        private const val ID_STATUS = "lockStatusText"
        private const val ID_BUTTON = "lockChangeBtn"
        private const val BACK_OUT_TRIES = 8
        private const val RELAUNCH_TRIES = 20

        fun installed(context: Context): Boolean = try {
            context.packageManager.getPackageInfo(PACKAGE, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }
}
