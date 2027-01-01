package com.frameguide.app

import com.frameguide.app.domain.*
import com.frameguide.app.engine.GuidanceController
import com.frameguide.app.vision.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * GuidanceStabilityTest
 *
 * Verifies:
 * 1. Background classification rules (Clean/Acceptable plain light walls, subject-relative spatial zone priorities, second person, unknown).
 * 2. Reaction/Expression classification rules (Neutral pass, natural smile pass, exaggerated smile fail).
 * 3. Guidance temporal stability and 1800ms lock state machine.
 */
class GuidanceStabilityTest {

    private lateinit var reactionAnalyzer: ReactionAnalyzer
    private lateinit var backgroundAnalyzer: BackgroundAnalyzer
    private lateinit var guidanceController: GuidanceController

    @Before
    fun setUp() {
        reactionAnalyzer = ReactionAnalyzer()
        backgroundAnalyzer = BackgroundAnalyzer()
        guidanceController = GuidanceController()
    }

    // ==========================================
    // 1. REACTION & EYES CLASSIFICATION TESTS
    // ==========================================

    @Test
    fun testNeutralExpressionPasses() {
        val result = reactionAnalyzer.analyze(leftEye = 0.90f, rightEye = 0.90f, smile = 0.10f)

        assertTrue("Neutral expression must pass", result.isReactionGood)
        assertEquals("Reaction state must be PROFESSIONAL_NEUTRAL", ReactionState.PROFESSIONAL_NEUTRAL, result.reactionState)
    }

    @Test
    fun testSmileIsIgnoredAndPasses() {
        val result1 = reactionAnalyzer.analyze(leftEye = 0.90f, rightEye = 0.90f, smile = 0.50f)
        val result2 = reactionAnalyzer.analyze(leftEye = 0.90f, rightEye = 0.90f, smile = 0.95f)

        assertTrue("Smile (50%) must pass", result1.isReactionGood)
        assertTrue("Smile (95%) must pass (expression is removed as a requirement)", result2.isReactionGood)
        assertNull("Guidance text for smile must be null", result2.guidanceText)
    }

    @Test
    fun testEyesClosedFails() {
        val result = reactionAnalyzer.analyze(leftEye = 0.10f, rightEye = 0.10f, smile = 0.20f)

        assertFalse("Eyes closed must fail", result.isReactionGood)
        assertEquals("Reaction state must be EYES_CLOSED", ReactionState.EYES_CLOSED, result.reactionState)
        assertEquals("Guidance text must be 'Open your eyes.'", "Open your eyes.", result.guidanceText)
    }

    @Test
    fun testVoiceIntentRecognition() {
        assertEquals(Mode.NORMAL_CAMERA, com.frameguide.app.engine.IntentRecognizer.recognizeIntent("normal camera"))
        assertEquals(Mode.NORMAL_CAMERA, com.frameguide.app.engine.IntentRecognizer.recognizeIntent("take a normal photo"))
        assertEquals(Mode.PROFESSIONAL_PROFILE, com.frameguide.app.engine.IntentRecognizer.recognizeIntent("professional photo"))
        assertEquals(Mode.PROFESSIONAL_PROFILE, com.frameguide.app.engine.IntentRecognizer.recognizeIntent("take a professional picture"))
        assertEquals(Mode.PROFESSIONAL_PROFILE, com.frameguide.app.engine.IntentRecognizer.recognizeIntent("LinkedIn profile picture"))
        assertNull(com.frameguide.app.engine.IntentRecognizer.recognizeIntent("I am a girl"))
        assertNull(com.frameguide.app.engine.IntentRecognizer.recognizeIntent("I am a boy"))
        assertNull(com.frameguide.app.engine.IntentRecognizer.recognizeIntent("photo"))
        assertNull(com.frameguide.app.engine.IntentRecognizer.recognizeIntent("camera"))
    }

