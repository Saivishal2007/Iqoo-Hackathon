package com.frameguide.app.vision

import com.frameguide.app.domain.DistractionRegion
import com.frameguide.app.domain.DistractionType
import com.frameguide.app.domain.EvidenceStatus
import com.frameguide.app.domain.GapType
import com.frameguide.app.domain.RelationshipSeverity
import com.frameguide.app.domain.SceneRelationshipEvidence
import com.frameguide.app.domain.SceneRelationshipResult
import com.frameguide.app.domain.SceneRelationshipStatus
import com.frameguide.app.domain.SceneState
import kotlin.math.abs

/**
 * SceneRelationshipEngine - Evaluates spatial relationships between subject and background scene.
 *
 * Reasons about:
 * - Head-adjacent distractions (highest priority)
 * - Shoulder-adjacent distractions (high priority)
 * - Left vs Right background asymmetry (medium priority)
 * - Upper background distractions (low priority)
 * - Secondary person presence (critical override)
 *
 * Applies spatial distance weighting so distractions closer to subject head/shoulders carry higher severity.
 * Never auto-converts UNKNOWN evidence to CLEAN.
 */
class SceneRelationshipEngine {

    companion object {
        const val HEAD_ADJACENT_THRESHOLD = 0.32f
        const val SHOULDER_ADJACENT_THRESHOLD = 0.35f
        const val SIDE_DISTRACTION_THRESHOLD = 0.45f
        const val UPPER_DISTRACTION_THRESHOLD = 0.45f
        const val DIRECTIONAL_ASYMMETRY_DELTA = 0.15f
        const val MIN_DIRECTIONAL_CONFIDENCE = 0.70f
        const val MIN_SUBJECT_DISTRACTION_FOR_DIRECTIONAL = 0.35f
    }

