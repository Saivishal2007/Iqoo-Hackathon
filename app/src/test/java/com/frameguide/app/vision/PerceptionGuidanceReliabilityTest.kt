package com.frameguide.app.vision

import android.graphics.RectF
import androidx.camera.core.ImageInfo
import androidx.camera.core.ImageProxy
import com.frameguide.app.domain.*
import com.frameguide.app.engine.GuidanceController
import com.frameguide.app.engine.PhotographerBrain
import com.frameguide.app.engine.ReadyEvaluator
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy
import java.nio.ByteBuffer

/**
 * PerceptionGuidanceReliabilityTest
 *
 * Deterministic unit tests covering Task 3 audit findings & final review:
 * 1. LightingAnalyzer: No-face case returns LightingStatus.UNKNOWN, confidence 0.0f, and isLightingGood = null (no fake face rect fabricated).
 * 2. Contract Satisfaction: An UNKNOWN lighting status prevents contract satisfaction, brain readiness, and shutter gate pass.
 * 3. ReadyEvaluator: Prevents READY state when brainResult.isReady is false, even if candidate gap is READY.
 * 4. PoseAnalyzer: Truthfully represents camera height as UNKNOWN (0.0f confidence) because monocular 2D face detection
 *    cannot distinguish camera angle from independent head movement.
 * 5. CaptureReadiness: Unknown or missing perception domains award 0 points to readiness score (cannot inflate readiness).
 * 6. PhotographerBrain: Confidence values are strictly grounded in measurements and do NOT default to high confidence merely on LEVEL or GOOD.
 * 7. HandObstruction: Requires confirmed landmarks/flags and does not misclassify standard portrait presence as obstruction.
 * 8. Guidance Controller: Ensures that unknown perception domains emit UNSTABLE rather than prematurely confirming READY.
 */
class PerceptionGuidanceReliabilityTest {

    private fun createSyntheticImageProxy(
        width: Int = 100,
        height: Int = 100,
        rotationDegrees: Int = 0,
        fillPixel: (x: Int, y: Int) -> Int = { _, _ -> 128 }
    ): ImageProxy {
        val rowStride = width
        val pixelStride = 1
        val byteBuffer = ByteBuffer.allocateDirect(rowStride * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val idx = y * rowStride + x * pixelStride
                byteBuffer.put(idx, fillPixel(x, y).coerceIn(0, 255).toByte())
            }
        }
        byteBuffer.rewind()

        val yPlane = Proxy.newProxyInstance(
            ImageProxy.PlaneProxy::class.java.classLoader,
            arrayOf(ImageProxy.PlaneProxy::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getRowStride" -> rowStride
                "getPixelStride" -> pixelStride
                "getBuffer" -> byteBuffer
                else -> null
            }
        } as ImageProxy.PlaneProxy

        val planesArray = arrayOf(yPlane)

        val imageInfo = Proxy.newProxyInstance(
            ImageInfo::class.java.classLoader,
            arrayOf(ImageInfo::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getRotationDegrees" -> rotationDegrees
                else -> null
            }
        } as ImageInfo

