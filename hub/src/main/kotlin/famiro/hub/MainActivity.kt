package famiro.hub

import android.annotation.SuppressLint
import android.app.KeyguardManager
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import famiro.core.B64
import famiro.core.FamiroApi
import famiro.core.License
import famiro.core.Licensing
import famiro.core.PairedClient
import famiro.ui.FamiroTheme
import famiro.ui.TurnstileDialog
import famiro.ui.turnstilePage
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.key
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private enum class Gate { NONE, LIST, ADD, CHANGE, ACCOUNT }

    private enum class Page { HOME, ACCOUNT }

    private data class Env(val myEntrance: Boolean, val battery: Boolean, val noScreenLock: Boolean, val deviceCount: Int)

    private var env by mutableStateOf<Env?>(null)
    private var working by mutableStateOf(false)
    private var unlocked by mutableStateOf(false)
    private var qr by mutableStateOf<Bitmap?>(null)
    private var code by mutableStateOf("")
    private var devices by mutableStateOf<List<PairedClient>>(emptyList())
    private var gate by mutableStateOf(Gate.NONE)
    private var passwordError by mutableStateOf<Int?>(null)
    private var naming by mutableStateOf<PairedClient?>(null)
    private var removing by mutableStateOf<PairedClient?>(null)
    private var page by mutableStateOf(Page.HOME)
    private var accountError by mutableStateOf<Int?>(null)
    private var confirmNote by mutableStateOf<Int?>(null)
    private var resetNote by mutableStateOf<Int?>(null)
    private var registrationClosed by mutableStateOf(false)
    private var registrationAttempt by mutableStateOf(0)
    private val account by lazy { Account.of(applicationContext) }
    private var standalone: Activator? = null
    private var standaloneFor: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { FamiroTheme { HubFrame { Content() } } }
    }

    override fun onResume() {
        super.onResume()
        registrationClosed = false
        refreshEnv()
        if (account.signedIn && !account.state.value.verified) lifecycleScope.launch { runCatching { account.reload() } }
        val activator = activator() ?: return
        if (account.state.value.verified && activator.pendingCheckout) lifecycleScope.launch { activator.sync(move = false) }
    }

    override fun onStop() {
        lock()
        super.onStop()
    }

    @Composable
    private fun Content() {
        val service by MyEntranceService.running.collectAsState()
        val runtime by MyEntranceService.runtimes.collectAsState()
        val online by (runtime?.online ?: OFFLINE).collectAsState()
        val pending by (runtime?.pending ?: NO_PAIRING).collectAsState()
        val door by MyEntranceService.lastDoor.collectAsState()
        val signedIn by account.state.collectAsState()
        val activation by remember(signedIn.uid, runtime) { activator()?.state ?: NO_ACTIVATION }.collectAsState()
        val update by (runtime?.updates?.available ?: NO_UPDATE).collectAsState()
        val env = env ?: return

        if (signedIn.email == null) {
            FirstRun(
                busy = working,
                error = accountError,
                onCreate = { email, password -> accountAction { account.create(email, password).also {
                            AdminSession.confirm()
                            confirmNote = null
                        } } },
                onSignIn = { email, password ->
                    accountAction {
                        account.signIn(email, password)
                        AdminSession.confirm()
                        activator()?.sync(move = true)
                    }
                },
                resetNote = resetNote,
                onForgot = { email -> noteAction({ resetNote = it }) { account.resetPassword(email).let { R.string.reset_sent } } },
                onResetClosed = { resetNote = null },
                onSwitch = { accountError = null },
            )
            return
        }

        if (!signedIn.verified) {
            ConfirmEmail(
                email = signedIn.email.orEmpty(),
                busy = working,
                note = confirmNote,
                onContinue = {
                    confirmAction {
                        account.reload()
                        if (account.state.value.verified) {
                            activator()?.sync(move = true)
                            null
                        } else {
                            R.string.not_confirmed
                        }
                    }
                },
                onResend = { confirmAction { account.resendVerification().let { R.string.confirm_sent } } },
                onSignOut = { confirmAction { account.signOut().let { null } } },
            )
            return
        }

        val checks = checks(env, accessibility = service != null, online = online)
        when {
            page == Page.ACCOUNT -> {
                BackHandler { page = Page.HOME }
                AccountScreen(
                    signedIn,
                    activation,
                    ready = checks.ready,
                    busy = working,
                    error = accountError ?: activationError(activation.error),
                    actions = accountActions(),
                )
            }
            else -> Home(checks, door, env, signedIn.email.orEmpty(), activation, update?.version, runtime)
        }
        Dialogs(runtime, pending)
        runtime?.let { Registration(it) }
    }

    @Composable
    private fun Registration(runtime: HubRuntime) {
        val registered by runtime.registered.collectAsState()
        if (registered || registrationClosed) return
        key(registrationAttempt) {
            TurnstileDialog(
                pageUrl = turnstilePage(BuildConfig.LICENSE_SERVER, BuildConfig.TURNSTILE_SITE_KEY),
                onToken = { token ->
                    lifecycleScope.launch { if (!runtime.register(token)) registrationAttempt++ }
                },
                onDismiss = { registrationClosed = true },
                buttons = { TextButton(onClick = { registrationClosed = true }) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }

    @Composable
    private fun Home(checks: Checks, door: DoorView, env: Env, email: String, activation: Activation, update: String?, runtime: HubRuntime?) {
        if (unlocked) BackHandler(onBack = ::lock)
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
            email = email,
            onAccount = { openGate(Gate.ACCOUNT) },
            onAccessibility = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            onBattery = ::requestUnrestricted,
            onScreenLock = { startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) },
            paid = activation.paid,
            until = activation.until,
            update = update,
            onUpdate = { runtime?.let { lifecycleScope.launch { it.updates.install() } } },
        )
    }

    @Composable
    private fun Dialogs(runtime: HubRuntime?, pending: PendingPairing?) {
        if (gate != Gate.NONE) {
            PasswordDialog(
                mode = if (gate == Gate.CHANGE) PasswordMode.CHANGE else PasswordMode.ENTER,
                error = passwordError,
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
                onCancel = {
                    runtime.reject(request)
                    stopAdding()
                },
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
        if (target == Gate.ACCOUNT) {
            accountError = null
            page = Page.ACCOUNT
            accountAction { account.reload() }
            return
        }
        unlocked = true
        refreshDevices()
        if (target == Gate.ADD) startAdding()
    }

    private fun closeGate() {
        gate = Gate.NONE
        passwordError = null
    }

    private fun submitGate(current: String, fresh: String, repeat: String) {
        val target = gate
        if (target == Gate.CHANGE && (fresh.length < MIN_PASSWORD || fresh != repeat)) {
            passwordError = R.string.password_mismatch
            return
        }
        work {
            if (target == Gate.CHANGE) account.changePassword(current, fresh) else account.verify(current)
            AdminSession.confirm()
            closeGate()
            if (target != Gate.CHANGE) enter(target)
        }
    }

    private fun forgot() {
        val email = account.state.value.email ?: return
        work {
            account.resetPassword(email)
            passwordError = R.string.reset_sent
        }
    }

    private fun store(): HubStore? = account.state.value.uid?.let { HubStore(applicationContext, it) }

    private fun activator(): Activator? {
        val uid = account.state.value.uid ?: return null
        MyEntranceService.runtimes.value?.takeIf { it.accountId == uid }?.let { return it.activator }
        if (standaloneFor != uid) {
            val store = HubStore(applicationContext, uid)
            val licensing = Licensing(B64.decode(BuildConfig.LICENSE_PUBLIC_KEY), store.homeId, store, System::currentTimeMillis)
            standalone = Activator(account, FamiroApi(BuildConfig.LICENSE_SERVER), licensing, store, License.homeHash(store.homeId))
            standaloneFor = uid
        }
        return standalone
    }

    private fun accountActions() = AccountActions(
        onBuy = {
            accountAction {
                activator()?.checkout()?.let { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }
            }
        },
        onChangePassword = { openGate(Gate.CHANGE) },
        onSignOut = { accountAction { account.signOut().also { lock() } } },
        onDelete = { password ->
            accountAction {
                val uid = account.state.value.uid
                account.delete(password)
                lock()
                uid?.let { HubStore.forget(applicationContext, it) }
            }
        },
        onBack = { page = Page.HOME },
    )

    private fun confirmAction(block: suspend () -> Int?) = noteAction({ confirmNote = it }, block)

    private fun noteAction(set: (Int?) -> Unit, block: suspend () -> Int?) {
        if (working) return
        working = true
        set(null)
        lifecycleScope.launch {
            set(
                try {
                    block()
                } catch (e: AccountException) {
                    accountErrorText(e.error)
                } finally {
                    working = false
                },
            )
        }
    }

    private fun accountAction(block: suspend () -> Unit) {
        if (working) return
        working = true
        accountError = null
        lifecycleScope.launch {
            try {
                block()
            } catch (e: AccountException) {
                accountError = accountErrorText(e.error)
            } finally {
                working = false
                refreshEnv()
            }
        }
    }

    private fun accountErrorText(error: AccountError): Int = when (error) {
        AccountError.WRONG_PASSWORD -> R.string.account_wrong_password
        AccountError.EMAIL_IN_USE -> R.string.account_email_in_use
        AccountError.WEAK_PASSWORD -> R.string.account_weak_password
        AccountError.INVALID_EMAIL -> R.string.account_invalid_email
        AccountError.TOO_MANY -> R.string.account_too_many
        AccountError.NETWORK -> R.string.account_network
        AccountError.OTHER -> R.string.account_other
    }

    private fun activationError(error: ActivationError?): Int? = when (error) {
        ActivationError.FAILED -> R.string.activation_failed
        ActivationError.MOVE_LIMIT -> R.string.move_limit
        null -> null
    }

    private fun work(block: suspend () -> Unit) {
        if (working) return
        working = true
        passwordError = null
        lifecycleScope.launch {
            try {
                block()
            } catch (e: AccountException) {
                passwordError = if (e.error == AccountError.WRONG_PASSWORD) R.string.wrong_password else accountErrorText(e.error)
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
        lifecycleScope.launch {
            val (uri, shortCode) = runtime.openPairing() ?: return@launch
            code = shortCode
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            qr = withContext(Dispatchers.Default) { qrBitmap(uri, QR_PIXELS) }
        }
    }

    private fun stopAdding() {
        MyEntranceService.current?.runtime?.closePairing()
        qr = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun lock() {
        page = Page.HOME
        stopAdding()
        closeGate()
        naming = null
        removing = null
        unlocked = false
    }

    private fun refreshDevices() {
        devices = store()?.clients().orEmpty()
        refreshEnv()
    }

    private fun refreshEnv() {
        env = Env(
            myEntrance = MyEntranceScreen.installed(this),
            battery = unrestricted(),
            noScreenLock = !(getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isKeyguardSecure,
            deviceCount = store()?.clients()?.size ?: 0,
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
        private const val MIN_PASSWORD = 6
        private const val QR_PIXELS = 720
        private const val QR_MARGIN = 2
        private val OFFLINE = MutableStateFlow(false)
        private val NO_ACTIVATION = MutableStateFlow(Activation(paid = false))
        private val NO_PAIRING = MutableStateFlow<PendingPairing?>(null)
        private val NO_UPDATE = MutableStateFlow<Release?>(null)
    }
}
