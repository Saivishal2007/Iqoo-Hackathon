package com.frameguide.app.domain

enum class DistractionRegion {
    HEAD_ADJACENT,
    SHOULDER_ADJACENT,
    LEFT_OF_SUBJECT,
    RIGHT_OF_SUBJECT,
    UPPER_BACKGROUND,
    NONE
}

enum class DistractionType {
    NONE,
    STRONG_EDGE,
    STRUCTURAL_BOUNDARY,
    TEXTURE_COMPLEXITY,
    COLOR_TRANSITION,
    HIGH_CONTRAST,
    SECOND_PERSON
}

enum class RelationshipSeverity {
    CRITICAL,
    HIGH,
    MEDIUM,
    LOW,
    NONE
}

enum class RelationshipConfidence {
    HIGH,
    MEDIUM,
    LOW,
    UNRELIABLE
}

enum class SceneRelationshipStatus {
    CLEAN,
    ACCEPTABLE,
    DISTRACTED,
    SECOND_PERSON,
    UNKNOWN
}

data class SceneRelationshipEvidence(
    val region: DistractionRegion = DistractionRegion.NONE,
    val type: DistractionType = DistractionType.NONE,
    val status: EvidenceStatus = EvidenceStatus.UNKNOWN,
    val confidence: Float = 0.40f,
    val severity: RelationshipSeverity = RelationshipSeverity.NONE,
    val score: Float = 0f,
    val reason: String = "No evidence collected.",
    val suggestedGapType: GapType? = null
)

data class SceneRelationshipResult(
    val status: SceneRelationshipStatus = SceneRelationshipStatus.UNKNOWN,
    val dominantRegion: DistractionRegion = DistractionRegion.NONE,
    val headAdjacentScore: Float = 0f,
    val shoulderAdjacentScore: Float = 0f,
    val leftDistractionScore: Float = 0f,
    val rightDistractionScore: Float = 0f,
    val upperDistractionScore: Float = 0f,
    val subjectRelativeDistractionScore: Float = 0f,
    val hasSecondPerson: Boolean = false,
    val secondPersonConfidence: Float = 0f,
    val evidenceList: List<SceneRelationshipEvidence> = emptyList(),
    val confidence: Float = 0.40f,
    val explanation: String = "Evaluating scene relationships..."
)
