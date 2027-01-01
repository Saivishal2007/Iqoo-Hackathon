package com.frameguide.app.domain

data class ContractRequirementViolation(
    val domain: PerceptionDomain,
    val whatISee: String,
    val whyItMatters: String,
    val action: String,
    val severity: EvidenceSeverity,
    val confidence: Float,
    val suggestedGapType: GapType
)

object ProfessionalPhotoContract {
    const val CONTRACT_NAME = "PROFESSIONAL_PROFILE"

    val REQUIRED_DOMAINS = listOf(
        PerceptionDomain.SUBJECT_PRESENCE,
        PerceptionDomain.FACE_FRAMING,
        PerceptionDomain.COMPOSITION,
        PerceptionDomain.HEAD_ORIENTATION,
        PerceptionDomain.EYE_LINE,
        PerceptionDomain.EXPRESSION,
        PerceptionDomain.BACKGROUND,
        PerceptionDomain.LIGHTING,
        PerceptionDomain.STABILITY
    )

    /**
     * Professional Photo Contract Readiness Semantics:
     * - UNKNOWN is NOT FAIL (does not create a false guidance instruction).
     * - UNKNOWN is NOT equivalent to PASS for required core domains.
     *
     * Core Verified Domains:
     * Professional READY strictly requires sufficient reliable evidence (status == PASS and confidence >= 0.60f)
     * across all 9 directly observable portrait photography domains (SUBJECT_PRESENCE, FACE_FRAMING, COMPOSITION,
     * HEAD_ORIENTATION, EYE_LINE, EXPRESSION, BACKGROUND, LIGHTING, STABILITY).
     * If any required core domain is UNKNOWN or FAIL, the contract is NOT satisfied.
     *
     * Auxiliary / Sensor Domains (e.g., CAMERA_POSITION):
     * Monocular 2D vision cannot independently estimate camera height relative to gravity/horizon without device IMU
     * sensors (head pitch and eye-line are guided separately via HEAD_ORIENTATION and EYE_LINE).
     * Therefore:
     * 1. If CAMERA_POSITION is unmeasured/UNKNOWN (confidence 0.0f), it does not block monocular ready state.
     * 2. If CAMERA_POSITION claims a PASS (e.g. LEVEL), it MUST meet the minimum confidence threshold (>= 0.60f).
     *    Low-confidence passes (< 0.60f) cannot be accepted as reliable.
     * 3. If any domain (including CAMERA_POSITION) has an active FAIL with confidence >= 0.60f, readiness is blocked.
     */
    fun isContractSatisfied(evidenceList: List<PerceptionEvidence>): Boolean {
        // 1. All 9 core verifiable domains must be present, PASS, and have confidence >= 0.60f
        val coreSatisfied = REQUIRED_DOMAINS.all { requiredDomain ->
            val ev = evidenceList.firstOrNull { it.domain == requiredDomain }
            ev != null && ev.status == EvidenceStatus.PASS && ev.confidence >= 0.60f
        }
        if (!coreSatisfied) return false

        // 2. Any active FAIL evidence with confidence >= 0.60f blocks readiness
        val hasFailingEvidence = evidenceList.any { it.status == EvidenceStatus.FAIL && it.confidence >= 0.60f }
        if (hasFailingEvidence) return false

        // 3. Low-confidence PASS (< 0.60f) on any evaluated domain cannot satisfy the contract
        val hasLowConfidencePass = evidenceList.any { it.status == EvidenceStatus.PASS && it.confidence < 0.60f }
        if (hasLowConfidencePass) return false

        return true
    }