    @Test
    fun testReadinessWeightsSumTo100Percent() {
        val sumWeights = CaptureReadinessCalculator.DOMAIN_WEIGHTS.values.sum()
        assertEquals("Readiness domain weights must sum to exactly 100%", 100f, sumWeights, 0.01f)
    }

    // ==========================================
    // 2. BACKGROUND CLASSIFICATION & SPATIAL ZONES
    // ==========================================

    @Test
    fun testInsufficientBackgroundDataReturnsUnknown() {
        val defaultResult = backgroundAnalyzer.defaultUnknown(coverage = 0.95f, reasonStr = "INSUFFICIENT_BACKGROUND")

        assertEquals("Status must be UNKNOWN when background data is insufficient", BackgroundStatus.UNKNOWN, defaultResult.status)
        assertNull("isBackgroundClean must be null for UNKNOWN background", defaultResult.isBackgroundClean)
        assertEquals("Confidence must be 0 for insufficient data", 0f, defaultResult.confidence, 0.01f)
    }

    @Test
    fun testSecondPersonTriggersBusy() {
        val engine = SceneRelationshipEngine()
        val state = SceneState(
            faceDetected = true,
            hasSecondaryPerson = true,
            bgConfidence = 0.90f
        )
        val relResult = engine.evaluate(state)

        assertEquals("Second person must evaluate to SECOND_PERSON status", SceneRelationshipStatus.SECOND_PERSON, relResult.status)
    }

    @Test
    fun testHeadAdjacentObjectTriggersDistracted() {
        val engine = SceneRelationshipEngine()
        val state = SceneState(
            faceDetected = true,
            bgConfidence = 0.85f,
            headAdjacentDistraction = 0.40f, // >= 0.32f threshold
            shoulderAdjacentDistraction = 0.10f,
            nearbyDistractionScore = 0.30f
        )
        val relResult = engine.evaluate(state)

        assertEquals("Head-adjacent distraction >= 0.32f must trigger DISTRACTED", SceneRelationshipStatus.DISTRACTED, relResult.status)
    }

    @Test
    fun testShoulderAdjacentObjectTriggersDistracted() {
        val engine = SceneRelationshipEngine()
        val state = SceneState(
            faceDetected = true,
            bgConfidence = 0.85f,
            headAdjacentDistraction = 0.10f,
            shoulderAdjacentDistraction = 0.40f, // >= 0.35f threshold
            nearbyDistractionScore = 0.30f
        )
        val relResult = engine.evaluate(state)

        assertEquals("Shoulder-adjacent distraction >= 0.35f must trigger DISTRACTED", SceneRelationshipStatus.DISTRACTED, relResult.status)
    }

    @Test
    fun testCalmPlainWallEvaluatesClean() {
        val engine = SceneRelationshipEngine()
        val state = SceneState(
            faceDetected = true,
            bgConfidence = 0.85f,
            headAdjacentDistraction = 0.05f,
            shoulderAdjacentDistraction = 0.05f,
            nearbyDistractionScore = 0.05f
        )
        val relResult = engine.evaluate(state)

        assertEquals("Calm plain wall must evaluate to CLEAN", SceneRelationshipStatus.CLEAN, relResult.status)
    }

    // ==========================================
    // 3. GUIDANCE TEMPORAL STABILITY & LOCK STATE MACHINE
    // ==========================================

    @Test
    fun testSingleFrameNoiseIsIgnored() {
        val readyState = createBaseSceneState()

        // Establish initial READY active state (5 frames)
        var initialGap: Gap? = null
        for (i in 1..5) {
            val (_, gap) = guidanceController.process(readyState)
            initialGap = gap
        }
        assertEquals("Initial guidance should be READY after 5 frames", GapType.READY, initialGap?.type)

        // Single-frame noise with head turned left
        val noiseState = readyState.copy(
            headYaw = 35f,
            smoothedYaw = 35f
        )
        val (state2, gap2) = guidanceController.process(noiseState)

        assertEquals("Single-frame noise must NOT change locked guidance", GapType.READY, gap2.type)
        assertEquals("Candidate gap should track candidate issue", GapType.HEAD_YAW_RIGHT, state2.guidanceCandidateGap)
        assertEquals("Candidate frame count should be 1", 1, state2.guidanceCandidateFrames)
    }

