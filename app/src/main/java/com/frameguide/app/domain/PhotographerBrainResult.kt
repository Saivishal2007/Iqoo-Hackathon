package com.frameguide.app.domain

data class PhotographerBrainResult(
    val dominantEvidence: PerceptionEvidence? = null,
    val allEvidence: List<PerceptionEvidence> = emptyList(),
    val isReady: Boolean = false,
    val overallConfidence: Float = 0.0f,
    val explanation: String = "Initializing Photographer Brain...",
    val captureReadiness: CaptureReadiness? = null
)
