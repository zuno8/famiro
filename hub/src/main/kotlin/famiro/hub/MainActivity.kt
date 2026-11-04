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
    private var resumes by mutableIntStateOf(0)
    private var checking by mutableStateOf(false)
    private var admin by mutableStateOf(false)
    private var qr by mutableStateOf<Bitmap?>(null)
    private var phones by mutableStateOf<List<PairedClient>>(emptyList())
    private var password by mutableStateOf(PasswordMode.NONE)
    private var passwordError by mutableStateOf<Int?>(null)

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
        closeAdmin()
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
        val checks = Checks(
            myEntrance = MyEntranceScreen.installed(this),
            accessibility = service != null,
            battery = unrestricted(),
            relay = online,
        )
        if (admin) {
            HubPhones(qr, phones, onRemove = ::remove, onDone = ::closeAdmin)
        } else {
            HubHome(
                checks = checks,
                door = door,
                checking = checking,
                onCheck = ::checkDoor,
                onAccessibility = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                onBattery = ::requestUnrestricted,
                onPhones = ::askPassword,
            )
        }
        if (password != PasswordMode.NONE) {
            PasswordDialog(password, passwordError, onSubmit = ::submitPassword, onDismiss = ::dismissPassword)
        }
        val request = pending
        if (request != null && admin && runtime != null) {
            ConfirmPairing(
                name = request.request.name,
                onAdd = {
                    runtime.confirm(request)
                    closeAdmin()
                },
                onCancel = ::closeAdmin,
            )
        }
    }

    private fun checkDoor() {
        val service = MyEntranceService.current ?: return
        checking = true
        service.checkStatus { checking = false }
    }

    private fun askPassword() {
        val runtime = MyEntranceService.current?.runtime ?: return
        passwordError = null
        password = if (runtime.store.hasAdminPassword()) PasswordMode.ENTER else PasswordMode.CREATE
    }

    private fun submitPassword(first: String, second: String) {
        val store = MyEntranceService.current?.runtime?.store ?: return dismissPassword()
        if (password == PasswordMode.CREATE) {
            if (first.length < MIN_PASSWORD || first != second) {
                passwordError = R.string.password_mismatch
                return
            }
            store.setAdminPassword(first)
        } else if (!store.checkAdminPassword(first)) {
            passwordError = R.string.wrong_password
            return
        }
        dismissPassword()
        openAdmin()
    }

    private fun dismissPassword() {
        password = PasswordMode.NONE
        passwordError = null
    }

    private fun openAdmin() {
        val runtime = MyEntranceService.current?.runtime ?: return
        qr = qrBitmap(runtime.openPairing(), QR_PIXELS)
        phones = runtime.store.clients()
        admin = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun closeAdmin() {
        MyEntranceService.current?.runtime?.closePairing()
        admin = false
        qr = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun remove(client: PairedClient) {
        val runtime = MyEntranceService.current?.runtime ?: return
        runtime.revoke(client)
        phones = runtime.store.clients()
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
