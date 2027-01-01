package com.frameguide.app.engine

import com.frameguide.app.domain.Gap
import com.frameguide.app.domain.SceneState

class GapAnalyzer {

    private val guidanceController = GuidanceController()

    companion object {
        const val MIN_FACE_CENTER_X = GuidanceController.CX_MIN_ENTER
        const val MAX_FACE_CENTER_X = GuidanceController.CX_MAX_ENTER
        const val MIN_FACE_CENTER_Y = GuidanceController.CY_MIN_ENTER
        const val MAX_FACE_CENTER_Y = GuidanceController.CY_MAX_ENTER
        const val MIN_FACE_WIDTH = GuidanceController.FW_MIN_ENTER
        const val MAX_FACE_WIDTH = GuidanceController.FW_MAX_ENTER

        const val MAX_YAW_DEGREE = GuidanceController.YAW_ENTER
        const val MAX_PITCH_DEGREE = GuidanceController.PITCH_ENTER
        const val MAX_ROLL_DEGREE = GuidanceController.ROLL_ENTER

        const val STABILITY_FRAME_THRESHOLD = GuidanceController.FRAMES_GENERAL
    }

    fun analyze(state: SceneState): Gap {
        return guidanceController.process(state).second
    }

    fun analyzeWithState(state: SceneState): Pair<SceneState, Gap> {
        return guidanceController.process(state)
    }

    fun reset() {
        guidanceController.reset()
    }
}
