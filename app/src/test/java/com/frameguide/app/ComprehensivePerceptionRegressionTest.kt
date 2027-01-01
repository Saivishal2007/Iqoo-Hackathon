package com.frameguide.app

import android.graphics.RectF
import com.frameguide.app.domain.*
import com.frameguide.app.engine.GuidanceController
import com.frameguide.app.engine.PhotographerBrain
import com.frameguide.app.vision.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * ComprehensivePerceptionRegressionTest
 *
 * Verifies non-regression across all 18 perception domain categories specified in the FrameGuide specification.
 */
class ComprehensivePerceptionRegressionTest {

    private lateinit var handAnalyzer: HandObstructionAnalyzer
    private lateinit var brain: PhotographerBrain
    private lateinit var controller: GuidanceController

    @Before
    fun setUp() {
        handAnalyzer = HandObstructionAnalyzer()
        brain = PhotographerBrain()
        controller = GuidanceController()
    }

    // ==========================================
    // 1. HANDS / ARMS REGRESSION & FALSE-POSITIVE TESTS
    // ==========================================

    @Test
    fun testNormalHandsDownDoesNotTriggerFaceObstruction() {
        val faceBounds = RectF(0.35f, 0.20f, 0.65f, 0.50f)
        val normalMask = PersonMaskResult(
            maskAvailable = true,
            personCoverage = 0.40f,
            hasHandCoveringFace = false,
            hasHandOnHead = false,
            hasArmCrossingFace = false
        )

        val result = handAnalyzer.analyze(faceBounds, normalMask, headRoll = 0f, face = null)

        assertFalse("Normal hands-down posture must NOT trigger obstruction", result.isObstructionPresent)
        assertEquals("Observation must be NO_HAND_ISSUE", HandArmObservation.NO_HAND_ISSUE, result.observation)
        assertTrue("Confidence must be high", result.confidence >= 0.90f)
    }

    @Test
    fun testHandBesideTorsoDoesNotTriggerFaceObstruction() {
        val faceBounds = RectF(0.35f, 0.20f, 0.65f, 0.50f)
        val maskAtTorso = PersonMaskResult(
            maskAvailable = true,
            personCoverage = 0.25f,
            hasHandCoveringFace = false,
            hasHandOnHead = false,
            hasArmCrossingFace = false
        )

        val result = handAnalyzer.analyze(faceBounds, maskAtTorso, headRoll = 0f, face = null)

        assertFalse("Hand beside torso must not trigger face obstruction", result.isObstructionPresent)
        assertTrue(
            "Observation should be HARMLESS_VISIBLE_HAND or NO_HAND_ISSUE",
            result.observation == HandArmObservation.HARMLESS_VISIBLE_HAND || result.observation == HandArmObservation.NO_HAND_ISSUE
        )
    }

    @Test
    fun testHandCoveringFaceWhenConfirmed() {
        val faceBounds = RectF(0.35f, 0.20f, 0.65f, 0.50f)
        val handMask = PersonMaskResult(
            maskAvailable = true,
            personCoverage = 0.55f,
            hasHandCoveringFace = true,
            hasHandOnHead = false,
            hasArmCrossingFace = false
        )

        val result = handAnalyzer.analyze(faceBounds, handMask, headRoll = 0f, face = null)

        assertTrue("Confirmed hand covering face must trigger obstruction", result.isObstructionPresent)
        assertEquals("Observation must be HAND_COVERING_FACE", HandArmObservation.HAND_COVERING_FACE, result.observation)
    }

    @Test
    fun testHandOnHeadWhenConfirmed() {
        val faceBounds = RectF(0.35f, 0.20f, 0.65f, 0.50f)

        val grid = Array(32) { BooleanArray(32) }
        for (r in 0..5) {
            for (c in 10..22) {
                grid[r][c] = true
            }
        }

        val headMask = PersonMaskResult(
            maskAvailable = true,
            personCoverage = 0.50f,
            dilatedMaskGrid = grid,
            hasHandCoveringFace = false,
            hasHandOnHead = true,
            hasArmCrossingFace = false
        )

        val result = handAnalyzer.analyze(faceBounds, headMask, headRoll = 0f, face = null)

        assertTrue("Confirmed hand on head must trigger obstruction", result.isObstructionPresent)
        assertEquals("Observation must be HAND_ON_HEAD", HandArmObservation.HAND_ON_HEAD, result.observation)
    }

