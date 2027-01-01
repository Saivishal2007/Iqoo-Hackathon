package com.frameguide.app.domain

enum class SubjectObservation {
    NO_SUBJECT,
    ONE_PRIMARY_SUBJECT,
    SECOND_PERSON_DETECTED,
    MULTIPLE_PEOPLE_DETECTED,
    UNKNOWN
}

enum class HandArmObservation {
    NO_HAND_ISSUE,
    HAND_ON_HEAD,
    HAND_NEAR_FACE,
    HAND_COVERING_FACE,
    ARM_CROSSING_FACE,
    ARM_CROSSING_BODY,
    HARMLESS_VISIBLE_HAND,
    UNKNOWN
}

enum class PostureObservation {
    UPRIGHT,
    BODY_LEANING,
    SHOULDERS_UNEVEN,
    UNKNOWN
}

enum class HeadPoseObservation {
    FACING_FORWARD,
    HEAD_TURNED_LEFT,
    HEAD_TURNED_RIGHT,
    HEAD_TILTED,
    CHIN_TOO_HIGH,
    CHIN_TOO_LOW,
    UNKNOWN
}

enum class EyeObservation {
    EYES_OPEN,
    EYES_CLOSED,
    LOOKING_AT_CAMERA,
    LOOKING_AWAY,
    UNKNOWN
}

enum class ExpressionObservation {
    NEUTRAL_NATURAL,
    EXAGGERATED_EXPRESSION,
    UNNATURAL_EXPRESSION,
    UNKNOWN
}

enum class BackgroundObservation {
    CLEAN,
    ACCEPTABLE,
    DISTRACTING_OBJECT_HEAD,
    DISTRACTING_OBJECT_SHOULDER,
    SECOND_PERSON_BACKGROUND,
    UNKNOWN
}

enum class CompositionObservation {
    BALANCED,
    HEAD_CROPPED,
    HEADROOM_TOO_SMALL,
    HEADROOM_TOO_LARGE,
    SHOULDERS_MISSING,
    UNKNOWN
}

enum class CameraPositionObservation {
    LEVEL,
    TOO_LOW,
    TOO_HIGH,
    UNKNOWN
}

enum class LightingObservation {
    BALANCED,
    FACE_DARK_BACKLIT,
    TOO_DARK,
    TOO_BRIGHT,
    UNKNOWN
}

enum class StabilityObservation {
    STABLE,
    UNSTABLE,
    UNKNOWN
}

data class SceneObservation(
    val subject: SubjectObservation = SubjectObservation.UNKNOWN,
    val subjectCount: Int = 0,
    val subjectConfidence: Float = 0.0f,

    val handArm: HandArmObservation = HandArmObservation.UNKNOWN,
    val handArmConfidence: Float = 0.0f,

    val posture: PostureObservation = PostureObservation.UNKNOWN,
    val postureConfidence: Float = 0.0f,

    val headPose: HeadPoseObservation = HeadPoseObservation.UNKNOWN,
    val headPoseConfidence: Float = 0.0f,

    val eyes: EyeObservation = EyeObservation.UNKNOWN,
    val eyesConfidence: Float = 0.0f,

    val expression: ExpressionObservation = ExpressionObservation.UNKNOWN,
    val expressionConfidence: Float = 0.0f,

    val background: BackgroundObservation = BackgroundObservation.UNKNOWN,
    val backgroundConfidence: Float = 0.0f,

    val composition: CompositionObservation = CompositionObservation.UNKNOWN,
    val compositionConfidence: Float = 0.0f,

    val cameraPosition: CameraPositionObservation = CameraPositionObservation.UNKNOWN,
    val cameraPositionConfidence: Float = 0.0f,

    val lighting: LightingObservation = LightingObservation.UNKNOWN,
    val lightingConfidence: Float = 0.0f,

    val stability: StabilityObservation = StabilityObservation.UNKNOWN,
    val stabilityConfidence: Float = 0.0f,

    val timestampMs: Long = System.currentTimeMillis()
)
