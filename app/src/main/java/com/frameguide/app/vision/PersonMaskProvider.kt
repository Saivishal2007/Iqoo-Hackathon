package com.frameguide.app.vision

import android.graphics.RectF
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.Segmenter
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.google.mlkit.vision.segmentation.SegmentationMask
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class MaskMode {
    SEGMENTATION,
    GEOMETRY_FALLBACK
}

enum class SegmentationCapability {
    SEGMENTATION_AVAILABLE,
    SEGMENTATION_UNAVAILABLE,
    ERROR
}

enum class MaskQuality {
    VALID,
    INVALID,
    UNSTABLE
}

data class PersonMaskResult(
    val maskAvailable: Boolean = false,
    val maskWidth: Int = 32,
    val maskHeight: Int = 32,
    val confidence: Float = 0f,
    val personCoverage: Float = 0f,
    val dilatedMaskGrid: Array<BooleanArray> = Array(32) { BooleanArray(32) },
    val processingTimestamp: Long = System.currentTimeMillis(),
    val inferenceDurationMs: Long = 0L,
    val maskQuality: MaskQuality = MaskQuality.VALID,
    val stabilityIoU: Float = 1.0f,
    val maskMode: MaskMode = MaskMode.GEOMETRY_FALLBACK,
    val capability: SegmentationCapability = SegmentationCapability.SEGMENTATION_UNAVAILABLE,
    val hasHandOnHead: Boolean = false,
    val hasHandCoveringFace: Boolean = false,
    val hasArmCrossingFace: Boolean = false
)

/**
 * PersonMaskProvider encapsulates real on-device person segmentation via ML Kit Selfie Segmentation.
 * Validates mask quality, temporal stability (IoU), and morphological mask dilation.
 * Falls back safely to GEOMETRY_FALLBACK when segmentation is unavailable, invalid, or unstable.
 */
class PersonMaskProvider {

    private var segmenter: Segmenter? = null
    private var isSegmenterAvailable = false
    private var lastMaskGrid: Array<BooleanArray>? = null

    private val isSegmenting = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile
    private var isClosed = false

    init {
        try {
            val options = SelfieSegmenterOptions.Builder()
                .setDetectorMode(SelfieSegmenterOptions.STREAM_MODE)
                .build()
            segmenter = Segmentation.getClient(options)
            isSegmenterAvailable = true
        } catch (e: Exception) {
            isSegmenterAvailable = false
        }
    }

    @Volatile
    var latestMaskResult: PersonMaskResult = PersonMaskResult()
        private set

    fun isSegmentationAvailable(): Boolean = isSegmenterAvailable && !isClosed

    fun isIdle(): Boolean = !isSegmenting.get() && !isClosed && isSegmenterAvailable

    /**
     * Attempts to acquire the segmentation lock for a new frame.
     * Returns true if acquired (caller must subsequent invoke [processSegmentationAsync]).
     * Returns false if a previous segmentation task is still running or provider is closed.
     */
    fun tryAcquireSegmentation(): Boolean {
        if (isClosed || !isSegmenterAvailable) return false
        return isSegmenting.compareAndSet(false, true)
    }

