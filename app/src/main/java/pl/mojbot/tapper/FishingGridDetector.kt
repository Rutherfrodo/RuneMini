package pl.mojbot.tapper

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

data class FishingCell(
    val col: Int,
    val row: Int,
    val centerX: Float,
    val centerY: Float,
    val blueFraction: Float,
    val isExcluded: Boolean,
    val isWater: Boolean,
    val inBounds: Boolean
) {
    val key: String get() = FishingGridDetector.cellKey(col, row)
}

data class FishingScanResult(
    val cells: List<FishingCell>,
    val waterCells: List<FishingCell>,
    val screenWidth: Int,
    val screenHeight: Int,
    val timestampMs: Long
) {
    val waterCount: Int get() = waterCells.size
    val excludedCount: Int get() = cells.count { it.isExcluded }
}

data class FishingTarget(
    val cell: FishingCell,
    val tapX: Float,
    val tapY: Float
)

class FishingGridDetector {

    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var closed = false

    /**
     * Synchronicznie kopiuje wycinek siatki (nie zwalnia [source]),
     * a wykrywanie niebieskich/błękitnych kratek wykonuje w wątku roboczym.
     */
    fun scanAsync(
        source: Bitmap,
        config: FishingConfig,
        onResult: (FishingScanResult) -> Unit
    ) {
        val screenW = if (!source.isRecycled) source.width else 0
        val screenH = if (!source.isRecycled) source.height else 0
        val excludedSnapshot = HashSet(config.excludedCells)
        val scanTime = SystemClock.elapsedRealtime()

        val crop = extractGridCrop(source, config)
        if (crop == null || closed) {
            val emptyCells = buildOutOfBoundsCells(config, excludedSnapshot)
            postResult(
                onResult,
                FishingScanResult(emptyCells, emptyList(), screenW, screenH, scanTime)
            )
            return
        }

        val cols = config.cols.coerceIn(1, 30)
        val rows = config.rows.coerceIn(1, 30)
        val originX = config.originX
        val originY = config.originY
        val cellW = config.cellWidth.coerceAtLeast(16f)
        val cellH = config.cellHeight.coerceAtLeast(16f)
        val innerRatio = config.innerSampleRatio.coerceIn(0.20f, 1f)
        val hueMin = config.hueMin.coerceIn(0f, 360f)
        val hueMax = config.hueMax.coerceIn(0f, 360f)
        val satMin = config.satMin.coerceIn(0f, 1f)
        val valMin = config.valMin.coerceIn(0f, 1f)
        val minBlueFraction = config.minBlueFraction.coerceIn(0.05f, 1f)

        try {
            worker.execute {
                val cells = ArrayList<FishingCell>(cols * rows)
                val waterCells = ArrayList<FishingCell>()
                val hsv = FloatArray(3)

                val marginX = cellW * (1f - innerRatio) * 0.5f
                val marginY = cellH * (1f - innerRatio) * 0.5f
                val cropRight = crop.left + crop.width
                val cropBottom = crop.top + crop.height

                for (r in 0 until rows) {
                    val cellTop = originY + r * cellH
                    val centerY = cellTop + cellH * 0.5f
                    val desiredTop = floor(cellTop + marginY).toInt()
                    val desiredBottom = ceil(cellTop + cellH - marginY).toInt()
                    val expectedH = max(1, desiredBottom - desiredTop)

                    for (c in 0 until cols) {
                        val cellLeft = originX + c * cellW
                        val centerX = cellLeft + cellW * 0.5f
                        val key = cellKey(c, r)
                        val isExcluded = excludedSnapshot.contains(key)

                        val desiredLeft = floor(cellLeft + marginX).toInt()
                        val desiredRight = ceil(cellLeft + cellW - marginX).toInt()
                        val expectedW = max(1, desiredRight - desiredLeft)

                        val sampleLeft = max(desiredLeft, crop.left)
                        val sampleTop = max(desiredTop, crop.top)
                        val sampleRight = min(desiredRight, cropRight)
                        val sampleBottom = min(desiredBottom, cropBottom)

                        val sampleW = sampleRight - sampleLeft
                        val sampleH = sampleBottom - sampleTop
                        val inBounds = sampleW > 0 &&
                            sampleH > 0 &&
                            centerX >= 0f && centerX < screenW &&
                            centerY >= 0f && centerY < screenH &&
                            (sampleW.toFloat() * sampleH.toFloat()) >=
                            (expectedW.toFloat() * expectedH.toFloat() * 0.25f)

                        if (!inBounds) {
                            cells.add(
                                FishingCell(
                                    col = c,
                                    row = r,
                                    centerX = centerX,
                                    centerY = centerY,
                                    blueFraction = 0f,
                                    isExcluded = isExcluded,
                                    isWater = false,
                                    inBounds = false
                                )
                            )
                            continue
                        }

                        val step = max(1, min(3, min(sampleW, sampleH) / 12))
                        var total = 0
                        var blue = 0

                        var y = sampleTop
                        while (y < sampleBottom) {
                            val rowOffset = (y - crop.top) * crop.width
                            var x = sampleLeft
                            while (x < sampleRight) {
                                val pixel = crop.pixels[rowOffset + (x - crop.left)]
                                if (isWaterPixel(pixel, hueMin, hueMax, satMin, valMin, hsv)) {
                                    blue++
                                }
                                total++
                                x += step
                            }
                            y += step
                        }

                        val fraction = if (total > 0) blue.toFloat() / total.toFloat() else 0f
                        val isWater = !isExcluded && fraction >= minBlueFraction
                        val cell = FishingCell(
                            col = c,
                            row = r,
                            centerX = centerX,
                            centerY = centerY,
                            blueFraction = fraction,
                            isExcluded = isExcluded,
                            isWater = isWater,
                            inBounds = true
                        )
                        cells.add(cell)
                        if (isWater) waterCells.add(cell)
                    }
                }

                postResult(
                    onResult,
                    FishingScanResult(cells, waterCells, screenW, screenH, scanTime)
                )
            }
        } catch (_: Exception) {
            postResult(
                onResult,
                FishingScanResult(emptyList(), emptyList(), screenW, screenH, scanTime)
            )
        }
    }

