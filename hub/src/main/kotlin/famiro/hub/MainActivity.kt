package famiro.hub

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import famiro.core.Outcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : Activity() {
    private var scope: CoroutineScope = MainScope()
    private lateinit var myEntrance: TextView
    private lateinit var accessibility: TextView
    private lateinit var relay: TextView
    private lateinit var battery: TextView
    private lateinit var allowBackground: Button
    private lateinit var door: TextView
    private lateinit var check: Button
    private lateinit var manage: Button
    private lateinit var admin: LinearLayout
    private lateinit var qr: ImageView
    private lateinit var phones: LinearLayout
    private var lastOutcome: Outcome? = null
    private var dialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = dp(16)
        myEntrance = TextView(this)
        accessibility = TextView(this)
        relay = TextView(this)
        battery = TextView(this)
        allowBackground = button(R.string.allow_background) { requestUnrestricted() }
        door = TextView(this).apply { textSize = 22f }
        val settings = button(R.string.open_settings) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        check = button(R.string.check) { checkDoor() }
        manage = button(R.string.manage) { askPassword() }
        qr = ImageView(this)
        phones = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        admin = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = LinearLayout.GONE
            addView(qr, LinearLayout.LayoutParams(dp(280), dp(280)))
            addView(phones)
            addView(button(R.string.done) { closeAdmin() })
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            listOf(myEntrance, accessibility, battery, relay, settings, allowBackground, check, door, manage, admin).forEach(::addView)
        })
    }

    override fun onResume() {
        super.onResume()
        scope = MainScope()
        scope.launch {
            MyEntranceService.running.collectLatest { service ->
                render()
                val runtime = service?.runtime ?: return@collectLatest
                launch { runtime.online.collect { render() } }
                runtime.pending.collect { it?.let(::confirmPairing) }
            }
        }
    }

    override fun onPause() {
        scope.cancel()
        super.onPause()
    }

    override fun onStop() {
        closeAdmin()
        super.onStop()
    }

    private fun checkDoor() {
        val service = MyEntranceService.current ?: return
        check.isEnabled = false
        door.setText(R.string.checking)
        service.checkStatus { outcome ->
            lastOutcome = outcome
            render()
        }
    }

    @SuppressLint("BatteryLife")
    private fun requestUnrestricted() {
        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
    }

    private fun unrestricted(): Boolean =
        (getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)

    private fun askPassword() {
        val runtime = MyEntranceService.current?.runtime ?: return
        if (!runtime.store.hasAdminPassword()) return setPassword()
        val field = passwordField(R.string.password)
        dialog = AlertDialog.Builder(this)
            .setView(field)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (runtime.store.checkAdminPassword(field.text.toString())) openAdmin() else toast(R.string.wrong_password)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun setPassword() {
        val runtime = MyEntranceService.current?.runtime ?: return
        val first = passwordField(R.string.new_password)
        val second = passwordField(R.string.repeat_password)
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(first)
            addView(second)
        }
        dialog = AlertDialog.Builder(this)
            .setView(form)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val password = first.text.toString()
                if (password.length < MIN_PASSWORD || password != second.text.toString()) return@setPositiveButton toast(R.string.password_mismatch)
                runtime.store.setAdminPassword(password)
                openAdmin()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun openAdmin() {
        val runtime = MyEntranceService.current?.runtime ?: return
        qr.setImageBitmap(qrBitmap(runtime.openPairing(), dp(280)))
        renderPhones()
        admin.visibility = LinearLayout.VISIBLE
        manage.isEnabled = false
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun closeAdmin() {
        MyEntranceService.current?.runtime?.closePairing()
        admin.visibility = LinearLayout.GONE
        qr.setImageDrawable(null)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        dialog?.dismiss()
        render()
    }

    private fun confirmPairing(pending: PendingPairing) {
        val runtime = MyEntranceService.current?.runtime ?: return
        if (admin.visibility != LinearLayout.VISIBLE) return runtime.closePairing()
        dialog = AlertDialog.Builder(this)
            .setMessage(getString(R.string.add_phone, pending.request.name))
            .setPositiveButton(R.string.add) { _, _ ->
                runtime.confirm(pending)
                closeAdmin()
            }
            .setNegativeButton(R.string.cancel) { _, _ -> closeAdmin() }
            .setCancelable(false)
            .show()
    }

    private fun renderPhones() {
        val runtime = MyEntranceService.current?.runtime ?: return
        phones.removeAllViews()
        runtime.store.clients().forEach { client ->
            phones.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(TextView(this@MainActivity).apply { text = client.name }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(button(R.string.remove) {
                    runtime.revoke(client)
                    renderPhones()
                })
            })
        }
    }

    private fun render() {
        val installed = MyEntranceScreen.installed(this)
        val service = MyEntranceService.current
        val online = service?.runtime?.online?.value == true
        myEntrance.text = line(R.string.myentrance, if (installed) R.string.ready else R.string.missing)
        accessibility.text = line(R.string.accessibility, if (service != null) R.string.on else R.string.off)
        relay.text = line(R.string.relay, if (online) R.string.on else R.string.off)
        val unrestricted = unrestricted()
        battery.text = line(R.string.battery, if (unrestricted) R.string.unrestricted else R.string.restricted)
        allowBackground.isEnabled = !unrestricted
        check.isEnabled = installed && service != null
        manage.isEnabled = online && admin.visibility != LinearLayout.VISIBLE
        lastOutcome?.let { door.text = listOfNotNull(it.state.name.lowercase(), it.error).joinToString(" · ") }
    }

    private fun line(label: Int, value: Int) = "${getString(label)}: ${getString(value)}"

    private fun button(label: Int, onClick: () -> Unit) = Button(this).apply {
        setText(label)
        setOnClickListener { onClick() }
    }

    private fun passwordField(hint: Int) = EditText(this).apply {
        setHint(hint)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }

    private fun toast(message: Int) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun qrBitmap(text: String, size: Int): Bitmap {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    companion object {
        private const val MIN_PASSWORD = 6
    }
}