    /**
     * Asynchronously executes live ML Kit Selfie Segmentation on [image].
     * Caller MUST only invoke this if [tryAcquireSegmentation] returned true.
     * Guarantees that [onComplete] is called exactly once when inference completes or fails.
     */
    fun processSegmentationAsync(
        image: InputImage,
        faceBoundsNormalized: RectF?,
        gridRows: Int = 32,
        gridCols: Int = 32,
        onComplete: (() -> Unit)? = null
    ) {
        val activeSegmenter = segmenter
        if (activeSegmenter == null || isClosed) {
            isSegmenting.set(false)
            try {
                onComplete?.invoke()
            } catch (e: Exception) { /* Ignore */ }
            return
        }

        val startTime = System.currentTimeMillis()
        try {
            activeSegmenter.process(image)
                .addOnSuccessListener { mask ->
                    try {
                        val inferenceDuration = System.currentTimeMillis() - startTime
                        val byteBuffer = mask.buffer
                        byteBuffer.rewind()
                        val floatBuffer = byteBuffer.asFloatBuffer()
                        val result = processSegmentationMask(
                            rawBuffer = floatBuffer,
                            maskW = mask.width,
                            maskH = mask.height,
                            gridRows = gridRows,
                            gridCols = gridCols,
                            faceBoundsNormalized = faceBoundsNormalized,
                            inferenceDurationMs = inferenceDuration
                        )
                        latestMaskResult = result
                    } catch (e: Exception) {
                        val fallback = generateGeometryFallback(
                            gridRows,
                            gridCols,
                            faceBoundsNormalized,
                            SegmentationCapability.ERROR
                        )
                        latestMaskResult = fallback
                    }
                }
                .addOnFailureListener {
                    val fallback = generateGeometryFallback(
                        gridRows,
                        gridCols,
                        faceBoundsNormalized,
                        SegmentationCapability.ERROR
                    )
                    latestMaskResult = fallback
                }
                .addOnCompleteListener {
                    isSegmenting.set(false)
                    try {
                        onComplete?.invoke()
                    } catch (e: Exception) { /* Ignore */ }
                }
        } catch (e: Exception) {
            isSegmenting.set(false)
            try {
                onComplete?.invoke()
            } catch (ex: Exception) { /* Ignore */ }
        }
    }

    /**
     * Backward-compatible entry point for asynchronous segmentation.
     * If segmenter is currently busy, drops frame segmentation and delivers [latestMaskResult].
     */
    fun analyzeImage(
        image: InputImage,
        faceBoundsNormalized: RectF?,
        gridRows: Int = 32,
        gridCols: Int = 32,
        onResult: ((PersonMaskResult) -> Unit)? = null
    ) {
        if (!tryAcquireSegmentation()) {
            onResult?.invoke(latestMaskResult)
            return
        }
        processSegmentationAsync(image, faceBoundsNormalized, gridRows, gridCols) {
            onResult?.invoke(latestMaskResult)
        }
    }

