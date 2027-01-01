package com.frameguide.app.engine

import com.frameguide.app.domain.Gap
import com.frameguide.app.domain.GapType

class ReadyEvaluator(
    private val requiredStableMs: Long = 800L
) {
    private var readyStartTimeMs: Long? = null

    fun evaluate(
        gap: Gap,
        isBrainReady: Boolean = true,
        currentTimeMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (gap.type == GapType.READY && isBrainReady) {
            val startTime = readyStartTimeMs ?: currentTimeMs.also { readyStartTimeMs = it }
            return (currentTimeMs - startTime) >= requiredStableMs
        } else {
            readyStartTimeMs = null
            return false
        }
    }

    fun reset() {
        readyStartTimeMs = null
    }
}
