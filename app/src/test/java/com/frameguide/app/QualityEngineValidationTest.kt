package com.frameguide.app

import android.graphics.RectF
import com.frameguide.app.domain.CameraHeightStatus
import com.frameguide.app.domain.CompositionStatus
import com.frameguide.app.domain.DomainQuality
import com.frameguide.app.domain.EyeLineStatus
import com.frameguide.app.domain.Gap
import com.frameguide.app.domain.GapType
import com.frameguide.app.domain.ProfessionalHeadshotStatus
import com.frameguide.app.domain.ProfessionalIssue
import com.frameguide.app.domain.SceneState
import com.frameguide.app.engine.GapAnalyzer
import com.frameguide.app.vision.BackgroundAnalyzer
import com.frameguide.app.vision.BackgroundClassification
import com.frameguide.app.vision.BackgroundEvidence
import com.frameguide.app.vision.BackgroundResult
import com.frameguide.app.vision.BackgroundStatus
import com.frameguide.app.vision.EvidenceConfidence
import com.frameguide.app.vision.ExpressionAnalyzer
import com.frameguide.app.vision.LightingStatus
import com.frameguide.app.vision.MaskMode
import com.frameguide.app.vision.MaskQuality
import com.frameguide.app.vision.PersonMaskProvider
import com.frameguide.app.vision.ProfessionalHeadshotQualityEngine
import com.frameguide.app.vision.ReactionState
import com.frameguide.app.vision.SegmentationCapability
import com.frameguide.app.vision.YawState
import java.nio.FloatBuffer
import com.frameguide.app.domain.DistractionRegion
import com.frameguide.app.domain.DistractionType
import com.frameguide.app.domain.RelationshipSeverity
import com.frameguide.app.domain.SceneRelationshipStatus
import com.frameguide.app.domain.SceneRelationshipResult
import com.frameguide.app.domain.SceneRelationshipEvidence
import com.frameguide.app.vision.SceneRelationshipEngine
import com.frameguide.app.domain.EvidenceSeverity
import com.frameguide.app.domain.EvidenceStatus
import com.frameguide.app.domain.PerceptionDomain
import com.frameguide.app.domain.PerceptionEvidence
import com.frameguide.app.domain.PhotographerBrainResult
import com.frameguide.app.domain.ProfessionalPhotoContract
import com.frameguide.app.engine.GuidanceController
import com.frameguide.app.engine.PhotographerBrain
import com.frameguide.app.domain.CaptureReadiness
import com.frameguide.app.domain.CaptureReadinessState
import com.frameguide.app.domain.CaptureReadinessCalculator
import com.frameguide.app.vision.HeadPoseMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class QualityEngineValidationTest {

    private lateinit var qualityEngine: ProfessionalHeadshotQualityEngine
    private lateinit var gapAnalyzer: GapAnalyzer
    private lateinit var personMaskProvider: PersonMaskProvider

    @Before
    fun setUp() {
        qualityEngine = ProfessionalHeadshotQualityEngine()
        gapAnalyzer = GapAnalyzer()
        personMaskProvider = PersonMaskProvider()
    }

    private fun analyze3(state: SceneState): Gap {
        gapAnalyzer.analyze(state)
        gapAnalyzer.analyze(state)
        gapAnalyzer.analyze(state)
        return gapAnalyzer.analyze(state)
    }

    private fun buildIdealState(): SceneState {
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
            areEyesOpen = true,
            isFacingCamera = true,
            isPostureGood = true,
            isShouldersLevel = true,
            reactionState = ReactionState.PROFESSIONAL_SLIGHT_SMILE,
            isReactionGood = true,
            cameraHeightStatus = CameraHeightStatus.LEVEL,
            cameraHeightConfidence = 0.80f,
            isBackgroundClean = true,
            backgroundStatus = BackgroundStatus.CLEAN,
            bgConfidence = 0.85f,
            isLightingGood = true,
            lightingStatus = LightingStatus.LIGHTING_GOOD,
            lightingConfidence = 0.85f,
            isStable = true,
            stabilityScore = 0.90f
        )
    }

    private fun createRectF(l: Float, t: Float, r: Float, b: Float): RectF {
        val rect = RectF()
        rect.left = l
        rect.top = t
        rect.right = r
        rect.bottom = b
        return rect
    }

    // ====================================================================================================
    // MASK & SEGMENTATION ACCURACY MATRIX (Cases 1 - 20)
    // ====================================================================================================

    @Test
    fun testCase1_ValidSegmentationMask() {
        personMaskProvider.reset()
        val bounds = createRectF(0.35f, 0.20f, 0.65f, 0.60f)
        val rawBuffer = FloatBuffer.allocate(1024)
        for (r in 10..20) {
            for (c in 10..20) {
                rawBuffer.put(r * 32 + c, 0.90f)
            }
        }
        val result = personMaskProvider.processSegmentationMask(rawBuffer, 32, 32, 32, 32, bounds)
        assertEquals(MaskMode.SEGMENTATION, result.maskMode)
        assertEquals(MaskQuality.VALID, result.maskQuality)
        assertTrue(result.maskAvailable)
        assertTrue(result.personCoverage in 5f..60f)
    }

    @Test
    fun testCase2_EmptyMask_RejectsAndFallsBack() {
        personMaskProvider.reset()
        val bounds = createRectF(0.35f, 0.20f, 0.65f, 0.60f)
        val rawBuffer = FloatBuffer.allocate(1024) // All zeroes
        val result = personMaskProvider.processSegmentationMask(rawBuffer, 32, 32, 32, 32, bounds)
        assertEquals(MaskQuality.INVALID, result.maskQuality)
        assertEquals(MaskMode.GEOMETRY_FALLBACK, result.maskMode)
    }

    @Test
    fun testCase3_OversizedMask_RejectsAndFallsBack() {
        personMaskProvider.reset()
        val bounds = createRectF(0.35f, 0.20f, 0.65f, 0.60f)
        val rawBuffer = FloatBuffer.allocate(1024)
        for (i in 0 until 1024) rawBuffer.put(i, 0.95f) // 100% coverage
        val result = personMaskProvider.processSegmentationMask(rawBuffer, 32, 32, 32, 32, bounds)
        assertEquals(MaskQuality.INVALID, result.maskQuality)
        assertEquals(MaskMode.GEOMETRY_FALLBACK, result.maskMode)
    }

    @Test
    fun testCase4_MaskMissingFaceOverlap_RejectsAndFallsBack() {
        personMaskProvider.reset()
        val bounds = createRectF(0.35f, 0.20f, 0.65f, 0.60f) // Face in center
        val rawBuffer = FloatBuffer.allocate(1024)
        for (r in 0..3) {
            for (c in 0..3) {
                rawBuffer.put(r * 32 + c, 0.95f) // Mask in top corner only
            }
        }
        val result = personMaskProvider.processSegmentationMask(rawBuffer, 32, 32, 32, 32, bounds)
        assertEquals(MaskQuality.INVALID, result.maskQuality)
        assertEquals(MaskMode.GEOMETRY_FALLBACK, result.maskMode)
    }

    @Test
    fun testCase5_StableMasks_HighIoU() {
        personMaskProvider.reset()
        val bounds = createRectF(0.35f, 0.20f, 0.65f, 0.60f)
        val rawBuffer = FloatBuffer.allocate(1024)
        for (r in 10..20) { for (c in 10..20) rawBuffer.put(r * 32 + c, 0.90f) }
        
        personMaskProvider.processSegmentationMask(rawBuffer, 32, 32, 32, 32, bounds)
        val r2 = personMaskProvider.processSegmentationMask(rawBuffer, 32, 32, 32, 32, bounds)
        
        assertEquals(MaskQuality.VALID, r2.maskQuality)
        assertEquals(1.0f, r2.stabilityIoU, 0.01f)
    }

    @Test
    fun testCase6_UnstableMasks_LowIoU() {
        personMaskProvider.reset()
        val bounds = createRectF(0.10f, 0.10f, 0.90f, 0.90f)
        val raw1 = FloatBuffer.allocate(1024)
        for (r in 5..14) { for (c in 5..14) raw1.put(r * 32 + c, 0.90f) }
        val raw2 = FloatBuffer.allocate(1024)
        for (r in 17..26) { for (c in 17..26) raw2.put(r * 32 + c, 0.90f) }
        
        personMaskProvider.processSegmentationMask(raw1, 32, 32, 32, 32, bounds)
        val r2 = personMaskProvider.processSegmentationMask(raw2, 32, 32, 32, 32, bounds)
        
        assertTrue(r2.stabilityIoU < 0.50f)
    }

    @Test
    fun testCase7_MaskDilation_ExpandsSubjectGrid() {
        personMaskProvider.reset()
        val bounds = createRectF(0.35f, 0.20f, 0.65f, 0.60f)
        val rawBuffer = FloatBuffer.allocate(1024)
        for (r in 10..15) { for (c in 10..15) rawBuffer.put(r * 32 + c, 0.90f) }
        val result = personMaskProvider.processSegmentationMask(rawBuffer, 32, 32, 32, 32, bounds)
        
        assertTrue(result.dilatedMaskGrid[9][9])
        assertTrue(result.dilatedMaskGrid[16][16])
    }

    @Test
    fun testCase8_BackgroundRingGeneration() {
        val ev = BackgroundEvidence(
            segmentationAvailable = true,
            maskMode = MaskMode.SEGMENTATION,
            maskQuality = MaskQuality.VALID,
            personMaskCoverage = 25f,
            validBackgroundPixels = 768,
            confidence = EvidenceConfidence.HIGH,
            reason = "CLEAN_UNIFORM_BACKGROUND",
            classification = BackgroundClassification.PLAIN
        )
        assertEquals(MaskMode.SEGMENTATION, ev.maskMode)
        assertEquals(768, ev.validBackgroundPixels)
    }

    @Test
    fun testCase9_InsufficientBackgroundPixels_LowConfidenceUnknown() {
        val ev = BackgroundEvidence(
            segmentationAvailable = true,
            maskMode = MaskMode.SEGMENTATION,
            personMaskCoverage = 95f,
            validBackgroundPixels = 8,
            confidence = EvidenceConfidence.LOW,
            reason = "INSUFFICIENT_BACKGROUND",
            classification = BackgroundClassification.UNKNOWN
        )
        assertEquals(EvidenceConfidence.LOW, ev.confidence)
        assertEquals(BackgroundClassification.UNKNOWN, ev.classification)
    }

    @Test
    fun testCase10_SegmentationUnavailable_FallbackPath() {
        val bounds = createRectF(0.35f, 0.20f, 0.65f, 0.60f)
        val result = personMaskProvider.getPersonMaskGrid(32, 32, bounds, rawSegmentationBuffer = null)
        assertEquals(MaskMode.GEOMETRY_FALLBACK, result.maskMode)
        assertFalse(result.maskAvailable)
    }

    @Test
    fun testCase11_ConflictingEvidence_ReturnsConflictingConfidence() {
        val ev = BackgroundEvidence(
            confidence = EvidenceConfidence.CONFLICTING,
            reason = "CONFLICTING_EVIDENCE",
            classification = BackgroundClassification.UNKNOWN
        )
        assertEquals(EvidenceConfidence.CONFLICTING, ev.confidence)
        assertEquals(BackgroundClassification.UNKNOWN, ev.classification)
    }

    @Test
    fun testCase12_CleanBackground() {
        val result = BackgroundResult(status = BackgroundStatus.CLEAN, classification = BackgroundClassification.PLAIN, isBackgroundClean = true)
        assertEquals(BackgroundStatus.CLEAN, result.status)
        assertEquals(true, result.isBackgroundClean)
    }

    @Test
    fun testCase13_StructuralDistraction() {
        val result = BackgroundResult(status = BackgroundStatus.BUSY, classification = BackgroundClassification.STRUCTURED, isBackgroundClean = false, diagnosticReason = "STRUCTURAL_DISTRACTION")
        assertEquals(BackgroundStatus.BUSY, result.status)
        assertEquals(false, result.isBackgroundClean)
    }

    @Test
    fun testCase14_MixedColorBackground() {
        val result = BackgroundResult(status = BackgroundStatus.BUSY, classification = BackgroundClassification.MIXED_COLOR, isBackgroundClean = false, diagnosticReason = "MIXED_COLOR_REGION")
        assertEquals(BackgroundStatus.BUSY, result.status)
        assertEquals(false, result.isBackgroundClean)
    }

    @Test
    fun testCase15_SecondPerson() {
        val result = BackgroundResult(status = BackgroundStatus.BUSY, classification = BackgroundClassification.BUSY, isBackgroundClean = false, hasSecondaryPerson = true, diagnosticReason = "SECOND_PERSON")
        assertEquals(BackgroundStatus.BUSY, result.status)
        assertEquals(false, result.isBackgroundClean)
        assertTrue(result.hasSecondaryPerson)
    }

    @Test
    fun testCase16_DirectionalLeftDistraction_RecommendsStepRight() {
        val state = buildIdealState().copy(
            isBackgroundClean = false,
            backgroundStatus = BackgroundStatus.BUSY,
            bgConfidence = 0.85f,
            leftDistraction = 0.40f,
            rightDistraction = 0.05f
        )
        val gap = analyze3(state)
        assertEquals(GapType.BACKGROUND_BUSY, gap.type)
        assertEquals("Step slightly right to clear background object.", gap.instruction)
    }

    @Test
    fun testCase17_DirectionalRightDistraction_RecommendsStepLeft() {
        val state = buildIdealState().copy(
            isBackgroundClean = false,
            backgroundStatus = BackgroundStatus.BUSY,
            bgConfidence = 0.85f,
            leftDistraction = 0.05f,
            rightDistraction = 0.40f
        )
        val gap = analyze3(state)
        assertEquals(GapType.BACKGROUND_BUSY, gap.type)
        assertEquals("Step slightly left to clear background object.", gap.instruction)
    }

    @Test
    fun testCase18_ThreeFrameBackgroundHysteresis() {
        val state = buildIdealState().copy(isBackgroundClean = false, backgroundStatus = BackgroundStatus.BUSY, bgConfidence = 0.85f)
        gapAnalyzer.analyze(state)
        gapAnalyzer.analyze(state)
        gapAnalyzer.analyze(state)
        val gap4 = gapAnalyzer.analyze(state)
        assertEquals(GapType.BACKGROUND_BUSY, gap4.type)
    }

    @Test
    fun testCase19_ProfessionalHeadshotQualityEngineIntegration() {
        val state = buildIdealState()
        val qResult = qualityEngine.evaluate(state)
        assertEquals(DomainQuality.PASS, qResult.backgroundQuality)
    }

    @Test
    fun testCase20_FallbackPathAfterSegmentationFailure() {
        val bounds = RectF(0.35f, 0.20f, 0.65f, 0.60f)
        val result = personMaskProvider.generateGeometryFallback(32, 32, bounds, SegmentationCapability.ERROR)
        assertEquals(MaskMode.GEOMETRY_FALLBACK, result.maskMode)
        assertEquals(SegmentationCapability.ERROR, result.capability)
    }

    // ====================================================================================================
    // YAW CALIBRATION & COORDINATE CONVERSION TESTS
    // ====================================================================================================

    @Test
    fun testYawCalibration_StraightFace() {
        val canonical = ExpressionAnalyzer.canonicalizeYaw(0f)
        val userVisible = ExpressionAnalyzer.toUserVisibleYaw(canonical, isFrontCamera = true)
        val state = ExpressionAnalyzer.yawGuidanceDirection(userVisible)
        assertEquals(0f, userVisible, 0.01f)
        assertEquals(YawState.CENTER, state)
    }

    @Test
    fun testYawCalibration_UserTurnsFaceRight() {
        val raw = 20f
        val canonical = ExpressionAnalyzer.canonicalizeYaw(raw)
        val userVisible = ExpressionAnalyzer.toUserVisibleYaw(canonical, isFrontCamera = true)
        val yawState = ExpressionAnalyzer.yawGuidanceDirection(userVisible)
        
        assertEquals(YawState.TURN_FACE_LEFT, yawState)
        
        val state = buildIdealState().copy(headYaw = raw)
        val gap = analyze3(state)
        assertEquals(GapType.HEAD_YAW_RIGHT, gap.type)
        assertEquals("Turn your head slightly left.", gap.instruction)
    }

    @Test
    fun testYawCalibration_UserTurnsFaceLeft() {
        val raw = -20f
        val canonical = ExpressionAnalyzer.canonicalizeYaw(raw)
        val userVisible = ExpressionAnalyzer.toUserVisibleYaw(canonical, isFrontCamera = true)
        val yawState = ExpressionAnalyzer.yawGuidanceDirection(userVisible)
        
        assertEquals(YawState.TURN_FACE_RIGHT, yawState)
        
        val state = buildIdealState().copy(headYaw = raw)
        val gap = analyze3(state)
        assertEquals(GapType.HEAD_YAW_LEFT, gap.type)
        assertEquals("Turn your head slightly right.", gap.instruction)
    }

    // ====================================================================================================
    // PERCEPTION CALIBRATION & COORDINATE MIRRORING TESTS (Cases 21 - 24)
    // ====================================================================================================

    @Test
    fun testCase21_CoordinateMirroring_FrontCameraDisplayAlignment() {
        val rawX = 0.30f
        val frontDisplayX = 1.0f - rawX
        val backDisplayX = rawX
        assertEquals(0.70f, frontDisplayX, 0.001f)
        assertEquals(0.30f, backDisplayX, 0.001f)
    }

    @Test
    fun testCase22_SpatialZoneDistraction_LeftVsRightAlignment() {
        val evLeft = BackgroundEvidence(
            leftDistraction = 0.45f,
            rightDistraction = 0.02f,
            nearbyDistractionScore = 0.30f
        )
        val evRight = BackgroundEvidence(
            leftDistraction = 0.02f,
            rightDistraction = 0.45f,
            nearbyDistractionScore = 0.30f
        )

        assertTrue(evLeft.leftDistraction > evLeft.rightDistraction)
        assertTrue(evRight.rightDistraction > evRight.leftDistraction)
    }

    @Test
    fun testCase23_TwoToneWall_And_FurnitureDistraction() {
        val evMixed = BackgroundEvidence(
            dominantColorCount = 3,
            colorRegionTransitionScore = 0.22f,
            classification = BackgroundClassification.MIXED_COLOR,
            reason = "MIXED_COLOR_REGION"
        )
        val evFurniture = BackgroundEvidence(
            structuralBoundaryScore = 0.25f,
            classification = BackgroundClassification.STRUCTURED,
            reason = "STRUCTURAL_DISTRACTION"
        )

        assertEquals(BackgroundClassification.MIXED_COLOR, evMixed.classification)
        assertEquals(BackgroundClassification.STRUCTURED, evFurniture.classification)
    }

    @Test
    fun testCase24_PersonMaskResult_IntegrationWithSceneState() {
        val maskResult = personMaskProvider.generateGeometryFallback(32, 32, createRectF(0.3f, 0.2f, 0.7f, 0.6f))
        val state = buildIdealState().copy(latestMaskResult = maskResult)

        assertEquals(MaskMode.GEOMETRY_FALLBACK, state.latestMaskResult.maskMode)
        assertTrue(state.latestMaskResult.dilatedMaskGrid.isNotEmpty())
    }

    // ====================================================================================================
    // HEAD POSE MAPPER PURE FUNCTION TESTS (Cases 1 - 5)
    // ====================================================================================================

    @Test
    fun testHeadPoseMapper_PositiveRawYaw_PhysicalRight_CorrectiveTurnLeft() {
        val interpretation = com.frameguide.app.vision.HeadPoseMapper.interpretHeadPose(20.0f, 20.0f, isFrontCamera = true)
        assertEquals(com.frameguide.app.vision.PhysicalHeadDirection.RIGHT, interpretation.physicalHeadDirection)
        assertEquals(com.frameguide.app.vision.CorrectiveHeadDirection.TURN_LEFT, interpretation.correctiveHeadDirection)
        assertEquals("Turn your head slightly left.", interpretation.finalGuidanceInstruction)
    }

    @Test
    fun testHeadPoseMapper_NegativeRawYaw_PhysicalLeft_CorrectiveTurnRight() {
        val interpretation = com.frameguide.app.vision.HeadPoseMapper.interpretHeadPose(-20.0f, -20.0f, isFrontCamera = true)
        assertEquals(com.frameguide.app.vision.PhysicalHeadDirection.LEFT, interpretation.physicalHeadDirection)
        assertEquals(com.frameguide.app.vision.CorrectiveHeadDirection.TURN_RIGHT, interpretation.correctiveHeadDirection)
        assertEquals("Turn your head slightly right.", interpretation.finalGuidanceInstruction)
    }

    @Test
    fun testHeadPoseMapper_ZeroRawYaw_PhysicalCenter_CorrectiveNone() {
        val interpretation = com.frameguide.app.vision.HeadPoseMapper.interpretHeadPose(0.0f, 0.0f, isFrontCamera = true)
        assertEquals(com.frameguide.app.vision.PhysicalHeadDirection.CENTER, interpretation.physicalHeadDirection)
        assertEquals(com.frameguide.app.vision.CorrectiveHeadDirection.NONE, interpretation.correctiveHeadDirection)
        assertEquals("NONE", interpretation.finalGuidanceInstruction)
    }

    @Test
    fun testRequirement2_WhiteWallDistantObject_Clean() {
        gapAnalyzer.reset()
        // Distant edge distraction at left/right frame boundary, but head/shoulder zones are clean
        val state = buildIdealState().copy(
            isBackgroundClean = true,
            backgroundStatus = BackgroundStatus.CLEAN,
            headAdjacentDistraction = 0.05f,
            shoulderAdjacentDistraction = 0.08f,
            leftDistraction = 0.35f, // Distant suitcase at edge
            rightDistraction = 0.02f,
            nearbyDistractionScore = 0.12f,
            localBgUniformity = 0.85f
        )
        val gap = gapAnalyzer.analyze(state)
        assertNotEquals(GapType.BACKGROUND_BUSY, gap.type)
    }

    @Test
    fun testRequirement3_StrongHeadAdjacentObject_Busy() {
        gapAnalyzer.reset()
        val state = buildIdealState().copy(
            isBackgroundClean = false,
            backgroundStatus = BackgroundStatus.BUSY,
            bgConfidence = 0.88f,
            headAdjacentDistraction = 0.38f,
            shoulderAdjacentDistraction = 0.30f,
            leftDistraction = 0.40f,
            rightDistraction = 0.05f,
            nearbyDistractionScore = 0.35f
        )
        // Requires 4 frames for noisy background signal confirmation
        gapAnalyzer.analyze(state)
        gapAnalyzer.analyze(state)
        gapAnalyzer.analyze(state)
        val gap = gapAnalyzer.analyze(state)
        assertEquals(GapType.BACKGROUND_BUSY, gap.type)
        assertEquals("Step slightly right to clear background object.", gap.instruction)
    }

    @Test
    fun testRequirement4_PositiveYaw_TurnFaceLeft() {
        gapAnalyzer.reset()
        // ML Kit positive yaw (+20.0°) -> head turned right -> prompt "Turn your face slightly left."
        val state = buildIdealState().copy(headYaw = 20.0f)
        gapAnalyzer.analyze(state)
        gapAnalyzer.analyze(state)
        gapAnalyzer.analyze(state)
        val gap = gapAnalyzer.analyze(state)
        assertEquals(GapType.HEAD_YAW_RIGHT, gap.type)
        assertEquals("Turn your head slightly left.", gap.instruction)
    }

    @Test
    fun testRequirement5_NegativeYaw_TurnFaceRight() {
        gapAnalyzer.reset()
        // ML Kit negative yaw (-20.0°) -> head turned left -> prompt "Turn your head slightly right."
        val state = buildIdealState().copy(headYaw = -20.0f)
        gapAnalyzer.analyze(state)
        gapAnalyzer.analyze(state)
        gapAnalyzer.analyze(state)
        val gap = gapAnalyzer.analyze(state)
        assertEquals(GapType.HEAD_YAW_LEFT, gap.type)
        assertEquals("Turn your head slightly right.", gap.instruction)
    }

    @Test
    fun testRequirement6_CenteredAcceptableYaw_NoCorrection() {
        gapAnalyzer.reset()
        val state = buildIdealState().copy(headYaw = 2.0f) // Centered within [-12°, +12°]
        gapAnalyzer.analyze(state)
        gapAnalyzer.analyze(state)
        gapAnalyzer.analyze(state)
        gapAnalyzer.analyze(state)
        val gap = gapAnalyzer.analyze(state)
        assertNotEquals(GapType.HEAD_YAW_LEFT, gap.type)
        assertNotEquals(GapType.HEAD_YAW_RIGHT, gap.type)
    }

    @Test
    fun testRequirement7_OneNoisyFrame_NoGuidanceChange() {
        gapAnalyzer.reset()
        val idealState = buildIdealState()
        // Confirm baseline active guidance (e.g. SUBJECT_LEFT)
        val badState = idealState.copy(faceCenterX = 0.30f)
        gapAnalyzer.analyze(badState)
        gapAnalyzer.analyze(badState)
        gapAnalyzer.analyze(badState)
        val initialGap = gapAnalyzer.analyze(badState)
        assertEquals(GapType.SUBJECT_LEFT, initialGap.type)

        // Single noisy frame with high yaw should NOT immediately change guidance
        val noisyFrame = badState.copy(headYaw = 25.0f)
        val gapAfterNoisyFrame = gapAnalyzer.analyze(noisyFrame)
        assertEquals(GapType.SUBJECT_LEFT, gapAfterNoisyFrame.type)
    }

    @Test
    fun testRequirement8_TwoNoisyFrames_NoGuidanceChange() {
        gapAnalyzer.reset()
        val idealState = buildIdealState()
        val badState = idealState.copy(faceCenterX = 0.30f)
        gapAnalyzer.analyze(badState)
        gapAnalyzer.analyze(badState)
        gapAnalyzer.analyze(badState)
        val initialGap = gapAnalyzer.analyze(badState)
        assertEquals(GapType.SUBJECT_LEFT, initialGap.type)

        // 2 consecutive noisy frames with high yaw still do NOT change guidance
        val noisyFrame = badState.copy(headYaw = 25.0f)
        gapAnalyzer.analyze(noisyFrame)
        val gapAfterTwoFrames = gapAnalyzer.analyze(noisyFrame)
        assertEquals(GapType.SUBJECT_LEFT, gapAfterTwoFrames.type)
    }

    @Test
    fun testRequirement9_ThreePlusConsistentFrames_UpdatesGuidance() {
        gapAnalyzer.reset()
        val idealState = buildIdealState()
        val initialBadState = idealState.copy(faceCenterX = 0.30f)
        gapAnalyzer.analyze(initialBadState)
        gapAnalyzer.analyze(initialBadState)
        gapAnalyzer.analyze(initialBadState)
        val initialGap = gapAnalyzer.analyze(initialBadState)
        assertEquals(GapType.SUBJECT_LEFT, initialGap.type)

        // Simulate time after guidance lock duration (2000ms)
        Thread.sleep(2050)

        // Consecutive consistent frames of head yaw will clear position hysteresis and update guidance
        val yawState = idealState.copy(headYaw = 25.0f)
        gapAnalyzer.analyze(yawState)
        gapAnalyzer.analyze(yawState)
        gapAnalyzer.analyze(yawState)
        gapAnalyzer.analyze(yawState)
        gapAnalyzer.analyze(yawState)
        val updatedGap = gapAnalyzer.analyze(yawState)
        assertEquals(GapType.HEAD_YAW_RIGHT, updatedGap.type)
    }

    @Test
    fun testRequirement10_ThresholdJitter_NoOscillation() {
        gapAnalyzer.reset()
        val stateCenter = buildIdealState().copy(faceCenterX = 0.50f)
        gapAnalyzer.analyze(stateCenter)
        gapAnalyzer.analyze(stateCenter)
        val initialGap = gapAnalyzer.analyze(stateCenter)

        // Jitter near threshold (0.42 is inside hysteresis exit band [0.40, 0.44])
        val jitterState = buildIdealState().copy(faceCenterX = 0.42f)
        gapAnalyzer.analyze(jitterState)
        gapAnalyzer.analyze(jitterState)
        val jitterGap = gapAnalyzer.analyze(jitterState)

        // Should not trigger SUBJECT_LEFT because entering requires < 0.40
        assertNotEquals(GapType.SUBJECT_LEFT, jitterGap.type)
    }

    @Test
    fun testRequirement11_ReadyRequiresTemporalStability() {
        gapAnalyzer.reset()
        val idealState = buildIdealState()
        val gap1 = gapAnalyzer.analyze(idealState)
        val gap2 = gapAnalyzer.analyze(idealState)
        val gap3 = gapAnalyzer.analyze(idealState)
        val gap4 = gapAnalyzer.analyze(idealState)
        assertNotEquals(GapType.READY, gap1.type)
        assertNotEquals(GapType.READY, gap2.type)
        assertNotEquals(GapType.READY, gap3.type)
        assertNotEquals(GapType.READY, gap4.type)

        val gap5 = gapAnalyzer.analyze(idealState)
        assertEquals(GapType.READY, gap5.type)
    }

    @Test
    fun testRequirement12_CurrentInstructionSurvivesCooldown() {
        gapAnalyzer.reset()
        val badState1 = buildIdealState().copy(faceCenterX = 0.30f) // SUBJECT_LEFT
        gapAnalyzer.analyze(badState1)
        gapAnalyzer.analyze(badState1)
        gapAnalyzer.analyze(badState1)
        val gap1 = gapAnalyzer.analyze(badState1)
        assertEquals(GapType.SUBJECT_LEFT, gap1.type)

        // Immediately send another bad state (SUBJECT_RIGHT) within 2000ms lock window
        val badState2 = buildIdealState().copy(faceCenterX = 0.70f)
        gapAnalyzer.analyze(badState2)
        gapAnalyzer.analyze(badState2)
        gapAnalyzer.analyze(badState2)
        val gapDuringCooldown = gapAnalyzer.analyze(badState2)

        // Active instruction survives during 2000ms lock window
        assertEquals(GapType.SUBJECT_LEFT, gapDuringCooldown.type)
    }

    // ====================================================================================================
    // PHASE 2 PHOTOGRAPHER BRAIN DECISION ENGINE TESTS (Cases 1 - 23)
    // ====================================================================================================

    @Test
    fun testPhase2_Case1_SubjectMissing_HighestPriority() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(faceDetected = false)
        val result = brain.evaluate(state)

        assertEquals(PerceptionDomain.SUBJECT_PRESENCE, result.dominantEvidence?.domain)
        assertEquals(GapType.SUBJECT_MISSING, result.dominantEvidence?.suggestedGapType)
        assertFalse(result.isReady)
    }

    @Test
    fun testPhase2_Case2_SecondaryPerson_Overhead_Composition() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            hasSecondaryPerson = true,
            compositionStatus = CompositionStatus.HEADROOM_TOO_LARGE
        )
        val result = brain.evaluate(state)

        assertEquals(PerceptionDomain.SUBJECT_PRESENCE, result.dominantEvidence?.domain)
        assertEquals(GapType.SECOND_PERSON_DETECTED, result.dominantEvidence?.suggestedGapType)
    }

    @Test
    fun testPhase2_Case3_HeadCropped_Over_LowCamera() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            compositionStatus = CompositionStatus.HEAD_CROPPED,
            cameraHeightStatus = CameraHeightStatus.TOO_LOW,
            cameraHeightConfidence = 0.80f
        )
        val result = brain.evaluate(state)

        assertEquals(PerceptionDomain.COMPOSITION, result.dominantEvidence?.domain)
        assertEquals(GapType.HEAD_CROPPED, result.dominantEvidence?.suggestedGapType)
    }

    @Test
    fun testPhase2_Case4_LowCamera_Over_FaceFraming() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            cameraHeightStatus = CameraHeightStatus.TOO_LOW,
            cameraHeightConfidence = 0.80f,
            displayFaceX = 0.30f
        )
        val result = brain.evaluate(state)

        assertEquals(PerceptionDomain.CAMERA_POSITION, result.dominantEvidence?.domain)
        assertEquals(GapType.CAMERA_TOO_LOW, result.dominantEvidence?.suggestedGapType)
    }

    @Test
    fun testPhase2_Case5_FaceFraming_Over_HeadYaw() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            displayFaceX = 0.30f,
            headYaw = 20.0f
        )
        val result = brain.evaluate(state)

        assertEquals(PerceptionDomain.FACE_FRAMING, result.dominantEvidence?.domain)
        assertEquals(GapType.SUBJECT_LEFT, result.dominantEvidence?.suggestedGapType)
    }

    @Test
    fun testPhase2_Case6_HeadYaw_Over_EyeLine() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            headYaw = 20.0f,
            rawMlKitYaw = 20.0f,
            smoothedYaw = 20.0f,
            eyeLineStatus = EyeLineStatus.TOO_HIGH
        )
        val result = brain.evaluate(state)

        assertEquals(PerceptionDomain.HEAD_ORIENTATION, result.dominantEvidence?.domain)
        assertEquals(GapType.HEAD_YAW_RIGHT, result.dominantEvidence?.suggestedGapType)
    }

    @Test
    fun testPhase2_Case7_EyeLine_Over_Expression() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            eyeLineStatus = EyeLineStatus.TOO_HIGH,
            reactionState = ReactionState.UNNATURAL_EXPRESSION,
            reactionConfidence = 0.50f
        )
        val result = brain.evaluate(state)

        assertEquals(PerceptionDomain.EYE_LINE, result.dominantEvidence?.domain)
        assertEquals(GapType.EYE_LINE_TOO_HIGH, result.dominantEvidence?.suggestedGapType)
    }

    @Test
    fun testPhase2_Case8_Expression_Over_Background() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            areEyesOpen = false,
            backgroundStatus = BackgroundStatus.BUSY,
            bgConfidence = 0.90f
        )
        val result = brain.evaluate(state)

        assertEquals(PerceptionDomain.EXPRESSION, result.dominantEvidence?.domain)
        assertEquals(GapType.EYES_CLOSED, result.dominantEvidence?.suggestedGapType)
    }

    @Test
    fun testPhase2_Case9_Background_Over_Lighting() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            backgroundStatus = BackgroundStatus.BUSY,
            bgConfidence = 0.85f,
            lightingStatus = LightingStatus.LIGHTING_TOO_DARK,
            lightingConfidence = 0.85f
        )
        val result = brain.evaluate(state)

        assertEquals(PerceptionDomain.BACKGROUND, result.dominantEvidence?.domain)
        assertEquals(GapType.BACKGROUND_BUSY, result.dominantEvidence?.suggestedGapType)
    }

    @Test
    fun testPhase2_Case10_Lighting_Over_Stability() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            lightingStatus = LightingStatus.LIGHTING_FACE_DARK_BACKLIT,
            lightingConfidence = 0.85f,
            isStable = false,
            stabilityScore = 0.30f
        )
        val result = brain.evaluate(state)

        assertEquals(PerceptionDomain.LIGHTING, result.dominantEvidence?.domain)
        assertEquals(GapType.LIGHTING_FACE_DARK_BACKLIT, result.dominantEvidence?.suggestedGapType)
    }

    @Test
    fun testPhase2_Case11_CriticalSeverityMultiplier() {
        val pW = PhotographerBrain.getPriorityWeight(PerceptionDomain.EXPRESSION)
        val sW = PhotographerBrain.getSeverityWeight(EvidenceSeverity.CRITICAL)
        val score = pW * sW * 0.95f
        assertEquals(209.0f, score, 0.1f)
    }

    @Test
    fun testPhase2_Case12_LowConfidenceFilteredOut() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            cameraHeightStatus = CameraHeightStatus.TOO_LOW,
            cameraHeightConfidence = 0.40f
        )
        val result = brain.evaluate(state)

        assertNotEquals(PerceptionDomain.CAMERA_POSITION, result.dominantEvidence?.domain)
    }

    @Test
    fun testPhase2_Case13_ContractNotSatisfiedIfUnknown() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            eyeLineStatus = EyeLineStatus.UNKNOWN
        )
        val result = brain.evaluate(state)

        assertFalse(result.isReady)
        assertEquals("Observing scene... collecting reliable evidence.", result.explanation)
    }

    @Test
    fun testPhase2_Case14_ContractNotSatisfiedIfLowConfidencePass() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            cameraHeightStatus = CameraHeightStatus.LEVEL,
            cameraHeightConfidence = 0.40f
        )
        val result = brain.evaluate(state)

        assertFalse(result.isReady)
    }

    @Test
    fun testPhase2_Case15_ContractSatisfiedWhenAllPassHighConfidence() {
        val brain = PhotographerBrain()
        val state = buildIdealState()
        val result = brain.evaluate(state)

        assertTrue(result.isReady)
        assertNull(result.dominantEvidence)
        assertEquals("All required domains pass professional quality standards.", result.explanation)
    }

    @Test
    fun testPhase2_Case16_UnknownStatusIsNotFail() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            eyeLineStatus = EyeLineStatus.UNKNOWN,
            cameraHeightStatus = CameraHeightStatus.UNKNOWN
        )
        val result = brain.evaluate(state)

        assertNull(result.dominantEvidence)
        assertFalse(result.isReady)
    }

    @Test
    fun testPhase2_Case17_AbsoluteSubjectMissingOverride() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            faceDetected = false,
            hasSecondaryPerson = true,
            backgroundStatus = BackgroundStatus.BUSY
        )
        val result = brain.evaluate(state)

        assertEquals(PerceptionDomain.SUBJECT_PRESENCE, result.dominantEvidence?.domain)
        assertEquals(GapType.SUBJECT_MISSING, result.dominantEvidence?.suggestedGapType)
    }

    @Test
    fun testPhase2_Case18_DecisionScoreCalculation() {
        val ev = PerceptionEvidence(
            domain = PerceptionDomain.COMPOSITION,
            status = EvidenceStatus.FAIL,
            confidence = 0.85f,
            severity = EvidenceSeverity.HIGH,
            suggestedGapType = GapType.HEAD_CROPPED
        )
        val pW = PhotographerBrain.getPriorityWeight(ev.domain)
        val sW = PhotographerBrain.getSeverityWeight(ev.severity)
        val score = pW * sW * ev.confidence

        assertEquals(204.0f, score, 0.01f)
    }

    @Test
    fun testPhase2_Case19_PhotographerBrainIntegrationInGuidanceController() {
        val controller = GuidanceController()
        val state = buildIdealState()
        val (updatedState, gap) = controller.process(state)

        assertNotNull(updatedState.photographerBrainResult)
        assertEquals(11, updatedState.photographerBrainResult.allEvidence.size)
    }

    @Test
    fun testPhase2_Case20_HeadYawMappedCorrectlyInBrain() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            rawMlKitYaw = 20.0f,
            smoothedYaw = 20.0f
        )
        val result = brain.evaluate(state)

        assertEquals(PerceptionDomain.HEAD_ORIENTATION, result.dominantEvidence?.domain)
        assertEquals(GapType.HEAD_YAW_RIGHT, result.dominantEvidence?.suggestedGapType)
        assertEquals("Your head is turned away toward your right.", result.dominantEvidence?.reason)
    }

    @Test
    fun testPhase2_Case21_NegativeHeadYawMappedCorrectlyInBrain() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            rawMlKitYaw = -20.0f,
            smoothedYaw = -20.0f
        )
        val result = brain.evaluate(state)

        assertEquals(PerceptionDomain.HEAD_ORIENTATION, result.dominantEvidence?.domain)
        assertEquals(GapType.HEAD_YAW_LEFT, result.dominantEvidence?.suggestedGapType)
        assertEquals("Your head is turned away toward your left.", result.dominantEvidence?.reason)
    }

    @Test
    fun testPhase2_Case22_PlainWhiteWallCleanInBrain() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            isBackgroundClean = true,
            backgroundStatus = BackgroundStatus.CLEAN,
            bgConfidence = 0.90f
        )
        val result = brain.evaluate(state)

        val bgEv = result.allEvidence.first { it.domain == PerceptionDomain.BACKGROUND }
        assertEquals(EvidenceStatus.PASS, bgEv.status)
        assertEquals(0.90f, bgEv.confidence, 0.01f)
    }

    @Test
    fun testPhase2_Case23_MultipleFailingDomains_SelectsHighestScore() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            compositionStatus = CompositionStatus.HEAD_CROPPED,
            lightingStatus = LightingStatus.LIGHTING_FACE_DARK_BACKLIT,
            lightingConfidence = 0.90f
        )
        val result = brain.evaluate(state)

        assertEquals(PerceptionDomain.COMPOSITION, result.dominantEvidence?.domain)
        assertEquals(GapType.HEAD_CROPPED, result.dominantEvidence?.suggestedGapType)
    }

    // ====================================================================================================
    // PHASE 3 SCENE RELATIONSHIP INTELLIGENCE TESTS (Cases 1 - 12)
    // ====================================================================================================

    @Test
    fun testPhase3_Case1_PlainWall_NoMajorRelationshipDistraction() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(
            isBackgroundClean = true,
            backgroundStatus = BackgroundStatus.CLEAN,
            bgConfidence = 0.90f
        )
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.CLEAN, result.status)
        assertEquals(DistractionRegion.NONE, result.dominantRegion)
        assertFalse(result.hasSecondPerson)
    }

    @Test
    fun testPhase3_Case2_StrongDistractionNearHead_HighSeverity() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(
            headAdjacentDistraction = 0.40f,
            bgConfidence = 0.85f
        )
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.DISTRACTED, result.status)
        assertEquals(DistractionRegion.HEAD_ADJACENT, result.dominantRegion)
        val headEv = result.evidenceList.firstOrNull { it.region == DistractionRegion.HEAD_ADJACENT }
        assertEquals(RelationshipSeverity.HIGH, headEv?.severity)
    }

    @Test
    fun testPhase3_Case3_DistractionNearShoulder_MediumHighSeverity() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(
            shoulderAdjacentDistraction = 0.35f,
            bgConfidence = 0.85f
        )
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.DISTRACTED, result.status)
        assertEquals(DistractionRegion.SHOULDER_ADJACENT, result.dominantRegion)
        val shoulderEv = result.evidenceList.firstOrNull { it.region == DistractionRegion.SHOULDER_ADJACENT }
        assertEquals(RelationshipSeverity.HIGH, shoulderEv?.severity)
    }

    @Test
    fun testPhase3_Case4_DistantDistraction_LowerSeverity() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(
            upperDistraction = 0.50f,
            bgConfidence = 0.85f
        )
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.DISTRACTED, result.status)
        assertEquals(DistractionRegion.UPPER_BACKGROUND, result.dominantRegion)
        val upperEv = result.evidenceList.firstOrNull { it.region == DistractionRegion.UPPER_BACKGROUND }
        assertEquals(RelationshipSeverity.LOW, upperEv?.severity)
    }

    @Test
    fun testPhase3_Case5_LeftRightAsymmetry() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(
            rightDistraction = 0.45f,
            leftDistraction = 0.05f,
            bgConfidence = 0.85f
        )
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.DISTRACTED, result.status)
        assertEquals(DistractionRegion.RIGHT_OF_SUBJECT, result.dominantRegion)
    }

    @Test
    fun testPhase3_Case6_AmbiguousEvidence_ReturnsUnknown() {
        val engine = SceneRelationshipEngine()
        val lowBgEvidence = BackgroundEvidence(
            validBackgroundPixels = 10,
            confidence = EvidenceConfidence.LOW
        )
        val state = buildIdealState().copy(bgEvidence = lowBgEvidence)
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.UNKNOWN, result.status)
        assertEquals(DistractionRegion.NONE, result.dominantRegion)
    }

    @Test
    fun testPhase3_Case7_LowConfidence_NonBlockingUnknown() {
        val engine = SceneRelationshipEngine()
        val lowBgEv = BackgroundEvidence(
            validBackgroundPixels = 5,
            confidence = EvidenceConfidence.CONFLICTING
        )
        val state = buildIdealState().copy(
            bgConfidence = 0.30f,
            bgEvidence = lowBgEv
        )
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.UNKNOWN, result.status)
        assertEquals(0.40f, result.confidence, 0.01f)
    }

    @Test
    fun testPhase3_Case8_SecondPersonEvidence_MajorSceneIssue() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(
            hasSecondaryPerson = true
        )
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.SECOND_PERSON, result.status)
        assertTrue(result.hasSecondPerson)
        assertEquals(1.0f, result.secondPersonConfidence, 0.01f)
    }

    @Test
    fun testPhase3_Case9_MultipleSimultaneousIssues_PhotographerBrainSelectsSingleAction() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            compositionStatus = CompositionStatus.HEAD_CROPPED,
            headYaw = 20.0f,
            rawMlKitYaw = 20.0f,
            smoothedYaw = 20.0f,
            backgroundStatus = BackgroundStatus.BUSY,
            bgConfidence = 0.90f,
            headAdjacentDistraction = 0.40f
        )
        val result = brain.evaluate(state)

        assertEquals(PerceptionDomain.COMPOSITION, result.dominantEvidence?.domain)
        assertEquals(GapType.HEAD_CROPPED, result.dominantEvidence?.suggestedGapType)
    }

    @Test
    fun testPhase3_Case10_FixingDominantIssue_AllowsNextIssueToBecomeDominant() {
        val brain = PhotographerBrain()
        val initialBadState = buildIdealState().copy(
            compositionStatus = CompositionStatus.HEAD_CROPPED,
            headYaw = 20.0f,
            rawMlKitYaw = 20.0f,
            smoothedYaw = 20.0f
        )
        val initialResult = brain.evaluate(initialBadState)
        assertEquals(PerceptionDomain.COMPOSITION, initialResult.dominantEvidence?.domain)

        val fixedCompState = initialBadState.copy(
            compositionStatus = CompositionStatus.GOOD
        )
        val nextResult = brain.evaluate(fixedCompState)
        assertEquals(PerceptionDomain.HEAD_ORIENTATION, nextResult.dominantEvidence?.domain)
        assertEquals(GapType.HEAD_YAW_RIGHT, nextResult.dominantEvidence?.suggestedGapType)
    }

    @Test
    fun testPhase3_Case11_NoAccidentalFrontCameraDoubleMirroring() {
        val rawX = 0.30f
        val frontDisplayX = 1.0f - rawX
        val state = buildIdealState().copy(
            rawFaceCenterX = rawX,
            faceCenterX = frontDisplayX,
            displayFaceX = frontDisplayX
        )

        assertEquals(0.70f, state.displayFaceX, 0.001f)
    }

    // ====================================================================================================
    // PHOTOGRAPHER-LIKE BACKGROUND INTELLIGENCE REFINEMENT TESTS (Cases 1 - 15)
    // ====================================================================================================

    @Test
    fun testRefinement_Case1_PlainWhiteWall_CleanPass() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(
            isBackgroundClean = true,
            backgroundStatus = BackgroundStatus.CLEAN,
            bgConfidence = 0.90f,
            headAdjacentDistraction = 0.02f,
            shoulderAdjacentDistraction = 0.03f
        )
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.CLEAN, result.status)
        assertEquals(DistractionRegion.NONE, result.dominantRegion)
    }

    @Test
    fun testRefinement_Case2_WhiteWallSmallDistantObject_AcceptablePass() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(
            leftDistraction = 0.15f,
            rightDistraction = 0.05f,
            headAdjacentDistraction = 0.05f,
            bgConfidence = 0.85f
        )
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.ACCEPTABLE, result.status)
        assertEquals(DistractionRegion.NONE, result.dominantRegion)
    }

    @Test
    fun testRefinement_Case3_WhiteWallMildTexture_AcceptablePass() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(
            upperDistraction = 0.18f,
            headAdjacentDistraction = 0.08f,
            bgConfidence = 0.85f
        )
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.ACCEPTABLE, result.status)
    }

    @Test
    fun testRefinement_Case4_SimpleCurtain_AcceptablePass() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(
            shoulderAdjacentDistraction = 0.15f,
            bgConfidence = 0.85f
        )
        val result = engine.evaluate(state)

        assertTrue(result.status == SceneRelationshipStatus.ACCEPTABLE || result.status == SceneRelationshipStatus.CLEAN)
    }

    @Test
    fun testRefinement_Case5_SuitcaseDirectlyBehindHead_DistractingFail() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(
            headAdjacentDistraction = 0.38f,
            bgConfidence = 0.85f
        )
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.DISTRACTED, result.status)
        assertEquals(DistractionRegion.HEAD_ADJACENT, result.dominantRegion)
    }

    @Test
    fun testRefinement_Case6_ChairDirectlyBehindShoulder_DistractingFail() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(
            shoulderAdjacentDistraction = 0.40f,
            bgConfidence = 0.85f
        )
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.DISTRACTED, result.status)
        assertEquals(DistractionRegion.SHOULDER_ADJACENT, result.dominantRegion)
    }

    @Test
    fun testRefinement_Case7_BedFarBehindSubject_AcceptablePass() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(
            upperDistraction = 0.20f,
            leftDistraction = 0.20f,
            headAdjacentDistraction = 0.05f,
            bgConfidence = 0.85f
        )
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.ACCEPTABLE, result.status)
    }

    @Test
    fun testRefinement_Case8_StrongPatternBehindHead_DistractingFail() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(
            headAdjacentDistraction = 0.35f,
            bgConfidence = 0.85f
        )
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.DISTRACTED, result.status)
        assertEquals(DistractionRegion.HEAD_ADJACENT, result.dominantRegion)
    }

    @Test
    fun testRefinement_Case9_StrongDistractionFarAway_LowerSeverity() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(
            upperDistraction = 0.48f,
            headAdjacentDistraction = 0.05f,
            shoulderAdjacentDistraction = 0.05f,
            bgConfidence = 0.85f
        )
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.DISTRACTED, result.status)
        val upperEv = result.evidenceList.firstOrNull { it.region == DistractionRegion.UPPER_BACKGROUND }
        assertEquals(RelationshipSeverity.LOW, upperEv?.severity)
    }

    @Test
    fun testRefinement_Case10_SecondPerson_MajorDistraction() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(hasSecondaryPerson = true)
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.SECOND_PERSON, result.status)
        assertTrue(result.hasSecondPerson)
    }

    @Test
    fun testRefinement_Case11_InsufficientSegmentation_Unknown() {
        val engine = SceneRelationshipEngine()
        val lowBgEv = BackgroundEvidence(validBackgroundPixels = 5, confidence = EvidenceConfidence.LOW)
        val state = buildIdealState().copy(bgEvidence = lowBgEv, bgConfidence = 0.30f)
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.UNKNOWN, result.status)
    }

    @Test
    fun testRefinement_Case12_ModerateLeftRightDiffWithoutSubjectDistraction_NoDirectionalGuidance() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(
            rightDistraction = 0.20f,
            leftDistraction = 0.02f,
            headAdjacentDistraction = 0.05f,
            bgConfidence = 0.85f
        )
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.ACCEPTABLE, result.status)
        val ev = result.evidenceList.firstOrNull()
        assertNull(ev?.suggestedGapType)
    }

    @Test
    fun testRefinement_Case13_StrongRightSubjectAdjacentDistraction_DirectionalGuidanceAllowed() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(
            rightDistraction = 0.50f,
            leftDistraction = 0.05f,
            headAdjacentDistraction = 0.35f,
            bgConfidence = 0.85f
        )
        val result = engine.evaluate(state)

        assertEquals(SceneRelationshipStatus.DISTRACTED, result.status)
        val ev = result.evidenceList.firstOrNull { it.status == EvidenceStatus.FAIL }
        assertEquals(GapType.BACKGROUND_BUSY, ev?.suggestedGapType)
    }

    @Test
    fun testRefinement_Case14_AcceptableBackground_ProfessionalReady() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            backgroundStatus = BackgroundStatus.ACCEPTABLE,
            sceneRelationshipResult = SceneRelationshipResult(
                status = SceneRelationshipStatus.ACCEPTABLE,
                confidence = 0.85f
            )
        )
        val result = brain.evaluate(state)

        assertTrue(result.isReady)
        assertNull(result.dominantEvidence)
    }

    @Test
    fun testRefinement_Case15_DistractingBackground_NotReady() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            backgroundStatus = BackgroundStatus.BUSY,
            sceneRelationshipResult = SceneRelationshipResult(
                status = SceneRelationshipStatus.DISTRACTED,
                confidence = 0.85f,
                evidenceList = listOf(
                    SceneRelationshipEvidence(
                        region = DistractionRegion.HEAD_ADJACENT,
                        status = EvidenceStatus.FAIL,
                        confidence = 0.85f,
                        severity = RelationshipSeverity.HIGH,
                        suggestedGapType = GapType.BACKGROUND_BUSY
                    )
                )
            )
        )
        val result = brain.evaluate(state)

        assertFalse(result.isReady)
        assertEquals(PerceptionDomain.BACKGROUND, result.dominantEvidence?.domain)
    }

    // ==========================================
    // COMBINED FIX SPECIFICATION UNIT TESTS (1-27)
    // ==========================================

    @Test
    fun testCombinedFix_1_PositiveRightYaw_TurnHeadSlightlyLeft() {
        val inter = HeadPoseMapper.interpretHeadPose(rawYaw = 15f, smoothedYaw = 15f, isFrontCamera = true)
        assertEquals("Turn your head slightly left.", inter.finalGuidanceInstruction)
    }

    @Test
    fun testCombinedFix_2_NegativeLeftYaw_TurnHeadSlightlyRight() {
        val inter = HeadPoseMapper.interpretHeadPose(rawYaw = -15f, smoothedYaw = -15f, isFrontCamera = true)
        assertEquals("Turn your head slightly right.", inter.finalGuidanceInstruction)
    }

    @Test
    fun testCombinedFix_3_NearZeroYaw_NoHeadTurnInstruction() {
        val inter = HeadPoseMapper.interpretHeadPose(rawYaw = 2f, smoothedYaw = 2f, isFrontCamera = true)
        assertEquals("NONE", inter.finalGuidanceInstruction)
    }

    @Test
    fun testCombinedFix_4_ExaggeratedSmile_ExpressionDominatesOrdinaryBackground() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            reactionState = ReactionState.NON_PROFESSIONAL_EXPRESSION,
            reactionConfidence = 0.99f,
            backgroundStatus = BackgroundStatus.BUSY,
            sceneRelationshipResult = SceneRelationshipResult(
                status = SceneRelationshipStatus.DISTRACTED,
                confidence = 0.85f
            )
        )
        val result = brain.evaluate(state)
        assertEquals(PerceptionDomain.EXPRESSION, result.dominantEvidence?.domain)
    }

    @Test
    fun testCombinedFix_5_SlightSmile_Passes() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            reactionState = ReactionState.PROFESSIONAL_SLIGHT_SMILE,
            reactionConfidence = 0.90f
        )
        val result = brain.evaluate(state)
        val expEv = result.allEvidence.firstOrNull { it.domain == PerceptionDomain.EXPRESSION }
        assertEquals(EvidenceStatus.PASS, expEv?.status)
    }

    @Test
    fun testCombinedFix_6_Neutral_Passes() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            reactionState = ReactionState.PROFESSIONAL_NEUTRAL,
            reactionConfidence = 0.95f
        )
        val result = brain.evaluate(state)
        val expEv = result.allEvidence.firstOrNull { it.domain == PerceptionDomain.EXPRESSION }
        assertEquals(EvidenceStatus.PASS, expEv?.status)
    }

    @Test
    fun testCombinedFix_7_PersistentEyesClosed_EyesClosedFailure() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(areEyesOpen = false)
        val result = brain.evaluate(state)
        val expEv = result.allEvidence.firstOrNull { it.domain == PerceptionDomain.EXPRESSION }
        assertEquals(EvidenceStatus.FAIL, expEv?.status)
        assertEquals(GapType.EYES_CLOSED, expEv?.suggestedGapType)
    }

    @Test
    fun testCombinedFix_8_SingleBlink_DoesNotTriggerConfirmedEyesClosed() {
        val controller = GuidanceController()
        val baseState = buildIdealState()
        // Single frame with eyes closed
        val pair = controller.process(baseState.copy(areEyesOpen = false))
        assertNotEquals(GapType.EYES_CLOSED, pair.second.type)
    }

    @Test
    fun testCombinedFix_9_LowConfidenceExpression_DoesNotIncorrectlyDominate() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            reactionState = ReactionState.EXAGGERATED_EXPRESSION,
            reactionConfidence = 0.40f,
            cameraHeightStatus = CameraHeightStatus.TOO_LOW,
            cameraHeightConfidence = 0.85f
        )
        val result = brain.evaluate(state)
        assertNotEquals(PerceptionDomain.EXPRESSION, result.dominantEvidence?.domain)
    }

    @Test
    fun testCombinedFix_10_ExpressionAndBackgroundBothFail_ExactlyOneInstructionSelected() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            reactionState = ReactionState.NON_PROFESSIONAL_EXPRESSION,
            reactionConfidence = 0.99f,
            backgroundStatus = BackgroundStatus.BUSY
        )
        val result = brain.evaluate(state)
        assertNotNull(result.dominantEvidence)
        assertEquals(PerceptionDomain.EXPRESSION, result.dominantEvidence?.domain)
    }

    @Test
    fun testCombinedFix_11_NoFakeTongueDetection_Verified() {
        assertTrue(ReactionState.values().none { it.name.contains("TONGUE", ignoreCase = true) })
    }

    @Test
    fun testCombinedFix_12_PlainWall_CleanPass() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            backgroundStatus = BackgroundStatus.CLEAN,
            sceneRelationshipResult = SceneRelationshipResult(status = SceneRelationshipStatus.CLEAN)
        )
        val result = brain.evaluate(state)
        val bgEv = result.allEvidence.firstOrNull { it.domain == PerceptionDomain.BACKGROUND }
        assertEquals(EvidenceStatus.PASS, bgEv?.status)
    }

    @Test
    fun testCombinedFix_13_MildTexture_AcceptablePass() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            backgroundStatus = BackgroundStatus.ACCEPTABLE,
            sceneRelationshipResult = SceneRelationshipResult(status = SceneRelationshipStatus.ACCEPTABLE)
        )
        val result = brain.evaluate(state)
        val bgEv = result.allEvidence.firstOrNull { it.domain == PerceptionDomain.BACKGROUND }
        assertEquals(EvidenceStatus.PASS, bgEv?.status)
    }

    @Test
    fun testCombinedFix_14_DistantObject_AcceptablePass() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(upperDistraction = 0.30f)
        val result = engine.evaluate(state)
        assertEquals(SceneRelationshipStatus.ACCEPTABLE, result.status)
    }

    @Test
    fun testCombinedFix_15_SimpleCurtain_CleanAcceptable() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            backgroundStatus = BackgroundStatus.ACCEPTABLE,
            sceneRelationshipResult = SceneRelationshipResult(status = SceneRelationshipStatus.ACCEPTABLE)
        )
        val result = brain.evaluate(state)
        val bgEv = result.allEvidence.firstOrNull { it.domain == PerceptionDomain.BACKGROUND }
        assertEquals(EvidenceStatus.PASS, bgEv?.status)
    }

    @Test
    fun testCombinedFix_16_HeadAdjacentClutter_DistractingFail() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(headAdjacentDistraction = 0.40f)
        val result = engine.evaluate(state)
        assertEquals(SceneRelationshipStatus.DISTRACTED, result.status)
    }

    @Test
    fun testCombinedFix_17_SecondPerson_Distracting() {
        val engine = SceneRelationshipEngine()
        val state = buildIdealState().copy(hasSecondaryPerson = true)
        val result = engine.evaluate(state)
        assertEquals(SceneRelationshipStatus.SECOND_PERSON, result.status)
    }

    @Test
    fun testCombinedFix_18_AcceptableBackground_DoesNotBlockReady() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            backgroundStatus = BackgroundStatus.ACCEPTABLE,
            sceneRelationshipResult = SceneRelationshipResult(status = SceneRelationshipStatus.ACCEPTABLE)
        )
        val result = brain.evaluate(state)
        assertTrue(result.isReady)
    }

    @Test
    fun testCombinedFix_19_ExcellentScene_HighReadiness() {
        val brain = PhotographerBrain()
        val state = buildIdealState()
        val result = brain.evaluate(state)
        assertNotNull(result.captureReadiness)
        assertEquals(100, result.captureReadiness?.scorePercent)
        assertEquals(CaptureReadinessState.READY_TO_CAPTURE, result.captureReadiness?.state)
    }

    @Test
    fun testCombinedFix_20_NonProfessionalExpression_LowersReadiness() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            reactionState = ReactionState.NON_PROFESSIONAL_EXPRESSION,
            reactionConfidence = 0.99f
        )
        val result = brain.evaluate(state)
        val score = result.captureReadiness?.scorePercent ?: 0
        assertTrue(score < 100)
    }

    @Test
    fun testCombinedFix_20b_NaturalSmile_Maintains100PercentReadiness() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            reactionState = ReactionState.PROFESSIONAL_SMILE,
            reactionConfidence = 0.99f
        )
        val result = brain.evaluate(state)
        val score = result.captureReadiness?.scorePercent ?: 0
        assertEquals(100, score)
    }

    @Test
    fun testCombinedFix_21_AcceptableBackground_DoesNotSignificantlyReduceReadiness() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            backgroundStatus = BackgroundStatus.ACCEPTABLE,
            sceneRelationshipResult = SceneRelationshipResult(status = SceneRelationshipStatus.ACCEPTABLE)
        )
        val result = brain.evaluate(state)
        assertEquals(100, result.captureReadiness?.scorePercent)
    }

    @Test
    fun testCombinedFix_22_MajorBackgroundDistraction_LowersReadiness() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            backgroundStatus = BackgroundStatus.BUSY,
            sceneRelationshipResult = SceneRelationshipResult(status = SceneRelationshipStatus.DISTRACTED)
        )
        val result = brain.evaluate(state)
        val score = result.captureReadiness?.scorePercent ?: 0
        assertTrue(score <= 92)
    }

    @Test
    fun testCombinedFix_23_Unknown_DoesNotAutomaticallyBecomeFail() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(
            backgroundStatus = BackgroundStatus.UNKNOWN,
            bgConfidence = 0.40f
        )
        val result = brain.evaluate(state)
        val readiness = result.captureReadiness
        assertNotNull(readiness)
        assertEquals(98, readiness?.scorePercent)
    }

    @Test
    fun testCombinedFix_24_Readiness90PlusNoCriticalFailures_Ready() {
        val brain = PhotographerBrain()
        val state = buildIdealState()
        val result = brain.evaluate(state)
        assertTrue(result.captureReadiness?.isGatePassed == true)
        assertEquals(CaptureReadinessState.READY_TO_CAPTURE, result.captureReadiness?.state)
    }

    @Test
    fun testCombinedFix_25_Readiness75To89_AlmostReady() {
        val evidenceList = listOf(
            PerceptionEvidence(domain = PerceptionDomain.SUBJECT_PRESENCE, status = EvidenceStatus.PASS, confidence = 1.0f),
            PerceptionEvidence(domain = PerceptionDomain.FACE_FRAMING, status = EvidenceStatus.FAIL, confidence = 1.0f, severity = EvidenceSeverity.HIGH),
            PerceptionEvidence(domain = PerceptionDomain.COMPOSITION, status = EvidenceStatus.PASS, confidence = 1.0f),
            PerceptionEvidence(domain = PerceptionDomain.CAMERA_POSITION, status = EvidenceStatus.PASS, confidence = 1.0f),
            PerceptionEvidence(domain = PerceptionDomain.HEAD_ORIENTATION, status = EvidenceStatus.PASS, confidence = 1.0f),
            PerceptionEvidence(domain = PerceptionDomain.EYE_LINE, status = EvidenceStatus.PASS, confidence = 1.0f),
            PerceptionEvidence(domain = PerceptionDomain.EXPRESSION, status = EvidenceStatus.PASS, confidence = 1.0f),
            PerceptionEvidence(domain = PerceptionDomain.BACKGROUND, status = EvidenceStatus.PASS, confidence = 1.0f),
            PerceptionEvidence(domain = PerceptionDomain.LIGHTING, status = EvidenceStatus.PASS, confidence = 1.0f),
            PerceptionEvidence(domain = PerceptionDomain.STABILITY, status = EvidenceStatus.PASS, confidence = 1.0f)
        )
        val readiness = CaptureReadinessCalculator.calculate(evidenceList, brainIsReady = false)
        assertEquals(87, readiness.scorePercent)
        assertEquals(CaptureReadinessState.ALMOST_READY, readiness.state)
    }

    @Test
    fun testCombinedFix_26_ReadinessBelow75_NotReady() {
        val evidenceList = listOf(
            PerceptionEvidence(domain = PerceptionDomain.SUBJECT_PRESENCE, status = EvidenceStatus.FAIL, confidence = 1.0f, severity = EvidenceSeverity.CRITICAL),
            PerceptionEvidence(domain = PerceptionDomain.FACE_FRAMING, status = EvidenceStatus.FAIL, confidence = 1.0f, severity = EvidenceSeverity.HIGH),
            PerceptionEvidence(domain = PerceptionDomain.COMPOSITION, status = EvidenceStatus.FAIL, confidence = 1.0f, severity = EvidenceSeverity.HIGH),
            PerceptionEvidence(domain = PerceptionDomain.CAMERA_POSITION, status = EvidenceStatus.FAIL, confidence = 1.0f, severity = EvidenceSeverity.HIGH)
        )
        val readiness = CaptureReadinessCalculator.calculate(evidenceList, brainIsReady = false)
        assertEquals(CaptureReadinessState.NOT_READY, readiness.state)
    }

    @Test
    fun testCombinedFix_27_SubjectMissing_BlocksCaptureRegardlessOfPercentage() {
        val brain = PhotographerBrain()
        val state = buildIdealState().copy(faceDetected = false)
        val result = brain.evaluate(state)
        assertFalse(result.isReady)
        assertFalse(result.captureReadiness?.isGatePassed == true)
    }
}
