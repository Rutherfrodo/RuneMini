package pl.mojbot.tapper

import android.content.Context
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs

enum class RunMode {
    MACRO,
    FISHING,
    CAVEBOT
}

enum class StepType {
    TAP,
    DRAG_DROP
}

enum class ManaTriggerMode {
    COLOR,
    VALUE_GTE,
    PERCENT_GTE,
    COLOR_OR_VALUE
}

enum class CavebotPanelMode {
    BATTLE_FIXED,
    MINIMAP_FIXED,
    AUTO_SWITCH
}

enum class WaypointType {
    MINIMAP_CLICK,
    GRID_STEP,
    JOYSTICK_MOVE,
    STAND,
    TOOL_ON_TILE,
    RUN_MACRO
}

data class ScreenRect(
    var leftRatio: Float = 0.14f,
    var topRatio: Float = 0.47f,
    var rightRatio: Float = 0.86f,
    var bottomRatio: Float = 0.57f
) {
    fun clamp() {
        leftRatio = leftRatio.coerceIn(0f, 0.94f)
        topRatio = topRatio.coerceIn(0f, 0.96f)
        rightRatio = rightRatio.coerceIn(leftRatio + 0.03f, 1f)
        bottomRatio = bottomRatio.coerceIn(topRatio + 0.02f, 1f)
    }

    fun copyRect(): ScreenRect = ScreenRect(leftRatio, topRatio, rightRatio, bottomRatio)

    fun toJson(): JSONObject = JSONObject()
        .put("l", leftRatio.toDouble())
        .put("t", topRatio.toDouble())
        .put("r", rightRatio.toDouble())
        .put("b", bottomRatio.toDouble())

    companion object {
        fun fromJson(obj: JSONObject?, fallback: ScreenRect): ScreenRect {
            if (obj == null) return fallback.copyRect()
            return ScreenRect(
                leftRatio = obj.optDouble("l", fallback.leftRatio.toDouble()).toFloat(),
                topRatio = obj.optDouble("t", fallback.topRatio.toDouble()).toFloat(),
                rightRatio = obj.optDouble("r", fallback.rightRatio.toDouble()).toFloat(),
                bottomRatio = obj.optDouble("b", fallback.bottomRatio.toDouble()).toFloat()
            ).also { it.clamp() }
        }
    }
}

data class TapStep(
    val id: String = UUID.randomUUID().toString(),
    var label: String = "Krok",
    var type: StepType = StepType.TAP,
    var x: Float = 540f,
    var y: Float = 1200f,
    var x2: Float = 540f,
    var y2: Float = 1500f,
    var delayMs: Long = 1000L,
    var jitterMs: Long = 150L,
    var durationMs: Long = 80L,
    var dragDurationMs: Long = 350L,
    var holdStartMs: Long = 100L,
    var holdEndMs: Long = 80L
)

data class ColorCondition(
    var enabled: Boolean = false,
    var triggerMode: ManaTriggerMode = ManaTriggerMode.COLOR,
    var x: Float = 240f,
    var y: Float = 240f,
    var targetColor: Int = Color.rgb(40, 120, 255),
    var tolerance: Int = 25,
    var manaThresholdValue: Int = 400,
    var manaThresholdPercent: Int = 80,
    var manaBarBox: ScreenRect = ScreenRect(0.51f, 0.69f, 0.99f, 0.725f),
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
) {
    fun toScreenRect(): ScreenRect = ScreenRect(leftRatio, topRatio, rightRatio, bottomRatio)
}

data class FishingConfig(
    var enabled: Boolean = true,
    var rodX: Float = 940f,
    var rodY: Float = 1790f,
    var gridOriginX: Float = 18f,
    var gridOriginY: Float = 670f,
    var tileSizePx: Float = 86f,
    var cols: Int = 12,
    var rows: Int = 10,
    var centerCropRatio: Float = 0.65f,
    var minWaterPercent: Int = 55,
    var hueMin: Float = 175f,
    var hueMax: Float = 255f,
    var satMin: Float = 0.30f,
    var valMin: Float = 0.25f,
    val excludedCells: MutableSet<String> = mutableSetOf(),
    var useDelayMs: Long = 350L,
    var castDelayMs: Long = 1200L,
    var jitterMs: Long = 180L,
    var clickSpreadRatio: Float = 0.18f,
    var avoidRepeatLast: Boolean = true,
    var rescanIntervalMs: Long = 10_000L
)

