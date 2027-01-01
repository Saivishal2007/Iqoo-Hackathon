package com.frameguide.app.vision

import android.graphics.RectF
import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer

enum class LightingStatus {
    LIGHTING_GOOD,
    LIGHTING_TOO_DARK,
    LIGHTING_FACE_DARK_BACKLIT,
    LIGHTING_TOO_BRIGHT,
    UNKNOWN
}

data class LightingResult(
    val status: LightingStatus,
    val confidence: Float,
    val faceBrightness: Float,
    val frameBrightness: Float,
    val faceMeanLuma: Float,
    val bgMeanLuma: Float,
    val faceBgRatio: Float,
    val darkFaceRatio: Float,
    val highlightRatio: Float,
    val backlightEvidence: Boolean,
    val darkPixelPct: Float,
    val brightPixelPct: Float,
    val isLightingGood: Boolean?,
    val temporalState: String = "LIGHTING_GOOD"
)

class LightingAnalyzer {

    private var activeStatus: LightingStatus = LightingStatus.LIGHTING_GOOD
    private var candidateStatus: LightingStatus = LightingStatus.LIGHTING_GOOD
    private var candidateFrameCount = 0

    companion object {
        private const val HYSTERESIS_FRAMES = 3
    }

    fun analyze(
        imageProxy: ImageProxy,
        faceBounds: RectF?,
        rotationDegrees: Int = imageProxy.imageInfo.rotationDegrees
    ): LightingResult {
        val plane = imageProxy.planes.firstOrNull() ?: return defaultLighting()
        val buffer: ByteBuffer = plane.buffer
        val width = imageProxy.width
        val height = imageProxy.height
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride

        if (width < 32 || height < 32) return defaultLighting()

        val step = 12

        // Determine normalized face bounds in BUFFER space.
        // faceBounds input is in UPRIGHT space [0..1] x [0..1].
        // If faceBounds is null or has zero/negative area, use default center face in upright space.
        val hasValidFace = faceBounds != null &&
            kotlin.math.abs(faceBounds.right - faceBounds.left) > 0.0001f &&
            kotlin.math.abs(faceBounds.bottom - faceBounds.top) > 0.0001f

        if (!hasValidFace) {
            var totalFrameLuma = 0.0
            var frameSamples = 0
            var darkFramePixels = 0
            var brightFramePixels = 0
            var y = 0
            while (y < height) {
                var x = 0
                while (x < width) {
                    val idx = y * rowStride + x * pixelStride
                    if (idx in 0 until buffer.limit()) {
                        val luma = (buffer.get(idx).toInt() and 0xFF)
                        totalFrameLuma += luma
                        frameSamples++
                        if (luma < 40) darkFramePixels++
                        if (luma > 235) brightFramePixels++
                    }
                    x += step
                }
                y += step
            }
            val frameMeanLuma = if (frameSamples > 0) (totalFrameLuma / frameSamples).toFloat() else 128f
            val frameBrightness = (frameMeanLuma / 255.0f).coerceIn(0f, 1f)
            val darkPixelPct = if (frameSamples > 0) (darkFramePixels.toFloat() / frameSamples.toFloat()) * 100.0f else 0f
            val brightPixelPct = if (frameSamples > 0) (brightFramePixels.toFloat() / frameSamples.toFloat()) * 100.0f else 0f

            return LightingResult(
                status = LightingStatus.UNKNOWN,
                confidence = 0.0f,
                faceBrightness = 0.0f,
                frameBrightness = frameBrightness,
                faceMeanLuma = 0f,
                bgMeanLuma = frameMeanLuma,
                faceBgRatio = 1.0f,
                darkFaceRatio = 0f,
                highlightRatio = 0f,
                backlightEvidence = false,
                darkPixelPct = darkPixelPct,
                brightPixelPct = brightPixelPct,
                isLightingGood = null,
                temporalState = "NO_FACE"
            )
        }

        val uprightFace = RectF().apply {
            left = faceBounds!!.left.coerceIn(0f, 1f)
            top = faceBounds.top.coerceIn(0f, 1f)
            right = faceBounds.right.coerceIn(0f, 1f)
            bottom = faceBounds.bottom.coerceIn(0f, 1f)
        }

        // Transform normalized upright face bounds to normalized buffer space bounds
        val bufferFaceRect = ImageCoordinates.uprightToBufferRect(uprightFace, rotationDegrees)
        val faceLeft = bufferFaceRect.left
        val faceRight = bufferFaceRect.right
        val faceTop = bufferFaceRect.top
        val faceBottom = bufferFaceRect.bottom

        var totalFrameLuma = 0.0
        var totalFaceLuma = 0.0
        var totalBgLuma = 0.0
        var frameSamples = 0
        var faceSamples = 0
        var bgSamples = 0

        var darkFacePixels = 0
        var highlightFacePixels = 0
        var darkFramePixels = 0
        var brightFramePixels = 0

        var y = 0
        while (y < height) {
            val normY = y.toFloat() / height.toFloat()

            var x = 0
            while (x < width) {
                val normX = x.toFloat() / width.toFloat()
                val idx = y * rowStride + x * pixelStride

                if (idx in 0 until buffer.limit()) {
                    val luma = (buffer.get(idx).toInt() and 0xFF)
                    totalFrameLuma += luma
                    frameSamples++

                    if (luma < 40) darkFramePixels++
                    if (luma > 235) brightFramePixels++

                    val isInsideFace = normX in faceLeft..faceRight && normY in faceTop..faceBottom
                    if (isInsideFace) {
                        totalFaceLuma += luma
                        faceSamples++
                        if (luma < 50) darkFacePixels++
                        if (luma > 230) highlightFacePixels++
                    } else {
                        totalBgLuma += luma
                        bgSamples++
                    }
                }
                x += step
            }
            y += step
        }

        if (frameSamples == 0) return defaultLighting()

        val frameMeanLuma = (totalFrameLuma / frameSamples).toFloat()
        val faceMeanLuma = if (faceSamples >= 4) (totalFaceLuma / faceSamples).toFloat() else frameMeanLuma
        val bgMeanLuma = if (bgSamples > 0) (totalBgLuma / bgSamples).toFloat() else faceMeanLuma

        val faceBrightness = (faceMeanLuma / 255.0f).coerceIn(0f, 1f)
        val bgBrightness = (bgMeanLuma / 255.0f).coerceIn(0f, 1f)
        val frameBrightness = (frameMeanLuma / 255.0f).coerceIn(0f, 1f)

        val faceBgRatio = if (bgBrightness > 0.05f) (faceBrightness / bgBrightness) else 1.0f
        val darkFaceRatio = if (faceSamples > 0) (darkFacePixels.toFloat() / faceSamples.toFloat()).coerceIn(0f, 1f) else 0f
        val highlightRatio = if (faceSamples > 0) (highlightFacePixels.toFloat() / faceSamples.toFloat()).coerceIn(0f, 1f) else 0f

        val darkPixelPct = (darkFramePixels.toFloat() / frameSamples.toFloat()) * 100.0f
        val brightPixelPct = (brightFramePixels.toFloat() / frameSamples.toFloat()) * 100.0f

        val isBacklit = faceBrightness < 0.35f && (bgBrightness > 0.58f || faceBgRatio < 0.55f)

        // Raw single-frame candidate calculation
        val rawCandidate = when {
            isBacklit -> LightingStatus.LIGHTING_FACE_DARK_BACKLIT
            faceBrightness < 0.28f || darkFaceRatio > 0.35f -> LightingStatus.LIGHTING_TOO_DARK
            faceBrightness > 0.88f || highlightRatio > 0.25f -> LightingStatus.LIGHTING_TOO_BRIGHT
            faceBrightness in 0.28f..0.88f -> LightingStatus.LIGHTING_GOOD
            else -> LightingStatus.UNKNOWN
        }

        // Apply 3-frame temporal hysteresis
        val smoothedStatus = applyLightingHysteresis(rawCandidate)

        val isGoodBool: Boolean? = when (smoothedStatus) {
            LightingStatus.LIGHTING_GOOD -> true
            LightingStatus.LIGHTING_TOO_DARK, LightingStatus.LIGHTING_FACE_DARK_BACKLIT, LightingStatus.LIGHTING_TOO_BRIGHT -> false
            LightingStatus.UNKNOWN -> null
        }

        val confidence = when (smoothedStatus) {
            LightingStatus.LIGHTING_GOOD -> 0.95f
            LightingStatus.LIGHTING_FACE_DARK_BACKLIT -> 0.90f
            LightingStatus.LIGHTING_TOO_DARK -> 0.88f
            LightingStatus.LIGHTING_TOO_BRIGHT -> 0.88f
            LightingStatus.UNKNOWN -> 0.50f
        }

        return LightingResult(
            status = smoothedStatus,
            confidence = confidence,
            faceBrightness = faceBrightness,
            frameBrightness = frameBrightness,
            faceMeanLuma = faceMeanLuma,
            bgMeanLuma = bgMeanLuma,
            faceBgRatio = faceBgRatio,
            darkFaceRatio = darkFaceRatio,
            highlightRatio = highlightRatio,
            backlightEvidence = isBacklit,
            darkPixelPct = darkPixelPct,
            brightPixelPct = brightPixelPct,
            isLightingGood = isGoodBool,
            temporalState = smoothedStatus.name
        )
    }

    private fun applyLightingHysteresis(raw: LightingStatus): LightingStatus {
        if (raw == candidateStatus) {
            candidateFrameCount++
            if (candidateFrameCount >= HYSTERESIS_FRAMES) {
                activeStatus = raw
            }
        } else {
            candidateStatus = raw
            candidateFrameCount = 1
        }
        return activeStatus
    }

    fun defaultLighting(): LightingResult {
        return LightingResult(
            status = LightingStatus.UNKNOWN,
            confidence = 0.0f,
            faceBrightness = 0.5f,
            frameBrightness = 0.5f,
            faceMeanLuma = 128f,
            bgMeanLuma = 128f,
            faceBgRatio = 1.0f,
            darkFaceRatio = 0f,
            highlightRatio = 0f,
            backlightEvidence = false,
            darkPixelPct = 0f,
            brightPixelPct = 0f,
            isLightingGood = null, // Neutral!
            temporalState = "UNKNOWN"
        )
    }

    fun reset() {
        activeStatus = LightingStatus.LIGHTING_GOOD
        candidateStatus = LightingStatus.LIGHTING_GOOD
        candidateFrameCount = 0
    }
}
