package pl.mojbot.tapper

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import kotlin.random.Random

class AutoTapService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var cycleCount = 0

    // Współrzędne (X, Y) w pikselach ekranu — podmień na swoje:
    private val resourceButton = Pair(970f, 1640f)
    private val menuButton1 = Pair(630f, 1790f)
    private val menuButton2 = Pair(730f, 1790f)

    // Główny odstęp w milisekundach (np. 30_000L = 30 sekund)
    private val baseIntervalMs = 15_000L
    // Co ile cykli kliknąć dodatkowe dwa przyciski w menu
    private val menuEveryNCycles = 3

    private val loopRunnable = object : Runnable {
        override fun run() {
            if (!running) return

            cycleCount++
            tap(resourceButton.first, resourceButton.second)

            if (cycleCount % menuEveryNCycles == 0) {
                handler.postDelayed({
                    if (running) tap(menuButton1.first, menuButton1.second)
                }, 900L + Random.nextLong(150L, 450L))

                handler.postDelayed({
                    if (running) tap(menuButton2.first, menuButton2.second)
                }, 1900L + Random.nextLong(200L, 600L))
            }

            val jitter = Random.nextLong(-1000L, 1500L)
            val nextDelay = (baseIntervalMs + jitter).coerceAtLeast(3000L)
            handler.postDelayed(this, nextDelay)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Nieużywane w wersji czasowej
    }

    override fun onInterrupt() {
        stopSequence()
    }

    override fun onDestroy() {
        stopSequence()
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun startSequence(delayBeforeStartMs: Long = 5000L) {
        if (running) return
        running = true
        cycleCount = 0
        handler.postDelayed(loopRunnable, delayBeforeStartMs)
    }

    fun stopSequence() {
        running = false
        handler.removeCallbacksAndMessages(null)
    }

    fun isRunning(): Boolean = running

    private fun tap(x: Float, y: Float, durationMs: Long = 80L) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder()
            .addStroke(stroke)
            .build()
        dispatchGesture(gesture, null, null)
    }

    companion object {
        @Volatile
        var instance: AutoTapService? = null
            private set
    }
}
