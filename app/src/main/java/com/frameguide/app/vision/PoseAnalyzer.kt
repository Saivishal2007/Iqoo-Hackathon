package com.frameguide.app.vision

import com.frameguide.app.domain.CameraHeightStatus
import com.frameguide.app.domain.PostureObservation
import kotlin.math.abs

data class PoseResult(
    val postureAvailable: Boolean,
    val isPostureGood: Boolean?,
    val isShouldersLevel: Boolean?,
    val isBodyLeaning: Boolean = false,
    val postureObservation: PostureObservation = PostureObservation.UNKNOWN,
    val cameraHeightStatus: CameraHeightStatus = CameraHeightStatus.UNKNOWN,
    val cameraHeightConfidence: Float = 0.0f
)

class PoseAnalyzer {

    fun analyze(
        faceCenterY: Float,
        faceWidth: Float,
        headRoll: Float?,
        headPitch: Float? = null,
        eyeLineY: Float? = null
    ): PoseResult {
        if (headRoll == null) {
            return PoseResult(
                postureAvailable = false,
                isPostureGood = null,
                isShouldersLevel = null,
                isBodyLeaning = false,
                postureObservation = PostureObservation.UNKNOWN,
                cameraHeightStatus = CameraHeightStatus.UNKNOWN,
                cameraHeightConfidence = 0.0f
            )
        }

        val absRoll = abs(headRoll)
        val shouldersLevel = absRoll <= 8.0f
        val isLeaning = absRoll > 9.5f
        val isSlouching = faceCenterY > 0.58f && faceWidth > 0.40f
        val postureGood = !isSlouching && !isLeaning && shouldersLevel

        val obs = when {
            isLeaning -> PostureObservation.BODY_LEANING
            !shouldersLevel -> PostureObservation.SHOULDERS_UNEVEN
            else -> PostureObservation.UPRIGHT
        }

        // Monocular single-camera 2D face landmarks cannot reliably distinguish camera height/angle
        // from independent head pitch tilt. Truthfully represent camera height as UNKNOWN (0.0f confidence)
        // rather than making unsupported claims. Head pitch is guided separately via HEAD_ORIENTATION
        // ("Raise/lower chin"), and eye line position is guided via EYE_LINE ("Raise/lower phone").
        val cameraHeightStatus = CameraHeightStatus.UNKNOWN
        val cameraHeightConfidence = 0.0f

        return PoseResult(
            postureAvailable = true,
            isPostureGood = postureGood,
            isShouldersLevel = shouldersLevel,
            isBodyLeaning = isLeaning,
            postureObservation = obs,
            cameraHeightStatus = cameraHeightStatus,
            cameraHeightConfidence = cameraHeightConfidence
        )
    }
}
