package com.frameguide.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoicePhotographyConversationTest {

    private val guidedContext = PhotographyConversationContext(
        inCamera = true,
        guidedMode = true,
        readinessPercent = 72,
        readyToCapture = false,
        currentInstruction = "Turn your face slightly toward the camera.",
        whatISee = "Your face is slightly turned.",
        whyItMatters = "A face angled toward the lens creates a clearer professional portrait."
    )

    @Test
    fun greetingExplainsTheAssistantOnHomeScreen() {
        val reply = VoicePhotographyConversation.respond("Hello", PhotographyConversationContext())

        assertTrue(reply.message.contains("FrameGuide photography assistant"))
        assertEquals(PhotographyVoiceAction.NONE, reply.action)
    }

    @Test
    fun nextStepUsesCurrentCameraGuidance() {
        val reply = VoicePhotographyConversation.respond("What should I fix?", guidedContext)

        assertTrue(reply.message.contains(guidedContext.currentInstruction))
    }

    @Test
    fun readinessIncludesLivePercentageAndCurrentCorrection() {
        val reply = VoicePhotographyConversation.respond("Am I ready?", guidedContext)

        assertTrue(reply.message.contains("72%"))
        assertTrue(reply.message.contains(guidedContext.currentInstruction))
    }

    @Test
    fun captureIsBlockedUntilGuidedPhotoIsReady() {
        val reply = VoicePhotographyConversation.respond("Take the photo", guidedContext)

        assertEquals(PhotographyVoiceAction.NONE, reply.action)
        assertTrue(reply.message.contains("Not quite yet"))
    }

    @Test
    fun captureIsAllowedWhenGuidedPhotoIsReady() {
        val context = guidedContext.copy(readinessPercent = 100, readyToCapture = true)
        val reply = VoicePhotographyConversation.respond("Capture photo", context)

        assertEquals(PhotographyVoiceAction.CAPTURE_PHOTO, reply.action)
    }

    @Test
    fun normalCameraCanCaptureWithoutPortraitReadinessChecks() {
        val context = guidedContext.copy(guidedMode = false, readyToCapture = false)
        val reply = VoicePhotographyConversation.respond("Take a photo", context)

        assertEquals(PhotographyVoiceAction.CAPTURE_PHOTO, reply.action)
    }

    @Test
    fun switchCameraReturnsCameraAction() {
        val reply = VoicePhotographyConversation.respond("Switch camera", guidedContext)

        assertEquals(PhotographyVoiceAction.SWITCH_CAMERA, reply.action)
    }

    @Test
    fun frontCameraRequestSelectsFrontCamera() {
        val reply = VoicePhotographyConversation.respond("Use front camera", guidedContext)

        assertEquals(PhotographyVoiceAction.USE_FRONT_CAMERA, reply.action)
    }

    @Test
    fun backCameraRequestSelectsBackCamera() {
        val reply = VoicePhotographyConversation.respond("Switch to back camera", guidedContext)

        assertEquals(PhotographyVoiceAction.USE_BACK_CAMERA, reply.action)
    }

    @Test
    fun lightingQuestionUsesCurrentAnalyzerCategory() {
        val context = guidedContext.copy(
            issueType = "LIGHTING_FACE_DARK_BACKLIT",
            currentInstruction = "Turn toward the light source."
        )
        val reply = VoicePhotographyConversation.respond("Is the lighting okay?", context)

        assertTrue(reply.message.contains("The current priority is lighting"))
    }

    @Test
    fun faceVisibilityQuestionUsesLiveFaceDetection() {
        val notDetected = VoicePhotographyConversation.respond("Can you see my face?", guidedContext)
        assertTrue(notDetected.message.contains("can't detect"))

        val detected = VoicePhotographyConversation.respond(
            "Can you see my face?",
            guidedContext.copy(faceDetected = true)
        )
        assertTrue(detected.message.contains("Yes, I can detect your face"))
    }

    @Test
    fun secondPersonQuestionUsesLiveSceneSignal() {
        val reply = VoicePhotographyConversation.respond(
            "Is there another person?",
            guidedContext.copy(secondaryPersonDetected = true)
        )

        assertTrue(reply.message.contains("another person"))
    }

    @Test
    fun measuredLightingAndBackgroundAreReportedDirectly() {
        val lighting = VoicePhotographyConversation.respond(
            "Is the lighting okay?",
            guidedContext.copy(lightingGood = true)
        )
        val background = VoicePhotographyConversation.respond(
            "How is my background?",
            guidedContext.copy(backgroundClean = false)
        )

        assertTrue(lighting.message.contains("currently looks good"))
        assertTrue(background.message.contains("needs attention"))
    }

    @Test
    fun whyQuestionUsesAnalyzerExplanation() {
        val reply = VoicePhotographyConversation.respond("Why is that important?", guidedContext)

        assertTrue(reply.message.contains(guidedContext.whyItMatters))
    }

    @Test
    fun stopSpeakingReturnsStopAction() {
        val reply = VoicePhotographyConversation.respond("Stop talking", guidedContext)

        assertEquals(PhotographyVoiceAction.STOP_SPEAKING, reply.action)
    }

    @Test
    fun normalModeDoesNotPretendToHaveReadinessAnalysis() {
        val context = guidedContext.copy(guidedMode = false)
        val reply = VoicePhotographyConversation.respond("Am I ready?", context)

        assertTrue(reply.message.contains("Normal Camera"))
    }
}