    fun close() {
        closed = true
        try {
            worker.shutdown()
        } catch (_: Exception) {
        }
    }

    private fun isWaterPixel(
        color: Int,
        hueMin: Float,
        hueMax: Float,
        satMin: Float,
        valMin: Float,
        hsv: FloatArray
    ): Boolean {
        Color.colorToHSV(color, hsv)
        val h = hsv[0]
        val s = hsv[1]
        val v = hsv[2]
        val hueOk = if (hueMin <= hueMax) {
            h >= hueMin && h <= hueMax
        } else {
            h >= hueMin || h <= hueMax
        }
        return hueOk && s >= satMin && v >= valMin
    }

    private fun extractGridCrop(source: Bitmap, config: FishingConfig): GridCropBuffer? {
        return try {
            if (source.isRecycled || source.width <= 0 || source.height <= 0) return null
            val w = source.width
            val h = source.height
            val cols = config.cols.coerceIn(1, 30)
            val rows = config.rows.coerceIn(1, 30)
            val cellW = config.cellWidth.coerceAtLeast(16f)
            val cellH = config.cellHeight.coerceAtLeast(16f)

            val rawLeft = floor(config.originX).toInt()
            val rawTop = floor(config.originY).toInt()
            val rawRight = ceil(config.originX + cols * cellW).toInt()
            val rawBottom = ceil(config.originY + rows * cellH).toInt()

            if (rawRight <= 0 || rawBottom <= 0 || rawLeft >= w || rawTop >= h) return null

            val left = rawLeft.coerceIn(0, w - 1)
            val top = rawTop.coerceIn(0, h - 1)
            val right = rawRight.coerceIn(left + 1, w)
            val bottom = rawBottom.coerceIn(top + 1, h)
            val cropW = right - left
            val cropH = bottom - top

            val pixels = IntArray(cropW * cropH)
            source.getPixels(pixels, 0, cropW, left, top, cropW, cropH)
            GridCropBuffer(pixels, left, top, cropW, cropH)
        } catch (_: Exception) {
            null
        }
    }

    private fun buildOutOfBoundsCells(
        config: FishingConfig,
        excluded: Set<String>
    ): List<FishingCell> {
        val cols = config.cols.coerceIn(1, 30)
        val rows = config.rows.coerceIn(1, 30)
        val cellW = config.cellWidth.coerceAtLeast(16f)
        val cellH = config.cellHeight.coerceAtLeast(16f)
        val list = ArrayList<FishingCell>(cols * rows)
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                list.add(
                    FishingCell(
                        col = c,
                        row = r,
                        centerX = config.originX + (c + 0.5f) * cellW,
                        centerY = config.originY + (r + 0.5f) * cellH,
                        blueFraction = 0f,
                        isExcluded = excluded.contains(cellKey(c, r)),
                        isWater = false,
                        inBounds = false
                    )
                )
            }
        }
        return list
    }

    private fun postResult(cb: (FishingScanResult) -> Unit, result: FishingScanResult) {
        mainHandler.post { cb(result) }
    }

    private class GridCropBuffer(
        val pixels: IntArray,
        val left: Int,
        val top: Int,
        val width: Int,
        val height: Int
    )

    companion object {
        fun cellKey(col: Int, row: Int): String = "$col,$row"

        fun pickRandomTarget(
            waterCells: List<FishingCell>,
            config: FishingConfig,
            lastCellKey: String?,
            screenWidth: Int = 0,
            screenHeight: Int = 0
        ): FishingTarget? {
            if (waterCells.isEmpty()) return null
            val pool = if (config.avoidLastTile && waterCells.size > 1 && lastCellKey != null) {
                val filtered = waterCells.filter { it.key != lastCellKey }
                if (filtered.isNotEmpty()) filtered else waterCells
            } else {
                waterCells
            }
            val chosen = pool[Random.nextInt(pool.size)]
            val offRatio = config.tileRandomOffsetRatio.coerceIn(0f, 0.45f)
            val maxOffX = config.cellWidth.coerceAtLeast(16f) * offRatio
            val maxOffY = config.cellHeight.coerceAtLeast(16f) * offRatio
            val dx = if (maxOffX > 0f) (Random.nextFloat() * 2f - 1f) * maxOffX else 0f
            val dy = if (maxOffY > 0f) (Random.nextFloat() * 2f - 1f) * maxOffY else 0f

            var tapX = (chosen.centerX + dx).coerceAtLeast(0f)
            var tapY = (chosen.centerY + dy).coerceAtLeast(0f)
            if (screenWidth > 1) tapX = tapX.coerceAtMost((screenWidth - 1).toFloat())
            if (screenHeight > 1) tapY = tapY.coerceAtMost((screenHeight - 1).toFloat())

            return FishingTarget(chosen, tapX, tapY)
        }
    }
}
