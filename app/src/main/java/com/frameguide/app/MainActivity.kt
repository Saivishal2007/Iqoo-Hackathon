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
import com.frameguide.app.engine.PhotographyConversationContext
import com.frameguide.app.engine.PhotographyVoiceAction
import com.frameguide.app.engine.VoicePhotographyConversation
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
        if (permissions[Manifest.permission.CAMERA] == false) {
            Toast.makeText(this, "Camera permission is required for FrameGuide", Toast.LENGTH_LONG).show()
        }

        if (permissions[Manifest.permission.RECORD_AUDIO] == true) {
            speechInputManager?.startListening()
        } else if (permissions.containsKey(Manifest.permission.RECORD_AUDIO)) {
            Toast.makeText(this, "Allow microphone access to use voice conversations", Toast.LENGTH_LONG).show()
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
                    var assistantMessage by remember {
                        mutableStateOf("Ask me about framing, pose, lighting, or when your photo is ready.")
                    }
                    var lastUserMessage by remember { mutableStateOf("") }
                    var conversationContext by remember { mutableStateOf(PhotographyConversationContext()) }
                    var pendingCameraAction by remember { mutableStateOf(PhotographyVoiceAction.NONE) }

                    fun startVoiceInput() {
                        // Prevent the assistant's own spoken guidance from being picked up
                        // as the next user utterance.
                        ttsManager.stop()
                        if (hasAudioPermission()) {
                            speechInputManager?.startListening()
                        } else {
                            permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                        }
                    }

                    LaunchedEffect(Unit) {
                        speechInputManager = SpeechInputManager(
                            context = this@MainActivity,
                            onStateChanged = { state ->
                                speechState = state
                            },
                            onSpeechResult = { spokenText ->
                                lastUserMessage = spokenText

                                // On the home screen, mode selection is a navigation intent.
                                val requestedMode = if (currentScreen == AppScreen.HOME) {
                                    IntentRecognizer.recognizeIntent(spokenText)
                                } else {
                                    null
                                }

                                if (requestedMode != null) {
                                    currentMode = requestedMode
                                    currentScreen = AppScreen.CAMERA
                                    assistantMessage = if (requestedMode == Mode.NORMAL_CAMERA) {
                                        "Normal Camera is open. Ask me for help, or say take a photo."
                                    } else {
                                        "Your professional photo session is open. Ask me what to fix or how ready the photo is."
                                    }
                                    conversationContext = PhotographyConversationContext(
                                        inCamera = true,
                                        guidedMode = requestedMode != Mode.NORMAL_CAMERA,
                                        modeTitle = requestedMode.title
                                    )
                                    ttsManager.speak(assistantMessage, force = true)
                                } else {
                                    val context = conversationContext.copy(
                                        inCamera = currentScreen == AppScreen.CAMERA,
                                        guidedMode = currentScreen == AppScreen.CAMERA &&
                                            currentMode != Mode.NORMAL_CAMERA,
                                        modeTitle = currentMode.title
                                    )
                                    val reply = VoicePhotographyConversation.respond(spokenText, context)
                                    assistantMessage = reply.message
                                    pendingCameraAction = reply.action

                                    if (reply.action == PhotographyVoiceAction.STOP_SPEAKING) {
                                        ttsManager.stop()
                                    } else {
                                        ttsManager.speak(reply.message, force = true)
                                    }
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
                                    currentScreen = AppScreen.CAMERA
                                    assistantMessage = if (mode == Mode.NORMAL_CAMERA) {
                                        "Normal Camera is open. Ask me for help, or say take a photo."
                                    } else {
                                        "Your professional photo session is open. Ask me what to fix or how ready the photo is."
                                    }
                                    conversationContext = PhotographyConversationContext(
                                        inCamera = true,
                                        guidedMode = mode != Mode.NORMAL_CAMERA,
                                        modeTitle = mode.title
                                    )
                                    ttsManager.speak(assistantMessage, force = true)
                                },
                                onStartVoice = ::startVoiceInput
                            )
                        }

                        AppScreen.CAMERA -> {
                            CameraScreen(
                                mode = currentMode,
                                ttsManager = ttsManager,
                                speechState = speechState,
                                lastUserMessage = lastUserMessage,
                                assistantMessage = assistantMessage,
                                pendingVoiceAction = pendingCameraAction,
                                onStartVoice = ::startVoiceInput,
                                onVoiceActionHandled = {
                                    pendingCameraAction = PhotographyVoiceAction.NONE
                                },
                                onCameraContextChanged = { cameraContext ->
                                    conversationContext = cameraContext
                                },
                                onPhotoCaptured = { bitmap, ready ->
                                    capturedBitmap = bitmap
                                    isCapturedPhotoReady = ready
                                    currentScreen = AppScreen.RESULT
                                    pendingCameraAction = PhotographyVoiceAction.NONE
                                },
                                onBack = {
                                    speechState = SpeechState.Idle
                                    pendingCameraAction = PhotographyVoiceAction.NONE
                                    conversationContext = PhotographyConversationContext()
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
                                    assistantMessage = "Let's take another one. Ask me what to adjust."
                                },
                                onDone = {
                                    speechState = SpeechState.Idle
                                    pendingCameraAction = PhotographyVoiceAction.NONE
                                    conversationContext = PhotographyConversationContext()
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
        // Ask for camera access when the app opens. Microphone access is requested only
        // when the user explicitly taps the voice assistant.
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
        }
    }

    private fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun onDestroy() {
        speechInputManager?.destroy()
        ttsManager.shutdown()
        super.onDestroy()
    }
}
