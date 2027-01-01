package com.frameguide.app.engine

import com.frameguide.app.domain.ArrowDirection
import com.frameguide.app.domain.CameraHeightStatus
import com.frameguide.app.domain.Gap
import com.frameguide.app.domain.GapType
import com.frameguide.app.domain.SceneState
import com.frameguide.app.vision.BackgroundStatus
import com.frameguide.app.vision.LightingStatus
import com.frameguide.app.vision.ReactionState
import kotlin.math.abs

/**
 * GuidanceController - Stable Guidance State Machine for FrameGuide AI Director
 *
 * Architecture:
 * RAW ML SIGNALS -> EMA SMOOTHING -> HYSTERESIS THRESHOLDS -> TEMPORAL CONFIRMATION (3-5 frames) -> GUIDANCE PRIORITY -> 1000ms COOLDOWN -> STABLE INSTRUCTION
 */
class GuidanceController {

    // Signal Smoothing (Exponential Moving Average)
    private var smoothedCenterX = 0.5f
    private var smoothedCenterY = 0.5f
    private var smoothedFaceWidth = 0.32f
    private var smoothedYaw = 0f
    private var smoothedPitch = 0f
    private var smoothedRoll = 0f
    private var isInitialized = false

    // State Tracking
    private var activeGapType: GapType = GapType.SUBJECT_MISSING
    private var candidateGapType: GapType = GapType.SUBJECT_MISSING
    private var candidateFrameCount = 0
    private var lastGuidanceChangeMs = 0L

    // Photographer Brain Decision Engine
    private val photographerBrain = PhotographerBrain()

    companion object {
        const val ALPHA_SMOOTHING = 0.35f
        const val COOLDOWN_DURATION_MS = 1000L
        const val MIN_LOCK_DURATION_MS = 2000L

        // Hysteresis Enter & Exit Thresholds
        const val CX_MIN_ENTER = 0.40f
        const val CX_MIN_EXIT = 0.44f
        const val CX_MAX_ENTER = 0.60f
        const val CX_MAX_EXIT = 0.56f

        const val CY_MIN_ENTER = 0.32f
        const val CY_MIN_EXIT = 0.36f
        const val CY_MAX_ENTER = 0.52f
        const val CY_MAX_EXIT = 0.48f

        const val FW_MIN_ENTER = 0.26f
        const val FW_MIN_EXIT = 0.29f
        const val FW_MAX_ENTER = 0.42f
        const val FW_MAX_EXIT = 0.39f

        const val YAW_ENTER = 12.0f
        const val YAW_EXIT = 8.0f

        const val PITCH_ENTER = 10.0f
        const val PITCH_EXIT = 6.0f

        const val ROLL_ENTER = 8.0f
        const val ROLL_EXIT = 5.0f

        // Frame confirmation requirements
        const val FRAMES_GENERAL = 4
        const val FRAMES_NOISY = 4
        const val FRAMES_READY = 5
    }

