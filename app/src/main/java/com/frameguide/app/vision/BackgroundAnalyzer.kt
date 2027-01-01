package com.frameguide.app.vision

import android.graphics.RectF
import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.sqrt

enum class BackgroundStatus {
    CLEAN,
    ACCEPTABLE,
    BUSY,
    TOO_DARK,
    UNKNOWN
}

enum class EvidenceConfidence {
    HIGH,
    MEDIUM,
    LOW,
    CONFLICTING
}

enum class BackgroundClassification {
    PLAIN,
    SIMPLE,
    MIXED_COLOR,
    PATTERNED,
    STRUCTURED,
    BUSY,
    TOO_DARK,
    UNKNOWN
}

data class BackgroundEvidence(
    val segmentationAvailable: Boolean = false,
    val maskMode: MaskMode = MaskMode.GEOMETRY_FALLBACK,
    val maskQuality: MaskQuality = MaskQuality.VALID,
    val stabilityIoU: Float = 1.0f,
    val inferenceDurationMs: Long = 0L,
    val personMaskCoverage: Float = 0f,
    val validBackgroundPixels: Int = 0,

    val dominantColorCount: Int = 1,
    val colorRegionTransitionScore: Float = 0f,
    val localColorVariance: Float = 0f,
    val luminanceVariance: Float = 0f,
    val edgeDensity: Float = 0f,
    val structuralBoundaryScore: Float = 0f,
    val textureComplexity: Float = 0f,
    val patternEvidence: Float = 0f,

    val headAdjacentDistraction: Float = 0f,
    val shoulderAdjacentDistraction: Float = 0f,
    val leftDistraction: Float = 0f,
    val rightDistraction: Float = 0f,
    val upperDistraction: Float = 0f,
    val nearbyDistractionScore: Float = 0f,
    val secondPersonEvidence: Float = 0f,

    val confidence: EvidenceConfidence = EvidenceConfidence.LOW,
    val reason: String = "INSUFFICIENT_BACKGROUND",
    val classification: BackgroundClassification = BackgroundClassification.UNKNOWN
)

data class BackgroundResult(
    val status: BackgroundStatus,
    val classification: BackgroundClassification = BackgroundClassification.UNKNOWN,
    val diagnosticReason: String = "INSUFFICIENT_BACKGROUND",
    val cleanScore: Float = 0.5f,
    val confidence: Float = 0.5f,
    val brightness: Float = 0.5f,
    val edgeDensity: Float = 0f,
    val meaningfulEdgeDensity: Float = 0f,
    val colorVariance: Float = 0f,
    val regionalConsistency: Float = 0.5f,
    val personMaskCoverage: Float = 0f,
    val validBgPixelsPct: Float = 100f,
    val isBackgroundClean: Boolean? = null,
    val localBgUniformity: Float = 1.0f,
    val localEdgeDensity: Float = 0f,
    val textureComplexity: Float = 0f,
    val nearbyDistractionScore: Float = 0f,
    val hasSecondaryPerson: Boolean = false,
    val headAdjacentDistraction: Float = 0f,
    val shoulderAdjacentDistraction: Float = 0f,
    val leftDistraction: Float = 0f,
    val rightDistraction: Float = 0f,
    val upperDistraction: Float = 0f,
    val dominantColorCount: Int = 1,
    val colorRegionTransitionScore: Float = 0f,
    val structuralBoundaryScore: Float = 0f,
    val temporalState: String = "UNKNOWN",
    val finalBackgroundReason: String = "INSUFFICIENT_BACKGROUND",
    val evidence: BackgroundEvidence = BackgroundEvidence(),
    val sceneRelationshipResult: com.frameguide.app.domain.SceneRelationshipResult = com.frameguide.app.domain.SceneRelationshipResult()
)

class BackgroundAnalyzer {

    private val personMaskProvider = PersonMaskProvider()
    private val sceneRelationshipEngine = SceneRelationshipEngine()

    private var activeStatus: BackgroundStatus = BackgroundStatus.UNKNOWN
    private var candidateStatus: BackgroundStatus = BackgroundStatus.UNKNOWN
    private var candidateFrameCount = 0

