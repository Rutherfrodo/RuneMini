package pl.mojbot.tapper

import android.content.Context
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs

enum class StepType {
    TAP,
    DRAG
}

enum class ManaTriggerMode {
    COLOR_ONLY,
    OCR_VALUE,
    OCR_PERCENT,
    COLOR_OR_OCR
}

enum class FishingMode {
    STANDALONE,
    INTERLEAVED
}

data class TapStep(
    val id: String = UUID.randomUUID().toString(),
    var label: String = "Krok",
    var type: StepType = StepType.TAP,
    var x: Float = 540f,
    var y: Float = 1200f,
    var endX: Float = 540f,
    var endY: Float = 1000f,
    var delayMs: Long = 1000L,
    var jitterMs: Long = 150L,
    var durationMs: Long = 80L
) {
    fun deepCopy(newId: Boolean = true, nameSuffix: String = ""): TapStep {
        return TapStep(
            id = if (newId) UUID.randomUUID().toString() else id,
            label = if (nameSuffix.isNotEmpty()) "$label$nameSuffix" else label,
            type = type,
            x = x,
            y = y,
            endX = endX,
            endY = endY,
            delayMs = delayMs,
            jitterMs = jitterMs,
            durationMs = durationMs
        )
    }
}

data class ColorCondition(
    var enabled: Boolean = false,
    var triggerMode: ManaTriggerMode = ManaTriggerMode.COLOR_ONLY,
    var x: Float = 620f,
    var y: Float = 1200f,
    var targetColor: Int = Color.rgb(40, 120, 255),
    var tolerance: Int = 25,
    // Ramka OCR paska many ("obecna / maks") w proporcjach ekranu
    var manaLeftRatio: Float = 0.51f,
    var manaTopRatio: Float = 0.52f,
    var manaRightRatio: Float = 0.98f,
    var manaBottomRatio: Float = 0.58f,
    var manaMinValue: Int = 400,
    var manaMinPercent: Int = 80,
    var minWhiteBrightness: Int = 185,
    var checkIntervalMs: Long = 2000L,
    var cooldownMs: Long = 5000L,
    var waitForReset: Boolean = true,
    var randomizeSteps: Boolean = false,
    var avoidSameOrder: Boolean = true,
    val steps: MutableList<TapStep> = mutableListOf()
)

data class TextAlertConfig(
    var enabled: Boolean = false,
    var leftRatio: Float = 0.14f,
    var topRatio: Float = 0.47f,
    var rightRatio: Float = 0.86f,
    var bottomRatio: Float = 0.57f,
    var redOnly: Boolean = true,
    var minRedPixels: Int = 60,
    var keywords: String = "anti-bot, rune check",
    var matchAll: Boolean = false,
    var checkIntervalMs: Long = 2500L,
    var stopMacro: Boolean = true,
    var alarmSound: Boolean = true
)

data class FishingConfig(
    var enabled: Boolean = false,
    var mode: FishingMode = FishingMode.STANDALONE,
    // Pozycja slotu z wędką (px)
    var rodX: Float = 940f,
    var rodY: Float = 1650f,
    // Kalibracja stałej siatki kafelków pola gry (px)
    var originX: Float = 20f,
    var originY: Float = 660f,
    var cellWidth: Float = 94f,
    var cellHeight: Float = 94f,
    var cols: Int = 11,
    var rows: Int = 8,
    // Filtry HSV dla niebieskich / błękitnych pól wody
    var hueMin: Float = 175f,
    var hueMax: Float = 250f,
    var satMin: Float = 0.25f,
    var valMin: Float = 0.22f,
    var minBlueFraction: Float = 0.55f,
    var innerSampleRatio: Float = 0.60f,
    // Czasy i losowość klikania
    var rodToWaterDelayMs: Long = 350L,
    var afterCastDelayMs: Long = 1600L,
    var jitterMs: Long = 200L,
    var tapDurationMs: Long = 80L,
    var tileRandomOffsetRatio: Float = 0.18f,
    var avoidLastTile: Boolean = true,
    var rescanIntervalMs: Long = 8000L,
    // Wykluczone kratki w formacie "kolumna,wiersz" (liczone od 0)
    val excludedCells: MutableSet<String> = mutableSetOf()
)

data class Macro(
    val id: String = UUID.randomUUID().toString(),
    var name: String = "Moje makro",
    var repeatCount: Int = 0, // 0 = bez końca
    var randomizeMainSteps: Boolean = false,
    var avoidSameMainOrder: Boolean = true,
    val mainSteps: MutableList<TapStep> = mutableListOf(),
    val condition: ColorCondition = ColorCondition(),
    val textAlert: TextAlertConfig = TextAlertConfig(),
    val fishing: FishingConfig = FishingConfig()
)