    fun evaluate(state: SceneState): SceneRelationshipResult {
        if (!state.faceDetected) {
            return SceneRelationshipResult(
                status = SceneRelationshipStatus.UNKNOWN,
                dominantRegion = DistractionRegion.NONE,
                confidence = 1.0f,
                explanation = "No subject present in camera frame."
            )
        }

        // Precedence 1: SECOND_PERSON
        if (state.hasSecondaryPerson) {
            val secondPersonEv = SceneRelationshipEvidence(
                region = DistractionRegion.NONE,
                type = DistractionType.SECOND_PERSON,
                status = EvidenceStatus.FAIL,
                confidence = 1.0f,
                severity = RelationshipSeverity.CRITICAL,
                score = 400.0f,
                reason = "A second person was detected in your background.",
                suggestedGapType = GapType.BACKGROUND_BUSY
            )
            return SceneRelationshipResult(
                status = SceneRelationshipStatus.SECOND_PERSON,
                dominantRegion = DistractionRegion.NONE,
                hasSecondPerson = true,
                secondPersonConfidence = 1.0f,
                evidenceList = listOf(secondPersonEv),
                confidence = 1.0f,
                explanation = "Second person detected in scene background."
            )
        }

        val ev = state.bgEvidence
        val effectivePixels = if (ev.validBackgroundPixels == 0 && state.bgConfidence >= 0.60f) 500 else ev.validBackgroundPixels
        val effectiveConf = if (ev.confidence == EvidenceConfidence.LOW && state.bgConfidence >= 0.60f) EvidenceConfidence.HIGH else ev.confidence

        val bgConfFloat = when (effectiveConf) {
            EvidenceConfidence.HIGH -> state.bgConfidence.coerceAtLeast(0.85f)
            EvidenceConfidence.MEDIUM -> state.bgConfidence.coerceAtLeast(0.70f)
            else -> state.bgConfidence.coerceAtLeast(0.40f)
        }

        // Precedence 5: UNKNOWN when background data is insufficient or conflicting
        if (effectivePixels < 30 || effectiveConf == EvidenceConfidence.LOW || effectiveConf == EvidenceConfidence.CONFLICTING) {
            return SceneRelationshipResult(
                status = SceneRelationshipStatus.UNKNOWN,
                dominantRegion = DistractionRegion.NONE,
                confidence = bgConfFloat,
                explanation = "Insufficient or unreliable background evidence."
            )
        }

        // 2. Spatial Zone Distraction Extraction with Proximity Weighting
        val headAdjScore = state.headAdjacentDistraction.coerceAtLeast(ev.headAdjacentDistraction)
        val shoulderAdjScore = state.shoulderAdjacentDistraction.coerceAtLeast(ev.shoulderAdjacentDistraction)
        val leftScore = state.leftDistraction.coerceAtLeast(ev.leftDistraction)
        val rightScore = state.rightDistraction.coerceAtLeast(ev.rightDistraction)
        val upperScore = state.upperDistraction.coerceAtLeast(ev.upperDistraction)

        val subjectRelativeScore = maxOf(
            headAdjScore * 1.5f,
            shoulderAdjScore * 1.2f,
            maxOf(leftScore, rightScore) * 0.7f,
            upperScore * 0.4f
        )

        val isHeadDistracting = headAdjScore >= HEAD_ADJACENT_THRESHOLD
        val isShoulderDistracting = shoulderAdjScore >= SHOULDER_ADJACENT_THRESHOLD
        val isSideDistracting = maxOf(leftScore, rightScore) >= SIDE_DISTRACTION_THRESHOLD
        val isUpperDistracting = upperScore >= UPPER_DISTRACTION_THRESHOLD
        val isOverallDistracting = isHeadDistracting || isShoulderDistracting || isSideDistracting || isUpperDistracting || subjectRelativeScore >= 0.38f

        val evidenceList = mutableListOf<SceneRelationshipEvidence>()

        // Precedence 2: DISTRACTING
        if (isOverallDistracting) {
            val dominantRegion = when {
                isHeadDistracting -> DistractionRegion.HEAD_ADJACENT
                isShoulderDistracting -> DistractionRegion.SHOULDER_ADJACENT
                leftScore >= rightScore && leftScore >= SIDE_DISTRACTION_THRESHOLD -> DistractionRegion.LEFT_OF_SUBJECT
                rightScore > leftScore && rightScore >= SIDE_DISTRACTION_THRESHOLD -> DistractionRegion.RIGHT_OF_SUBJECT
                isUpperDistracting -> DistractionRegion.UPPER_BACKGROUND
                else -> DistractionRegion.UPPER_BACKGROUND
            }

            val diff = leftScore - rightScore
            val isDirectionalAllowed = bgConfFloat >= MIN_DIRECTIONAL_CONFIDENCE &&
                    abs(diff) >= DIRECTIONAL_ASYMMETRY_DELTA &&
                    subjectRelativeScore >= MIN_SUBJECT_DISTRACTION_FOR_DIRECTIONAL

            val reasonStr = when (dominantRegion) {
                DistractionRegion.HEAD_ADJACENT -> "Object distraction detected immediately adjacent to your head."
                DistractionRegion.SHOULDER_ADJACENT -> "Object distraction detected near your shoulders."
                DistractionRegion.LEFT_OF_SUBJECT -> if (isDirectionalAllowed) "Distraction on left side of scene background." else "Distraction detected on left side."
                DistractionRegion.RIGHT_OF_SUBJECT -> if (isDirectionalAllowed) "Distraction on right side of scene background." else "Distraction detected on right side."
                else -> "Upper background has complex texture."
            }

            val severity = when (dominantRegion) {
                DistractionRegion.HEAD_ADJACENT, DistractionRegion.SHOULDER_ADJACENT -> RelationshipSeverity.HIGH
                DistractionRegion.LEFT_OF_SUBJECT, DistractionRegion.RIGHT_OF_SUBJECT -> RelationshipSeverity.MEDIUM
                else -> RelationshipSeverity.LOW
            }

            evidenceList.add(
                SceneRelationshipEvidence(
                    region = dominantRegion,
                    type = DistractionType.STRONG_EDGE,
                    status = EvidenceStatus.FAIL,
                    confidence = bgConfFloat,
                    severity = severity,
                    score = subjectRelativeScore * 100.0f,
                    reason = reasonStr,
                    suggestedGapType = GapType.BACKGROUND_BUSY
                )
            )

            return SceneRelationshipResult(
                status = SceneRelationshipStatus.DISTRACTED,
                dominantRegion = dominantRegion,
                headAdjacentScore = headAdjScore,
                shoulderAdjacentScore = shoulderAdjScore,
                leftDistractionScore = leftScore,
                rightDistractionScore = rightScore,
                upperDistractionScore = upperScore,
                subjectRelativeDistractionScore = subjectRelativeScore,
                hasSecondPerson = false,
                secondPersonConfidence = 0f,
                evidenceList = evidenceList,
                confidence = bgConfFloat,
                explanation = reasonStr
            )
        }

        // Precedence 3: ACCEPTABLE (Non-blocking PASS)
        val maxDistraction = maxOf(headAdjScore, shoulderAdjScore, leftScore, rightScore, upperScore)
        val isAcceptable = maxDistraction >= 0.08f || subjectRelativeScore >= 0.08f || ev.classification == BackgroundClassification.SIMPLE || ev.classification == BackgroundClassification.STRUCTURED

        if (isAcceptable) {
            val acceptableEv = SceneRelationshipEvidence(
                region = DistractionRegion.NONE,
                type = DistractionType.NONE,
                status = EvidenceStatus.PASS,
                confidence = bgConfFloat,
                severity = RelationshipSeverity.NONE,
                score = 0f,
                reason = "Background has mild structure or texture, but does not compete with the subject.",
                suggestedGapType = null
            )
            evidenceList.add(acceptableEv)

            return SceneRelationshipResult(
                status = SceneRelationshipStatus.ACCEPTABLE,
                dominantRegion = DistractionRegion.NONE,
                headAdjacentScore = headAdjScore,
                shoulderAdjacentScore = shoulderAdjScore,
                leftDistractionScore = leftScore,
                rightDistractionScore = rightScore,
                upperDistractionScore = upperScore,
                subjectRelativeDistractionScore = subjectRelativeScore,
                hasSecondPerson = false,
                secondPersonConfidence = 0f,
                evidenceList = evidenceList,
                confidence = bgConfFloat,
                explanation = "Background has mild structure or texture, but does not compete with the subject."
            )
        }

        // Precedence 4: CLEAN
        val cleanEv = SceneRelationshipEvidence(
            region = DistractionRegion.NONE,
            type = DistractionType.NONE,
            status = EvidenceStatus.PASS,
            confidence = bgConfFloat,
            severity = RelationshipSeverity.NONE,
            score = 0f,
            reason = "Background is simple and uncluttered.",
            suggestedGapType = null
        )
        evidenceList.add(cleanEv)

        return SceneRelationshipResult(
            status = SceneRelationshipStatus.CLEAN,
            dominantRegion = DistractionRegion.NONE,
            headAdjacentScore = headAdjScore,
            shoulderAdjacentScore = shoulderAdjScore,
            leftDistractionScore = leftScore,
            rightDistractionScore = rightScore,
            upperDistractionScore = upperScore,
            subjectRelativeDistractionScore = subjectRelativeScore,
            hasSecondPerson = false,
            secondPersonConfidence = 0f,
            evidenceList = evidenceList,
            confidence = bgConfFloat,
            explanation = "Background is simple and uncluttered."
        )
    }
}
