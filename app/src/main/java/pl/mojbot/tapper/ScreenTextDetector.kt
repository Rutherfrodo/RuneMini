package pl.mojbot.tapper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class TextDetectionResult(
    val redPixelCount: Int,
    val detectedText: String,
    val matchedKeyword: String?,
    val triggered: Boolean
)

data class ManaReadResult(
    val current: Int?,
    val max: Int?,
    val percent: Int?,
    val rawText: String,
    val valid: Boolean
)

class ScreenTextDetector {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var closed = false

    /**
     * Synchronicznie kopiuje wycinek obszaru TXT (nie zwalnia [source]),
     * a filtr czerwieni i OCR wykonuje w tle.
     */
    fun analyzeText(
        source: Bitmap,
        config: TextAlertConfig,
        forceOcr: Boolean = false,
        onResult: (TextDetectionResult) -> Unit
    ) {
        val crop = extractCrop(
            source = source,
            leftRatio = config.leftRatio,
            topRatio = config.topRatio,
            rightRatio = config.rightRatio,
            bottomRatio = config.bottomRatio
        )
        if (crop == null || closed) {
            postResult(onResult, TextDetectionResult(0, "", null, false))
            return
        }

        try {
            worker.execute {
                val rawPixels = crop.pixels
                val cropW = crop.width
                val cropH = crop.height

                val hsv = FloatArray(3)
                var redCount = 0
                val maskPixels = if (config.redOnly || forceOcr) IntArray(rawPixels.size) else null
                for (i in rawPixels.indices) {
                    val isRed = isRedPixel(rawPixels[i], hsv)
                    if (isRed) redCount++
                    if (maskPixels != null) {
                        maskPixels[i] = if (isRed) Color.BLACK else Color.WHITE
                    }
                }

                val keywords = parseKeywords(config.keywords)

                // Bramka wstępna: bez wystarczającej liczby czerwonych pikseli pomijamy OCR
                if (!forceOcr && config.redOnly && redCount < config.minRedPixels) {
                    postResult(onResult, TextDetectionResult(redCount, "", null, false))
                    return@execute
                }

                // Tryb samego czerwonego koloru (bez sprawdzania słów)
                if (!forceOcr && keywords.isEmpty()) {
                    val triggered = config.redOnly && redCount >= config.minRedPixels
                    postResult(onResult, TextDetectionResult(redCount, "", null, triggered))
                    return@execute
                }

                val useMaskFirst = config.redOnly && maskPixels != null && redCount >= 10
                if (useMaskFirst) {
                    val maskBmp = buildScaledBitmap(
                        pixels = maskPixels!!,
                        width = cropW,
                        height = cropH,
                        targetMinWidth = 320f,
                        targetMinHeight = 96f,
                        maxScale = 3f,
                        padWhitePx = 14
                    )
                    runRecognizer(maskBmp) { maskText ->
                        val matched = matchKeywords(maskText, keywords, config.matchAll)
                        if (matched != null || keywords.isEmpty()) {
                            val triggered = if (keywords.isEmpty()) {
                                config.redOnly && redCount >= config.minRedPixels
                            } else {
                                matched != null
                            }
                            postResult(
                                onResult,
                                TextDetectionResult(redCount, maskText.trim(), matched, triggered)
                            )
                        } else {
                            val rawBmp = buildScaledBitmap(
                                pixels = rawPixels,
                                width = cropW,
                                height = cropH,
                                targetMinWidth = 320f,
                                targetMinHeight = 96f,
                                maxScale = 3f,
                                padWhitePx = 0
                            )
                            runRecognizer(rawBmp) { rawText ->
                                val rawMatched = matchKeywords(rawText, keywords, config.matchAll)
                                val bestText = if (rawText.isNotBlank()) rawText.trim() else maskText.trim()
                                postResult(
                                    onResult,
                                    TextDetectionResult(redCount, bestText, rawMatched, rawMatched != null)
                                )
                            }
                        }
                    }
                } else {
                    val rawBmp = buildScaledBitmap(
                        pixels = rawPixels,
                        width = cropW,
                        height = cropH,
                        targetMinWidth = 320f,
                        targetMinHeight = 96f,
                        maxScale = 3f,
                        padWhitePx = 0
                    )
                    runRecognizer(rawBmp) { rawText ->
                        val matched = matchKeywords(rawText, keywords, config.matchAll)
                        val triggered = if (keywords.isEmpty()) {
                            config.redOnly && redCount >= config.minRedPixels
                        } else {
                            matched != null
                        }
                        postResult(
                            onResult,
                            TextDetectionResult(redCount, rawText.trim(), matched, triggered)
                        )
                    }
                }
            }
        } catch (_: Exception) {
            postResult(onResult, TextDetectionResult(0, "", null, false))
        }
    }

