package com.frameguide.app.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class ImageAdjustmentSuggestions(
    val brightnessDelta: Int,
    val contrastDelta: Int,
    val saturationDelta: Int,
    val exposureDelta: Int,
    val sharpnessDelta: Int
)

class SuggestedAdjustmentsCalculator {

    fun calculateSuggestions(bitmap: Bitmap): ImageAdjustmentSuggestions {
        val width = bitmap.width
        val height = bitmap.height
        val step = 8 // Sample pixels for speed

        var totalLuma = 0.0
        var totalSat = 0.0
        var darkPixels = 0
        var brightPixels = 0
        var sampleCount = 0

        val pixels = IntArray((width / step) * (height / step))
        var idx = 0

        for (y in 0 until height step step) {
            for (x in 0 until width step step) {
                if (idx < pixels.size) {
                    val pixel = bitmap.getPixel(x, y)
                    pixels[idx++] = pixel

                    val r = (pixel shr 16) and 0xFF
                    val g = (pixel shr 8) and 0xFF
                    val b = pixel and 0xFF

                    val luma = 0.299 * r + 0.587 * g + 0.114 * b
                    val maxC = maxOf(r, g, b)
                    val minC = minOf(r, g, b)
                    val sat = if (maxC > 0) (maxC - minC).toDouble() / maxC else 0.0

                    if (luma < 50) darkPixels++
                    if (luma > 205) brightPixels++

                    totalLuma += luma
                    totalSat += sat
                    sampleCount++
                }
            }
        }

        if (sampleCount == 0) {
            return ImageAdjustmentSuggestions(8, 3, -2, 4, 2)
        }

        val avgLuma = totalLuma / sampleCount
        val avgSat = totalSat / sampleCount

        // Calculate contrast (std dev of luma)
        var lumaVariance = 0.0
        for (i in 0 until sampleCount) {
            val pixel = pixels[i]
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            val luma = 0.299 * r + 0.587 * g + 0.114 * b
            lumaVariance += (luma - avgLuma) * (luma - avgLuma)
        }
        val stdDevLuma = sqrt(lumaVariance / sampleCount)

        // Compute recommended deltas
        val brightnessDelta = when {
            avgLuma < 100 -> ((120 - avgLuma) * 0.15).roundToInt().coerceIn(3, 12)
            avgLuma > 165 -> ((140 - avgLuma) * 0.15).roundToInt().coerceIn(-12, -3)
            else -> +4
        }

        val contrastDelta = when {
            stdDevLuma < 40 -> +6
            stdDevLuma > 75 -> -3
            else -> +3
        }

        val saturationDelta = when {
            avgSat < 0.2 -> +5
            avgSat > 0.6 -> -4
            else -> -2
        }

        val exposureDelta = when {
            darkPixels > (sampleCount * 0.25) -> +6
            brightPixels > (sampleCount * 0.25) -> -5
            else -> +3
        }

        val sharpnessDelta = +2

        return ImageAdjustmentSuggestions(
            brightnessDelta = brightnessDelta,
            contrastDelta = contrastDelta,
            saturationDelta = saturationDelta,
            exposureDelta = exposureDelta,
            sharpnessDelta = sharpnessDelta
        )
    }

    fun applyAdjustments(
        original: Bitmap,
        brightnessDelta: Int,
        contrastDelta: Int,
        saturationDelta: Int,
        exposureDelta: Int,
        sharpnessDelta: Int
    ): Bitmap {
        val result = Bitmap.createBitmap(original.width, original.height, original.config ?: Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)

        // Combine brightness and exposure into offset & scale factors
        val totalBrightnessOffset = (brightnessDelta * 2.5f) + (exposureDelta * 2.0f)
        val contrastFactor = 1.0f + (contrastDelta * 0.03f)
        val saturationFactor = 1.0f + (saturationDelta * 0.03f)

        val cm = ColorMatrix().apply {
            setConcat(
                ColorMatrix().apply { setScale(contrastFactor, contrastFactor, contrastFactor, 1f) },
                ColorMatrix(
                    floatArrayOf(
                        1f, 0f, 0f, 0f, totalBrightnessOffset,
                        0f, 1f, 0f, 0f, totalBrightnessOffset,
                        0f, 0f, 1f, 0f, totalBrightnessOffset,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            setSaturation(saturationFactor)
        }

        val paint = Paint().apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }

        canvas.drawBitmap(original, 0f, 0f, paint)
        return result
    }
}
