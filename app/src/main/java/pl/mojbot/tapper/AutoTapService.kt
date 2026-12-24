package pl.mojbot.tapper

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import kotlin.math.hypot
import kotlin.random.Random

class AutoTapService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private val alarmHandler = Handler(Looper.getMainLooper())
    private lateinit var overlayController: OverlayController
    private lateinit var textDetector: ScreenTextDetector
    private lateinit var fishingDetector: FishingGridDetector

    private var activeRingtone: Ringtone? = null

    private var running = false
    private var runGeneration = 0L
    private var mainStepCursor = 0
    private var completedCycles = 0

    private var currentMainOrder: List<Int> = emptyList()
    private var lastMainOrder: List<Int>? = null
    private var lastConditionOrder: List<Int>? = null

    private var lastScreenshotTime = 0L
    private var lastConditionCheckTime = 0L
    private var lastConditionTriggerTime = 0L
    private var conditionArmed = true

    private var lastTextCheckTime = 0L
    private var lastTextAlertTime = 0L

    private var lastFishingScanTime = 0L
    private var cachedFishingScan: FishingScanResult? = null
    private var lastFishedCellKey: String? = null

    override fun onCreate() {
        super.onCreate()
        overlayController = OverlayController(this)
        textDetector = ScreenTextDetector()
        fishingDetector = FishingGridDetector()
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
        stopAlarmSound()
        alarmHandler.removeCallbacksAndMessages(null)
        if (::textDetector.isInitialized) textDetector.close()
        if (::fishingDetector.isInitialized) fishingDetector.close()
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
        val nothingToDo = macro.mainSteps.isEmpty() &&
            !(macro.condition.enabled && macro.condition.steps.isNotEmpty()) &&
            !macro.textAlert.enabled &&
            !macro.fishing.enabled
        if (nothingToDo) {
            overlayController.updateStatus("Brak kroków!", false)
            return
        }

        stopMacro("Restart")
        stopAlarmSound()

        val past = SystemClock.elapsedRealtime() - 60_000L
        running = true
        runGeneration++
        val myGen = runGeneration

        mainStepCursor = 0
        completedCycles = 0
        lastMainOrder = null
        lastConditionOrder = null
        currentMainOrder = buildOrder(
            size = macro.mainSteps.size,
            randomize = macro.randomizeMainSteps,
            avoidSame = macro.avoidSameMainOrder,
            previousOrder = null
        )
        lastMainOrder = currentMainOrder

        lastScreenshotTime = past
        lastConditionCheckTime = past
        lastConditionTriggerTime = past - macro.condition.cooldownMs
        conditionArmed = true

        lastTextCheckTime = past
        lastTextAlertTime = past

        lastFishingScanTime = past
        cachedFishingScan = null
        lastFishedCellKey = null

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
        takeScreenBitmap { bitmap, error ->
            if (bitmap == null) {
                onResult(null, error)
                return@takeScreenBitmap
            }
            try {
                val px = x.toInt().coerceIn(0, bitmap.width - 1)
                val py = y.toInt().coerceIn(0, bitmap.height - 1)
                val color = bitmap.getPixel(px, py)
                onResult(color, null)
            } catch (e: Exception) {
                onResult(null, e.message ?: "Błąd odczytu")
            } finally {
                safeRecycle(bitmap)
            }
        }
    }

    fun testTextAlertNow(onResult: (TextDetectionResult?, String?) -> Unit) {
        val macro = MacroStore.getActiveMacro(this)
        takeScreenBitmap { bitmap, error ->
            if (bitmap == null) {
                onResult(null, error)
                return@takeScreenBitmap
            }
            try {
                textDetector.analyzeText(bitmap, macro.textAlert, forceOcr = true) { result ->
                    onResult(result, null)
                }
            } finally {
                safeRecycle(bitmap)
            }
        }
    }

    fun testManaOcrNow(onResult: (ManaReadResult?, String?) -> Unit) {
        val macro = MacroStore.getActiveMacro(this)
        takeScreenBitmap { bitmap, error ->
            if (bitmap == null) {
                onResult(null, error)
                return@takeScreenBitmap
            }
            try {
                textDetector.analyzeMana(bitmap, macro.condition) { result ->
                    onResult(result, null)
                }
            } finally {
                safeRecycle(bitmap)
            }
        }
    }

    fun testFishingScanNow(onResult: (FishingScanResult?, String?) -> Unit) {
        val macro = MacroStore.getActiveMacro(this)
        takeScreenBitmap { bitmap, error ->
            if (bitmap == null) {
                onResult(null, error)
                return@takeScreenBitmap
            }
            try {
                fishingDetector.scanAsync(bitmap, macro.fishing) { result ->
                    cachedFishingScan = result
                    onResult(result, null)
                }
            } finally {
                safeRecycle(bitmap)
            }
        }
    }

    private fun takeScreenBitmap(onResult: (Bitmap?, String?) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onResult(null, "Wymagany Android 11+")
            return
        }
        lastScreenshotTime = SystemClock.elapsedRealtime()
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
                        onResult(soft, null)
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
        val alert = macro.textAlert
        val fishing = macro.fishing
        val now = SystemClock.elapsedRealtime()
        val isApiR = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

        val condIntervalOk = now - lastConditionCheckTime >= cond.checkIntervalMs.coerceAtLeast(1000L)
        val canCheckCond = isApiR && cond.enabled && cond.steps.isNotEmpty() && condIntervalOk
        val needColorSample = canCheckCond &&
            (cond.triggerMode == ManaTriggerMode.COLOR_ONLY || cond.triggerMode == ManaTriggerMode.COLOR_OR_OCR)
        val needManaOcr = canCheckCond &&
            (cond.triggerMode == ManaTriggerMode.OCR_VALUE ||
                cond.triggerMode == ManaTriggerMode.OCR_PERCENT ||
                cond.triggerMode == ManaTriggerMode.COLOR_OR_OCR)

        val needTextAlert = isApiR &&
            alert.enabled &&
            (now - lastTextCheckTime >= alert.checkIntervalMs.coerceAtLeast(1000L))

        val needFishingScan = isApiR &&
            fishing.enabled &&
            (cachedFishingScan == null ||
                now - lastFishingScanTime >= fishing.rescanIntervalMs.coerceAtLeast(1000L))

        val screenshotGapOk = now - lastScreenshotTime >= MIN_SCREENSHOT_GAP_MS

        if ((!needColorSample && !needManaOcr && !needTextAlert && !needFishingScan) || !screenshotGapOk) {
            proceedWithMainStep(macro, gen)
            return
        }

        takeScreenBitmap { bitmap, _ ->
            if (!running || gen != runGeneration) {
                safeRecycle(bitmap)
                return@takeScreenBitmap
            }
            if (bitmap == null) {
                proceedWithMainStep(macro, gen)
                return@takeScreenBitmap
            }

            var manaColor: Int? = null
            var manaOcrResult: ManaReadResult? = null
            var textResult: TextDetectionResult? = null
            var pendingAsync = 0
            var finalized = false

            fun finishBatch() {
                if (finalized || pendingAsync > 0) return
                finalized = true
                if (!running || gen != runGeneration) return

                // 1. Najwyższy priorytet: wykrycie komunikatu / czerwonego tekstu (TXT)
                val tr = textResult
                if (tr != null && tr.triggered) {
                    val alertNow = SystemClock.elapsedRealtime()
                    if (alertNow - lastTextAlertTime >= 10_000L) {
                        lastTextAlertTime = alertNow
                        val label = tr.matchedKeyword?.let { "ALERT: $it" } ?: "ALARM CZERW."
                        if (alert.stopMacro) {
                            stopMacro(label)
                            if (alert.alarmSound) triggerAlarm()
                            return
                        } else {
                            overlayController.updateStatus(label, true)
                            if (alert.alarmSound) triggerAlarm()
                        }
                    }
                }

                // 2. Warunek many (kolor i/lub OCR)
                handleManaConditionResult(macro, gen, canCheckCond, manaColor, manaOcrResult)
            }

            try {
                if (canCheckCond) {
                    lastConditionCheckTime = SystemClock.elapsedRealtime()
                }
                if (needColorSample) {
                    try {
                        val px = cond.x.toInt().coerceIn(0, bitmap.width - 1)
                        val py = cond.y.toInt().coerceIn(0, bitmap.height - 1)
                        manaColor = bitmap.getPixel(px, py)
                    } catch (_: Exception) {
                    }
                }
                if (needTextAlert) {
                    lastTextCheckTime = SystemClock.elapsedRealtime()
                    pendingAsync++
                    textDetector.analyzeText(bitmap, alert, forceOcr = false) { res ->
                        textResult = res
                        pendingAsync--
                        finishBatch()
                    }
                }
                if (needManaOcr) {
                    pendingAsync++
                    textDetector.analyzeMana(bitmap, cond) { res ->
                        manaOcrResult = res
                        pendingAsync--
                        finishBatch()
                    }
                }
                if (needFishingScan) {
                    lastFishingScanTime = SystemClock.elapsedRealtime()
                    pendingAsync++
                    fishingDetector.scanAsync(bitmap, fishing) { res ->
                        cachedFishingScan = res
                        pendingAsync--
                        finishBatch()
                    }
                }
            } finally {
                // Wszystkie analizatory kopiują wycinki synchronicznie przed startem wątku w tle
                safeRecycle(bitmap)
            }

            if (pendingAsync == 0) {
                finishBatch()
            }
        }
    }

    private fun handleManaConditionResult(
        macro: Macro,
        gen: Long,
        checkedCondition: Boolean,
        colorSample: Int?,
        manaOcr: ManaReadResult?
    ) {
        if (!running || gen != runGeneration) return
        if (!checkedCondition) {
            proceedWithMainStep(macro, gen)
            return
        }

        val cond = macro.condition
        val hasDefinitiveReading: Boolean
        val matched: Boolean

        when (cond.triggerMode) {
            ManaTriggerMode.COLOR_ONLY -> {
                hasDefinitiveReading = colorSample != null
                matched = colorSample != null &&
                    ColorUtils.matches(colorSample, cond.targetColor, cond.tolerance)
            }
            ManaTriggerMode.OCR_VALUE -> {
                val cur = manaOcr?.current
                hasDefinitiveReading = manaOcr != null && manaOcr.valid && cur != null
                matched = hasDefinitiveReading && cur!! >= cond.manaMinValue
            }
            ManaTriggerMode.OCR_PERCENT -> {
                val pct = manaOcr?.percent
                hasDefinitiveReading = manaOcr != null && manaOcr.valid && pct != null
                matched = hasDefinitiveReading && pct!! >= cond.manaMinPercent
            }
            ManaTriggerMode.COLOR_OR_OCR -> {
                val colorKnown = colorSample != null
                val colorMatched = colorSample != null &&
                    ColorUtils.matches(colorSample, cond.targetColor, cond.tolerance)
                val ocrValid = manaOcr != null && manaOcr.valid && manaOcr.current != null
                val ocrMatched = ocrValid && manaOcr!!.current!! >= cond.manaMinValue
                hasDefinitiveReading = colorKnown || ocrValid
                matched = colorMatched || ocrMatched
            }
        }

        if (!hasDefinitiveReading) {
            // Nieudany odczyt OCR nie zmienia stanu conditionArmed
            proceedWithMainStep(macro, gen)
            return
        }

        val afterCheck = SystemClock.elapsedRealtime()
        val cooldownOk = afterCheck - lastConditionTriggerTime >= cond.cooldownMs

        if (!matched) {
            conditionArmed = true
            proceedWithMainStep(macro, gen)
        } else if ((!cond.waitForReset || conditionArmed) && cooldownOk) {
            conditionArmed = false
            lastConditionTriggerTime = afterCheck
            val status = if (manaOcr != null && manaOcr.valid && manaOcr.current != null) {
                "MANA ${manaOcr.current}"
            } else {
                "MANA!"
            }
            overlayController.updateStatus(status, true)

            val condOrder = buildOrder(
                size = cond.steps.size,
                randomize = cond.randomizeSteps,
                avoidSame = cond.avoidSameOrder,
                previousOrder = lastConditionOrder
            )
            lastConditionOrder = condOrder
            val orderedSteps = condOrder.map { cond.steps[it] }

            runStepList(orderedSteps, 0, gen, "M") {
                lastConditionCheckTime = SystemClock.elapsedRealtime()
                proceedWithMainStep(macro, gen)
            }
        } else {
            proceedWithMainStep(macro, gen)
        }
    }

    private fun proceedWithMainStep(macro: Macro, gen: Long) {
        if (!running || gen != runGeneration) return

        // Tryb samodzielnego wędkowania (lub przeplatany przy pustej głównej sekwencji)
        if (macro.fishing.enabled &&
            (macro.fishing.mode == FishingMode.STANDALONE || macro.mainSteps.isEmpty())
        ) {
            performFishingCast(macro, gen) {
                completedCycles++
                if (macro.repeatCount > 0 && completedCycles >= macro.repeatCount) {
                    stopMacro("Koniec")
                } else {
                    executeNext(macro, gen)
                }
            }
            return
        }

        if (macro.mainSteps.isEmpty()) {
            overlayController.updateStatus("Nasłuch...", true)
            val waits = mutableListOf<Long>()
            if (macro.condition.enabled) waits.add(macro.condition.checkIntervalMs)
            if (macro.textAlert.enabled) waits.add(macro.textAlert.checkIntervalMs)
            val waitMs = (waits.minOrNull() ?: 2000L).coerceAtLeast(1000L)
            handler.postDelayed({
                if (running && gen == runGeneration) executeNext(macro, gen)
            }, waitMs)
            return
        }

        if (currentMainOrder.size != macro.mainSteps.size || mainStepCursor >= currentMainOrder.size) {
            mainStepCursor = 0
            currentMainOrder = buildOrder(
                size = macro.mainSteps.size,
                randomize = macro.randomizeMainSteps,
                avoidSame = macro.avoidSameMainOrder,
                previousOrder = lastMainOrder
            )
            lastMainOrder = currentMainOrder
        }

        val stepIndex = currentMainOrder[mainStepCursor]
        val step = macro.mainSteps[stepIndex]
        val prefix = if (step.type == StepType.DRAG) "D" else "#"
        overlayController.updateStatus("$prefix${completedCycles + 1}.${stepIndex + 1}", true)

        dispatchStep(step, gen) {
            mainStepCursor++
            val delay = withJitter(step.delayMs, step.jitterMs)
            handler.postDelayed({
                if (!running || gen != runGeneration) return@postDelayed
                if (mainStepCursor >= currentMainOrder.size) {
                    mainStepCursor = 0
                    val finishCycle = {
                        completedCycles++
                        if (macro.repeatCount > 0 && completedCycles >= macro.repeatCount) {
                            stopMacro("Koniec")
                        } else {
                            currentMainOrder = buildOrder(
                                size = macro.mainSteps.size,
                                randomize = macro.randomizeMainSteps,
                                avoidSame = macro.avoidSameMainOrder,
                                previousOrder = lastMainOrder
                            )
                            lastMainOrder = currentMainOrder
                            executeNext(macro, gen)
                        }
                    }

                    if (macro.fishing.enabled && macro.fishing.mode == FishingMode.INTERLEAVED) {
                        performFishingCast(macro, gen, finishCycle)
                    } else {
                        finishCycle()
                    }
                } else {
                    executeNext(macro, gen)
                }
            }, delay)
        }
    }

    private fun performFishingCast(
        macro: Macro,
        gen: Long,
        onCastDone: () -> Unit
    ) {
        if (!running || gen != runGeneration) return
        val fishing = macro.fishing

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            stopMacro("Brak API 30+")
            return
        }

        val scan = cachedFishingScan
        if (scan == null || scan.waterCells.isEmpty()) {
            overlayController.updateStatus("Brak wody", true)
            val waitMs = fishing.rescanIntervalMs.coerceIn(1200L, 4000L)
            handler.postDelayed({
                if (running && gen == runGeneration) executeNext(macro, gen)
            }, waitMs)
            return
        }

        val target = FishingGridDetector.pickRandomTarget(
            waterCells = scan.waterCells,
            config = fishing,
            lastCellKey = lastFishedCellKey,
            screenWidth = scan.screenWidth,
            screenHeight = scan.screenHeight
        )
        if (target == null) {
            overlayController.updateStatus("Brak wody", true)
            handler.postDelayed({
                if (running && gen == runGeneration) executeNext(macro, gen)
            }, 1500L)
            return
        }

        lastFishedCellKey = target.cell.key
        overlayController.updateStatus("FISH ${target.cell.col + 1},${target.cell.row + 1}", true)

        tapWithCallback(fishing.rodX, fishing.rodY, fishing.tapDurationMs, gen) {
            val rodJitter = minOf(fishing.jitterMs, fishing.rodToWaterDelayMs / 2)
            val midDelay = withJitter(fishing.rodToWaterDelayMs, rodJitter).coerceAtLeast(50L)
            handler.postDelayed({
                if (!running || gen != runGeneration) return@postDelayed
                tapWithCallback(target.tapX, target.tapY, fishing.tapDurationMs, gen) {
                    val afterDelay = withJitter(fishing.afterCastDelayMs, fishing.jitterMs).coerceAtLeast(100L)
                    handler.postDelayed({
                        if (running && gen == runGeneration) onCastDone()
                    }, afterDelay)
                }
            }, midDelay)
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
        dispatchStep(step, gen) {
            val delay = withJitter(step.delayMs, step.jitterMs)
            handler.postDelayed({
                if (running && gen == runGeneration) {
                    runStepList(steps, index + 1, gen, prefix, onAllDone)
                }
            }, delay)
        }
    }

    private fun dispatchStep(step: TapStep, gen: Long, onDone: () -> Unit) {
        if (step.type == StepType.DRAG) {
            dragWithCallback(step.x, step.y, step.endX, step.endY, step.durationMs, gen, onDone)
        } else {
            tapWithCallback(step.x, step.y, step.durationMs, gen, onDone)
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

    private fun dragWithCallback(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long,
        gen: Long,
        onDone: () -> Unit
    ) {
        val sx = startX.coerceAtLeast(0f)
        val sy = startY.coerceAtLeast(0f)
        val ex = endX.coerceAtLeast(0f)
        val ey = endY.coerceAtLeast(0f)
        if (hypot((ex - sx).toDouble(), (ey - sy).toDouble()) < 2.0) {
            tapWithCallback(sx, sy, durationMs.coerceAtMost(1000L), gen, onDone)
            return
        }

        val safeDuration = durationMs.coerceIn(50L, 5000L)
        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
        }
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

    private fun buildOrder(
        size: Int,
        randomize: Boolean,
        avoidSame: Boolean,
        previousOrder: List<Int>?
    ): List<Int> {
        if (size <= 0) return emptyList()
        val base = (0 until size).toList()
        if (!randomize || size == 1) return base

        var candidate = base.shuffled()
        if (avoidSame && previousOrder != null && previousOrder.size == size) {
            var attempts = 0
            while (candidate == previousOrder && attempts < 8) {
                candidate = base.shuffled()
                attempts++
            }
            if (candidate == previousOrder) {
                val swapped = candidate.toMutableList()
                val tmp = swapped[0]
                swapped[0] = swapped[1]
                swapped[1] = tmp
                candidate = swapped
            }
        }
        return candidate
    }

    private fun triggerAlarm() {
        try {
            val pattern = longArrayOf(0L, 350L, 150L, 350L, 150L, 500L)
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pattern, -1)
            }
        } catch (_: Exception) {
        }

        try {
            stopAlarmSound()
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val ringtone = RingtoneManager.getRingtone(applicationContext, uri)
            activeRingtone = ringtone
            ringtone?.play()
            alarmHandler.postDelayed({
                if (activeRingtone === ringtone) stopAlarmSound()
            }, 3500L)
        } catch (_: Exception) {
        }
    }

    private fun stopAlarmSound() {
        try {
            activeRingtone?.stop()
        } catch (_: Exception) {
        }
        activeRingtone = null
    }

    private fun withJitter(baseMs: Long, jitterMs: Long): Long {
        if (jitterMs <= 0L) return baseMs.coerceAtLeast(0L)
        val delta = Random.nextLong(-jitterMs, jitterMs + 1L)
        return (baseMs + delta).coerceAtLeast(0L)
    }

    private fun safeRecycle(bitmap: Bitmap?) {
        try {
            if (bitmap != null && !bitmap.isRecycled) bitmap.recycle()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val MIN_SCREENSHOT_GAP_MS = 1050L

        @Volatile
        var instance: AutoTapService? = null
            private set
    }
}