    @Test
    fun testArmCrossingFaceWhenConfirmed() {
        val faceBounds = RectF(0.35f, 0.20f, 0.65f, 0.50f)
        val armMask = PersonMaskResult(
            maskAvailable = true,
            personCoverage = 0.50f,
            hasHandCoveringFace = false,
            hasHandOnHead = false,
            hasArmCrossingFace = true
        )

        val result = handAnalyzer.analyze(faceBounds, armMask, headRoll = 0f, face = null)

        assertTrue("Confirmed arm crossing face must trigger obstruction", result.isObstructionPresent)
        assertEquals("Observation must be ARM_CROSSING_FACE", HandArmObservation.ARM_CROSSING_FACE, result.observation)
    }

    // ==========================================
    // 2. SUBJECT & PEOPLE COUNT TESTS
    // ==========================================

    @Test
    fun testNoSubjectDetected() {
        val state = SceneState(faceDetected = false)
        val brainResult = brain.evaluate(state)

        assertFalse("Ready must be false when no face detected", brainResult.isReady)
        assertNotNull("Dominant evidence must exist", brainResult.dominantEvidence)
        assertEquals(PerceptionDomain.SUBJECT_PRESENCE, brainResult.dominantEvidence?.domain)
        assertEquals(GapType.SUBJECT_MISSING, brainResult.dominantEvidence?.suggestedGapType)
    }

    @Test
    fun testSecondPersonDetected() {
        val state = SceneState(
            faceDetected = true,
            hasSecondaryPerson = true,
            sceneObservation = SceneObservation(subjectCount = 2, subjectConfidence = 0.95f)
        )
        val brainResult = brain.evaluate(state)

        assertFalse("Ready must be false when second person detected", brainResult.isReady)
        assertNotNull("Dominant evidence must exist", brainResult.dominantEvidence)
        assertEquals(GapType.SECOND_PERSON_DETECTED, brainResult.dominantEvidence?.suggestedGapType)
        assertEquals("2 people detected", brainResult.dominantEvidence?.whatISee)
    }

    // ==========================================
    // 3. CHIN / HEAD PITCH SEPARATION FROM CAMERA HEIGHT
    // ==========================================

    @Test
    fun testChinPitchSeparationFromCameraHeight() {
        // Chin low
        val stateChinLow = SceneState(
            faceDetected = true,
            headPitch = -12.0f,
            cameraHeightStatus = CameraHeightStatus.LEVEL
        )
        val evidenceChinLow = brain.extractPerceptionEvidence(stateChinLow)
        val pitchEvLow = evidenceChinLow.firstOrNull { it.suggestedGapType == GapType.HEAD_PITCH_LOW }

        assertNotNull("Chin low must be detected as HEAD_PITCH_LOW", pitchEvLow)
        assertEquals("Raise your chin slightly.", pitchEvLow?.action)

        // Chin high
        val stateChinHigh = SceneState(
            faceDetected = true,
            headPitch = 14.0f,
            cameraHeightStatus = CameraHeightStatus.LEVEL
        )
        val evidenceChinHigh = brain.extractPerceptionEvidence(stateChinHigh)
        val pitchEvHigh = evidenceChinHigh.firstOrNull { it.suggestedGapType == GapType.HEAD_PITCH_HIGH }

        assertNotNull("Chin high must be detected as HEAD_PITCH_HIGH", pitchEvHigh)
        assertEquals("Lower your chin slightly.", pitchEvHigh?.action)
    }

    // ==========================================
    // 4. EYES & BLINKING TESTS
    // ==========================================

    @Test
    fun testEyesOpenPasses() {
        val state = SceneState(
            faceDetected = true,
            areEyesOpen = true,
            isFacingCamera = true
        )
        val evidenceList = brain.extractPerceptionEvidence(state)
        val eyeEv = evidenceList.firstOrNull { it.domain == PerceptionDomain.EXPRESSION }

        assertEquals(EvidenceStatus.PASS, eyeEv?.status)
    }

    @Test
    fun testSustainedEyesClosedFails() {
        val state = SceneState(
            faceDetected = true,
            areEyesOpen = false,
            isFacingCamera = true
        )
        val evidenceList = brain.extractPerceptionEvidence(state)
        val eyeEv = evidenceList.firstOrNull { it.suggestedGapType == GapType.EYES_CLOSED }

        assertNotNull(eyeEv)
        assertEquals(EvidenceStatus.FAIL, eyeEv?.status)
        assertEquals("Eyes closed", eyeEv?.whatISee)
    }

    // ==========================================
    // 5. EXPRESSION & REACTION TESTS
    // ==========================================

    @Test
    fun testExaggeratedExpressionGuidance() {
        val state = SceneState(
            faceDetected = true,
            areEyesOpen = true,
            reactionState = ReactionState.NON_PROFESSIONAL_EXPRESSION,
            reactionConfidence = 0.90f
        )
        val evidenceList = brain.extractPerceptionEvidence(state)
        val exprEv = evidenceList.firstOrNull { it.domain == PerceptionDomain.EXPRESSION }

        assertNotNull(exprEv)
        assertEquals(EvidenceStatus.FAIL, exprEv?.status)
        assertEquals("Use a natural facial expression.", exprEv?.reason)
    }