    /**
     * Synchronously processes raw FloatBuffer or Byte mask array into a PersonMaskResult.
     */
    fun processSegmentationMask(
        rawBuffer: FloatBuffer?,
        maskW: Int,
        maskH: Int,
        gridRows: Int,
        gridCols: Int,
        faceBoundsNormalized: RectF?,
        inferenceDurationMs: Long = 0L
    ): PersonMaskResult {
        val startTime = System.currentTimeMillis()

        if (rawBuffer == null || maskW <= 0 || maskH <= 0) {
            return generateGeometryFallback(gridRows, gridCols, faceBoundsNormalized, if (isSegmenterAvailable) SegmentationCapability.SEGMENTATION_AVAILABLE else SegmentationCapability.SEGMENTATION_UNAVAILABLE)
        }

        val rawGrid = Array(gridRows) { BooleanArray(gridCols) }
        var rawSubjectCount = 0

        // Downsample/map raw FloatBuffer mask (values 0.0..1.0) into gridRows x gridCols
        for (r in 0 until gridRows) {
            val srcY = ((r + 0.5f) / gridRows.toFloat() * maskH).toInt().coerceIn(0, maskH - 1)
            for (c in 0 until gridCols) {
                val srcX = ((c + 0.5f) / gridCols.toFloat() * maskW).toInt().coerceIn(0, maskW - 1)
                val bufferIdx = srcY * maskW + srcX
                val prob = if (bufferIdx < rawBuffer.capacity()) rawBuffer.get(bufferIdx) else 0f
                val isSubject = prob >= 0.40f
                rawGrid[r][c] = isSubject
                if (isSubject) rawSubjectCount++
            }
        }

        val rawCoverage = (rawSubjectCount.toFloat() / (gridRows * gridCols).toFloat()) * 100f

        // 1. Mask Validation Rules
        var isValidMask = true
        // Rule A: Coverage check (reject if < 2% or > 85%)
        if (rawCoverage < 2.0f || rawCoverage > 85.0f) {
            isValidMask = false
        }

        // Rule B: Face overlap check
        if (isValidMask && faceBoundsNormalized != null) {
            val fw = abs(faceBoundsNormalized.right - faceBoundsNormalized.left)
            val fh = abs(faceBoundsNormalized.bottom - faceBoundsNormalized.top)

            if (fw > 0.01f && fh > 0.01f) {
                val cx = (faceBoundsNormalized.left + faceBoundsNormalized.right) / 2f
                val cy = (faceBoundsNormalized.top + faceBoundsNormalized.bottom) / 2f

                val faceStartR = ((cy - fh * 0.4f) * gridRows).toInt().coerceIn(0, gridRows - 1)
                val faceEndR = ((cy + fh * 0.4f) * gridRows).toInt().coerceIn(0, gridRows - 1)
                val faceStartC = ((cx - fw * 0.4f) * gridCols).toInt().coerceIn(0, gridCols - 1)
                val faceEndC = ((cx + fw * 0.4f) * gridCols).toInt().coerceIn(0, gridCols - 1)

                var faceBlocksCount = 0
                var faceOverlapCount = 0

                for (r in faceStartR..faceEndR) {
                    for (c in faceStartC..faceEndC) {
                        faceBlocksCount++
                        if (rawGrid[r][c]) faceOverlapCount++
                    }
                }

                val faceOverlapRatio = if (faceBlocksCount > 0) faceOverlapCount.toFloat() / faceBlocksCount.toFloat() else 0f
                if (faceOverlapRatio < 0.15f) {
                    isValidMask = false
                }
            }
        }

        if (!isValidMask) {
            val fb = generateGeometryFallback(gridRows, gridCols, faceBoundsNormalized, SegmentationCapability.SEGMENTATION_AVAILABLE)
            return fb.copy(
                maskQuality = MaskQuality.INVALID,
                inferenceDurationMs = inferenceDurationMs
            )
        }

        // 2. Temporal Mask Stability Calculation (Intersection over Union)
        var iou = 1.0f
        lastMaskGrid?.let { prevGrid ->
            var intersection = 0
            var union = 0
            for (r in 0 until gridRows) {
                for (c in 0 until gridCols) {
                    val curr = rawGrid[r][c]
                    val prev = prevGrid[r][c]
                    if (curr && prev) intersection++
                    if (curr || prev) union++
                }
            }
            iou = if (union > 0) intersection.toFloat() / union.toFloat() else 1.0f
        }
        lastMaskGrid = rawGrid

        val maskQuality = when {
            iou >= 0.60f -> MaskQuality.VALID
            iou >= 0.40f -> MaskQuality.VALID
            else -> MaskQuality.UNSTABLE
        }

        // 3. Morphological Grid Dilation (Radius = 1 block expansion)
        val dilatedGrid = Array(gridRows) { BooleanArray(gridCols) }
        var dilatedSubjectCount = 0

        for (r in 0 until gridRows) {
            for (c in 0 until gridCols) {
                var isSubject = false
                for (dr in -1..1) {
                    for (dc in -1..1) {
                        val nr = r + dr
                        val nc = c + dc
                        if (nr in 0 until gridRows && nc in 0 until gridCols && rawGrid[nr][nc]) {
                            isSubject = true
                            break
                        }
                    }
                    if (isSubject) break
                }
                dilatedGrid[r][c] = isSubject
                if (isSubject) dilatedSubjectCount++
            }
        }

        val dilatedCoverage = (dilatedSubjectCount.toFloat() / (gridRows * gridCols).toFloat()) * 100f

        return PersonMaskResult(
            maskAvailable = true,
            maskWidth = gridCols,
            maskHeight = gridRows,
            confidence = 0.90f,
            personCoverage = dilatedCoverage,
            dilatedMaskGrid = dilatedGrid,
            processingTimestamp = startTime,
            inferenceDurationMs = inferenceDurationMs,
            maskQuality = maskQuality,
            stabilityIoU = iou,
            maskMode = MaskMode.SEGMENTATION,
            capability = SegmentationCapability.SEGMENTATION_AVAILABLE
        )
    }

