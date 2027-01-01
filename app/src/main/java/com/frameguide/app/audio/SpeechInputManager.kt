package com.frameguide.app.audio

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import java.util.Locale

sealed class SpeechState {
    object Idle : SpeechState()
    object Listening : SpeechState()
    object Processing : SpeechState()
    data class Success(val text: String) : SpeechState()
    data class Error(val message: String) : SpeechState()
}

class SpeechInputManager(
    private val context: Context,
    private val onStateChanged: (SpeechState) -> Unit,
    private val onSpeechResult: (String) -> Unit
) {
    companion object {
        private const val TAG = "FrameGuide_Speech"
    }

    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private var isDestroyed = false
    private val mainHandler = Handler(Looper.getMainLooper())

    fun startListening() {
        mainHandler.post {
            if (isDestroyed) return@post
            if (isListening) {
                Log.w(TAG, "Ignoring duplicate startListening request.")
                return@post
            }

            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onStateChanged(SpeechState.Error("Speech recognition is not available on this device."))
                return@post
            }

            cleanupRecognizer()

            try {
                val recognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
                speechRecognizer = recognizer

                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        isListening = true
                        onStateChanged(SpeechState.Listening)
                    }

                    override fun onBeginningOfSpeech() {
                        isListening = true
                        onStateChanged(SpeechState.Listening)
                    }

                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit

                    override fun onEndOfSpeech() {
                        isListening = false
                        onStateChanged(SpeechState.Processing)
                    }

                    override fun onError(error: Int) {
                        isListening = false
                        val message = when (error) {
                            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech service timed out. Check your connection and try again."
                            SpeechRecognizer.ERROR_NETWORK -> "Speech service is unavailable. Check your connection and try again."
                            SpeechRecognizer.ERROR_AUDIO -> "Microphone audio could not be captured. Try again."
                            SpeechRecognizer.ERROR_SERVER -> "The speech service had a problem. Try again."
                            SpeechRecognizer.ERROR_CLIENT -> "Voice input was interrupted. Tap the microphone to try again."
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I didn't hear anything. Tap the microphone and speak."
                            SpeechRecognizer.ERROR_NO_MATCH -> "I couldn't understand that. Try using a shorter sentence."
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Voice input is busy. Please try again."
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required for voice conversations."
                            else -> "Voice input failed (error $error). Please try again."
                        }
                        Log.w(TAG, "Speech recognition failed with code $error.")
                        cleanupRecognizer()
                        onStateChanged(SpeechState.Error(message))
                    }

                    override fun onResults(results: Bundle?) {
                        isListening = false
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val spokenText = matches?.firstOrNull { it.isNotBlank() }?.trim().orEmpty()

                        cleanupRecognizer()
                        if (spokenText.isNotBlank()) {
                            onStateChanged(SpeechState.Success(spokenText))
                            onSpeechResult(spokenText)
                        } else {
                            onStateChanged(SpeechState.Error("I couldn't understand that. Please try again."))
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) = Unit
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, Locale.getDefault().toLanguageTag())
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    putExtra(
                        RecognizerIntent.EXTRA_PROMPT,
                        "Ask FrameGuide about your photo, framing, pose, or readiness"
                    )
                }

                // Block rapid repeat taps before onReadyForSpeech arrives.
                isListening = true
                onStateChanged(SpeechState.Listening)
                recognizer.startListening(intent)
            } catch (exception: Exception) {
                Log.e(TAG, "Unable to start speech recognition.", exception)
                cleanupRecognizer()
                onStateChanged(
                    SpeechState.Error(
                        exception.localizedMessage?.let { "Couldn't start voice input: $it" }
                            ?: "Couldn't start voice input. Please try again."
                    )
                )
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            if (!isListening) return@post
            try {
                speechRecognizer?.stopListening()
            } catch (exception: Exception) {
                Log.w(TAG, "Unable to stop speech recognition cleanly.", exception)
                cleanupRecognizer()
                onStateChanged(SpeechState.Idle)
            }
        }
    }

    private fun cleanupRecognizer() {
        val recognizer = speechRecognizer
        speechRecognizer = null
        isListening = false
        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (exception: Exception) {
            Log.w(TAG, "Recognizer cleanup failed.", exception)
        }
    }

    fun destroy() {
        mainHandler.post {
            isDestroyed = true
            cleanupRecognizer()
        }
    }
}
