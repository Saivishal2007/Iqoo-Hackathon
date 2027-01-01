package com.frameguide.app.vision

enum class PhysicalHeadDirection {
    CENTER,
    LEFT,
    RIGHT
}

enum class CorrectiveHeadDirection {
    NONE,
    TURN_LEFT,
    TURN_RIGHT
}

data class HeadPoseInterpretation(
    val rawMlKitYaw: Float,
    val smoothedYaw: Float,
    val physicalHeadDirection: PhysicalHeadDirection,
    val correctiveHeadDirection: CorrectiveHeadDirection,
    val finalGuidanceInstruction: String
)

object HeadPoseMapper {
    const val YAW_THRESHOLD_DEGREE = 12.0f

    /**
     * Pure mapping function for ML Kit headEulerAngleY on Front Camera preview.
     *
     * TRUTH TABLE (Front Camera Selfie Preview):
     * Physical Head Turn  | ML Kit rawYaw | Physical Head Dir | Corrective Dir  | Final Guidance Instruction
     * --------------------|---------------|-------------------|-----------------|----------------------------------
     * Turn Head RIGHT     | +12° to +45°  | RIGHT             | TURN_LEFT       | "Turn your face slightly left."
     * Turn Head LEFT      | -12° to -45°  | LEFT              | TURN_RIGHT      | "Turn your face slightly right."
     * Frontal Face        | -12° to +12°  | CENTER            | NONE            | "NONE"
     */
    fun interpretHeadPose(
        rawYaw: Float,
        smoothedYaw: Float,
        isFrontCamera: Boolean = true,
        threshold: Float = YAW_THRESHOLD_DEGREE
    ): HeadPoseInterpretation {
        val effectiveYaw = if (isFrontCamera) smoothedYaw else -smoothedYaw

        val physicalDir = when {
            effectiveYaw > threshold -> PhysicalHeadDirection.RIGHT
            effectiveYaw < -threshold -> PhysicalHeadDirection.LEFT
            else -> PhysicalHeadDirection.CENTER
        }

        val (correctiveDir, instruction) = when (physicalDir) {
            PhysicalHeadDirection.RIGHT -> CorrectiveHeadDirection.TURN_LEFT to "Turn your head slightly left."
            PhysicalHeadDirection.LEFT -> CorrectiveHeadDirection.TURN_RIGHT to "Turn your head slightly right."
            PhysicalHeadDirection.CENTER -> CorrectiveHeadDirection.NONE to "NONE"
        }

        return HeadPoseInterpretation(
            rawMlKitYaw = rawYaw,
            smoothedYaw = smoothedYaw,
            physicalHeadDirection = physicalDir,
            correctiveHeadDirection = correctiveDir,
            finalGuidanceInstruction = instruction
        )
    }
}