    /**
     * Fallback geometry builder used when segmentation is unavailable, invalid, or errored.
     */
    fun generateGeometryFallback(
        gridRows: Int,
        gridCols: Int,
        faceBoundsNormalized: RectF?,
        capability: SegmentationCapability = SegmentationCapability.SEGMENTATION_UNAVAILABLE
    ): PersonMaskResult {
        val grid = Array(gridRows) { BooleanArray(gridCols) }

        if (faceBoundsNormalized == null) {
            return PersonMaskResult(
                maskAvailable = false,
                maskWidth = gridCols,
                maskHeight = gridRows,
                personCoverage = 0f,
                dilatedMaskGrid = grid,
                maskQuality = MaskQuality.INVALID,
                stabilityIoU = 1.0f,
                maskMode = MaskMode.GEOMETRY_FALLBACK,
                capability = capability
            )
        }

        val cx = (faceBoundsNormalized.left + faceBoundsNormalized.right) / 2f
        val cy = (faceBoundsNormalized.top + faceBoundsNormalized.bottom) / 2f
        val fw = abs(faceBoundsNormalized.right - faceBoundsNormalized.left)
        val fh = abs(faceBoundsNormalized.bottom - faceBoundsNormalized.top)

        val faceTop = cy - fh * 0.50f
        val headTopExclusion = (faceTop - fh * 0.45f).coerceIn(0f, 1f)
        val headBottomExclusion = cy + fh * 0.45f
        val headHalfWidthExclusion = fw * 1.35f
        val shoulderHalfWidthExclusion = (fw * 3.40f).coerceAtLeast(0.55f)

        var subjectCount = 0
        for (r in 0 until gridRows) {
            val normY = (r + 0.5f) / gridRows.toFloat()
            val isBodyY = normY >= headBottomExclusion

            val subjectHalfW = if (isBodyY) {
                val t = ((normY - headBottomExclusion) / (1.0f - headBottomExclusion).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
                headHalfWidthExclusion + t * (shoulderHalfWidthExclusion - headHalfWidthExclusion)
            } else {
                headHalfWidthExclusion
            }

            for (c in 0 until gridCols) {
                val normX = (c + 0.5f) / gridCols.toFloat()

                val isInsideHeadExclusion = (normY in headTopExclusion..headBottomExclusion) && (abs(normX - cx) <= headHalfWidthExclusion)
                val isInsideBodyExclusion = (normY > headBottomExclusion) && (abs(normX - cx) <= subjectHalfW)

                val isSubject = isInsideHeadExclusion || isInsideBodyExclusion
                grid[r][c] = isSubject
                if (isSubject) subjectCount++
            }
        }

        val coverage = (subjectCount.toFloat() / (gridRows * gridCols).toFloat()) * 100f
        return PersonMaskResult(
            maskAvailable = false,
            maskWidth = gridCols,
            maskHeight = gridRows,
            confidence = 0.50f,
            personCoverage = coverage,
            dilatedMaskGrid = grid,
            maskQuality = MaskQuality.VALID,
            stabilityIoU = 1.0f,
            maskMode = MaskMode.GEOMETRY_FALLBACK,
            capability = capability
        )
    }

    /**
     * Entry point method that computes person mask grid for BackgroundAnalyzer.
     */
    fun getPersonMaskGrid(
        gridRows: Int,
        gridCols: Int,
        faceBoundsNormalized: RectF?,
        rawSegmentationBuffer: ByteArray? = null
    ): PersonMaskResult {
        if (rawSegmentationBuffer != null && rawSegmentationBuffer.isNotEmpty()) {
            val floatBuf = FloatBuffer.allocate(rawSegmentationBuffer.size)
            for (b in rawSegmentationBuffer) {
                floatBuf.put((b.toInt() and 0xFF) / 255.0f)
            }
            floatBuf.rewind()
            return processSegmentationMask(
                rawBuffer = floatBuf,
                maskW = gridCols,
                maskH = gridRows,
                gridRows = gridRows,
                gridCols = gridCols,
                faceBoundsNormalized = faceBoundsNormalized
            )
        }
        return generateGeometryFallback(gridRows, gridCols, faceBoundsNormalized, if (isSegmenterAvailable) SegmentationCapability.SEGMENTATION_AVAILABLE else SegmentationCapability.SEGMENTATION_UNAVAILABLE)
    }

    fun reset() {
        lastMaskGrid = null
    }

    fun close() {
        if (isClosed) return
        isClosed = true
        try {
            segmenter?.close()
        } catch (e: Exception) { /* Ignore */ }
        segmenter = null
    }
}
