package famiro.hub

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import famiro.core.Outcome

class MainActivity : Activity() {
    private lateinit var myEntrance: TextView
    private lateinit var accessibility: TextView
    private lateinit var door: TextView
    private lateinit var check: Button
    private var lastOutcome: Outcome? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        myEntrance = TextView(this)
        accessibility = TextView(this)
        door = TextView(this).apply { textSize = 22f }
        val settings = Button(this).apply {
            setText(R.string.open_settings)
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        check = Button(this).apply {
            setText(R.string.check)
            setOnClickListener { checkDoor() }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            listOf(myEntrance, accessibility, settings, check, door).forEach(::addView)
        })
    }

    override fun onResume() {
        super.onResume()
        render()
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

    private fun render() {
        val installed = MyEntranceScreen.installed(this)
        val enabled = MyEntranceService.current != null
        myEntrance.text = "${getString(R.string.myentrance)}: ${getString(if (installed) R.string.ready else R.string.missing)}"
        accessibility.text = "${getString(R.string.accessibility)}: ${getString(if (enabled) R.string.on else R.string.off)}"
        check.isEnabled = installed && enabled
        lastOutcome?.let { door.text = listOfNotNull(it.state.name.lowercase(), it.error).joinToString(" · ") }
    }
}