    companion object {
        private const val HYSTERESIS_FRAMES = 3
        private const val GRID_ROWS = 32
        private const val GRID_COLS = 32

        // Spatial Ring Zone Weights (Subject-Relative Proximity Priority)
        const val WEIGHT_HEAD_ADJACENT = 0.45f
        const val WEIGHT_SHOULDER_ADJACENT = 0.30f
        const val WEIGHT_LEFT = 0.075f
        const val WEIGHT_RIGHT = 0.075f
        const val WEIGHT_UPPER = 0.10f
    }

    fun analyze(
        imageProxy: ImageProxy,
        faceBounds: RectF?,
        hasSecondaryPerson: Boolean = false,
        rawSegmentationBuffer: ByteArray? = null,
        personMaskResult: PersonMaskResult? = null,
        rotationDegrees: Int = imageProxy.imageInfo.rotationDegrees
    ): BackgroundResult {
        val planes = imageProxy.planes
        val yPlane = planes.getOrNull(0) ?: return defaultUnknown(hasSecondaryPerson = hasSecondaryPerson)
        val uPlane = planes.getOrNull(1)
        val vPlane = planes.getOrNull(2)

        val width = imageProxy.width
        val height = imageProxy.height
        val yBuffer: ByteBuffer = yPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride

        if (width < 32 || height < 32) return defaultUnknown(hasSecondaryPerson = hasSecondaryPerson)

        val hasValidFace = faceBounds != null &&
            abs(faceBounds.right - faceBounds.left) > 0.0001f &&
            abs(faceBounds.bottom - faceBounds.top) > 0.0001f

        val uprightFace = if (hasValidFace) {
            val r = RectF()
            r.left = faceBounds!!.left.coerceIn(0f, 1f)
            r.top = faceBounds.top.coerceIn(0f, 1f)
            r.right = faceBounds.right.coerceIn(0f, 1f)
            r.bottom = faceBounds.bottom.coerceIn(0f, 1f)
            r
        } else {
            null
        }

        // 1. Obtain Person Mask Grid (In Upright Space)
        val maskResult = personMaskResult ?: personMaskProvider.getPersonMaskGrid(
            gridRows = GRID_ROWS,
            gridCols = GRID_COLS,
            faceBoundsNormalized = uprightFace,
            rawSegmentationBuffer = rawSegmentationBuffer
        )
        val isSubjectGrid = maskResult.dilatedMaskGrid

        val cx = uprightFace?.let { (it.left + it.right) / 2f } ?: 0.5f
        val cy = uprightFace?.let { (it.top + it.bottom) / 2f } ?: 0.4f
        val fw = uprightFace?.let { abs(it.right - it.left) } ?: 0.30f
        val fh = uprightFace?.let { abs(it.bottom - it.top) } ?: 0.30f

        val faceTop = cy - fh * 0.50f
        val headTopExclusion = (faceTop - fh * 0.45f).coerceIn(0f, 1f)
        val headBottomExclusion = cy + fh * 0.45f

        val blockLuma = Array(GRID_ROWS) { FloatArray(GRID_COLS) }
        val blockU = Array(GRID_ROWS) { FloatArray(GRID_COLS) }
        val blockV = Array(GRID_ROWS) { FloatArray(GRID_COLS) }
        val blockIsBackground = Array(GRID_ROWS) { BooleanArray(GRID_COLS) }
        val blockZone = Array(GRID_ROWS) { IntArray(GRID_COLS) } // 1: Upper, 2: Head-Adj, 3: Shoulder-Adj, 4: Left, 5: Right

        var totalBlocks = 0
        var bgBlocks = 0
        var headBgBlocks = 0
        var shoulderBgBlocks = 0
        var leftBgBlocks = 0
        var rightBgBlocks = 0
        var upperBgBlocks = 0

        var totalBgLuma = 0.0
        var totalBgU = 0.0
        var totalBgV = 0.0

        val hasChroma = uPlane != null && vPlane != null

        for (r in 0 until GRID_ROWS) {
            val normY = (r + 0.5f) / GRID_ROWS.toFloat()

            for (c in 0 until GRID_COLS) {
                totalBlocks++
                val normX = (c + 0.5f) / GRID_COLS.toFloat()
                val isSubjectBlock = isSubjectGrid[r][c]

                blockIsBackground[r][c] = !isSubjectBlock

                if (!isSubjectBlock) {
                    bgBlocks++

                    var blockLumaSum = 0L
                    var blockUSum = 0L
                    var blockVSum = 0L
                    var samples = 0

                    val uprightBlockRect = RectF()
                    uprightBlockRect.left = c / GRID_COLS.toFloat()
                    uprightBlockRect.top = r / GRID_ROWS.toFloat()
                    uprightBlockRect.right = (c + 1) / GRID_COLS.toFloat()
                    uprightBlockRect.bottom = (r + 1) / GRID_ROWS.toFloat()

                    val bufRect = ImageCoordinates.uprightToBufferRect(uprightBlockRect, rotationDegrees)
                    val startX = (bufRect.left * width).toInt().coerceIn(0, width - 1)
                    val endX = (bufRect.right * width).toInt().coerceIn(startX + 1, width)
                    val startY = (bufRect.top * height).toInt().coerceIn(0, height - 1)
                    val endY = (bufRect.bottom * height).toInt().coerceIn(startY + 1, height)

                    for (by in startY until endY step 2) {
                        for (bx in startX until endX step 2) {
                            val yIdx = by * yRowStride + bx * yPixelStride
                            if (yIdx in 0 until yBuffer.limit()) {
                                blockLumaSum += (yBuffer.get(yIdx).toInt() and 0xFF)
                                samples++
                            }

                            if (hasChroma) {
                                val uBuffer = uPlane!!.buffer
                                val vBuffer = vPlane!!.buffer
                                val uvY = by / 2
                                val uvX = bx / 2
                                val uIdx = uvY * uPlane.rowStride + uvX * uPlane.pixelStride
                                val vIdx = uvY * vPlane.rowStride + uvX * vPlane.pixelStride
                                if (uIdx in 0 until uBuffer.limit()) blockUSum += (uBuffer.get(uIdx).toInt() and 0xFF)
                                if (vIdx in 0 until vBuffer.limit()) blockVSum += (vBuffer.get(vIdx).toInt() and 0xFF)
                            }
                        }
                    }

                    val avgLuma = if (samples > 0) (blockLumaSum.toFloat() / samples.toFloat()) else 128f
                    val avgU = if (samples > 0 && hasChroma) (blockUSum.toFloat() / samples.toFloat()) else 128f
                    val avgV = if (samples > 0 && hasChroma) (blockVSum.toFloat() / samples.toFloat()) else 128f

                    blockLuma[r][c] = avgLuma
                    blockU[r][c] = avgU
                    blockV[r][c] = avgV

                    totalBgLuma += avgLuma
                    totalBgU += avgU
                    totalBgV += avgV

                    // Assign 5 Subject-Relative Spatial Ring Zones
                    val isHeadAdj = normY < headBottomExclusion && abs(normX - cx) <= fw * 2.30f
                    val isShoulderAdj = normY >= headBottomExclusion && normY <= cy + fh * 1.65f && abs(normX - cx) <= fw * 3.00f
                    val isUpper = normY < headTopExclusion

                    if (isHeadAdj) {
                        blockZone[r][c] = 2
                        headBgBlocks++
                    } else if (isShoulderAdj) {
                        blockZone[r][c] = 3
                        shoulderBgBlocks++
                    } else if (isUpper) {
                        blockZone[r][c] = 1
                        upperBgBlocks++
                    } else if (normX < cx) {
                        blockZone[r][c] = 4
                        leftBgBlocks++
                    } else {
                        blockZone[r][c] = 5
                        rightBgBlocks++
                    }
                }
            }
        }

        if (bgBlocks < 15) {
            return defaultUnknown(
                coverage = maskResult.personCoverage,
                validBg = (bgBlocks.toFloat() / totalBlocks.toFloat()) * 100f,
                hasSecondaryPerson = hasSecondaryPerson,
                maskResult = maskResult,
                reasonStr = "INSUFFICIENT_BACKGROUND"
            )
        }

        val avgBgBrightness = ((totalBgLuma / bgBlocks) / 255.0).toFloat().coerceIn(0f, 1f)
        val meanLuma = (totalBgLuma / bgBlocks).toFloat()
        val meanU = (totalBgU / bgBlocks).toFloat()
        val meanV = (totalBgV / bgBlocks).toFloat()

        // 2. Structural Edges & Color Region Transitions Analysis
        var headStructuralEdges = 0
        var shoulderStructuralEdges = 0
        var leftStructuralEdges = 0
        var rightStructuralEdges = 0
        var upperStructuralEdges = 0
        var totalStructuralEdges = 0

        var headColorTransitions = 0
        var shoulderColorTransitions = 0
        var leftColorTransitions = 0
        var rightColorTransitions = 0
        var upperColorTransitions = 0
        var totalColorTransitions = 0
        var totalChecks = 0

        for (r in 0 until GRID_ROWS) {
            for (c in 0 until GRID_COLS) {
                if (blockIsBackground[r][c]) {
                    val luma = blockLuma[r][c]
                    val uVal = blockU[r][c]
                    val vVal = blockV[r][c]

                    val neighbors = listOf(r to (c + 1), (r + 1) to c)
                    for ((nr, nc) in neighbors) {
                        if (nr < GRID_ROWS && nc < GRID_COLS && blockIsBackground[nr][nc]) {
                            totalChecks++
                            val dLuma = abs(luma - blockLuma[nr][nc])
                            val dU = abs(uVal - blockU[nr][nc])
                            val dV = abs(vVal - blockV[nr][nc])

                            if (dLuma > 54f) {
                                totalStructuralEdges++
                                val z1 = blockZone[r][c]
                                val z2 = blockZone[nr][nc]
                                if (z1 == 2 || z2 == 2) headStructuralEdges++
                                if (z1 == 3 || z2 == 3) shoulderStructuralEdges++
                                if (z1 == 1 || z2 == 1) upperStructuralEdges++
                                if (z1 == 4 || z2 == 4) leftStructuralEdges++
                                if (z1 == 5 || z2 == 5) rightStructuralEdges++
                            }

                            val colorDiff = sqrt(dLuma * dLuma + dU * dU * 2f + dV * dV * 2f)
                            if (colorDiff > 64f) {
                                totalColorTransitions++
                                val z1 = blockZone[r][c]
                                val z2 = blockZone[nr][nc]
                                if (z1 == 2 || z2 == 2) headColorTransitions++
                                if (z1 == 3 || z2 == 3) shoulderColorTransitions++
                                if (z1 == 1 || z2 == 1) upperColorTransitions++
                                if (z1 == 4 || z2 == 4) leftColorTransitions++
                                if (z1 == 5 || z2 == 5) rightColorTransitions++
                            }
                        }
                    }
                }
            }
        }

        val structuralBoundaryScore = if (totalChecks > 0) (totalStructuralEdges.toFloat() / totalChecks.toFloat()).coerceIn(0f, 1f) else 0f
        val colorRegionTransitionScore = if (totalChecks > 0) (totalColorTransitions.toFloat() / totalChecks.toFloat()).coerceIn(0f, 1f) else 0f
        val edgeDensity = structuralBoundaryScore

        val headEdgeDensity = if (headBgBlocks > 0) (headStructuralEdges.toFloat() / headBgBlocks.toFloat()).coerceIn(0f, 1f) else 0f
        val shoulderEdgeDensity = if (shoulderBgBlocks > 0) (shoulderStructuralEdges.toFloat() / shoulderBgBlocks.toFloat()).coerceIn(0f, 1f) else 0f
        val leftEdgeDensity = if (leftBgBlocks > 0) (leftStructuralEdges.toFloat() / leftBgBlocks.toFloat()).coerceIn(0f, 1f) else 0f
        val rightEdgeDensity = if (rightBgBlocks > 0) (rightStructuralEdges.toFloat() / rightBgBlocks.toFloat()).coerceIn(0f, 1f) else 0f
        val upperEdgeDensity = if (upperBgBlocks > 0) (upperStructuralEdges.toFloat() / upperBgBlocks.toFloat()).coerceIn(0f, 1f) else 0f

        // 3. Local Color & Luminance Variance Calculation
        var lumaVarSum = 0.0
        var colorVarSum = 0.0
        val colorClusters = mutableListOf<FloatArray>()

        for (r in 0 until GRID_ROWS) {
            for (c in 0 until GRID_COLS) {
                if (blockIsBackground[r][c]) {
                    val dY = blockLuma[r][c] - meanLuma
                    val dU = blockU[r][c] - meanU
                    val dV = blockV[r][c] - meanV

                    lumaVarSum += dY * dY
                    colorVarSum += (dY * dY + dU * dU + dV * dV)

                    val feat = floatArrayOf(blockLuma[r][c], blockU[r][c], blockV[r][c])
                    if (colorClusters.none { existing ->
                        val dist = sqrt((existing[0] - feat[0]) * (existing[0] - feat[0]) +
                                         (existing[1] - feat[1]) * (existing[1] - feat[1]) +
                                         (existing[2] - feat[2]) * (existing[2] - feat[2]))
                        dist < 40f
                    }) {
                        if (colorClusters.size < 8) colorClusters.add(feat)
                    }
                }
            }
        }

        val dominantColorCount = colorClusters.size.coerceAtLeast(1)
        val luminanceVariance = (sqrt(lumaVarSum / bgBlocks) / 255.0f).toFloat().coerceIn(0f, 1f)
        val colorVarNorm = (sqrt(colorVarSum / bgBlocks) / 255.0f).toFloat().coerceIn(0f, 1f)
        val textureComplexity = luminanceVariance
        val localBgUniformity = (1.0f - (colorVarNorm * 2.0f)).coerceIn(0f, 1f)

        // 4. Subject-Relative Spatial Zone Distraction Calculations
        val headDistraction = (0.65f * headEdgeDensity + 0.35f * (if (headBgBlocks > 0) headColorTransitions.toFloat() / headBgBlocks.toFloat() else 0f)).coerceIn(0f, 1f)
        val shoulderDistraction = (0.65f * shoulderEdgeDensity + 0.35f * (if (shoulderBgBlocks > 0) shoulderColorTransitions.toFloat() / shoulderBgBlocks.toFloat() else 0f)).coerceIn(0f, 1f)
        val leftDistraction = (0.60f * leftEdgeDensity + 0.40f * (if (leftBgBlocks > 0) leftColorTransitions.toFloat() / leftBgBlocks.toFloat() else 0f)).coerceIn(0f, 1f)
        val rightDistraction = (0.60f * rightEdgeDensity + 0.40f * (if (rightBgBlocks > 0) rightColorTransitions.toFloat() / rightBgBlocks.toFloat() else 0f)).coerceIn(0f, 1f)
        val upperDistraction = (0.60f * upperEdgeDensity + 0.40f * (if (upperBgBlocks > 0) upperColorTransitions.toFloat() / upperBgBlocks.toFloat() else 0f)).coerceIn(0f, 1f)

        val nearbyDistractionScore = (
            WEIGHT_HEAD_ADJACENT * headDistraction +
            WEIGHT_SHOULDER_ADJACENT * shoulderDistraction +
            WEIGHT_LEFT * leftDistraction +
            WEIGHT_RIGHT * rightDistraction +
            WEIGHT_UPPER * upperDistraction
        ).coerceIn(0f, 1f)

        val cleanScore = (
            0.45f * (1.0f - nearbyDistractionScore) +
            0.35f * localBgUniformity +
            0.20f * (1.0f - structuralBoundaryScore)
        ).coerceIn(0f, 1f)

        val secondPersonEv = if (hasSecondaryPerson) 1.0f else 0.0f

        // 5. Evidence Confidence
        val hasZoneConflict = (headDistraction < 0.10f && shoulderDistraction > 0.50f)

        val confidenceEnum = when {
            hasSecondaryPerson -> EvidenceConfidence.HIGH
            hasZoneConflict -> EvidenceConfidence.CONFLICTING
            maskResult.maskMode == MaskMode.SEGMENTATION && maskResult.maskQuality == MaskQuality.VALID && maskResult.stabilityIoU >= 0.60f && bgBlocks >= 30 -> EvidenceConfidence.HIGH
            maskResult.maskMode == MaskMode.SEGMENTATION && maskResult.maskQuality == MaskQuality.VALID -> EvidenceConfidence.MEDIUM
            bgBlocks >= 25 && cleanScore >= 0.40f -> EvidenceConfidence.MEDIUM
            else -> EvidenceConfidence.LOW
        }

        // 6. Classification & Status Mapping (Subject-relative location priority)
        val isPreferredLightColor = avgBgBrightness >= 0.48f || meanLuma >= 120f
        val isDarkColor = avgBgBrightness < 0.42f || meanLuma < 105f

        val (classification, diagnosticReason, rawCandidateStatus) = when {
            hasSecondaryPerson -> Triple(
                BackgroundClassification.BUSY,
                "BUSY: second person detected",
                BackgroundStatus.BUSY
            )
            // Dark / low-luminance background evaluation
            isDarkColor && headDistraction < 0.35f && shoulderDistraction < 0.35f -> Triple(
                BackgroundClassification.TOO_DARK,
                "TOO_DARK: dark background detected (brightness = %.2f)".format(avgBgBrightness),
                BackgroundStatus.TOO_DARK
            )
            // Head-adjacent distraction (highest priority)
            headDistraction >= 0.32f -> Triple(
                BackgroundClassification.STRUCTURED,
                "BUSY: head-adjacent object distraction score = %.2f".format(headDistraction),
                BackgroundStatus.BUSY
            )
            // Shoulder-adjacent distraction (high priority)
            shoulderDistraction >= 0.35f -> Triple(
                BackgroundClassification.STRUCTURED,
                "BUSY: shoulder-adjacent object distraction score = %.2f".format(shoulderDistraction),
                BackgroundStatus.BUSY
            )
            // Overall nearby distraction score
            nearbyDistractionScore >= 0.38f -> Triple(
                BackgroundClassification.BUSY,
                "BUSY: nearby distraction score = %.2f".format(nearbyDistractionScore),
                BackgroundStatus.BUSY
            )
            // High-contrast color transitions near subject
            colorRegionTransitionScore >= 0.40f && (headDistraction >= 0.28f || shoulderDistraction >= 0.30f) -> Triple(
                BackgroundClassification.MIXED_COLOR,
                "BUSY: mixed color transitions near subject = %.2f".format(colorRegionTransitionScore),
                BackgroundStatus.BUSY
            )
            // Preferred light professional background (white, beige, cream, ash, light grey, light blue)
            isPreferredLightColor && headDistraction < 0.28f && shoulderDistraction < 0.30f && nearbyDistractionScore < 0.32f -> Triple(
                BackgroundClassification.PLAIN,
                "CLEAN: light professional neutral background",
                BackgroundStatus.CLEAN
            )
            // Plain light/white wall
            headDistraction < 0.25f && shoulderDistraction < 0.28f && nearbyDistractionScore < 0.28f -> Triple(
                BackgroundClassification.PLAIN,
                "CLEAN: simple calm background",
                BackgroundStatus.CLEAN
            )
            // Acceptable mild texture / structure (non-blocking)
            cleanScore >= 0.40f && headDistraction < 0.32f && shoulderDistraction < 0.35f -> Triple(
                BackgroundClassification.SIMPLE,
                "ACCEPTABLE: mild structure (score = %.2f)".format(cleanScore),
                BackgroundStatus.ACCEPTABLE
            )
            confidenceEnum == EvidenceConfidence.CONFLICTING -> Triple(
                BackgroundClassification.UNKNOWN,
                "UNKNOWN: conflicting zone evidence",
                BackgroundStatus.UNKNOWN
            )
            else -> Triple(
                BackgroundClassification.UNKNOWN,
                "UNKNOWN: insufficient background evidence",
                BackgroundStatus.UNKNOWN
            )
        }

        val effectiveRawStatus = if (confidenceEnum == EvidenceConfidence.LOW || confidenceEnum == EvidenceConfidence.CONFLICTING) {
            BackgroundStatus.UNKNOWN
        } else {
            rawCandidateStatus
        }

        val smoothedStatus = applyTemporalHysteresis(effectiveRawStatus)

        val isCleanBool: Boolean? = when (smoothedStatus) {
            BackgroundStatus.CLEAN, BackgroundStatus.ACCEPTABLE -> true
            BackgroundStatus.BUSY, BackgroundStatus.TOO_DARK -> false
            BackgroundStatus.UNKNOWN -> null
        }

        val numericConfidence = when (confidenceEnum) {
            EvidenceConfidence.HIGH -> 0.92f
            EvidenceConfidence.MEDIUM -> 0.72f
            EvidenceConfidence.LOW -> 0.40f
            EvidenceConfidence.CONFLICTING -> 0.30f
        }

        val evidence = BackgroundEvidence(
            segmentationAvailable = maskResult.maskMode == MaskMode.SEGMENTATION,
            maskMode = maskResult.maskMode,
            maskQuality = maskResult.maskQuality,
            stabilityIoU = maskResult.stabilityIoU,
            inferenceDurationMs = maskResult.inferenceDurationMs,
            personMaskCoverage = maskResult.personCoverage,
            validBackgroundPixels = bgBlocks,
            dominantColorCount = dominantColorCount,
            colorRegionTransitionScore = colorRegionTransitionScore,
            localColorVariance = colorVarNorm,
            luminanceVariance = luminanceVariance,
            edgeDensity = edgeDensity,
            structuralBoundaryScore = structuralBoundaryScore,
            textureComplexity = textureComplexity,
            patternEvidence = 0f,
            headAdjacentDistraction = headDistraction,
            shoulderAdjacentDistraction = shoulderDistraction,
            leftDistraction = leftDistraction,
            rightDistraction = rightDistraction,
            upperDistraction = upperDistraction,
            nearbyDistractionScore = nearbyDistractionScore,
            secondPersonEvidence = secondPersonEv,
            confidence = confidenceEnum,
            reason = diagnosticReason,
            classification = classification
        )

        val stateForRel = com.frameguide.app.domain.SceneState(
            faceDetected = hasValidFace,
            hasSecondaryPerson = hasSecondaryPerson,
            bgConfidence = numericConfidence,
            headAdjacentDistraction = headDistraction,
            shoulderAdjacentDistraction = shoulderDistraction,
            leftDistraction = leftDistraction,
            rightDistraction = rightDistraction,
            upperDistraction = upperDistraction,
            bgEvidence = evidence
        )
        val relResult = sceneRelationshipEngine.evaluate(stateForRel)
        val finalStatus = when (relResult.status) {
            com.frameguide.app.domain.SceneRelationshipStatus.SECOND_PERSON -> BackgroundStatus.BUSY
            com.frameguide.app.domain.SceneRelationshipStatus.DISTRACTED -> BackgroundStatus.BUSY
            com.frameguide.app.domain.SceneRelationshipStatus.ACCEPTABLE -> BackgroundStatus.ACCEPTABLE
            com.frameguide.app.domain.SceneRelationshipStatus.CLEAN -> BackgroundStatus.CLEAN
            com.frameguide.app.domain.SceneRelationshipStatus.UNKNOWN -> smoothedStatus
        }

        val finalCleanBool = when (finalStatus) {
            BackgroundStatus.CLEAN, BackgroundStatus.ACCEPTABLE -> true
            BackgroundStatus.BUSY -> false
            else -> isCleanBool
        }

        return BackgroundResult(
            status = finalStatus,
            classification = classification,
            diagnosticReason = diagnosticReason,
            cleanScore = cleanScore,
            confidence = numericConfidence,
            brightness = avgBgBrightness,
            edgeDensity = edgeDensity,
            meaningfulEdgeDensity = structuralBoundaryScore,
            colorVariance = colorVarNorm,
            regionalConsistency = localBgUniformity,
            personMaskCoverage = maskResult.personCoverage,
            validBgPixelsPct = (bgBlocks.toFloat() / totalBlocks.toFloat()) * 100f,
            isBackgroundClean = finalCleanBool,
            localBgUniformity = localBgUniformity,
            localEdgeDensity = headEdgeDensity,
            textureComplexity = textureComplexity,
            nearbyDistractionScore = nearbyDistractionScore,
            hasSecondaryPerson = hasSecondaryPerson,
            headAdjacentDistraction = headDistraction,
            shoulderAdjacentDistraction = shoulderDistraction,
            leftDistraction = leftDistraction,
            rightDistraction = rightDistraction,
            upperDistraction = upperDistraction,
            dominantColorCount = dominantColorCount,
            colorRegionTransitionScore = colorRegionTransitionScore,
            structuralBoundaryScore = structuralBoundaryScore,
            temporalState = smoothedStatus.name,
            finalBackgroundReason = diagnosticReason,
            evidence = evidence,
            sceneRelationshipResult = relResult
        )
    }

