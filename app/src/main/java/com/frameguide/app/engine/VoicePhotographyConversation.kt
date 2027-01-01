package com.frameguide.app.engine

import java.util.Locale

enum class PhotographyVoiceAction {
    NONE,
    CAPTURE_PHOTO,
    SWITCH_CAMERA,
    USE_FRONT_CAMERA,
    USE_BACK_CAMERA,
    STOP_SPEAKING
}

/**
 * A privacy-friendly snapshot of the camera session. The conversation layer receives only
 * derived guidance and readiness values, never camera frames, bitmaps, recordings, or raw
 * face coordinates.
 */
data class PhotographyConversationContext(
    val inCamera: Boolean = false,
    val guidedMode: Boolean = false,
    val modeTitle: String = "Professional Photo",
    val readinessPercent: Int = 0,
    val readyToCapture: Boolean = false,
    val faceDetected: Boolean = false,
    val secondaryPersonDetected: Boolean = false,
    val lightingGood: Boolean? = null,
    val backgroundClean: Boolean? = null,
    val currentInstruction: String = "Position your face in the camera frame",
    val issueType: String = "",
    val whatISee: String = "",
    val whyItMatters: String = ""
)

data class PhotographyConversationReply(
    val message: String,
    val action: PhotographyVoiceAction = PhotographyVoiceAction.NONE
)

/**
 * Deterministic on-device conversation layer. It needs no API key, network request, or
 * external LLM. Its context-based interface makes it possible to add a language model
 * later without coupling that model to CameraX or the Compose UI.
 */
object VoicePhotographyConversation {

    private val greetingWords = setOf("hi", "hello", "hey", "hiya")
    private val thanksWords = setOf("thanks", "thank you", "thx")

