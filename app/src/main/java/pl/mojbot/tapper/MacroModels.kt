package pl.mojbot.tapper

import android.content.Context
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs

data class TapStep(
    val id: String = UUID.randomUUID().toString(),
    var label: String = "Krok",
    var x: Float = 540f,
    var y: Float = 1200f,
    var delayMs: Long = 1000L,
    var jitterMs: Long = 150L,
    var durationMs: Long = 80L
)

data class ColorCondition(
    var enabled: Boolean = false,
    var x: Float = 240f,
    var y: Float = 240f,
    var targetColor: Int = Color.rgb(40, 120, 255),
    var tolerance: Int = 25,
    var checkIntervalMs: Long = 2000L,
    var cooldownMs: Long = 5000L,
    var waitForReset: Boolean = true,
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

data class Macro(
    val id: String = UUID.randomUUID().toString(),
    var name: String = "Moje makro",
    var repeatCount: Int = 0, // 0 = bez końca
    val mainSteps: MutableList<TapStep> = mutableListOf(),
    val condition: ColorCondition = ColorCondition(),
    val textAlert: TextAlertConfig = TextAlertConfig()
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
                x = 220f,
                y = 220f,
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
            textAlert = TextAlertConfig()
        )
    }

    fun macroToJson(macro: Macro): JSONObject {
        val mainArr = JSONArray()
        macro.mainSteps.forEach { mainArr.put(stepToJson(it)) }

        val condArr = JSONArray()
        macro.condition.steps.forEach { condArr.put(stepToJson(it)) }

        val condObj = JSONObject()
            .put("enabled", macro.condition.enabled)
            .put("x", macro.condition.x.toDouble())
            .put("y", macro.condition.y.toDouble())
            .put("targetColor", macro.condition.targetColor)
            .put("tolerance", macro.condition.tolerance)
            .put("checkIntervalMs", macro.condition.checkIntervalMs)
            .put("cooldownMs", macro.condition.cooldownMs)
            .put("waitForReset", macro.condition.waitForReset)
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

        return JSONObject()
            .put("id", macro.id)
            .put("name", macro.name)
            .put("repeatCount", macro.repeatCount)
            .put("mainSteps", mainArr)
            .put("condition", condObj)
            .put("textAlert", alertObj)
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

        val cond = ColorCondition(
            enabled = condObj.optBoolean("enabled", false),
            x = condObj.optDouble("x", 240.0).toFloat(),
            y = condObj.optDouble("y", 240.0).toFloat(),
            targetColor = condObj.optInt("targetColor", Color.rgb(40, 120, 255)),
            tolerance = condObj.optInt("tolerance", 25).coerceIn(0, 255),
            checkIntervalMs = condObj.optLong("checkIntervalMs", 2000L).coerceAtLeast(1000L),
            cooldownMs = condObj.optLong("cooldownMs", 5000L).coerceAtLeast(0L),
            waitForReset = condObj.optBoolean("waitForReset", true),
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

        val id = if (generateNewId) {
            UUID.randomUUID().toString()
        } else {
            obj.optString("id", UUID.randomUUID().toString()).ifBlank { UUID.randomUUID().toString() }
        }

        return Macro(
            id = id,
            name = obj.optString("name", "Moje makro").ifBlank { "Moje makro" },
            repeatCount = obj.optInt("repeatCount", 0).coerceAtLeast(0),
            mainSteps = mainSteps,
            condition = cond,
            textAlert = textAlert
        )
    }

    private fun stepToJson(step: TapStep): JSONObject {
        return JSONObject()
            .put("id", step.id)
            .put("label", step.label)
            .put("x", step.x.toDouble())
            .put("y", step.y.toDouble())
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
        return TapStep(
            id = id,
            label = obj.optString("label", "Krok").ifBlank { "Krok" },
            x = obj.optDouble("x", 540.0).toFloat(),
            y = obj.optDouble("y", 1200.0).toFloat(),
            delayMs = obj.optLong("delayMs", 1000L).coerceAtLeast(0L),
            jitterMs = obj.optLong("jitterMs", 0L).coerceAtLeast(0L),
            durationMs = obj.optLong("durationMs", 80L).coerceIn(20L, 1000L)
        )
    }
}
