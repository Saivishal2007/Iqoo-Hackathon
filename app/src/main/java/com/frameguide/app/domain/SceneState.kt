package com.frameguide.app.domain

import android.graphics.RectF
import com.frameguide.app.vision.BackgroundStatus
import com.frameguide.app.vision.LightingStatus
import com.frameguide.app.vision.ReactionState

enum class CameraHeightStatus {
    LEVEL,
    TOO_LOW,
    TOO_HIGH,
    UNKNOWN
}

enum class CompositionStatus {
    GOOD,
    HEAD_CROPPED,
    HEADROOM_TOO_SMALL,
    HEADROOM_TOO_LARGE,
    SHOULDERS_MISSING,
    UNKNOWN
}

enum class EyeLineStatus {
    GOOD,
    TOO_HIGH,
    TOO_LOW,
    UNKNOWN
}

enum class ProfessionalCompositionStatus {
    GOOD,
    TOO_TIGHT,
    TOO_WIDE,
    EYE_LINE_HIGH,
    EYE_LINE_LOW,
    HEADROOM_LOW,
    HEADROOM_HIGH,
    HEAD_CROPPED,
    SHOULDERS_INSUFFICIENT,
    SUBJECT_OFF_CENTER,
    UNKNOWN
}

enum class CameraDistanceStatus {
    GOOD,
    TOO_FAR,
    TOO_CLOSE,
    UNKNOWN
}

enum class DomainQuality {
    PASS,
    FAIL,
    UNKNOWN
}

enum class ProfessionalHeadshotStatus {
    NOT_READY,
    ALMOST_READY,
    PROFESSIONAL_READY,
    UNKNOWN
}

enum class ProfessionalIssue {
    COMPOSITION,
    CAMERA_PERSPECTIVE,
    SUBJECT_PRESENTATION,
    BACKGROUND,
    LIGHTING,
    STABILITY,
    NONE
}

