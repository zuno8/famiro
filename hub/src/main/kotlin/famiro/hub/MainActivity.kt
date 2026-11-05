package famiro.hub

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import famiro.core.PairedClient
import famiro.ui.FamiroTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private enum class Gate { NONE, LIST, ADD, CHANGE }

    private var resumes by mutableIntStateOf(0)
    private var unlocked by mutableStateOf(false)
    private var qr by mutableStateOf<Bitmap?>(null)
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
        resumes++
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
        resumes.let {}

        if (!store.hasAdminPassword()) {
            FirstRun(passwordError) { first, second -> setPassword(first, second) }
            return
        }

        if (unlocked) {
            BackHandler(onBack = ::lock)
            HubDevices(
                devices = devices,
                canAdd = online,
                onAdd = ::startAdding,
                onRename = { naming = it },
                onRemove = { removing = it },
                onBack = ::lock,
            )
        } else {
            val count = store.clients().size
            HubHome(
                checks = Checks(
                    myEntrance = MyEntranceScreen.installed(this),
                    accessibility = service != null,
                    battery = unrestricted(),
                    relay = online,
                ),
                door = door,
                deviceCount = count,
                onDevices = { openGate(if (count == 0) Gate.ADD else Gate.LIST) },
                onPassword = { openGate(Gate.CHANGE) },
                onAccessibility = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                onBattery = ::requestUnrestricted,
            )
        }

        if (gate != Gate.NONE) {
            PasswordDialog(
                mode = when {
                    gate != Gate.CHANGE -> PasswordMode.ENTER
                    AdminSession.trusted() -> PasswordMode.CHANGE_TRUSTED
                    else -> PasswordMode.CHANGE
                },
                error = passwordError,
                onSubmit = ::submitGate,
                onDismiss = ::closeGate,
            )
        }
        qr?.let { QrDialog(it, onCancel = ::stopAdding) }
        val request = pending
        if (request != null && qr != null && runtime != null) {
            ConfirmPairing(
                suggested = request.request.name,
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

    private fun setPassword(first: String, second: String): Boolean {
        if (first.length < MIN_PASSWORD || first != second) {
            passwordError = R.string.password_mismatch
            return false
        }
        store.setAdminPassword(first)
        AdminSession.confirm()
        passwordError = null
        resumes++
        return true
    }

    private fun submitGate(current: String, fresh: String, repeat: String) {
        val target = gate
        val trustedChange = target == Gate.CHANGE && AdminSession.trusted()
        if (!trustedChange && !store.checkAdminPassword(current)) {
            passwordError = R.string.wrong_password
            return
        }
        if (target == Gate.CHANGE) {
            if (setPassword(fresh, repeat)) closeGate()
            return
        }
        AdminSession.confirm()
        closeGate()
        enter(target)
    }

    private fun startAdding() {
        val runtime = MyEntranceService.current?.runtime ?: return
        qr = qrBitmap(runtime.openPairing(), QR_PIXELS)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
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
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    companion object {
        private const val MIN_PASSWORD = 6
        private const val QR_PIXELS = 720
        private val OFFLINE = MutableStateFlow(false)
        private val NO_PAIRING = MutableStateFlow<PendingPairing?>(null)
    }
}
