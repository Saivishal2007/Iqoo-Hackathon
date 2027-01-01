package com.frameguide.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.frameguide.app.audio.SpeechInputManager
import com.frameguide.app.audio.SpeechState
import com.frameguide.app.audio.TtsManager
import com.frameguide.app.domain.Mode
import com.frameguide.app.engine.IntentRecognizer
import com.frameguide.app.ui.CameraScreen
import com.frameguide.app.ui.HomeScreen
import com.frameguide.app.ui.ResultScreen

enum class AppScreen {
    HOME,
    CAMERA,
    RESULT
}

class MainActivity : ComponentActivity() {

    private lateinit var ttsManager: TtsManager
    private var speechInputManager: SpeechInputManager? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val cameraGranted = permissions[Manifest.permission.CAMERA] ?: false
        val audioGranted = permissions[Manifest.permission.RECORD_AUDIO] ?: false
        if (!cameraGranted) {
            Toast.makeText(this, "Camera permission is required for FrameGuide", Toast.LENGTH_LONG).show()
        }
        if (audioGranted) {
            speechInputManager?.startListening()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        ttsManager = TtsManager(this)

        checkPermissions()

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var currentScreen by remember { mutableStateOf(AppScreen.HOME) }
                    var currentMode by remember { mutableStateOf(Mode.PROFESSIONAL_PROFILE) }
                    var capturedBitmap by remember { mutableStateOf<Bitmap?>(null) }
                    var isCapturedPhotoReady by remember { mutableStateOf(true) }
                    var speechState by remember { mutableStateOf<SpeechState>(SpeechState.Idle) }

                    // Setup Speech Input Manager
                    LaunchedEffect(Unit) {
                        speechInputManager = SpeechInputManager(
                            context = this@MainActivity,
                            onStateChanged = { state ->
                                speechState = state
                            },
                            onSpeechResult = { spokenText ->
                                val mode = IntentRecognizer.recognizeIntent(spokenText)
                                if (mode != null) {
                                    currentMode = mode
                                    if (mode == Mode.NORMAL_CAMERA) {
                                        ttsManager.speak("Normal camera ready.")
                                    } else {
                                        ttsManager.speak("Goal set: ${mode.title}. Let's get the framing right.")
                                    }
                                    currentScreen = AppScreen.CAMERA
                                } else {
                                    val errorMsg = "I didn't recognize a photo task."
                                    speechState = SpeechState.Error(errorMsg)
                                    ttsManager.speak(errorMsg)
                                }
                            }
                        )
                    }

                    when (currentScreen) {
                        AppScreen.HOME -> {
                            HomeScreen(
                                speechState = speechState,
                                onSelectMode = { mode ->
                                    currentMode = mode
                                    if (mode == Mode.NORMAL_CAMERA) {
                                        ttsManager.speak("Normal camera ready.")
                                    } else {
                                        ttsManager.speak("Goal set: ${mode.title}. Let's get the framing right.")
                                    }
                                    currentScreen = AppScreen.CAMERA
                                },
                                onStartVoice = {
                                    if (hasAudioPermission()) {
                                        speechInputManager?.startListening()
                                    } else {
                                        permissionLauncher.launch(
                                            arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                                        )
                                    }
                                }
                            )
                        }

                        AppScreen.CAMERA -> {
                            CameraScreen(
                                mode = currentMode,
                                ttsManager = ttsManager,
                                onPhotoCaptured = { bitmap, ready ->
                                    capturedBitmap = bitmap
                                    isCapturedPhotoReady = ready
                                    currentScreen = AppScreen.RESULT
                                },
                                onBack = {
                                    speechState = SpeechState.Idle
                                    currentScreen = AppScreen.HOME
                                }
                            )
                        }

                        AppScreen.RESULT -> {
                            ResultScreen(
                                mode = currentMode,
                                bitmap = capturedBitmap,
                                isReady = isCapturedPhotoReady,
                                onRetake = {
                                    currentScreen = AppScreen.CAMERA
                                },
                                onDone = {
                                    speechState = SpeechState.Idle
                                    currentScreen = AppScreen.HOME
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    private fun checkPermissions() {
        val permissions = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.CAMERA)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.RECORD_AUDIO)
        }
        if (permissions.isNotEmpty()) {
            permissionLauncher.launch(permissions.toTypedArray())
        }
    }

    private fun hasAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    override fun onDestroy() {
        super.onDestroy()
        ttsManager.shutdown()
        speechInputManager?.destroy()
    }
}