    fun process(state: SceneState): Pair<SceneState, Gap> {
        val now = System.currentTimeMillis()

        if (!state.faceDetected) {
            isInitialized = false
            activeGapType = GapType.SUBJECT_MISSING
            candidateGapType = GapType.SUBJECT_MISSING
            candidateFrameCount = 0
            lastGuidanceChangeMs = now

            val brainResult = photographerBrain.evaluate(state)
            val updatedState = state.copy(
                smoothedYaw = 0f,
                headDirectionState = "CENTER",
                displayFaceX = 0.5f,
                phoneDirectionState = "CENTER",
                finalHeadGuidance = "NONE",
                photographerBrainResult = brainResult,
                guidanceCandidateGap = GapType.SUBJECT_MISSING,
                guidanceCandidateFrames = 0,
                guidanceLockTimestampMs = now
            )
            val gap = buildGap(GapType.SUBJECT_MISSING, updatedState)
            return Pair(updatedState, gap)
        }

        // 1. Exponential Moving Average (EMA) Signal Smoothing
        val rawCx = state.faceCenterX
        val rawCy = state.faceCenterY
        val rawFw = state.faceWidth
        val rawYaw = state.headYaw ?: 0f
        val rawPitch = state.headPitch ?: 0f
        val rawRoll = state.headRoll ?: 0f

        if (!isInitialized) {
            smoothedCenterX = rawCx
            smoothedCenterY = rawCy
            smoothedFaceWidth = rawFw
            smoothedYaw = rawYaw
            smoothedPitch = rawPitch
            smoothedRoll = rawRoll
            isInitialized = true
        } else {
            smoothedCenterX = ALPHA_SMOOTHING * rawCx + (1f - ALPHA_SMOOTHING) * smoothedCenterX
            smoothedCenterY = ALPHA_SMOOTHING * rawCy + (1f - ALPHA_SMOOTHING) * smoothedCenterY
            smoothedFaceWidth = ALPHA_SMOOTHING * rawFw + (1f - ALPHA_SMOOTHING) * smoothedFaceWidth
            smoothedYaw = ALPHA_SMOOTHING * rawYaw + (1f - ALPHA_SMOOTHING) * smoothedYaw
            smoothedPitch = ALPHA_SMOOTHING * rawPitch + (1f - ALPHA_SMOOTHING) * smoothedPitch
            smoothedRoll = ALPHA_SMOOTHING * rawRoll + (1f - ALPHA_SMOOTHING) * smoothedRoll
        }

        // 2. Determine Telemetry & Direction States via HeadPoseMapper
        val headInterpretation = com.frameguide.app.vision.HeadPoseMapper.interpretHeadPose(
            rawYaw = rawYaw,
            smoothedYaw = smoothedYaw,
            isFrontCamera = true,
            threshold = YAW_ENTER
        )

        val phoneDirState = when {
            smoothedCenterX < CX_MIN_ENTER -> "MOVE_PHONE_LEFT"
            smoothedCenterX > CX_MAX_ENTER -> "MOVE_PHONE_RIGHT"
            else -> "CENTER"
        }

        val stateWithSmoothed = state.copy(
            displayFaceX = smoothedCenterX,
            smoothedYaw = smoothedYaw,
            rawMlKitYaw = rawYaw,
            headPitch = smoothedPitch,
            headRoll = smoothedRoll
        )

        // 3. Photographer Brain Evaluation & Candidate Gap Selection
        val brainResult = photographerBrain.evaluate(stateWithSmoothed)

        val candidateGap = when {
            brainResult.dominantEvidence != null -> brainResult.dominantEvidence.suggestedGapType ?: GapType.READY
            brainResult.isReady -> GapType.READY
            else -> GapType.UNSTABLE
        }

        // 4. Candidate Frame Tracking (4-6 frames)
        if (candidateGap == candidateGapType) {
            candidateFrameCount++
        } else {
            candidateGapType = candidateGap
            candidateFrameCount = 1
        }

        val requiredFrames = when (candidateGap) {
            GapType.READY -> FRAMES_READY
            GapType.HEAD_YAW_LEFT, GapType.HEAD_YAW_RIGHT, GapType.BACKGROUND_BUSY, GapType.BACKGROUND_TOO_DARK, GapType.LIGHTING_FACE_DARK_BACKLIT -> FRAMES_NOISY
            else -> FRAMES_GENERAL
        }

        val isCandidateConfirmed = candidateFrameCount >= requiredFrames

        // 5. Guidance Lock State Machine
        val lockAgeMs = now - lastGuidanceChangeMs
        val isLockExpired = lockAgeMs >= MIN_LOCK_DURATION_MS

        val isUrgentBypass = (candidateGap == GapType.SUBJECT_MISSING ||
                              candidateGap == GapType.SECOND_PERSON_DETECTED ||
                              candidateGap == GapType.HAND_COVERING_FACE ||
                              activeGapType == GapType.SUBJECT_MISSING)

        val isIssueResolved = (candidateGap == GapType.READY && isCandidateConfirmed)

        val switchAllowed = isUrgentBypass ||
                            activeGapType == GapType.READY ||
                            activeGapType == GapType.SUBJECT_MISSING ||
                            isIssueResolved ||
                            (isLockExpired && isCandidateConfirmed)

        if (switchAllowed && candidateGap != activeGapType && isCandidateConfirmed) {
            activeGapType = candidateGap
            lastGuidanceChangeMs = now
        }

        val gapResult = buildGap(activeGapType, state)

        val updatedState = state.copy(
            smoothedYaw = smoothedYaw,
            headDirectionState = headInterpretation.physicalHeadDirection.name,
            physicalHeadDirection = headInterpretation.physicalHeadDirection.name,
            correctiveHeadDirection = headInterpretation.correctiveHeadDirection.name,
            displayFaceX = smoothedCenterX,
            phoneDirectionState = phoneDirState,
            finalHeadGuidance = gapResult.instruction,
            bgDiagnosticReason = state.bgEvidence.reason,
            objectRelevanceScore = state.nearbyDistractionScore,
            photographerBrainResult = brainResult,
            captureReadiness = brainResult.captureReadiness,
            guidanceCandidateGap = candidateGapType,
            guidanceCandidateFrames = candidateFrameCount,
            guidanceLockTimestampMs = lastGuidanceChangeMs
        )

        return Pair(updatedState, gapResult)
    }