    /**
     * Maps concrete observations to contract requirement explanations and physical actions.
     */
    fun getExplanationTriple(gapType: GapType, customWhatISee: String = ""): Triple<String, String, String> {
        return when (gapType) {
            GapType.SUBJECT_MISSING -> Triple(
                "No face detected",
                "Professional profile photos require a visible subject.",
                "Position your face in the camera frame"
            )
            GapType.SECOND_PERSON_DETECTED -> Triple(
                customWhatISee.ifBlank { "2 people detected" },
                "Professional profile photos should have one primary subject.",
                "Ask the other person to step out."
            )
            GapType.HAND_ON_HEAD -> Triple(
                "Hand on head",
                "Your hand is interfering with the head area.",
                "Move your hand away from your head."
            )
            GapType.HAND_COVERING_FACE -> Triple(
                "Face partially blocked",
                "Your face needs to remain clearly visible.",
                "Move your hand away from your face."
            )
            GapType.ARM_CROSSING_FACE -> Triple(
                "Arm crossing face",
                "Your arm is blocking the main subject.",
                "Move your arm away from your face."
            )
            GapType.BODY_LEANING -> Triple(
                "Body leaning",
                "Your posture is noticeably tilted.",
                "Straighten your posture slightly."
            )
            GapType.HEAD_YAW_RIGHT -> Triple(
                "Face turned away",
                "Professional profile photos should face the camera.",
                "Turn your head slightly left."
            )
            GapType.HEAD_YAW_LEFT -> Triple(
                "Face turned away",
                "Professional profile photos should face the camera.",
                "Turn your head slightly right."
            )
            GapType.HEAD_PITCH_LOW -> Triple(
                "Chin tilted down",
                "Your face should face directly toward the lens.",
                "Raise your chin slightly."
            )
            GapType.HEAD_PITCH_HIGH -> Triple(
                "Chin tilted up",
                "Your face should face directly toward the lens.",
                "Lower your chin slightly."
            )
            GapType.HEAD_TILTED -> Triple(
                "Head tilted",
                "Professional portraits work best with an upright head pose.",
                "Straighten your head."
            )
            GapType.EYES_CLOSED -> Triple(
                "Eyes closed",
                "Your eyes need to be visible.",
                "Open your eyes and look at the camera."
            )
            GapType.NOT_FACING_CAMERA -> Triple(
                "Looking away",
                "Professional profile photos should face the camera.",
                "Look directly at the camera."
            )
            GapType.REACTION_EXAGGERATED -> Triple(
                "Expression too strong",
                "A professional profile photo works best with a natural expression.",
                "Use a natural facial expression."
            )
            GapType.REACTION_UNNATURAL -> Triple(
                "Expression unnatural",
                "A professional profile photo works best with a natural expression.",
                "Use a natural facial expression."
            )
            GapType.BACKGROUND_BUSY -> Triple(
                customWhatISee.ifBlank { "Background distraction" },
                "That object is competing with the subject.",
                "Move to a simpler background."
            )
            GapType.HEAD_CROPPED -> Triple(
                "Head cropped",
                "Your head needs some space above it.",
                "Move the phone slightly farther away."
            )
            GapType.COMPOSITION_HEADROOM_TOO_SMALL -> Triple(
                "Headroom too small",
                "Professional framing requires balanced headroom.",
                "Move the phone slightly farther away."
            )
            GapType.COMPOSITION_HEADROOM_TOO_LARGE -> Triple(
                "Too much space above your head",
                "Your subject is sitting too low in the frame.",
                "Move the phone slightly closer."
            )
            GapType.SHOULDERS_MISSING -> Triple(
                "Shoulders cropped",
                "Professional portraits include shoulders for structure.",
                "Move the phone slightly farther away."
            )
            GapType.SUBJECT_TOO_SMALL -> Triple(
                "Subject too far",
                "Your face is too small in the frame for a profile photo.",
                "Move the phone a little closer."
            )
            GapType.SUBJECT_TOO_LARGE -> Triple(
                "Subject too close",
                "Your face is filling too much of the frame.",
                "Move the phone a little farther away."
            )
            GapType.CAMERA_TOO_LOW -> Triple(
                "Camera below eye level",
                "An eye-level angle creates a more natural, engaging perspective.",
                "Raise the camera to eye level."
            )
            GapType.CAMERA_TOO_HIGH -> Triple(
                "Camera above eye level",
                "An eye-level angle creates a more natural perspective.",
                "Lower the camera slightly."
            )
            GapType.LIGHTING_FACE_DARK_BACKLIT -> Triple(
                "Face dark",
                "Your face is darker than the background.",
                "Your face is dark. Turn toward the light source."
            )
            GapType.LIGHTING_TOO_DARK -> Triple(
                "Lighting dark",
                "Clear lighting helps capture facial features.",
                "Move toward softer light."
            )
            GapType.UNSTABLE -> Triple(
                "Camera motion",
                "Frame stability ensures a sharp capture.",
                "Hold still..."
            )
            GapType.READY -> Triple(
                "Frame & pose verified",
                "All professional photo standards met.",
                "Perfect. Hold still."
            )
            else -> Triple(
                "Adjust framing",
                "Professional profile requirements.",
                "Adjust position"
            )
        }
    }
}
