package com.frameguide.app.audio

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

class TtsManager(context: Context) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var isInitialized = false
    private var lastSpokenText: String = ""
    private var lastSpokenTimeMs: Long = 0L

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale.US)
            if (result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED) {
                isInitialized = true
                tts?.setSpeechRate(1.05f)
            }
        }
    }

    fun speak(text: String, force: Boolean = false) {
        if (!isInitialized || text.isBlank()) return
        val now = System.currentTimeMillis()

        // Avoid spamming identical phrase unless forced or at least 2.5 seconds have passed
        if (!force && text == lastSpokenText && (now - lastSpokenTimeMs) < 2500L) {
            return
        }

        lastSpokenText = text
        lastSpokenTimeMs = now

        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "FrameGuide_Instruction")
    }

    fun stop() {
        tts?.stop()
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        isInitialized = false
    }
}
