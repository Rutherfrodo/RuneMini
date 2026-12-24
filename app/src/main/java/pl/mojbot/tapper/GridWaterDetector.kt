package pl.mojbot.tapper

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.max
import kotlin.math.roundToInt

data class GridCell(
    val col: Int,
    val row: Int,
    val centerX: Float,
    val centerY: Float,
    val waterPct: Int,
    val excluded: Boolean
)

data class WaterScanResult(
    val validCells: List<GridCell>,
    val rejectedCells: List<GridCell>
)

object GridWaterDetector {

    fun cellKey(col: Int, row: Int): String = "$col,$row"

    fun detectWaterTiles(bitmap: Bitmap, cfg: FishingConfig): WaterScanResult {
        val valid = mutableListOf<GridCell>()
        val rejected = mutableListOf<GridCell>()
        val w = bitmap.width
        val h = bitmap.height
        val hsv = FloatArray(3)
        val tile = cfg.tileSizePx.coerceAtLeast(20f)
        val margin = ((1f - cfg.centerCropRatio.coerceIn(0.25f, 1f)) / 2f) * tile
        val step = if (tile >= 60f) 2 else 1

        for (r in 0 until cfg.rows) {
            for (c in 0 until cfg.cols) {
                val left = cfg.gridOriginX + c * tile
                val top = cfg.gridOriginY + r * tile
                val cx = left + tile / 2f
                val cy = top + tile / 2f
                val key = cellKey(c, r)

                if (cfg.excludedCells.contains(key)) {
                    rejected.add(GridCell(c, r, cx, cy, 0, excluded = true))
                    continue
                }

                val x0 = (left + margin).roundToInt()
                val y0 = (top + margin).roundToInt()
                val x1 = (left + tile - margin).roundToInt()
                val y1 = (top + tile - margin).roundToInt()

                if (x0 < 0 || y0 < 0 || x1 > w || y1 > h || x1 <= x0 || y1 <= y0) {
                    rejected.add(GridCell(c, r, cx, cy, 0, excluded = false))
                    continue
                }

                var total = 0
                var water = 0
                var y = y0
                while (y < y1) {
                    var x = x0
                    while (x < x1) {
                        val px = bitmap.getPixel(x, y)
                        total++
                        if (isWaterPixel(px, cfg, hsv)) water++
                        x += step
                    }
                    y += step
                }

                val pct = if (total > 0) ((water * 100f) / total).roundToInt() else 0
                val cell = GridCell(c, r, cx, cy, pct, excluded = false)
                if (pct >= cfg.minWaterPercent) valid.add(cell) else rejected.add(cell)
            }
        }
        return WaterScanResult(valid, rejected)
    }

    private fun isWaterPixel(color: Int, cfg: FishingConfig, hsv: FloatArray): Boolean {
        val b = Color.blue(color)
        val r = Color.red(color)
        if (b < 60 || b <= r) return false
        Color.colorToHSV(color, hsv)
        val hue = hsv[0]
        val sat = hsv[1]
        val value = hsv[2]
        val hueOk = if (cfg.hueMin <= cfg.hueMax) {
            hue in cfg.hueMin..cfg.hueMax
        } else {
            hue >= cfg.hueMin || hue <= cfg.hueMax
        }
        return hueOk && sat >= cfg.satMin && value >= cfg.valMin
    }

    /**
     * Szuka ciągłych odcinków jaskrawej czerwieni (typowa 1–2 px ramka zaznaczonego celu).
     */
    fun hasRedTargetBox(bitmap: Bitmap, rect: ScreenRect, minRun: Int = 10): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        val x0 = (rect.leftRatio * w).roundToInt().coerceIn(0, max(0, w - 1))
        val y0 = (rect.topRatio * h).roundToInt().coerceIn(0, max(0, h - 1))
        val x1 = (rect.rightRatio * w).roundToInt().coerceIn(x0 + 1, w)
        val y1 = (rect.bottomRatio * h).roundToInt().coerceIn(y0 + 1, h)
        val cw = x1 - x0
        val ch = y1 - y0
        if (cw < minRun || ch < minRun) return false

