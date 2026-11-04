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
    private enum class Gate { NONE, UNLOCK_LIST, UNLOCK_ADD, CHANGE }

    private var resumes by mutableIntStateOf(0)
    private var unlocked by mutableStateOf(false)
    private var qr by mutableStateOf<Bitmap?>(null)
    private var phones by mutableStateOf<List<PairedClient>>(emptyList())
    private var gate by mutableStateOf(Gate.NONE)
    private var passwordError by mutableStateOf<Int?>(null)
    private var naming by mutableStateOf<PairedClient?>(null)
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
            HubPhones(
                phones = phones,
                qr = qr,
                onAdd = ::startAdding,
                onRename = { naming = it },
                onRemove = ::remove,
                onPassword = { openGate(Gate.CHANGE) },
                onDone = ::stopAdding,
            )
        } else {
            HubHome(
                checks = Checks(
                    myEntrance = MyEntranceScreen.installed(this),
                    accessibility = service != null,
                    battery = unrestricted(),
                    relay = online,
                ),
                door = door,
                phoneCount = store.clients().size,
                onPhones = { openGate(Gate.UNLOCK_LIST) },
                onAdd = { openGate(Gate.UNLOCK_ADD) },
                onAccessibility = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                onBattery = ::requestUnrestricted,
            )
        }

        if (gate != Gate.NONE) {
            PasswordDialog(gate == Gate.CHANGE, passwordError, onSubmit = ::submitGate, onDismiss = ::closeGate)
        }
        val request = pending
        if (request != null && qr != null && runtime != null) {
            ConfirmPairing(
                name = request.request.name,
                onAdd = {
                    val added = runtime.confirm(request)
                    stopAdding()
                    refreshPhones()
                    naming = added
                },
                onCancel = ::stopAdding,
            )
        }
        naming?.let { phone ->
            NameDialog(
                initial = phone.name,
                onSave = { name ->
                    runtime?.rename(phone, name)
                    naming = null
                    refreshPhones()
                },
                onDismiss = { naming = null },
            )
        }
    }

    private fun openGate(target: Gate) {
        passwordError = null
        gate = target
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
        passwordError = null
        resumes++
        return true
    }

    private fun submitGate(first: String, second: String) {
        if (gate == Gate.CHANGE) {
            if (setPassword(first, second)) closeGate()
            return
        }
        if (!store.checkAdminPassword(first)) {
            passwordError = R.string.wrong_password
            return
        }
        val adding = gate == Gate.UNLOCK_ADD
        closeGate()
        unlocked = true
        refreshPhones()
        if (adding) startAdding()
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
        unlocked = false
    }

    private fun refreshPhones() {
        phones = store.clients()
    }

    private fun remove(client: PairedClient) {
        MyEntranceService.current?.runtime?.revoke(client)
        refreshPhones()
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
