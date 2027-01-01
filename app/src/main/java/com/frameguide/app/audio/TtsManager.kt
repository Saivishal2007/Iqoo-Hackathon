package com.frameguide.app.audio

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

class TtsManager(context: Context) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var isInitialized = false
    private var pendingMessage: String? = null
    private var lastSpokenText: String = ""
    private var lastSpokenTimeMs: Long = 0L
    private var speechRate = 1.0f

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return

        val engine = tts ?: return
        val preferredLocale = Locale.getDefault()
        val preferredResult = engine.setLanguage(preferredLocale)
        val languageResult = if (
            preferredResult == TextToSpeech.LANG_MISSING_DATA ||
            preferredResult == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            engine.setLanguage(Locale.US)
        } else {
            preferredResult
        }

        if (languageResult != TextToSpeech.LANG_MISSING_DATA &&
            languageResult != TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            isInitialized = true
            engine.setSpeechRate(speechRate)
            pendingMessage?.let { queued ->
                pendingMessage = null
                speak(queued, force = true)
            }
        }
    }

    fun speak(text: String, force: Boolean = false) {
        val safeText = text.trim().take(500)
        if (safeText.isBlank()) return

        if (!isInitialized) {
            pendingMessage = safeText
            return
        }

        val now = System.currentTimeMillis()
        if (!force && safeText == lastSpokenText && (now - lastSpokenTimeMs) < 2500L) {
            return
        }

        lastSpokenText = safeText
        lastSpokenTimeMs = now
        tts?.speak(safeText, TextToSpeech.QUEUE_FLUSH, null, "FrameGuide_\${now}")
    }

    fun setSpeechRate(rate: Float) {
        speechRate = rate.coerceIn(0.75f, 1.25f)
        if (isInitialized) tts?.setSpeechRate(speechRate)
    }

    fun stop() {
        pendingMessage = null
        tts?.stop()
    }

    fun shutdown() {
        pendingMessage = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        isInitialized = false
    }
}