    private fun evaluateRawCandidate(
        state: SceneState,
        phoneDirState: String,
        headInterpretation: com.frameguide.app.vision.HeadPoseInterpretation
    ): GapType {
        // Priority 1: Subject Missing
        if (!state.faceDetected) return GapType.SUBJECT_MISSING

        // Priority 2: Major Background Distraction (Secondary person or severe distraction)
        if (state.hasSecondaryPerson) return GapType.BACKGROUND_BUSY

        // Priority 3: Phone Position (Horizontal displayFaceX)
        if (phoneDirState == "MOVE_PHONE_LEFT" || (activeGapType == GapType.SUBJECT_LEFT && smoothedCenterX < CX_MIN_EXIT)) {
            return GapType.SUBJECT_LEFT
        }
        if (phoneDirState == "MOVE_PHONE_RIGHT" || (activeGapType == GapType.SUBJECT_RIGHT && smoothedCenterX > CX_MAX_EXIT)) {
            return GapType.SUBJECT_RIGHT
        }

        // Priority 4: Camera Height
        when (state.cameraHeightStatus) {
            CameraHeightStatus.TOO_LOW -> if (state.cameraHeightConfidence >= 0.60f) return GapType.CAMERA_TOO_LOW
            CameraHeightStatus.TOO_HIGH -> if (state.cameraHeightConfidence >= 0.60f) return GapType.CAMERA_TOO_HIGH
            else -> {}
        }

        // Priority 5: Head Yaw (Rotation around Y axis)
        if (headInterpretation.correctiveHeadDirection == com.frameguide.app.vision.CorrectiveHeadDirection.TURN_LEFT ||
            (activeGapType == GapType.HEAD_YAW_RIGHT && smoothedYaw > YAW_EXIT)) {
            return GapType.HEAD_YAW_RIGHT // "Turn your face slightly left."
        }
        if (headInterpretation.correctiveHeadDirection == com.frameguide.app.vision.CorrectiveHeadDirection.TURN_RIGHT ||
            (activeGapType == GapType.HEAD_YAW_LEFT && smoothedYaw < -YAW_EXIT)) {
            return GapType.HEAD_YAW_LEFT // "Turn your face slightly right."
        }

        // Priority 6: Head Pitch (Up / Down chin tilt)
        if (smoothedPitch < -PITCH_ENTER || (activeGapType == GapType.HEAD_PITCH_LOW && smoothedPitch < -PITCH_EXIT)) {
            return GapType.HEAD_PITCH_LOW
        }
        if (smoothedPitch > PITCH_ENTER || (activeGapType == GapType.HEAD_PITCH_HIGH && smoothedPitch > PITCH_EXIT)) {
            return GapType.HEAD_PITCH_HIGH
        }

        // Priority 7: Head Roll (Side tilt)
        if (abs(smoothedRoll) > ROLL_ENTER || (activeGapType == GapType.HEAD_TILTED && abs(smoothedRoll) > ROLL_EXIT)) {
            return GapType.HEAD_TILTED
        }

        // Priority 8: Composition & Headroom
        when (state.compositionStatus) {
            com.frameguide.app.domain.CompositionStatus.HEAD_CROPPED -> return GapType.HEAD_CROPPED
            com.frameguide.app.domain.CompositionStatus.HEADROOM_TOO_SMALL -> return GapType.COMPOSITION_HEADROOM_TOO_SMALL
            com.frameguide.app.domain.CompositionStatus.SHOULDERS_MISSING -> return GapType.SHOULDERS_MISSING
            com.frameguide.app.domain.CompositionStatus.HEADROOM_TOO_LARGE -> return GapType.COMPOSITION_HEADROOM_TOO_LARGE
            else -> {}
        }

        // Priority 9: Face Size / Distance
        if (smoothedFaceWidth < FW_MIN_ENTER || (activeGapType == GapType.SUBJECT_TOO_SMALL && smoothedFaceWidth < FW_MIN_EXIT)) {
            return GapType.SUBJECT_TOO_SMALL
        }
        if (smoothedFaceWidth > FW_MAX_ENTER || (activeGapType == GapType.SUBJECT_TOO_LARGE && smoothedFaceWidth > FW_MAX_EXIT)) {
            return GapType.SUBJECT_TOO_LARGE
        }

        // Priority 10: Expression & Reaction
        if (state.areEyesOpen == false) return GapType.EYES_CLOSED
        if (state.isFacingCamera == false) return GapType.NOT_FACING_CAMERA
        if (state.isReactionGood == false) {
            when (state.reactionState) {
                ReactionState.EXAGGERATED_EXPRESSION -> return GapType.REACTION_EXAGGERATED
                ReactionState.UNNATURAL_EXPRESSION -> return GapType.REACTION_UNNATURAL
                else -> {}
            }
        }

        // Priority 11: Lighting
        when (state.lightingStatus) {
            LightingStatus.LIGHTING_FACE_DARK_BACKLIT -> return GapType.LIGHTING_FACE_DARK_BACKLIT
            LightingStatus.LIGHTING_TOO_DARK -> return GapType.LIGHTING_TOO_DARK
            LightingStatus.LIGHTING_TOO_BRIGHT -> return GapType.LIGHTING_TOO_BRIGHT
            else -> {}
        }

        // Priority 12: Background Busy (Subject-adjacent distraction)
        when (state.backgroundStatus) {
            BackgroundStatus.BUSY -> return GapType.BACKGROUND_BUSY
            BackgroundStatus.TOO_DARK -> return GapType.BACKGROUND_TOO_DARK
            else -> {}
        }

        // Priority 13: Camera Stability
        if (!state.isStable) return GapType.UNSTABLE

        return GapType.READY
    }

