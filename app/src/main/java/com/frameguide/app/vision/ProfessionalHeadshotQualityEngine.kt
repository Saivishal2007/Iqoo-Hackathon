package com.frameguide.app.vision

import com.frameguide.app.domain.CameraHeightStatus
import com.frameguide.app.domain.CompositionStatus
import com.frameguide.app.domain.DomainQuality
import com.frameguide.app.domain.EyeLineStatus
import com.frameguide.app.domain.ProfessionalHeadshotStatus
import com.frameguide.app.domain.ProfessionalIssue
import com.frameguide.app.domain.SceneState
import kotlin.math.abs

data class ProfessionalQualityResult(
    val status: ProfessionalHeadshotStatus,
    val dominantIssue: ProfessionalIssue,
    val compositionQuality: DomainQuality,
    val cameraPerspectiveQuality: DomainQuality,
    val subjectPresentationQuality: DomainQuality,
    val backgroundQuality: DomainQuality,
    val lightingQuality: DomainQuality,
    val stabilityQuality: DomainQuality
)

class ProfessionalHeadshotQualityEngine {

    private var consecutiveReadyFrames = 0

    companion object {
        private const val REQUIRED_CONSECUTIVE_READY_FRAMES = 3

        // Framing bounds matching GapAnalyzer target zone
        private const val MIN_FACE_CENTER_X = 0.40f
        private const val MAX_FACE_CENTER_X = 0.60f
        private const val MIN_FACE_CENTER_Y = 0.32f
        private const val MAX_FACE_CENTER_Y = 0.52f
        private const val MIN_FACE_WIDTH = 0.26f
        private const val MAX_FACE_WIDTH = 0.42f

        private const val MAX_YAW_DEGREE = 12.0f
        private const val MAX_PITCH_DEGREE = 10.0f
        private const val MAX_ROLL_DEGREE = 8.0f
    }

    fun evaluate(state: SceneState): ProfessionalQualityResult {
        if (!state.faceDetected) {
            consecutiveReadyFrames = 0
            return ProfessionalQualityResult(
                status = ProfessionalHeadshotStatus.UNKNOWN,
                dominantIssue = ProfessionalIssue.COMPOSITION,
                compositionQuality = DomainQuality.UNKNOWN,
                cameraPerspectiveQuality = DomainQuality.UNKNOWN,
                subjectPresentationQuality = DomainQuality.UNKNOWN,
                backgroundQuality = DomainQuality.UNKNOWN,
                lightingQuality = DomainQuality.UNKNOWN,
                stabilityQuality = DomainQuality.UNKNOWN
            )
        }

        // 1. Composition Domain
        val compQuality = evaluateComposition(state)

        // 2. Camera Perspective Domain
        val cameraQuality = evaluateCameraPerspective(state)

        // 3. Subject Presentation Domain
        val subjectQuality = evaluateSubjectPresentation(state)

        // 4. Background Relationship Domain
        val bgQuality = evaluateBackground(state)

        // 5. Lighting Relationship Domain
        val lightingQuality = evaluateLighting(state)

        // 6. Stability Domain
        val stabilityQuality = evaluateStability(state)

        // Determine Dominant Issue in priority order
        val dominantIssue = when {
            stabilityQuality == DomainQuality.FAIL -> ProfessionalIssue.STABILITY
            compQuality == DomainQuality.FAIL -> ProfessionalIssue.COMPOSITION
            cameraQuality == DomainQuality.FAIL -> ProfessionalIssue.CAMERA_PERSPECTIVE
            subjectQuality == DomainQuality.FAIL -> ProfessionalIssue.SUBJECT_PRESENTATION
            bgQuality == DomainQuality.FAIL -> ProfessionalIssue.BACKGROUND
            lightingQuality == DomainQuality.FAIL -> ProfessionalIssue.LIGHTING
            else -> ProfessionalIssue.NONE
        }

        val cameraQualityOk = cameraQuality == DomainQuality.PASS || cameraQuality == DomainQuality.UNKNOWN
        val bgQualityOk = bgQuality == DomainQuality.PASS || bgQuality == DomainQuality.UNKNOWN

        val allPassed = compQuality == DomainQuality.PASS &&
                cameraQualityOk &&
                subjectQuality == DomainQuality.PASS &&
                bgQualityOk &&
                lightingQuality == DomainQuality.PASS &&
                stabilityQuality == DomainQuality.PASS

        // Count how many passed out of available
        val domainList = listOf(compQuality, cameraQuality, subjectQuality, bgQuality, lightingQuality, stabilityQuality)
        val passCount = domainList.count { it == DomainQuality.PASS || it == DomainQuality.UNKNOWN }

        val rawStatus = when {
            allPassed -> ProfessionalHeadshotStatus.PROFESSIONAL_READY
            passCount >= 4 -> ProfessionalHeadshotStatus.ALMOST_READY
            else -> ProfessionalHeadshotStatus.NOT_READY
        }

        // 3-Frame Temporal Hysteresis for PROFESSIONAL_READY
        val finalStatus = if (rawStatus == ProfessionalHeadshotStatus.PROFESSIONAL_READY) {
            consecutiveReadyFrames++
            if (consecutiveReadyFrames >= REQUIRED_CONSECUTIVE_READY_FRAMES) {
                ProfessionalHeadshotStatus.PROFESSIONAL_READY
            } else {
                ProfessionalHeadshotStatus.ALMOST_READY
            }
        } else {
            consecutiveReadyFrames = 0
            rawStatus
        }

        return ProfessionalQualityResult(
            status = finalStatus,
            dominantIssue = dominantIssue,
            compositionQuality = compQuality,
            cameraPerspectiveQuality = cameraQuality,
            subjectPresentationQuality = subjectQuality,
            backgroundQuality = bgQuality,
            lightingQuality = lightingQuality,
            stabilityQuality = stabilityQuality
        )
    }