    fun respond(
        rawInput: String,
        context: PhotographyConversationContext
    ): PhotographyConversationReply {
        val input = normalize(rawInput)
        if (input.isBlank()) {
            return PhotographyConversationReply("I didn't catch that. Tap the microphone and try again.")
        }

        if (input in thanksWords || input.startsWith("thank you ")) {
            return PhotographyConversationReply("You're welcome. Let's get you a photo you'll feel good about.")
        }

        if (input in greetingWords || input.startsWith("hello ") || input.startsWith("hey ")) {
            return PhotographyConversationReply(
                if (context.inCamera) {
                    "Hey! I'm here with you. Ask me what to fix, how ready the photo is, or what to do next."
                } else {
                    "Hey! I'm your FrameGuide photography assistant. Choose a photo mode, or say, start a professional photo session."
                }
            )
        }

        if (containsAny(input, "stop talking", "be quiet", "mute", "stop speaking", "silence")) {
            return PhotographyConversationReply("Okay. I'll stay quiet until you ask me to speak again.", PhotographyVoiceAction.STOP_SPEAKING)
        }

        if (containsAny(input, "help", "what can you do", "what can i say", "voice commands", "examples")) {
            return PhotographyConversationReply(
                if (context.inCamera) {
                    "You can ask: am I ready, what should I fix, why is that important, give me a pose tip, or take the photo. You can also say switch camera."
                } else {
                    "I can open your camera and guide your photo. Say start a professional photo session, or open normal camera."
                }
            )
        }

        if (containsAny(input, "use front camera", "use the front camera", "switch to front camera", "switch to the front camera", "front camera please")) {
            return if (context.inCamera) {
                PhotographyConversationReply("Switching to the front camera.", PhotographyVoiceAction.USE_FRONT_CAMERA)
            } else {
                PhotographyConversationReply("Open a camera mode first, then I can choose the front camera.")
            }
        }

        if (containsAny(input, "use back camera", "use the back camera", "switch to back camera", "switch to the back camera", "back camera please")) {
            return if (context.inCamera) {
                PhotographyConversationReply("Switching to the back camera.", PhotographyVoiceAction.USE_BACK_CAMERA)
            } else {
                PhotographyConversationReply("Open a camera mode first, then I can choose the back camera.")
            }
        }

        if (containsAny(input, "switch camera", "change camera", "flip camera")) {
            return if (context.inCamera) {
                PhotographyConversationReply("Switching the camera for you.", PhotographyVoiceAction.SWITCH_CAMERA)
            } else {
                PhotographyConversationReply("Open a camera mode first, then I can switch between the front and back cameras.")
            }
        }

        if (input == "capture" || containsAny(input, "take photo", "take a photo", "take the photo", "take picture", "take a picture", "take the picture", "take the shot", "capture photo", "capture the photo", "capture picture", "click photo", "click a photo", "snap photo", "shoot now")) {
            if (!context.inCamera) {
                return PhotographyConversationReply("Let's open the camera first. Say, start a professional photo session.")
            }
            if (!context.guidedMode || context.readyToCapture) {
                return PhotographyConversationReply("Okay. Capturing your photo now.", PhotographyVoiceAction.CAPTURE_PHOTO)
            }
            return PhotographyConversationReply(
                "Not quite yet. Your photo is ${context.readinessPercent.coerceIn(0, 100)}% ready. First, ${currentInstruction(context)}"
            )
        }

        if (containsAny(input, "can you see my face", "is my face visible", "is my face in frame", "is my face in the frame", "can you detect me")) {
            return PhotographyConversationReply(faceVisibilityResponse(context))
        }

        if (containsAny(input, "is there another person", "is someone behind me", "anyone else in the frame", "second person", "how many people")) {
            return PhotographyConversationReply(secondPersonResponse(context))
        }

        if (containsAny(input, "am i ready", "are we ready", "is it ready", "readiness", "how ready", "photo ready", "ready to capture", "what is my score", "read my score")) {
            return PhotographyConversationReply(readinessResponse(context))
        }

        if (containsAny(input, "what should i do", "what do i do", "what next", "next step", "what should i fix", "what to fix", "how do i improve", "how can i improve", "help me improve", "guide me", "give me guidance", "what is wrong", "what s wrong")) {
            return PhotographyConversationReply(nextStepResponse(context))
        }

        if (containsAny(input, "why", "why does that matter", "why is that important", "explain that")) {
            return PhotographyConversationReply(explanationResponse(context))
        }

        if (containsAny(input, "how do i look", "how does it look", "review my photo", "review this", "is this good", "look good")) {
            return PhotographyConversationReply(appearanceResponse(context))
        }

        if (containsAny(input, "pose", "posture", "shoulders", "chin", "smile", "expression", "where should i look")) {
            return PhotographyConversationReply(poseResponse(context))
        }

        if (containsAny(input, "light", "lighting", "bright", "dark", "backlight", "sunlight")) {
            return PhotographyConversationReply(categoryResponse(context, "lighting", "lighting"))
        }

        if (containsAny(input, "background", "wall", "behind me", "distraction")) {
            return PhotographyConversationReply(categoryResponse(context, "background", "background"))
        }

        if (containsAny(input, "distance", "closer", "farther", "too close", "too far", "zoom")) {
            return PhotographyConversationReply(categoryResponse(context, "distance", "framing and distance"))
        }

        if (containsAny(input, "repeat", "say that again", "say it again", "what did you say")) {
            return PhotographyConversationReply(currentInstruction(context))
        }

        if (containsAny(input, "normal camera", "open normal camera")) {
            return PhotographyConversationReply("Go back to the home screen and choose Normal Camera. I'll keep this guided session available when you return.")
        }

        if (!context.inCamera) {
            return PhotographyConversationReply(
                "I can help with that once we open the camera. Try saying, start a professional photo session, or open normal camera."
            )
        }

        return PhotographyConversationReply(
            "I heard you, but I'm not sure which photography help you need. Ask me, am I ready, what should I fix, explain that, or give me a pose tip."
        )
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun containsAny(input: String, vararg phrases: String): Boolean {
        val words = input.split(' ')
        return phrases.any { phrase ->
            if (phrase.contains(' ')) input.contains(phrase) else words.contains(phrase)
        }
    }

    private fun currentInstruction(context: PhotographyConversationContext): String =
        context.currentInstruction.takeIf { it.isNotBlank() }
            ?: "Keep your face comfortably inside the frame and look toward the camera."

    private fun faceVisibilityResponse(context: PhotographyConversationContext): String {
        if (!context.inCamera || !context.guidedMode) {
            return "Open Professional Photo mode so I can check whether your face is visible in the live preview."
        }
        return if (context.faceDetected) {
            "Yes, I can detect your face in the frame. I'll keep checking the framing as you move."
        } else {
            "I can't detect your face clearly yet. Move into the camera frame, keep your face uncovered, and face toward the lens."
        }
    }

    private fun secondPersonResponse(context: PhotographyConversationContext): String {
        if (!context.inCamera || !context.guidedMode) {
            return "Open Professional Photo mode so I can check the live scene."
        }
        return if (context.secondaryPersonDetected) {
            "The scene analysis currently detects another person. For a clean individual profile photo, keep only the intended subject in the frame."
        } else {
            "I don't currently detect a second person in the frame."
        }
    }

    private fun readinessResponse(context: PhotographyConversationContext): String {
        if (!context.inCamera) {
            return "We haven't opened the camera yet. Start a professional photo session and I'll check the live framing."
        }
        if (!context.guidedMode) {
            return "You're in Normal Camera mode, so live AI readiness checks are off. Switch to Professional Photo for a guided readiness score."
        }
        return if (context.readyToCapture) {
            "Yes! Your professional photo is ready to capture. Hold still for a moment and take the shot."
        } else {
            "Your photo is ${context.readinessPercent.coerceIn(0, 100)}% ready. The most important thing to fix is this: ${currentInstruction(context)}"
        }
    }

    private fun nextStepResponse(context: PhotographyConversationContext): String {
        if (!context.inCamera) {
            return "First, open Professional Photo mode. Then I'll look at the live preview and guide you one step at a time."
        }
        if (!context.guidedMode) {
            return "For step-by-step AI coaching, switch to Professional Photo mode. Normal Camera doesn't analyse the preview."
        }
        return if (context.readyToCapture) {
            "Your framing checks are passing. Relax your shoulders, keep a natural expression, hold still, and capture when you're comfortable."
        } else {
            "Let's fix one thing at a time. ${currentInstruction(context)}"
        }
    }

    private fun explanationResponse(context: PhotographyConversationContext): String {
        if (!context.inCamera || !context.guidedMode) {
            return "In Professional Photo mode, I prioritise the most important detected issue so you can improve the picture without getting too many instructions at once."
        }
        return context.whyItMatters.takeIf { it.isNotBlank() }
            ?.let { "$it ${currentInstruction(context)}" }
            ?: "I'm prioritising this correction because it is the most useful issue in the current camera analysis: ${currentInstruction(context)}"
    }

    private fun appearanceResponse(context: PhotographyConversationContext): String {
        if (!context.inCamera) {
            return "Open Professional Photo mode and I'll assess the live composition as you position yourself."
        }
        if (!context.guidedMode) {
            return "The camera is open, but Normal Camera mode doesn't run the portrait quality checks. Try Professional Photo for live feedback."
        }
        return if (context.readyToCapture) {
            "The current portrait checks are looking good and the photo is ready to capture. Keep the expression natural."
        } else {
            val evidence = context.whatISee.takeIf { it.isNotBlank() }?.let { " I can see: $it." } ?: ""
            "It needs one small adjustment before capture.$evidence ${currentInstruction(context)}"
        }
    }

    private fun poseResponse(context: PhotographyConversationContext): String {
        if (!context.inCamera || !context.guidedMode) {
            return "For a simple portrait pose, relax your shoulders, turn your body slightly, keep your chin natural, and look toward the lens. Open Professional Photo for live pose feedback."
        }
        val instruction = currentInstruction(context)
        val looksPoseRelated = containsAny(
            instruction.lowercase(Locale.ROOT),
            "head", "face", "chin", "shoulder", "posture", "look", "eye", "expression", "smile", "lean"
        )
        return if (looksPoseRelated) {
            "Let's adjust your pose first. $instruction"
        } else {
            "Your main correction is elsewhere, so let's fix that first: $instruction For a natural pose, relax your shoulders and keep your chin level."
        }
    }

    private fun categoryResponse(
        context: PhotographyConversationContext,
        keyword: String,
        label: String
    ): String {
        if (!context.inCamera || !context.guidedMode) {
            return "Open Professional Photo mode to get live feedback about $label."
        }
        val instruction = currentInstruction(context)
        val measuredQuality = when (keyword) {
            "lighting" -> context.lightingGood
            "background" -> context.backgroundClean
            else -> null
        }
        if (measuredQuality == true) {
            return "Your $label currently looks good in the live checks. The main correction to work on is: $instruction"
        }
        if (measuredQuality == false) {
            return "Your $label needs attention in the live checks. $instruction"
        }

        val issue = context.issueType.uppercase(Locale.ROOT)
        val categoryIsCurrent = when (keyword) {
            "lighting" -> issue.startsWith("LIGHTING")
            "background" -> issue.startsWith("BACKGROUND")
            "distance" -> issue in setOf(
                "CAMERA_TOO_LOW", "CAMERA_TOO_HIGH", "SUBJECT_LEFT", "SUBJECT_RIGHT",
                "SUBJECT_TOO_HIGH", "SUBJECT_TOO_LOW", "SUBJECT_TOO_SMALL", "SUBJECT_TOO_LARGE",
                "HEAD_CROPPED", "COMPOSITION_HEADROOM_TOO_SMALL", "COMPOSITION_HEADROOM_TOO_LARGE",
                "SHOULDERS_MISSING", "EYE_LINE_TOO_HIGH", "EYE_LINE_TOO_LOW"
            )
            else -> false
        }
        return if (categoryIsCurrent || instruction.contains(keyword, ignoreCase = true) ||
            (keyword == "distance" && containsAny(instruction.lowercase(Locale.ROOT), "closer", "farther", "phone", "frame"))
        ) {
            "The current priority is $label. $instruction"
        } else {
            "The live system is prioritising a different issue first: $instruction Once that is fixed, I'll reassess the scene."
        }
    }
}
