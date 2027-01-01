package com.frameguide.app.engine

import com.frameguide.app.domain.Mode

object IntentRecognizer {

    private val NORMAL_CAMERA_COMMANDS = listOf(
        "normal camera",
        "open normal camera",
        "take a normal photo",
        "take a normal picture",
        "normal photo",
        "normal picture",
        "take normal photo",
        "take normal picture"
    )

    private val PROFESSIONAL_PHOTO_COMMANDS = listOf(
        "professional photo",
        "professional picture",
        "professional profile photo",
        "professional profile picture",
        "professional headshot",
        "profile photo",
        "profile picture",
        "linkedin photo",
        "linkedin picture",
        "linkedin profile photo",
        "linkedin profile picture",
        "take a professional photo",
        "take a professional picture",
        "take professional photo",
        "take professional picture",
        "i want a professional photo",
        "i want a professional picture",
        "i need a professional photo",
        "i need a professional picture",
        "open professional photo",
        "open professional camera"
    )

    fun recognizeIntent(input: String): Mode? {
        val clean = input.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (clean.isBlank()) return null

        // Check Normal Camera commands
        for (cmd in NORMAL_CAMERA_COMMANDS) {
            if (clean.contains(cmd)) {
                return Mode.NORMAL_CAMERA
            }
        }

        // Check Professional Photo commands
        for (cmd in PROFESSIONAL_PHOTO_COMMANDS) {
            if (clean.contains(cmd)) {
                return Mode.PROFESSIONAL_PROFILE
            }
        }

        // Combination match: must have (professional OR profile OR linkedin) AND (photo OR picture OR camera OR headshot)
        val hasQualifier = clean.contains("professional") || clean.contains("profile") || clean.contains("linkedin")
        val hasNoun = clean.contains("photo") || clean.contains("picture") || clean.contains("camera") || clean.contains("headshot")

        if (hasQualifier && hasNoun) {
            return Mode.PROFESSIONAL_PROFILE
        }

        // Reject arbitrary words (e.g., "girl", "boy", "photo", "picture", "camera", "me" alone)
        return null
    }
}