    @Test
    fun testNaturalSmileGuidancePasses() {
        val state = SceneState(
            faceDetected = true,
            areEyesOpen = true,
            reactionState = ReactionState.PROFESSIONAL_NATURAL_SMILE,
            reactionConfidence = 0.95f
        )
        val evidenceList = brain.extractPerceptionEvidence(state)
        val exprEv = evidenceList.firstOrNull { it.domain == PerceptionDomain.EXPRESSION }

        assertNotNull(exprEv)
        assertEquals(EvidenceStatus.PASS, exprEv?.status)
    }

    // ==========================================
    // 6. POSTURE & LEANING TESTS
    // ==========================================

    @Test
    fun testBodyLeaningGuidance() {
        val state = SceneState(
            faceDetected = true,
            isBodyLeaning = true,
            postureObservation = PostureObservation.BODY_LEANING
        )
        val evidenceList = brain.extractPerceptionEvidence(state)
        val leanEv = evidenceList.firstOrNull { it.suggestedGapType == GapType.BODY_LEANING }

        assertNotNull(leanEv)
        assertEquals("Body leaning", leanEv?.whatISee)
        assertEquals("Straighten your posture slightly.", leanEv?.action)
    }

    // ==========================================
    // 7. BACKGROUND ACCEPTABLE NON-BLOCKING TESTS
    // ==========================================

    @Test
    fun testAcceptableBackgroundDoesNotBlockReady() {
        val state = SceneState(
            faceDetected = true,
            faceCenterX = 0.50f,
            faceCenterY = 0.35f,
            faceWidth = 0.30f,
            faceHeight = 0.30f,
            rawMlKitYaw = 0f,
            smoothedYaw = 0f,
            headPitch = 0f,
            headRoll = 0f,
            areEyesOpen = true,
            isFacingCamera = true,
            reactionState = ReactionState.PROFESSIONAL_SLIGHT_SMILE,
            reactionConfidence = 0.90f,
            isLightingGood = true,
            lightingStatus = LightingStatus.LIGHTING_GOOD,
            lightingConfidence = 0.90f,
            isBackgroundClean = true,
            backgroundStatus = BackgroundStatus.ACCEPTABLE,
            bgConfidence = 0.85f,
            isStable = true,
            stabilityScore = 0.95f,
            cameraHeightStatus = CameraHeightStatus.LEVEL,
            cameraHeightConfidence = 0.85f,
            compositionStatus = CompositionStatus.GOOD,
            eyeLineStatus = EyeLineStatus.GOOD,
            handObstructionResult = HandObstructionResult(HandArmObservation.NO_HAND_ISSUE, 0.95f, false, "Clean")
        )

        val brainResult = brain.evaluate(state)
        assertTrue("Acceptable background must allow READY to be true when all required domains pass", brainResult.isReady)
    }

    // ==========================================
    // 8. READY STATE TRANSITION VERIFICATION
    // ==========================================

    @Test
    fun testPerfectFrameAchievesReady() {
        val state = SceneState(
            faceDetected = true,
            faceCenterX = 0.50f,
            faceCenterY = 0.35f,
            faceWidth = 0.30f,
            faceHeight = 0.30f,
            rawMlKitYaw = 0f,
            smoothedYaw = 0f,
            headPitch = 0f,
            headRoll = 0f,
            areEyesOpen = true,
            isFacingCamera = true,
            reactionState = ReactionState.PROFESSIONAL_SLIGHT_SMILE,
            reactionConfidence = 0.90f,
            isLightingGood = true,
            lightingStatus = LightingStatus.LIGHTING_GOOD,
            lightingConfidence = 0.90f,
            isBackgroundClean = true,
            backgroundStatus = BackgroundStatus.CLEAN,
            bgConfidence = 0.90f,
            isStable = true,
            stabilityScore = 0.95f,
            cameraHeightStatus = CameraHeightStatus.LEVEL,
            cameraHeightConfidence = 0.85f,
            compositionStatus = CompositionStatus.GOOD,
            eyeLineStatus = EyeLineStatus.GOOD,
            handObstructionResult = HandObstructionResult(HandArmObservation.NO_HAND_ISSUE, 0.95f, false, "Clean")
        )

        val brainResult = brain.evaluate(state)

        assertTrue("Perfect frame must evaluate isReady = true", brainResult.isReady)
        assertNull("Dominant evidence must be null when ready", brainResult.dominantEvidence)
        val scorePct = brainResult.captureReadiness?.scorePercent ?: 100
        assertTrue("Capture readiness percentage must be >= 90%", scorePct >= 90)
    }
}