    /**
     * Synchronicznie kopiuje wycinek ramki MANA (nie zwalnia [source]),
     * izoluje jasne białe cyfry formatu "obecna / maks" i rozpoznaje je przez ML Kit.
     */
    fun analyzeMana(
        source: Bitmap,
        config: ColorCondition,
        onResult: (ManaReadResult) -> Unit
    ) {
        val crop = extractCrop(
            source = source,
            leftRatio = config.manaLeftRatio,
            topRatio = config.manaTopRatio,
            rightRatio = config.manaRightRatio,
            bottomRatio = config.manaBottomRatio
        )
        if (crop == null || closed) {
            postResult(onResult, ManaReadResult(null, null, null, "", false))
            return
        }

        try {
            worker.execute {
                val rawPixels = crop.pixels
                val cropW = crop.width
                val cropH = crop.height

                val maskPixels = IntArray(rawPixels.size)
                var whiteCount = 0
                for (i in rawPixels.indices) {
                    val isWhite = isWhiteTextPixel(rawPixels[i], config.minWhiteBrightness)
                    if (isWhite) whiteCount++
                    maskPixels[i] = if (isWhite) Color.BLACK else Color.WHITE
                }

                if (whiteCount >= 12) {
                    val maskBmp = buildScaledBitmap(
                        pixels = maskPixels,
                        width = cropW,
                        height = cropH,
                        targetMinWidth = 300f,
                        targetMinHeight = 110f,
                        maxScale = 4f,
                        padWhitePx = 16
                    )
                    runRecognizer(maskBmp) { maskText ->
                        val parsedMask = parseManaPair(maskText)
                        if (parsedMask.valid) {
                            postResult(onResult, parsedMask)
                        } else {
                            runManaRawFallback(rawPixels, cropW, cropH, parsedMask, onResult)
                        }
                    }
                } else {
                    val emptyMask = ManaReadResult(null, null, null, "", false)
                    runManaRawFallback(rawPixels, cropW, cropH, emptyMask, onResult)
                }
            }
        } catch (_: Exception) {
            postResult(onResult, ManaReadResult(null, null, null, "", false))
        }
    }

    fun close() {
        closed = true
        try {
            worker.shutdown()
        } catch (_: Exception) {
        }
        try {
            recognizer.close()
        } catch (_: Exception) {
        }
    }

    private fun runManaRawFallback(
        rawPixels: IntArray,
        cropW: Int,
        cropH: Int,
        maskResult: ManaReadResult,
        onResult: (ManaReadResult) -> Unit
    ) {
        val rawBmp = buildScaledBitmap(
            pixels = rawPixels,
            width = cropW,
            height = cropH,
            targetMinWidth = 300f,
            targetMinHeight = 110f,
            maxScale = 4f,
            padWhitePx = 0
        )
        runRecognizer(rawBmp) { rawText ->
            val parsedRaw = parseManaPair(rawText)
            val best = when {
                parsedRaw.valid -> parsedRaw
                parsedRaw.rawText.isNotBlank() -> parsedRaw
                else -> maskResult
            }
            postResult(onResult, best)
        }
    }

    private fun extractCrop(
        source: Bitmap,
        leftRatio: Float,
        topRatio: Float,
        rightRatio: Float,
        bottomRatio: Float
    ): CropBuffer? {
        return try {
            if (source.isRecycled || source.width <= 0 || source.height <= 0) return null
            val w = source.width
            val h = source.height
            val left = (leftRatio * w).roundToInt().coerceIn(0, max(0, w - 1))
            val top = (topRatio * h).roundToInt().coerceIn(0, max(0, h - 1))
            val right = (rightRatio * w).roundToInt().coerceIn(left + 1, w)
            val bottom = (bottomRatio * h).roundToInt().coerceIn(top + 1, h)
            val cropW = right - left
            val cropH = bottom - top
            val pixels = IntArray(cropW * cropH)
            source.getPixels(pixels, 0, cropW, left, top, cropW, cropH)
            CropBuffer(pixels, cropW, cropH)
        } catch (_: Exception) {
            null
        }
    }

