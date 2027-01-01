package com.frameguide.app.engine

import com.frameguide.app.domain.CameraHeightStatus
import com.frameguide.app.domain.CompositionStatus
import com.frameguide.app.domain.EvidenceSeverity
import com.frameguide.app.domain.EvidenceStatus
import com.frameguide.app.domain.EyeLineStatus
import com.frameguide.app.domain.GapType
import com.frameguide.app.domain.PerceptionDomain
import com.frameguide.app.domain.PerceptionEvidence
import com.frameguide.app.domain.PhotographerBrainResult
import com.frameguide.app.domain.ProfessionalPhotoContract
import com.frameguide.app.domain.SceneState
import com.frameguide.app.vision.BackgroundStatus
import com.frameguide.app.vision.CorrectiveHeadDirection
import com.frameguide.app.vision.HeadPoseMapper
import com.frameguide.app.vision.LightingStatus
import com.frameguide.app.vision.ReactionState
import kotlin.math.abs

/**
 * PhotographerBrain - AI Photographer Decision Engine
 *
 * Evaluates perception evidence across 11 domains, calculates deterministic decision scores:
 * decisionScore = priorityWeight * severityWeight * confidence
 *
 * Selects exactly ONE dominant actionable issue and evaluates Professional Photo Contract readiness.
 */
class PhotographerBrain {

    companion object {
        const val MIN_CONFIDENCE_THRESHOLD = 0.60f

        fun getPriorityWeight(domain: PerceptionDomain): Float {
            return when (domain) {
                PerceptionDomain.SUBJECT_PRESENCE -> 100.0f
                PerceptionDomain.MAJOR_BACKGROUND -> 90.0f
                PerceptionDomain.COMPOSITION -> 80.0f
                PerceptionDomain.CAMERA_POSITION -> 75.0f
                PerceptionDomain.FACE_FRAMING -> 70.0f
                PerceptionDomain.HEAD_ORIENTATION -> 65.0f
                PerceptionDomain.EYE_LINE -> 60.0f
                PerceptionDomain.EXPRESSION -> 55.0f
                PerceptionDomain.BACKGROUND -> 50.0f
                PerceptionDomain.LIGHTING -> 45.0f
                PerceptionDomain.STABILITY -> 40.0f
            }
        }

        fun getSeverityWeight(severity: EvidenceSeverity): Float {
            return when (severity) {
                EvidenceSeverity.CRITICAL -> 4.0f
                EvidenceSeverity.HIGH -> 3.0f
                EvidenceSeverity.MEDIUM -> 2.0f
                EvidenceSeverity.LOW -> 1.0f
                EvidenceSeverity.NONE -> 0.0f
            }
        }
    }

    fun evaluate(state: SceneState): PhotographerBrainResult {
        val allEvidence = extractPerceptionEvidence(state)

        // Absolute Safety Override: Subject Missing
        val subjectMissingEv = allEvidence.firstOrNull { it.domain == PerceptionDomain.SUBJECT_PRESENCE && it.status == EvidenceStatus.FAIL }
        if (subjectMissingEv != null) {
            return PhotographerBrainResult(
                dominantEvidence = subjectMissingEv,
                allEvidence = allEvidence,
                isReady = false,
                overallConfidence = 1.0f,
                explanation = subjectMissingEv.reason
            )
        }

        // Calculate Decision Scores for FAILING evidence
        val scoredCandidates = allEvidence.mapNotNull { ev ->
            if (ev.status != EvidenceStatus.FAIL) return@mapNotNull null
            // Ignore low-confidence evidence below threshold
            if (ev.confidence < MIN_CONFIDENCE_THRESHOLD) return@mapNotNull null

            val pWeight = getPriorityWeight(ev.domain)
            val sWeight = getSeverityWeight(ev.severity)
            val score = pWeight * sWeight * ev.confidence
            ev to score
        }

        val dominantPair = scoredCandidates.maxByOrNull { it.second }
        val dominantEvidence = dominantPair?.first

        val isReady = dominantEvidence == null && ProfessionalPhotoContract.isContractSatisfied(allEvidence)

        val explanation = when {
            dominantEvidence != null -> dominantEvidence.reason
            isReady -> "All required domains pass professional quality standards."
            else -> "Observing scene... collecting reliable evidence."
        }

        val overallConfidence = if (allEvidence.isNotEmpty()) {
            allEvidence.map { it.confidence }.average().toFloat()
        } else {
            0.0f
        }

        val captureReadiness = com.frameguide.app.domain.CaptureReadinessCalculator.calculate(allEvidence, isReady)

        return PhotographerBrainResult(
            dominantEvidence = dominantEvidence,
            allEvidence = allEvidence,
            isReady = isReady,
            overallConfidence = overallConfidence,
            explanation = explanation,
            captureReadiness = captureReadiness
        )
    }

