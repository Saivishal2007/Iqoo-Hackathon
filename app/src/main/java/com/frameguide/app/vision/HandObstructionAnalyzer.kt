package com.frameguide.app.vision

import android.graphics.RectF
import com.frameguide.app.domain.HandArmObservation
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceLandmark
import kotlin.math.abs

data class HandObstructionResult(
    val observation: HandArmObservation,
    val confidence: Float,
    val isObstructionPresent: Boolean,
    val reason: String,
    val faceOverlapPct: Float = 0f,
    val headOverlapPct: Float = 0f
)

/**
 * HandObstructionAnalyzer - Evaluates hand and arm spatial relationships with subject face/head.
 *
 * CRITICAL RULE: A person segmentation mask represents the entire person (face, head, body).
 * Person mask pixels alone near the face MUST NEVER be interpreted as a hand.
 *
 * Uses ML Kit Face landmarks + explicit ROI spatial geometry to distinguish:
 * - HAND_ON_HEAD (Hand interfering with top of head)
 * - HAND_COVERING_FACE (Hand covering core face region)
 * - ARM_CROSSING_FACE (Arm extending across face/chin)
 * - HARMLESS_VISIBLE_HAND (Hand visible at torso/side without face/head overlap)
 * - NO_HAND_ISSUE (No hand issue)
 * - UNKNOWN (Ambiguous / insufficient evidence)
 */
class HandObstructionAnalyzer {

