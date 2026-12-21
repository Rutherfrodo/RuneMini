package pl.mojbot.tapper

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import kotlin.math.roundToInt

class MainActivity : Activity() {

    private lateinit var rootContainer: LinearLayout
    private var ignoreSpinnerEvent = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(244, 246, 249))
        }
        rootContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(24), dp(14), dp(28))
        }
        scroll.addView(rootContainer)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    private fun refreshUi() {
        rootContainer.removeAllViews()

        val macros = MacroStore.loadMacros(this)
        val activeMacro = MacroStore.getActiveMacro(this)
        val service = AutoTapService.instance
        val hasAccessibility = service != null
        val hasOverlay = Settings.canDrawOverlays(this)

        val title = TextView(this).apply {
            text = "RuneMini — Edytor Makr"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(30, 36, 44))
            setPadding(0, 0, 0, dp(10))
        }
        rootContainer.addView(title)

        // Karta 1: Uprawnienia i uruchomienie nakładki
        val permCard = makeCard()
        permCard.addView(sectionHeader("Uprawnienia"))

        permCard.addView(statusRow(
            label = "1. Usługa dostępności: ${if (hasAccessibility) "Włączona" else "Wyłączona"}",
            ok = hasAccessibility,
            btnText = "Ustaw"
        ) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })

        permCard.addView(statusRow(
            label = "2. Nad innymi aplikacjami: ${if (hasOverlay) "Włączone" else "Wyłączone"}",
            ok = hasOverlay,
            btnText = "Ustaw"
        ) {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        })

        val openOverlayBtn = actionButton("Otwórz pływający pasek nad grą", Color.rgb(46, 125, 50)) {
            val svc = AutoTapService.instance
            if (svc == null) {
                Toast.makeText(this, "Najpierw włącz usługę dostępności!", Toast.LENGTH_SHORT).show()
                return@actionButton
            }
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Najpierw zezwól na wyświetlanie nad innymi aplikacjami!", Toast.LENGTH_SHORT).show()
                return@actionButton
            }
            svc.showOverlay(alsoShowMarkers = true)
            moveTaskToBack(true)
        }
        permCard.addView(openOverlayBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) })
        rootContainer.addView(permCard)

        // Karta 2: Wybór i zapis makr
        val macroCard = makeCard()
        macroCard.addView(sectionHeader("Zapisane makra"))

        val spinner = Spinner(this)
        val names = macros.map { it.name }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
        ignoreSpinnerEvent = true
        spinner.adapter = adapter
        val activeIndex = macros.indexOfFirst { it.id == activeMacro.id }.coerceAtLeast(0)
        spinner.setSelection(activeIndex)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (ignoreSpinnerEvent) {
                    ignoreSpinnerEvent = false
                    return
                }
                val selected = macros.getOrNull(position) ?: return
                MacroStore.setActiveMacroId(this@MainActivity, selected.id)
                AutoTapService.instance?.refreshOverlayIfVisible()
                refreshUi()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        macroCard.addView(spinner)

        val macroBtnRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, 0)
        }
        macroBtnRow1.addView(weightBtn("Nowe", Color.rgb(0, 137, 123)) {
            val newMacro = Macro(
                name = "Makro ${macros.size + 1}",
                mainSteps = mutableListOf(TapStep(label = "Krok 1", x = 540f, y = 1400f, delayMs = 2000L))
            )
            MacroStore.saveSingleMacro(this, newMacro)
            AutoTapService.instance?.refreshOverlayIfVisible()
            refreshUi()
        })
        macroBtnRow1.addView(weightBtn("Nazwa / Pętla", Color.rgb(69, 90, 100)) {
            showMacroSettingsDialog(activeMacro)
        })
        macroBtnRow1.addView(weightBtn("Usuń", Color.rgb(183, 28, 28)) {
            if (macros.size <= 1) {
                Toast.makeText(this, "Musi pozostać przynajmniej jedno makro.", Toast.LENGTH_SHORT).show()
            } else {
                MacroStore.deleteMacro(this, activeMacro.id)
                AutoTapService.instance?.refreshOverlayIfVisible()
                refreshUi()
            }
        })
        macroCard.addView(macroBtnRow1)

        val macroBtnRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, 0)
        }
        macroBtnRow2.addView(weightBtn("Eksport JSON", Color.rgb(21, 101, 192)) {
            val json = MacroStore.macroToJson(activeMacro).toString(2)
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("RuneMini Macro", json))
            Toast.makeText(this, "Skopiowano makro do schowka!", Toast.LENGTH_SHORT).show()
        })
        macroBtnRow2.addView(weightBtn("Import JSON", Color.rgb(21, 101, 192)) {
            showImportDialog()
        })
        macroCard.addView(macroBtnRow2)

        val loopInfo = TextView(this).apply {
            text = if (activeMacro.repeatCount == 0) "Pętla: bez końca"
            else "Pętla: ${activeMacro.repeatCount} cykli"
            textSize = 12f
            setTextColor(Color.rgb(80, 90, 100))
            setPadding(0, dp(6), 0, 0)
        }
        macroCard.addView(loopInfo)
        rootContainer.addView(macroCard)

        // Karta 3: Główna sekwencja
        val mainCard = makeCard()
        mainCard.addView(sectionHeader("Główna sekwencja (${activeMacro.mainSteps.size})"))

        if (activeMacro.mainSteps.isEmpty()) {
            mainCard.addView(emptyHint("Brak kroków. Dodaj poniżej lub przyciskiem +1 na pasku nad grą."))
        } else {
            activeMacro.mainSteps.forEachIndexed { idx, step ->
                mainCard.addView(stepRow("${idx + 1}", step, Color.rgb(0, 137, 123)) {
                    showEditStepDialog(activeMacro, activeMacro.mainSteps, idx, false)
                })
            }
        }
        mainCard.addView(actionButton("+ Dodaj kliknięcie", Color.rgb(0, 137, 123)) {
            activeMacro.mainSteps.add(
                TapStep(
                    label = "Krok ${activeMacro.mainSteps.size + 1}",
                    x = 540f,
                    y = 1400f,
                    delayMs = 2000L,
                    jitterMs = 150L
                )
            )
            MacroStore.saveSingleMacro(this, activeMacro)
            AutoTapService.instance?.refreshOverlayIfVisible()
            refreshUi()
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) })
        rootContainer.addView(mainCard)

        // Karta 4: Warunek koloru (mana)
        val cond = activeMacro.condition
        val condCard = makeCard()
        condCard.addView(sectionHeader("Warunek koloru (np. pełna mana)"))

        val androidNote = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            " (wymaga Androida 11+)"
        } else ""
        val condToggle = CheckBox(this).apply {
            text = "Aktywuj warunek koloru$androidNote"
            isChecked = cond.enabled
            setOnCheckedChangeListener { _, isChecked ->
                cond.enabled = isChecked
                MacroStore.saveSingleMacro(this@MainActivity, activeMacro)
                AutoTapService.instance?.refreshOverlayIfVisible()
                refreshUi()
            }
        }
        condCard.addView(condToggle)

        val colorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(6))
        }
        val swatch = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(4).toFloat()
                setColor(cond.targetColor)
                setStroke(dp(1), Color.DKGRAY)
            }
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply {
                rightMargin = dp(8)
            }
        }
        val condInfo = TextView(this).apply {
            text = "${ColorUtils.toHex(cond.targetColor)} | (${cond.x.toInt()}, ${cond.y.toInt()}) | " +
                "tol: ${cond.tolerance} | co ${cond.checkIntervalMs} ms | cd ${cond.cooldownMs} ms"
            textSize = 12f
            setTextColor(Color.rgb(60, 70, 80))
        }
        colorRow.addView(swatch)
        colorRow.addView(condInfo)
        condCard.addView(colorRow)

        condCard.addView(actionButton("Ustawienia warunku", Color.rgb(21, 101, 192)) {
            showEditConditionDialog(activeMacro)
        })

        condCard.addView(TextView(this).apply {
            text = "Kliknięcia po spełnieniu warunku (${cond.steps.size}):"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(10), 0, dp(4))
        })

        if (cond.steps.isEmpty()) {
            condCard.addView(emptyHint("Brak kroków warunkowych."))
        } else {
            cond.steps.forEachIndexed { idx, step ->
                condCard.addView(stepRow("M${idx + 1}", step, Color.rgb(245, 124, 0)) {
                    showEditStepDialog(activeMacro, cond.steps, idx, true)
                })
            }
        }

        condCard.addView(actionButton("+ Dodaj krok warunkowy", Color.rgb(245, 124, 0)) {
            cond.steps.add(
                TapStep(
                    label = "Menu ${cond.steps.size + 1}",
                    x = 300f,
                    y = 1700f,
                    delayMs = 800L,
                    jitterMs = 150L
                )
            )
            MacroStore.saveSingleMacro(this, activeMacro)
            AutoTapService.instance?.refreshOverlayIfVisible()
            refreshUi()
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) })
        rootContainer.addView(condCard)

        // Karta 5: Wykrywanie czerwonego tekstu / słów (OCR)
        val alert = activeMacro.textAlert
        val alertCard = makeCard()
        alertCard.addView(sectionHeader("Wykrywanie czerwonego tekstu / słów (OCR)"))

        val alertToggle = CheckBox(this).apply {
            text = "Włącz wykrywanie komunikatu$androidNote"
            isChecked = alert.enabled
            setOnCheckedChangeListener { _, isChecked ->
                alert.enabled = isChecked
                MacroStore.saveSingleMacro(this@MainActivity, activeMacro)
                AutoTapService.instance?.refreshOverlayIfVisible()
                refreshUi()
            }
        }
        alertCard.addView(alertToggle)

        val kwText = if (alert.keywords.isBlank()) "(dowolny czerwony tekst)" else alert.keywords
        val alertInfo = TextView(this).apply {
            text = "Obszar X: ${(alert.leftRatio * 100).roundToInt()}–${(alert.rightRatio * 100).roundToInt()}% | " +
                "Y: ${(alert.topRatio * 100).roundToInt()}–${(alert.bottomRatio * 100).roundToInt()}%\n" +
                "Słowa: $kwText | min. czerw. px: ${alert.minRedPixels} | co ${alert.checkIntervalMs} ms\n" +
                "Po wykryciu: ${if (alert.stopMacro) "STOP makra" else "nie przerywaj"} + " +
                if (alert.alarmSound) "alarm/wibracja" else "bez dźwięku"
            textSize = 12f
            setTextColor(Color.rgb(60, 70, 80))
            setPadding(0, dp(2), 0, dp(8))
        }
        alertCard.addView(alertInfo)

        alertCard.addView(actionButton("Ustawienia wykrywania tekstu", Color.rgb(173, 20, 87)) {
            showEditTextAlertDialog(activeMacro)
        })
        rootContainer.addView(alertCard)
    }

    private fun showMacroSettingsDialog(macro: Macro) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        val nameInput = labeledInput(layout, "Nazwa makra", macro.name, InputType.TYPE_CLASS_TEXT)
        val repeatInput = labeledInput(
            layout,
            "Liczba cykli (0 = bez końca)",
            macro.repeatCount.toString(),
            InputType.TYPE_CLASS_NUMBER
        )

        AlertDialog.Builder(this)
            .setTitle("Ustawienia makra")
            .setView(layout)
            .setPositiveButton("Zapisz") { _, _ ->
                macro.name = nameInput.text.toString().trim().ifBlank { macro.name }
                macro.repeatCount = repeatInput.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: macro.repeatCount
                MacroStore.saveSingleMacro(this, macro)
                refreshUi()
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    private fun showImportDialog() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        val input = EditText(this).apply {
            hint = "Wklej JSON makra..."
            minLines = 5
            if (clip.trim().startsWith("{")) setText(clip)
        }
        val pad = LinearLayout(this).apply {
            setPadding(dp(16), dp(8), dp(16), dp(4))
            addView(input, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        AlertDialog.Builder(this)
            .setTitle("Import makra z JSON")
            .setView(pad)
            .setPositiveButton("Importuj") { _, _ ->
                try {
                    val obj = JSONObject(input.text.toString())
                    val imported = MacroStore.macroFromJson(obj, generateNewId = true)
                    MacroStore.saveSingleMacro(this, imported)
                    AutoTapService.instance?.refreshOverlayIfVisible()
                    Toast.makeText(this, "Zaimportowano: ${imported.name}", Toast.LENGTH_SHORT).show()
                    refreshUi()
                } catch (e: Exception) {
                    Toast.makeText(this, "Nieprawidłowy JSON: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    private fun showEditStepDialog(
        macro: Macro,
        list: MutableList<TapStep>,
        index: Int,
        isCondition: Boolean
    ) {
        val step = list.getOrNull(index) ?: return
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }

        val labelInput = labeledInput(layout, "Nazwa kroku", step.label, InputType.TYPE_CLASS_TEXT)
        val xInput = labeledInput(layout, "Pozycja X (px)", step.x.toInt().toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val yInput = labeledInput(layout, "Pozycja Y (px)", step.y.toInt().toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val delayInput = labeledInput(layout, "Opóźnienie po kliknięciu (ms)", step.delayMs.toString(), InputType.TYPE_CLASS_NUMBER)
        val jitterInput = labeledInput(layout, "Losowy rozrzut ± (ms)", step.jitterMs.toString(), InputType.TYPE_CLASS_NUMBER)
        val durInput = labeledInput(layout, "Czas przytrzymania (ms)", step.durationMs.toString(), InputType.TYPE_CLASS_NUMBER)

        val moveRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        var dialogRef: AlertDialog? = null
        moveRow.addView(weightBtn("↑ Wyżej", Color.rgb(69, 90, 100)) {
            if (index > 0) {
                val tmp = list[index - 1]
                list[index - 1] = list[index]
                list[index] = tmp
                MacroStore.saveSingleMacro(this, macro)
                AutoTapService.instance?.refreshOverlayIfVisible()
                dialogRef?.dismiss()
                refreshUi()
            }
        })
        moveRow.addView(weightBtn("↓ Niżej", Color.rgb(69, 90, 100)) {
            if (index < list.lastIndex) {
                val tmp = list[index + 1]
                list[index + 1] = list[index]
                list[index] = tmp
                MacroStore.saveSingleMacro(this, macro)
                AutoTapService.instance?.refreshOverlayIfVisible()
                dialogRef?.dismiss()
                refreshUi()
            }
        })
        layout.addView(moveRow)

        val scroll = ScrollView(this).apply { addView(layout) }
        dialogRef = AlertDialog.Builder(this)
            .setTitle(if (isCondition) "Edycja kroku warunkowego" else "Edycja kroku głównego")
            .setView(scroll)
            .setPositiveButton("Zapisz") { _, _ ->
                step.label = labelInput.text.toString().trim().ifBlank { step.label }
                step.x = parseFloatOr(xInput.text.toString(), step.x)
                step.y = parseFloatOr(yInput.text.toString(), step.y)
                step.delayMs = delayInput.text.toString().toLongOrNull()?.coerceAtLeast(0L) ?: step.delayMs
                step.jitterMs = jitterInput.text.toString().toLongOrNull()?.coerceAtLeast(0L) ?: step.jitterMs
                step.durationMs = durInput.text.toString().toLongOrNull()?.coerceIn(20L, 1000L) ?: step.durationMs
                MacroStore.saveSingleMacro(this, macro)
                AutoTapService.instance?.refreshOverlayIfVisible()
                refreshUi()
            }
            .setNeutralButton("Usuń") { _, _ ->
                list.removeAt(index)
                MacroStore.saveSingleMacro(this, macro)
                AutoTapService.instance?.refreshOverlayIfVisible()
                refreshUi()
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    private fun showEditConditionDialog(macro: Macro) {
        val cond = macro.condition
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }

        val xInput = labeledInput(layout, "Punkt sprawdzania X (px)", cond.x.toInt().toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val yInput = labeledInput(layout, "Punkt sprawdzania Y (px)", cond.y.toInt().toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val hexInput = labeledInput(layout, "Docelowy kolor (#RRGGBB)", ColorUtils.toHex(cond.targetColor), InputType.TYPE_CLASS_TEXT)
        val tolInput = labeledInput(layout, "Tolerancja kanału RGB (0–255)", cond.tolerance.toString(), InputType.TYPE_CLASS_NUMBER)
        val intervalInput = labeledInput(layout, "Sprawdzaj co (ms, min. 1000)", cond.checkIntervalMs.toString(), InputType.TYPE_CLASS_NUMBER)
        val cdInput = labeledInput(layout, "Cooldown po uruchomieniu (ms)", cond.cooldownMs.toString(), InputType.TYPE_CLASS_NUMBER)

        val resetCheck = CheckBox(this).apply {
            text = "Czekaj aż kolor zniknie przed ponownym użyciem"
            isChecked = cond.waitForReset
            setPadding(0, dp(6), 0, 0)
        }
        layout.addView(resetCheck)

        val scroll = ScrollView(this).apply { addView(layout) }
        AlertDialog.Builder(this)
            .setTitle("Ustawienia warunku koloru")
            .setView(scroll)
            .setPositiveButton("Zapisz") { _, _ ->
                cond.x = parseFloatOr(xInput.text.toString(), cond.x)
                cond.y = parseFloatOr(yInput.text.toString(), cond.y)
                ColorUtils.parseHex(hexInput.text.toString())?.let { cond.targetColor = it }
                cond.tolerance = tolInput.text.toString().toIntOrNull()?.coerceIn(0, 255) ?: cond.tolerance
                cond.checkIntervalMs = intervalInput.text.toString().toLongOrNull()?.coerceAtLeast(1000L) ?: cond.checkIntervalMs
                cond.cooldownMs = cdInput.text.toString().toLongOrNull()?.coerceAtLeast(0L) ?: cond.cooldownMs
                cond.waitForReset = resetCheck.isChecked
                MacroStore.saveSingleMacro(this, macro)
                AutoTapService.instance?.refreshOverlayIfVisible()
                refreshUi()
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    private fun showEditTextAlertDialog(macro: Macro) {
        val alert = macro.textAlert
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }

        val redOnlyCheck = CheckBox(this).apply {
            text = "Szukaj tylko czerwonego tekstu"
            isChecked = alert.redOnly
        }
        val matchAllCheck = CheckBox(this).apply {
            text = "Wymagaj wszystkich słów (domyślnie: dowolne)"
            isChecked = alert.matchAll
        }
        val stopCheck = CheckBox(this).apply {
            text = "Zatrzymaj makro po wykryciu"
            isChecked = alert.stopMacro
        }
        val alarmCheck = CheckBox(this).apply {
            text = "Alarm dźwiękowy i wibracja"
            isChecked = alert.alarmSound
        }
        layout.addView(redOnlyCheck)
        layout.addView(matchAllCheck)
        layout.addView(stopCheck)
        layout.addView(alarmCheck)

        val kwInput = labeledInput(
            layout,
            "Słowa kluczowe (po przecinku, puste = sam czerwony)",
            alert.keywords,
            InputType.TYPE_CLASS_TEXT
        )
        val minRedInput = labeledInput(
            layout,
            "Min. czerwonych pikseli w ramce",
            alert.minRedPixels.toString(),
            InputType.TYPE_CLASS_NUMBER
        )
        val intervalInput = labeledInput(
            layout,
            "Sprawdzaj co (ms, min. 1000)",
            alert.checkIntervalMs.toString(),
            InputType.TYPE_CLASS_NUMBER
        )
        val leftInput = labeledInput(layout, "Lewa krawędź (%)", (alert.leftRatio * 100).roundToInt().toString(), InputType.TYPE_CLASS_NUMBER)
        val topInput = labeledInput(layout, "Górna krawędź (%)", (alert.topRatio * 100).roundToInt().toString(), InputType.TYPE_CLASS_NUMBER)
        val rightInput = labeledInput(layout, "Prawa krawędź (%)", (alert.rightRatio * 100).roundToInt().toString(), InputType.TYPE_CLASS_NUMBER)
        val bottomInput = labeledInput(layout, "Dolna krawędź (%)", (alert.bottomRatio * 100).roundToInt().toString(), InputType.TYPE_CLASS_NUMBER)

        val scroll = ScrollView(this).apply { addView(layout) }
        AlertDialog.Builder(this)
            .setTitle("Ustawienia wykrywania tekstu")
            .setView(scroll)
            .setPositiveButton("Zapisz") { _, _ ->
                alert.redOnly = redOnlyCheck.isChecked
                alert.matchAll = matchAllCheck.isChecked
                alert.stopMacro = stopCheck.isChecked
                alert.alarmSound = alarmCheck.isChecked
                alert.keywords = kwInput.text.toString().trim()
                alert.minRedPixels = minRedInput.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: alert.minRedPixels
                alert.checkIntervalMs = intervalInput.text.toString().toLongOrNull()?.coerceAtLeast(1000L) ?: alert.checkIntervalMs

                val newLeft = ((leftInput.text.toString().toFloatOrNull() ?: (alert.leftRatio * 100)) / 100f).coerceIn(0f, 0.90f)
                val newTop = ((topInput.text.toString().toFloatOrNull() ?: (alert.topRatio * 100)) / 100f).coerceIn(0f, 0.94f)
                val newRight = ((rightInput.text.toString().toFloatOrNull() ?: (alert.rightRatio * 100)) / 100f).coerceIn(newLeft + 0.05f, 1f)
                val newBottom = ((bottomInput.text.toString().toFloatOrNull() ?: (alert.bottomRatio * 100)) / 100f).coerceIn(newTop + 0.03f, 1f)
                alert.leftRatio = newLeft
                alert.topRatio = newTop
                alert.rightRatio = newRight
                alert.bottomRatio = newBottom

                MacroStore.saveSingleMacro(this, macro)
                AutoTapService.instance?.refreshOverlayIfVisible()
                refreshUi()
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    private fun makeCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(Color.WHITE)
                setStroke(dp(1), Color.rgb(220, 224, 230))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
    }

    private fun sectionHeader(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(30, 36, 44))
            setPadding(0, 0, 0, dp(6))
        }
    }

    private fun emptyHint(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 12f
            setTextColor(Color.GRAY)
            setPadding(0, dp(4), 0, dp(4))
        }
    }

    private fun statusRow(label: String, ok: Boolean, btnText: String, onClick: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, dp(3))
            addView(TextView(this@MainActivity).apply {
                text = label
                textSize = 13f
                setTextColor(if (ok) Color.rgb(46, 125, 50) else Color.rgb(183, 28, 28))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(Button(this@MainActivity).apply {
                text = btnText
                isAllCaps = false
                textSize = 12f
                setTextColor(Color.WHITE)
                background = roundedColor(Color.rgb(69, 90, 100), 6)
                minimumHeight = 0
                minHeight = 0
                setPadding(dp(12), dp(6), dp(12), dp(6))
                setOnClickListener { onClick() }
            })
        }
    }

    private fun stepRow(badge: String, step: TapStep, color: Int, onClick: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8).toFloat()
                setColor(Color.rgb(248, 250, 252))
                setStroke(dp(1), Color.rgb(226, 232, 240))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(5) }
            setOnClickListener { onClick() }

            addView(TextView(this@MainActivity).apply {
                text = badge
                setTextColor(Color.WHITE)
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                }
                layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply {
                    rightMargin = dp(10)
                }
            })

            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@MainActivity).apply {
                    text = "${step.label}  (${step.x.toInt()}, ${step.y.toInt()})"
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.rgb(30, 36, 44))
                })
                addView(TextView(this@MainActivity).apply {
                    text = "Czekaj: ${step.delayMs} ms (±${step.jitterMs}) | trzymaj: ${step.durationMs} ms"
                    textSize = 11f
                    setTextColor(Color.rgb(90, 100, 112))
                })
            })

            addView(TextView(this@MainActivity).apply {
                text = "Edytuj"
                textSize = 11f
                setTextColor(Color.rgb(21, 101, 192))
            })
        }
    }

    private fun actionButton(label: String, color: Int, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            background = roundedColor(color, 8)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { onClick() }
        }
    }

    private fun weightBtn(label: String, color: Int, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            minimumHeight = 0
            minHeight = 0
            setPadding(dp(6), dp(8), dp(6), dp(8))
            background = roundedColor(color, 6)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(2), 0, dp(2), 0)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun labeledInput(parent: LinearLayout, label: String, value: String, type: Int): EditText {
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

    private fun parseFloatOr(raw: String, fallback: Float): Float {
        return raw.trim().replace(',', '.').toFloatOrNull() ?: fallback
    }

    private fun roundedColor(color: Int, radiusDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