object ColorUtils {
    fun toHex(color: Int): String = String.format("#%06X", 0xFFFFFF and color)

    fun parseHex(raw: String): Int? {
        return try {
            val trimmed = raw.trim()
            val normalized = if (trimmed.startsWith("#")) trimmed else "#$trimmed"
            Color.parseColor(normalized)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun matches(c1: Int, c2: Int, tolerance: Int): Boolean {
        val tol = tolerance.coerceIn(0, 255)
        return abs(Color.red(c1) - Color.red(c2)) <= tol &&
            abs(Color.green(c1) - Color.green(c2)) <= tol &&
            abs(Color.blue(c1) - Color.blue(c2)) <= tol
    }
}

object MacroStore {
    private const val PREFS_NAME = "runemini_macros"
    private const val KEY_MACROS = "macros_json"
    private const val KEY_ACTIVE_ID = "active_macro_id"

    fun loadMacros(context: Context): MutableList<Macro> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_MACROS, null)
        val list = mutableListOf<Macro>()
        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    list.add(macroFromJson(arr.getJSONObject(i)))
                }
            } catch (_: Exception) {
                list.clear()
            }
        }
        if (list.isEmpty()) {
            val defaultMacro = createDefaultMacro()
            list.add(defaultMacro)
            saveMacros(context, list)
            setActiveMacroId(context, defaultMacro.id)
        }
        return list
    }

    fun saveMacros(context: Context, macros: List<Macro>) {
        val arr = JSONArray()
        macros.forEach { arr.put(macroToJson(it)) }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MACROS, arr.toString())
            .apply()
    }

    fun getActiveMacroId(context: Context): String? {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE_ID, null)
    }

    fun setActiveMacroId(context: Context, id: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ACTIVE_ID, id)
            .apply()
    }

    fun getActiveMacro(context: Context): Macro {
        val macros = loadMacros(context)
        val activeId = getActiveMacroId(context)
        return macros.firstOrNull { it.id == activeId } ?: macros.first().also {
            setActiveMacroId(context, it.id)
        }
    }

    fun saveSingleMacro(context: Context, macro: Macro) {
        val macros = loadMacros(context)
        val idx = macros.indexOfFirst { it.id == macro.id }
        if (idx >= 0) {
            macros[idx] = macro
        } else {
            macros.add(macro)
        }
        saveMacros(context, macros)
        setActiveMacroId(context, macro.id)
    }

    fun deleteMacro(context: Context, id: String): MutableList<Macro> {
        val macros = loadMacros(context)
        if (macros.size <= 1) return macros
        macros.removeAll { it.id == id }
        saveMacros(context, macros)
        setActiveMacroId(context, macros.first().id)
        return macros
    }

    fun createDefaultMacro(): Macro {
        return Macro(
            name = "Domyślne makro",
            repeatCount = 0,
            mainSteps = mutableListOf(
                TapStep(label = "Zasób", x = 540f, y = 1400f, delayMs = 2500L, jitterMs = 250L)
            ),
            condition = ColorCondition(
                enabled = false,
                triggerMode = ManaTriggerMode.COLOR_ONLY,
                x = 620f,
                y = 1200f,
                targetColor = Color.rgb(40, 120, 255),
                tolerance = 25,
                checkIntervalMs = 2000L,
                cooldownMs = 5000L,
                waitForReset = true,
                steps = mutableListOf(
                    TapStep(label = "Menu 1", x = 220f, y = 1800f, delayMs = 700L, jitterMs = 150L),
                    TapStep(label = "Menu 2", x = 540f, y = 1100f, delayMs = 800L, jitterMs = 150L)
                )
            ),
            textAlert = TextAlertConfig(),
            fishing = FishingConfig()
        )
    }

    fun macroToJson(macro: Macro): JSONObject {
        val mainArr = JSONArray()
        macro.mainSteps.forEach { mainArr.put(stepToJson(it)) }

        val condArr = JSONArray()
        macro.condition.steps.forEach { condArr.put(stepToJson(it)) }

        val condObj = JSONObject()
            .put("enabled", macro.condition.enabled)
            .put("triggerMode", macro.condition.triggerMode.name)
            .put("x", macro.condition.x.toDouble())
            .put("y", macro.condition.y.toDouble())
            .put("targetColor", macro.condition.targetColor)
            .put("tolerance", macro.condition.tolerance)
            .put("manaLeftRatio", macro.condition.manaLeftRatio.toDouble())
            .put("manaTopRatio", macro.condition.manaTopRatio.toDouble())
            .put("manaRightRatio", macro.condition.manaRightRatio.toDouble())
            .put("manaBottomRatio", macro.condition.manaBottomRatio.toDouble())
            .put("manaMinValue", macro.condition.manaMinValue)
            .put("manaMinPercent", macro.condition.manaMinPercent)
            .put("minWhiteBrightness", macro.condition.minWhiteBrightness)
            .put("checkIntervalMs", macro.condition.checkIntervalMs)
            .put("cooldownMs", macro.condition.cooldownMs)
            .put("waitForReset", macro.condition.waitForReset)
            .put("randomizeSteps", macro.condition.randomizeSteps)
            .put("avoidSameOrder", macro.condition.avoidSameOrder)
            .put("steps", condArr)

        val alertObj = JSONObject()
            .put("enabled", macro.textAlert.enabled)
            .put("leftRatio", macro.textAlert.leftRatio.toDouble())
            .put("topRatio", macro.textAlert.topRatio.toDouble())
            .put("rightRatio", macro.textAlert.rightRatio.toDouble())
            .put("bottomRatio", macro.textAlert.bottomRatio.toDouble())
            .put("redOnly", macro.textAlert.redOnly)
            .put("minRedPixels", macro.textAlert.minRedPixels)
            .put("keywords", macro.textAlert.keywords)
            .put("matchAll", macro.textAlert.matchAll)
            .put("checkIntervalMs", macro.textAlert.checkIntervalMs)
            .put("stopMacro", macro.textAlert.stopMacro)
            .put("alarmSound", macro.textAlert.alarmSound)

        val excludedArr = JSONArray()
        macro.fishing.excludedCells.sorted().forEach { excludedArr.put(it) }

        val fishObj = JSONObject()
            .put("enabled", macro.fishing.enabled)
            .put("mode", macro.fishing.mode.name)
            .put("rodX", macro.fishing.rodX.toDouble())
            .put("rodY", macro.fishing.rodY.toDouble())
            .put("originX", macro.fishing.originX.toDouble())
            .put("originY", macro.fishing.originY.toDouble())
            .put("cellWidth", macro.fishing.cellWidth.toDouble())
            .put("cellHeight", macro.fishing.cellHeight.toDouble())
            .put("cols", macro.fishing.cols)
            .put("rows", macro.fishing.rows)
            .put("hueMin", macro.fishing.hueMin.toDouble())
            .put("hueMax", macro.fishing.hueMax.toDouble())
            .put("satMin", macro.fishing.satMin.toDouble())
            .put("valMin", macro.fishing.valMin.toDouble())
            .put("minBlueFraction", macro.fishing.minBlueFraction.toDouble())
            .put("innerSampleRatio", macro.fishing.innerSampleRatio.toDouble())
            .put("rodToWaterDelayMs", macro.fishing.rodToWaterDelayMs)
            .put("afterCastDelayMs", macro.fishing.afterCastDelayMs)
            .put("jitterMs", macro.fishing.jitterMs)
            .put("tapDurationMs", macro.fishing.tapDurationMs)
            .put("tileRandomOffsetRatio", macro.fishing.tileRandomOffsetRatio.toDouble())
            .put("avoidLastTile", macro.fishing.avoidLastTile)
            .put("rescanIntervalMs", macro.fishing.rescanIntervalMs)
            .put("excludedCells", excludedArr)

        return JSONObject()
            .put("id", macro.id)
            .put("name", macro.name)
            .put("repeatCount", macro.repeatCount)
            .put("randomizeMainSteps", macro.randomizeMainSteps)
            .put("avoidSameMainOrder", macro.avoidSameMainOrder)
            .put("mainSteps", mainArr)
            .put("condition", condObj)
            .put("textAlert", alertObj)
            .put("fishing", fishObj)
    }

    fun macroFromJson(obj: JSONObject, generateNewId: Boolean = false): Macro {
        val mainSteps = mutableListOf<TapStep>()
        val mainArr = obj.optJSONArray("mainSteps") ?: JSONArray()
        for (i in 0 until mainArr.length()) {
            mainSteps.add(stepFromJson(mainArr.getJSONObject(i), generateNewId))
        }

        val condObj = obj.optJSONObject("condition") ?: JSONObject()
        val condSteps = mutableListOf<TapStep>()
        val condArr = condObj.optJSONArray("steps") ?: JSONArray()
        for (i in 0 until condArr.length()) {
            condSteps.add(stepFromJson(condArr.getJSONObject(i), generateNewId))
        }

        val mLeft = condObj.optDouble("manaLeftRatio", 0.51).toFloat().coerceIn(0f, 0.90f)
        val mTop = condObj.optDouble("manaTopRatio", 0.52).toFloat().coerceIn(0f, 0.94f)
        val mRight = condObj.optDouble("manaRightRatio", 0.98).toFloat().coerceIn(mLeft + 0.05f, 1f)
        val mBottom = condObj.optDouble("manaBottomRatio", 0.58).toFloat().coerceIn(mTop + 0.02f, 1f)

        val cond = ColorCondition(
            enabled = condObj.optBoolean("enabled", false),
            triggerMode = parseEnum(condObj.optString("triggerMode", ""), ManaTriggerMode.COLOR_ONLY),
            x = condObj.optDouble("x", 620.0).toFloat(),
            y = condObj.optDouble("y", 1200.0).toFloat(),
            targetColor = condObj.optInt("targetColor", Color.rgb(40, 120, 255)),
            tolerance = condObj.optInt("tolerance", 25).coerceIn(0, 255),
            manaLeftRatio = mLeft,
            manaTopRatio = mTop,
            manaRightRatio = mRight,
            manaBottomRatio = mBottom,
            manaMinValue = condObj.optInt("manaMinValue", 400).coerceAtLeast(0),
            manaMinPercent = condObj.optInt("manaMinPercent", 80).coerceIn(1, 100),
            minWhiteBrightness = condObj.optInt("minWhiteBrightness", 185).coerceIn(100, 250),
            checkIntervalMs = condObj.optLong("checkIntervalMs", 2000L).coerceAtLeast(1000L),
            cooldownMs = condObj.optLong("cooldownMs", 5000L).coerceAtLeast(0L),
            waitForReset = condObj.optBoolean("waitForReset", true),
            randomizeSteps = condObj.optBoolean("randomizeSteps", false),
            avoidSameOrder = condObj.optBoolean("avoidSameOrder", true),
            steps = condSteps
        )

        val alertObj = obj.optJSONObject("textAlert") ?: JSONObject()
        val left = alertObj.optDouble("leftRatio", 0.14).toFloat().coerceIn(0f, 0.90f)
        val top = alertObj.optDouble("topRatio", 0.47).toFloat().coerceIn(0f, 0.94f)
        val right = alertObj.optDouble("rightRatio", 0.86).toFloat().coerceIn(left + 0.05f, 1f)
        val bottom = alertObj.optDouble("bottomRatio", 0.57).toFloat().coerceIn(top + 0.03f, 1f)

        val textAlert = TextAlertConfig(
            enabled = alertObj.optBoolean("enabled", false),
            leftRatio = left,
            topRatio = top,
            rightRatio = right,
            bottomRatio = bottom,
            redOnly = alertObj.optBoolean("redOnly", true),
            minRedPixels = alertObj.optInt("minRedPixels", 60).coerceAtLeast(1),
            keywords = alertObj.optString("keywords", "anti-bot, rune check"),
            matchAll = alertObj.optBoolean("matchAll", false),
            checkIntervalMs = alertObj.optLong("checkIntervalMs", 2500L).coerceAtLeast(1000L),
            stopMacro = alertObj.optBoolean("stopMacro", true),
            alarmSound = alertObj.optBoolean("alarmSound", true)
        )

        val fishObj = obj.optJSONObject("fishing") ?: JSONObject()
        val excluded = mutableSetOf<String>()
        val exclArr = fishObj.optJSONArray("excludedCells")
        if (exclArr != null) {
            for (i in 0 until exclArr.length()) {
                val cellKey = exclArr.optString(i, "").trim()
                if (cellKey.isNotEmpty()) excluded.add(cellKey)
            }
        }

        val fishing = FishingConfig(
            enabled = fishObj.optBoolean("enabled", false),
            mode = parseEnum(fishObj.optString("mode", ""), FishingMode.STANDALONE),
            rodX = fishObj.optDouble("rodX", 940.0).toFloat().coerceAtLeast(0f),
            rodY = fishObj.optDouble("rodY", 1650.0).toFloat().coerceAtLeast(0f),
            originX = fishObj.optDouble("originX", 20.0).toFloat().coerceAtLeast(0f),
            originY = fishObj.optDouble("originY", 660.0).toFloat().coerceAtLeast(0f),
            cellWidth = fishObj.optDouble("cellWidth", 94.0).toFloat().coerceIn(16f, 600f),
            cellHeight = fishObj.optDouble("cellHeight", 94.0).toFloat().coerceIn(16f, 600f),
            cols = fishObj.optInt("cols", 11).coerceIn(1, 30),
            rows = fishObj.optInt("rows", 8).coerceIn(1, 30),
            hueMin = fishObj.optDouble("hueMin", 175.0).toFloat().coerceIn(0f, 360f),
            hueMax = fishObj.optDouble("hueMax", 250.0).toFloat().coerceIn(0f, 360f),
            satMin = fishObj.optDouble("satMin", 0.25).toFloat().coerceIn(0f, 1f),
            valMin = fishObj.optDouble("valMin", 0.22).toFloat().coerceIn(0f, 1f),
            minBlueFraction = fishObj.optDouble("minBlueFraction", 0.55).toFloat().coerceIn(0.05f, 1f),
            innerSampleRatio = fishObj.optDouble("innerSampleRatio", 0.60).toFloat().coerceIn(0.20f, 1f),
            rodToWaterDelayMs = fishObj.optLong("rodToWaterDelayMs", 350L).coerceAtLeast(50L),
            afterCastDelayMs = fishObj.optLong("afterCastDelayMs", 1600L).coerceAtLeast(100L),
            jitterMs = fishObj.optLong("jitterMs", 200L).coerceAtLeast(0L),
            tapDurationMs = fishObj.optLong("tapDurationMs", 80L).coerceIn(20L, 1000L),
            tileRandomOffsetRatio = fishObj.optDouble("tileRandomOffsetRatio", 0.18).toFloat().coerceIn(0f, 0.45f),
            avoidLastTile = fishObj.optBoolean("avoidLastTile", true),
            rescanIntervalMs = fishObj.optLong("rescanIntervalMs", 8000L).coerceAtLeast(1000L),
            excludedCells = excluded
        )

        val id = if (generateNewId) {
            UUID.randomUUID().toString()
        } else {
            obj.optString("id", UUID.randomUUID().toString()).ifBlank { UUID.randomUUID().toString() }
        }

        return Macro(
            id = id,
            name = obj.optString("name", "Moje makro").ifBlank { "Moje makro" },
            repeatCount = obj.optInt("repeatCount", 0).coerceAtLeast(0),
            randomizeMainSteps = obj.optBoolean("randomizeMainSteps", false),
            avoidSameMainOrder = obj.optBoolean("avoidSameMainOrder", true),
            mainSteps = mainSteps,
            condition = cond,
            textAlert = textAlert,
            fishing = fishing
        )
    }

    private fun stepToJson(step: TapStep): JSONObject {
        return JSONObject()
            .put("id", step.id)
            .put("label", step.label)
            .put("type", step.type.name)
            .put("x", step.x.toDouble())
            .put("y", step.y.toDouble())
            .put("endX", step.endX.toDouble())
            .put("endY", step.endY.toDouble())
            .put("delayMs", step.delayMs)
            .put("jitterMs", step.jitterMs)
            .put("durationMs", step.durationMs)
    }

    private fun stepFromJson(obj: JSONObject, generateNewId: Boolean): TapStep {
        val id = if (generateNewId) {
            UUID.randomUUID().toString()
        } else {
            obj.optString("id", UUID.randomUUID().toString()).ifBlank { UUID.randomUUID().toString() }
        }
        val x = obj.optDouble("x", 540.0).toFloat()
        val y = obj.optDouble("y", 1200.0).toFloat()
        return TapStep(
            id = id,
            label = obj.optString("label", "Krok").ifBlank { "Krok" },
            type = parseEnum(obj.optString("type", ""), StepType.TAP),
            x = x,
            y = y,
            endX = obj.optDouble("endX", x.toDouble()).toFloat(),
            endY = obj.optDouble("endY", (y - 180f).coerceAtLeast(40f).toDouble()).toFloat(),
            delayMs = obj.optLong("delayMs", 1000L).coerceAtLeast(0L),
            jitterMs = obj.optLong("jitterMs", 0L).coerceAtLeast(0L),
            durationMs = obj.optLong("durationMs", 80L).coerceIn(20L, 5000L)
        )
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String, fallback: T): T {
        return if (raw.isBlank()) {
            fallback
        } else {
            try {
                enumValueOf<T>(raw)
            } catch (_: IllegalArgumentException) {
                fallback
            }
        }
    }
}
