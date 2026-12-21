package pl.mojbot.tapper

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import kotlin.random.Random

class AutoTapService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var overlayController: OverlayController

    private var running = false
    private var runGeneration = 0L
    private var mainStepIndex = 0
    private var completedCycles = 0

    private var lastConditionCheckTime = 0L
    private var lastConditionTriggerTime = 0L
    private var conditionArmed = true

    override fun onCreate() {
        super.onCreate()
        overlayController = OverlayController(this)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Warunki sprawdzane są czasowo lub przez takeScreenshot()
    }

    override fun onInterrupt() {
        stopMacro("Przerwano")
    }

    override fun onDestroy() {
        stopMacro("Wyłączono")
        overlayController.hideAll()
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun showOverlay(alsoShowMarkers: Boolean = true) {
        overlayController.showBar(alsoShowMarkers)
    }

    fun hideOverlay() {
        overlayController.hideAll()
    }

    fun refreshOverlayIfVisible() {
        overlayController.refreshMarkersIfVisible()
    }

    fun isRunning(): Boolean = running

    fun startMacro() {
        val macro = MacroStore.getActiveMacro(this)
        if (macro.mainSteps.isEmpty() && (!macro.condition.enabled || macro.condition.steps.isEmpty())) {
            overlayController.updateStatus("Brak kroków!", false)
            return
        }
        stopMacro("Restart")
        running = true
        runGeneration++
        val myGen = runGeneration
        mainStepIndex = 0
        completedCycles = 0
        lastConditionCheckTime = 0L
        lastConditionTriggerTime = 0L
        conditionArmed = true

        overlayController.onPlaybackStarted()
        handler.postDelayed({
            if (running && myGen == runGeneration) {
                executeNext(macro, myGen)
            }
        }, 400L)
    }

    fun stopMacro(reason: String = "Stop") {
        running = false
        runGeneration++
        handler.removeCallbacksAndMessages(null)
        if (::overlayController.isInitialized) {
            overlayController.onPlaybackStopped(reason)
        }
    }

    fun takePixelColor(x: Float, y: Float, onResult: (Int?, String?) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onResult(null, "Wymagany Android 11+")
            return
        }
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            mainExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    val hardwareBuffer = screenshot.hardwareBuffer
                    try {
                        val wrapped = Bitmap.wrapHardwareBuffer(hardwareBuffer, screenshot.colorSpace)
                        if (wrapped == null) {
                            onResult(null, "Pusty zrzut ekranu")
                            return
                        }
                        val soft = wrapped.copy(Bitmap.Config.ARGB_8888, false)
                        wrapped.recycle()
                        if (soft == null) {
                            onResult(null, "Błąd kopii bitmapy")
                            return
                        }
                        val px = x.toInt().coerceIn(0, soft.width - 1)
                        val py = y.toInt().coerceIn(0, soft.height - 1)
                        val color = soft.getPixel(px, py)
                        soft.recycle()
                        onResult(color, null)
                    } catch (e: Exception) {
                        onResult(null, e.message ?: "Błąd odczytu")
                    } finally {
                        hardwareBuffer.close()
                    }
                }

                override fun onFailure(errorCode: Int) {
                    onResult(null, "Kod błędu: $errorCode")
                }
            }
        )
    }

    private fun executeNext(macro: Macro, gen: Long) {
        if (!running || gen != runGeneration) return

        val cond = macro.condition
        val now = SystemClock.elapsedRealtime()
        val canCheckColor = cond.enabled &&
            cond.steps.isNotEmpty() &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            (now - lastConditionCheckTime >= cond.checkIntervalMs.coerceAtLeast(1000L))

        if (canCheckColor) {
            lastConditionCheckTime = now
            takePixelColor(cond.x, cond.y) { color, _ ->
                if (!running || gen != runGeneration) return@takePixelColor
                if (color == null) {
                    proceedWithMainStep(macro, gen)
                    return@takePixelColor
                }

                val matched = ColorUtils.matches(color, cond.targetColor, cond.tolerance)
                val afterTrigger = SystemClock.elapsedRealtime()
                val cooldownOk = afterTrigger - lastConditionTriggerTime >= cond.cooldownMs

                if (!matched) {
                    conditionArmed = true
                    proceedWithMainStep(macro, gen)
                } else if ((!cond.waitForReset || conditionArmed) && cooldownOk) {
                    conditionArmed = false
                    lastConditionTriggerTime = afterTrigger
                    overlayController.updateStatus("MANA!", true)
                    runStepList(cond.steps, 0, gen, "M") {
                        lastConditionCheckTime = SystemClock.elapsedRealtime()
                        proceedWithMainStep(macro, gen)
                    }
                } else {
                    proceedWithMainStep(macro, gen)
                }
            }
        } else {
            proceedWithMainStep(macro, gen)
        }
    }

    private fun proceedWithMainStep(macro: Macro, gen: Long) {
        if (!running || gen != runGeneration) return

        if (macro.mainSteps.isEmpty()) {
            overlayController.updateStatus("Czekam...", true)
            val waitMs = macro.condition.checkIntervalMs.coerceAtLeast(1000L)
            handler.postDelayed({
                if (running && gen == runGeneration) executeNext(macro, gen)
            }, waitMs)
            return
        }

        if (mainStepIndex >= macro.mainSteps.size) mainStepIndex = 0
        val step = macro.mainSteps[mainStepIndex]
        overlayController.updateStatus("#${completedCycles + 1}.${mainStepIndex + 1}", true)

        tapWithCallback(step.x, step.y, step.durationMs, gen) {
            mainStepIndex++
            if (mainStepIndex >= macro.mainSteps.size) {
                mainStepIndex = 0
                completedCycles++
                if (macro.repeatCount > 0 && completedCycles >= macro.repeatCount) {
                    stopMacro("Koniec")
                    return@tapWithCallback
                }
            }
            val delay = withJitter(step.delayMs, step.jitterMs)
            handler.postDelayed({
                if (running && gen == runGeneration) executeNext(macro, gen)
            }, delay)
        }
    }

    private fun runStepList(
        steps: List<TapStep>,
        index: Int,
        gen: Long,
        prefix: String,
        onAllDone: () -> Unit
    ) {
        if (!running || gen != runGeneration) return
        if (index >= steps.size) {
            onAllDone()
            return
        }
        val step = steps[index]
        overlayController.updateStatus("$prefix${index + 1}", true)
        tapWithCallback(step.x, step.y, step.durationMs, gen) {
            val delay = withJitter(step.delayMs, step.jitterMs)
            handler.postDelayed({
                if (running && gen == runGeneration) {
                    runStepList(steps, index + 1, gen, prefix, onAllDone)
                }
            }, delay)
        }
    }

    private fun tapWithCallback(
        x: Float,
        y: Float,
        durationMs: Long,
        gen: Long,
        onDone: () -> Unit
    ) {
        val safeDuration = durationMs.coerceIn(20L, 1000L)
        val path = Path().apply { moveTo(x.coerceAtLeast(0f), y.coerceAtLeast(0f)) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, safeDuration)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val dispatched = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                if (running && gen == runGeneration) onDone()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                if (running && gen == runGeneration) onDone()
            }
        }, handler)

        if (!dispatched) {
            handler.postDelayed({
                if (running && gen == runGeneration) onDone()
            }, safeDuration + 50L)
        }
    }

    private fun withJitter(baseMs: Long, jitterMs: Long): Long {
        if (jitterMs <= 0L) return baseMs.coerceAtLeast(0L)
        val delta = Random.nextLong(-jitterMs, jitterMs + 1L)
        return (baseMs + delta).coerceAtLeast(0L)
    }

    companion object {
        @Volatile
        var instance: AutoTapService? = null
            private set
    }
}
