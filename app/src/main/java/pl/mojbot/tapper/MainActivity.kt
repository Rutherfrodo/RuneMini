package pl.mojbot.tapper

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
        }

        statusText = TextView(this).apply {
            textSize = 18f
            setPadding(0, 0, 0, 32)
        }

        val settingsBtn = Button(this).apply {
            text = "1. Włącz usługę dostępności"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val startBtn = Button(this).apply {
            text = "2. Start (za 5 s przełącz się do gry)"
            setOnClickListener {
                val service = AutoTapService.instance
                if (service == null) {
                    Toast.makeText(
                        this@MainActivity,
                        "Najpierw włącz usługę w Ułatwieniach dostępu!",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    service.startSequence(5000L)
                    updateStatus()
                    moveTaskToBack(true)
                }
            }
        }

        val stopBtn = Button(this).apply {
            text = "3. Stop"
            setOnClickListener {
                AutoTapService.instance?.stopSequence()
                updateStatus()
            }
        }

        layout.addView(statusText)
        layout.addView(settingsBtn)
        layout.addView(startBtn)
        layout.addView(stopBtn)
        setContentView(layout)
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    private fun updateStatus() {
        val service = AutoTapService.instance
        statusText.text = when {
            service == null -> "Status: Usługa wyłączona"
            service.isRunning() -> "Status: Działa (sekwencja aktywna)"
            else -> "Status: Gotowa do startu"
        }
    }
}