data class Waypoint(
    val id: String = UUID.randomUUID().toString(),
    var label: String = "WP",
    var type: WaypointType = WaypointType.MINIMAP_CLICK,
    var x: Float = 760f,
    var y: Float = 360f,
    var toolX: Float = 860f,
    var toolY: Float = 2000f,
    var directionDeg: Int = 0, // 0=P, 90=D, 180=L, 270=G
    var moveDurationMs: Long = 900L,
    var waitMs: Long = 1200L,
    var macroId: String = ""
)

data class HealRule(
    val id: String = UUID.randomUUID().toString(),
    var label: String = "Leczenie",
    var isHp: Boolean = true,
    var usePercent: Boolean = true,
    var lessThan: Boolean = true,
    var threshold: Int = 70,
    var tapX: Float = 160f,
    var tapY: Float = 1790f,
    var cooldownMs: Long = 1100L
)

data class SupportTimer(
    val id: String = UUID.randomUUID().toString(),
    var label: String = "Food",
    var tapX: Float = 80f,
    var tapY: Float = 320f,
    var intervalMs: Long = 60_000L
)

data class CavebotConfig(
    var panelMode: CavebotPanelMode = CavebotPanelMode.AUTO_SWITCH,
    val waypoints: MutableList<Waypoint> = mutableListOf(),
    var hpBarBox: ScreenRect = ScreenRect(0.01f, 0.69f, 0.49f, 0.725f),
    var mpBarBox: ScreenRect = ScreenRect(0.51f, 0.69f, 0.99f, 0.725f),
    var barsCheckIntervalMs: Long = 1200L,
    var attackBtnX: Float = 700f,
    var attackBtnY: Float = 1970f,
    var attackIntervalMs: Long = 1500L,
    var battleFirstRowX: Float = 780f,
    var battleFirstRowY: Float = 360f,
    var battleRowBox: ScreenRect = ScreenRect(0.60f, 0.14f, 0.96f, 0.24f),
    var targetMapBox: ScreenRect = ScreenRect(0.05f, 0.28f, 0.95f, 0.67f),
    var battleTabBtnX: Float = 660f,
    var battleTabBtnY: Float = 140f,
    var minimapTabBtnX: Float = 560f,
    var minimapTabBtnY: Float = 140f,
    var tabCheckX: Float = 560f,
    var tabCheckY: Float = 140f,
    var tabCheckBattleColor: Int = Color.rgb(70, 130, 80),
    var tabCheckTolerance: Int = 35,
    var switchPanelIntervalMs: Long = 2200L,
    var stopWhileFighting: Boolean = true,
    var spell1Enabled: Boolean = false,
    var spell1X: Float = 660f,
    var spell1Y: Float = 1790f,
    var spell1IntervalMs: Long = 2200L,
    var spell1MinMana: Int = 40,
    var spell2Enabled: Boolean = false,
    var spell2X: Float = 800f,
    var spell2Y: Float = 1790f,
    var spell2IntervalMs: Long = 4500L,
    var spell2MinMana: Int = 100,
    var joystickCenterX: Float = 240f,
    var joystickCenterY: Float = 2120f,
    var joystickRadiusPx: Float = 130f,
    var antiStuckEnabled: Boolean = true,
    var antiStuckTimeoutMs: Long = 5000L,
    var antiStuckBox: ScreenRect = ScreenRect(0.28f, 0.36f, 0.72f, 0.60f),
    var swapRingEnabled: Boolean = false,
    var swapRingHpLowPct: Int = 45,
    var swapRingHpHighPct: Int = 80,
    var ringDefenseX: Float = 180f,
    var ringDefenseY: Float = 420f,
    var ringDefaultX: Float = 260f,
    var ringDefaultY: Float = 420f,
    val healRules: MutableList<HealRule> = mutableListOf(),
    val supportTimers: MutableList<SupportTimer> = mutableListOf(),
    var lowHpAlarmPct: Int = 0, // 0 = wyłączony
    var disconnectAlarmEnabled: Boolean = true,
    var emergencyBtnEnabled: Boolean = false,
    var emergencyBtnX: Float = 940f,
    var emergencyBtnY: Float = 140f
)

