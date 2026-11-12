package famiro.hub

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import famiro.core.Lockout
import famiro.core.PairedClient
import famiro.ui.FamiroTheme
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.GeneralSecurityException

class MainActivity : ComponentActivity() {
    private enum class Gate { NONE, LIST, ADD, CHANGE }

    private data class Env(val hasPassword: Boolean, val myEntrance: Boolean, val battery: Boolean, val noScreenLock: Boolean, val deviceCount: Int)

    private var env by mutableStateOf<Env?>(null)
    private var working by mutableStateOf(false)
    private var lockedSeconds by mutableStateOf(0)
    private var recovering by mutableStateOf(false)
    private val lockout by lazy { Lockout(store, SystemClock::elapsedRealtime) }
    private var unlocked by mutableStateOf(false)
    private var qr by mutableStateOf<Bitmap?>(null)
    private var code by mutableStateOf("")
    private var devices by mutableStateOf<List<PairedClient>>(emptyList())
    private var gate by mutableStateOf(Gate.NONE)
    private var passwordError by mutableStateOf<Int?>(null)
    private var naming by mutableStateOf<PairedClient?>(null)
    private var removing by mutableStateOf<PairedClient?>(null)
    private val store by lazy { HubStore(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { FamiroTheme { HubFrame { Content() } } }
    }

    override fun onResume() {
        super.onResume()
        refreshEnv()
    }

    override fun onStop() {
        lock()
        super.onStop()
    }

    @Composable
    private fun Content() {
        val service by MyEntranceService.running.collectAsState()
        val runtime = service?.runtime
        val online by (runtime?.online ?: OFFLINE).collectAsState()
        val pending by (runtime?.pending ?: NO_PAIRING).collectAsState()
        val door by MyEntranceService.lastDoor.collectAsState()
        val recovery by (runtime?.recovery ?: NO_RECOVERY).collectAsState()
        val env = env ?: return

        if (recovery == Recovery.Approved) {
            LaunchedEffect(recovery) {
                runtime?.endRecovery()
                recovering = false
                refreshEnv()
            }
        }

        if (!env.hasPassword) {
            FirstRun(passwordError, working, ::setPassword)
            return
        }

        if (recovering) {
            BackHandler(onBack = ::endRecovery)
            RecoverScreen(devices, recovery, onPick = { runtime?.startRecovery(it) }, onCancel = ::endRecovery)
            return
        }

        if (unlocked) BackHandler(onBack = ::lock)
        val checks = checks(env, accessibility = service != null, online = online)
        HubHome(
            checks = checks,
            door = door,
            deviceCount = env.deviceCount,
            devices = if (unlocked) {
                DevicesPanel(
                    devices = devices,
                    canAdd = checks.ready,
                    onAdd = ::startAdding,
                    onRename = { naming = it },
                    onRemove = { removing = it },
                )
            } else {
                null
            },
            onDevices = { if (unlocked) lock() else openGate(if (env.deviceCount == 0 && checks.ready) Gate.ADD else Gate.LIST) },
            onPassword = { openGate(Gate.CHANGE) },
            onAccessibility = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            onBattery = ::requestUnrestricted,
            onScreenLock = { startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) },
        )

        if (gate != Gate.NONE) {
            LaunchedEffect(gate) {
                while (true) {
                    lockedSeconds = ((lockout.remainingMs() + 999) / 1000).toInt()
                    delay(500)
                }
            }
            PasswordDialog(
                mode = when {
                    gate != Gate.CHANGE -> PasswordMode.ENTER
                    AdminSession.trusted() -> PasswordMode.CHANGE_TRUSTED
                    else -> PasswordMode.CHANGE
                },
                error = passwordError,
                lockedSeconds = lockedSeconds,
                busy = working,
                onSubmit = ::submitGate,
                onForgot = ::forgot,
                onDismiss = ::closeGate,
            )
        }
        qr?.let { QrDialog(it, code, onCancel = ::stopAdding) }
        val request = pending
        if (request != null && qr != null && runtime != null) {
            ConfirmPairing(
                suggested = request.candidate.name,
                onAdd = { name ->
                    runtime.confirm(request, name)
                    stopAdding()
                    refreshDevices()
                },
                onCancel = ::stopAdding,
            )
        }
        removing?.let { device ->
            ConfirmRemove(
                name = device.name,
                onRemove = {
                    remove(device)
                    removing = null
                },
                onCancel = { removing = null },
            )
        }
        naming?.let { device ->
            NameDialog(
                initial = device.name,
                onSave = { name ->
                    runtime?.rename(device, name)
                    naming = null
                    refreshDevices()
                },
                onDismiss = { naming = null },
            )
        }
    }