        val pixels = IntArray(cw * ch)
        bitmap.getPixels(pixels, 0, cw, x0, y0, cw, ch)

        var horizHits = 0
        for (row in 0 until ch) {
            var run = 0
            val base = row * cw
            for (col in 0 until cw) {
                if (isBrightTargetRed(pixels[base + col])) {
                    run++
                    if (run == minRun) {
                        horizHits++
                        if (horizHits >= 2) return true
                    }
                } else {
                    run = 0
                }
            }
        }

        var vertHits = 0
        for (col in 0 until cw) {
            var run = 0
            for (row in 0 until ch) {
                if (isBrightTargetRed(pixels[row * cw + col])) {
                    run++
                    if (run == minRun) {
                        vertHits++
                        if (vertHits >= 2) return true
                    }
                } else {
                    run = 0
                }
            }
        }
        return false
    }

    private fun isBrightTargetRed(c: Int): Boolean {
        val r = Color.red(c)
        val g = Color.green(c)
        val b = Color.blue(c)
        return r >= 185 && g <= 65 && b <= 65
    }

    /**
     * Mała sygnatura 16x16 jasności do wykrywania zablokowania postaci (anti-stuck).
     */
    fun computeFrameSignature(bitmap: Bitmap, rect: ScreenRect): IntArray {
        val w = bitmap.width
        val h = bitmap.height
        val x0 = (rect.leftRatio * w).roundToInt().coerceIn(0, max(0, w - 1))
        val y0 = (rect.topRatio * h).roundToInt().coerceIn(0, max(0, h - 1))
        val x1 = (rect.rightRatio * w).roundToInt().coerceIn(x0 + 1, w)
        val y1 = (rect.bottomRatio * h).roundToInt().coerceIn(y0 + 1, h)
        val grid = 16
        val sig = IntArray(grid * grid)
        val stepX = (x1 - x0).toFloat() / grid
        val stepY = (y1 - y0).toFloat() / grid
        var idx = 0
        for (gy in 0 until grid) {
            val py = (y0 + (gy + 0.5f) * stepY).roundToInt().coerceIn(0, h - 1)
            for (gx in 0 until grid) {
                val px = (x0 + (gx + 0.5f) * stepX).roundToInt().coerceIn(0, w - 1)
                val c = bitmap.getPixel(px, py)
                sig[idx++] = (Color.red(c) * 30 + Color.green(c) * 59 + Color.blue(c) * 11) / 100
            }
        }
        return sig
    }

    fun frameDiffRatio(a: IntArray, b: IntArray): Float {
        if (a.size != b.size || a.isEmpty()) return 1f
        var diffSum = 0L
        for (i in a.indices) {
            val d = a[i] - b[i]
            diffSum += if (d >= 0) d else -d
        }
        return diffSum.toFloat() / (a.size * 255f)
    }

    /**
     * Sprawdza, czy wewnątrz prostokąta paska HP/MP widać barwny pasek lub białą czcionkę.
     */
    fun hasBrightBarContent(bitmap: Bitmap, rect: ScreenRect): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        val x0 = (rect.leftRatio * w).roundToInt().coerceIn(0, max(0, w - 1))
        val y0 = (rect.topRatio * h).roundToInt().coerceIn(0, max(0, h - 1))
        val x1 = (rect.rightRatio * w).roundToInt().coerceIn(x0 + 1, w)
        val y1 = (rect.bottomRatio * h).roundToInt().coerceIn(y0 + 1, h)
        var total = 0
        var active = 0
        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                val c = bitmap.getPixel(x, y)
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                total++
                val isWhite = r >= 185 && g >= 185 && b >= 185
                val isColoredBar = (g > r + 35 && g > 110) || (b > r + 35 && b > 120) || (r > g + 45 && r > 140)
                if (isWhite || isColoredBar) active++
                x += 3
            }
            y += 2
        }
        return total > 0 && (active.toFloat() / total) >= 0.04f
    }
}
