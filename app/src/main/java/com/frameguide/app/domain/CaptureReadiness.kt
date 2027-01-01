package com.frameguide.app.domain

enum class CaptureReadinessState {
    READY_TO_CAPTURE, // >= 90%
    ALMOST_READY,     // 75..89%
    NOT_READY         // < 75%
}

data class CaptureReadiness(
    val scorePercent: Int,
    val state: CaptureReadinessState,
    val isGatePassed: Boolean,
    val domainScores: Map<PerceptionDomain, Float>
)

object CaptureReadinessCalculator {

    // Domain Starting Weights (Total = 100%, Expression removed, Eyes Open = 10%)
    val DOMAIN_WEIGHTS = mapOf(
        PerceptionDomain.SUBJECT_PRESENCE to 15f,
        PerceptionDomain.FACE_FRAMING to 13f,
        PerceptionDomain.COMPOSITION to 13f,
        PerceptionDomain.CAMERA_POSITION to 10f,
        PerceptionDomain.HEAD_ORIENTATION to 11f,
        PerceptionDomain.EYE_LINE to 9f,
        PerceptionDomain.EXPRESSION to 10f, // Evaluates eyes-open & facing-camera state
        PerceptionDomain.BACKGROUND to 8f,
        PerceptionDomain.LIGHTING to 6f,
        PerceptionDomain.STABILITY to 5f
    )

    fun calculate(evidenceList: List<PerceptionEvidence>, brainIsReady: Boolean): CaptureReadiness {
        val evidenceMap = evidenceList.associateBy { it.domain }
        var totalScore = 0f
        val domainScores = mutableMapOf<PerceptionDomain, Float>()

        for ((domain, weight) in DOMAIN_WEIGHTS) {
            val ev = evidenceMap[domain]
            val domainScore = when {
                ev == null -> weight * 0.75f // UNKNOWN neutral score
                ev.status == EvidenceStatus.PASS -> weight
                ev.status == EvidenceStatus.UNKNOWN -> weight * 0.75f // UNKNOWN neutral score
                ev.status == EvidenceStatus.FAIL -> when (ev.severity) {
                    EvidenceSeverity.CRITICAL, EvidenceSeverity.HIGH -> 0f
                    EvidenceSeverity.MEDIUM -> weight * 0.25f
                    EvidenceSeverity.LOW -> weight * 0.50f
                    EvidenceSeverity.NONE -> weight
                }
                else -> weight * 0.75f
            }
            domainScores[domain] = domainScore
            totalScore += domainScore
        }

        val roundedScore = totalScore.toInt().coerceIn(0, 100)

        val isSubjectMissing = evidenceMap[PerceptionDomain.SUBJECT_PRESENCE]?.status == EvidenceStatus.FAIL
        val isGatePassed = roundedScore >= 90 && brainIsReady && !isSubjectMissing

        val readinessState = when {
            isGatePassed -> CaptureReadinessState.READY_TO_CAPTURE
            roundedScore >= 75 -> CaptureReadinessState.ALMOST_READY
            else -> CaptureReadinessState.NOT_READY
        }

        return CaptureReadiness(
            scorePercent = roundedScore,
            state = readinessState,
            isGatePassed = isGatePassed,
            domainScores = domainScores
        )
    }
}