data class SceneState(
    val faceDetected: Boolean = false,
    val faceBoundsNormalized: RectF? = null, // Normalized coordinates [0.0..1.0]
    val rawFaceCenterX: Float = 0.5f,        // Unmirrored sensor coordinate
    val faceCenterX: Float = 0.5f,           // Display preview coordinate (displayX)
    val faceCenterY: Float = 0.5f,
    val faceWidth: Float = 0f,
    val faceHeight: Float = 0f,
    val isFrontCamera: Boolean = true,

    // Composition Telemetry
    val faceTop: Float = 0f,
    val estimatedHeadTop: Float = 0f,
    val headroomEstimate: Float = 0f,
    val shoulderVisibility: Boolean = true,
    val compositionStatus: CompositionStatus = CompositionStatus.GOOD,
    val eyeLineY: Float = 0.35f,
    val eyeLineStatus: EyeLineStatus = EyeLineStatus.UNKNOWN,
    val professionalCompositionStatus: ProfessionalCompositionStatus = ProfessionalCompositionStatus.UNKNOWN,
    val cameraDistanceStatus: CameraDistanceStatus = CameraDistanceStatus.UNKNOWN,

    // Camera Height Estimation (Level vs Low vs High vs Unknown)
    val cameraHeightStatus: CameraHeightStatus = CameraHeightStatus.UNKNOWN,
    val cameraHeightConfidence: Float = 0.0f,

    // Head orientation & Yaw Calibration Telemetry
    val headYaw: Float? = null,   // Turning left/right
    val headPitch: Float? = null, // Looking up/down
    val headRoll: Float? = null,  // Tilting sideways
    val rawMlKitYaw: Float = 0f,
    val smoothedYaw: Float = 0f,
    val canonicalYaw: Float = 0f,
    val userVisibleYaw: Float = 0f,
    val yawConfidence: Float = 0f,
    val yawGuidanceDir: String = "NONE",
    val headDirectionState: String = "CENTER",
    val physicalHeadDirection: String = "CENTER",
    val correctiveHeadDirection: String = "NONE",
    val displayFaceX: Float = 0.5f,
    val phoneDirectionState: String = "CENTER",
    val finalHeadGuidance: String = "NONE",
    val bgDiagnosticReason: String = "INSUFFICIENT_BACKGROUND",
    val objectRelevanceScore: Float = 0f,

    // Facial expression & Reaction Telemetry
    val leftEyeOpenProb: Float? = null,
    val rightEyeOpenProb: Float? = null,
    val areEyesOpen: Boolean? = null,
    val smilingProb: Float? = null,
    val isFacingCamera: Boolean? = null,
    val isHeadUpright: Boolean? = null,

    // Conservative Reaction Analyzer Defaults & Telemetry
    val reactionState: ReactionState = ReactionState.UNKNOWN,
    val reactionConfidence: Float = 0.0f,
    val isReactionGood: Boolean? = false,
    val mouthWidth: Float = 0f,
    val mouthHeight: Float = 0f,
    val mouthAspectRatio: Float = 0f,
    val puckerIndicator: Boolean = false,
    val mouthOpeningIndicator: Boolean = false,

    // Posture (Nullable if pose estimation unavailable)
    val postureAvailable: Boolean = false,
    val isPostureGood: Boolean? = null,
    val isShouldersLevel: Boolean? = null,
    val isBodyLeaning: Boolean = false,
    val postureObservation: PostureObservation = PostureObservation.UNKNOWN,

    // Hand & Arm Obstructions
    val handObstructionResult: com.frameguide.app.vision.HandObstructionResult = com.frameguide.app.vision.HandObstructionResult(
        observation = HandArmObservation.NO_HAND_ISSUE,
        confidence = 1.0f,
        isObstructionPresent = false,
        reason = "No hand obstruction detected."
    ),
    val sceneObservation: SceneObservation = SceneObservation(),

    // Environment & Background Telemetry
    val isBackgroundClean: Boolean? = null,
    val backgroundStatus: BackgroundStatus = BackgroundStatus.UNKNOWN,
    val bgCleanScore: Float = 0f,
    val bgConfidence: Float = 0f,
    val bgBrightness: Float = 0f,
    val bgEdgeDensity: Float = 0f,
    val meaningfulEdgeDensity: Float = 0f,
    val bgColorVariance: Float = 0f,
    val bgRegionalConsistency: Float = 0f,
    val personMaskCoverage: Float = 0f,
    val validBgPixelsPct: Float = 100f,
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
    val bgTemporalState: String = "UNKNOWN",
    val dominantLuminance: Float = 0f,
    val dominantColor: String = "NEUTRAL",
    val segmentationQuality: String = "VALID",
    val bgEvidence: com.frameguide.app.vision.BackgroundEvidence = com.frameguide.app.vision.BackgroundEvidence(),
    val latestMaskResult: com.frameguide.app.vision.PersonMaskResult = com.frameguide.app.vision.PersonMaskResult(),
    val isDebugShowMaskOverlay: Boolean = false,

    // Face-First Lighting Telemetry
    val isLightingGood: Boolean? = null,
    val lightingStatus: LightingStatus = when (isLightingGood) {
        true -> LightingStatus.LIGHTING_GOOD
        false -> LightingStatus.LIGHTING_TOO_DARK
        null -> LightingStatus.UNKNOWN
    },
    val lightingConfidence: Float = 0f,
    val faceBrightness: Float = 0.5f,
    val frameBrightness: Float = 0.5f,
    val faceMeanLuma: Float = 0.5f,
    val bgMeanLuma: Float = 0.5f,
    val faceBgRatio: Float = 1.0f,
    val darkFaceRatio: Float = 0f,
    val highlightRatio: Float = 0f,
    val backlightEvidence: Boolean = false,
    val darkPixelPct: Float = 0f,
    val brightPixelPct: Float = 0f,
    val brightness: Float? = null,

    // Stability
    val stabilityScore: Float = 1.0f,
    val isStable: Boolean = true,

    // Guidance Hysteresis & Lock Telemetry
    val guidanceCandidateGap: GapType = GapType.READY,
    val guidanceCandidateFrames: Int = 0,
    val guidanceLockTimestampMs: Long = 0L,
    val displayedReadinessPercent: Int = 0,

    // Professional Headshot Quality Engine Domain State
    val professionalStatus: ProfessionalHeadshotStatus = ProfessionalHeadshotStatus.UNKNOWN,
    val dominantIssue: ProfessionalIssue = ProfessionalIssue.NONE,
    val compositionQuality: DomainQuality = DomainQuality.UNKNOWN,
    val cameraPerspectiveQuality: DomainQuality = DomainQuality.UNKNOWN,
    val subjectPresentationQuality: DomainQuality = DomainQuality.UNKNOWN,
    val backgroundQuality: DomainQuality = DomainQuality.UNKNOWN,
    val lightingQuality: DomainQuality = DomainQuality.UNKNOWN,
    val stabilityQuality: DomainQuality = DomainQuality.UNKNOWN,

    val photographerBrainResult: PhotographerBrainResult = PhotographerBrainResult(),
    val sceneRelationshipResult: SceneRelationshipResult = SceneRelationshipResult(),
    val captureReadiness: CaptureReadiness? = null,

    val rawImageWidth: Int = 0,
    val rawImageHeight: Int = 0,
    val timestampMs: Long = System.currentTimeMillis()
)
