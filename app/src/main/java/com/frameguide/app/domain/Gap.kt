package com.frameguide.app.domain

enum class GapType {
    SUBJECT_MISSING,

    // Priority 1.5: Subject & Obstructions
    SECOND_PERSON_DETECTED, // "2 people detected" -> "Ask the other person to step out."
    HAND_ON_HEAD,           // "Hand on head" -> "Move your hand away from your head."
    HAND_COVERING_FACE,     // "Face partially blocked" -> "Move your hand away from your face."
    ARM_CROSSING_FACE,      // "Arm crossing face" -> "Move your arm away from your face."
    BODY_LEANING,           // "Body leaning" -> "Straighten your posture slightly."

    // Priority 2: Camera Height (Only if reliable geometry exists)
    CAMERA_TOO_LOW,         // "Raise the camera to eye level."
    CAMERA_TOO_HIGH,        // "Lower the camera slightly."

    // Priority 3: Horizontal Face Position
    SUBJECT_LEFT,           // "Move the phone slightly left."
    SUBJECT_RIGHT,          // "Move the phone slightly right."

    // Priority 4: Vertical Face Position
    SUBJECT_TOO_HIGH,       // "Lower the phone slightly."
    SUBJECT_TOO_LOW,        // "Raise the phone slightly."

    // Priority 5: Face Size / Distance
    SUBJECT_TOO_SMALL,      // "Move the phone a little closer."
    SUBJECT_TOO_LARGE,      // "Move the phone a little farther away."

    // Priority 5.5: Eye-Line Composition
    EYE_LINE_TOO_HIGH,      // "Lower the phone slightly."
    EYE_LINE_TOO_LOW,       // "Raise the phone slightly."

    // Priority 6: Composition & Headroom (Evaluated only when face size is in valid range)
    HEAD_CROPPED,                   // "Move the phone slightly farther away."
    COMPOSITION_HEADROOM_TOO_SMALL, // "Move the phone slightly farther away."
    SHOULDERS_MISSING,              // "Move the phone slightly farther away."
    COMPOSITION_HEADROOM_TOO_LARGE, // "Move the phone slightly closer."

    // Priority 7-9: Head Angle (Yaw, Pitch, Roll)
    HEAD_YAW_LEFT,          // "Turn your face slightly right."
    HEAD_YAW_RIGHT,         // "Turn your face slightly left."
    HEAD_PITCH_LOW,         // "Raise your chin slightly."
    HEAD_PITCH_HIGH,        // "Lower your chin slightly."
    HEAD_TILTED,            // "Straighten your head."

    // Priority 9-10: Eyes & Eye Line
    EYES_CLOSED,            // "Open your eyes."
    NOT_FACING_CAMERA,      // "Look directly at the camera."

    // Priority 11: Posture
    SLOUCHING,              // "Straighten your posture."
    SHOULDERS_UNEVEN,       // "Level your shoulders."

    // Priority 12: Reaction & Expression
    REACTION_EXAGGERATED,   // "Relax your expression."
    REACTION_UNNATURAL,     // "Relax your face."

    // Priority 13: Background
    BACKGROUND_BUSY,        // "Please move to a simpler background."
    BACKGROUND_TOO_DARK,    // "Background is too dark. Move to a brighter background."
    BACKGROUND_UNKNOWN,     // "Move to a simple background."

    // Priority 14: Lighting
    LIGHTING_TOO_DARK,          // "Lighting is too dark. Stand in front of a light source."
    LIGHTING_FACE_DARK_BACKLIT, // "Your face is dark. Turn toward the light source."
    LIGHTING_TOO_BRIGHT,        // "Too much light. Move slightly away from the light source."

    // Priority 15: Stability
    UNSTABLE,               // "Hold still..."

    // Priority 16: READY
    READY                   // "Perfect. Hold still."
}

enum class ArrowDirection {
    NONE, LEFT, RIGHT, UP, DOWN, IN, OUT
}

data class Gap(
    val type: GapType,
    val priority: Int,
    val instruction: String,
    val whatISee: String = "",
    val whyItMatters: String = "",
    val arrowDirection: ArrowDirection = ArrowDirection.NONE,
    val isCameraFramingCheckOk: Boolean = false,
    val isHeadAngleCheckOk: Boolean? = null,
    val isEyesCheckOk: Boolean? = null,
    val isPostureCheckOk: Boolean? = null,
    val isExpressionCheckOk: Boolean? = null,
    val isBackgroundCheckOk: Boolean? = null,
    val isLightingCheckOk: Boolean? = null,
    val isStabilityCheckOk: Boolean = false,
    val totalChecksPassed: Int = 0,
    val totalChecksCount: Int = 7
)
