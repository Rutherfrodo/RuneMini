package pl.mojbot.tapper

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class OverlayController(private val service: AutoTapService) {

    private val windowManager: WindowManager by lazy {
        service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }
    private val handler = Handler(Looper.getMainLooper())

    private var controlBar: View? = null
    private var controlBarParams: WindowManager.LayoutParams? = null
    private var statusLabel: TextView? = null
    private var playStopBtn: Button? = null
    private var editMarkersBtn: Button? = null

    private var miniButton: Button? = null
    private var miniButtonParams: WindowManager.LayoutParams? = null
    private var miniMode = false

    private var calibrationBar: View? = null
    private var calibrationBarParams: WindowManager.LayoutParams? = null
    private var calibrationStepPx = 2f
    private var calibrationVisible = false

    private val markerViews = mutableListOf<View>()
    private var dragLinesView: DragLinesOverlayView? = null
    private var fishingGridView: FishingGridOverlayView? = null
    private var fishingGridParams: WindowManager.LayoutParams? = null
    private var fishingChipView: View? = null
    private var fishingChipParams: WindowManager.LayoutParams? = null

    private var lastFishingScan: FishingScanResult? = null
    private var markersVisible = false
    private var lastStatusText = "Gotowe"

    private val overlayType: Int
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    fun showBar(alsoShowMarkers: Boolean = false) {
        if (miniMode) {
            setMiniMode(false)
        } else if (controlBar == null) {
            buildControlBar()
        }
        if (alsoShowMarkers && !service.isRunning()) {
            markersVisible = true
            rebuildMarkers()
        }
        updateStatus(if (service.isRunning()) "RUN" else "Gotowe", service.isRunning())
    }

    fun hideAll() {
        removeMarkers()
        hideCalibrationBar()
        controlBar?.let { safeRemoveView(it) }
        controlBar = null
        controlBarParams = null
        statusLabel = null
        playStopBtn = null
        editMarkersBtn = null

        miniButton?.let { safeRemoveView(it) }
        miniButton = null
        miniButtonParams = null
        miniMode = false
        markersVisible = false
    }

    fun refreshMarkersIfVisible() {
        if (markersVisible && (controlBar != null || miniButton != null)) {
            rebuildMarkers()
        }
    }

    fun onPlaybackStarted() {
        markersVisible = false
        hideCalibrationBar()
        removeMarkers()
        updateStatus("START", true)
    }

    fun onPlaybackStopped(reason: String = "Stop") {
        updateStatus(reason, false)
    }

    fun updateStatus(text: String, running: Boolean) {
        lastStatusText = text
        val isAlert = text.startsWith("ALERT") || text.startsWith("ALARM")
        statusLabel?.apply {
            this.text = text
            setTextColor(if (isAlert) Color.rgb(255, 138, 128) else Color.WHITE)
        }
        playStopBtn?.apply {
            this.text = if (running) "■" else "▶"
            background = roundedBg(if (running) Color.rgb(198, 40, 40) else Color.rgb(46, 125, 50), 8)
        }
        editMarkersBtn?.apply {
            background = roundedBg(
                if (markersVisible) Color.rgb(2, 119, 189) else Color.rgb(69, 90, 100),
                8
            )
        }
        miniButton?.apply {
            this.text = if (running) "■" else "▶"
            background = ovalBg(
                fillColor = if (running) Color.argb(230, 198, 40, 40) else Color.argb(230, 46, 125, 50),
                strokeColor = if (isAlert) Color.rgb(255, 235, 59) else Color.argb(210, 255, 255, 255),
                strokeDp = 2
            )
        }
    }

    private fun setMiniMode(enable: Boolean) {
        if (enable) {
            if (miniMode && miniButton != null) return
            val anchorX = controlBarParams?.x ?: dp(16)
            val anchorY = controlBarParams?.y ?: dp(56)

            hideCalibrationBar()
            markersVisible = false
            removeMarkers()

            controlBar?.let { safeRemoveView(it) }
            controlBar = null
            statusLabel = null
            playStopBtn = null
            editMarkersBtn = null

            miniMode = true
            buildMiniButton(anchorX, anchorY)
            updateStatus(lastStatusText, service.isRunning())
            Toast.makeText(
                service,
                "Tryb mini: stuknij = Start/Stop, przytrzymaj = rozwiń",
                Toast.LENGTH_SHORT
            ).show()
        } else {
            val anchorX = miniButtonParams?.x ?: controlBarParams?.x ?: dp(16)
            val anchorY = miniButtonParams?.y ?: controlBarParams?.y ?: dp(48)

            miniButton?.let { safeRemoveView(it) }
            miniButton = null
            miniButtonParams = null
            miniMode = false

            if (controlBar == null) {
                buildControlBar(anchorX, anchorY)
            }
            updateStatus(lastStatusText, service.isRunning())
        }
    }

    private fun buildMiniButton(initialX: Int, initialY: Int) {
        val sizePx = dp(38)
        val params = baseParams(sizePx, sizePx, initialX, initialY)
        val btn = Button(service).apply {
            text = if (service.isRunning()) "■" else "▶"
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            minimumWidth = 0
            minWidth = 0
            minimumHeight = 0
            minHeight = 0
            setPadding(0, 0, 0, 0)
            background = ovalBg(
                fillColor = if (service.isRunning()) Color.argb(230, 198, 40, 40) else Color.argb(230, 46, 125, 50),
                strokeColor = Color.argb(210, 255, 255, 255),
                strokeDp = 2
            )
        }

        btn.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var startRawX = 0f
            private var startRawY = 0f
            private var moved = false
            private var longPressFired = false

            private val expandRunnable = Runnable {
                if (!moved && miniButton === btn) {
                    longPressFired = true
                    setMiniMode(false)
                }
            }

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x
                        startY = params.y
                        startRawX = event.rawX
                        startRawY = event.rawY
                        moved = false
                        longPressFired = false
                        handler.postDelayed(expandRunnable, 550L)
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - startRawX).toInt()
                        val dy = (event.rawY - startRawY).toInt()
                        if (abs(dx) > 10 || abs(dy) > 10) {
                            moved = true
                            handler.removeCallbacks(expandRunnable)
                        }
                        if (moved) {
                            params.x = startX + dx
                            params.y = startY + dy
                            if (btn.isAttachedToWindow) {
                                try {
                                    windowManager.updateViewLayout(btn, params)
                                } catch (_: Exception) {
                                }
                            }
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        handler.removeCallbacks(expandRunnable)
                        if (!moved && !longPressFired) {
                            if (service.isRunning()) {
                                service.stopMacro()
                            } else {
                                service.startMacro()
                            }
                        }
                        return true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        handler.removeCallbacks(expandRunnable)
                        return true
                    }
                }
                return false
            }
        })

        miniButton = btn
        miniButtonParams = params
        try {
            windowManager.addView(btn, params)
        } catch (e: Exception) {
            miniButton = null
            miniButtonParams = null
            Toast.makeText(service, "Brak uprawnienia do nakładki: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun buildControlBar(initialX: Int = dp(16), initialY: Int = dp(48)) {
        val root = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(Color.argb(228, 28, 32, 38), 12, Color.argb(180, 120, 144, 156))
            setPadding(dp(6), dp(5), dp(6), dp(6))
        }

        val barParams = baseParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            initialX,
            initialY
        )

        val topRow = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dragHandle = TextView(service).apply {
            text = "⋮⋮ "
            setTextColor(Color.LTGRAY)
            textSize = 14f
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }

        statusLabel = TextView(service).apply {
            text = lastStatusText
            setTextColor(Color.WHITE)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val miniBtn = tinyTopButton("_", Color.rgb(69, 90, 100)) {
            setMiniMode(true)
        }

        val closeBtn = tinyTopButton("✕", Color.rgb(97, 97, 97)) {
            service.stopMacro()
            hideAll()
        }

        topRow.addView(dragHandle)
        topRow.addView(statusLabel)
        topRow.addView(miniBtn)
        topRow.addView(closeBtn)

        val row1 = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
        }
        val row2 = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, 0)
        }

        playStopBtn = smallButton("▶", Color.rgb(46, 125, 50)) {
            if (service.isRunning()) {
                service.stopMacro()
            } else {
                service.startMacro()
            }
        }

        editMarkersBtn = smallButton("✎", Color.rgb(69, 90, 100)) {
            if (service.isRunning()) {
                Toast.makeText(service, "Najpierw zatrzymaj makro.", Toast.LENGTH_SHORT).show()
                return@smallButton
            }
            markersVisible = !markersVisible
            if (markersVisible) {
                rebuildMarkers()
            } else {
                hideCalibrationBar()
                removeMarkers()
            }
            updateStatus(if (markersVisible) "Edycja" else "Gotowe", false)
        }

        val addMainBtn = smallButton("+1", Color.rgb(0, 137, 123)) {
            if (service.isRunning()) return@smallButton
            addStepFromOverlay(isCondition = false, stepType = StepType.TAP)
        }

        val addDragBtn = smallButton("+D", Color.rgb(106, 27, 154)) {
            if (service.isRunning()) return@smallButton
            addStepFromOverlay(isCondition = false, stepType = StepType.DRAG)
        }

        val addCondBtn = smallButton("+M", Color.rgb(245, 124, 0)) {
            if (service.isRunning()) return@smallButton
            addStepFromOverlay(isCondition = true, stepType = StepType.TAP)
        }

        val sampleBtn = smallButton("◎", Color.rgb(21, 101, 192)) {
            if (service.isRunning()) {
                Toast.makeText(service, "Najpierw zatrzymaj makro.", Toast.LENGTH_SHORT).show()
                return@smallButton
            }
            handleManaButton()
        }

        val testTextBtn = smallButton("T", Color.rgb(173, 20, 87)) {
            if (service.isRunning()) {
                Toast.makeText(service, "Najpierw zatrzymaj makro.", Toast.LENGTH_SHORT).show()
                return@smallButton
            }
            runTextTest()
        }

        val fishBtn = smallButton("F", Color.rgb(0, 131, 143)) {
            if (service.isRunning()) {
                Toast.makeText(service, "Najpierw zatrzymaj makro.", Toast.LENGTH_SHORT).show()
                return@smallButton
            }
            handleFishingButton()
        }

        row1.addView(playStopBtn)
        row1.addView(editMarkersBtn)
        row1.addView(addMainBtn)
        row1.addView(addDragBtn)

        row2.addView(addCondBtn)
        row2.addView(sampleBtn)
        row2.addView(testTextBtn)
        row2.addView(fishBtn)

        root.addView(topRow)
        root.addView(row1)
        root.addView(row2)

        attachDragListener(dragHandle, root, barParams, onClick = null, onMoved = null)

        controlBar = root
        controlBarParams = barParams
        try {
            windowManager.addView(root, barParams)
        } catch (e: Exception) {
            controlBar = null
            controlBarParams = null
            Toast.makeText(service, "Brak uprawnienia do nakładki: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun addStepFromOverlay(isCondition: Boolean, stepType: StepType) {
        val macro = MacroStore.getActiveMacro(service)
        val (w, h) = getScreenSize()
        val list = if (isCondition) macro.condition.steps else macro.mainSteps
        if (isCondition) macro.condition.enabled = true
        val offsetIndex = list.size
        val shiftX = ((offsetIndex % 5) - 2) * dp(24)
        val shiftY = ((offsetIndex / 5) % 4) * dp(24)
        val sx = (w / 2f + shiftX).coerceIn(40f, w - 40f)
        val sy = (h / 2f + shiftY).coerceIn(40f, h - 40f)
        val ex = (sx + dp(60)).coerceIn(40f, w - 40f)
        val ey = (sy - dp(50)).coerceIn(40f, h - 40f)

        val defaultLabel = when {
            isCondition -> "Menu ${list.size + 1}"
            stepType == StepType.DRAG -> "Przeciągnij ${list.size + 1}"
            else -> "Krok ${list.size + 1}"
        }
        val newStep = TapStep(
            label = defaultLabel,
            type = stepType,
            x = sx,
            y = sy,
            endX = if (stepType == StepType.DRAG) ex else sx,
            endY = if (stepType == StepType.DRAG) ey else sy,
            delayMs = if (isCondition) 800L else 2000L,
            jitterMs = 150L,
            durationMs = if (stepType == StepType.DRAG) 350L else 80L
        )
        list.add(newStep)
        MacroStore.saveSingleMacro(service, macro)
        markersVisible = true
        rebuildMarkers()
        val prefix = when {
            isCondition -> "M"
            stepType == StepType.DRAG -> "D"
            else -> ""
        }
        updateStatus("Dodano $prefix${list.size}", false)
    }

    private fun rebuildMarkers() {
        removeMarkers()
        val macro = MacroStore.getActiveMacro(service)

        // 1. Warstwa bazowa: siatka FISH (pod pozostałymi markerami)
        if (macro.fishing.enabled) {
            addFishingGridOverlay(macro)
        }

        // 2. Linie łączące pary Drag & Drop
        val hasDragSteps = macro.mainSteps.any { it.type == StepType.DRAG } ||
            macro.condition.steps.any { it.type == StepType.DRAG }
        if (hasDragSteps) {
            val linesView = DragLinesOverlayView(service)
            val linesParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            try {
                windowManager.addView(linesView, linesParams)
                dragLinesView = linesView
            } catch (_: Exception) {
            }
        }

        // 3. Ramki analizy obrazu (TXT, MANA)
        if (macro.textAlert.enabled) {
            addTextAlertMarker(macro)
        }
        if (macro.condition.enabled && macro.condition.triggerMode != ManaTriggerMode.COLOR_ONLY) {
            addManaOcrFrameMarker(macro)
        }

        // 4. Uchwyt siatki i marker wędki (FISH)
        if (macro.fishing.enabled) {
            addFishingChip(macro)
            addRodMarker(macro)
        }

        // 5. Główna sekwencja
        macro.mainSteps.forEachIndexed { index, step ->
            if (step.type == StepType.DRAG) {
                addDragStepMarkers(
                    step = step,
                    startBadge = "${index + 1}S",
                    endBadge = "${index + 1}E",
                    startColor = Color.argb(195, 106, 27, 154),
                    endColor = Color.argb(195, 156, 39, 176),
                    lineColor = Color.rgb(206, 147, 216),
                    isCondition = false,
                    displayIndex = "${index + 1}"
                )
            } else {
                addTapMarker(
                    badgeText = "${index + 1}",
                    fillColor = Color.argb(185, 0, 137, 123),
                    strokeColor = Color.WHITE,
                    stepX = step.x,
                    stepY = step.y,
                    onMoved = { cx, cy ->
                        val fresh = MacroStore.getActiveMacro(service)
                        fresh.mainSteps.firstOrNull { it.id == step.id }?.let {
                            it.x = cx
                            it.y = cy
                            MacroStore.saveSingleMacro(service, fresh)
                        }
                        updateStatus("#${index + 1}: ${cx.toInt()},${cy.toInt()}", false)
                    },
                    onTap = {
                        val fresh = MacroStore.getActiveMacro(service)
                        val target = fresh.mainSteps.firstOrNull { it.id == step.id } ?: return@addTapMarker
                        showEditStepDialog(fresh, target, isCondition = false)
                    }
                )
            }
        }

        // 6. Kroki warunkowe + pipeta koloru
        if (macro.condition.enabled || macro.condition.steps.isNotEmpty()) {
            macro.condition.steps.forEachIndexed { index, step ->
                if (step.type == StepType.DRAG) {
                    addDragStepMarkers(
                        step = step,
                        startBadge = "M${index + 1}S",
                        endBadge = "M${index + 1}E",
                        startColor = Color.argb(195, 230, 81, 0),
                        endColor = Color.argb(195, 255, 152, 0),
                        lineColor = Color.rgb(255, 183, 77),
                        isCondition = true,
                        displayIndex = "M${index + 1}"
                    )
                } else {
                    addTapMarker(
                        badgeText = "M${index + 1}",
                        fillColor = Color.argb(185, 245, 124, 0),
                        strokeColor = Color.WHITE,
                        stepX = step.x,
                        stepY = step.y,
                        onMoved = { cx, cy ->
                            val fresh = MacroStore.getActiveMacro(service)
                            fresh.condition.steps.firstOrNull { it.id == step.id }?.let {
                                it.x = cx
                                it.y = cy
                                MacroStore.saveSingleMacro(service, fresh)
                            }
                            updateStatus("M${index + 1}: ${cx.toInt()},${cy.toInt()}", false)
                        },
                        onTap = {
                            val fresh = MacroStore.getActiveMacro(service)
                            val target = fresh.condition.steps.firstOrNull { it.id == step.id }
                                ?: return@addTapMarker
                            showEditStepDialog(fresh, target, isCondition = true)
                        }
                    )
                }
            }

            if (macro.condition.triggerMode == ManaTriggerMode.COLOR_ONLY ||
                macro.condition.triggerMode == ManaTriggerMode.COLOR_OR_OCR
            ) {
                addConditionPickerMarker(macro)
            }
        }

        updateStatus("Edycja", false)
    }

    private fun addDragStepMarkers(
        step: TapStep,
        startBadge: String,
        endBadge: String,
        startColor: Int,
        endColor: Int,
        lineColor: Int,
        isCondition: Boolean,
        displayIndex: String
    ) {
        dragLinesView?.putSegment(step.id, step.x, step.y, step.endX, step.endY, lineColor)

        addTapMarker(
            badgeText = startBadge,
            fillColor = startColor,
            strokeColor = Color.WHITE,
            stepX = step.x,
            stepY = step.y,
            onDragLive = { cx, cy ->
                dragLinesView?.updateStart(step.id, cx, cy)
            },
            onMoved = { cx, cy ->
                val fresh = MacroStore.getActiveMacro(service)
                val list = if (isCondition) fresh.condition.steps else fresh.mainSteps
                list.firstOrNull { it.id == step.id }?.let {
                    it.x = cx
                    it.y = cy
                    MacroStore.saveSingleMacro(service, fresh)
                }
                dragLinesView?.updateStart(step.id, cx, cy)
                updateStatus("${displayIndex}S: ${cx.toInt()},${cy.toInt()}", false)
            },
            onTap = {
                val fresh = MacroStore.getActiveMacro(service)
                val list = if (isCondition) fresh.condition.steps else fresh.mainSteps
                val target = list.firstOrNull { it.id == step.id } ?: return@addTapMarker
                showEditStepDialog(fresh, target, isCondition = isCondition)
            }
        )

        addTapMarker(
            badgeText = endBadge,
            fillColor = endColor,
            strokeColor = Color.rgb(255, 235, 59),
            stepX = step.endX,
            stepY = step.endY,
            onDragLive = { cx, cy ->
                dragLinesView?.updateEnd(step.id, cx, cy)
            },
            onMoved = { cx, cy ->
                val fresh = MacroStore.getActiveMacro(service)
                val list = if (isCondition) fresh.condition.steps else fresh.mainSteps
                list.firstOrNull { it.id == step.id }?.let {
                    it.endX = cx
                    it.endY = cy
                    MacroStore.saveSingleMacro(service, fresh)
                }
                dragLinesView?.updateEnd(step.id, cx, cy)
                updateStatus("${displayIndex}E: ${cx.toInt()},${cy.toInt()}", false)
            },
            onTap = {
                val fresh = MacroStore.getActiveMacro(service)
                val list = if (isCondition) fresh.condition.steps else fresh.mainSteps
                val target = list.firstOrNull { it.id == step.id } ?: return@addTapMarker
                showEditStepDialog(fresh, target, isCondition = isCondition)
            }
        )
    }

    private fun addFishingGridOverlay(macro: Macro) {
        val fish = macro.fishing
        val gridW = (fish.cols.coerceIn(1, 30) * fish.cellWidth.coerceAtLeast(16f)).roundToInt()
        val gridH = (fish.rows.coerceIn(1, 30) * fish.cellHeight.coerceAtLeast(16f)).roundToInt()
        val gx = fish.originX.roundToInt()
        val gy = fish.originY.roundToInt()

        val view = FishingGridOverlayView(service).apply {
            updateData(fish, lastFishingScan)
            onCellToggle = { col, row ->
                val fresh = MacroStore.getActiveMacro(service)
                val key = FishingGridDetector.cellKey(col, row)
                val added = if (fresh.fishing.excludedCells.contains(key)) {
                    fresh.fishing.excludedCells.remove(key)
                    false
                } else {
                    fresh.fishing.excludedCells.add(key)
                    true
                }
                MacroStore.saveSingleMacro(service, fresh)
                updateData(fresh.fishing, lastFishingScan)
                val status = if (added) "X (${col + 1},${row + 1})" else "OK (${col + 1},${row + 1})"
                updateStatus(status, false)
            }
        }

        val params = baseParams(gridW, gridH, gx, gy)
        fishingGridView = view
        fishingGridParams = params
        try {
            windowManager.addView(view, params)
            view.post {
                if (!view.isAttachedToWindow) return@post
                val loc = IntArray(2)
                view.getLocationOnScreen(loc)
                val errX = gx - loc[0]
                val errY = gy - loc[1]
                if (abs(errX) > 1 || abs(errY) > 1) {
                    params.x += errX
                    params.y += errY
                    try {
                        windowManager.updateViewLayout(view, params)
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (_: Exception) {
            fishingGridView = null
            fishingGridParams = null
        }
    }

    private fun addFishingChip(macro: Macro) {
        val fish = macro.fishing
        val chip = TextView(service).apply {
            text = "FISH ${fish.cols}×${fish.rows} ⚙"
            setTextColor(Color.WHITE)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = roundedBg(Color.argb(225, 0, 131, 143), 8, Color.WHITE)
        }

        val chipX = fish.originX.roundToInt().coerceAtLeast(dp(4))
        val chipY = (fish.originY.roundToInt() - dp(30)).coerceAtLeast(dp(4))
        val params = baseParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            chipX,
            chipY
        )

        var dragOriginStartX = fish.originX
        var dragOriginStartY = fish.originY
        var dragChipStartX = chipX
        var dragChipStartY = chipY

        chip.setOnTouchListener(object : View.OnTouchListener {
            private var startRawX = 0f
            private var startRawY = 0f
            private var moved = false

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        val fresh = MacroStore.getActiveMacro(service)
                        dragOriginStartX = fresh.fishing.originX
                        dragOriginStartY = fresh.fishing.originY
                        dragChipStartX = params.x
                        dragChipStartY = params.y
                        startRawX = event.rawX
                        startRawY = event.rawY
                        moved = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - startRawX
                        val dy = event.rawY - startRawY
                        if (abs(dx) > 8f || abs(dy) > 8f) moved = true
                        if (moved) {
                            val newOriginX = (dragOriginStartX + dx).coerceAtLeast(0f)
                            val newOriginY = (dragOriginStartY + dy).coerceAtLeast(0f)
                            params.x = dragChipStartX + dx.roundToInt()
                            params.y = dragChipStartY + dy.roundToInt()
                            if (chip.isAttachedToWindow) {
                                try {
                                    windowManager.updateViewLayout(chip, params)
                                } catch (_: Exception) {
                                }
                            }
                            fishingGridParams?.let { gp ->
                                gp.x = newOriginX.roundToInt()
                                gp.y = newOriginY.roundToInt()
                                fishingGridView?.let { gv ->
                                    if (gv.isAttachedToWindow) {
                                        try {
                                            windowManager.updateViewLayout(gv, gp)
                                        } catch (_: Exception) {
                                        }
                                    }
                                }
                            }
                            updateStatus("FISH: ${newOriginX.toInt()},${newOriginY.toInt()}", false)
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (moved) {
                            val loc = IntArray(2)
                            val gv = fishingGridView
                            val fresh = MacroStore.getActiveMacro(service)
                            if (gv != null && gv.isAttachedToWindow) {
                                gv.getLocationOnScreen(loc)
                                fresh.fishing.originX = loc[0].toFloat().coerceAtLeast(0f)
                                fresh.fishing.originY = loc[1].toFloat().coerceAtLeast(0f)
                            } else {
                                val dx = event.rawX - startRawX
                                val dy = event.rawY - startRawY
                                fresh.fishing.originX = (dragOriginStartX + dx).coerceAtLeast(0f)
                                fresh.fishing.originY = (dragOriginStartY + dy).coerceAtLeast(0f)
                            }
                            MacroStore.saveSingleMacro(service, fresh)
                            fishingGridView?.updateData(fresh.fishing, lastFishingScan)
                        } else {
                            if (calibrationVisible) {
                                hideCalibrationBar()
                            } else {
                                showCalibrationBar()
                            }
                        }
                        return true
                    }
                }
                return false
            }
        })

        fishingChipView = chip
        fishingChipParams = params
        try {
            windowManager.addView(chip, params)
        } catch (_: Exception) {
            fishingChipView = null
            fishingChipParams = null
        }
    }

    private fun addRodMarker(macro: Macro) {
        val fish = macro.fishing
        addTapMarker(
            badgeText = "ROD",
            fillColor = Color.argb(200, 0, 131, 143),
            strokeColor = Color.rgb(128, 222, 234),
            stepX = fish.rodX,
            stepY = fish.rodY,
            sizeDp = 46,
            onMoved = { cx, cy ->
                val fresh = MacroStore.getActiveMacro(service)
                fresh.fishing.rodX = cx
                fresh.fishing.rodY = cy
                MacroStore.saveSingleMacro(service, fresh)
                updateStatus("ROD: ${cx.toInt()},${cy.toInt()}", false)
            },
            onTap = {
                val fresh = MacroStore.getActiveMacro(service)
                showEditFishingDialog(fresh)
            }
        )
    }

    private fun showCalibrationBar() {
        hideCalibrationBar()
        val (_, h) = getScreenSize()
        val root = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(Color.argb(235, 22, 28, 34), 10, Color.rgb(0, 188, 212))
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }

        val header = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val handle = TextView(service).apply {
            text = "⋮⋮ Kalibracja FISH "
            setTextColor(Color.rgb(128, 222, 234))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val stepBtn = calButton("${calibrationStepPx.toInt()}px", Color.rgb(69, 90, 100)) { }
        stepBtn.setOnClickListener {
            calibrationStepPx = when (calibrationStepPx) {
                1f -> 2f
                2f -> 5f
                5f -> 10f
                else -> 1f
            }
            stepBtn.text = "${calibrationStepPx.toInt()}px"
        }
        val closeBtn = calButton("✕", Color.rgb(97, 97, 97)) { hideCalibrationBar() }
        header.addView(handle)
        header.addView(stepBtn)
        header.addView(closeBtn)

        val rowMove = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, 0)
        }
        rowMove.addView(calButton("◀ X", Color.rgb(55, 71, 79)) { nudgeFishing(dx = -calibrationStepPx) })
        rowMove.addView(calButton("X ▶", Color.rgb(55, 71, 79)) { nudgeFishing(dx = calibrationStepPx) })
        rowMove.addView(calButton("▲ Y", Color.rgb(55, 71, 79)) { nudgeFishing(dy = -calibrationStepPx) })
        rowMove.addView(calButton("Y ▼", Color.rgb(55, 71, 79)) { nudgeFishing(dy = calibrationStepPx) })

        val rowSize = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(3), 0, 0)
        }
        rowSize.addView(calButton("W-", Color.rgb(0, 105, 92)) { nudgeFishing(dw = -calibrationStepPx) })
        rowSize.addView(calButton("W+", Color.rgb(0, 105, 92)) { nudgeFishing(dw = calibrationStepPx) })
        rowSize.addView(calButton("H-", Color.rgb(0, 105, 92)) { nudgeFishing(dh = -calibrationStepPx) })
        rowSize.addView(calButton("H+", Color.rgb(0, 105, 92)) { nudgeFishing(dh = calibrationStepPx) })

        val rowCount = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(3), 0, 0)
        }
        rowCount.addView(calButton("K-", Color.rgb(21, 101, 192)) { nudgeFishing(dCols = -1) })
        rowCount.addView(calButton("K+", Color.rgb(21, 101, 192)) { nudgeFishing(dCols = 1) })
        rowCount.addView(calButton("R-", Color.rgb(21, 101, 192)) { nudgeFishing(dRows = -1) })
        rowCount.addView(calButton("R+", Color.rgb(21, 101, 192)) { nudgeFishing(dRows = 1) })

        val rowActions = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, 0)
        }
        rowActions.addView(calButton("Skan", Color.rgb(46, 125, 50)) { runFishingScanTest() })
        rowActions.addView(calButton("Opcje", Color.rgb(0, 131, 143)) {
            showEditFishingDialog(MacroStore.getActiveMacro(service))
        })
        rowActions.addView(calButton("Czyść X", Color.rgb(183, 28, 28)) {
            val fresh = MacroStore.getActiveMacro(service)
            fresh.fishing.excludedCells.clear()
            MacroStore.saveSingleMacro(service, fresh)
            fishingGridView?.updateData(fresh.fishing, lastFishingScan)
            updateStatus("Wyczyszczono X", false)
        })

        root.addView(header)
        root.addView(rowMove)
        root.addView(rowSize)
        root.addView(rowCount)
        root.addView(rowActions)

        val params = baseParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            dp(16),
            (h - dp(210)).coerceAtLeast(dp(120))
        )
        attachDragListener(handle, root, params, onClick = null, onMoved = null)

        calibrationBar = root
        calibrationBarParams = params
        calibrationVisible = true
        try {
            windowManager.addView(root, params)
        } catch (_: Exception) {
            calibrationBar = null
            calibrationBarParams = null
            calibrationVisible = false
        }
    }

    private fun hideCalibrationBar() {
        calibrationBar?.let { safeRemoveView(it) }
        calibrationBar = null
        calibrationBarParams = null
        calibrationVisible = false
    }

    private fun nudgeFishing(
        dx: Float = 0f,
        dy: Float = 0f,
        dw: Float = 0f,
        dh: Float = 0f,
        dCols: Int = 0,
        dRows: Int = 0
    ) {
        val fresh = MacroStore.getActiveMacro(service)
        val f = fresh.fishing
        f.originX = (f.originX + dx).coerceAtLeast(0f)
        f.originY = (f.originY + dy).coerceAtLeast(0f)
        f.cellWidth = (f.cellWidth + dw).coerceIn(16f, 600f)
        f.cellHeight = (f.cellHeight + dh).coerceIn(16f, 600f)
        f.cols = (f.cols + dCols).coerceIn(1, 30)
        f.rows = (f.rows + dRows).coerceIn(1, 30)
        MacroStore.saveSingleMacro(service, fresh)

        if (dw == 0f && dh == 0f && dCols == 0 && dRows == 0 && fishingGridView != null) {
            fishingGridParams?.let { gp ->
                gp.x = f.originX.roundToInt()
                gp.y = f.originY.roundToInt()
                try {
                    windowManager.updateViewLayout(fishingGridView, gp)
                } catch (_: Exception) {
                }
            }
            fishingChipParams?.let { cp ->
                cp.x = f.originX.roundToInt().coerceAtLeast(dp(4))
                cp.y = (f.originY.roundToInt() - dp(30)).coerceAtLeast(dp(4))
                fishingChipView?.let { cv ->
                    try {
                        windowManager.updateViewLayout(cv, cp)
                    } catch (_: Exception) {
                    }
                }
            }
            fishingGridView?.updateData(f, lastFishingScan)
        } else {
            markersVisible = true
            rebuildMarkers()
        }
        updateStatus(
            "${f.cols}×${f.rows} (${f.cellWidth.toInt()}×${f.cellHeight.toInt()})",
            false
        )
    }

    private fun addTextAlertMarker(macro: Macro) {
        val alert = macro.textAlert
        val (w, h) = getScreenSize()
        val boxW = ((alert.rightRatio - alert.leftRatio) * w).roundToInt().coerceAtLeast(dp(60))
        val boxH = ((alert.bottomRatio - alert.topRatio) * h).roundToInt().coerceAtLeast(dp(36))
        val boxX = (alert.leftRatio * w).roundToInt()
        val boxY = (alert.topRatio * h).roundToInt()

        val container = FrameLayout(service).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(6).toFloat()
                setColor(Color.argb(30, 229, 57, 53))
                setStroke(dp(2), Color.rgb(229, 57, 53), dp(6).toFloat(), dp(4).toFloat())
            }
        }

        val label = TextView(service).apply {
            text = if (alert.keywords.isBlank()) "TXT (czerw.)" else "TXT: ${alert.keywords.take(18)}"
            setTextColor(Color.WHITE)
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), dp(1), dp(4), dp(1))
            background = roundedBg(Color.argb(190, 198, 40, 40), 4)
        }
        container.addView(
            label,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply { setMargins(dp(2), dp(2), 0, 0) }
        )

        val params = baseParams(boxW, boxH, boxX, boxY)
        attachDragListener(
            touchView = container,
            rootView = container,
            params = params,
            onClick = { showEditTextAlertDialog(MacroStore.getActiveMacro(service)) },
            onMoved = {
                val loc = IntArray(2)
                container.getLocationOnScreen(loc)
                val fresh = MacroStore.getActiveMacro(service)
                val (sw, sh) = getScreenSize()
                val widthRatio = (container.width.toFloat() / sw.toFloat()).coerceIn(0.05f, 1f)
                val heightRatio = (container.height.toFloat() / sh.toFloat()).coerceIn(0.03f, 1f)
                val newLeft = (loc[0].toFloat() / sw.toFloat()).coerceIn(0f, 1f - widthRatio)
                val newTop = (loc[1].toFloat() / sh.toFloat()).coerceIn(0f, 1f - heightRatio)
                fresh.textAlert.leftRatio = newLeft
                fresh.textAlert.topRatio = newTop
                fresh.textAlert.rightRatio = (newLeft + widthRatio).coerceAtMost(1f)
                fresh.textAlert.bottomRatio = (newTop + heightRatio).coerceAtMost(1f)
                MacroStore.saveSingleMacro(service, fresh)
                updateStatus("TXT ${(newTop * 100).toInt()}–${((newTop + heightRatio) * 100).toInt()}%", false)
            }
        )

        addMarkerView(container, params, boxX + boxW / 2f, boxY + boxH / 2f)
    }

    private fun addManaOcrFrameMarker(macro: Macro) {
        val cond = macro.condition
        val (w, h) = getScreenSize()
        val boxW = ((cond.manaRightRatio - cond.manaLeftRatio) * w).roundToInt().coerceAtLeast(dp(60))
        val boxH = ((cond.manaBottomRatio - cond.manaTopRatio) * h).roundToInt().coerceAtLeast(dp(24))
        val boxX = (cond.manaLeftRatio * w).roundToInt()
        val boxY = (cond.manaTopRatio * h).roundToInt()

        val container = FrameLayout(service).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(5).toFloat()
                setColor(Color.argb(32, 33, 150, 243))
                setStroke(dp(2), Color.rgb(33, 150, 243), dp(5).toFloat(), dp(3).toFloat())
            }
        }

        val thresholdLabel = when (cond.triggerMode) {
            ManaTriggerMode.OCR_PERCENT -> "MANA >= ${cond.manaMinPercent}%"
            else -> "MANA >= ${cond.manaMinValue}"
        }
        val label = TextView(service).apply {
            text = thresholdLabel
            setTextColor(Color.WHITE)
            textSize = 9f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), dp(1), dp(4), dp(1))
            background = roundedBg(Color.argb(200, 21, 101, 192), 4)
        }
        container.addView(
            label,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply { setMargins(dp(2), dp(1), 0, 0) }
        )

        val params = baseParams(boxW, boxH, boxX, boxY)
        attachDragListener(
            touchView = container,
            rootView = container,
            params = params,
            onClick = { showEditConditionDialog(MacroStore.getActiveMacro(service)) },
            onMoved = {
                val loc = IntArray(2)
                container.getLocationOnScreen(loc)
                val fresh = MacroStore.getActiveMacro(service)
                val (sw, sh) = getScreenSize()
                val widthRatio = (container.width.toFloat() / sw.toFloat()).coerceIn(0.05f, 1f)
                val heightRatio = (container.height.toFloat() / sh.toFloat()).coerceIn(0.02f, 1f)
                val newLeft = (loc[0].toFloat() / sw.toFloat()).coerceIn(0f, 1f - widthRatio)
                val newTop = (loc[1].toFloat() / sh.toFloat()).coerceIn(0f, 1f - heightRatio)
                fresh.condition.manaLeftRatio = newLeft
                fresh.condition.manaTopRatio = newTop
                fresh.condition.manaRightRatio = (newLeft + widthRatio).coerceAtMost(1f)
                fresh.condition.manaBottomRatio = (newTop + heightRatio).coerceAtMost(1f)
                MacroStore.saveSingleMacro(service, fresh)
                updateStatus("MANA ${(newLeft * 100).toInt()}–${((newLeft + widthRatio) * 100).toInt()}%", false)
            }
        )

        addMarkerView(container, params, boxX + boxW / 2f, boxY + boxH / 2f)
    }

    private fun addTapMarker(
        badgeText: String,
        fillColor: Int,
        strokeColor: Int,
        stepX: Float,
        stepY: Float,
        sizeDp: Int = 44,
        onDragLive: ((Float, Float) -> Unit)? = null,
        onMoved: (Float, Float) -> Unit,
        onTap: () -> Unit
    ) {
        val sizePx = dp(sizeDp)
        val container = FrameLayout(service).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(fillColor)
                setStroke(dp(2), strokeColor)
            }
        }

        val label = TextView(service).apply {
            text = badgeText
            setTextColor(Color.WHITE)
            textSize = if (badgeText.length >= 4) 9f else 11f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            translationY = (-dp(10)).toFloat()
        }
        container.addView(
            label,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        val centerDot = View(service).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(255, 235, 59))
            }
        }
        container.addView(centerDot, FrameLayout.LayoutParams(dp(5), dp(5), Gravity.CENTER))

        val params = baseParams(sizePx, sizePx, (stepX - sizePx / 2f).toInt(), (stepY - sizePx / 2f).toInt())
        attachDragListener(
            touchView = container,
            rootView = container,
            params = params,
            onClick = onTap,
            onDragLive = if (onDragLive != null) {
                {
                    val loc = IntArray(2)
                    container.getLocationOnScreen(loc)
                    onDragLive(loc[0] + container.width / 2f, loc[1] + container.height / 2f)
                }
            } else {
                null
            },
            onMoved = {
                val loc = IntArray(2)
                container.getLocationOnScreen(loc)
                onMoved(loc[0] + container.width / 2f, loc[1] + container.height / 2f)
            }
        )

        addMarkerView(container, params, stepX, stepY)
    }

    private fun addConditionPickerMarker(macro: Macro) {
        val sizePx = dp(48)
        val c = macro.condition.targetColor
        val container = FrameLayout(service).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8).toFloat()
                setColor(Color.argb(35, Color.red(c), Color.green(c), Color.blue(c)))
                setStroke(dp(3), c)
            }
        }

        val label = TextView(service).apply {
            text = "◎"
            setTextColor(Color.WHITE)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            translationY = (-dp(14)).toFloat()
        }
        container.addView(
            label,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        val centerDot = View(service).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.RED)
                setStroke(dp(1), Color.WHITE)
            }
        }
        container.addView(centerDot, FrameLayout.LayoutParams(dp(5), dp(5), Gravity.CENTER))

        val params = baseParams(
            sizePx,
            sizePx,
            (macro.condition.x - sizePx / 2f).toInt(),
            (macro.condition.y - sizePx / 2f).toInt()
        )
        attachDragListener(
            touchView = container,
            rootView = container,
            params = params,
            onClick = { showEditConditionDialog(MacroStore.getActiveMacro(service)) },
            onMoved = {
                val loc = IntArray(2)
                container.getLocationOnScreen(loc)
                val cx = loc[0] + container.width / 2f
                val cy = loc[1] + container.height / 2f
                val fresh = MacroStore.getActiveMacro(service)
                fresh.condition.x = cx
                fresh.condition.y = cy
                MacroStore.saveSingleMacro(service, fresh)
                updateStatus("◎: ${cx.toInt()},${cy.toInt()}", false)
            }
        )

        addMarkerView(container, params, macro.condition.x, macro.condition.y)
    }

    private fun addMarkerView(
        view: View,
        params: WindowManager.LayoutParams,
        targetCenterX: Float,
        targetCenterY: Float
    ) {
        try {
            windowManager.addView(view, params)
            markerViews.add(view)
            view.post {
                if (!view.isAttachedToWindow) return@post
                val loc = IntArray(2)
                view.getLocationOnScreen(loc)
                val errX = (targetCenterX - (loc[0] + view.width / 2f)).toInt()
                val errY = (targetCenterY - (loc[1] + view.height / 2f)).toInt()
                if (abs(errX) > 1 || abs(errY) > 1) {
                    params.x += errX
                    params.y += errY
                    try {
                        windowManager.updateViewLayout(view, params)
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun handleManaButton() {
        val macro = MacroStore.getActiveMacro(service)
        if (!macro.condition.enabled) {
            macro.condition.enabled = true
            MacroStore.saveSingleMacro(service, macro)
            markersVisible = true
            rebuildMarkers()
            Toast.makeText(
                service,
                "Włączono warunek many. Ustaw ◎ lub ramkę MANA i kliknij przycisk ◎ ponownie.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        when (macro.condition.triggerMode) {
            ManaTriggerMode.OCR_VALUE, ManaTriggerMode.OCR_PERCENT -> runManaOcrTest()
            else -> sampleConditionColor()
        }
    }

    private fun handleFishingButton() {
        val macro = MacroStore.getActiveMacro(service)
        if (!macro.fishing.enabled) {
            macro.fishing.enabled = true
            MacroStore.saveSingleMacro(service, macro)
            markersVisible = true
            rebuildMarkers()
            showCalibrationBar()
            Toast.makeText(
                service,
                "Włączono siatkę FISH. Dopasuj kratki do podłogi i kliknij Skan lub F.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        runFishingScanTest()
    }

    private fun setOverlaysVisibility(visible: Boolean) {
        val state = if (visible) View.VISIBLE else View.INVISIBLE
        controlBar?.visibility = state
        miniButton?.visibility = state
        calibrationBar?.visibility = state
        dragLinesView?.visibility = state
        fishingGridView?.visibility = state
        fishingChipView?.visibility = state
        markerViews.forEach { it.visibility = state }
    }

    private fun sampleConditionColor() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Toast.makeText(service, "Odczyt koloru wymaga Androida 11+.", Toast.LENGTH_LONG).show()
            return
        }
        val macro = MacroStore.getActiveMacro(service)
        val sampleX = macro.condition.x
        val sampleY = macro.condition.y

        setOverlaysVisibility(false)
        handler.postDelayed({
            service.takePixelColor(sampleX, sampleY) { color, error ->
                setOverlaysVisibility(true)
                if (color != null) {
                    val fresh = MacroStore.getActiveMacro(service)
                    fresh.condition.targetColor = color
                    MacroStore.saveSingleMacro(service, fresh)
                    if (markersVisible) rebuildMarkers()
                    val hex = ColorUtils.toHex(color)
                    updateStatus(hex, false)
                    Toast.makeText(service, "Zapisano kolor many: $hex", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(service, "Błąd zrzutu: $error", Toast.LENGTH_SHORT).show()
                }
            }
        }, 200L)
    }

    private fun runManaOcrTest() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Toast.makeText(service, "OCR many wymaga Androida 11+.", Toast.LENGTH_LONG).show()
            return
        }
        setOverlaysVisibility(false)
        handler.postDelayed({
            service.testManaOcrNow { result, error ->
                setOverlaysVisibility(true)
                val msg = if (result != null) {
                    val parsed = if (result.valid) {
                        "${result.current} / ${result.max} (${result.percent}%)"
                    } else {
                        "Nie rozpoznano pary obecna / maks"
                    }
                    val raw = result.rawText.ifBlank { "(pusty odczyt)" }
                    "Wynik OCR: $parsed\n\nSurowy tekst:\n$raw"
                } else {
                    "Błąd testu: $error"
                }
                showOverlayMessage("Test OCR many", msg)
            }
        }, 200L)
    }

    private fun runTextTest() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Toast.makeText(service, "Wykrywanie tekstu wymaga Androida 11+.", Toast.LENGTH_LONG).show()
            return
        }
        setOverlaysVisibility(false)
        handler.postDelayed({
            service.testTextAlertNow { result, error ->
                setOverlaysVisibility(true)
                val msg = if (result != null) {
                    val ocr = result.detectedText.ifBlank { "(brak odczytanego tekstu)" }
                    val hit = if (result.triggered) "TAK (${result.matchedKeyword ?: "czerwony kolor"})" else "NIE"
                    "Czerwone piksele: ${result.redPixelCount}\n\n" +
                        "Odczytany tekst OCR:\n$ocr\n\n" +
                        "Spełnia warunek: $hit"
                } else {
                    "Błąd testu: $error"
                }
                showOverlayMessage("Test wykrywania tekstu (TXT)", msg)
            }
        }, 200L)
    }

    private fun runFishingScanTest() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Toast.makeText(service, "Wykrywanie wody wymaga Androida 11+.", Toast.LENGTH_LONG).show()
            return
        }
        setOverlaysVisibility(false)
        handler.postDelayed({
            service.testFishingScanNow { result, error ->
                setOverlaysVisibility(true)
                if (result != null) {
                    lastFishingScan = result
                    markersVisible = true
                    rebuildMarkers()
                    updateStatus("Woda: ${result.waterCount}", false)
                    Toast.makeText(
                        service,
                        "Wykryto ${result.waterCount} pól wody (wykluczonych X: ${result.excludedCount}).",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(service, "Błąd skanu: $error", Toast.LENGTH_SHORT).show()
                }
            }
        }, 200L)
    }

    private fun showOverlayMessage(title: String, msg: String) {
        try {
            val dialog = AlertDialog.Builder(service, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .create()
            dialog.window?.setType(overlayType)
            dialog.show()
        } catch (_: Exception) {
            Toast.makeText(service, msg, Toast.LENGTH_LONG).show()
        }
    }

    private fun showEditStepDialog(macro: Macro, step: TapStep, isCondition: Boolean) {
        val layout = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }

        val typeGroup = RadioGroup(service).apply {
            orientation = RadioGroup.HORIZONTAL
        }
        val tapRadio = RadioButton(service).apply { text = "Kliknięcie" }
        val dragRadio = RadioButton(service).apply { text = "Drag & Drop" }
        typeGroup.addView(tapRadio)
        typeGroup.addView(dragRadio)
        if (step.type == StepType.DRAG) dragRadio.isChecked = true else tapRadio.isChecked = true
        layout.addView(typeGroup)

        val labelInput = labeledInput(layout, "Nazwa kroku", step.label, InputType.TYPE_CLASS_TEXT)
        val delayInput = labeledInput(
            layout,
            "Opóźnienie po kroku (ms)",
            step.delayMs.toString(),
            InputType.TYPE_CLASS_NUMBER
        )
        val jitterInput = labeledInput(
            layout,
            "Losowy rozrzut ± (ms)",
            step.jitterMs.toString(),
            InputType.TYPE_CLASS_NUMBER
        )
        val durationInput = labeledInput(
            layout,
            "Czas przytrzymania / przesunięcia (ms)",
            step.durationMs.toString(),
            InputType.TYPE_CLASS_NUMBER
        )

        val scroll = ScrollView(service).apply { addView(layout) }
        try {
            val dialog = AlertDialog.Builder(service, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle(if (isCondition) "Krok warunkowy (mana)" else "Krok główny")
                .setView(scroll)
                .setPositiveButton("Zapisz") { _, _ ->
                    val fresh = MacroStore.getActiveMacro(service)
                    val list = if (isCondition) fresh.condition.steps else fresh.mainSteps
                    val target = list.firstOrNull { it.id == step.id } ?: return@setPositiveButton
                    val newType = if (dragRadio.isChecked) StepType.DRAG else StepType.TAP
                    if (newType == StepType.DRAG && target.type != StepType.DRAG &&
                        target.endX == target.x && target.endY == target.y
                    ) {
                        target.endX = target.x + dp(55)
                        target.endY = (target.y - dp(45)).coerceAtLeast(40f)
                    }
                    target.type = newType
                    target.label = labelInput.text.toString().trim().ifBlank { target.label }
                    target.delayMs = delayInput.text.toString().toLongOrNull()?.coerceAtLeast(0L) ?: target.delayMs
                    target.jitterMs = jitterInput.text.toString().toLongOrNull()?.coerceAtLeast(0L) ?: target.jitterMs
                    val maxDur = if (newType == StepType.DRAG) 5000L else 1000L
                    target.durationMs = durationInput.text.toString().toLongOrNull()?.coerceIn(20L, maxDur)
                        ?: target.durationMs
                    MacroStore.saveSingleMacro(service, fresh)
                    if (markersVisible) rebuildMarkers()
                }
                .setNeutralButton("Usuń") { _, _ ->
                    val fresh = MacroStore.getActiveMacro(service)
                    val list = if (isCondition) fresh.condition.steps else fresh.mainSteps
                    list.removeAll { it.id == step.id }
                    MacroStore.saveSingleMacro(service, fresh)
                    if (markersVisible) rebuildMarkers()
                }
                .setNegativeButton("Anuluj", null)
                .create()
            dialog.window?.setType(overlayType)
            dialog.show()
        } catch (_: Exception) {
        }
    }

    private fun showEditConditionDialog(macro: Macro) {
        val cond = macro.condition
        val layout = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }

        val enabledCheck = CheckBox(service).apply {
            text = "Włącz warunek many (Android 11+)"
            isChecked = cond.enabled
        }
        layout.addView(enabledCheck)

        layout.addView(TextView(service).apply {
            text = "Tryb wyzwalacza:"
            textSize = 12f
            setPadding(0, dp(6), 0, dp(2))
        })
        val modeGroup = RadioGroup(service)
        val rColor = RadioButton(service).apply { text = "Tylko kolor piksela (◎)" }
        val rOcrVal = RadioButton(service).apply { text = "OCR: obecna mana >= wartość" }
        val rOcrPct = RadioButton(service).apply { text = "OCR: mana >= procent (%)" }
        val rBoth = RadioButton(service).apply { text = "Kolor LUB OCR >= wartość" }
        modeGroup.addView(rColor)
        modeGroup.addView(rOcrVal)
        modeGroup.addView(rOcrPct)
        modeGroup.addView(rBoth)
        when (cond.triggerMode) {
            ManaTriggerMode.COLOR_ONLY -> rColor.isChecked = true
            ManaTriggerMode.OCR_VALUE -> rOcrVal.isChecked = true
            ManaTriggerMode.OCR_PERCENT -> rOcrPct.isChecked = true
            ManaTriggerMode.COLOR_OR_OCR -> rBoth.isChecked = true
        }
        layout.addView(modeGroup)

        val minValInput = labeledInput(layout, "Próg many (wartość, np. 400)", cond.manaMinValue.toString(), InputType.TYPE_CLASS_NUMBER)
        val minPctInput = labeledInput(layout, "Próg many (%, 1–100)", cond.manaMinPercent.toString(), InputType.TYPE_CLASS_NUMBER)
        val whiteInput = labeledInput(layout, "Min. jasność białych cyfr (100–250)", cond.minWhiteBrightness.toString(), InputType.TYPE_CLASS_NUMBER)
        val tolInput = labeledInput(layout, "Tolerancja koloru RGB (0–255)", cond.tolerance.toString(), InputType.TYPE_CLASS_NUMBER)
        val intervalInput = labeledInput(layout, "Sprawdzaj co (ms, min. 1000)", cond.checkIntervalMs.toString(), InputType.TYPE_CLASS_NUMBER)
        val cooldownInput = labeledInput(layout, "Cooldown po wykonaniu (ms)", cond.cooldownMs.toString(), InputType.TYPE_CLASS_NUMBER)
        val leftInput = labeledInput(layout, "Ramka MANA lewa (%)", (cond.manaLeftRatio * 100).roundToInt().toString(), InputType.TYPE_CLASS_NUMBER)
        val topInput = labeledInput(layout, "Ramka MANA górna (%)", (cond.manaTopRatio * 100).roundToInt().toString(), InputType.TYPE_CLASS_NUMBER)
        val rightInput = labeledInput(layout, "Ramka MANA prawa (%)", (cond.manaRightRatio * 100).roundToInt().toString(), InputType.TYPE_CLASS_NUMBER)
        val bottomInput = labeledInput(layout, "Ramka MANA dolna (%)", (cond.manaBottomRatio * 100).roundToInt().toString(), InputType.TYPE_CLASS_NUMBER)

        val resetCheck = CheckBox(service).apply {
            text = "Czekaj aż mana spadnie przed ponownym użyciem"
            isChecked = cond.waitForReset
        }
        val randCheck = CheckBox(service).apply {
            text = "Randomizuj kolejność kroków M"
            isChecked = cond.randomizeSteps
        }
        layout.addView(resetCheck)
        layout.addView(randCheck)

        val scroll = ScrollView(service).apply { addView(layout) }
        try {
            val dialog = AlertDialog.Builder(service, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("Warunek many (◎ / OCR)")
                .setView(scroll)
                .setPositiveButton("Zapisz") { _, _ ->
                    val fresh = MacroStore.getActiveMacro(service)
                    val c = fresh.condition
                    c.enabled = enabledCheck.isChecked
                    c.triggerMode = when {
                        rOcrVal.isChecked -> ManaTriggerMode.OCR_VALUE
                        rOcrPct.isChecked -> ManaTriggerMode.OCR_PERCENT
                        rBoth.isChecked -> ManaTriggerMode.COLOR_OR_OCR
                        else -> ManaTriggerMode.COLOR_ONLY
                    }
                    c.manaMinValue = minValInput.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: c.manaMinValue
                    c.manaMinPercent = minPctInput.text.toString().toIntOrNull()?.coerceIn(1, 100) ?: c.manaMinPercent
                    c.minWhiteBrightness = whiteInput.text.toString().toIntOrNull()?.coerceIn(100, 250) ?: c.minWhiteBrightness
                    c.tolerance = tolInput.text.toString().toIntOrNull()?.coerceIn(0, 255) ?: c.tolerance
                    c.checkIntervalMs = intervalInput.text.toString().toLongOrNull()?.coerceAtLeast(1000L) ?: c.checkIntervalMs
                    c.cooldownMs = cooldownInput.text.toString().toLongOrNull()?.coerceAtLeast(0L) ?: c.cooldownMs
                    c.waitForReset = resetCheck.isChecked
                    c.randomizeSteps = randCheck.isChecked

                    val newLeft = ((leftInput.text.toString().toFloatOrNull() ?: (c.manaLeftRatio * 100)) / 100f).coerceIn(0f, 0.90f)
                    val newTop = ((topInput.text.toString().toFloatOrNull() ?: (c.manaTopRatio * 100)) / 100f).coerceIn(0f, 0.94f)
                    val newRight = ((rightInput.text.toString().toFloatOrNull() ?: (c.manaRightRatio * 100)) / 100f).coerceIn(newLeft + 0.05f, 1f)
                    val newBottom = ((bottomInput.text.toString().toFloatOrNull() ?: (c.manaBottomRatio * 100)) / 100f).coerceIn(newTop + 0.02f, 1f)
                    c.manaLeftRatio = newLeft
                    c.manaTopRatio = newTop
                    c.manaRightRatio = newRight
                    c.manaBottomRatio = newBottom

                    MacroStore.saveSingleMacro(service, fresh)
                    if (markersVisible) rebuildMarkers()
                }
                .setNeutralButton("Test OCR") { _, _ ->
                    runManaOcrTest()
                }
                .setNegativeButton("Anuluj", null)
                .create()
            dialog.window?.setType(overlayType)
            dialog.show()
        } catch (_: Exception) {
        }
    }

    private fun showEditTextAlertDialog(macro: Macro) {
        val alert = macro.textAlert
        val layout = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }

        val enabledCheck = CheckBox(service).apply {
            text = "Włącz wykrywanie tekstu (Android 11+)"
            isChecked = alert.enabled
        }
        val redOnlyCheck = CheckBox(service).apply {
            text = "Szukaj tylko czerwonego tekstu"
            isChecked = alert.redOnly
        }
        val matchAllCheck = CheckBox(service).apply {
            text = "Wymagaj wszystkich słów (domyślnie: dowolne)"
            isChecked = alert.matchAll
        }
        val stopCheck = CheckBox(service).apply {
            text = "Zatrzymaj makro po wykryciu"
            isChecked = alert.stopMacro
        }
        val alarmCheck = CheckBox(service).apply {
            text = "Alarm dźwiękowy i wibracja"
            isChecked = alert.alarmSound
        }

        layout.addView(enabledCheck)
        layout.addView(redOnlyCheck)
        layout.addView(matchAllCheck)
        layout.addView(stopCheck)
        layout.addView(alarmCheck)

        val keywordsInput = labeledInput(
            layout,
            "Słowa kluczowe (po przecinku, puste = sam czerwony)",
            alert.keywords,
            InputType.TYPE_CLASS_TEXT
        )
        val minRedInput = labeledInput(layout, "Min. czerwonych pikseli w ramce", alert.minRedPixels.toString(), InputType.TYPE_CLASS_NUMBER)
        val intervalInput = labeledInput(layout, "Sprawdzaj co (ms, min. 1000)", alert.checkIntervalMs.toString(), InputType.TYPE_CLASS_NUMBER)
        val leftInput = labeledInput(layout, "Lewa krawędź (%)", (alert.leftRatio * 100).roundToInt().toString(), InputType.TYPE_CLASS_NUMBER)
        val topInput = labeledInput(layout, "Górna krawędź (%)", (alert.topRatio * 100).roundToInt().toString(), InputType.TYPE_CLASS_NUMBER)
        val rightInput = labeledInput(layout, "Prawa krawędź (%)", (alert.rightRatio * 100).roundToInt().toString(), InputType.TYPE_CLASS_NUMBER)
        val bottomInput = labeledInput(layout, "Dolna krawędź (%)", (alert.bottomRatio * 100).roundToInt().toString(), InputType.TYPE_CLASS_NUMBER)

        val scroll = ScrollView(service).apply { addView(layout) }
        try {
            val dialog = AlertDialog.Builder(service, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("Ramka wykrywania tekstu (TXT)")
                .setView(scroll)
                .setPositiveButton("Zapisz") { _, _ ->
                    val fresh = MacroStore.getActiveMacro(service)
                    val a = fresh.textAlert
                    a.enabled = enabledCheck.isChecked
                    a.redOnly = redOnlyCheck.isChecked
                    a.matchAll = matchAllCheck.isChecked
                    a.stopMacro = stopCheck.isChecked
                    a.alarmSound = alarmCheck.isChecked
                    a.keywords = keywordsInput.text.toString().trim()
                    a.minRedPixels = minRedInput.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: a.minRedPixels
                    a.checkIntervalMs = intervalInput.text.toString().toLongOrNull()?.coerceAtLeast(1000L) ?: a.checkIntervalMs

                    val newLeft = ((leftInput.text.toString().toFloatOrNull() ?: (a.leftRatio * 100)) / 100f).coerceIn(0f, 0.90f)
                    val newTop = ((topInput.text.toString().toFloatOrNull() ?: (a.topRatio * 100)) / 100f).coerceIn(0f, 0.94f)
                    val newRight = ((rightInput.text.toString().toFloatOrNull() ?: (a.rightRatio * 100)) / 100f).coerceIn(newLeft + 0.05f, 1f)
                    val newBottom = ((bottomInput.text.toString().toFloatOrNull() ?: (a.bottomRatio * 100)) / 100f).coerceIn(newTop + 0.03f, 1f)
                    a.leftRatio = newLeft
                    a.topRatio = newTop
                    a.rightRatio = newRight
                    a.bottomRatio = newBottom

                    MacroStore.saveSingleMacro(service, fresh)
                    if (markersVisible) rebuildMarkers()
                }
                .setNeutralButton("Testuj") { _, _ ->
                    runTextTest()
                }
                .setNegativeButton("Anuluj", null)
                .create()
            dialog.window?.setType(overlayType)
            dialog.show()
        } catch (_: Exception) {
        }
    }

    private fun showEditFishingDialog(macro: Macro) {
        val fish = macro.fishing
        val layout = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }

        val enabledCheck = CheckBox(service).apply {
            text = "Włącz wędkowanie na siatce FISH"
            isChecked = fish.enabled
        }
        val avoidLastCheck = CheckBox(service).apply {
            text = "Nie powtarzaj ostatniego pola"
            isChecked = fish.avoidLastTile
        }
        layout.addView(enabledCheck)
        layout.addView(avoidLastCheck)

        val modeGroup = RadioGroup(service)
        val rStandalone = RadioButton(service).apply { text = "Samodzielne łowienie" }
        val rInterleaved = RadioButton(service).apply { text = "Przeplatane (po cyklu głównym)" }
        modeGroup.addView(rStandalone)
        modeGroup.addView(rInterleaved)
        if (fish.mode == FishingMode.INTERLEAVED) rInterleaved.isChecked = true else rStandalone.isChecked = true
        layout.addView(modeGroup)

        val numDec = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        val originXInput = labeledInput(layout, "Początek siatki X (px)", fish.originX.toInt().toString(), numDec)
        val originYInput = labeledInput(layout, "Początek siatki Y (px)", fish.originY.toInt().toString(), numDec)
        val cellWInput = labeledInput(layout, "Szerokość kratki (px)", fish.cellWidth.toString(), numDec)
        val cellHInput = labeledInput(layout, "Wysokość kratki (px)", fish.cellHeight.toString(), numDec)
        val colsInput = labeledInput(layout, "Liczba kolumn (1–30)", fish.cols.toString(), InputType.TYPE_CLASS_NUMBER)
        val rowsInput = labeledInput(layout, "Liczba wierszy (1–30)", fish.rows.toString(), InputType.TYPE_CLASS_NUMBER)
        val minBlueInput = labeledInput(layout, "Min. % niebieskiego w kratce (5–100)", (fish.minBlueFraction * 100).roundToInt().toString(), InputType.TYPE_CLASS_NUMBER)
        val innerInput = labeledInput(layout, "Środek próbkowania (% kratki, 20–100)", (fish.innerSampleRatio * 100).roundToInt().toString(), InputType.TYPE_CLASS_NUMBER)
        val hueMinInput = labeledInput(layout, "Odcień HSV min (domyślnie 175)", fish.hueMin.toInt().toString(), numDec)
        val hueMaxInput = labeledInput(layout, "Odcień HSV max (domyślnie 250)", fish.hueMax.toInt().toString(), numDec)
        val rodDelayInput = labeledInput(layout, "Pauza wędka → woda (ms)", fish.rodToWaterDelayMs.toString(), InputType.TYPE_CLASS_NUMBER)
        val afterDelayInput = labeledInput(layout, "Pauza po rzucie (ms)", fish.afterCastDelayMs.toString(), InputType.TYPE_CLASS_NUMBER)
        val jitterInput = labeledInput(layout, "Losowy rozrzut czasu ± (ms)", fish.jitterMs.toString(), InputType.TYPE_CLASS_NUMBER)
        val offsetInput = labeledInput(layout, "Rozrzut wewnątrz kratki (%, 0–45)", (fish.tileRandomOffsetRatio * 100).roundToInt().toString(), InputType.TYPE_CLASS_NUMBER)
        val rescanInput = labeledInput(layout, "Ponowny skan wody co (ms)", fish.rescanIntervalMs.toString(), InputType.TYPE_CLASS_NUMBER)

        val scroll = ScrollView(service).apply { addView(layout) }
        try {
            val dialog = AlertDialog.Builder(service, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("Wędkowanie — siatka FISH")
                .setView(scroll)
                .setPositiveButton("Zapisz") { _, _ ->
                    val fresh = MacroStore.getActiveMacro(service)
                    val f = fresh.fishing
                    f.enabled = enabledCheck.isChecked
                    f.avoidLastTile = avoidLastCheck.isChecked
                    f.mode = if (rInterleaved.isChecked) FishingMode.INTERLEAVED else FishingMode.STANDALONE
                    f.originX = parseFloatOr(originXInput.text.toString(), f.originX).coerceAtLeast(0f)
                    f.originY = parseFloatOr(originYInput.text.toString(), f.originY).coerceAtLeast(0f)
                    f.cellWidth = parseFloatOr(cellWInput.text.toString(), f.cellWidth).coerceIn(16f, 600f)
                    f.cellHeight = parseFloatOr(cellHInput.text.toString(), f.cellHeight).coerceIn(16f, 600f)
                    f.cols = colsInput.text.toString().toIntOrNull()?.coerceIn(1, 30) ?: f.cols
                    f.rows = rowsInput.text.toString().toIntOrNull()?.coerceIn(1, 30) ?: f.rows
                    f.minBlueFraction = ((minBlueInput.text.toString().toFloatOrNull() ?: (f.minBlueFraction * 100)) / 100f).coerceIn(0.05f, 1f)
                    f.innerSampleRatio = ((innerInput.text.toString().toFloatOrNull() ?: (f.innerSampleRatio * 100)) / 100f).coerceIn(0.20f, 1f)
                    f.hueMin = parseFloatOr(hueMinInput.text.toString(), f.hueMin).coerceIn(0f, 360f)
                    f.hueMax = parseFloatOr(hueMaxInput.text.toString(), f.hueMax).coerceIn(0f, 360f)
                    f.rodToWaterDelayMs = rodDelayInput.text.toString().toLongOrNull()?.coerceAtLeast(50L) ?: f.rodToWaterDelayMs
                    f.afterCastDelayMs = afterDelayInput.text.toString().toLongOrNull()?.coerceAtLeast(100L) ?: f.afterCastDelayMs
                    f.jitterMs = jitterInput.text.toString().toLongOrNull()?.coerceAtLeast(0L) ?: f.jitterMs
                    f.tileRandomOffsetRatio = ((offsetInput.text.toString().toFloatOrNull() ?: (f.tileRandomOffsetRatio * 100)) / 100f).coerceIn(0f, 0.45f)
                    f.rescanIntervalMs = rescanInput.text.toString().toLongOrNull()?.coerceAtLeast(1000L) ?: f.rescanIntervalMs
                    MacroStore.saveSingleMacro(service, fresh)
                    if (markersVisible) rebuildMarkers()
                }
                .setNeutralButton("Kalibracja") { _, _ ->
                    markersVisible = true
                    rebuildMarkers()
                    showCalibrationBar()
                }
                .setNegativeButton("Anuluj", null)
                .create()
            dialog.window?.setType(overlayType)
            dialog.show()
        } catch (_: Exception) {
        }
    }

    private fun attachDragListener(
        touchView: View,
        rootView: View,
        params: WindowManager.LayoutParams,
        onClick: (() -> Unit)?,
        onDragLive: (() -> Unit)? = null,
        onMoved: (() -> Unit)?
    ) {
        touchView.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var startRawX = 0f
            private var startRawY = 0f
            private var moved = false

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x
                        startY = params.y
                        startRawX = event.rawX
                        startRawY = event.rawY
                        moved = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - startRawX).toInt()
                        val dy = (event.rawY - startRawY).toInt()
                        if (abs(dx) > 10 || abs(dy) > 10) moved = true
                        params.x = startX + dx
                        params.y = startY + dy
                        if (rootView.isAttachedToWindow) {
                            try {
                                windowManager.updateViewLayout(rootView, params)
                            } catch (_: Exception) {
                            }
                        }
                        if (moved) onDragLive?.invoke()
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (moved) {
                            onMoved?.invoke()
                        } else {
                            onClick?.invoke()
                        }
                        return true
                    }
                }
                return false
            }
        })
    }

    private fun baseParams(width: Int, height: Int, x: Int, y: Int): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            width,
            height,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun labeledInput(parent: LinearLayout, label: String, value: String, type: Int): EditText {
        val tv = TextView(service).apply {
            text = label
            textSize = 12f
            setPadding(0, dp(8), 0, dp(2))
        }
        val et = EditText(service).apply {
            inputType = type
            setText(value)
        }
        parent.addView(tv)
        parent.addView(et)
        return et
    }

    private fun tinyTopButton(label: String, color: Int, onClick: () -> Unit): Button {
        return Button(service).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            minimumWidth = 0
            minWidth = 0
            minimumHeight = 0
            minHeight = 0
            setPadding(0, 0, 0, 0)
            background = roundedBg(color, 6)
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(24)).apply {
                setMargins(dp(2), 0, 0, 0)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun smallButton(label: String, color: Int, onClick: () -> Unit): Button {
        return Button(service).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            minimumWidth = 0
            minWidth = 0
            minimumHeight = 0
            minHeight = 0
            setPadding(dp(4), dp(2), dp(4), dp(2))
            background = roundedBg(color, 8)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(32)).apply {
                setMargins(dp(2), 0, dp(2), 0)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun calButton(label: String, color: Int, onClick: () -> Unit): Button {
        return Button(service).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            minimumWidth = 0
            minWidth = 0
            minimumHeight = 0
            minHeight = 0
            setPadding(dp(6), dp(3), dp(6), dp(3))
            background = roundedBg(color, 6)
            layoutParams = LinearLayout.LayoutParams(0, dp(30), 1f).apply {
                setMargins(dp(2), 0, dp(2), 0)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun roundedBg(color: Int, radiusDp: Int, strokeColor: Int? = null): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
            if (strokeColor != null) setStroke(dp(1), strokeColor)
        }
    }

    private fun ovalBg(fillColor: Int, strokeColor: Int, strokeDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
            setStroke(dp(strokeDp), strokeColor)
        }
    }

    private fun parseFloatOr(raw: String, fallback: Float): Float {
        return raw.trim().replace(',', '.').toFloatOrNull() ?: fallback
    }

    private fun getScreenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = windowManager.maximumWindowMetrics.bounds
            Pair(b.width(), b.height())
        } else {
            val dm = service.resources.displayMetrics
            Pair(dm.widthPixels, dm.heightPixels)
        }
    }

    private fun removeMarkers() {
        markerViews.forEach { safeRemoveView(it) }
        markerViews.clear()
        dragLinesView?.let { safeRemoveView(it) }
        dragLinesView = null
        fishingGridView?.let { safeRemoveView(it) }
        fishingGridView = null
        fishingGridParams = null
        fishingChipView?.let { safeRemoveView(it) }
        fishingChipView = null
        fishingChipParams = null
    }

    private fun safeRemoveView(view: View) {
        try {
            windowManager.removeView(view)
        } catch (_: Exception) {
        }
    }

    private fun dp(value: Int): Int = (value * service.resources.displayMetrics.density).toInt()

    private class DragSegment(
        var startX: Float,
        var startY: Float,
        var endX: Float,
        var endY: Float,
        var color: Int
    )

    private class DragLinesOverlayView(context: Context) : View(context) {
        private val segments = LinkedHashMap<String, DragSegment>()
        private val loc = IntArray(2)
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
        }
        private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            strokeCap = Paint.Cap.ROUND
        }

        fun putSegment(id: String, sx: Float, sy: Float, ex: Float, ey: Float, color: Int) {
            segments[id] = DragSegment(sx, sy, ex, ey, color)
            invalidate()
        }

        fun updateStart(id: String, sx: Float, sy: Float) {
            segments[id]?.let {
                it.startX = sx
                it.startY = sy
                invalidate()
            }
        }

        fun updateEnd(id: String, ex: Float, ey: Float) {
            segments[id]?.let {
                it.endX = ex
                it.endY = ey
                invalidate()
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (segments.isEmpty()) return
            getLocationOnScreen(loc)
            val offX = loc[0].toFloat()
            val offY = loc[1].toFloat()

            for (seg in segments.values) {
                val x1 = seg.startX - offX
                val y1 = seg.startY - offY
                val x2 = seg.endX - offX
                val y2 = seg.endY - offY
                linePaint.color = seg.color
                arrowPaint.color = seg.color
                canvas.drawLine(x1, y1, x2, y2, linePaint)

                val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
                val midX = (x1 + x2) * 0.5f
                val midY = (y1 + y2) * 0.5f
                val headLen = 20.0
                val leftAngle = angle + Math.PI - 0.55
                val rightAngle = angle + Math.PI + 0.55
                canvas.drawLine(
                    midX,
                    midY,
                    (midX + headLen * cos(leftAngle)).toFloat(),
                    (midY + headLen * sin(leftAngle)).toFloat(),
                    arrowPaint
                )
                canvas.drawLine(
                    midX,
                    midY,
                    (midX + headLen * cos(rightAngle)).toFloat(),
                    (midY + headLen * sin(rightAngle)).toFloat(),
                    arrowPaint
                )
            }
        }
    }

    private class FishingGridOverlayView(context: Context) : View(context) {
        private var cols = 11
        private var rows = 8
        private var cellW = 94f
        private var cellH = 94f
        private var originX = 0f
        private var originY = 0f
        private var innerRatio = 0.60f
        private var excluded: Set<String> = emptySet()
        private var scanMap: Map<String, FishingCell> = emptyMap()

        var onCellToggle: ((Int, Int) -> Unit)? = null

        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(180, 0, 229, 255)
        }
        private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = Color.argb(95, 255, 255, 255)
            pathEffect = DashPathEffect(floatArrayOf(6f, 6f), 0f)
        }
        private val waterFillPaint = Paint().apply {
            style = Paint.Style.FILL
            color = Color.argb(85, 0, 230, 118)
        }
        private val landFillPaint = Paint().apply {
            style = Paint.Style.FILL
            color = Color.argb(40, 20, 20, 20)
        }
        private val excludedFillPaint = Paint().apply {
            style = Paint.Style.FILL
            color = Color.argb(95, 211, 47, 47)
        }
        private val xPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            color = Color.argb(235, 255, 235, 238)
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
        }

        private var downRawX = 0f
        private var downRawY = 0f
        private var downTime = 0L

        fun updateData(config: FishingConfig, scan: FishingScanResult?) {
            cols = config.cols.coerceIn(1, 30)
            rows = config.rows.coerceIn(1, 30)
            cellW = config.cellWidth.coerceAtLeast(16f)
            cellH = config.cellHeight.coerceAtLeast(16f)
            originX = config.originX
            originY = config.originY
            innerRatio = config.innerSampleRatio.coerceIn(0.20f, 1f)
            excluded = HashSet(config.excludedCells)
            scanMap = scan?.cells?.associateBy { it.key } ?: emptyMap()
            invalidate()
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    downTime = event.eventTime
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val moved = abs(event.rawX - downRawX) > 15f || abs(event.rawY - downRawY) > 15f
                    val quick = (event.eventTime - downTime) < 450L
                    if (!moved && quick) {
                        val col = floor((event.rawX - originX) / cellW).toInt()
                        val row = floor((event.rawY - originY) / cellH).toInt()
                        if (col in 0 until cols && row in 0 until rows) {
                            onCellToggle?.invoke(col, row)
                        }
                    }
                    return true
                }
            }
            return false
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val marginX = cellW * (1f - innerRatio) * 0.5f
            val marginY = cellH * (1f - innerRatio) * 0.5f
            textPaint.textSize = max(14f, min(cellW, cellH) * 0.24f)

            for (r in 0 until rows) {
                val top = r * cellH
                val bottom = top + cellH
                for (c in 0 until cols) {
                    val left = c * cellW
                    val right = left + cellW
                    val key = FishingGridDetector.cellKey(c, r)
                    val isExcluded = excluded.contains(key)
                    val cell = scanMap[key]

                    when {
                        isExcluded -> {
                            canvas.drawRect(left, top, right, bottom, excludedFillPaint)
                            val pad = min(cellW, cellH) * 0.22f
                            canvas.drawLine(left + pad, top + pad, right - pad, bottom - pad, xPaint)
                            canvas.drawLine(right - pad, top + pad, left + pad, bottom - pad, xPaint)
                        }
                        cell != null && cell.isWater -> {
                            canvas.drawRect(left, top, right, bottom, waterFillPaint)
                            val pct = (cell.blueFraction * 100f).roundToInt()
                            canvas.drawText(
                                "$pct%",
                                left + cellW * 0.5f,
                                top + cellH * 0.58f,
                                textPaint
                            )
                        }
                        cell != null && cell.inBounds -> {
                            canvas.drawRect(left, top, right, bottom, landFillPaint)
                        }
                    }

                    canvas.drawRect(
                        left + marginX,
                        top + marginY,
                        right - marginX,
                        bottom - marginY,
                        innerPaint
                    )
                    canvas.drawRect(left, top, right, bottom, borderPaint)
                }
            }
        }
    }
}