    fun analyze(
        faceBounds: RectF?,
        personMaskResult: PersonMaskResult,
        headRoll: Float? = null,
        face: Face? = null
    ): HandObstructionResult {
        if (faceBounds == null) {
            return HandObstructionResult(
                observation = HandArmObservation.NO_HAND_ISSUE,
                confidence = 1.0f,
                isObstructionPresent = false,
                reason = "No subject face present.",
                faceOverlapPct = 0f,
                headOverlapPct = 0f
            )
        }

        // 1. Check ML Kit Face Landmark Visibility
        // When key face landmarks (eyes, nose, mouth) are clearly detected by ML Kit face detector,
        // the face is NOT covered by a hand or arm.
        val hasLeftEye = face?.getLandmark(FaceLandmark.LEFT_EYE) != null
        val hasRightEye = face?.getLandmark(FaceLandmark.RIGHT_EYE) != null
        val hasNose = face?.getLandmark(FaceLandmark.NOSE_BASE) != null
        val hasMouthLeft = face?.getLandmark(FaceLandmark.MOUTH_LEFT) != null
        val hasMouthRight = face?.getLandmark(FaceLandmark.MOUTH_RIGHT) != null

        val keyLandmarksDetectedCount = listOf(hasLeftEye, hasRightEye, hasNose, hasMouthLeft, hasMouthRight).count { it }
        val isFaceLandmarksFullyVisible = keyLandmarksDetectedCount >= 3

        val left = faceBounds.left
        val top = faceBounds.top
        val right = faceBounds.right
        val bottom = faceBounds.bottom

        val cx = (left + right) / 2f
        val cy = (top + bottom) / 2f
        val fw = abs(right - left)
        val fh = abs(bottom - top)

        val headTopY = (top - (fh * 0.40f)).coerceAtLeast(0f)
        val faceTopY = top
        val faceBottomY = bottom

        val grid = personMaskResult.dilatedMaskGrid
        val rows = 32
        val cols = 32

        // Explicit ROIs
        val faceColStart = ((cx - fw * 0.5f) * cols).toInt().coerceIn(0, cols - 1)
        val faceColEnd = ((cx + fw * 0.5f) * cols).toInt().coerceIn(0, cols - 1)

        val headRowStart = (headTopY * rows).toInt().coerceIn(0, rows - 1)
        val headRowEnd = (faceTopY * rows).toInt().coerceIn(0, rows - 1)

        val faceRowStart = (faceTopY * rows).toInt().coerceIn(0, rows - 1)
        val faceRowEnd = (faceBottomY * rows).toInt().coerceIn(0, rows - 1)

        var headRegionCoverage = 0
        var totalHeadRegionCells = 0
        var faceRegionCoverage = 0
        var totalFaceRegionCells = 0

        for (r in headRowStart..headRowEnd) {
            for (c in faceColStart..faceColEnd) {
                totalHeadRegionCells++
                if (grid[r][c]) headRegionCoverage++
            }
        }

        for (r in faceRowStart..faceRowEnd) {
            for (c in faceColStart..faceColEnd) {
                totalFaceRegionCells++
                if (grid[r][c]) faceRegionCoverage++
            }
        }

        val headOverlapRatio = if (totalHeadRegionCells > 0) headRegionCoverage.toFloat() / totalHeadRegionCells else 0f
        val faceOverlapRatio = if (totalFaceRegionCells > 0) faceRegionCoverage.toFloat() / totalFaceRegionCells else 0f

        // 2. Strict Obstruction Evaluation
        // ONLY trigger HAND_COVERING_FACE if face landmarks are severely missing AND personMask explicitly indicates hand flags
        val hasConfirmedHandOnHead = personMaskResult.hasHandOnHead
        val hasConfirmedHandCoveringFace = personMaskResult.hasHandCoveringFace && !isFaceLandmarksFullyVisible
        val hasConfirmedArmCrossingFace = personMaskResult.hasArmCrossingFace && !isFaceLandmarksFullyVisible

        return when {
            hasConfirmedHandCoveringFace -> HandObstructionResult(
                observation = HandArmObservation.HAND_COVERING_FACE,
                confidence = 0.90f,
                isObstructionPresent = true,
                reason = "Hand is covering part of your face.",
                faceOverlapPct = faceOverlapRatio * 100f,
                headOverlapPct = headOverlapRatio * 100f
            )
            hasConfirmedArmCrossingFace -> HandObstructionResult(
                observation = HandArmObservation.ARM_CROSSING_FACE,
                confidence = 0.88f,
                isObstructionPresent = true,
                reason = "Arm is crossing in front of your face.",
                faceOverlapPct = faceOverlapRatio * 100f,
                headOverlapPct = headOverlapRatio * 100f
            )
            hasConfirmedHandOnHead -> HandObstructionResult(
                observation = HandArmObservation.HAND_ON_HEAD,
                confidence = 0.85f,
                isObstructionPresent = true,
                reason = "Hand is resting on top of your head.",
                faceOverlapPct = faceOverlapRatio * 100f,
                headOverlapPct = headOverlapRatio * 100f
            )
            // Harmless hand at side/torso (no face/head obstruction)
            personMaskResult.personCoverage in 0.15f..0.35f -> HandObstructionResult(
                observation = HandArmObservation.HARMLESS_VISIBLE_HAND,
                confidence = 0.85f,
                isObstructionPresent = false,
                reason = "Hand or arm is visible near torso/side without face obstruction.",
                faceOverlapPct = faceOverlapRatio * 100f,
                headOverlapPct = headOverlapRatio * 100f
            )
            // Standard hands-down or normal face posture: NO OBSTRUCTION
            isFaceLandmarksFullyVisible || face != null -> HandObstructionResult(
                observation = HandArmObservation.NO_HAND_ISSUE,
                confidence = 0.95f,
                isObstructionPresent = false,
                reason = "No hand obstruction detected.",
                faceOverlapPct = faceOverlapRatio * 100f,
                headOverlapPct = headOverlapRatio * 100f
            )
            else -> HandObstructionResult(
                observation = HandArmObservation.NO_HAND_ISSUE,
                confidence = 0.90f,
                isObstructionPresent = false,
                reason = "No hand obstruction detected.",
                faceOverlapPct = faceOverlapRatio * 100f,
                headOverlapPct = headOverlapRatio * 100f
            )
        }
    }
}