    private fun runRecognizer(bitmap: Bitmap, onDone: (String) -> Unit) {
        if (closed) {
            try {
                bitmap.recycle()
            } catch (_: Exception) {
            }
            onDone("")
            return
        }
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    onDone(visionText.text.orEmpty())
                }
                .addOnFailureListener {
                    onDone("")
                }
                .addOnCompleteListener {
                    try {
                        bitmap.recycle()
                    } catch (_: Exception) {
                    }
                }
        } catch (_: Exception) {
            try {
                bitmap.recycle()
            } catch (_: Exception) {
            }
            onDone("")
        }
    }

    private fun buildScaledBitmap(
        pixels: IntArray,
        width: Int,
        height: Int,
        targetMinWidth: Float,
        targetMinHeight: Float,
        maxScale: Float,
        padWhitePx: Int
    ): Bitmap {
        val base = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        val scale = max(1f, min(maxScale, max(targetMinWidth / width, targetMinHeight / height)))
        val scaled = if (scale > 1.05f) {
            val targetW = max(32, (width * scale).roundToInt())
            val targetH = max(32, (height * scale).roundToInt())
            val tmp = Bitmap.createScaledBitmap(base, targetW, targetH, true)
            if (tmp !== base) base.recycle()
            tmp
        } else if (width < 32 || height < 32) {
            val tmp = Bitmap.createScaledBitmap(base, max(32, width), max(32, height), true)
            if (tmp !== base) base.recycle()
            tmp
        } else {
            base
        }

        if (padWhitePx <= 0) return scaled

        val padded = Bitmap.createBitmap(
            scaled.width + padWhitePx * 2,
            scaled.height + padWhitePx * 2,
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(padded)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(scaled, padWhitePx.toFloat(), padWhitePx.toFloat(), null)
        scaled.recycle()
        return padded
    }

    private fun isRedPixel(color: Int, hsv: FloatArray): Boolean {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        if (r < 115) return false
        if (r - max(g, b) < 45) return false
        Color.colorToHSV(color, hsv)
        val hue = hsv[0]
        val sat = hsv[1]
        val value = hsv[2]
        val isRedHue = hue <= 18f || hue >= 342f
        return isRedHue && sat >= 0.38f && value >= 0.42f
    }

    private fun isWhiteTextPixel(color: Int, minBrightness: Int): Boolean {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val strictReq = minBrightness.coerceIn(100, 250)
        val minReq = (minBrightness - 25).coerceIn(80, 240)
        val neutralBright = minC >= strictReq && (maxC - minC) <= 55
        val slightlyTintedBright = r >= minReq && g >= minReq && b >= strictReq && (maxC - minC) <= 90
        return neutralBright || slightlyTintedBright
    }

    private fun parseManaPair(raw: String): ManaReadResult {
        val trimmed = raw.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        if (trimmed.isEmpty()) return ManaReadResult(null, null, null, "", false)

        // Próba 1: bezpośredni odczyt "obecna / maks"
        tryExtractPair(trimmed)?.let { return it }

        // Próba 2: korekta najczęstszych pomyłek OCR na pikselowej czcionce
        val fixedSlash = trimmed
            .replace('⁄', '/')
            .replace('\\', '/')
            .replace('|', '/')
            .replace(Regex("[^\\S\\r\\n]+[Il!][^\\S\\r\\n]+"), " / ")

        tryExtractPair(fixedSlash)?.let { return it.copy(rawText = trimmed) }

        val fixedDigits = fixedSlash
            .replace('O', '0')
            .replace('o', '0')
            .replace('D', '0')
            .replace('I', '1')
            .replace('l', '1')
            .replace('S', '5')
            .replace('s', '5')
            .replace('B', '8')
            .replace('Z', '2')
            .replace('z', '2')

        tryExtractPair(fixedDigits)?.let { return it.copy(rawText = trimmed) }

        return ManaReadResult(null, null, null, trimmed, false)
    }

    private fun tryExtractPair(text: String): ManaReadResult? {
        val tightMatches = Regex("""(\d{1,7})[^\S\r\n]*/[^\S\r\n]*(\d{1,7})""").findAll(text).toList()
        val candidate = pickBestManaMatch(tightMatches, text)
        if (candidate != null) return candidate

        // Zapasowo, jeśli ML Kit wstawił spację wewnątrz liczby (np. "1 12 / 510")
        val looseMatches = Regex("""(\d[\d[^\S\r\n]]{0,8})/([\d[^\S\r\n]]{0,8}\d|\d)""").findAll(text).toList()
        return pickBestManaMatch(looseMatches, text)
    }

    private fun pickBestManaMatch(matches: List<MatchResult>, sourceText: String): ManaReadResult? {
        var bestValid: ManaReadResult? = null
        var bestFallback: ManaReadResult? = null
        for (m in matches) {
            val curStr = m.groupValues[1].replace(Regex("\\s+"), "")
            val maxStr = m.groupValues[2].replace(Regex("\\s+"), "")
            val cur = curStr.toIntOrNull() ?: continue
            val maxVal = maxStr.toIntOrNull() ?: continue
            if (maxVal > 0 && cur >= 0 && cur <= maxVal) {
                val pct = ((cur * 100.0) / maxVal).roundToInt().coerceIn(0, 100)
                if (bestValid == null || maxVal > (bestValid.max ?: 0)) {
                    bestValid = ManaReadResult(cur, maxVal, pct, sourceText, true)
                }
            } else if (bestFallback == null) {
                bestFallback = ManaReadResult(cur, maxVal, null, sourceText, false)
            }
        }
        return bestValid ?: bestFallback
    }

    private fun parseKeywords(raw: String): List<String> {
        return raw.split(',', ';')
            .map { normalize(it) }
            .filter { it.isNotEmpty() }
    }

    private fun matchKeywords(text: String, keywords: List<String>, matchAll: Boolean): String? {
        if (keywords.isEmpty()) return null
        val norm = normalize(text)
        if (norm.isEmpty()) return null
        return if (matchAll) {
            if (keywords.all { norm.contains(it) }) keywords.joinToString("+") else null
        } else {
            keywords.firstOrNull { norm.contains(it) }
        }
    }

    private fun normalize(raw: String): String {
        return raw.lowercase()
            .replace('—', '-')
            .replace('–', '-')
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun <T> postResult(cb: (T) -> Unit, result: T) {
        mainHandler.post { cb(result) }
    }

    private class CropBuffer(
        val pixels: IntArray,
        val width: Int,
        val height: Int
    )
}