    fun extractPerceptionEvidence(state: SceneState): List<PerceptionEvidence> {
        val list = mutableListOf<PerceptionEvidence>()

        // 1. SUBJECT_PRESENCE & OBSTRUCTIONS
        val handObs = state.handObstructionResult
        when {
            !state.faceDetected -> {
                list.add(
                    PerceptionEvidence(
                        domain = PerceptionDomain.SUBJECT_PRESENCE,
                        status = EvidenceStatus.FAIL,
                        confidence = 1.0f,
                        severity = EvidenceSeverity.CRITICAL,
                        reason = "No face detected in camera frame.",
                        suggestedGapType = GapType.SUBJECT_MISSING
                    )
                )
            }
            state.hasSecondaryPerson || state.sceneObservation.subjectCount > 1 -> {
                val whatStr = if (state.sceneObservation.subjectCount >= 3) "Multiple people detected" else "2 people detected"
                list.add(
                    PerceptionEvidence(
                        domain = PerceptionDomain.SUBJECT_PRESENCE,
                        status = EvidenceStatus.FAIL,
                        confidence = 0.95f,
                        severity = EvidenceSeverity.CRITICAL,
                        reason = "Multiple people detected in frame.",
                        whatISee = whatStr,
                        whyItMatters = "Professional profile photos should have one primary subject.",
                        action = "Ask the other person to step out.",
                        suggestedGapType = GapType.SECOND_PERSON_DETECTED
                    )
                )
            }
            handObs.observation == com.frameguide.app.domain.HandArmObservation.HAND_COVERING_FACE -> {
                list.add(
                    PerceptionEvidence(
                        domain = PerceptionDomain.SUBJECT_PRESENCE,
                        status = EvidenceStatus.FAIL,
                        confidence = handObs.confidence,
                        severity = EvidenceSeverity.HIGH,
                        reason = handObs.reason,
                        whatISee = "Face partially blocked",
                        whyItMatters = "Your face needs to remain clearly visible.",
                        action = "Move your hand away from your face.",
                        suggestedGapType = GapType.HAND_COVERING_FACE
                    )
                )
            }
            handObs.observation == com.frameguide.app.domain.HandArmObservation.ARM_CROSSING_FACE -> {
                list.add(
                    PerceptionEvidence(
                        domain = PerceptionDomain.SUBJECT_PRESENCE,
                        status = EvidenceStatus.FAIL,
                        confidence = handObs.confidence,
                        severity = EvidenceSeverity.HIGH,
                        reason = handObs.reason,
                        whatISee = "Arm crossing face",
                        whyItMatters = "Your arm is blocking the main subject.",
                        action = "Move your arm away from your face.",
                        suggestedGapType = GapType.ARM_CROSSING_FACE
                    )
                )
            }
            handObs.observation == com.frameguide.app.domain.HandArmObservation.HAND_ON_HEAD -> {
                list.add(
                    PerceptionEvidence(
                        domain = PerceptionDomain.SUBJECT_PRESENCE,
                        status = EvidenceStatus.FAIL,
                        confidence = handObs.confidence,
                        severity = EvidenceSeverity.HIGH,
                        reason = handObs.reason,
                        whatISee = "Hand on head",
                        whyItMatters = "Your hand is interfering with the head area.",
                        action = "Move your hand away from your head.",
                        suggestedGapType = GapType.HAND_ON_HEAD
                    )
                )
            }
            else -> {
                list.add(
                    PerceptionEvidence(
                        domain = PerceptionDomain.SUBJECT_PRESENCE,
                        status = EvidenceStatus.PASS,
                        confidence = 1.0f,
                        severity = EvidenceSeverity.NONE,
                        reason = "Face present in camera frame without obstruction."
                    )
                )
            }
        }

        // 2. MAJOR_BACKGROUND
        if (state.hasSecondaryPerson || state.sceneObservation.subjectCount > 1) {
            list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.MAJOR_BACKGROUND,
                    status = EvidenceStatus.FAIL,
                    confidence = 0.95f,
                    severity = EvidenceSeverity.HIGH,
                    reason = "A second person was detected in your background.",
                    whatISee = "2 people detected",
                    whyItMatters = "Professional profile photos should have one primary subject.",
                    action = "Ask the other person to step out.",
                    suggestedGapType = GapType.SECOND_PERSON_DETECTED
                )
            )
        } else {
            list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.MAJOR_BACKGROUND,
                    status = EvidenceStatus.PASS,
                    confidence = 1.0f,
                    severity = EvidenceSeverity.NONE,
                    reason = "No secondary person detected."
                )
            )
        }

        if (!state.faceDetected) return postProcessEvidenceList(list)

        // 3. COMPOSITION & POSTURE LEANING
        if (state.isBodyLeaning || state.postureObservation == com.frameguide.app.domain.PostureObservation.BODY_LEANING) {
            list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.COMPOSITION,
                    status = EvidenceStatus.FAIL,
                    confidence = 0.85f,
                    severity = EvidenceSeverity.HIGH,
                    reason = "Body posture is leaning significantly.",
                    whatISee = "Body leaning",
                    whyItMatters = "Your posture is noticeably tilted.",
                    action = "Straighten your posture slightly.",
                    suggestedGapType = GapType.BODY_LEANING
                )
            )
        } else {
            when (state.compositionStatus) {
                CompositionStatus.HEAD_CROPPED -> list.add(
                    PerceptionEvidence(
                        domain = PerceptionDomain.COMPOSITION,
                        status = EvidenceStatus.FAIL,
                        confidence = 0.90f,
                        severity = EvidenceSeverity.HIGH,
                        reason = "Head is cropped at the top of the frame.",
                        suggestedGapType = GapType.HEAD_CROPPED
                    )
                )
                CompositionStatus.HEADROOM_TOO_SMALL -> list.add(
                    PerceptionEvidence(
                        domain = PerceptionDomain.COMPOSITION,
                        status = EvidenceStatus.FAIL,
                        confidence = 0.85f,
                        severity = EvidenceSeverity.HIGH,
                        reason = "Headroom is too small and shoulders are partially cropped.",
                        suggestedGapType = GapType.COMPOSITION_HEADROOM_TOO_SMALL
                    )
                )
                CompositionStatus.SHOULDERS_MISSING -> list.add(
                    PerceptionEvidence(
                        domain = PerceptionDomain.COMPOSITION,
                        status = EvidenceStatus.FAIL,
                        confidence = 0.80f,
                        severity = EvidenceSeverity.MEDIUM,
                        reason = "Shoulders are partially cropped out of frame.",
                        suggestedGapType = GapType.SHOULDERS_MISSING
                    )
                )
                CompositionStatus.HEADROOM_TOO_LARGE -> list.add(
                    PerceptionEvidence(
                        domain = PerceptionDomain.COMPOSITION,
                        status = EvidenceStatus.FAIL,
                        confidence = 0.80f,
                        severity = EvidenceSeverity.MEDIUM,
                        reason = "Headroom is too large.",
                        suggestedGapType = GapType.COMPOSITION_HEADROOM_TOO_LARGE
                    )
                )
                CompositionStatus.GOOD -> list.add(
                    PerceptionEvidence(
                        domain = PerceptionDomain.COMPOSITION,
                        status = EvidenceStatus.PASS,
                        confidence = 0.90f,
                        severity = EvidenceSeverity.NONE,
                        reason = "Composition and headroom are well balanced."
                    )
                )
                CompositionStatus.UNKNOWN -> list.add(
                    PerceptionEvidence(
                        domain = PerceptionDomain.COMPOSITION,
                        status = EvidenceStatus.UNKNOWN,
                        confidence = 0.40f,
                        severity = EvidenceSeverity.NONE,
                        reason = "Composition evidence is being collected."
                    )
                )
            }
        }

        // 4. CAMERA_POSITION
        when (state.cameraHeightStatus) {
            CameraHeightStatus.TOO_LOW -> if (state.cameraHeightConfidence >= 0.60f) {
                list.add(
                    PerceptionEvidence(
                        domain = PerceptionDomain.CAMERA_POSITION,
                        status = EvidenceStatus.FAIL,
                        confidence = state.cameraHeightConfidence,
                        severity = EvidenceSeverity.HIGH,
                        reason = "Camera is below eye level.",
                        suggestedGapType = GapType.CAMERA_TOO_LOW
                    )
                )
            } else {
                list.add(
                    PerceptionEvidence(
                        domain = PerceptionDomain.CAMERA_POSITION,
                        status = EvidenceStatus.UNKNOWN,
                        confidence = state.cameraHeightConfidence,
                        reason = "Camera height estimate confidence low."
                    )
                )
            }
            CameraHeightStatus.TOO_HIGH -> if (state.cameraHeightConfidence >= 0.60f) {
                list.add(
                    PerceptionEvidence(
                        domain = PerceptionDomain.CAMERA_POSITION,
                        status = EvidenceStatus.FAIL,
                        confidence = state.cameraHeightConfidence,
                        severity = EvidenceSeverity.HIGH,
                        reason = "Camera is above eye level.",
                        suggestedGapType = GapType.CAMERA_TOO_HIGH
                    )
                )
            } else {
                list.add(
                    PerceptionEvidence(
                        domain = PerceptionDomain.CAMERA_POSITION,
                        status = EvidenceStatus.UNKNOWN,
                        confidence = state.cameraHeightConfidence,
                        reason = "Camera height estimate confidence low."
                    )
                )
            }
            CameraHeightStatus.LEVEL -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.CAMERA_POSITION,
                    status = EvidenceStatus.PASS,
                    confidence = state.cameraHeightConfidence,
                    severity = EvidenceSeverity.NONE,
                    reason = "Camera height is at eye level."
                )
            )
            CameraHeightStatus.UNKNOWN -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.CAMERA_POSITION,
                    status = EvidenceStatus.UNKNOWN,
                    confidence = state.cameraHeightConfidence,
                    reason = "Camera height evidence unavailable without device IMU / 3D geometry."
                )
            )
        }

        // 5. FACE_FRAMING
        val cx = state.displayFaceX
        val fw = state.faceWidth

        when {
            cx < 0.40f -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.FACE_FRAMING,
                    status = EvidenceStatus.FAIL,
                    confidence = 0.90f,
                    severity = EvidenceSeverity.MEDIUM,
                    reason = "Your face is too far to the left of the preview frame.",
                    suggestedGapType = GapType.SUBJECT_LEFT,
                    rawMetricValue = cx
                )
            )
            cx > 0.60f -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.FACE_FRAMING,
                    status = EvidenceStatus.FAIL,
                    confidence = 0.90f,
                    severity = EvidenceSeverity.MEDIUM,
                    reason = "Your face is too far to the right of the preview frame.",
                    suggestedGapType = GapType.SUBJECT_RIGHT,
                    rawMetricValue = cx
                )
            )
            fw < 0.26f -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.FACE_FRAMING,
                    status = EvidenceStatus.FAIL,
                    confidence = 0.85f,
                    severity = EvidenceSeverity.MEDIUM,
                    reason = "Your face is too far away from the camera.",
                    suggestedGapType = GapType.SUBJECT_TOO_SMALL,
                    rawMetricValue = fw
                )
            )
            fw > 0.42f -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.FACE_FRAMING,
                    status = EvidenceStatus.FAIL,
                    confidence = 0.85f,
                    severity = EvidenceSeverity.MEDIUM,
                    reason = "Your face is too close to the camera.",
                    suggestedGapType = GapType.SUBJECT_TOO_LARGE,
                    rawMetricValue = fw
                )
            )
            else -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.FACE_FRAMING,
                    status = EvidenceStatus.PASS,
                    confidence = 0.90f,
                    severity = EvidenceSeverity.NONE,
                    reason = "Face framing is centered and properly sized.",
                    rawMetricValue = cx
                )
            )
        }

        // 6. HEAD_ORIENTATION
        val headInterpretation = HeadPoseMapper.interpretHeadPose(
            rawYaw = state.rawMlKitYaw,
            smoothedYaw = state.smoothedYaw,
            isFrontCamera = true
        )

        val pitch = state.headPitch ?: 0f
        val roll = state.headRoll ?: 0f

        when {
            headInterpretation.correctiveHeadDirection == CorrectiveHeadDirection.TURN_LEFT -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.HEAD_ORIENTATION,
                    status = EvidenceStatus.FAIL,
                    confidence = 0.90f,
                    severity = EvidenceSeverity.HIGH,
                    reason = "Your head is turned away toward your right.",
                    suggestedGapType = GapType.HEAD_YAW_RIGHT,
                    rawMetricValue = state.smoothedYaw
                )
            )
            headInterpretation.correctiveHeadDirection == CorrectiveHeadDirection.TURN_RIGHT -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.HEAD_ORIENTATION,
                    status = EvidenceStatus.FAIL,
                    confidence = 0.90f,
                    severity = EvidenceSeverity.HIGH,
                    reason = "Your head is turned away toward your left.",
                    suggestedGapType = GapType.HEAD_YAW_LEFT,
                    rawMetricValue = state.smoothedYaw
                )
            )
            pitch < -10.0f -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.HEAD_ORIENTATION,
                    status = EvidenceStatus.FAIL,
                    confidence = 0.85f,
                    severity = EvidenceSeverity.MEDIUM,
                    reason = "Your chin is tilted downward.",
                    suggestedGapType = GapType.HEAD_PITCH_LOW,
                    rawMetricValue = pitch
                )
            )
            pitch > 10.0f -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.HEAD_ORIENTATION,
                    status = EvidenceStatus.FAIL,
                    confidence = 0.85f,
                    severity = EvidenceSeverity.MEDIUM,
                    reason = "Your chin is tilted upward.",
                    suggestedGapType = GapType.HEAD_PITCH_HIGH,
                    rawMetricValue = pitch
                )
            )
            abs(roll) > 8.0f -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.HEAD_ORIENTATION,
                    status = EvidenceStatus.FAIL,
                    confidence = 0.85f,
                    severity = EvidenceSeverity.MEDIUM,
                    reason = "Your head is tilted to the side.",
                    suggestedGapType = GapType.HEAD_TILTED,
                    rawMetricValue = roll
                )
            )
            else -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.HEAD_ORIENTATION,
                    status = EvidenceStatus.PASS,
                    confidence = 0.90f,
                    severity = EvidenceSeverity.NONE,
                    reason = "Head orientation is facing directly forward."
                )
            )
        }

        // 7. EYE_LINE
        when (state.eyeLineStatus) {
            EyeLineStatus.TOO_HIGH -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.EYE_LINE,
                    status = EvidenceStatus.FAIL,
                    confidence = 0.80f,
                    severity = EvidenceSeverity.MEDIUM,
                    reason = "Eye line is too high in the frame.",
                    suggestedGapType = GapType.EYE_LINE_TOO_HIGH
                )
            )
            EyeLineStatus.TOO_LOW -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.EYE_LINE,
                    status = EvidenceStatus.FAIL,
                    confidence = 0.80f,
                    severity = EvidenceSeverity.MEDIUM,
                    reason = "Eye line is too low in the frame.",
                    suggestedGapType = GapType.EYE_LINE_TOO_LOW
                )
            )
            EyeLineStatus.GOOD -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.EYE_LINE,
                    status = EvidenceStatus.PASS,
                    confidence = 0.85f,
                    severity = EvidenceSeverity.NONE,
                    reason = "Eye line is positioned naturally in the upper third."
                )
            )
            EyeLineStatus.UNKNOWN -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.EYE_LINE,
                    status = EvidenceStatus.UNKNOWN,
                    confidence = 0.40f,
                    reason = "Eye line evidence unavailable."
                )
            )
        }

        // 8. EXPRESSION / EYES
        when {
            state.areEyesOpen == false -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.EXPRESSION,
                    status = EvidenceStatus.FAIL,
                    confidence = 0.95f,
                    severity = EvidenceSeverity.CRITICAL,
                    reason = "Eyes are closed.",
                    suggestedGapType = GapType.EYES_CLOSED
                )
            )
            state.isFacingCamera == false -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.EXPRESSION,
                    status = EvidenceStatus.FAIL,
                    confidence = 0.85f,
                    severity = EvidenceSeverity.HIGH,
                    reason = "You are not looking directly at the camera.",
                    suggestedGapType = GapType.NOT_FACING_CAMERA
                )
            )
            state.reactionState == ReactionState.NON_PROFESSIONAL_EXPRESSION ||
            state.reactionState == ReactionState.EXAGGERATED_EXPRESSION ||
            state.reactionState == ReactionState.UNNATURAL_EXPRESSION -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.EXPRESSION,
                    status = EvidenceStatus.FAIL,
                    confidence = state.reactionConfidence.coerceAtLeast(0.40f),
                    severity = EvidenceSeverity.HIGH,
                    reason = "Use a natural facial expression.",
                    suggestedGapType = GapType.REACTION_UNNATURAL
                )
            )
            else -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.EXPRESSION,
                    status = EvidenceStatus.PASS,
                    confidence = 0.95f,
                    severity = EvidenceSeverity.NONE,
                    reason = "Natural expression."
                )
            )
        }

        // 9. BACKGROUND
        val relResult = state.sceneRelationshipResult
        val bgConf = when {
            state.bgConfidence > 0f -> state.bgConfidence
            relResult.status != com.frameguide.app.domain.SceneRelationshipStatus.UNKNOWN && relResult.confidence > 0f -> relResult.confidence
            else -> 0.0f
        }

        if (relResult.status == com.frameguide.app.domain.SceneRelationshipStatus.DISTRACTED || state.backgroundStatus == BackgroundStatus.BUSY) {
            val domEv = relResult.evidenceList.firstOrNull { it.status == EvidenceStatus.FAIL }
            val severity = when (domEv?.severity) {
                com.frameguide.app.domain.RelationshipSeverity.CRITICAL -> EvidenceSeverity.CRITICAL
                com.frameguide.app.domain.RelationshipSeverity.HIGH -> EvidenceSeverity.HIGH
                com.frameguide.app.domain.RelationshipSeverity.MEDIUM -> EvidenceSeverity.MEDIUM
                com.frameguide.app.domain.RelationshipSeverity.LOW -> EvidenceSeverity.LOW
                else -> EvidenceSeverity.HIGH
            }
            val reasonStr = domEv?.reason ?: state.bgEvidence.reason.ifBlank { "Move to a simpler background." }

            list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.BACKGROUND,
                    status = EvidenceStatus.FAIL,
                    confidence = bgConf,
                    severity = severity,
                    reason = "Move to a simpler background.",
                    suggestedGapType = GapType.BACKGROUND_BUSY
                )
            )
        } else if (state.backgroundStatus == BackgroundStatus.TOO_DARK) {
            list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.BACKGROUND,
                    status = EvidenceStatus.FAIL,
                    confidence = bgConf,
                    severity = EvidenceSeverity.HIGH,
                    reason = "Use a lighter background.",
                    suggestedGapType = GapType.BACKGROUND_TOO_DARK
                )
            )
        } else if (relResult.status == com.frameguide.app.domain.SceneRelationshipStatus.ACCEPTABLE || state.backgroundStatus == BackgroundStatus.ACCEPTABLE) {
            list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.BACKGROUND,
                    status = EvidenceStatus.PASS,
                    confidence = bgConf,
                    severity = EvidenceSeverity.NONE,
                    reason = relResult.explanation.ifBlank { "Background has mild structure or texture, but does not compete with the subject." },
                    suggestedGapType = GapType.READY
                )
            )
        } else if (state.backgroundStatus == BackgroundStatus.CLEAN || relResult.status == com.frameguide.app.domain.SceneRelationshipStatus.CLEAN) {
            list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.BACKGROUND,
                    status = EvidenceStatus.PASS,
                    confidence = bgConf,
                    severity = EvidenceSeverity.NONE,
                    reason = relResult.explanation.ifBlank { state.bgEvidence.reason.ifBlank { "Background is simple and uniform." } },
                    suggestedGapType = GapType.READY
                )
            )
        } else {
            list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.BACKGROUND,
                    status = EvidenceStatus.UNKNOWN,
                    confidence = 0.40f,
                    severity = EvidenceSeverity.NONE,
                    reason = "Insufficient background evidence."
                )
            )
        }

        // 10. LIGHTING
        val lightConf = if (state.lightingConfidence > 0f) state.lightingConfidence else 0.0f
        when (state.lightingStatus) {
            LightingStatus.LIGHTING_FACE_DARK_BACKLIT -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.LIGHTING,
                    status = EvidenceStatus.FAIL,
                    confidence = lightConf,
                    severity = EvidenceSeverity.HIGH,
                    reason = "Your face is significantly darker than the surrounding scene.",
                    suggestedGapType = GapType.LIGHTING_FACE_DARK_BACKLIT
                )
            )
            LightingStatus.LIGHTING_TOO_DARK -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.LIGHTING,
                    status = EvidenceStatus.FAIL,
                    confidence = lightConf,
                    severity = EvidenceSeverity.MEDIUM,
                    reason = "Lighting is too dark.",
                    suggestedGapType = GapType.LIGHTING_TOO_DARK
                )
            )
            LightingStatus.LIGHTING_TOO_BRIGHT -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.LIGHTING,
                    status = EvidenceStatus.FAIL,
                    confidence = lightConf,
                    severity = EvidenceSeverity.MEDIUM,
                    reason = "Too much harsh light.",
                    suggestedGapType = GapType.LIGHTING_TOO_BRIGHT
                )
            )
            LightingStatus.LIGHTING_GOOD -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.LIGHTING,
                    status = EvidenceStatus.PASS,
                    confidence = lightConf,
                    severity = EvidenceSeverity.NONE,
                    reason = "Lighting on your face is balanced."
                )
            )
            LightingStatus.UNKNOWN -> list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.LIGHTING,
                    status = EvidenceStatus.UNKNOWN,
                    confidence = state.lightingConfidence,
                    severity = EvidenceSeverity.NONE,
                    reason = "Insufficient lighting evidence."
                )
            )
        }

        // 11. STABILITY
        if (!state.isStable) {
            list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.STABILITY,
                    status = EvidenceStatus.FAIL,
                    confidence = (1.0f - state.stabilityScore).coerceIn(0.50f, 1.0f),
                    severity = EvidenceSeverity.LOW,
                    reason = "Camera or subject is moving.",
                    suggestedGapType = GapType.UNSTABLE
                )
            )
        } else {
            list.add(
                PerceptionEvidence(
                    domain = PerceptionDomain.STABILITY,
                    status = EvidenceStatus.PASS,
                    confidence = 0.90f,
                    severity = EvidenceSeverity.NONE,
                    reason = "Camera position is stable."
                )
            )
        }

        return postProcessEvidenceList(list)
    }

    private fun postProcessEvidenceList(list: List<PerceptionEvidence>): List<PerceptionEvidence> {
        return list.map { ev ->
            if (ev.status == EvidenceStatus.FAIL && (ev.whatISee.isBlank() || ev.whyItMatters.isBlank() || ev.action.isBlank())) {
                val (what, why, doAction) = com.frameguide.app.domain.ProfessionalPhotoContract.getExplanationTriple(ev.suggestedGapType, ev.whatISee)
                ev.copy(
                    whatISee = ev.whatISee.ifBlank { what },
                    whyItMatters = ev.whyItMatters.ifBlank { why },
                    action = ev.action.ifBlank { doAction }
                )
            } else {
                ev
            }
        }
    }
}
