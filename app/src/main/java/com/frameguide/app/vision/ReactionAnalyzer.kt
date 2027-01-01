package com.frameguide.app.vision

import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceLandmark
import kotlin.math.abs

enum class ReactionState {
    PROFESSIONAL_NEUTRAL,
    PROFESSIONAL_SLIGHT_SMILE,
    PROFESSIONAL_NATURAL_SMILE,
    PROFESSIONAL_SMILE,
    NON_PROFESSIONAL_EXPRESSION,
    EXAGGERATED_EXPRESSION,
    UNNATURAL_EXPRESSION,
    EYES_CLOSED,
    UNKNOWN
}

data class ReactionResult(
    val reactionState: ReactionState,
    val confidence: Float,
    val guidanceText: String?,
    val isReactionGood: Boolean
)

class ReactionAnalyzer {

    fun analyze(face: Face): ReactionResult {
        val leftEye = face.leftEyeOpenProbability
        val rightEye = face.rightEyeOpenProbability
        val smile = face.smilingProbability

        if (leftEye == null || rightEye == null) {
            return ReactionResult(
                reactionState = ReactionState.UNKNOWN,
                confidence = 0f,
                guidanceText = null,
                isReactionGood = false
            )
        }

        if (leftEye < 0.35f || rightEye < 0.35f) {
            val conf = 1.0f - minOf(leftEye, rightEye)
            return ReactionResult(
                reactionState = ReactionState.EYES_CLOSED,
                confidence = conf,
                guidanceText = "Open your eyes.",
                isReactionGood = false
            )
        }

        // Landmark-based non-professional expression detection (wide open mouth, puckered lips / kiss face / duck face)
        val mL = face.getLandmark(FaceLandmark.MOUTH_LEFT)
        val mR = face.getLandmark(FaceLandmark.MOUTH_RIGHT)
        val mB = face.getLandmark(FaceLandmark.MOUTH_BOTTOM)

        if (mL != null && mR != null && mB != null) {
            val mWidth = abs(mR.position.x - mL.position.x)
            val mCenterY = (mL.position.y + mR.position.y) / 2f
            val mHeight = abs(mB.position.y - mCenterY)
            val fWidth = face.boundingBox.width().toFloat()

            val aspect = if (mWidth > 0f) (mHeight / mWidth) else 0f
            val relWidth = if (fWidth > 0f) (mWidth / fWidth) else 0.30f

            // Exaggerated mouth open / kiss face / duck face / abnormal mouth pose
            if (aspect > 0.45f || (relWidth < 0.20f && aspect > 0.38f)) {
                return ReactionResult(
                    reactionState = ReactionState.NON_PROFESSIONAL_EXPRESSION,
                    confidence = 0.90f,
                    guidanceText = "Use a natural facial expression.",
                    isReactionGood = false
                )
            }
        }

        // Natural smiles (small, moderate, or full) & Neutral
        return analyze(leftEye, rightEye, smile)
    }

    fun analyze(leftEye: Float?, rightEye: Float?, smile: Float?): ReactionResult {
        if (leftEye == null || rightEye == null) {
            return ReactionResult(
                reactionState = ReactionState.UNKNOWN,
                confidence = 0f,
                guidanceText = null,
                isReactionGood = false
            )
        }

        if (leftEye < 0.35f || rightEye < 0.35f) {
            val conf = 1.0f - minOf(leftEye, rightEye)
            return ReactionResult(
                reactionState = ReactionState.EYES_CLOSED,
                confidence = conf,
                guidanceText = "Open your eyes.",
                isReactionGood = false
            )
        }

        val isSmile = smile != null && smile > 0.15f
        val state = if (isSmile) ReactionState.PROFESSIONAL_NATURAL_SMILE else ReactionState.PROFESSIONAL_NEUTRAL

        return ReactionResult(
            reactionState = state,
            confidence = 0.95f,
            guidanceText = null,
            isReactionGood = true
        )
    }
}