    private fun openGate(target: Gate) {
        passwordError = null
        if (target != Gate.CHANGE && AdminSession.trusted()) return enter(target)
        gate = target
    }

    private fun enter(target: Gate) {
        unlocked = true
        refreshDevices()
        if (target == Gate.ADD) startAdding()
    }

    private fun closeGate() {
        gate = Gate.NONE
        passwordError = null
    }

    private fun setPassword(first: String, second: String) {
        if (first.length < MIN_PASSWORD || first != second) {
            passwordError = R.string.password_mismatch
            return
        }
        work {
            withContext(Dispatchers.Default) { store.setAdminPassword(first) }
            AdminSession.confirm()
            passwordError = null
            refreshEnv()
        }
    }

    private fun submitGate(current: String, fresh: String, repeat: String) {
        val target = gate
        val trustedChange = target == Gate.CHANGE && AdminSession.trusted()
        if (!trustedChange && lockout.remainingMs() > 0) return
        work {
            val ok = trustedChange || withContext(Dispatchers.Default) { store.checkAdminPassword(current) }
            if (!ok) {
                lockout.fail()
                passwordError = R.string.wrong_password
                return@work
            }
            lockout.succeed()
            if (target == Gate.CHANGE) {
                if (fresh.length < MIN_PASSWORD || fresh != repeat) {
                    passwordError = R.string.password_mismatch
                    return@work
                }
                withContext(Dispatchers.Default) { store.setAdminPassword(fresh) }
                AdminSession.confirm()
                closeGate()
                return@work
            }
            AdminSession.confirm()
            closeGate()
            enter(target)
        }
    }

    private fun forgot() {
        closeGate()
        val paired = store.clients()
        if (paired.isEmpty()) {
            store.clearAdminPassword()
            refreshEnv()
            return
        }
        devices = paired
        recovering = true
    }

    private fun endRecovery() {
        MyEntranceService.current?.runtime?.endRecovery()
        recovering = false
    }

    private fun work(block: suspend () -> Unit) {
        if (working) return
        working = true
        lifecycleScope.launch {
            try {
                block()
            } catch (e: GeneralSecurityException) {
                Log.e(TAG, "password check failed", e)
                passwordError = R.string.wrong_password
            } finally {
                working = false
            }
        }
    }

    private fun checks(env: Env, accessibility: Boolean, online: Boolean) =
        Checks(env.myEntrance, accessibility, env.battery, env.noScreenLock, online)

    private fun startAdding() {
        val runtime = MyEntranceService.current?.runtime ?: return
        val env = env ?: return
        if (!checks(env, accessibility = true, online = runtime.online.value).ready) return
        val (uri, shortCode) = runtime.openPairing()
        code = shortCode
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        lifecycleScope.launch { qr = withContext(Dispatchers.Default) { qrBitmap(uri, QR_PIXELS) } }
    }

    private fun stopAdding() {
        MyEntranceService.current?.runtime?.closePairing()
        qr = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun lock() {
        stopAdding()
        closeGate()
        naming = null
        removing = null
        unlocked = false
    }

    private fun refreshDevices() {
        devices = store.clients()
        refreshEnv()
    }

    private fun refreshEnv() {
        env = Env(
            hasPassword = store.hasAdminPassword(),
            myEntrance = MyEntranceScreen.installed(this),
            battery = unrestricted(),
            noScreenLock = !(getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isKeyguardSecure,
            deviceCount = store.clients().size,
        )
    }

    private fun remove(client: PairedClient) {
        MyEntranceService.current?.runtime?.revoke(client)
        refreshDevices()
    }

    @SuppressLint("BatteryLife")
    private fun requestUnrestricted() {
        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
    }

    private fun unrestricted(): Boolean =
        (getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)

    private fun qrBitmap(text: String, size: Int): Bitmap {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to QR_MARGIN))
        val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    companion object {
        private const val TAG = "famiro"
        private const val MIN_PASSWORD = 6
        private const val QR_PIXELS = 720
        private const val QR_MARGIN = 2
        private val OFFLINE = MutableStateFlow(false)
        private val NO_PAIRING = MutableStateFlow<PendingPairing?>(null)
        private val NO_RECOVERY = MutableStateFlow<Recovery>(Recovery.Idle)
    }
}