    private fun applyTemporalHysteresis(raw: BackgroundStatus): BackgroundStatus {
        if (activeStatus == BackgroundStatus.UNKNOWN) {
            activeStatus = raw
            candidateStatus = raw
            candidateFrameCount = 1
            return activeStatus
        }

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

    fun defaultUnknown(
        coverage: Float = 0f,
        validBg: Float = 100f,
        hasSecondaryPerson: Boolean = false,
        maskResult: PersonMaskResult? = null,
        reasonStr: String = "INSUFFICIENT_BACKGROUND"
    ): BackgroundResult {
        val ev = BackgroundEvidence(
            segmentationAvailable = maskResult?.maskMode == MaskMode.SEGMENTATION,
            maskMode = maskResult?.maskMode ?: MaskMode.GEOMETRY_FALLBACK,
            maskQuality = maskResult?.maskQuality ?: MaskQuality.VALID,
            stabilityIoU = maskResult?.stabilityIoU ?: 1.0f,
            inferenceDurationMs = maskResult?.inferenceDurationMs ?: 0L,
            personMaskCoverage = coverage,
            validBackgroundPixels = 0,
            confidence = EvidenceConfidence.LOW,
            reason = reasonStr,
            classification = BackgroundClassification.UNKNOWN
        )

        return BackgroundResult(
            status = BackgroundStatus.UNKNOWN,
            classification = BackgroundClassification.UNKNOWN,
            diagnosticReason = reasonStr,
            cleanScore = 0.5f,
            confidence = 0.0f,
            brightness = 0.5f,
            edgeDensity = 0f,
            meaningfulEdgeDensity = 0f,
            colorVariance = 0f,
            regionalConsistency = 0.5f,
            personMaskCoverage = coverage,
            validBgPixelsPct = validBg,
            isBackgroundClean = null,
            localBgUniformity = 1.0f,
            localEdgeDensity = 0f,
            textureComplexity = 0f,
            nearbyDistractionScore = 0f,
            hasSecondaryPerson = hasSecondaryPerson,
            headAdjacentDistraction = 0f,
            shoulderAdjacentDistraction = 0f,
            leftDistraction = 0f,
            rightDistraction = 0f,
            upperDistraction = 0f,
            dominantColorCount = 1,
            colorRegionTransitionScore = 0f,
            structuralBoundaryScore = 0f,
            temporalState = "UNKNOWN",
            finalBackgroundReason = reasonStr,
            evidence = ev
        )
    }

    fun reset() {
        activeStatus = BackgroundStatus.UNKNOWN
        candidateStatus = BackgroundStatus.UNKNOWN
        candidateFrameCount = 0
    }
}