data class Macro(
    val id: String = UUID.randomUUID().toString(),
    var name: String = "Moje makro",
    var repeatCount: Int = 0, // 0 = bez końca
    var randomizeMain: Boolean = false,
    var randomizeCondition: Boolean = false,
    var avoidSameShuffleTwice: Boolean = true,
    val mainSteps: MutableList<TapStep> = mutableListOf(),
    val condition: ColorCondition = ColorCondition(),
    val textAlert: TextAlertConfig = TextAlertConfig(),
    val fishing: FishingConfig = FishingConfig(),
    val cavebot: CavebotConfig = CavebotConfig()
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
    private const val KEY_ACTIVE_MODE = "active_run_mode"

    fun getRunMode(context: Context): RunMode {
        val name = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE_MODE, RunMode.MACRO.name)
        return try {
            RunMode.valueOf(name ?: RunMode.MACRO.name)
        } catch (_: Exception) {
            RunMode.MACRO
        }
    }

    fun setRunMode(context: Context, mode: RunMode) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ACTIVE_MODE, mode.name)
            .apply()
    }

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
        if (idx >= 0) macros[idx] = macro else macros.add(macro)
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
                triggerMode = ManaTriggerMode.COLOR,
                x = 220f,
                y = 220f,
                targetColor = Color.rgb(40, 120, 255),
                tolerance = 25,
                manaThresholdValue = 400,
                manaThresholdPercent = 80,
                checkIntervalMs = 2000L,
                cooldownMs = 5000L,
                waitForReset = true,
                steps = mutableListOf(
                    TapStep(label = "Menu 1", x = 220f, y = 1800f, delayMs = 700L, jitterMs = 150L),
                    TapStep(label = "Menu 2", x = 540f, y = 1100f, delayMs = 800L, jitterMs = 150L)
                )
            ),
            textAlert = TextAlertConfig(),
            fishing = FishingConfig(),
            cavebot = CavebotConfig(
                waypoints = mutableListOf(
                    Waypoint(label = "Punkt 1", type = WaypointType.MINIMAP_CLICK, x = 760f, y = 340f, waitMs = 2500L),
                    Waypoint(label = "Punkt 2", type = WaypointType.MINIMAP_CLICK, x = 840f, y = 410f, waitMs = 2500L)
                ),
                healRules = mutableListOf(
                    HealRule(label = "Potion HP < 45%", isHp = true, usePercent = true, lessThan = true, threshold = 45, tapX = 110f, tapY = 1790f, cooldownMs = 1100L),
                    HealRule(label = "Czar HP < 75%", isHp = true, usePercent = true, lessThan = true, threshold = 75, tapX = 250f, tapY = 1790f, cooldownMs = 1200L)
                ),
                supportTimers = mutableListOf(
                    SupportTimer(label = "Food", tapX = 80f, tapY = 300f, intervalMs = 60_000L)
                )
            )
        )
    }

    fun macroToJson(macro: Macro): JSONObject {
        val mainArr = JSONArray().apply { macro.mainSteps.forEach { put(stepToJson(it)) } }
        val condArr = JSONArray().apply { macro.condition.steps.forEach { put(stepToJson(it)) } }

        val condObj = JSONObject()
            .put("enabled", macro.condition.enabled)
            .put("triggerMode", macro.condition.triggerMode.name)
            .put("x", macro.condition.x.toDouble())
            .put("y", macro.condition.y.toDouble())
            .put("targetColor", macro.condition.targetColor)
            .put("tolerance", macro.condition.tolerance)
            .put("manaThresholdValue", macro.condition.manaThresholdValue)
            .put("manaThresholdPercent", macro.condition.manaThresholdPercent)
            .put("manaBarBox", macro.condition.manaBarBox.toJson())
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

        val f = macro.fishing
        val fishExcl = JSONArray().apply { f.excludedCells.forEach { put(it) } }
        val fishObj = JSONObject()
            .put("enabled", f.enabled)
            .put("rodX", f.rodX.toDouble())
            .put("rodY", f.rodY.toDouble())
            .put("gridOriginX", f.gridOriginX.toDouble())
            .put("gridOriginY", f.gridOriginY.toDouble())
            .put("tileSizePx", f.tileSizePx.toDouble())
            .put("cols", f.cols)
            .put("rows", f.rows)
            .put("centerCropRatio", f.centerCropRatio.toDouble())
            .put("minWaterPercent", f.minWaterPercent)
            .put("hueMin", f.hueMin.toDouble())
            .put("hueMax", f.hueMax.toDouble())
            .put("satMin", f.satMin.toDouble())
            .put("valMin", f.valMin.toDouble())
            .put("excludedCells", fishExcl)
            .put("useDelayMs", f.useDelayMs)
            .put("castDelayMs", f.castDelayMs)
            .put("jitterMs", f.jitterMs)
            .put("clickSpreadRatio", f.clickSpreadRatio.toDouble())
            .put("avoidRepeatLast", f.avoidRepeatLast)
            .put("rescanIntervalMs", f.rescanIntervalMs)

        val cb = macro.cavebot
        val wpArr = JSONArray().apply { cb.waypoints.forEach { put(waypointToJson(it)) } }
        val healArr = JSONArray().apply { cb.healRules.forEach { put(healRuleToJson(it)) } }
        val supArr = JSONArray().apply { cb.supportTimers.forEach { put(supportToJson(it)) } }
        val cbObj = JSONObject()
            .put("panelMode", cb.panelMode.name)
            .put("waypoints", wpArr)
            .put("hpBarBox", cb.hpBarBox.toJson())
            .put("mpBarBox", cb.mpBarBox.toJson())
            .put("barsCheckIntervalMs", cb.barsCheckIntervalMs)
            .put("attackBtnX", cb.attackBtnX.toDouble())
            .put("attackBtnY", cb.attackBtnY.toDouble())
            .put("attackIntervalMs", cb.attackIntervalMs)
            .put("battleFirstRowX", cb.battleFirstRowX.toDouble())
            .put("battleFirstRowY", cb.battleFirstRowY.toDouble())
            .put("battleRowBox", cb.battleRowBox.toJson())
            .put("targetMapBox", cb.targetMapBox.toJson())
            .put("battleTabBtnX", cb.battleTabBtnX.toDouble())
            .put("battleTabBtnY", cb.battleTabBtnY.toDouble())
            .put("minimapTabBtnX", cb.minimapTabBtnX.toDouble())
            .put("minimapTabBtnY", cb.minimapTabBtnY.toDouble())
            .put("tabCheckX", cb.tabCheckX.toDouble())
            .put("tabCheckY", cb.tabCheckY.toDouble())
            .put("tabCheckBattleColor", cb.tabCheckBattleColor)
            .put("tabCheckTolerance", cb.tabCheckTolerance)
            .put("switchPanelIntervalMs", cb.switchPanelIntervalMs)
            .put("stopWhileFighting", cb.stopWhileFighting)
            .put("spell1Enabled", cb.spell1Enabled)
            .put("spell1X", cb.spell1X.toDouble())
            .put("spell1Y", cb.spell1Y.toDouble())
            .put("spell1IntervalMs", cb.spell1IntervalMs)
            .put("spell1MinMana", cb.spell1MinMana)
            .put("spell2Enabled", cb.spell2Enabled)
            .put("spell2X", cb.spell2X.toDouble())
            .put("spell2Y", cb.spell2Y.toDouble())
            .put("spell2IntervalMs", cb.spell2IntervalMs)
            .put("spell2MinMana", cb.spell2MinMana)
            .put("joystickCenterX", cb.joystickCenterX.toDouble())
            .put("joystickCenterY", cb.joystickCenterY.toDouble())
            .put("joystickRadiusPx", cb.joystickRadiusPx.toDouble())
            .put("antiStuckEnabled", cb.antiStuckEnabled)
            .put("antiStuckTimeoutMs", cb.antiStuckTimeoutMs)
            .put("antiStuckBox", cb.antiStuckBox.toJson())
            .put("swapRingEnabled", cb.swapRingEnabled)
            .put("swapRingHpLowPct", cb.swapRingHpLowPct)
            .put("swapRingHpHighPct", cb.swapRingHpHighPct)
            .put("ringDefenseX", cb.ringDefenseX.toDouble())
            .put("ringDefenseY", cb.ringDefenseY.toDouble())
            .put("ringDefaultX", cb.ringDefaultX.toDouble())
            .put("ringDefaultY", cb.ringDefaultY.toDouble())
            .put("healRules", healArr)
            .put("supportTimers", supArr)
            .put("lowHpAlarmPct", cb.lowHpAlarmPct)
            .put("disconnectAlarmEnabled", cb.disconnectAlarmEnabled)
            .put("emergencyBtnEnabled", cb.emergencyBtnEnabled)
            .put("emergencyBtnX", cb.emergencyBtnX.toDouble())
            .put("emergencyBtnY", cb.emergencyBtnY.toDouble())

        return JSONObject()
            .put("id", macro.id)
            .put("name", macro.name)
            .put("repeatCount", macro.repeatCount)
            .put("randomizeMain", macro.randomizeMain)
            .put("randomizeCondition", macro.randomizeCondition)
            .put("avoidSameShuffleTwice", macro.avoidSameShuffleTwice)
            .put("mainSteps", mainArr)
            .put("condition", condObj)
            .put("textAlert", alertObj)
            .put("fishing", fishObj)
            .put("cavebot", cbObj)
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

        val triggerMode = try {
            ManaTriggerMode.valueOf(condObj.optString("triggerMode", ManaTriggerMode.COLOR.name))
        } catch (_: Exception) {
            ManaTriggerMode.COLOR
        }

        val cond = ColorCondition(
            enabled = condObj.optBoolean("enabled", false),
            triggerMode = triggerMode,
            x = condObj.optDouble("x", 240.0).toFloat(),
            y = condObj.optDouble("y", 240.0).toFloat(),
            targetColor = condObj.optInt("targetColor", Color.rgb(40, 120, 255)),
            tolerance = condObj.optInt("tolerance", 25).coerceIn(0, 255),
            manaThresholdValue = condObj.optInt("manaThresholdValue", 400).coerceAtLeast(0),
            manaThresholdPercent = condObj.optInt("manaThresholdPercent", 80).coerceIn(0, 100),
            manaBarBox = ScreenRect.fromJson(
                condObj.optJSONObject("manaBarBox"),
                ScreenRect(0.51f, 0.69f, 0.99f, 0.725f)
            ),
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

        val fObj = obj.optJSONObject("fishing") ?: JSONObject()
        val excl = mutableSetOf<String>()
        val exclArr = fObj.optJSONArray("excludedCells") ?: JSONArray()
        for (i in 0 until exclArr.length()) excl.add(exclArr.getString(i))
        val fishing = FishingConfig(
            enabled = fObj.optBoolean("enabled", true),
            rodX = fObj.optDouble("rodX", 940.0).toFloat(),
            rodY = fObj.optDouble("rodY", 1790.0).toFloat(),
            gridOriginX = fObj.optDouble("gridOriginX", 18.0).toFloat(),
            gridOriginY = fObj.optDouble("gridOriginY", 670.0).toFloat(),
            tileSizePx = fObj.optDouble("tileSizePx", 86.0).toFloat().coerceIn(20f, 300f),
            cols = fObj.optInt("cols", 12).coerceIn(1, 30),
            rows = fObj.optInt("rows", 10).coerceIn(1, 30),
            centerCropRatio = fObj.optDouble("centerCropRatio", 0.65).toFloat().coerceIn(0.25f, 1f),
            minWaterPercent = fObj.optInt("minWaterPercent", 55).coerceIn(5, 100),
            hueMin = fObj.optDouble("hueMin", 175.0).toFloat().coerceIn(0f, 360f),
            hueMax = fObj.optDouble("hueMax", 255.0).toFloat().coerceIn(0f, 360f),
            satMin = fObj.optDouble("satMin", 0.30).toFloat().coerceIn(0f, 1f),
            valMin = fObj.optDouble("valMin", 0.25).toFloat().coerceIn(0f, 1f),
            excludedCells = excl,
            useDelayMs = fObj.optLong("useDelayMs", 350L).coerceAtLeast(80L),
            castDelayMs = fObj.optLong("castDelayMs", 1200L).coerceAtLeast(200L),
            jitterMs = fObj.optLong("jitterMs", 180L).coerceAtLeast(0L),
            clickSpreadRatio = fObj.optDouble("clickSpreadRatio", 0.18).toFloat().coerceIn(0f, 0.4f),
            avoidRepeatLast = fObj.optBoolean("avoidRepeatLast", true),
            rescanIntervalMs = fObj.optLong("rescanIntervalMs", 10_000L).coerceAtLeast(2000L)
        )

        val cbObj = obj.optJSONObject("cavebot") ?: JSONObject()
        val panelMode = try {
            CavebotPanelMode.valueOf(cbObj.optString("panelMode", CavebotPanelMode.AUTO_SWITCH.name))
        } catch (_: Exception) {
            CavebotPanelMode.AUTO_SWITCH
        }
        val wps = mutableListOf<Waypoint>()
        val wpArr = cbObj.optJSONArray("waypoints") ?: JSONArray()
        for (i in 0 until wpArr.length()) wps.add(waypointFromJson(wpArr.getJSONObject(i), generateNewId))

        val heals = mutableListOf<HealRule>()
        val healArr = cbObj.optJSONArray("healRules") ?: JSONArray()
        for (i in 0 until healArr.length()) heals.add(healRuleFromJson(healArr.getJSONObject(i), generateNewId))

        val sups = mutableListOf<SupportTimer>()
        val supArr = cbObj.optJSONArray("supportTimers") ?: JSONArray()
        for (i in 0 until supArr.length()) sups.add(supportFromJson(supArr.getJSONObject(i), generateNewId))

        val cavebot = CavebotConfig(
            panelMode = panelMode,
            waypoints = wps,
            hpBarBox = ScreenRect.fromJson(cbObj.optJSONObject("hpBarBox"), ScreenRect(0.01f, 0.69f, 0.49f, 0.725f)),
            mpBarBox = ScreenRect.fromJson(cbObj.optJSONObject("mpBarBox"), ScreenRect(0.51f, 0.69f, 0.99f, 0.725f)),
            barsCheckIntervalMs = cbObj.optLong("barsCheckIntervalMs", 1200L).coerceAtLeast(1000L),
            attackBtnX = cbObj.optDouble("attackBtnX", 700.0).toFloat(),
            attackBtnY = cbObj.optDouble("attackBtnY", 1970.0).toFloat(),
            attackIntervalMs = cbObj.optLong("attackIntervalMs", 1500L).coerceAtLeast(500L),
            battleFirstRowX = cbObj.optDouble("battleFirstRowX", 780.0).toFloat(),
            battleFirstRowY = cbObj.optDouble("battleFirstRowY", 360.0).toFloat(),
            battleRowBox = ScreenRect.fromJson(cbObj.optJSONObject("battleRowBox"), ScreenRect(0.60f, 0.14f, 0.96f, 0.24f)),
            targetMapBox = ScreenRect.fromJson(cbObj.optJSONObject("targetMapBox"), ScreenRect(0.05f, 0.28f, 0.95f, 0.67f)),
            battleTabBtnX = cbObj.optDouble("battleTabBtnX", 660.0).toFloat(),
            battleTabBtnY = cbObj.optDouble("battleTabBtnY", 140.0).toFloat(),
            minimapTabBtnX = cbObj.optDouble("minimapTabBtnX", 560.0).toFloat(),
            minimapTabBtnY = cbObj.optDouble("minimapTabBtnY", 140.0).toFloat(),
            tabCheckX = cbObj.optDouble("tabCheckX", 560.0).toFloat(),
            tabCheckY = cbObj.optDouble("tabCheckY", 140.0).toFloat(),
            tabCheckBattleColor = cbObj.optInt("tabCheckBattleColor", Color.rgb(70, 130, 80)),
            tabCheckTolerance = cbObj.optInt("tabCheckTolerance", 35).coerceIn(0, 255),
            switchPanelIntervalMs = cbObj.optLong("switchPanelIntervalMs", 2200L).coerceAtLeast(1000L),
            stopWhileFighting = cbObj.optBoolean("stopWhileFighting", true),
            spell1Enabled = cbObj.optBoolean("spell1Enabled", false),
            spell1X = cbObj.optDouble("spell1X", 660.0).toFloat(),
            spell1Y = cbObj.optDouble("spell1Y", 1790.0).toFloat(),
            spell1IntervalMs = cbObj.optLong("spell1IntervalMs", 2200L).coerceAtLeast(500L),
            spell1MinMana = cbObj.optInt("spell1MinMana", 40).coerceAtLeast(0),
            spell2Enabled = cbObj.optBoolean("spell2Enabled", false),
            spell2X = cbObj.optDouble("spell2X", 800.0).toFloat(),
            spell2Y = cbObj.optDouble("spell2Y", 1790.0).toFloat(),
            spell2IntervalMs = cbObj.optLong("spell2IntervalMs", 4500L).coerceAtLeast(500L),
            spell2MinMana = cbObj.optInt("spell2MinMana", 100).coerceAtLeast(0),
            joystickCenterX = cbObj.optDouble("joystickCenterX", 240.0).toFloat(),
            joystickCenterY = cbObj.optDouble("joystickCenterY", 2120.0).toFloat(),
            joystickRadiusPx = cbObj.optDouble("joystickRadiusPx", 130.0).toFloat().coerceIn(40f, 350f),
            antiStuckEnabled = cbObj.optBoolean("antiStuckEnabled", true),
            antiStuckTimeoutMs = cbObj.optLong("antiStuckTimeoutMs", 5000L).coerceAtLeast(1500L),
            antiStuckBox = ScreenRect.fromJson(cbObj.optJSONObject("antiStuckBox"), ScreenRect(0.28f, 0.36f, 0.72f, 0.60f)),
            swapRingEnabled = cbObj.optBoolean("swapRingEnabled", false),
            swapRingHpLowPct = cbObj.optInt("swapRingHpLowPct", 45).coerceIn(1, 99),
            swapRingHpHighPct = cbObj.optInt("swapRingHpHighPct", 80).coerceIn(2, 100),
            ringDefenseX = cbObj.optDouble("ringDefenseX", 180.0).toFloat(),
            ringDefenseY = cbObj.optDouble("ringDefenseY", 420.0).toFloat(),
            ringDefaultX = cbObj.optDouble("ringDefaultX", 260.0).toFloat(),
            ringDefaultY = cbObj.optDouble("ringDefaultY", 420.0).toFloat(),
            healRules = heals,
            supportTimers = sups,
            lowHpAlarmPct = cbObj.optInt("lowHpAlarmPct", 0).coerceIn(0, 99),
            disconnectAlarmEnabled = cbObj.optBoolean("disconnectAlarmEnabled", true),
            emergencyBtnEnabled = cbObj.optBoolean("emergencyBtnEnabled", false),
            emergencyBtnX = cbObj.optDouble("emergencyBtnX", 940.0).toFloat(),
            emergencyBtnY = cbObj.optDouble("emergencyBtnY", 140.0).toFloat()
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
            randomizeMain = obj.optBoolean("randomizeMain", false),
            randomizeCondition = obj.optBoolean("randomizeCondition", false),
            avoidSameShuffleTwice = obj.optBoolean("avoidSameShuffleTwice", true),
            mainSteps = mainSteps,
            condition = cond,
            textAlert = textAlert,
            fishing = fishing,
            cavebot = cavebot
        )
    }

    private fun stepToJson(step: TapStep): JSONObject = JSONObject()
        .put("id", step.id)
        .put("label", step.label)
        .put("type", step.type.name)
        .put("x", step.x.toDouble())
        .put("y", step.y.toDouble())
        .put("x2", step.x2.toDouble())
        .put("y2", step.y2.toDouble())
        .put("delayMs", step.delayMs)
        .put("jitterMs", step.jitterMs)
        .put("durationMs", step.durationMs)
        .put("dragDurationMs", step.dragDurationMs)
        .put("holdStartMs", step.holdStartMs)
        .put("holdEndMs", step.holdEndMs)

    private fun stepFromJson(obj: JSONObject, generateNewId: Boolean): TapStep {
        val id = if (generateNewId) UUID.randomUUID().toString()
        else obj.optString("id", UUID.randomUUID().toString()).ifBlank { UUID.randomUUID().toString() }
        val stepType = try {
            StepType.valueOf(obj.optString("type", StepType.TAP.name))
        } catch (_: Exception) {
            StepType.TAP
        }
        val x = obj.optDouble("x", 540.0).toFloat()
        val y = obj.optDouble("y", 1200.0).toFloat()
        return TapStep(
            id = id,
            label = obj.optString("label", "Krok").ifBlank { "Krok" },
            type = stepType,
            x = x,
            y = y,
            x2 = obj.optDouble("x2", (x + 120f).toDouble()).toFloat(),
            y2 = obj.optDouble("y2", (y + 180f).toDouble()).toFloat(),
            delayMs = obj.optLong("delayMs", 1000L).coerceAtLeast(0L),
            jitterMs = obj.optLong("jitterMs", 0L).coerceAtLeast(0L),
            durationMs = obj.optLong("durationMs", 80L).coerceIn(20L, 1500L),
            dragDurationMs = obj.optLong("dragDurationMs", 350L).coerceIn(80L, 4000L),
            holdStartMs = obj.optLong("holdStartMs", 100L).coerceIn(0L, 1500L),
            holdEndMs = obj.optLong("holdEndMs", 80L).coerceIn(0L, 1500L)
        )
    }

    private fun waypointToJson(wp: Waypoint): JSONObject = JSONObject()
        .put("id", wp.id)
        .put("label", wp.label)
        .put("type", wp.type.name)
        .put("x", wp.x.toDouble())
        .put("y", wp.y.toDouble())
        .put("toolX", wp.toolX.toDouble())
        .put("toolY", wp.toolY.toDouble())
        .put("directionDeg", wp.directionDeg)
        .put("moveDurationMs", wp.moveDurationMs)
        .put("waitMs", wp.waitMs)
        .put("macroId", wp.macroId)

    private fun waypointFromJson(obj: JSONObject, newId: Boolean): Waypoint {
        val id = if (newId) UUID.randomUUID().toString()
        else obj.optString("id", UUID.randomUUID().toString()).ifBlank { UUID.randomUUID().toString() }
        val wpType = try {
            WaypointType.valueOf(obj.optString("type", WaypointType.MINIMAP_CLICK.name))
        } catch (_: Exception) {
            WaypointType.MINIMAP_CLICK
        }
        return Waypoint(
            id = id,
            label = obj.optString("label", "WP").ifBlank { "WP" },
            type = wpType,
            x = obj.optDouble("x", 760.0).toFloat(),
            y = obj.optDouble("y", 360.0).toFloat(),
            toolX = obj.optDouble("toolX", 860.0).toFloat(),
            toolY = obj.optDouble("toolY", 2000.0).toFloat(),
            directionDeg = obj.optInt("directionDeg", 0),
            moveDurationMs = obj.optLong("moveDurationMs", 900L).coerceIn(100L, 10_000L),
            waitMs = obj.optLong("waitMs", 1200L).coerceAtLeast(0L),
            macroId = obj.optString("macroId", "")
        )
    }

    private fun healRuleToJson(r: HealRule): JSONObject = JSONObject()
        .put("id", r.id)
        .put("label", r.label)
        .put("isHp", r.isHp)
        .put("usePercent", r.usePercent)
        .put("lessThan", r.lessThan)
        .put("threshold", r.threshold)
        .put("tapX", r.tapX.toDouble())
        .put("tapY", r.tapY.toDouble())
        .put("cooldownMs", r.cooldownMs)

    private fun healRuleFromJson(obj: JSONObject, newId: Boolean): HealRule {
        val id = if (newId) UUID.randomUUID().toString()
        else obj.optString("id", UUID.randomUUID().toString()).ifBlank { UUID.randomUUID().toString() }
        return HealRule(
            id = id,
            label = obj.optString("label", "Heal").ifBlank { "Heal" },
            isHp = obj.optBoolean("isHp", true),
            usePercent = obj.optBoolean("usePercent", true),
            lessThan = obj.optBoolean("lessThan", true),
            threshold = obj.optInt("threshold", 70).coerceAtLeast(0),
            tapX = obj.optDouble("tapX", 160.0).toFloat(),
            tapY = obj.optDouble("tapY", 1790.0).toFloat(),
            cooldownMs = obj.optLong("cooldownMs", 1100L).coerceAtLeast(300L)
        )
    }

    private fun supportToJson(s: SupportTimer): JSONObject = JSONObject()
        .put("id", s.id)
        .put("label", s.label)
        .put("tapX", s.tapX.toDouble())
        .put("tapY", s.tapY.toDouble())
        .put("intervalMs", s.intervalMs)

    private fun supportFromJson(obj: JSONObject, newId: Boolean): SupportTimer {
        val id = if (newId) UUID.randomUUID().toString()
        else obj.optString("id", UUID.randomUUID().toString()).ifBlank { UUID.randomUUID().toString() }
        return SupportTimer(
            id = id,
            label = obj.optString("label", "Support").ifBlank { "Support" },
            tapX = obj.optDouble("tapX", 80.0).toFloat(),
            tapY = obj.optDouble("tapY", 300.0).toFloat(),
            intervalMs = obj.optLong("intervalMs", 60_000L).coerceAtLeast(2000L)
        )
    }
}
