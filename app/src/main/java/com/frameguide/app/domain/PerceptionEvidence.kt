package com.frameguide.app.domain

enum class PerceptionDomain {
    SUBJECT_PRESENCE,
    MAJOR_BACKGROUND,
    COMPOSITION,
    CAMERA_POSITION,
    FACE_FRAMING,
    HEAD_ORIENTATION,
    EYE_LINE,
    EXPRESSION,
    BACKGROUND,
    LIGHTING,
    STABILITY
}

enum class EvidenceStatus {
    PASS,
    FAIL,
    UNKNOWN
}

enum class EvidenceSeverity {
    NONE,
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL
}

data class PerceptionEvidence(
    val domain: PerceptionDomain,
    val status: EvidenceStatus,
    val confidence: Float,               // [0.0..1.0]
    val severity: EvidenceSeverity = EvidenceSeverity.NONE,
    val reason: String = "",              // Detailed explanation
    val whatISee: String = "",            // Concrete observation (e.g. "2 people detected")
    val whyItMatters: String = "",        // Contract requirement explanation (e.g. "Professional profile photos should have one primary subject.")
    val action: String = "",              // Physical user action (e.g. "Ask the other person to step out.")
    val suggestedGapType: GapType = GapType.READY,
    val rawMetricValue: Float = 0f
)
