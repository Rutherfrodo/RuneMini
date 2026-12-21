package pl.mojbot.tapper

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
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
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

class OverlayController(private val service: AutoTapService) {

    private val windowManager: WindowManager by lazy {
        service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }
    private val handler = Handler(Looper.getMainLooper())

    private var controlBar: View? = null
    private var statusLabel: TextView? = null
    private var playStopBtn: Button? = null
    private var editMarkersBtn: Button? = null

    private val markerViews = mutableListOf<View>()
    private var markersVisible = false

    private val overlayType: Int
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    fun showBar(alsoShowMarkers: Boolean = false) {
        if (controlBar == null) {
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
        controlBar?.let { safeRemoveView(it) }
        controlBar = null
        statusLabel = null
        playStopBtn = null
        editMarkersBtn = null
        markersVisible = false
    }

    fun refreshMarkersIfVisible() {
        if (markersVisible && controlBar != null) {
            rebuildMarkers()
        }
    }

    fun onPlaybackStarted() {
        markersVisible = false
        removeMarkers()
        updateStatus("START", true)
    }

    fun onPlaybackStopped(reason: String = "Stop") {
        updateStatus(reason, false)
    }

    fun updateStatus(text: String, running: Boolean) {
        statusLabel?.text = text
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
    }

    private fun buildControlBar() {
        val root = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(Color.argb(225, 28, 32, 38), 12, Color.argb(180, 120, 144, 156))
            setPadding(dp(6), dp(5), dp(6), dp(6))
        }

        val barParams = baseParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            dp(16),
            dp(120)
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
            text = "Gotowe"
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val closeBtn = smallButton("✕", Color.rgb(97, 97, 97)) {
            service.stopMacro()
            hideAll()
        }

        topRow.addView(dragHandle)
        topRow.addView(statusLabel)
        topRow.addView(closeBtn)

        val btnRow = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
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
                removeMarkers()
            }
            updateStatus(if (markersVisible) "Edycja" else "Gotowe", false)
        }

        val addMainBtn = smallButton("+1", Color.rgb(0, 137, 123)) {
            if (service.isRunning()) return@smallButton
            addStepFromOverlay(isCondition = false)
        }

        val addCondBtn = smallButton("+M", Color.rgb(245, 124, 0)) {
            if (service.isRunning()) return@smallButton
            addStepFromOverlay(isCondition = true)
        }

        val sampleBtn = smallButton("◎", Color.rgb(21, 101, 192)) {
            if (service.isRunning()) return@smallButton
            sampleConditionColor()
        }

        btnRow.addView(playStopBtn)
        btnRow.addView(editMarkersBtn)
        btnRow.addView(addMainBtn)
        btnRow.addView(addCondBtn)
        btnRow.addView(sampleBtn)

        root.addView(topRow)
        root.addView(btnRow)

        attachDragListener(dragHandle, root, barParams, onClick = null, onMoved = null)

        controlBar = root
        try {
            windowManager.addView(root, barParams)
        } catch (e: Exception) {
            controlBar = null
            Toast.makeText(service, "Brak uprawnienia do nakładki: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun addStepFromOverlay(isCondition: Boolean) {
        val macro = MacroStore.getActiveMacro(service)
        val (w, h) = getScreenSize()
        val list = if (isCondition) macro.condition.steps else macro.mainSteps
        if (isCondition) macro.condition.enabled = true
        val offsetIndex = list.size
        val shiftX = ((offsetIndex % 5) - 2) * dp(26)
        val shiftY = ((offsetIndex / 5) % 4) * dp(26)
        val newStep = TapStep(
            label = if (isCondition) "Menu ${list.size + 1}" else "Krok ${list.size + 1}",
            x = (w / 2f + shiftX).coerceIn(40f, w - 40f),
            y = (h / 2f + shiftY).coerceIn(40f, h - 40f),
            delayMs = if (isCondition) 800L else 2000L,
            jitterMs = 150L
        )
        list.add(newStep)
        MacroStore.saveSingleMacro(service, macro)
        markersVisible = true
        rebuildMarkers()
        updateStatus("Dodano ${if (isCondition) "M" else ""}${list.size}", false)
    }

    private fun rebuildMarkers() {
        removeMarkers()
        val macro = MacroStore.getActiveMacro(service)

        macro.mainSteps.forEachIndexed { index, step ->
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

        if (macro.condition.enabled || macro.condition.steps.isNotEmpty()) {
            macro.condition.steps.forEachIndexed { index, step ->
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
                        val target = fresh.condition.steps.firstOrNull { it.id == step.id } ?: return@addTapMarker
                        showEditStepDialog(fresh, target, isCondition = true)
                    }
                )
            }

            addConditionPickerMarker(macro)
        }

        updateStatus("Edycja", false)
    }

    private fun addTapMarker(
        badgeText: String,
        fillColor: Int,
        strokeColor: Int,
        stepX: Float,
        stepY: Float,
        onMoved: (Float, Float) -> Unit,
        onTap: () -> Unit
    ) {
        val sizePx = dp(44)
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
            textSize = 11f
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
            onClick = {
                val fresh = MacroStore.getActiveMacro(service)
                showEditConditionDialog(fresh)
            },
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

    private fun sampleConditionColor() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Toast.makeText(service, "Odczyt koloru wymaga Androida 11+.", Toast.LENGTH_LONG).show()
            return
        }
        val macro = MacroStore.getActiveMacro(service)
        if (!macro.condition.enabled) {
            macro.condition.enabled = true
            MacroStore.saveSingleMacro(service, macro)
            markersVisible = true
            rebuildMarkers()
            Toast.makeText(
                service,
                "Przesuń kwadrat ◎ na pasek many i kliknij ◎ na pasku jeszcze raz.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val sampleX = macro.condition.x
        val sampleY = macro.condition.y

        controlBar?.visibility = View.INVISIBLE
        markerViews.forEach { it.visibility = View.INVISIBLE }

        handler.postDelayed({
            service.takePixelColor(sampleX, sampleY) { color, error ->
                controlBar?.visibility = View.VISIBLE
                markerViews.forEach { it.visibility = View.VISIBLE }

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
        }, 180L)
    }

    private fun showEditStepDialog(macro: Macro, step: TapStep, isCondition: Boolean) {
        val layout = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }

        val labelInput = labeledInput(layout, "Nazwa kroku", step.label, InputType.TYPE_CLASS_TEXT)
        val delayInput = labeledInput(
            layout,
            "Opóźnienie po kliknięciu (ms)",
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
            "Czas przytrzymania (ms)",
            step.durationMs.toString(),
            InputType.TYPE_CLASS_NUMBER
        )

        val dialog = AlertDialog.Builder(service, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle(if (isCondition) "Krok warunkowy (mana)" else "Krok główny")
            .setView(layout)
            .setPositiveButton("Zapisz") { _, _ ->
                step.label = labelInput.text.toString().trim().ifBlank { step.label }
                step.delayMs = delayInput.text.toString().toLongOrNull()?.coerceAtLeast(0L) ?: step.delayMs
                step.jitterMs = jitterInput.text.toString().toLongOrNull()?.coerceAtLeast(0L) ?: step.jitterMs
                step.durationMs = durationInput.text.toString().toLongOrNull()?.coerceIn(20L, 1000L) ?: step.durationMs
                MacroStore.saveSingleMacro(service, macro)
                if (markersVisible) rebuildMarkers()
            }
            .setNeutralButton("Usuń") { _, _ ->
                val list = if (isCondition) macro.condition.steps else macro.mainSteps
                list.removeAll { it.id == step.id }
                MacroStore.saveSingleMacro(service, macro)
                if (markersVisible) rebuildMarkers()
            }
            .setNegativeButton("Anuluj", null)
            .create()

        dialog.window?.setType(overlayType)
        dialog.show()
    }

    private fun showEditConditionDialog(macro: Macro) {
        val cond = macro.condition
        val layout = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }

        val enabledCheck = CheckBox(service).apply {
            text = "Włącz warunek koloru (Android 11+)"
            isChecked = cond.enabled
        }
        layout.addView(enabledCheck)

        val resetCheck = CheckBox(service).apply {
            text = "Czekaj aż kolor zniknie przed ponownym użyciem"
            isChecked = cond.waitForReset
        }
        layout.addView(resetCheck)

        val tolInput = labeledInput(
            layout,
            "Tolerancja kanału RGB (0–255)",
            cond.tolerance.toString(),
            InputType.TYPE_CLASS_NUMBER
        )
        val intervalInput = labeledInput(
            layout,
            "Sprawdzaj kolor co (ms, min. 1000)",
            cond.checkIntervalMs.toString(),
            InputType.TYPE_CLASS_NUMBER
        )
        val cooldownInput = labeledInput(
            layout,
            "Cooldown po wykonaniu (ms)",
            cond.cooldownMs.toString(),
            InputType.TYPE_CLASS_NUMBER
        )

        val info = TextView(service).apply {
            text = "Obecny kolor: ${ColorUtils.toHex(cond.targetColor)}\n" +
                "Aby pobrać nowy, przesuń ◎ nad pasek many i kliknij przycisk ◎ na pasku."
            textSize = 12f
            setPadding(0, dp(8), 0, 0)
        }
        layout.addView(info)

        val dialog = AlertDialog.Builder(service, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("Warunek koloru (◎)")
            .setView(layout)
            .setPositiveButton("Zapisz") { _, _ ->
                cond.enabled = enabledCheck.isChecked
                cond.waitForReset = resetCheck.isChecked
                cond.tolerance = tolInput.text.toString().toIntOrNull()?.coerceIn(0, 255) ?: cond.tolerance
                cond.checkIntervalMs = intervalInput.text.toString().toLongOrNull()?.coerceAtLeast(1000L)
                    ?: cond.checkIntervalMs
                cond.cooldownMs = cooldownInput.text.toString().toLongOrNull()?.coerceAtLeast(0L)
                    ?: cond.cooldownMs
                MacroStore.saveSingleMacro(service, macro)
                if (markersVisible) rebuildMarkers()
            }
            .setNegativeButton("Anuluj", null)
            .create()

        dialog.window?.setType(overlayType)
        dialog.show()
    }

    private fun attachDragListener(
        touchView: View,
        rootView: View,
        params: WindowManager.LayoutParams,
        onClick: (() -> Unit)?,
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
            setPadding(dp(6), dp(2), dp(6), dp(2))
            background = roundedBg(color, 8)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(34)).apply {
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
    }

    private fun safeRemoveView(view: View) {
        try {
            windowManager.removeView(view)
        } catch (_: Exception) {
        }
    }

    private fun dp(value: Int): Int = (value * service.resources.displayMetrics.density).toInt()
}