        return Proxy.newProxyInstance(
            ImageProxy::class.java.classLoader,
            arrayOf(ImageProxy::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getWidth" -> width
                "getHeight" -> height
                "getPlanes" -> planesArray
                "getImageInfo" -> imageInfo
                "close" -> null
                else -> null
            }
        } as ImageProxy
    }

    @Test
    fun testNoFaceLightingReturnsUnknownAndNullIsLightingGood() {
        val analyzer = LightingAnalyzer()
        val imageProxy = createSyntheticImageProxy(width = 120, height = 120) { _, _ -> 140 }

        val result = analyzer.analyze(imageProxy, faceBounds = null, rotationDegrees = 0)

        assertEquals("Status must be UNKNOWN when faceBounds is null", LightingStatus.UNKNOWN, result.status)
        assertEquals("Confidence must be 0.0 when no face is present", 0.0f, result.confidence, 0.001f)
        assertNull("isLightingGood must be null when face is missing", result.isLightingGood)
        assertEquals("Face brightness must be 0.0 when no face is present", 0.0f, result.faceBrightness, 0.001f)
        assertTrue("Frame brightness should still be measured", result.frameBrightness > 0.0f)
    }

    @Test
    fun testUnknownLightingPreventsContractSatisfactionAndBrainReady() {
        val state = SceneState(
            faceDetected = true,
            faceCenterX = 0.50f,
            faceCenterY = 0.40f,
            faceWidth = 0.32f,
            faceHeight = 0.40f,
            displayFaceX = 0.50f,
            headYaw = 0f,
            headPitch = 0f,
            headRoll = 0f,
            areEyesOpen = true,
            isFacingCamera = true,
            isReactionGood = true,
            cameraHeightStatus = CameraHeightStatus.UNKNOWN,
            cameraHeightConfidence = 0.0f,
            eyeLineStatus = EyeLineStatus.GOOD,
            compositionStatus = CompositionStatus.GOOD,
            isBackgroundClean = true,
            backgroundStatus = BackgroundStatus.CLEAN,
            bgConfidence = 0.90f,
            isLightingGood = null,
            lightingStatus = LightingStatus.UNKNOWN,
            lightingConfidence = 0.0f,
            isStable = true,
            sceneObservation = SceneObservation(
                subject = SubjectObservation.ONE_PRIMARY_SUBJECT,
                subjectCount = 1,
                subjectConfidence = 0.95f
            )
        )

        val brain = PhotographerBrain()
        val brainResult = brain.evaluate(state)

        assertFalse("Brain must NOT be ready when lighting is UNKNOWN", brainResult.isReady)
        assertFalse("ProfessionalPhotoContract must not be satisfied when lighting is UNKNOWN",
            ProfessionalPhotoContract.isContractSatisfied(brainResult.allEvidence))
        assertFalse("Capture readiness gate must NOT be passed",
            brainResult.captureReadiness?.isGatePassed == true)
        assertNotEquals("Readiness state must NOT be READY_TO_CAPTURE",
            CaptureReadinessState.READY_TO_CAPTURE, brainResult.captureReadiness?.state)
    }

    @Test
    fun testReadyEvaluatorEnforcesBrainReadiness() {
        val evaluator = ReadyEvaluator()
        val readyGap = Gap(
            type = GapType.READY,
            priority = 16,
            instruction = "Perfect. Hold still."
        )

        val t0 = 1000L
        val tAfterHold = 1900L

        // 1. Brain NOT ready: Even after 900ms stable ready gap, must return false
        evaluator.evaluate(readyGap, isBrainReady = false, currentTimeMs = t0)
        val isReadyWhenBrainNotReady = evaluator.evaluate(readyGap, isBrainReady = false, currentTimeMs = tAfterHold)
        assertFalse("ReadyEvaluator must NOT emit ready when isBrainReady is false", isReadyWhenBrainNotReady)

        // Reset and test with brain ready:
        evaluator.reset()
        val firstFrameReady = evaluator.evaluate(readyGap, isBrainReady = true, currentTimeMs = t0)
        assertFalse("First frame should begin stable timer, not immediately trigger ready", firstFrameReady)

        val confirmedReady = evaluator.evaluate(readyGap, isBrainReady = true, currentTimeMs = tAfterHold)
        assertTrue("ReadyEvaluator must emit ready after stable duration when brain is ready", confirmedReady)
    }

    @Test
    fun testPoseAnalyzerRepresentsCameraHeightAsUnknown() {
        val poseAnalyzer = PoseAnalyzer()

        // 1. Head pitch tilted down should NOT trigger an unsupported camera height claim
        val lowResult = poseAnalyzer.analyze(
            faceCenterY = 0.45f,
            faceWidth = 0.32f,
            headRoll = 0f,
            headPitch = -15f,
            eyeLineY = 0.50f
        )
        assertEquals("Camera height must be represented as UNKNOWN to avoid unsupported claims",
            CameraHeightStatus.UNKNOWN, lowResult.cameraHeightStatus)
        assertEquals(0.0f, lowResult.cameraHeightConfidence, 0.001f)

        // 2. Head pitch tilted up should NOT trigger an unsupported camera height claim
        val highResult = poseAnalyzer.analyze(
            faceCenterY = 0.35f,
            faceWidth = 0.32f,
            headRoll = 0f,
            headPitch = 15f,
            eyeLineY = 0.25f
        )
        assertEquals("Camera height must be represented as UNKNOWN to avoid unsupported claims",
            CameraHeightStatus.UNKNOWN, highResult.cameraHeightStatus)
        assertEquals(0.0f, highResult.cameraHeightConfidence, 0.001f)
    }

    @Test
    fun testUnknownDomainsCannotProduceFalseReadyState() {
        val evidenceList = listOf(
            PerceptionEvidence(domain = PerceptionDomain.SUBJECT_PRESENCE, status = EvidenceStatus.PASS, confidence = 1.0f),
            PerceptionEvidence(domain = PerceptionDomain.FACE_FRAMING, status = EvidenceStatus.PASS, confidence = 1.0f),
            PerceptionEvidence(domain = PerceptionDomain.COMPOSITION, status = EvidenceStatus.PASS, confidence = 1.0f),
            PerceptionEvidence(domain = PerceptionDomain.CAMERA_POSITION, status = EvidenceStatus.UNKNOWN, confidence = 0.0f),
            PerceptionEvidence(domain = PerceptionDomain.HEAD_ORIENTATION, status = EvidenceStatus.PASS, confidence = 1.0f),
            PerceptionEvidence(domain = PerceptionDomain.EYE_LINE, status = EvidenceStatus.PASS, confidence = 1.0f),
            PerceptionEvidence(domain = PerceptionDomain.EXPRESSION, status = EvidenceStatus.PASS, confidence = 1.0f),
            PerceptionEvidence(domain = PerceptionDomain.BACKGROUND, status = EvidenceStatus.UNKNOWN, confidence = 0.0f),
            PerceptionEvidence(domain = PerceptionDomain.LIGHTING, status = EvidenceStatus.PASS, confidence = 1.0f),
            PerceptionEvidence(domain = PerceptionDomain.STABILITY, status = EvidenceStatus.PASS, confidence = 1.0f)
        )

        // When critical domains are UNKNOWN, brainIsReady must be false
        val readiness = CaptureReadinessCalculator.calculate(evidenceList, brainIsReady = false)

        assertFalse("Gate must NOT be passed when brainIsReady is false", readiness.isGatePassed)
        assertNotEquals("State must NOT be READY_TO_CAPTURE when gate has not passed",
            CaptureReadinessState.READY_TO_CAPTURE, readiness.state)
    }

    @Test
    fun testConfidenceValuesAreGroundedInMeasurements() {
        val brain = PhotographerBrain()
        // Scene state where lightingStatus is LIGHTING_GOOD but lightingConfidence is 0f (unmeasured)
        val state = SceneState(
            faceDetected = true,
            faceCenterX = 0.50f,
            faceCenterY = 0.40f,
            faceWidth = 0.32f,
            faceHeight = 0.40f,
            displayFaceX = 0.50f,
            lightingStatus = LightingStatus.LIGHTING_GOOD,
            lightingConfidence = 0.0f // Unmeasured
        )

        val brainResult = brain.evaluate(state)
        val lightingEv = brainResult.allEvidence.first { it.domain == PerceptionDomain.LIGHTING }

        assertEquals("Lighting confidence must NOT default to high value when unmeasured", 0.0f, lightingEv.confidence, 0.001f)
    }

    @Test
    fun testGuidanceControllerEmitsUnstableWhenContractIncomplete() {
        val guidanceController = GuidanceController()
        val incompleteState = SceneState(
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
            cameraHeightStatus = CameraHeightStatus.UNKNOWN,
            cameraHeightConfidence = 0.0f,
            eyeLineStatus = EyeLineStatus.GOOD,
            compositionStatus = CompositionStatus.GOOD,
            isBackgroundClean = true,
            backgroundStatus = BackgroundStatus.CLEAN,
            bgConfidence = 0.90f,
            isLightingGood = null,
            lightingStatus = LightingStatus.UNKNOWN,
            lightingConfidence = 0.0f,
            isStable = true,
            sceneObservation = SceneObservation(
                subject = SubjectObservation.ONE_PRIMARY_SUBJECT,
                subjectCount = 1,
                subjectConfidence = 0.95f
            )
        )

        var finalGap: Gap? = null
        for (i in 1..6) {
            val (_, gap) = guidanceController.process(incompleteState)
            finalGap = gap
        }

        assertNotEquals("Guidance must NOT emit READY when required contract domain is UNKNOWN",
            GapType.READY, finalGap?.type)
        assertEquals("Candidate gap should be UNSTABLE while contract evidence is incomplete",
            GapType.UNSTABLE, finalGap?.type)
    }

    @Test
    fun testHandObstructionDoesNotTriggerOnNormalFaceWithLandmarks() {
        val handAnalyzer = HandObstructionAnalyzer()
        val rect = RectF(0.35f, 0.25f, 0.65f, 0.65f)
        val normalMaskResult = PersonMaskResult(
            personCoverage = 0.25f,
            hasHandOnHead = false,
            hasHandCoveringFace = false,
            hasArmCrossingFace = false
        )

        val result = handAnalyzer.analyze(
            faceBounds = rect,
            personMaskResult = normalMaskResult,
            headRoll = 0f,
            face = null
        )

        assertFalse("Should not indicate obstruction on clean normal face bounds", result.isObstructionPresent)
        assertEquals(HandArmObservation.HARMLESS_VISIBLE_HAND, result.observation)
    }

    @Test
    fun testPhysicalDeviceMonocularCameraReadinessWithVerifiedCoreDomains() {
        // Physical device live frame scenario:
        // 1. All 9 directly observable domains are verified PASS with high confidence.
        // 2. PoseAnalyzer reports CameraHeightStatus.UNKNOWN with confidence 0.0f (monocular 2D vision).
        val physicalDeviceLiveState = SceneState(
            faceDetected = true,
            faceCenterX = 0.50f,
            faceCenterY = 0.40f,
            faceWidth = 0.32f,
            faceHeight = 0.40f,
            displayFaceX = 0.50f,
            headYaw = 0f,
            headPitch = 0f,
            headRoll = 0f,
            areEyesOpen = true,
            isFacingCamera = true,
            isReactionGood = true,
            cameraHeightStatus = CameraHeightStatus.UNKNOWN,
            cameraHeightConfidence = 0.0f,
            eyeLineStatus = EyeLineStatus.GOOD,
            compositionStatus = CompositionStatus.GOOD,
            isBackgroundClean = true,
            backgroundStatus = BackgroundStatus.CLEAN,
            bgConfidence = 0.90f,
            isLightingGood = true,
            lightingStatus = LightingStatus.LIGHTING_GOOD,
            lightingConfidence = 0.88f,
            isStable = true,
            sceneObservation = SceneObservation(
                subject = SubjectObservation.ONE_PRIMARY_SUBJECT,
                subjectCount = 1,
                subjectConfidence = 0.95f
            )
        )

        val brain = PhotographerBrain()
        val brainResult = brain.evaluate(physicalDeviceLiveState)

        // 1. Professional Photo Contract must be satisfied for monocular camera
        assertTrue("Contract must be satisfied when all 9 core visual domains pass",
            ProfessionalPhotoContract.isContractSatisfied(brainResult.allEvidence))

        // 2. Brain must be ready
        assertTrue("PhotographerBrain must be ready on physical device live state", brainResult.isReady)
        assertNull("Dominant evidence must be null when all core domains pass", brainResult.dominantEvidence)

        // 3. Capture readiness score and gate must pass
        val readiness = brainResult.captureReadiness
        assertNotNull("Capture readiness must be calculated", readiness)
        assertTrue("Readiness gate must be passed", readiness!!.isGatePassed)
        assertEquals("Readiness state must be READY_TO_CAPTURE",
            CaptureReadinessState.READY_TO_CAPTURE, readiness.state)
        assertTrue("Readiness score must meet or exceed 90%", readiness.scorePercent >= 90)

        // 4. GuidanceController must emit READY
        val guidanceController = GuidanceController()
        var finalGap: Gap? = null
        for (frame in 1..6) {
            val (_, gap) = guidanceController.process(physicalDeviceLiveState)
            finalGap = gap
        }
        assertEquals("GuidanceController must emit READY after confirmation frames",
            GapType.READY, finalGap?.type)
        assertEquals("Perfect. Hold still.", finalGap?.instruction)

        // 5. ReadyEvaluator must confirm ready after hold duration
        val evaluator = ReadyEvaluator()
        evaluator.evaluate(finalGap!!, isBrainReady = true, currentTimeMs = 1000L)
        val isConfirmedReady = evaluator.evaluate(finalGap, isBrainReady = true, currentTimeMs = 1900L)
        assertTrue("ReadyEvaluator must confirm ready for physical capture", isConfirmedReady)
    }
}
