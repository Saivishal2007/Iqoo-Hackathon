package com.frameguide.app.vision

import com.google.mlkit.vision.face.Face
import kotlin.math.abs

enum class YawState {
    CENTER,
    TURN_FACE_LEFT,
    TURN_FACE_RIGHT,
    UNKNOWN
}

data class ExpressionResult(
    val leftEyeOpenProb: Float?,
    val rightEyeOpenProb: Float?,
    val areEyesOpen: Boolean?,
    val headYaw: Float,
    val headPitch: Float,
    val headRoll: Float,
    val rawMlKitYaw: Float,
    val canonicalYaw: Float,
    val userVisibleYaw: Float,
    val yawState: YawState,
    val yawConfidence: Float,
    val yawGuidanceDir: String,
    val isFacingCamera: Boolean,
    val isHeadUpright: Boolean,
    val smilingProb: Float?,
    val isSmileNatural: Boolean?
)

/**
 * Expression & Head Pose Analyzer
 *
 * YAW CALIBRATION TABLE (Front Camera Mirrored Selfie Preview):
 * ====================================================================================================
 * | Physical Face Turn | ML Kit rawYaw  | Mirrored Preview Appearance | Target Correction | GapType        | Directive Instruction            |
 * |--------------------|----------------|-----------------------------|-------------------|----------------|----------------------------------|
 * | Turn Face Right    | +12° to +45°   | Showing right cheek/side    | Turn Face Left    | HEAD_YAW_RIGHT | "Turn your face slightly left."  |
 * | Turn Face Left     | -12° to -45°   | Showing left cheek/side     | Turn Face Right   | HEAD_YAW_LEFT  | "Turn your face slightly right." |
 * | Frontal Face       | -12° to +12°   | Centered headshot           | Hold Still        | READY          | "Perfect framing"                |
 * ====================================================================================================
 */
class ExpressionAnalyzer {

    private var activeYawState: YawState = YawState.CENTER
    private var candidateYawState: YawState = YawState.CENTER
    private var candidateFrameCount = 0

    companion object {
        const val YAW_THRESHOLD_DEGREE = 12.0f
        private const val HYSTERESIS_FRAMES = 3

        /**
         * 1. Canonicalize raw ML Kit Euler Y angle into standard subject-centered rotation.
         * ML Kit: +ve = face turned right, -ve = face turned left.
         */
        fun canonicalizeYaw(rawMlKitYaw: Float): Float {
            return rawMlKitYaw
        }

        /**
         * 2. Convert canonical yaw to user-visible selfie preview coordinate.
         */
        fun toUserVisibleYaw(canonicalYaw: Float, isFrontCamera: Boolean = true): Float {
            return if (isFrontCamera) canonicalYaw else -canonicalYaw
        }

        /**
         * 3. Determine guidance YawState direction based on user-visible selfie preview orientation.
         */
        fun yawGuidanceDirection(userVisibleYaw: Float, threshold: Float = YAW_THRESHOLD_DEGREE): YawState {
            return when {
                userVisibleYaw > threshold -> YawState.TURN_FACE_LEFT   // Turned right on preview -> turn face left to center
                userVisibleYaw < -threshold -> YawState.TURN_FACE_RIGHT // Turned left on preview -> turn face right to center
                else -> YawState.CENTER
            }
        }
    }

    fun analyze(face: Face, isFrontCamera: Boolean = true): ExpressionResult {
        val leftEye = face.leftEyeOpenProbability
        val rightEye = face.rightEyeOpenProbability

        val eyesOpen = if (leftEye != null && rightEye != null) {
            leftEye >= 0.35f && rightEye >= 0.35f
        } else {
            null
        }

        // 1. Raw ML Kit Angles
        val rawYaw = face.headEulerAngleY   // ML Kit: +ve = face's right, -ve = face's left
        val rawPitch = face.headEulerAngleX // Up/Down tilt (-ve = down, +ve = up)
        val rawRoll = face.headEulerAngleZ  // Side tilt (-ve = left, +ve = right)

        // 2. Canonical & User-Visible Preview Coordinate Pipeline
        val canonicalYaw = canonicalizeYaw(rawYaw)
        val userVisibleYaw = toUserVisibleYaw(canonicalYaw, isFrontCamera)

        // 3. Raw Candidate Determination
        val rawCandidate = yawGuidanceDirection(userVisibleYaw, YAW_THRESHOLD_DEGREE)

        // 4. 3-Frame Temporal Hysteresis
        val smoothedYawState = applyYawHysteresis(rawCandidate)

        val yawGuidanceDir = when (smoothedYawState) {
            YawState.TURN_FACE_LEFT -> "TURN_FACE_LEFT"
            YawState.TURN_FACE_RIGHT -> "TURN_FACE_RIGHT"
            YawState.CENTER, YawState.UNKNOWN -> "NONE"
        }

        val yawConf = (abs(rawYaw) / YAW_THRESHOLD_DEGREE).coerceIn(0f, 1f)

        val facingCamera = (smoothedYawState == YawState.CENTER)
        val headUpright = abs(rawPitch) <= 12f && abs(rawRoll) <= 12f

        val smile = face.smilingProbability
        val naturalSmile = smile?.let { it <= 0.88f }

        return ExpressionResult(
            leftEyeOpenProb = leftEye,
            rightEyeOpenProb = rightEye,
            areEyesOpen = eyesOpen,
            headYaw = rawYaw,
            headPitch = rawPitch,
            headRoll = rawRoll,
            rawMlKitYaw = rawYaw,
            canonicalYaw = canonicalYaw,
            userVisibleYaw = userVisibleYaw,
            yawState = smoothedYawState,
            yawConfidence = yawConf,
            yawGuidanceDir = yawGuidanceDir,
            isFacingCamera = facingCamera,
            isHeadUpright = headUpright,
            smilingProb = smile,
            isSmileNatural = naturalSmile
        )
    }

    private fun applyYawHysteresis(raw: YawState): YawState {
        if (raw == candidateYawState) {
            candidateFrameCount++
            if (candidateFrameCount >= HYSTERESIS_FRAMES) {
                activeYawState = raw
            }
        } else {
            candidateStatus(raw)
        }
        return activeYawState
    }

    private fun candidateStatus(raw: YawState) {
        candidateYawState = raw
        candidateFrameCount = 1
    }

    fun reset() {
        activeYawState = YawState.CENTER
        candidateYawState = YawState.CENTER
        candidateFrameCount = 0
    }
}