    private fun evaluateComposition(state: SceneState): DomainQuality {
        if (!state.faceDetected) return DomainQuality.UNKNOWN

        val cxOk = state.faceCenterX in MIN_FACE_CENTER_X..MAX_FACE_CENTER_X
        val cyOk = state.faceCenterY in MIN_FACE_CENTER_Y..MAX_FACE_CENTER_Y
        val fwOk = state.faceWidth in MIN_FACE_WIDTH..MAX_FACE_WIDTH
        val compStatusOk = state.compositionStatus == CompositionStatus.GOOD || state.compositionStatus == CompositionStatus.UNKNOWN
        val eyeLineOk = state.eyeLineStatus == EyeLineStatus.GOOD || state.eyeLineStatus == EyeLineStatus.UNKNOWN

        return if (cxOk && cyOk && fwOk && compStatusOk && eyeLineOk) {
            DomainQuality.PASS
        } else {
            DomainQuality.FAIL
        }
    }

    private fun evaluateCameraPerspective(state: SceneState): DomainQuality {
        if (!state.faceDetected) return DomainQuality.UNKNOWN

        return when (state.cameraHeightStatus) {
            CameraHeightStatus.TOO_LOW, CameraHeightStatus.TOO_HIGH -> {
                if (state.cameraHeightConfidence >= 0.60f) DomainQuality.FAIL else DomainQuality.UNKNOWN
            }
            CameraHeightStatus.LEVEL -> DomainQuality.PASS
            CameraHeightStatus.UNKNOWN -> DomainQuality.UNKNOWN
        }
    }

    private fun evaluateSubjectPresentation(state: SceneState): DomainQuality {
        if (!state.faceDetected) return DomainQuality.UNKNOWN

        val yawOk = state.headYaw?.let { abs(it) <= MAX_YAW_DEGREE } ?: true
        val pitchOk = state.headPitch?.let { abs(it) <= MAX_PITCH_DEGREE } ?: true
        val rollOk = state.headRoll?.let { abs(it) <= MAX_ROLL_DEGREE } ?: true
        val eyesOk = state.areEyesOpen != false
        val facingCameraOk = state.isFacingCamera != false
        val postureOk = state.isPostureGood != false
        val shouldersOk = state.isShouldersLevel != false

        return if (yawOk && pitchOk && rollOk && eyesOk && facingCameraOk && postureOk && shouldersOk) {
            DomainQuality.PASS
        } else {
            DomainQuality.FAIL
        }
    }

    private fun evaluateBackground(state: SceneState): DomainQuality {
        if (!state.faceDetected) return DomainQuality.UNKNOWN
        if (state.backgroundStatus == BackgroundStatus.UNKNOWN || state.isBackgroundClean == null) {
            return DomainQuality.UNKNOWN
        }

        return when (state.backgroundStatus) {
            BackgroundStatus.CLEAN, BackgroundStatus.ACCEPTABLE -> DomainQuality.PASS
            BackgroundStatus.BUSY, BackgroundStatus.TOO_DARK -> DomainQuality.FAIL
            BackgroundStatus.UNKNOWN -> DomainQuality.UNKNOWN
        }
    }

    private fun evaluateLighting(state: SceneState): DomainQuality {
        if (!state.faceDetected) return DomainQuality.UNKNOWN
        if (state.lightingStatus == LightingStatus.UNKNOWN || state.isLightingGood == null) {
            return DomainQuality.UNKNOWN
        }

        return when (state.lightingStatus) {
            LightingStatus.LIGHTING_GOOD -> DomainQuality.PASS
            LightingStatus.LIGHTING_FACE_DARK_BACKLIT, LightingStatus.LIGHTING_TOO_DARK, LightingStatus.LIGHTING_TOO_BRIGHT -> DomainQuality.FAIL
            LightingStatus.UNKNOWN -> DomainQuality.UNKNOWN
        }
    }

    private fun evaluateStability(state: SceneState): DomainQuality {
        return if (state.isStable && state.stabilityScore >= 0.50f) {
            DomainQuality.PASS
        } else {
            DomainQuality.FAIL
        }
    }

    fun reset() {
        consecutiveReadyFrames = 0
    }
}
