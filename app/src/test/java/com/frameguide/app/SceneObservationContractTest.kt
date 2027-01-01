package com.frameguide.app

import com.frameguide.app.domain.*
import com.frameguide.app.engine.GapAnalyzer
import com.frameguide.app.engine.GuidanceController
import com.frameguide.app.engine.PhotographerBrain
import com.frameguide.app.vision.BackgroundStatus
import com.frameguide.app.vision.HandObstructionResult
import com.frameguide.app.vision.ReactionState
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class SceneObservationContractTest {

    private lateinit var brain: PhotographerBrain
    private lateinit var gapAnalyzer: GapAnalyzer

    @Before
    fun setUp() {
        brain = PhotographerBrain()
        gapAnalyzer = GapAnalyzer()
    }

    private fun buildIdealState(): SceneState {
        val baseObs = SceneObservation(
            subject = SubjectObservation.ONE_PRIMARY_SUBJECT,
            subjectCount = 1,
            subjectConfidence = 0.95f,
            handArm = HandArmObservation.NO_HAND_ISSUE,
            handArmConfidence = 0.90f,
            posture = PostureObservation.UPRIGHT,
            postureConfidence = 0.90f,
            headPose = HeadPoseObservation.FACING_FORWARD,
            headPoseConfidence = 0.90f,
            eyes = EyeObservation.EYES_OPEN,
            eyesConfidence = 0.95f,
            expression = ExpressionObservation.NEUTRAL_NATURAL,
            expressionConfidence = 0.90f,
            background = BackgroundObservation.CLEAN,
            backgroundConfidence = 0.90f,
            composition = CompositionObservation.BALANCED,
            compositionConfidence = 0.90f,
            cameraPosition = CameraPositionObservation.LEVEL,
            cameraPositionConfidence = 0.90f,
            lighting = LightingObservation.BALANCED,
            lightingConfidence = 0.90f,
            stability = StabilityObservation.STABLE,
            stabilityConfidence = 0.90f
        )

        return SceneState(
            faceDetected = true,
            faceCenterX = 0.50f,
            faceCenterY = 0.40f,
            faceWidth = 0.32f,
            faceHeight = 0.40f,
            faceTop = 0.20f,
            estimatedHeadTop = 0.06f,
            headroomEstimate = 0.06f,
            shoulderVisibility = true,
            compositionStatus = CompositionStatus.GOOD,
            eyeLineY = 0.34f,
            eyeLineStatus = EyeLineStatus.GOOD,
            headYaw = 0f,
            headPitch = 0f,
            headRoll = 0f,
            smoothedYaw = 0f,
            areEyesOpen = true,
            isFacingCamera = true,
            isPostureGood = true,
            isShouldersLevel = true,
            reactionState = ReactionState.PROFESSIONAL_SLIGHT_SMILE,
            reactionConfidence = 0.90f,
            isReactionGood = true,
            cameraHeightStatus = CameraHeightStatus.LEVEL,
            cameraHeightConfidence = 0.90f,
            backgroundStatus = BackgroundStatus.CLEAN,
            bgConfidence = 0.90f,
            isBackgroundClean = true,
            isLightingGood = true,
            lightingConfidence = 0.90f,
            isStable = true,
            sceneObservation = baseObs
        )
    }

    private fun process5Frames(state: SceneState): Pair<SceneState, Gap> {
        gapAnalyzer.analyzeWithState(state)
        gapAnalyzer.analyzeWithState(state)
        gapAnalyzer.analyzeWithState(state)
        gapAnalyzer.analyzeWithState(state)
        return gapAnalyzer.analyzeWithState(state)
    }

    @Test
    fun test1_OnePersonPass() {
        val state = buildIdealState()
        val result = brain.evaluate(state)
        assertTrue(result.isReady)
        assertNull(result.dominantEvidence)
        assertEquals(100, result.captureReadiness?.scorePercent)
    }

    @Test
    fun test2_TwoPeopleDetected() {
        val state = buildIdealState().copy(
            hasSecondaryPerson = true,
            sceneObservation = buildIdealState().sceneObservation.copy(
                subject = SubjectObservation.SECOND_PERSON_DETECTED,
                subjectCount = 2
            )
        )
        val result = brain.evaluate(state)
        assertFalse(result.isReady)
        val dom = result.dominantEvidence
        assertNotNull(dom)
        assertEquals(PerceptionDomain.SUBJECT_PRESENCE, dom?.domain)
        assertEquals("2 people detected", dom?.whatISee)
        assertEquals("Professional profile photos should have one primary subject.", dom?.whyItMatters)
        assertEquals("Ask the other person to step out.", dom?.action)

        val (_, gap) = process5Frames(state)
        assertEquals(GapType.SECOND_PERSON_DETECTED, gap.type)
        assertEquals("2 people detected", gap.whatISee)
        assertEquals("Professional profile photos should have one primary subject.", gap.whyItMatters)
        assertEquals("Ask the other person to step out.", gap.instruction)
    }

    @Test
    fun test3_LowConfidenceSecondPersonUncertain() {
        val state = buildIdealState().copy(
            hasSecondaryPerson = false,
            bgConfidence = 0.30f,
            sceneObservation = buildIdealState().sceneObservation.copy(
                subject = SubjectObservation.ONE_PRIMARY_SUBJECT,
                subjectCount = 1
            )
        )
        val result = brain.evaluate(state)
        assertFalse(result.isReady)
        assertNull(result.dominantEvidence)
    }

    @Test
    fun test4_HandOnHeadObstruction() {
        val handRes = HandObstructionResult(
            observation = HandArmObservation.HAND_ON_HEAD,
            confidence = 0.88f,
            isObstructionPresent = true,
            reason = "Hand resting on head."
        )
        val state = buildIdealState().copy(
            handObstructionResult = handRes,
            sceneObservation = buildIdealState().sceneObservation.copy(
                handArm = HandArmObservation.HAND_ON_HEAD
            )
        )
        val result = brain.evaluate(state)
        assertFalse(result.isReady)
        val dom = result.dominantEvidence
        assertNotNull(dom)
        assertEquals("Hand on head", dom?.whatISee)
        assertEquals("Your hand is interfering with the head area.", dom?.whyItMatters)
        assertEquals("Move your hand away from your head.", dom?.action)
    }

    @Test
    fun test5_HandCoveringFaceObstruction() {
        val handRes = HandObstructionResult(
            observation = HandArmObservation.HAND_COVERING_FACE,
            confidence = 0.92f,
            isObstructionPresent = true,
            reason = "Hand covering face."
        )
        val state = buildIdealState().copy(
            handObstructionResult = handRes,
            sceneObservation = buildIdealState().sceneObservation.copy(
                handArm = HandArmObservation.HAND_COVERING_FACE
            )
        )
        val result = brain.evaluate(state)
        assertFalse(result.isReady)
        val dom = result.dominantEvidence
        assertNotNull(dom)
        assertEquals("Face partially blocked", dom?.whatISee)
        assertEquals("Your face needs to remain clearly visible.", dom?.whyItMatters)
        assertEquals("Move your hand away from your face.", dom?.action)
    }

    @Test
    fun test6_HarmlessVisibleHandPass() {
        val handRes = HandObstructionResult(
            observation = HandArmObservation.HARMLESS_VISIBLE_HAND,
            confidence = 0.85f,
            isObstructionPresent = false,
            reason = "Hand visible near side."
        )
        val state = buildIdealState().copy(
            handObstructionResult = handRes,
            sceneObservation = buildIdealState().sceneObservation.copy(
                handArm = HandArmObservation.HARMLESS_VISIBLE_HAND
            )
        )
        val result = brain.evaluate(state)
        assertTrue(result.isReady)
    }

    @Test
    fun test7_ArmCrossingFaceObstruction() {
        val handRes = HandObstructionResult(
            observation = HandArmObservation.ARM_CROSSING_FACE,
            confidence = 0.90f,
            isObstructionPresent = true,
            reason = "Arm crossing face."
        )
        val state = buildIdealState().copy(
            handObstructionResult = handRes,
            sceneObservation = buildIdealState().sceneObservation.copy(
                handArm = HandArmObservation.ARM_CROSSING_FACE
            )
        )
        val result = brain.evaluate(state)
        assertFalse(result.isReady)
        val dom = result.dominantEvidence
        assertNotNull(dom)
        assertEquals("Arm crossing face", dom?.whatISee)
        assertEquals("Your arm is blocking the main subject.", dom?.whyItMatters)
        assertEquals("Move your arm away from your face.", dom?.action)
    }

    @Test
    fun test8_BodyLeaningPostureWarning() {
        val state = buildIdealState().copy(
            headRoll = 11.0f,
            isPostureGood = false,
            isBodyLeaning = true,
            postureObservation = PostureObservation.BODY_LEANING,
            sceneObservation = buildIdealState().sceneObservation.copy(
                posture = PostureObservation.BODY_LEANING
            )
        )
        val result = brain.evaluate(state)
        assertFalse(result.isReady)
        val dom = result.dominantEvidence
        assertNotNull(dom)
        assertEquals("Body leaning", dom?.whatISee)
        assertEquals("Your posture is noticeably tilted.", dom?.whyItMatters)
        assertEquals("Straighten your posture slightly.", dom?.action)
    }

    @Test
    fun test9_ShouldersUneven() {
        val state = buildIdealState().copy(
            headRoll = 9.0f,
            isShouldersLevel = false,
            isPostureGood = false,
            postureObservation = PostureObservation.SHOULDERS_UNEVEN,
            sceneObservation = buildIdealState().sceneObservation.copy(
                posture = PostureObservation.SHOULDERS_UNEVEN
            )
        )
        val result = brain.evaluate(state)
        assertFalse(result.isReady)
    }

    @Test
    fun test10_HeadTurnedCorrectDirection() {
        // Physically turned right -> userVisibleYaw = 16f
        val stateRight = buildIdealState().copy(
            headYaw = 16f,
            smoothedYaw = 16f,
            userVisibleYaw = 16f,
            rawMlKitYaw = 16f
        )
        val resultRight = brain.evaluate(stateRight)
        assertFalse(resultRight.isReady)
        val domRight = resultRight.dominantEvidence
        assertNotNull(domRight)
        assertEquals("Face turned away", domRight?.whatISee)
        assertEquals("Turn your head slightly left.", domRight?.action)

        // Physically turned left -> userVisibleYaw = -16f
        val stateLeft = buildIdealState().copy(
            headYaw = -16f,
            smoothedYaw = -16f,
            userVisibleYaw = -16f,
            rawMlKitYaw = -16f
        )
        val resultLeft = brain.evaluate(stateLeft)
        assertFalse(resultLeft.isReady)
        val domLeft = resultLeft.dominantEvidence
        assertNotNull(domLeft)
        assertEquals("Face turned away", domLeft?.whatISee)
        assertEquals("Turn your head slightly right.", domLeft?.action)
    }

    @Test
    fun test11_EyesClosedWarning() {
        val state = buildIdealState().copy(areEyesOpen = false)
        val result = brain.evaluate(state)
        assertFalse(result.isReady)
        val dom = result.dominantEvidence
        assertNotNull(dom)
        assertEquals("Eyes closed", dom?.whatISee)
        assertEquals("Your eyes need to be visible.", dom?.whyItMatters)
        assertEquals("Open your eyes and look at the camera.", dom?.action)
    }

    @Test
    fun test12_NormalBlinkFiltered() {
        val ideal = buildIdealState()
        gapAnalyzer.analyzeWithState(ideal)
        gapAnalyzer.analyzeWithState(ideal)
        gapAnalyzer.analyzeWithState(ideal)
        gapAnalyzer.analyzeWithState(ideal)
        val (state1, gap1) = gapAnalyzer.analyzeWithState(ideal)
        assertEquals(GapType.READY, gap1.type)

        // Single frame eyes closed
        val blinkState = ideal.copy(areEyesOpen = false)
        val (_, gap2) = gapAnalyzer.analyzeWithState(blinkState)
        // 1 frame is insufficient for temporal confirmation -> remains READY
        assertEquals(GapType.READY, gap2.type)
    }

    @Test
    fun test13_LookingAwayWarning() {
        val state = buildIdealState().copy(isFacingCamera = false)
        val result = brain.evaluate(state)
        assertFalse(result.isReady)
        val dom = result.dominantEvidence
        assertNotNull(dom)
        assertEquals("Looking away", dom?.whatISee)
        assertEquals("Professional profile photos should face the camera.", dom?.whyItMatters)
        assertEquals("Look directly at the camera.", dom?.action)
    }

    @Test
    fun test14_ExaggeratedExpressionWarning() {
        val state = buildIdealState().copy(
            reactionState = ReactionState.NON_PROFESSIONAL_EXPRESSION,
            reactionConfidence = 0.90f,
            isReactionGood = false
        )
        val result = brain.evaluate(state)
        assertFalse(result.isReady)
        val dom = result.dominantEvidence
        assertNotNull(dom)
        assertEquals("Use a natural facial expression.", dom?.reason)
    }

    @Test
    fun test15_CleanBackgroundPass() {
        val state = buildIdealState().copy(backgroundStatus = BackgroundStatus.CLEAN)
        val result = brain.evaluate(state)
        assertTrue(result.isReady)
    }

    @Test
    fun test16_AcceptableBackgroundPass() {
        val state = buildIdealState().copy(
            backgroundStatus = BackgroundStatus.ACCEPTABLE,
            isBackgroundClean = true
        )
        val result = brain.evaluate(state)
        assertTrue(result.isReady)
    }

    @Test
    fun test17_RealDistractingObjectNearHead() {
        val relRes = SceneRelationshipResult(
            status = SceneRelationshipStatus.DISTRACTED,
            confidence = 0.85f,
            subjectRelativeDistractionScore = 0.40f,
            evidenceList = listOf(
                SceneRelationshipEvidence(
                    region = DistractionRegion.HEAD_ADJACENT,
                    type = DistractionType.STRONG_EDGE,
                    severity = RelationshipSeverity.HIGH,
                    status = EvidenceStatus.FAIL,
                    confidence = 0.85f,
                    reason = "Object distraction detected immediately adjacent to your head."
                )
            )
        )
        val state = buildIdealState().copy(
            backgroundStatus = BackgroundStatus.BUSY,
            sceneRelationshipResult = relRes
        )
        val result = brain.evaluate(state)
        assertFalse(result.isReady)
        val dom = result.dominantEvidence
        assertNotNull(dom)
        assertEquals(PerceptionDomain.BACKGROUND, dom?.domain)
        assertEquals("Move to a simpler background.", dom?.reason)
    }

    @Test
    fun test18_SecondaryPersonWarningNotGenericBg() {
        val state = buildIdealState().copy(
            hasSecondaryPerson = true,
            sceneObservation = buildIdealState().sceneObservation.copy(
                subject = SubjectObservation.SECOND_PERSON_DETECTED,
                subjectCount = 2
            )
        )
        val result = brain.evaluate(state)
        assertFalse(result.isReady)
        val dom = result.dominantEvidence
        assertNotNull(dom)
        assertEquals("2 people detected", dom?.whatISee)
        assertEquals("Professional profile photos should have one primary subject.", dom?.whyItMatters)
        assertEquals("Ask the other person to step out.", dom?.action)
    }

    @Test
    fun test19_MultipleSimultaneousIssuesOneDominantAction() {
        // Face turned + 2 people + hand on head
        val handRes = HandObstructionResult(
            observation = HandArmObservation.HAND_ON_HEAD,
            confidence = 0.90f,
            isObstructionPresent = true,
            reason = "Hand on head."
        )
        val state = buildIdealState().copy(
            hasSecondaryPerson = true,
            headYaw = 16f,
            smoothedYaw = 16f,
            userVisibleYaw = 16f,
            handObstructionResult = handRes
        )
        val result = brain.evaluate(state)
        assertFalse(result.isReady)
        // PhotographerBrain picks EXACTLY ONE dominant evidence based on priority score
        assertNotNull(result.dominantEvidence)
        assertEquals(PerceptionDomain.SUBJECT_PRESENCE, result.dominantEvidence?.domain)
        assertEquals("2 people detected", result.dominantEvidence?.whatISee)
    }

    @Test
    fun test20_CorrectDominantIssueNextEvaluated() {
        // Step 1: 2 people + head turned -> 2 people is dominant
        val state1 = buildIdealState().copy(
            hasSecondaryPerson = true,
            headYaw = 16f,
            smoothedYaw = 16f,
            userVisibleYaw = 16f
        )
        val res1 = brain.evaluate(state1)
        assertEquals(PerceptionDomain.SUBJECT_PRESENCE, res1.dominantEvidence?.domain)
        assertEquals("2 people detected", res1.dominantEvidence?.whatISee)

        // Step 2: 2nd person leaves -> head turned is evaluated
        val state2 = buildIdealState().copy(
            hasSecondaryPerson = false,
            headYaw = 16f,
            smoothedYaw = 16f,
            userVisibleYaw = 16f
        )
        val res2 = brain.evaluate(state2)
        assertEquals(PerceptionDomain.HEAD_ORIENTATION, res2.dominantEvidence?.domain)
        assertEquals("Face turned away", res2.dominantEvidence?.whatISee)
        assertEquals("Turn your head slightly left.", res2.dominantEvidence?.action)
    }

    @Test
    fun test21_AllContractRequirementsSatisfiedReady() {
        val state = buildIdealState()
        val result = brain.evaluate(state)
        assertTrue(result.isReady)
        assertEquals(100, result.captureReadiness?.scorePercent)
        assertEquals(CaptureReadinessState.READY_TO_CAPTURE, result.captureReadiness?.state)
    }

    @Test
    fun test22_CaptureReadinessUpdatesAfterCorrection() {
        // Initial state: Head cropped (readiness < 100%)
        val stateCropped = buildIdealState().copy(
            compositionStatus = CompositionStatus.HEAD_CROPPED
        )
        val resCropped = brain.evaluate(stateCropped)
        assertFalse(resCropped.isReady)
        assertTrue(resCropped.captureReadiness!!.scorePercent < 100)

        // Fixed state: Ideal (readiness = 100%)
        val stateFixed = buildIdealState()
        val resFixed = brain.evaluate(stateFixed)
        assertTrue(resFixed.isReady)
        assertEquals(100, resFixed.captureReadiness!!.scorePercent)
    }

    @Test
    fun test23_UnknownPerceptionDoesNotFabricateWarning() {
        val stateUnknown = buildIdealState().copy(
            eyeLineStatus = EyeLineStatus.UNKNOWN
        )
        val result = brain.evaluate(stateUnknown)
        assertFalse(result.isReady)
        assertNull(result.dominantEvidence)
    }

    @Test
    fun test24_PhysicalDeviceMonocularCameraHeightUnknownAllowsReady() {
        // Physical device live frame condition: all 9 core domains verified PASS,
        // cameraHeightStatus is UNKNOWN (0.0f confidence) due to monocular vision.
        val physicalDeviceState = buildIdealState().copy(
            cameraHeightStatus = CameraHeightStatus.UNKNOWN,
            cameraHeightConfidence = 0.0f
        )
        val result = brain.evaluate(physicalDeviceState)
        assertTrue("Physical device with verified core domains must achieve ready", result.isReady)
        assertNull(result.dominantEvidence)
        assertEquals("All required domains pass professional quality standards.", result.explanation)
    }

    @Test
    fun test25_CameraHeightLowConfidencePassDoesNotSatisfyContract() {
        // If an explicit claim of LEVEL is made with low confidence, it cannot satisfy the contract
        val lowConfState = buildIdealState().copy(
            cameraHeightStatus = CameraHeightStatus.LEVEL,
            cameraHeightConfidence = 0.40f
        )
        val result = brain.evaluate(lowConfState)
        assertFalse("Low confidence pass must not satisfy contract", result.isReady)
    }

    @Test
    fun test26_CameraHeightFailingBlocksReady() {
        // If camera height detects an actual failure with sufficient confidence, it blocks ready
        val failState = buildIdealState().copy(
            cameraHeightStatus = CameraHeightStatus.TOO_LOW,
            cameraHeightConfidence = 0.85f
        )
        val result = brain.evaluate(failState)
        assertFalse(result.isReady)
        assertNotNull(result.dominantEvidence)
        assertEquals(PerceptionDomain.CAMERA_POSITION, result.dominantEvidence?.domain)
    }
}