    @Test
    fun testCandidateConfirmationRequiresMultipleFrames() {
        val readyState = createBaseSceneState()

        // Establish initial READY active state (5 frames)
        for (i in 1..5) {
            guidanceController.process(readyState)
        }

        // Simulate head turned left for 2 consecutive frames (insufficient to switch from READY which needs 5 frames or HEAD_YAW_RIGHT which needs 3 frames)
        val headTurnedState = readyState.copy(
            headYaw = 35f,
            smoothedYaw = 35f
        )

        for (i in 1..2) {
            val (st, gap) = guidanceController.process(headTurnedState)
            assertEquals("Guidance must remain locked until candidate reaches required frames", GapType.READY, gap.type)
            assertEquals("Candidate frame count must increment", i, st.guidanceCandidateFrames)
        }
    }

    @Test
    fun testGuidanceLocksOnceConfirmed() {
        val readyState = createBaseSceneState()

        // Establish initial READY active state (5 frames)
        for (i in 1..5) {
            guidanceController.process(readyState)
        }

        val headTurnedState = readyState.copy(
            headYaw = 35f,
            smoothedYaw = 35f
        )

        // Run 4 frames to confirm HEAD_YAW_RIGHT candidate
        var lastGap: Gap? = null
        for (i in 1..4) {
            val (_, gap) = guidanceController.process(headTurnedState)
            lastGap = gap
        }

        assertEquals("Guidance must switch to HEAD_YAW_RIGHT once candidate is confirmed", GapType.HEAD_YAW_RIGHT, lastGap?.type)
    }

    @Test
    fun testIssueResolutionBypassesLockToReady() {
        val readyState = createBaseSceneState()

        // Establish initial READY active state (5 frames)
        for (i in 1..5) {
            guidanceController.process(readyState)
        }

        val headTurnedState = readyState.copy(
            headYaw = 35f,
            smoothedYaw = 35f
        )

        // Confirm head yaw issue (4 frames)
        for (i in 1..4) {
            guidanceController.process(headTurnedState)
        }

        // Now user centers head (issue resolved). Process EMA decay & hysteresis exit + FRAMES_READY (12 frames total) of centered head.
        var finalGap: Gap? = null
        for (i in 1..12) {
            val (_, gap) = guidanceController.process(readyState)
            finalGap = gap
        }

        assertEquals("Resolving issue must return guidance to READY", GapType.READY, finalGap?.type)
    }

    private fun createBaseSceneState(): SceneState {
        return SceneState(
            faceDetected = true,
            faceCenterX = 0.50f,
            faceCenterY = 0.40f,
            faceWidth = 0.32f,
            faceHeight = 0.40f,
            headYaw = 0f,
            headPitch = 0f,
            headRoll = 0f,
            areEyesOpen = true,
            isFacingCamera = true,
            isReactionGood = true,
            reactionState = ReactionState.PROFESSIONAL_NEUTRAL,
            cameraHeightStatus = CameraHeightStatus.LEVEL,
            cameraHeightConfidence = 0.90f,
            eyeLineStatus = EyeLineStatus.GOOD,
            compositionStatus = CompositionStatus.GOOD,
            isBackgroundClean = true,
            backgroundStatus = BackgroundStatus.CLEAN,
            bgConfidence = 0.90f,
            isLightingGood = true,
            lightingStatus = LightingStatus.LIGHTING_GOOD,
            lightingConfidence = 0.90f,
            isStable = true,
            sceneObservation = SceneObservation(
                subject = SubjectObservation.ONE_PRIMARY_SUBJECT,
                subjectCount = 1,
                subjectConfidence = 0.95f
            )
        )
    }
}
