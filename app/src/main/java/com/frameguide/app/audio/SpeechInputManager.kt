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
    private val mainHandler = Handler(Looper.getMainLooper())

    fun startListening() {
        mainHandler.post {
            if (isListening) {
                Log.w(TAG, "startListening() ignored: Speech recognition is already active.")
                return@post
            }

            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                Log.e(TAG, "Speech recognition is not available on this device.")
                val msg = "Speech recognition is not available on this device."
                onStateChanged(SpeechState.Error(msg))
                return@post
            }

            // Safely cleanup old recognizer instance before creating a new session
            cleanupRecognizer()

            try {
                val recognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
                speechRecognizer = recognizer

                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        Log.d(TAG, "onReadyForSpeech()")
                        isListening = true
                        onStateChanged(SpeechState.Listening)
                    }

                    override fun onBeginningOfSpeech() {
                        Log.d(TAG, "onBeginningOfSpeech()")
                        isListening = true
                        onStateChanged(SpeechState.Listening)
                    }

                    override fun onRmsChanged(rmsdB: Float) {
                        // Optional RMS level logging
                    }

                    override fun onBufferReceived(buffer: ByteArray?) {
                        Log.d(TAG, "onBufferReceived(size=${buffer?.size})")
                    }

                    override fun onEndOfSpeech() {
                        Log.d(TAG, "onEndOfSpeech()")
                        isListening = false
                        onStateChanged(SpeechState.Processing)
                    }

                    override fun onError(error: Int) {
                        isListening = false
                        val errorMessage = when (error) {
                            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network timeout."
                            SpeechRecognizer.ERROR_NETWORK -> "Network error."
                            SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
                            SpeechRecognizer.ERROR_SERVER -> "Speech server error."
                            SpeechRecognizer.ERROR_CLIENT -> "Speech recognition client error (code 5). Try again."
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard. Try again."
                            SpeechRecognizer.ERROR_NO_MATCH -> "Could not understand. Try again."
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer busy. Try again."
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Audio permission missing."
                            else -> "Speech recognition error code: $error"
                        }

                        Log.e(TAG, "SpeechRecognizer onError(): code=$error ($errorMessage)")
                        onStateChanged(SpeechState.Error(errorMessage))
                        cleanupRecognizer()
                    }

                    override fun onResults(results: Bundle?) {
                        isListening = false
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val spokenText = matches?.firstOrNull()?.trim() ?: ""

                        Log.d(TAG, "onResults(): spokenText='$spokenText', allMatches=$matches")

                        if (spokenText.isNotBlank()) {
                            onStateChanged(SpeechState.Success(spokenText))
                            onSpeechResult(spokenText)
                        } else {
                            val msg = "Could not understand voice command."
                            Log.w(TAG, msg)
                            onStateChanged(SpeechState.Error(msg))
                        }
                        cleanupRecognizer()
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partials = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        Log.d(TAG, "onPartialResults(): $partials")
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {
                        Log.d(TAG, "onEvent(eventType=$eventType)")
                    }
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Say 'I want a professional profile photo'")
                }

                Log.d(TAG, "Starting SpeechRecognizer listening intent...")
                recognizer.startListening(intent)

            } catch (e: Exception) {
                Log.e(TAG, "Exception starting SpeechRecognizer: ${e.localizedMessage}", e)
                isListening = false
                onStateChanged(SpeechState.Error("Failed to start voice listener: ${e.localizedMessage}"))
                cleanupRecognizer()
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            if (isListening) {
                Log.d(TAG, "stopListening() called manually.")
                try {
                    speechRecognizer?.stopListening()
                } catch (e: Exception) {
                    Log.e(TAG, "Error stopping recognizer: ${e.localizedMessage}")
                }
                isListening = false
            }
        }
    }

    private fun cleanupRecognizer() {
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (e: Exception) {
            Log.w(TAG, "Error during cleanupRecognizer: ${e.localizedMessage}")
        } finally {
            speechRecognizer = null
            isListening = false
        }
    }

    fun destroy() {
        mainHandler.post {
            cleanupRecognizer()
        }
    }
}
