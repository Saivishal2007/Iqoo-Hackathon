package com.frameguide.app.vision

import android.graphics.RectF
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.frameguide.app.domain.SceneState
import java.nio.ByteBuffer
import kotlin.math.abs

class FrameAnalyzer(
    var isFrontCamera: Boolean = true,
    private val detectorOverride: FaceDetector? = null,
    private val maskProviderOverride: PersonMaskProvider? = null,
    private val onStateUpdated: (SceneState) -> Unit
) : ImageAnalysis.Analyzer, AutoCloseable {

    @Volatile
    private var isClosed = false

    private val detector: FaceDetector? = detectorOverride ?: try {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.15f)
            .build()
        FaceDetection.getClient(options)
    } catch (e: Throwable) {
        null
    }
    private val personMaskProvider = maskProviderOverride ?: PersonMaskProvider()
    private val expressionAnalyzer = ExpressionAnalyzer()
    private val reactionAnalyzer = ReactionAnalyzer()
    private val poseAnalyzer = PoseAnalyzer()
    private val handObstructionAnalyzer = HandObstructionAnalyzer()
    private val backgroundAnalyzer = BackgroundAnalyzer()
    private val lightingAnalyzer = LightingAnalyzer()
    private val professionalQualityEngine = ProfessionalHeadshotQualityEngine()

    private var lastCenterX: Float = 0.5f
    private var lastCenterY: Float = 0.5f
    private var lastTimestamp: Long = 0L

    private var lastAnalysisTimeMs: Long = 0L
    private companion object {
        const val MIN_ANALYSIS_INTERVAL_MS = 100L // 10 FPS
    }

    private var lastFaceBounds: RectF? = null

    fun getDisplayFaceCenterX(rawX: Float, isFront: Boolean): Float {
        return if (isFront) (1.0f - rawX) else rawX
    }

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        if (isClosed) {
            imageProxy.close()
            return
        }

        val now = System.currentTimeMillis()
        if (now - lastAnalysisTimeMs < MIN_ANALYSIS_INTERVAL_MS) {
            imageProxy.close()
            return
        }
        lastAnalysisTimeMs = now

        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }

        val rotationDegrees = imageProxy.imageInfo.rotationDegrees
        val image = InputImage.fromMediaImage(mediaImage, rotationDegrees)

        val rawWidth = if (rotationDegrees == 90 || rotationDegrees == 270) imageProxy.height else imageProxy.width
        val rawHeight = if (rotationDegrees == 90 || rotationDegrees == 270) imageProxy.width else imageProxy.height

        // 1. Obtain current mask result from PersonMaskProvider
        val currentMaskResult = personMaskProvider.latestMaskResult

        // 2. Coordinated lifecycle: Check if segmentation can be scheduled on this frame
        val canSegment = personMaskProvider.tryAcquireSegmentation()
        val expectedTasks = if (canSegment) 2 else 1
        val closer = ImageProxyCloser(imageProxy, expectedTasks)

        val activeDetector = detector
        if (activeDetector == null) {
            closer.close()
            return
        }

        try {
            if (canSegment) {
                personMaskProvider.processSegmentationAsync(image, lastFaceBounds) {
                    closer.taskCompleted()
                }
            }

            // 3. Process face detection & synchronous YUV analysis on open imageProxy
            activeDetector.process(image)
                .addOnSuccessListener { faces ->
                    try {
                        val primaryFace = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                        val hasSecondaryPerson = faces.size > 1

                        if (primaryFace != null) {
                            val uprightBounds = computeUprightBounds(primaryFace.boundingBox, rawWidth, rawHeight)
                            lastFaceBounds = uprightBounds

                            val bgResult = try {
                                backgroundAnalyzer.analyze(
                                    imageProxy = imageProxy,
                                    faceBounds = uprightBounds,
                                    hasSecondaryPerson = hasSecondaryPerson,
                                    personMaskResult = currentMaskResult,
                                    rotationDegrees = rotationDegrees
                                )
                            } catch (e: Exception) {
                                backgroundAnalyzer.defaultUnknown(hasSecondaryPerson = hasSecondaryPerson, maskResult = currentMaskResult)
                            }

                            val lightResult = try {
                                lightingAnalyzer.analyze(
                                    imageProxy = imageProxy,
                                    faceBounds = uprightBounds,
                                    rotationDegrees = rotationDegrees
                                )
                            } catch (e: Exception) {
                                lightingAnalyzer.defaultLighting()
                            }

                            val state = processFace(primaryFace, rawWidth, rawHeight, rotationDegrees, lightResult, bgResult, hasSecondaryPerson, currentMaskResult)
                            onStateUpdated(state)
                        } else {
                            lastFaceBounds = null

                            val bgResult = try {
                                backgroundAnalyzer.analyze(
                                    imageProxy = imageProxy,
                                    faceBounds = null,
                                    hasSecondaryPerson = hasSecondaryPerson,
                                    personMaskResult = currentMaskResult,
                                    rotationDegrees = rotationDegrees
                                )
                            } catch (e: Exception) {
                                backgroundAnalyzer.defaultUnknown(hasSecondaryPerson = hasSecondaryPerson, maskResult = currentMaskResult)
                            }

                            val lightResult = try {
                                lightingAnalyzer.analyze(
                                    imageProxy = imageProxy,
                                    faceBounds = null,
                                    rotationDegrees = rotationDegrees
                                )
                            } catch (e: Exception) {
                                lightingAnalyzer.defaultLighting()
                            }

                            val baseState = SceneState(
                                faceDetected = false,
                                isFrontCamera = isFrontCamera,
                                brightness = lightResult.frameBrightness,
                                isLightingGood = lightResult.isLightingGood,
                                lightingStatus = lightResult.status,
                                faceBrightness = lightResult.faceBrightness,
                                frameBrightness = lightResult.frameBrightness,
                                darkPixelPct = lightResult.darkPixelPct,
                                brightPixelPct = lightResult.brightPixelPct,
                                isBackgroundClean = bgResult.isBackgroundClean,
                                backgroundStatus = bgResult.status,
                                bgCleanScore = bgResult.cleanScore,
                                bgBrightness = bgResult.brightness,
                                bgEdgeDensity = bgResult.edgeDensity,
                                bgColorVariance = bgResult.colorVariance,
                                bgRegionalConsistency = bgResult.regionalConsistency,
                                personMaskCoverage = bgResult.personMaskCoverage,
                                validBgPixelsPct = bgResult.validBgPixelsPct,
                                localBgUniformity = bgResult.localBgUniformity,
                                localEdgeDensity = bgResult.localEdgeDensity,
                                textureComplexity = bgResult.textureComplexity,
                                nearbyDistractionScore = bgResult.nearbyDistractionScore,
                                hasSecondaryPerson = bgResult.hasSecondaryPerson,
                                headAdjacentDistraction = bgResult.headAdjacentDistraction,
                                shoulderAdjacentDistraction = bgResult.shoulderAdjacentDistraction,
                                leftDistraction = bgResult.leftDistraction,
                                rightDistraction = bgResult.rightDistraction,
                                upperDistraction = bgResult.upperDistraction,
                                bgTemporalState = bgResult.temporalState,
                                bgEvidence = bgResult.evidence,
                                latestMaskResult = currentMaskResult,
                                reactionState = ReactionState.UNKNOWN,
                                reactionConfidence = 0.0f,
                                isReactionGood = false,
                                rawImageWidth = rawWidth,
                                rawImageHeight = rawHeight
                            )
                            val qualityResult = professionalQualityEngine.evaluate(baseState)
                            onStateUpdated(
                                baseState.copy(
                                    professionalStatus = qualityResult.status,
                                    dominantIssue = qualityResult.dominantIssue,
                                    compositionQuality = qualityResult.compositionQuality,
                                    cameraPerspectiveQuality = qualityResult.cameraPerspectiveQuality,
                                    subjectPresentationQuality = qualityResult.subjectPresentationQuality,
                                    backgroundQuality = qualityResult.backgroundQuality,
                                    lightingQuality = qualityResult.lightingQuality,
                                    stabilityQuality = qualityResult.stabilityQuality
                                )
                            )
                        }
                    } catch (e: Exception) {
                        onStateUpdated(SceneState(faceDetected = false, isLightingGood = null, isFrontCamera = isFrontCamera))
                    }
                }
                .addOnFailureListener {
                    onStateUpdated(
                        SceneState(
                            faceDetected = false,
                            isFrontCamera = isFrontCamera,
                            brightness = 0.5f,
                            isLightingGood = null
                        )
                    )
                }
                .addOnCompleteListener {
                    closer.taskCompleted()
                }
        } catch (e: Exception) {
            closer.close()
        }
    }

    override fun close() {
        if (isClosed) return
        isClosed = true
        try {
            detector?.close()
        } catch (e: Exception) { /* Ignore */ }
        try {
            personMaskProvider.close()
        } catch (e: Exception) { /* Ignore */ }
    }

    fun computeUprightBounds(bounds: android.graphics.Rect, frameWidth: Int, frameHeight: Int): RectF {
        if (frameWidth <= 0 || frameHeight <= 0) {
            val r = RectF()
            r.left = 0f; r.top = 0f; r.right = 0f; r.bottom = 0f
            return r
        }
        val left = (bounds.left.toFloat() / frameWidth.toFloat()).coerceIn(0f, 1f)
        val top = (bounds.top.toFloat() / frameHeight.toFloat()).coerceIn(0f, 1f)
        val right = (bounds.right.toFloat() / frameWidth.toFloat()).coerceIn(0f, 1f)
        val bottom = (bounds.bottom.toFloat() / frameHeight.toFloat()).coerceIn(0f, 1f)
        val r = RectF()
        r.left = minOf(left, right)
        r.top = minOf(top, bottom)
        r.right = maxOf(left, right)
        r.bottom = maxOf(top, bottom)
        return r
    }

    fun computeNormalizedBounds(bounds: android.graphics.Rect, frameWidth: Int, frameHeight: Int): RectF {
        val upright = computeUprightBounds(bounds, frameWidth, frameHeight)
        return ImageCoordinates.uprightToDisplayRect(upright, isFrontCamera)
    }

    private fun processFace(
        face: Face,
        frameWidth: Int,
        frameHeight: Int,
        rotationDegrees: Int,
        lightResult: LightingResult,
        bgResult: BackgroundResult,
        hasSecondaryPerson: Boolean = false,
        maskResult: PersonMaskResult = PersonMaskResult()
    ): SceneState {
        val uprightBounds = computeUprightBounds(face.boundingBox, frameWidth, frameHeight)
        val displayBounds = ImageCoordinates.uprightToDisplayRect(uprightBounds, isFrontCamera)

        val fw = abs(uprightBounds.right - uprightBounds.left)
        val fh = abs(uprightBounds.bottom - uprightBounds.top)
        val rawCx = (uprightBounds.left + uprightBounds.right) / 2.0f
        val cy = (uprightBounds.top + uprightBounds.bottom) / 2.0f
        val displayCx = (displayBounds.left + displayBounds.right) / 2.0f

        val faceTop = uprightBounds.top
        val estHeadTop = (faceTop - (fh * 0.35f)).coerceAtLeast(0f)
        val headroomEst = estHeadTop
        val shouldersVis = !((cy + fh / 2.0f > 0.90f) && (fw > 0.40f))

        val eyeLineY = (faceTop + (fh * 0.35f)).coerceIn(0f, 1f)
        val eyeLineStatus = when {
            eyeLineY < 0.28f -> com.frameguide.app.domain.EyeLineStatus.TOO_HIGH
            eyeLineY > 0.50f -> com.frameguide.app.domain.EyeLineStatus.TOO_LOW
            else -> com.frameguide.app.domain.EyeLineStatus.GOOD
        }

        val exprResult = expressionAnalyzer.analyze(face, isFrontCamera)
        val reactionResult = reactionAnalyzer.analyze(face)
        val poseResult = poseAnalyzer.analyze(
            faceCenterY = cy,
            faceWidth = fw,
            headRoll = exprResult.headRoll,
            headPitch = exprResult.headPitch,
            eyeLineY = eyeLineY
        )

        val now = System.currentTimeMillis()
        val dt = (now - lastTimestamp).coerceAtLeast(1)
        val deltaShift = abs(displayCx - lastCenterX) + abs(cy - lastCenterY)
        val velocity = deltaShift / (dt / 1000.0f)
        val isStable = velocity < 0.35f

        lastCenterX = displayCx
        lastCenterY = cy
        lastTimestamp = now

        val compStatus = when {
            fw < 0.22f || fw > 0.50f -> com.frameguide.app.domain.CompositionStatus.GOOD
            estHeadTop <= 0.005f && faceTop < 0.05f -> com.frameguide.app.domain.CompositionStatus.HEAD_CROPPED
            estHeadTop < 0.04f && faceTop < 0.12f -> com.frameguide.app.domain.CompositionStatus.HEADROOM_TOO_SMALL
            estHeadTop > 0.22f -> com.frameguide.app.domain.CompositionStatus.HEADROOM_TOO_LARGE
            !shouldersVis -> com.frameguide.app.domain.CompositionStatus.SHOULDERS_MISSING
            else -> com.frameguide.app.domain.CompositionStatus.GOOD
        }

        val cameraDistanceStatus = when {
            fw < 0.22f -> com.frameguide.app.domain.CameraDistanceStatus.TOO_FAR
            fw > 0.55f -> com.frameguide.app.domain.CameraDistanceStatus.TOO_CLOSE
            else -> com.frameguide.app.domain.CameraDistanceStatus.GOOD
        }

        val profCompStatus = when {
            compStatus == com.frameguide.app.domain.CompositionStatus.HEAD_CROPPED -> com.frameguide.app.domain.ProfessionalCompositionStatus.HEAD_CROPPED
            compStatus == com.frameguide.app.domain.CompositionStatus.HEADROOM_TOO_SMALL -> com.frameguide.app.domain.ProfessionalCompositionStatus.HEADROOM_LOW
            compStatus == com.frameguide.app.domain.CompositionStatus.HEADROOM_TOO_LARGE -> com.frameguide.app.domain.ProfessionalCompositionStatus.HEADROOM_HIGH
            compStatus == com.frameguide.app.domain.CompositionStatus.SHOULDERS_MISSING -> com.frameguide.app.domain.ProfessionalCompositionStatus.SHOULDERS_INSUFFICIENT
            cameraDistanceStatus == com.frameguide.app.domain.CameraDistanceStatus.TOO_FAR -> com.frameguide.app.domain.ProfessionalCompositionStatus.TOO_WIDE
            cameraDistanceStatus == com.frameguide.app.domain.CameraDistanceStatus.TOO_CLOSE -> com.frameguide.app.domain.ProfessionalCompositionStatus.TOO_TIGHT
            eyeLineStatus == com.frameguide.app.domain.EyeLineStatus.TOO_HIGH -> com.frameguide.app.domain.ProfessionalCompositionStatus.EYE_LINE_HIGH
            eyeLineStatus == com.frameguide.app.domain.EyeLineStatus.TOO_LOW -> com.frameguide.app.domain.ProfessionalCompositionStatus.EYE_LINE_LOW
            else -> com.frameguide.app.domain.ProfessionalCompositionStatus.GOOD
        }

        val handResult = handObstructionAnalyzer.analyze(uprightBounds, maskResult, exprResult.headRoll, face)

        val subjectObs = when {
            hasSecondaryPerson -> com.frameguide.app.domain.SubjectObservation.SECOND_PERSON_DETECTED
            else -> com.frameguide.app.domain.SubjectObservation.ONE_PRIMARY_SUBJECT
        }

        val sceneObs = com.frameguide.app.domain.SceneObservation(
            subject = subjectObs,
            subjectCount = if (hasSecondaryPerson) 2 else 1,
            subjectConfidence = 0.95f,
            handArm = handResult.observation,
            handArmConfidence = handResult.confidence,
            posture = poseResult.postureObservation,
            postureConfidence = 0.85f,
            headPose = when {
                exprResult.userVisibleYaw > 12f -> com.frameguide.app.domain.HeadPoseObservation.HEAD_TURNED_RIGHT
                exprResult.userVisibleYaw < -12f -> com.frameguide.app.domain.HeadPoseObservation.HEAD_TURNED_LEFT
                abs(exprResult.headRoll ?: 0f) > 8f -> com.frameguide.app.domain.HeadPoseObservation.HEAD_TILTED
                else -> com.frameguide.app.domain.HeadPoseObservation.FACING_FORWARD
            },
            headPoseConfidence = 0.90f,
            eyes = when {
                exprResult.areEyesOpen == false -> com.frameguide.app.domain.EyeObservation.EYES_CLOSED
                exprResult.isFacingCamera == false -> com.frameguide.app.domain.EyeObservation.LOOKING_AWAY
                else -> com.frameguide.app.domain.EyeObservation.EYES_OPEN
            },
            eyesConfidence = 0.90f,
            expression = when (reactionResult.reactionState) {
                ReactionState.EXAGGERATED_EXPRESSION -> com.frameguide.app.domain.ExpressionObservation.EXAGGERATED_EXPRESSION
                ReactionState.UNNATURAL_EXPRESSION -> com.frameguide.app.domain.ExpressionObservation.UNNATURAL_EXPRESSION
                else -> com.frameguide.app.domain.ExpressionObservation.NEUTRAL_NATURAL
            },
            expressionConfidence = reactionResult.confidence.coerceAtLeast(0.80f),
            background = when {
                hasSecondaryPerson -> com.frameguide.app.domain.BackgroundObservation.SECOND_PERSON_BACKGROUND
                bgResult.status == BackgroundStatus.BUSY -> com.frameguide.app.domain.BackgroundObservation.DISTRACTING_OBJECT_HEAD
                bgResult.status == BackgroundStatus.ACCEPTABLE -> com.frameguide.app.domain.BackgroundObservation.ACCEPTABLE
                else -> com.frameguide.app.domain.BackgroundObservation.CLEAN
            },
            backgroundConfidence = bgResult.confidence,
            composition = when (compStatus) {
                com.frameguide.app.domain.CompositionStatus.HEAD_CROPPED -> com.frameguide.app.domain.CompositionObservation.HEAD_CROPPED
                com.frameguide.app.domain.CompositionStatus.HEADROOM_TOO_SMALL -> com.frameguide.app.domain.CompositionObservation.HEADROOM_TOO_SMALL
                com.frameguide.app.domain.CompositionStatus.HEADROOM_TOO_LARGE -> com.frameguide.app.domain.CompositionObservation.HEADROOM_TOO_LARGE
                com.frameguide.app.domain.CompositionStatus.SHOULDERS_MISSING -> com.frameguide.app.domain.CompositionObservation.SHOULDERS_MISSING
                else -> com.frameguide.app.domain.CompositionObservation.BALANCED
            },
            compositionConfidence = 0.90f,
            cameraPosition = when (poseResult.cameraHeightStatus) {
                com.frameguide.app.domain.CameraHeightStatus.TOO_LOW -> com.frameguide.app.domain.CameraPositionObservation.TOO_LOW
                com.frameguide.app.domain.CameraHeightStatus.TOO_HIGH -> com.frameguide.app.domain.CameraPositionObservation.TOO_HIGH
                com.frameguide.app.domain.CameraHeightStatus.LEVEL -> com.frameguide.app.domain.CameraPositionObservation.LEVEL
                else -> com.frameguide.app.domain.CameraPositionObservation.UNKNOWN
            },
            cameraPositionConfidence = poseResult.cameraHeightConfidence,
            lighting = when (lightResult.status) {
                LightingStatus.LIGHTING_FACE_DARK_BACKLIT -> com.frameguide.app.domain.LightingObservation.FACE_DARK_BACKLIT
                LightingStatus.LIGHTING_TOO_DARK -> com.frameguide.app.domain.LightingObservation.TOO_DARK
                LightingStatus.LIGHTING_TOO_BRIGHT -> com.frameguide.app.domain.LightingObservation.TOO_BRIGHT
                else -> com.frameguide.app.domain.LightingObservation.BALANCED
            },
            lightingConfidence = lightResult.confidence,
            stability = if (isStable) com.frameguide.app.domain.StabilityObservation.STABLE else com.frameguide.app.domain.StabilityObservation.UNSTABLE,
            stabilityConfidence = (1.0f - velocity).coerceIn(0.50f, 1.0f)
        )

        val baseState = SceneState(
            faceDetected = true,
            faceBoundsNormalized = displayBounds,
            rawFaceCenterX = rawCx.coerceIn(0f, 1f),
            faceCenterX = displayCx.coerceIn(0f, 1f),
            faceCenterY = cy.coerceIn(0f, 1f),
            faceWidth = fw.coerceIn(0f, 1f),
            faceHeight = fh.coerceIn(0f, 1f),
            isFrontCamera = isFrontCamera,

            // Composition Telemetry
            faceTop = faceTop,
            estimatedHeadTop = estHeadTop,
            headroomEstimate = headroomEst,
            shoulderVisibility = shouldersVis,
            compositionStatus = compStatus,
            eyeLineY = eyeLineY,
            eyeLineStatus = eyeLineStatus,
            professionalCompositionStatus = profCompStatus,
            cameraDistanceStatus = cameraDistanceStatus,

            // Orientation & Expression
            headYaw = exprResult.headYaw,
            headPitch = exprResult.headPitch,
            headRoll = exprResult.headRoll,
            rawMlKitYaw = exprResult.rawMlKitYaw,
            canonicalYaw = exprResult.canonicalYaw,
            userVisibleYaw = exprResult.userVisibleYaw,
            yawConfidence = exprResult.yawConfidence,
            yawGuidanceDir = exprResult.yawGuidanceDir,
            leftEyeOpenProb = exprResult.leftEyeOpenProb,
            rightEyeOpenProb = exprResult.rightEyeOpenProb,
            areEyesOpen = exprResult.areEyesOpen,
            smilingProb = exprResult.smilingProb,
            isFacingCamera = exprResult.isFacingCamera,
            isHeadUpright = exprResult.isHeadUpright,

            // Professional Reaction Analyzer Results
            reactionState = reactionResult.reactionState,
            reactionConfidence = reactionResult.confidence,
            isReactionGood = reactionResult.isReactionGood,

            // Posture & Hand Obstruction Telemetry
            cameraHeightStatus = poseResult.cameraHeightStatus,
            cameraHeightConfidence = poseResult.cameraHeightConfidence,
            postureAvailable = poseResult.postureAvailable,
            isPostureGood = poseResult.isPostureGood,
            isShouldersLevel = poseResult.isShouldersLevel,
            isBodyLeaning = poseResult.isBodyLeaning,
            postureObservation = poseResult.postureObservation,
            handObstructionResult = handResult,
            sceneObservation = sceneObs,

            // Background Telemetry
            isBackgroundClean = bgResult.isBackgroundClean,
            backgroundStatus = bgResult.status,
            bgCleanScore = bgResult.cleanScore,
            bgConfidence = bgResult.confidence,
            bgBrightness = bgResult.brightness,
            bgEdgeDensity = bgResult.edgeDensity,
            meaningfulEdgeDensity = bgResult.meaningfulEdgeDensity,
            bgColorVariance = bgResult.colorVariance,
            bgRegionalConsistency = bgResult.regionalConsistency,
            personMaskCoverage = bgResult.personMaskCoverage,
            validBgPixelsPct = bgResult.validBgPixelsPct,
            localBgUniformity = bgResult.localBgUniformity,
            localEdgeDensity = bgResult.localEdgeDensity,
            textureComplexity = bgResult.textureComplexity,
            nearbyDistractionScore = bgResult.nearbyDistractionScore,
            hasSecondaryPerson = bgResult.hasSecondaryPerson,
            headAdjacentDistraction = bgResult.headAdjacentDistraction,
            shoulderAdjacentDistraction = bgResult.shoulderAdjacentDistraction,
            leftDistraction = bgResult.leftDistraction,
            rightDistraction = bgResult.rightDistraction,
            upperDistraction = bgResult.upperDistraction,
            bgTemporalState = bgResult.temporalState,
            bgEvidence = bgResult.evidence,
            latestMaskResult = maskResult,

            // Face-First Lighting Telemetry
            isLightingGood = lightResult.isLightingGood,
            lightingStatus = lightResult.status,
            lightingConfidence = lightResult.confidence,
            faceBrightness = lightResult.faceBrightness,
            frameBrightness = lightResult.frameBrightness,
            faceMeanLuma = lightResult.faceMeanLuma,
            bgMeanLuma = lightResult.bgMeanLuma,
            faceBgRatio = lightResult.faceBgRatio,
            darkFaceRatio = lightResult.darkFaceRatio,
            highlightRatio = lightResult.highlightRatio,
            backlightEvidence = lightResult.backlightEvidence,
            darkPixelPct = lightResult.darkPixelPct,
            brightPixelPct = lightResult.brightPixelPct,
            brightness = lightResult.frameBrightness,

            // Stability
            stabilityScore = (1.0f - velocity).coerceIn(0f, 1f),
            isStable = isStable,

            rawImageWidth = frameWidth,
            rawImageHeight = frameHeight,
            timestampMs = now
        )

        val qualityResult = professionalQualityEngine.evaluate(baseState)
        return baseState.copy(
            professionalStatus = qualityResult.status,
            dominantIssue = qualityResult.dominantIssue,
            compositionQuality = qualityResult.compositionQuality,
            cameraPerspectiveQuality = qualityResult.cameraPerspectiveQuality,
            subjectPresentationQuality = qualityResult.subjectPresentationQuality,
            backgroundQuality = qualityResult.backgroundQuality,
            lightingQuality = qualityResult.lightingQuality,
            stabilityQuality = qualityResult.stabilityQuality
        )
    }
}
