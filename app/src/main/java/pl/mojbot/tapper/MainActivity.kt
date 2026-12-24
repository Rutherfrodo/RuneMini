package pl.mojbot.tapper

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

class MainActivity : Activity() {

    private enum class EditorTab {
        MAIN,
        MANA,
        FISHING,
        TEXT_ALERT
    }

    private lateinit var activeMacro: Macro
    private var activeTab: EditorTab = EditorTab.MAIN

    private var selectionListIsCondition = false
    private var selectionMode = false
    private val selectedStepIds = linkedSetOf<String>()

    private lateinit var scrollView: ScrollView
    private lateinit var statusContainer: LinearLayout
    private lateinit var macroHeaderContainer: LinearLayout
    private lateinit var tabBarContainer: LinearLayout
    private lateinit var contentContainer: LinearLayout

    private var saveActiveInputs: (() -> Unit)? = null
    private var suppressAutoSaveOnPause = false

    private val bgColor = Color.rgb(18, 22, 28)
    private val cardColor = Color.rgb(28, 34, 43)
    private val cardAltColor = Color.rgb(36, 44, 56)
    private val inputBgColor = Color.rgb(20, 26, 34)
    private val strokeColor = Color.rgb(55, 71, 79)
    private val textPrimary = Color.WHITE
    private val textSecondary = Color.rgb(176, 190, 197)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeMacro = MacroStore.getActiveMacro(this)
        buildScaffold()
        renderAll()
    }

    override fun onResume() {
        super.onResume()
        suppressAutoSaveOnPause = false
        // Odśwież stan zapisany z poziomu nakładki nad grą
        saveActiveInputs = null
        activeMacro = MacroStore.getActiveMacro(this)
        sanitizeSelection()
        renderAll()
    }

    override fun onPause() {
        super.onPause()
        if (!suppressAutoSaveOnPause) {
            saveActiveInputs?.invoke()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQ_EXPORT_JSON -> writeJsonToUri(uri)
            REQ_IMPORT_JSON -> readJsonFromUri(uri)
        }
    }

    private fun buildScaffold() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
        }

        scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
            isFillViewport = true
        }

        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(14), dp(12), dp(28))
        }

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(2), dp(8))
        }

        val title = TextView(this).apply {
            text = "RuneMini V4"
            setTextColor(textPrimary)
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val showOverlayTopBtn = actionButton("Pokaż nakładkę", Color.rgb(46, 125, 50)) {
            saveActiveInputs?.invoke()
            launchOverlay()
        }

        titleRow.addView(title)
        titleRow.addView(showOverlayTopBtn)

        statusContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        macroHeaderContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tabBarContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(8))
        }
        contentContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        inner.addView(titleRow)
        inner.addView(statusContainer)
        inner.addView(macroHeaderContainer)
        inner.addView(tabBarContainer)
        inner.addView(contentContainer)

        scrollView.addView(inner)
        root.addView(scrollView)
        setContentView(root)
    }

    private fun renderAll() {
        renderStatusCard()
        renderMacroHeader()
        renderTabBar()
        renderTabContent()
    }

    private fun renderStatusCard() {
        statusContainer.removeAllViews()
        val overlayOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(this)
        } else {
            true
        }
        val a11yOk = isAccessibilityEnabled()
        val serviceLive = AutoTapService.instance != null
        val batteryOk = isIgnoringBatteryOptimizations()

        val card = makeCard(cardColor)
        val statusLine = TextView(this).apply {
            val ovTxt = if (overlayOk) "OK" else "BRAK"
            val acTxt = when {
                serviceLive -> "AKTYWNA"
                a11yOk -> "WŁĄCZONA (restart)"
                else -> "WYŁ."
            }
            val batTxt = if (batteryOk) "BEZ OGR." else "OPTYMALIZ."
            text = "Nakładka: $ovTxt  •  Dostępność: $acTxt  •  Bateria: $batTxt"
            setTextColor(if (overlayOk && serviceLive) Color.rgb(129, 199, 132) else Color.rgb(255, 204, 128))
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
        }
        card.addView(statusLine)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }

        if (!overlayOk) {
            btnRow.addView(chipButton("Uprawn. nakładki", Color.rgb(230, 81, 0)) {
                saveActiveInputs?.invoke()
                openOverlayPermission()
            })
        }
        if (!serviceLive) {
            btnRow.addView(chipButton("Włącz dostępność", Color.rgb(21, 101, 192)) {
                saveActiveInputs?.invoke()
                openAccessibilitySettings()
            })
        }
        if (!batteryOk) {
            btnRow.addView(chipButton("Bateria", Color.rgb(69, 90, 100)) {
                saveActiveInputs?.invoke()
                openBatterySettings()
            })
        }
        btnRow.addView(chipButton("Ukryj pasek", Color.rgb(78, 52, 46)) {
            AutoTapService.instance?.hideOverlay()
            Toast.makeText(this, "Nakładka ukryta.", Toast.LENGTH_SHORT).show()
        })

        card.addView(btnRow)
        statusContainer.addView(card)
    }

    private fun renderMacroHeader() {
        macroHeaderContainer.removeAllViews()
        val card = makeCard(cardColor)

        val rowTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val macroPickBtn = Button(this).apply {
            text = "Makro: ${activeMacro.name}  ▾"
            setTextColor(textPrimary)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = roundedBg(cardAltColor, 8, strokeColor)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                saveActiveInputs?.invoke()
                showMacroPickerDialog()
            }
        }
        rowTop.addView(macroPickBtn)
        card.addView(rowTop)

        val rowActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        rowActions.addView(chipButton("+ Nowe", Color.rgb(0, 137, 123)) {
            saveActiveInputs?.invoke()
            showCreateMacroDialog()
        })
        rowActions.addView(chipButton("Nazwa", Color.rgb(69, 90, 100)) {
            saveActiveInputs?.invoke()
            showRenameMacroDialog()
        })
        rowActions.addView(chipButton("JSON", Color.rgb(94, 53, 177)) {
            saveActiveInputs?.invoke()
            showJsonMenuDialog()
        })
        rowActions.addView(chipButton("Usuń", Color.rgb(183, 28, 28)) {
            saveActiveInputs?.invoke()
            confirmDeleteMacro()
        })

        card.addView(rowActions)
        macroHeaderContainer.addView(card)
    }

    private fun renderTabBar() {
        tabBarContainer.removeAllViews()
        val tabs = listOf(
            EditorTab.MAIN to "Kroki (${activeMacro.mainSteps.size})",
            EditorTab.MANA to "Mana / M (${activeMacro.condition.steps.size})",
            EditorTab.FISHING to if (activeMacro.fishing.enabled) "FISH ●" else "FISH",
            EditorTab.TEXT_ALERT to if (activeMacro.textAlert.enabled) "TXT ●" else "TXT"
        )
        tabs.forEach { (tab, label) ->
            val selected = activeTab == tab
            val btn = Button(this).apply {
                text = label
                setTextColor(if (selected) Color.WHITE else textSecondary)
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                isAllCaps = false
                minimumWidth = 0
                minWidth = 0
                setPadding(dp(4), dp(8), dp(4), dp(8))
                background = roundedBg(
                    fill = if (selected) tabAccent(tab) else cardColor,
                    radiusDp = 8,
                    stroke = if (selected) Color.WHITE else strokeColor
                )
                layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                    setMargins(dp(2), 0, dp(2), 0)
                }
                setOnClickListener {
                    if (activeTab == tab) return@setOnClickListener
                    saveActiveInputs?.invoke()
                    clearSelection()
                    activeTab = tab
                    renderTabBar()
                    renderTabContent()
                }
            }
            tabBarContainer.addView(btn)
        }
    }

    private fun tabAccent(tab: EditorTab): Int = when (tab) {
        EditorTab.MAIN -> Color.rgb(0, 137, 123)
        EditorTab.MANA -> Color.rgb(21, 101, 192)
        EditorTab.FISHING -> Color.rgb(0, 131, 143)
        EditorTab.TEXT_ALERT -> Color.rgb(173, 20, 87)
    }

    private fun renderTabContent() {
        saveActiveInputs = null
        contentContainer.removeAllViews()
        when (activeTab) {
            EditorTab.MAIN -> renderMainTab()
            EditorTab.MANA -> renderManaTab()
            EditorTab.FISHING -> renderFishingTab()
            EditorTab.TEXT_ALERT -> renderTextAlertTab()
        }
    }

    // ==================== ZAKŁADKA 1: KROKI GŁÓWNE ====================

    private fun renderMainTab() {
        val m = activeMacro
        val settingsCard = makeCard(cardColor)
        settingsCard.addView(sectionTitle("Ustawienia głównej sekwencji"))

        val repeatInput = labeledInput(
            settingsCard,
            "Liczba cykli (0 = bez końca)",
            m.repeatCount.toString(),
            InputType.TYPE_CLASS_NUMBER
        )
        val randCheck = makeCheckBox(
            "Randomizuj kolejność kroków w każdym cyklu",
            m.randomizeMainSteps
        )
        val avoidSameCheck = makeCheckBox(
            "Nie powtarzaj identycznej kolejności dwa razy z rzędu",
            m.avoidSameMainOrder
        )
        settingsCard.addView(randCheck)
        settingsCard.addView(avoidSameCheck)

        val saveBtn = wideButton("Zapisz ustawienia główne", Color.rgb(0, 121, 107)) {
            saveActiveInputs?.invoke()
            Toast.makeText(this, "Zapisano ustawienia główne.", Toast.LENGTH_SHORT).show()
        }
        settingsCard.addView(saveBtn)
        contentContainer.addView(settingsCard)

        val commitMain = {
            activeMacro.repeatCount = parseIntOr(repeatInput.text.toString(), activeMacro.repeatCount).coerceAtLeast(0)
            activeMacro.randomizeMainSteps = randCheck.isChecked
            activeMacro.avoidSameMainOrder = avoidSameCheck.isChecked
            saveMacroAndSync()
        }
        saveActiveInputs = commitMain

        renderStepListSection(
            parent = contentContainer,
            title = "Kroki główne (${activeMacro.mainSteps.size})",
            isCondition = false,
            steps = activeMacro.mainSteps,
            accentColor = Color.rgb(0, 137, 123),
            dragAccentColor = Color.rgb(123, 31, 162)
        )
    }

    // ==================== ZAKŁADKA 2: MANA / WARUNEK M ====================

    private fun renderManaTab() {
        val c = activeMacro.condition
        val card = makeCard(cardColor)
        card.addView(sectionTitle("Wyzwalacz many (kolor / OCR)"))

        val enabledCheck = makeCheckBox("Włącz warunek many (Android 11+)", c.enabled)
        card.addView(enabledCheck)

        card.addView(smallLabel("Tryb wyzwalania:"))
        val modeGroup = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val rColor = makeRadio("Tylko kolor piksela (punkt ◎)")
        val rOcrVal = makeRadio("OCR: obecna mana >= wartość (np. 400)")
        val rOcrPct = makeRadio("OCR: mana >= procent (%)")
        val rBoth = makeRadio("Kolor LUB OCR >= wartość")
        modeGroup.addView(rColor)
        modeGroup.addView(rOcrVal)
        modeGroup.addView(rOcrPct)
        modeGroup.addView(rBoth)
        when (c.triggerMode) {
            ManaTriggerMode.COLOR_ONLY -> rColor.isChecked = true
            ManaTriggerMode.OCR_VALUE -> rOcrVal.isChecked = true
            ManaTriggerMode.OCR_PERCENT -> rOcrPct.isChecked = true
            ManaTriggerMode.COLOR_OR_OCR -> rBoth.isChecked = true
        }
        card.addView(modeGroup)

        val num = InputType.TYPE_CLASS_NUMBER
        val dec = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL

        val minValInput = labeledInput(card, "Próg many (wartość, np. 400)", c.manaMinValue.toString(), num)
        val minPctInput = labeledInput(card, "Próg many (%, 1–100)", c.manaMinPercent.toString(), num)
        val whiteInput = labeledInput(card, "Min. jasność białych cyfr (100–250)", c.minWhiteBrightness.toString(), num)

        card.addView(smallLabel("Pozycja i kolor piksela ◎:"))
        val xyRow = horizontalRow()
        val xInput = compactInput(xyRow, "X (px)", c.x.toInt().toString(), dec)
        val yInput = compactInput(xyRow, "Y (px)", c.y.toInt().toString(), dec)
        card.addView(xyRow)

        val colorRow = horizontalRow()
        val hexInput = compactInput(colorRow, "Kolor HEX", ColorUtils.toHex(c.targetColor), InputType.TYPE_CLASS_TEXT)
        val tolInput = compactInput(colorRow, "Tolerancja (0–255)", c.tolerance.toString(), num)
        card.addView(colorRow)

        val frameLabel = smallLabel("Ramka OCR paska many (% ekranu — format \"obecna / maks\"):")
        card.addView(frameLabel)
        val lrRow = horizontalRow()
        val leftInput = compactInput(lrRow, "Lewa %", (c.manaLeftRatio * 100f).roundToInt().toString(), num)
        val rightInput = compactInput(lrRow, "Prawa %", (c.manaRightRatio * 100f).roundToInt().toString(), num)
        card.addView(lrRow)
        val tbRow = horizontalRow()
        val topInput = compactInput(tbRow, "Góra %", (c.manaTopRatio * 100f).roundToInt().toString(), num)
        val bottomInput = compactInput(tbRow, "Dół %", (c.manaBottomRatio * 100f).roundToInt().toString(), num)
        card.addView(tbRow)

        val timeRow = horizontalRow()
        val intervalInput = compactInput(timeRow, "Co ile ms (min 1000)", c.checkIntervalMs.toString(), num)
        val cooldownInput = compactInput(timeRow, "Cooldown (ms)", c.cooldownMs.toString(), num)
        card.addView(timeRow)

        val resetCheck = makeCheckBox("Czekaj aż mana spadnie przed kolejnym wywołaniem", c.waitForReset)
        val randCheck = makeCheckBox("Randomizuj kolejność kroków M", c.randomizeSteps)
        val avoidSameCheck = makeCheckBox("Nie powtarzaj identycznej kolejności kroków M", c.avoidSameOrder)
        card.addView(resetCheck)
        card.addView(randCheck)
        card.addView(avoidSameCheck)

        val tip = TextView(this).apply {
            text = "Wskazówka: w nakładce nad grą ustaw niebieską ramkę MANA bezpośrednio na napisie typu 112 / 510, a następnie kliknij ◎ żeby przetestować odczyt OCR."
            setTextColor(textSecondary)
            textSize = 11.5f
            setPadding(0, dp(6), 0, dp(4))
        }
        card.addView(tip)

        val saveBtn = wideButton("Zapisz ustawienia many", Color.rgb(21, 101, 192)) {
            saveActiveInputs?.invoke()
            Toast.makeText(this, "Zapisano ustawienia many.", Toast.LENGTH_SHORT).show()
            renderTabBar()
        }
        card.addView(saveBtn)
        contentContainer.addView(card)

        saveActiveInputs = {
            val cond = activeMacro.condition
            cond.enabled = enabledCheck.isChecked
            cond.triggerMode = when {
                rOcrVal.isChecked -> ManaTriggerMode.OCR_VALUE
                rOcrPct.isChecked -> ManaTriggerMode.OCR_PERCENT
                rBoth.isChecked -> ManaTriggerMode.COLOR_OR_OCR
                else -> ManaTriggerMode.COLOR_ONLY
            }
            cond.manaMinValue = parseIntOr(minValInput.text.toString(), cond.manaMinValue).coerceAtLeast(0)
            cond.manaMinPercent = parseIntOr(minPctInput.text.toString(), cond.manaMinPercent).coerceIn(1, 100)
            cond.minWhiteBrightness = parseIntOr(whiteInput.text.toString(), cond.minWhiteBrightness).coerceIn(100, 250)
            cond.x = parseFloatOr(xInput.text.toString(), cond.x).coerceAtLeast(0f)
            cond.y = parseFloatOr(yInput.text.toString(), cond.y).coerceAtLeast(0f)
            ColorUtils.parseHex(hexInput.text.toString())?.let { cond.targetColor = it }
            cond.tolerance = parseIntOr(tolInput.text.toString(), cond.tolerance).coerceIn(0, 255)
            cond.checkIntervalMs = parseLongOr(intervalInput.text.toString(), cond.checkIntervalMs).coerceAtLeast(1000L)
            cond.cooldownMs = parseLongOr(cooldownInput.text.toString(), cond.cooldownMs).coerceAtLeast(0L)
            cond.waitForReset = resetCheck.isChecked
            cond.randomizeSteps = randCheck.isChecked
            cond.avoidSameOrder = avoidSameCheck.isChecked

            val nLeft = (parseFloatOr(leftInput.text.toString(), cond.manaLeftRatio * 100f) / 100f).coerceIn(0f, 0.90f)
            val nTop = (parseFloatOr(topInput.text.toString(), cond.manaTopRatio * 100f) / 100f).coerceIn(0f, 0.94f)
            val nRight = (parseFloatOr(rightInput.text.toString(), cond.manaRightRatio * 100f) / 100f).coerceIn(nLeft + 0.05f, 1f)
            val nBottom = (parseFloatOr(bottomInput.text.toString(), cond.manaBottomRatio * 100f) / 100f).coerceIn(nTop + 0.02f, 1f)
            cond.manaLeftRatio = nLeft
            cond.manaTopRatio = nTop
            cond.manaRightRatio = nRight
            cond.manaBottomRatio = nBottom

            saveMacroAndSync()
        }

        renderStepListSection(
            parent = contentContainer,
            title = "Kroki warunkowe M (${activeMacro.condition.steps.size})",
            isCondition = true,
            steps = activeMacro.condition.steps,
            accentColor = Color.rgb(245, 124, 0),
            dragAccentColor = Color.rgb(230, 81, 0)
        )
    }

    // ==================== ZAKŁADKA 3: WĘDKOWANIE (FISH) ====================

    private fun renderFishingTab() {
        val f = activeMacro.fishing
        val card = makeCard(cardColor)
        card.addView(sectionTitle("Wędkowanie na siatce kafelków (FISH)"))

        val enabledCheck = makeCheckBox("Włącz sekcję wędkowania (Android 11+)", f.enabled)
        val avoidLastCheck = makeCheckBox("Nie powtarzaj ostatnio klikniętej kratki wody", f.avoidLastTile)
        card.addView(enabledCheck)
        card.addView(avoidLastCheck)

        card.addView(smallLabel("Tryb działania:"))
        val modeGroup = RadioGroup(this)
        val rStandalone = makeRadio("Samodzielne łowienie (wędka → losowa woda)")
        val rInterleaved = makeRadio("Przeplatane (1 rzut wędki po każdym cyklu głównym)")
        modeGroup.addView(rStandalone)
        modeGroup.addView(rInterleaved)
        if (f.mode == FishingMode.INTERLEAVED) rInterleaved.isChecked = true else rStandalone.isChecked = true
        card.addView(modeGroup)

        val num = InputType.TYPE_CLASS_NUMBER
        val dec = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL

        card.addView(smallLabel("Pozycja slotu wędki (marker ROD):"))
        val rodRow = horizontalRow()
        val rodXInput = compactInput(rodRow, "ROD X (px)", f.rodX.toInt().toString(), dec)
        val rodYInput = compactInput(rodRow, "ROD Y (px)", f.rodY.toInt().toString(), dec)
        card.addView(rodRow)

        card.addView(smallLabel("Kalibracja stałej siatki kafelków:"))
        val origRow = horizontalRow()
        val origXInput = compactInput(origRow, "Start X (px)", f.originX.toInt().toString(), dec)
        val origYInput = compactInput(origRow, "Start Y (px)", f.originY.toInt().toString(), dec)
        card.addView(origRow)

        val sizeRow = horizontalRow()
        val cellWInput = compactInput(sizeRow, "Szer. kafelka", f.cellWidth.toString(), dec)
        val cellHInput = compactInput(sizeRow, "Wys. kafelka", f.cellHeight.toString(), dec)
        card.addView(sizeRow)

        val countRow = horizontalRow()
        val colsInput = compactInput(countRow, "Kolumny (1–30)", f.cols.toString(), num)
        val rowsInput = compactInput(countRow, "Wiersze (1–30)", f.rows.toString(), num)
        card.addView(countRow)

        card.addView(smallLabel("Wykrywanie koloru wody (HSV + próbka ze środka):"))
        val hueRow = horizontalRow()
        val hueMinInput = compactInput(hueRow, "Odcień min", f.hueMin.toInt().toString(), dec)
        val hueMaxInput = compactInput(hueRow, "Odcień max", f.hueMax.toInt().toString(), dec)
        card.addView(hueRow)

        val svRow = horizontalRow()
        val satInput = compactInput(svRow, "Nasyc. min %", (f.satMin * 100f).roundToInt().toString(), num)
        val valInput = compactInput(svRow, "Jasność min %", (f.valMin * 100f).roundToInt().toString(), num)
        card.addView(svRow)

        val threshRow = horizontalRow()
        val blueFracInput = compactInput(threshRow, "Min. % wody", (f.minBlueFraction * 100f).roundToInt().toString(), num)
        val innerInput = compactInput(threshRow, "Środek kratki %", (f.innerSampleRatio * 100f).roundToInt().toString(), num)
        card.addView(threshRow)

        card.addView(smallLabel("Czasy i losowość:"))
        val delayRow = horizontalRow()
        val rodDelayInput = compactInput(delayRow, "Wędka→woda (ms)", f.rodToWaterDelayMs.toString(), num)
        val afterDelayInput = compactInput(delayRow, "Po rzucie (ms)", f.afterCastDelayMs.toString(), num)
        card.addView(delayRow)

        val extraDelayRow = horizontalRow()
        val jitterInput = compactInput(extraDelayRow, "Jitter ± (ms)", f.jitterMs.toString(), num)
        val tapDurInput = compactInput(extraDelayRow, "Tap (ms)", f.tapDurationMs.toString(), num)
        card.addView(extraDelayRow)

        val offRescanRow = horizontalRow()
        val offInput = compactInput(offRescanRow, "Rozrzut w kratce %", (f.tileRandomOffsetRatio * 100f).roundToInt().toString(), num)
        val rescanInput = compactInput(offRescanRow, "Reskan (ms)", f.rescanIntervalMs.toString(), num)
        card.addView(offRescanRow)

        val excludedInfo = TextView(this).apply {
            text = "Wykluczone kratki (X): ${f.excludedCells.size} — możesz je przełączać stuknięciem w siatkę podczas edycji nad grą."
            setTextColor(textSecondary)
            textSize = 11.5f
            setPadding(0, dp(6), 0, dp(6))
        }
        card.addView(excludedInfo)

        val actionsRow = horizontalRow()
        val clearXBtn = Button(this).apply {
            text = "Wyczyść X (${f.excludedCells.size})"
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            background = roundedBg(Color.rgb(183, 28, 28), 8)
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(0, 0, dp(4), 0) }
            setOnClickListener {
                saveActiveInputs?.invoke()
                activeMacro.fishing.excludedCells.clear()
                saveMacroAndSync()
                renderTabContent()
                Toast.makeText(this@MainActivity, "Wyczyszczono wykluczone kratki.", Toast.LENGTH_SHORT).show()
            }
        }
        val saveFishBtn = Button(this).apply {
            text = "Zapisz FISH"
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            background = roundedBg(Color.rgb(0, 131, 143), 8)
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(4), 0, 0, 0) }
            setOnClickListener {
                saveActiveInputs?.invoke()
                Toast.makeText(this@MainActivity, "Zapisano ustawienia wędkowania.", Toast.LENGTH_SHORT).show()
                renderTabBar()
            }
        }
        actionsRow.addView(clearXBtn)
        actionsRow.addView(saveFishBtn)
        card.addView(actionsRow)

        val tip = TextView(this).apply {
            text = "Kalibracja: uruchom nakładkę nad grą, stań na podłodze w świątyni, włącz edycję (✎) i kliknij uchwyt FISH nad siatką — przyciskami ±1 / ±5 px dopasujesz siatkę idealnie do kafelków."
            setTextColor(textSecondary)
            textSize = 11.5f
            setPadding(0, dp(8), 0, 0)
        }
        card.addView(tip)

        contentContainer.addView(card)

        saveActiveInputs = {
            val fish = activeMacro.fishing
            fish.enabled = enabledCheck.isChecked
            fish.avoidLastTile = avoidLastCheck.isChecked
            fish.mode = if (rInterleaved.isChecked) FishingMode.INTERLEAVED else FishingMode.STANDALONE
            fish.rodX = parseFloatOr(rodXInput.text.toString(), fish.rodX).coerceAtLeast(0f)
            fish.rodY = parseFloatOr(rodYInput.text.toString(), fish.rodY).coerceAtLeast(0f)
            fish.originX = parseFloatOr(origXInput.text.toString(), fish.originX).coerceAtLeast(0f)
            fish.originY = parseFloatOr(origYInput.text.toString(), fish.originY).coerceAtLeast(0f)
            fish.cellWidth = parseFloatOr(cellWInput.text.toString(), fish.cellWidth).coerceIn(16f, 600f)
            fish.cellHeight = parseFloatOr(cellHInput.text.toString(), fish.cellHeight).coerceIn(16f, 600f)
            fish.cols = parseIntOr(colsInput.text.toString(), fish.cols).coerceIn(1, 30)
            fish.rows = parseIntOr(rowsInput.text.toString(), fish.rows).coerceIn(1, 30)
            fish.hueMin = parseFloatOr(hueMinInput.text.toString(), fish.hueMin).coerceIn(0f, 360f)
            fish.hueMax = parseFloatOr(hueMaxInput.text.toString(), fish.hueMax).coerceIn(0f, 360f)
            fish.satMin = (parseFloatOr(satInput.text.toString(), fish.satMin * 100f) / 100f).coerceIn(0f, 1f)
            fish.valMin = (parseFloatOr(valInput.text.toString(), fish.valMin * 100f) / 100f).coerceIn(0f, 1f)
            fish.minBlueFraction = (parseFloatOr(blueFracInput.text.toString(), fish.minBlueFraction * 100f) / 100f).coerceIn(0.05f, 1f)
            fish.innerSampleRatio = (parseFloatOr(innerInput.text.toString(), fish.innerSampleRatio * 100f) / 100f).coerceIn(0.20f, 1f)
            fish.rodToWaterDelayMs = parseLongOr(rodDelayInput.text.toString(), fish.rodToWaterDelayMs).coerceAtLeast(50L)
            fish.afterCastDelayMs = parseLongOr(afterDelayInput.text.toString(), fish.afterCastDelayMs).coerceAtLeast(100L)
            fish.jitterMs = parseLongOr(jitterInput.text.toString(), fish.jitterMs).coerceAtLeast(0L)
            fish.tapDurationMs = parseLongOr(tapDurInput.text.toString(), fish.tapDurationMs).coerceIn(20L, 1000L)
            fish.tileRandomOffsetRatio = (parseFloatOr(offInput.text.toString(), fish.tileRandomOffsetRatio * 100f) / 100f).coerceIn(0f, 0.45f)
            fish.rescanIntervalMs = parseLongOr(rescanInput.text.toString(), fish.rescanIntervalMs).coerceAtLeast(1000L)
            saveMacroAndSync()
        }
    }

    // ==================== ZAKŁADKA 4: ALERT TXT ====================

    private fun renderTextAlertTab() {
        val a = activeMacro.textAlert
        val card = makeCard(cardColor)
        card.addView(sectionTitle("Wykrywanie komunikatu na ekranie (TXT)"))

        val enabledCheck = makeCheckBox("Włącz wykrywanie tekstu (Android 11+)", a.enabled)
        val redOnlyCheck = makeCheckBox("Szukaj tylko czerwonego tekstu", a.redOnly)
        val matchAllCheck = makeCheckBox("Wymagaj wszystkich słów kluczowych", a.matchAll)
        val stopCheck = makeCheckBox("Zatrzymaj makro po wykryciu", a.stopMacro)
        val alarmCheck = makeCheckBox("Alarm dźwiękowy i wibracja", a.alarmSound)

        card.addView(enabledCheck)
        card.addView(redOnlyCheck)
        card.addView(matchAllCheck)
        card.addView(stopCheck)
        card.addView(alarmCheck)

        val num = InputType.TYPE_CLASS_NUMBER
        val keywordsInput = labeledInput(
            card,
            "Słowa kluczowe (po przecinku, puste = sam czerwony)",
            a.keywords,
            InputType.TYPE_CLASS_TEXT
        )

        val detRow = horizontalRow()
        val minRedInput = compactInput(detRow, "Min. czerw. px", a.minRedPixels.toString(), num)
        val intervalInput = compactInput(detRow, "Co ile ms (min 1000)", a.checkIntervalMs.toString(), num)
        card.addView(detRow)

        card.addView(smallLabel("Pozycja ramki TXT (% ekranu):"))
        val lrRow = horizontalRow()
        val leftInput = compactInput(lrRow, "Lewa %", (a.leftRatio * 100f).roundToInt().toString(), num)
        val rightInput = compactInput(lrRow, "Prawa %", (a.rightRatio * 100f).roundToInt().toString(), num)
        card.addView(lrRow)
        val tbRow = horizontalRow()
        val topInput = compactInput(tbRow, "Góra %", (a.topRatio * 100f).roundToInt().toString(), num)
        val bottomInput = compactInput(tbRow, "Dół %", (a.bottomRatio * 100f).roundToInt().toString(), num)
        card.addView(tbRow)

        val saveBtn = wideButton("Zapisz ustawienia TXT", Color.rgb(173, 20, 87)) {
            saveActiveInputs?.invoke()
            Toast.makeText(this, "Zapisano ustawienia alertu TXT.", Toast.LENGTH_SHORT).show()
            renderTabBar()
        }
        card.addView(saveBtn)
        contentContainer.addView(card)

        saveActiveInputs = {
            val alert = activeMacro.textAlert
            alert.enabled = enabledCheck.isChecked
            alert.redOnly = redOnlyCheck.isChecked
            alert.matchAll = matchAllCheck.isChecked
            alert.stopMacro = stopCheck.isChecked
            alert.alarmSound = alarmCheck.isChecked
            alert.keywords = keywordsInput.text.toString().trim()
            alert.minRedPixels = parseIntOr(minRedInput.text.toString(), alert.minRedPixels).coerceAtLeast(1)
            alert.checkIntervalMs = parseLongOr(intervalInput.text.toString(), alert.checkIntervalMs).coerceAtLeast(1000L)

            val nLeft = (parseFloatOr(leftInput.text.toString(), alert.leftRatio * 100f) / 100f).coerceIn(0f, 0.90f)
            val nTop = (parseFloatOr(topInput.text.toString(), alert.topRatio * 100f) / 100f).coerceIn(0f, 0.94f)
            val nRight = (parseFloatOr(rightInput.text.toString(), alert.rightRatio * 100f) / 100f).coerceIn(nLeft + 0.05f, 1f)
            val nBottom = (parseFloatOr(bottomInput.text.toString(), alert.bottomRatio * 100f) / 100f).coerceIn(nTop + 0.03f, 1f)
            alert.leftRatio = nLeft
            alert.topRatio = nTop
            alert.rightRatio = nRight
            alert.bottomRatio = nBottom

            saveMacroAndSync()
        }
    }

    // ==================== LISTA KROKÓW + MULTI-SELECT (LONG-PRESS) ====================

    private fun renderStepListSection(
        parent: LinearLayout,
        title: String,
        isCondition: Boolean,
        steps: MutableList<TapStep>,
        accentColor: Int,
        dragAccentColor: Int
    ) {
        val headerCard = makeCard(cardColor)
        headerCard.addView(sectionTitle(title))

        val addRow = horizontalRow()
        val addTapBtn = chipButton("+ Klik (TAP)", accentColor) {
            saveActiveInputs?.invoke()
            addNewStep(isCondition, StepType.TAP)
        }
        val addDragBtn = chipButton("+ Drag & Drop", dragAccentColor) {
            saveActiveInputs?.invoke()
            addNewStep(isCondition, StepType.DRAG)
        }
        val selectToggleBtn = chipButton(
            if (selectionMode && selectionListIsCondition == isCondition) "Anuluj" else "Zaznacz",
            Color.rgb(69, 90, 100)
        ) {
            saveActiveInputs?.invoke()
            if (selectionMode && selectionListIsCondition == isCondition) {
                clearSelection()
            } else {
                selectionMode = true
                selectionListIsCondition = isCondition
                selectedStepIds.clear()
            }
            renderTabContent()
        }
        addRow.addView(addTapBtn)
        addRow.addView(addDragBtn)
        addRow.addView(selectToggleBtn)
        headerCard.addView(addRow)

        val hint = TextView(this).apply {
            text = "Przytrzymaj dowolny krok, aby zaznaczyć wiele pozycji i je skopiować."
            setTextColor(textSecondary)
            textSize = 11f
            setPadding(0, dp(6), 0, 0)
        }
        headerCard.addView(hint)

        val inThisSelectionMode = selectionMode && selectionListIsCondition == isCondition
        if (inThisSelectionMode) {
            val selBar = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedBg(Color.rgb(38, 50, 56), 8, Color.rgb(128, 203, 196))
                setPadding(dp(8), dp(8), dp(8), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, dp(8), 0, 0) }
            }

            val selInfo = TextView(this).apply {
                text = "Zaznaczono: ${selectedStepIds.size} z ${steps.size}"
                setTextColor(Color.WHITE)
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
            }
            selBar.addView(selInfo)

            val selRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(6), 0, 0)
            }
            val allSelected = steps.isNotEmpty() && selectedStepIds.size == steps.size
            selRow.addView(chipButton(if (allSelected) "Odznacz" else "Wszystko", Color.rgb(69, 90, 100)) {
                saveActiveInputs?.invoke()
                if (allSelected) {
                    selectedStepIds.clear()
                } else {
                    selectedStepIds.clear()
                    steps.forEach { selectedStepIds.add(it.id) }
                }
                renderTabContent()
            })
            selRow.addView(chipButton("Duplikuj", Color.rgb(46, 125, 50)) {
                saveActiveInputs?.invoke()
                duplicateSelectedSteps(isCondition)
            })
            selRow.addView(chipButton("Kopiuj do…", Color.rgb(21, 101, 192)) {
                saveActiveInputs?.invoke()
                showCopySelectedDialog(isCondition)
            })
            selRow.addView(chipButton("Usuń", Color.rgb(183, 28, 28)) {
                saveActiveInputs?.invoke()
                confirmDeleteSelectedSteps(isCondition)
            })
            selBar.addView(selRow)
            headerCard.addView(selBar)
        }

        parent.addView(headerCard)

        if (steps.isEmpty()) {
            val emptyCard = makeCard(cardAltColor)
            emptyCard.addView(TextView(this).apply {
                text = "Brak kroków. Dodaj kliknięcie lub Drag & Drop powyżej albo bezpośrednio z nakładki."
                setTextColor(textSecondary)
                textSize = 12.5f
            })
            parent.addView(emptyCard)
            return
        }

        steps.forEachIndexed { index, step ->
            val isSelected = inThisSelectionMode && selectedStepIds.contains(step.id)
            val cardBg = if (isSelected) Color.rgb(33, 66, 82) else cardAltColor
            val cardStroke = if (isSelected) Color.rgb(79, 195, 247) else strokeColor

            val itemCard = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedBg(cardBg, 10, cardStroke)
                setPadding(dp(10), dp(10), dp(8), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, dp(6), 0, 0) }
            }

            if (inThisSelectionMode) {
                val cb = CheckBox(this).apply {
                    isChecked = isSelected
                    isClickable = false
                    isFocusable = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        buttonTintList = ColorStateList.valueOf(Color.rgb(128, 222, 234))
                    }
                }
                itemCard.addView(cb)
            }

            val badgeColor = if (step.type == StepType.DRAG) dragAccentColor else accentColor
            val badge = TextView(this).apply {
                text = if (step.type == StepType.DRAG) "${index + 1}D" else "${index + 1}"
                setTextColor(Color.WHITE)
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = roundedBg(badgeColor, 6)
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply {
                    setMargins(dp(2), 0, dp(8), 0)
                }
            }
            itemCard.addView(badge)

            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val titleTv = TextView(this).apply {
                val typeTag = if (step.type == StepType.DRAG) "[DRAG]" else "[TAP]"
                text = "${step.label}  $typeTag"
                setTextColor(textPrimary)
                textSize = 13.5f
                typeface = Typeface.DEFAULT_BOLD
            }
            val coordsText = if (step.type == StepType.DRAG) {
                "(${step.x.toInt()}, ${step.y.toInt()}) → (${step.endX.toInt()}, ${step.endY.toInt()})"
            } else {
                "(${step.x.toInt()}, ${step.y.toInt()})"
            }
            val detailTv = TextView(this).apply {
                text = "$coordsText  •  pauza: ${step.delayMs} ms (±${step.jitterMs})  •  czas: ${step.durationMs} ms"
                setTextColor(textSecondary)
                textSize = 11f
            }
            textCol.addView(titleTv)
            textCol.addView(detailTv)
            itemCard.addView(textCol)

            if (!inThisSelectionMode) {
                val orderCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                }
                orderCol.addView(miniIconBtn("▲") {
                    if (index > 0) {
                        saveActiveInputs?.invoke()
                        val tmp = steps[index - 1]
                        steps[index - 1] = steps[index]
                        steps[index] = tmp
                        saveMacroAndSync()
                        renderTabContent()
                    }
                })
                orderCol.addView(miniIconBtn("▼") {
                    if (index < steps.lastIndex) {
                        saveActiveInputs?.invoke()
                        val tmp = steps[index + 1]
                        steps[index + 1] = steps[index]
                        steps[index] = tmp
                        saveMacroAndSync()
                        renderTabContent()
                    }
                })
                itemCard.addView(orderCol)
            }

            itemCard.setOnClickListener {
                saveActiveInputs?.invoke()
                if (inThisSelectionMode) {
                    if (selectedStepIds.contains(step.id)) {
                        selectedStepIds.remove(step.id)
                    } else {
                        selectedStepIds.add(step.id)
                    }
                    renderTabContent()
                } else {
                    showEditStepDialog(step, isCondition)
                }
            }

            itemCard.setOnLongClickListener {
                saveActiveInputs?.invoke()
                if (!selectionMode || selectionListIsCondition != isCondition) {
                    selectionMode = true
                    selectionListIsCondition = isCondition
                    selectedStepIds.clear()
                }
                selectedStepIds.add(step.id)
                renderTabContent()
                true
            }

            parent.addView(itemCard)
        }
    }

    private fun addNewStep(isCondition: Boolean, type: StepType) {
        val dm = resources.displayMetrics
        val list = if (isCondition) activeMacro.condition.steps else activeMacro.mainSteps
        val sx = (dm.widthPixels * 0.5f).coerceAtLeast(40f)
        val sy = (dm.heightPixels * 0.5f).coerceAtLeast(40f)
        val ex = (sx + dp(60)).coerceAtMost((dm.widthPixels - 40).toFloat())
        val ey = (sy - dp(50)).coerceAtLeast(40f)

        val defaultName = when {
            isCondition && type == StepType.DRAG -> "Przeciągnij M${list.size + 1}"
            isCondition -> "Menu ${list.size + 1}"
            type == StepType.DRAG -> "Przeciągnij ${list.size + 1}"
            else -> "Krok ${list.size + 1}"
        }
        val newStep = TapStep(
            label = defaultName,
            type = type,
            x = sx,
            y = sy,
            endX = if (type == StepType.DRAG) ex else sx,
            endY = if (type == StepType.DRAG) ey else sy,
            delayMs = if (isCondition) 800L else 1500L,
            jitterMs = 150L,
            durationMs = if (type == StepType.DRAG) 350L else 80L
        )
        list.add(newStep)
        saveMacroAndSync()
        renderTabBar()
        renderTabContent()
    }

    private fun duplicateSelectedSteps(isCondition: Boolean) {
        val list = if (isCondition) activeMacro.condition.steps else activeMacro.mainSteps
        val chosen = list.filter { selectedStepIds.contains(it.id) }
        if (chosen.isEmpty()) {
            Toast.makeText(this, "Zaznacz najpierw co najmniej jeden krok.", Toast.LENGTH_SHORT).show()
            return
        }
        chosen.forEach { list.add(it.deepCopy(newId = true, nameSuffix = " (kopia)")) }
        val count = chosen.size
        clearSelection()
        saveMacroAndSync()
        renderTabBar()
        renderTabContent()
        Toast.makeText(this, "Zduplikowano $count krok(ów).", Toast.LENGTH_SHORT).show()
    }

    private fun showCopySelectedDialog(sourceIsCondition: Boolean) {
        val sourceList = if (sourceIsCondition) activeMacro.condition.steps else activeMacro.mainSteps
        val chosen = sourceList.filter { selectedStepIds.contains(it.id) }
        if (chosen.isEmpty()) {
            Toast.makeText(this, "Zaznacz najpierw co najmniej jeden krok.", Toast.LENGTH_SHORT).show()
            return
        }

        val macros = MacroStore.loadMacros(this)
        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()

        labels.add("Bieżące makro → Kroki główne")
        actions.add {
            val suffix = if (!sourceIsCondition) " (kopia)" else ""
            chosen.forEach { activeMacro.mainSteps.add(it.deepCopy(newId = true, nameSuffix = suffix)) }
            clearSelection()
            saveMacroAndSync()
            renderTabBar()
            renderTabContent()
            Toast.makeText(this, "Skopiowano ${chosen.size} krok(ów) do głównych.", Toast.LENGTH_SHORT).show()
        }

        labels.add("Bieżące makro → Kroki warunkowe (M)")
        actions.add {
            val suffix = if (sourceIsCondition) " (kopia)" else ""
            chosen.forEach { activeMacro.condition.steps.add(it.deepCopy(newId = true, nameSuffix = suffix)) }
            clearSelection()
            saveMacroAndSync()
            renderTabBar()
            renderTabContent()
            Toast.makeText(this, "Skopiowano ${chosen.size} krok(ów) do sekcji M.", Toast.LENGTH_SHORT).show()
        }

        macros.filter { it.id != activeMacro.id }.forEach { target ->
            labels.add("Makro „${target.name}” → Kroki główne")
            actions.add {
                chosen.forEach { target.mainSteps.add(it.deepCopy(newId = true)) }
                MacroStore.saveMacros(this, macros)
                clearSelection()
                renderTabContent()
                Toast.makeText(this, "Skopiowano ${chosen.size} krok(ów) do „${target.name}”.", Toast.LENGTH_SHORT).show()
            }
        }

        AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("Kopiuj ${chosen.size} zaznaczonych kroków do…")
            .setItems(labels.toTypedArray()) { _, which ->
                actions[which]()
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    private fun confirmDeleteSelectedSteps(isCondition: Boolean) {
        val list = if (isCondition) activeMacro.condition.steps else activeMacro.mainSteps
        val count = list.count { selectedStepIds.contains(it.id) }
        if (count == 0) {
            Toast.makeText(this, "Brak zaznaczonych kroków.", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("Usuń zaznaczone kroki")
            .setMessage("Usunąć $count zaznaczonych krok(ów)?")
            .setPositiveButton("Usuń") { _, _ ->
                list.removeAll { selectedStepIds.contains(it.id) }
                clearSelection()
                saveMacroAndSync()
                renderTabBar()
                renderTabContent()
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    private fun showEditStepDialog(step: TapStep, isCondition: Boolean) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }

        val typeGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val rTap = RadioButton(this).apply { text = "Kliknięcie (TAP)" }
        val rDrag = RadioButton(this).apply { text = "Drag & Drop" }
        typeGroup.addView(rTap)
        typeGroup.addView(rDrag)
        if (step.type == StepType.DRAG) rDrag.isChecked = true else rTap.isChecked = true
        layout.addView(typeGroup)

        val num = InputType.TYPE_CLASS_NUMBER
        val dec = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL

        val labelInput = dialogInput(layout, "Nazwa kroku", step.label, InputType.TYPE_CLASS_TEXT)
        val xInput = dialogInput(layout, "Start X (px)", step.x.toInt().toString(), dec)
        val yInput = dialogInput(layout, "Start Y (px)", step.y.toInt().toString(), dec)
        val endXInput = dialogInput(layout, "Koniec X (px, tylko Drag & Drop)", step.endX.toInt().toString(), dec)
        val endYInput = dialogInput(layout, "Koniec Y (px, tylko Drag & Drop)", step.endY.toInt().toString(), dec)
        val delayInput = dialogInput(layout, "Opóźnienie po kroku (ms)", step.delayMs.toString(), num)
        val jitterInput = dialogInput(layout, "Losowy rozrzut ± (ms)", step.jitterMs.toString(), num)
        val durationInput = dialogInput(layout, "Czas przytrzymania / ruchu (ms)", step.durationMs.toString(), num)

        val scroll = ScrollView(this).apply { addView(layout) }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle(if (isCondition) "Edytuj krok warunkowy (M)" else "Edytuj krok główny")
            .setView(scroll)
            .setPositiveButton("Zapisz") { _, _ ->
                val list = if (isCondition) activeMacro.condition.steps else activeMacro.mainSteps
                val target = list.firstOrNull { it.id == step.id } ?: return@setPositiveButton
                val newType = if (rDrag.isChecked) StepType.DRAG else StepType.TAP
                target.label = labelInput.text.toString().trim().ifBlank { target.label }
                target.x = parseFloatOr(xInput.text.toString(), target.x).coerceAtLeast(0f)
                target.y = parseFloatOr(yInput.text.toString(), target.y).coerceAtLeast(0f)
                target.endX = parseFloatOr(endXInput.text.toString(), target.endX).coerceAtLeast(0f)
                target.endY = parseFloatOr(endYInput.text.toString(), target.endY).coerceAtLeast(0f)
                if (newType == StepType.DRAG && target.type != StepType.DRAG &&
                    target.endX == target.x && target.endY == target.y
                ) {
                    target.endX = target.x + dp(55)
                    target.endY = (target.y - dp(45)).coerceAtLeast(40f)
                }
                target.type = newType
                target.delayMs = parseLongOr(delayInput.text.toString(), target.delayMs).coerceAtLeast(0L)
                target.jitterMs = parseLongOr(jitterInput.text.toString(), target.jitterMs).coerceAtLeast(0L)
                val maxDur = if (newType == StepType.DRAG) 5000L else 1000L
                target.durationMs = parseLongOr(durationInput.text.toString(), target.durationMs).coerceIn(20L, maxDur)
                saveMacroAndSync()
                renderTabContent()
            }
            .setNeutralButton("Duplikuj") { _, _ ->
                val list = if (isCondition) activeMacro.condition.steps else activeMacro.mainSteps
                list.add(step.deepCopy(newId = true, nameSuffix = " (kopia)"))
                saveMacroAndSync()
                renderTabBar()
                renderTabContent()
            }
            .setNegativeButton("Usuń") { _, _ ->
                val list = if (isCondition) activeMacro.condition.steps else activeMacro.mainSteps
                list.removeAll { it.id == step.id }
                saveMacroAndSync()
                renderTabBar()
                renderTabContent()
            }
            .show()
    }

    // ==================== ZARZĄDZANIE MAKRAMI & JSON ====================

    private fun showMacroPickerDialog() {
        val macros = MacroStore.loadMacros(this)
        val names = macros.map { if (it.id == activeMacro.id) "● ${it.name}" else it.name }.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("Wybierz makro")
            .setItems(names) { _, idx ->
                val chosen = macros[idx]
                MacroStore.setActiveMacroId(this, chosen.id)
                activeMacro = chosen
                clearSelection()
                AutoTapService.instance?.refreshOverlayIfVisible()
                renderAll()
            }
            .setNegativeButton("Zamknij", null)
            .show()
    }

    private fun showCreateMacroDialog() {
        val et = EditText(this).apply { hint = "Nazwa nowego makra" }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("Nowe makro")
            .setView(et)
            .setPositiveButton("Utwórz") { _, _ ->
                val name = et.text.toString().trim().ifBlank { "Nowe makro" }
                val newMacro = Macro(name = name)
                MacroStore.saveSingleMacro(this, newMacro)
                activeMacro = newMacro
                clearSelection()
                AutoTapService.instance?.refreshOverlayIfVisible()
                renderAll()
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    private fun showRenameMacroDialog() {
        val et = EditText(this).apply { setText(activeMacro.name) }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("Zmień nazwę makra")
            .setView(et)
            .setPositiveButton("Zapisz") { _, _ ->
                activeMacro.name = et.text.toString().trim().ifBlank { activeMacro.name }
                saveMacroAndSync()
                renderMacroHeader()
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    private fun confirmDeleteMacro() {
        val macros = MacroStore.loadMacros(this)
        if (macros.size <= 1) {
            Toast.makeText(this, "Musi pozostać co najmniej jedno makro.", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("Usuń makro")
            .setMessage("Czy na pewno usunąć „${activeMacro.name}”?")
            .setPositiveButton("Usuń") { _, _ ->
                MacroStore.deleteMacro(this, activeMacro.id)
                activeMacro = MacroStore.getActiveMacro(this)
                clearSelection()
                AutoTapService.instance?.refreshOverlayIfVisible()
                renderAll()
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    private fun showJsonMenuDialog() {
        val options = arrayOf(
            "Eksportuj wszystkie makra do pliku (.json)",
            "Kopiuj wszystkie makra (JSON) do schowka",
            "Importuj z pliku (.json)",
            "Wklej JSON ze schowka / ręcznie"
        )
        AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("Kopia zapasowa JSON")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> launchExportFilePicker()
                    1 -> copyAllMacrosToClipboard()
                    2 -> launchImportFilePicker()
                    3 -> showPasteJsonDialog()
                }
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    private fun buildAllMacrosJson(): String {
        val arr = JSONArray()
        MacroStore.loadMacros(this).forEach { arr.put(MacroStore.macroToJson(it)) }
        return arr.toString(2)
    }

    private fun copyAllMacrosToClipboard() {
        val json = buildAllMacrosJson()
        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cb.setPrimaryClip(ClipData.newPlainText("RuneMini JSON", json))
        Toast.makeText(this, "Skopiowano JSON do schowka.", Toast.LENGTH_SHORT).show()
    }

    private fun launchExportFilePicker() {
        try {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "runemini_makra.json")
            }
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_EXPORT_JSON)
        } catch (e: Exception) {
            Toast.makeText(this, "Nie można otworzyć zapisu: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun launchImportFilePicker() {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain"))
            }
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_IMPORT_JSON)
        } catch (e: Exception) {
            Toast.makeText(this, "Nie można otworzyć pliku: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun writeJsonToUri(uri: Uri) {
        try {
            val json = buildAllMacrosJson()
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(this, "Wyeksportowano makra do pliku.", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Błąd eksportu: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun readJsonFromUri(uri: Uri) {
        try {
            val raw = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText()
            } ?: ""
            importJsonString(raw)
        } catch (e: Exception) {
            Toast.makeText(this, "Błąd odczytu: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showPasteJsonDialog() {
        val et = EditText(this).apply {
            hint = "Wklej tutaj zawartość JSON…"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 4
            maxLines = 8
            gravity = Gravity.TOP or Gravity.START
        }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("Importuj JSON")
            .setView(et)
            .setPositiveButton("Importuj") { _, _ ->
                importJsonString(et.text.toString())
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    private fun importJsonString(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            Toast.makeText(this, "Pusty JSON.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val existing = MacroStore.loadMacros(this)
            val imported = mutableListOf<Macro>()

            if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                for (i in 0 until arr.length()) {
                    imported.add(MacroStore.macroFromJson(arr.getJSONObject(i), generateNewId = true))
                }
            } else {
                val obj = JSONObject(trimmed)
                val nestedArr = obj.optJSONArray("macros")
                if (nestedArr != null) {
                    for (i in 0 until nestedArr.length()) {
                        imported.add(MacroStore.macroFromJson(nestedArr.getJSONObject(i), generateNewId = true))
                    }
                } else {
                    imported.add(MacroStore.macroFromJson(obj, generateNewId = true))
                }
            }

            if (imported.isEmpty()) {
                Toast.makeText(this, "Nie znaleziono makr w pliku JSON.", Toast.LENGTH_SHORT).show()
                return
            }

            existing.addAll(imported)
            MacroStore.saveMacros(this, existing)
            val last = imported.last()
            MacroStore.setActiveMacroId(this, last.id)
            activeMacro = last
            clearSelection()
            AutoTapService.instance?.refreshOverlayIfVisible()
            renderAll()
            Toast.makeText(this, "Zaimportowano ${imported.size} makr.", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Nieprawidłowy JSON: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // ==================== UPRAWNIENIA & NAKŁADKA ====================

    private fun launchOverlay() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Najpierw nadaj uprawnienie wyświetlania nad innymi aplikacjami.", Toast.LENGTH_LONG).show()
            openOverlayPermission()
            return
        }
        val service = AutoTapService.instance
        if (service == null) {
            Toast.makeText(this, "Najpierw włącz usługę dostępności RuneMini.", Toast.LENGTH_LONG).show()
            openAccessibilitySettings()
            return
        }
        service.showOverlay(alsoShowMarkers = true)
        suppressAutoSaveOnPause = true
        moveTaskToBack(true)
    }

    private fun isAccessibilityEnabled(): Boolean {
        if (AutoTapService.instance != null) return true
        val expected = ComponentName(this, AutoTapService::class.java)
        val raw = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(raw)
        while (splitter.hasNext()) {
            val comp = ComponentName.unflattenFromString(splitter.next())
            if (comp == expected) return true
        }
        return false
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun openOverlayPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        try {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (_: Exception) {
        }
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: Exception) {
        }
    }

    private fun openBatterySettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        try {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (_: Exception) {
        }
    }

    // ==================== POMOCNIKI UI ====================

    private fun saveMacroAndSync() {
        MacroStore.saveSingleMacro(this, activeMacro)
        AutoTapService.instance?.refreshOverlayIfVisible()
    }

    private fun clearSelection() {
        selectionMode = false
        selectedStepIds.clear()
    }

    private fun sanitizeSelection() {
        val list = if (selectionListIsCondition) activeMacro.condition.steps else activeMacro.mainSteps
        val validIds = list.map { it.id }.toSet()
        selectedStepIds.retainAll(validIds)
        if (list.isEmpty()) clearSelection()
    }

    private fun makeCard(color: Int): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(color, 12, strokeColor)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(6), 0, 0) }
        }
    }

    private fun sectionTitle(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(textPrimary)
            textSize = 14.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(6))
        }
    }

    private fun smallLabel(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(Color.rgb(144, 202, 249))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(8), 0, dp(3))
        }
    }

    private fun makeCheckBox(label: String, checked: Boolean): CheckBox {
        return CheckBox(this).apply {
            text = label
            setTextColor(textPrimary)
            textSize = 12.5f
            isChecked = checked
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                buttonTintList = ColorStateList.valueOf(Color.rgb(77, 182, 172))
            }
        }
    }

    private fun makeRadio(label: String): RadioButton {
        return RadioButton(this).apply {
            text = label
            setTextColor(textPrimary)
            textSize = 12.5f
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                buttonTintList = ColorStateList.valueOf(Color.rgb(100, 181, 246))
            }
        }
    }

    private fun horizontalRow(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(4), 0, 0) }
        }
    }

    private fun labeledInput(parent: LinearLayout, label: String, value: String, type: Int): EditText {
        val tv = TextView(this).apply {
            text = label
            setTextColor(textSecondary)
            textSize = 11.5f
            setPadding(0, dp(6), 0, dp(2))
        }
        val et = styledEditText(value, type)
        parent.addView(tv)
        parent.addView(et)
        return et
    }

    private fun compactInput(row: LinearLayout, label: String, value: String, type: Int): EditText {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(2), 0, dp(2), 0)
            }
        }
        val tv = TextView(this).apply {
            text = label
            setTextColor(textSecondary)
            textSize = 11f
            setPadding(dp(2), 0, 0, dp(2))
        }
        val et = styledEditText(value, type)
        col.addView(tv)
        col.addView(et)
        row.addView(col)
        return et
    }

    private fun styledEditText(value: String, type: Int): EditText {
        return EditText(this).apply {
            inputType = type
            setText(value)
            setTextColor(textPrimary)
            setHintTextColor(Color.rgb(120, 144, 156))
            textSize = 13f
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = roundedBg(inputBgColor, 8, strokeColor)
        }
    }

    private fun dialogInput(parent: LinearLayout, label: String, value: String, type: Int): EditText {
        val tv = TextView(this).apply {
            text = label
            textSize = 12f
            setPadding(0, dp(8), 0, dp(2))
        }
        val et = EditText(this).apply {
            inputType = type
            setText(value)
        }
        parent.addView(tv)
        parent.addView(et)
        return et
    }

    private fun actionButton(label: String, color: Int, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = roundedBg(color, 8)
            setOnClickListener { onClick() }
        }
    }

    private fun wideButton(label: String, color: Int, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            background = roundedBg(color, 8)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(42)
            ).apply { setMargins(0, dp(8), 0, 0) }
            setOnClickListener { onClick() }
        }
    }

    private fun chipButton(label: String, color: Int, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            minimumWidth = 0
            minWidth = 0
            minimumHeight = 0
            minHeight = 0
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = roundedBg(color, 8)
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply {
                setMargins(dp(2), 0, dp(2), 0)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun miniIconBtn(label: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            setTextColor(textSecondary)
            textSize = 10f
            minimumWidth = 0
            minWidth = 0
            minimumHeight = 0
            minHeight = 0
            setPadding(0, 0, 0, 0)
            background = roundedBg(Color.rgb(44, 54, 66), 6)
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(24)).apply {
                setMargins(dp(4), dp(2), 0, dp(2))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun roundedBg(fill: Int, radiusDp: Int, stroke: Int? = null): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fill)
            if (stroke != null) setStroke(dp(1), stroke)
        }
    }

    private fun parseFloatOr(raw: String, fallback: Float): Float {
        return raw.trim().replace(',', '.').toFloatOrNull() ?: fallback
    }

    private fun parseLongOr(raw: String, fallback: Long): Long {
        return raw.trim().toLongOrNull() ?: fallback
    }

    private fun parseIntOr(raw: String, fallback: Int): Int {
        return raw.trim().toIntOrNull() ?: fallback
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQ_EXPORT_JSON = 1001
        private const val REQ_IMPORT_JSON = 1002
    }
}