    private fun buildGap(type: GapType, state: SceneState): Gap {
        val instruction: String
        val arrow: ArrowDirection
        val priority: Int

        when (type) {
            GapType.SUBJECT_MISSING -> {
                instruction = "Position your face in the camera frame"
                arrow = ArrowDirection.NONE
                priority = 1
            }
            GapType.SECOND_PERSON_DETECTED -> {
                instruction = "Ask the other person to step out."
                arrow = ArrowDirection.NONE
                priority = 1
            }
            GapType.HAND_COVERING_FACE -> {
                instruction = "Move your hand away from your face."
                arrow = ArrowDirection.NONE
                priority = 1
            }
            GapType.ARM_CROSSING_FACE -> {
                instruction = "Move your arm away from your face."
                arrow = ArrowDirection.NONE
                priority = 1
            }
            GapType.HAND_ON_HEAD -> {
                instruction = "Move your hand away from your head."
                arrow = ArrowDirection.NONE
                priority = 1
            }
            GapType.BODY_LEANING -> {
                instruction = "Straighten your posture slightly."
                arrow = ArrowDirection.NONE
                priority = 2
            }
            GapType.BACKGROUND_BUSY -> {
                val diff = state.leftDistraction - state.rightDistraction
                if (state.bgConfidence >= 0.70f && abs(diff) >= 0.15f) {
                    if (diff > 0) {
                        instruction = "Step slightly right to clear background object."
                        arrow = ArrowDirection.RIGHT
                    } else {
                        instruction = "Step slightly left to clear background object."
                        arrow = ArrowDirection.LEFT
                    }
                } else {
                    instruction = "Move to a simpler background."
                    arrow = ArrowDirection.NONE
                }
                priority = 2
            }
            GapType.SUBJECT_LEFT -> {
                instruction = "Move the phone slightly left."
                arrow = ArrowDirection.LEFT
                priority = 3
            }
            GapType.SUBJECT_RIGHT -> {
                instruction = "Move the phone slightly right."
                arrow = ArrowDirection.RIGHT
                priority = 3
            }
            GapType.CAMERA_TOO_LOW -> {
                instruction = "Raise the camera to eye level."
                arrow = ArrowDirection.UP
                priority = 4
            }
            GapType.CAMERA_TOO_HIGH -> {
                instruction = "Lower the camera slightly."
                arrow = ArrowDirection.DOWN
                priority = 4
            }
            GapType.HEAD_YAW_LEFT -> {
                instruction = "Turn your head slightly right."
                arrow = ArrowDirection.RIGHT
                priority = 5
            }
            GapType.HEAD_YAW_RIGHT -> {
                instruction = "Turn your head slightly left."
                arrow = ArrowDirection.LEFT
                priority = 5
            }
            GapType.HEAD_PITCH_LOW -> {
                instruction = "Raise your chin slightly."
                arrow = ArrowDirection.UP
                priority = 6
            }
            GapType.HEAD_PITCH_HIGH -> {
                instruction = "Lower your chin slightly."
                arrow = ArrowDirection.DOWN
                priority = 6
            }
            GapType.HEAD_TILTED -> {
                instruction = "Straighten your head."
                arrow = ArrowDirection.NONE
                priority = 7
            }
            GapType.EYE_LINE_TOO_HIGH -> {
                instruction = "Lower the phone slightly."
                arrow = ArrowDirection.DOWN
                priority = 7
            }
            GapType.EYE_LINE_TOO_LOW -> {
                instruction = "Raise the phone slightly."
                arrow = ArrowDirection.UP
                priority = 7
            }
            GapType.HEAD_CROPPED -> {
                instruction = "Move the phone slightly farther away."
                arrow = ArrowDirection.OUT
                priority = 8
            }
            GapType.COMPOSITION_HEADROOM_TOO_SMALL -> {
                instruction = "Move the phone slightly farther away."
                arrow = ArrowDirection.OUT
                priority = 8
            }
            GapType.SHOULDERS_MISSING -> {
                instruction = "Move the phone slightly farther away."
                arrow = ArrowDirection.OUT
                priority = 8
            }
            GapType.COMPOSITION_HEADROOM_TOO_LARGE -> {
                instruction = "Move the phone slightly closer."
                arrow = ArrowDirection.IN
                priority = 8
            }
            GapType.SUBJECT_TOO_SMALL -> {
                instruction = "Move the phone a little closer."
                arrow = ArrowDirection.IN
                priority = 9
            }
            GapType.SUBJECT_TOO_LARGE -> {
                instruction = "Move the phone a little farther away."
                arrow = ArrowDirection.OUT
                priority = 9
            }
            GapType.EYES_CLOSED -> {
                instruction = "Open your eyes and look at the camera."
                arrow = ArrowDirection.NONE
                priority = 10
            }
            GapType.NOT_FACING_CAMERA -> {
                instruction = "Look directly at the camera."
                arrow = ArrowDirection.NONE
                priority = 10
            }
            GapType.REACTION_EXAGGERATED -> {
                instruction = "Use a natural facial expression."
                arrow = ArrowDirection.NONE
                priority = 10
            }
            GapType.REACTION_UNNATURAL -> {
                instruction = "Use a natural facial expression."
                arrow = ArrowDirection.NONE
                priority = 10
            }
            GapType.LIGHTING_FACE_DARK_BACKLIT -> {
                instruction = "Your face is dark. Turn toward the light source."
                arrow = ArrowDirection.NONE
                priority = 11
            }
            GapType.LIGHTING_TOO_DARK -> {
                instruction = "Move toward softer light."
                arrow = ArrowDirection.NONE
                priority = 11
            }
            GapType.LIGHTING_TOO_BRIGHT -> {
                instruction = "Too much light. Move slightly away from the light source."
                arrow = ArrowDirection.NONE
                priority = 11
            }
            GapType.BACKGROUND_TOO_DARK -> {
                instruction = "Use a lighter background."
                arrow = ArrowDirection.NONE
                priority = 11
            }
            GapType.UNSTABLE -> {
                instruction = "Hold still..."
                arrow = ArrowDirection.NONE
                priority = 12
            }
            GapType.READY -> {
                instruction = "Perfect. Hold still."
                arrow = ArrowDirection.NONE
                priority = 13
            }
            else -> {
                instruction = "Adjust position"
                arrow = ArrowDirection.NONE
                priority = 13
            }
        }

        val isFramingOk = state.faceCenterX in CX_MIN_ENTER..CX_MAX_ENTER &&
                state.faceCenterY in CY_MIN_ENTER..CY_MAX_ENTER &&
                state.faceWidth in FW_MIN_ENTER..FW_MAX_ENTER

        val isHeadAngleOk = abs(smoothedYaw) <= YAW_ENTER &&
                abs(smoothedPitch) <= PITCH_ENTER &&
                abs(smoothedRoll) <= ROLL_ENTER

        val isEyesOk = (state.areEyesOpen == true) && (state.isFacingCamera == true)
        val isPostureOk = if (state.postureAvailable) state.isPostureGood else null
        val isExpressionOk = state.isReactionGood
        val isBgOk = state.isBackgroundClean
        val isLightingOk = state.isLightingGood

        val checksList = listOf(isFramingOk, isHeadAngleOk, isEyesOk, isPostureOk, isExpressionOk, isBgOk, isLightingOk)
        val totalPassed = checksList.count { it == true }
        val totalAvailable = checksList.count { it != null }

        val domEv = state.photographerBrainResult.dominantEvidence
        val (contractWhat, contractWhy, contractAction) = com.frameguide.app.domain.ProfessionalPhotoContract.getExplanationTriple(type)

        val finalWhatISee = if (domEv != null && domEv.suggestedGapType == type && domEv.whatISee.isNotBlank()) {
            domEv.whatISee
        } else {
            contractWhat
        }

        val finalWhyItMatters = if (domEv != null && domEv.suggestedGapType == type && domEv.whyItMatters.isNotBlank()) {
            domEv.whyItMatters
        } else {
            contractWhy
        }

        val finalInstruction = if (domEv != null && domEv.suggestedGapType == type && domEv.action.isNotBlank()) {
            domEv.action
        } else {
            instruction.ifBlank { contractAction }
        }

        return Gap(
            type = type,
            priority = priority,
            instruction = finalInstruction,
            whatISee = finalWhatISee,
            whyItMatters = finalWhyItMatters,
            arrowDirection = arrow,
            isCameraFramingCheckOk = isFramingOk,
            isHeadAngleCheckOk = isHeadAngleOk,
            isEyesCheckOk = isEyesOk,
            isPostureCheckOk = isPostureOk,
            isExpressionCheckOk = isExpressionOk,
            isBackgroundCheckOk = isBgOk,
            isLightingCheckOk = isLightingOk,
            isStabilityCheckOk = type != GapType.UNSTABLE,
            totalChecksPassed = totalPassed,
            totalChecksCount = totalAvailable
        )
    }

    fun reset() {
        smoothedCenterX = 0.5f
        smoothedCenterY = 0.5f
        smoothedFaceWidth = 0.32f
        smoothedYaw = 0f
        smoothedPitch = 0f
        smoothedRoll = 0f
        isInitialized = false
        activeGapType = GapType.SUBJECT_MISSING
        candidateGapType = GapType.SUBJECT_MISSING
        candidateFrameCount = 0
        lastGuidanceChangeMs = 0L
    }
}
