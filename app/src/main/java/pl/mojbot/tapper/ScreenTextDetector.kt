package pl.mojbot.tapper

import android.graphics.Bitmap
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

class ScreenTextDetector {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * Przejmuje bitmapę [source] i bezpiecznie ją zwalnia po wycięciu obszaru.
     */
    fun analyze(
        source: Bitmap,
        config: TextAlertConfig,
        forceOcr: Boolean = false,
        onResult: (TextDetectionResult) -> Unit
    ) {
        worker.execute {
            val cropW: Int
            val cropH: Int
            val rawPixels: IntArray
            val maskPixels: IntArray?
            val redCount: Int

            try {
                val w = source.width
                val h = source.height
                val left = (config.leftRatio * w).roundToInt().coerceIn(0, max(0, w - 1))
                val top = (config.topRatio * h).roundToInt().coerceIn(0, max(0, h - 1))
                val right = (config.rightRatio * w).roundToInt().coerceIn(left + 1, w)
                val bottom = (config.bottomRatio * h).roundToInt().coerceIn(top + 1, h)
                cropW = right - left
                cropH = bottom - top

                rawPixels = IntArray(cropW * cropH)
                source.getPixels(rawPixels, 0, cropW, left, top, cropW, cropH)

                val hsv = FloatArray(3)
                var count = 0
                val mask = if (config.redOnly || forceOcr) IntArray(rawPixels.size) else null
                for (i in rawPixels.indices) {
                    val isRed = isRedPixel(rawPixels[i], hsv)
                    if (isRed) count++
                    if (mask != null) {
                        mask[i] = if (isRed) Color.BLACK else Color.WHITE
                    }
                }
                redCount = count
                maskPixels = mask
            } catch (_: Exception) {
                postResult(onResult, TextDetectionResult(0, "", null, false))
                return@execute
            } finally {
                try {
                    source.recycle()
                } catch (_: Exception) {
                }
            }

            val keywords = parseKeywords(config.keywords)

            // Bramka wstępna: jeśli brak wystarczającej liczby czerwonych pikseli, pomiń OCR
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
                val maskBmp = buildScaledBitmap(maskPixels!!, cropW, cropH)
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
                        // Drugi przebieg po surowym obrazie, jeśli maska ucięła cienkie krawędzie liter
                        val rawBmp = buildScaledBitmap(rawPixels, cropW, cropH)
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
                val rawBmp = buildScaledBitmap(rawPixels, cropW, cropH)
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
    }

    fun close() {
        try {
            worker.shutdown()
        } catch (_: Exception) {
        }
        try {
            recognizer.close()
        } catch (_: Exception) {
        }
    }

    private fun runRecognizer(bitmap: Bitmap, onDone: (String) -> Unit) {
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

    private fun buildScaledBitmap(pixels: IntArray, width: Int, height: Int): Bitmap {
        val base = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        val scale = max(1f, min(3f, max(320f / width, 96f / height)))
        return if (scale > 1.05f) {
            val targetW = max(32, (width * scale).roundToInt())
            val targetH = max(32, (height * scale).roundToInt())
            val scaled = Bitmap.createScaledBitmap(base, targetW, targetH, true)
            if (scaled !== base) base.recycle()
            scaled
        } else if (width < 32 || height < 32) {
            val scaled = Bitmap.createScaledBitmap(base, max(32, width), max(32, height), true)
            if (scaled !== base) base.recycle()
            scaled
        } else {
            base
        }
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

    private fun postResult(cb: (TextDetectionResult) -> Unit, result: TextDetectionResult) {
        mainHandler.post { cb(result) }
    }
}
