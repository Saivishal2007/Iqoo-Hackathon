package com.frameguide.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.frameguide.app.audio.SpeechState
import com.frameguide.app.audio.TtsManager
import com.frameguide.app.domain.Gap
import com.frameguide.app.domain.GapType
import com.frameguide.app.domain.Mode
import com.frameguide.app.domain.SceneState
import com.frameguide.app.engine.GapAnalyzer
import com.frameguide.app.engine.PhotographyConversationContext
import com.frameguide.app.engine.PhotographyVoiceAction
import com.frameguide.app.engine.ReadyEvaluator
import com.frameguide.app.vision.FrameAnalyzer
import java.util.concurrent.Executors

@Composable
fun CameraScreen(
    mode: Mode,
    ttsManager: TtsManager,
    speechState: SpeechState,
    lastUserMessage: String,
    assistantMessage: String,
    pendingVoiceAction: PhotographyVoiceAction,
    onStartVoice: () -> Unit,
    onVoiceActionHandled: () -> Unit,
    onCameraContextChanged: (PhotographyConversationContext) -> Unit,
    onPhotoCaptured: (Bitmap, Boolean) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_FRONT) }
    var sceneState by remember { mutableStateOf(SceneState()) }
    var gap by remember { mutableStateOf(Gap(GapType.SUBJECT_MISSING, 1, "Position your face in the camera frame")) }
    var isReady by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }
    var isDebugMode by remember { mutableStateOf(false) }

    val gapAnalyzer = remember { GapAnalyzer() }
    val readyEvaluator = remember { ReadyEvaluator() }
    val executor = remember { Executors.newSingleThreadExecutor() }
    var currentAnalyzer by remember { mutableStateOf<FrameAnalyzer?>(null) }

    var previewView: PreviewView? by remember { mutableStateOf(null) }
    var imageCapture: ImageCapture? by remember { mutableStateOf(null) }

    val isNormalMode = mode == Mode.NORMAL_CAMERA

    // Existing readiness contract and smoothing are retained.
    val captureReadiness = sceneState.captureReadiness ?: sceneState.photographerBrainResult.captureReadiness
    val rawReadinessPercent = captureReadiness?.scorePercent ?: if (isReady) 100 else 45

    var displayedReadinessPercent by remember { mutableIntStateOf(rawReadinessPercent) }
    LaunchedEffect(rawReadinessPercent) {
        if (!isNormalMode) {
            val smoothed = (displayedReadinessPercent * 0.7f + rawReadinessPercent * 0.3f).toInt()
            displayedReadinessPercent =
                if (kotlin.math.abs(smoothed - rawReadinessPercent) <= 1) rawReadinessPercent else smoothed
        }
    }

    fun selectCamera(targetFacing: Int) {
        if (lensFacing == targetFacing) return
        lensFacing = targetFacing
        gapAnalyzer.reset()
        readyEvaluator.reset()
    }

    fun switchCamera() {
        val targetFacing = if (lensFacing == CameraSelector.LENS_FACING_FRONT) {
            CameraSelector.LENS_FACING_BACK
        } else {
            CameraSelector.LENS_FACING_FRONT
        }
        selectCamera(targetFacing)
    }

    fun capturePhoto(
        announce: Boolean = true,
        requireReadiness: Boolean = false
    ) {
        if (isCapturing) return

        if (requireReadiness && !isNormalMode && !isReady) {
            // Re-check readiness at action time in case the live frame changed after speech.
            ttsManager.speak(
                "The framing changed. Let's fix this first: " + gap.instruction,
                force = true
            )
            return
        }

        val activeCapture = imageCapture
        if (activeCapture == null) {
            if (announce) {
                ttsManager.speak("The camera is still getting ready. Please try again in a moment.", force = true)
            }
            return
        }

        val readyAtCapture = isReady
        isCapturing = true
        if (announce) {
            ttsManager.speak("Capturing your photo.", force = true)
        }
        takePhoto(
            context = context,
            imageCapture = activeCapture,
            lensFacing = lensFacing,
            executor = executor,
            onSuccess = { bitmap ->
                onPhotoCaptured(bitmap, readyAtCapture)
            },
            onError = {
                isCapturing = false
                ttsManager.speak("I couldn't capture the photo. Please try again.", force = true)
            }
        )
    }

    // Keep the conversation engine in sync with meaningful guidance changes, not every frame.
    LaunchedEffect(
        mode,
        isReady,
        displayedReadinessPercent,
        gap.type,
        gap.instruction,
        gap.whatISee,
        gap.whyItMatters,
        sceneState.faceDetected,
        sceneState.hasSecondaryPerson,
        sceneState.isLightingGood,
        sceneState.isBackgroundClean
    ) {
        onCameraContextChanged(
            PhotographyConversationContext(
                inCamera = true,
                guidedMode = !isNormalMode,
                modeTitle = mode.title,
                readinessPercent = displayedReadinessPercent.coerceIn(0, 100),
                readyToCapture = isReady,
                faceDetected = sceneState.faceDetected,
                secondaryPersonDetected = sceneState.hasSecondaryPerson,
                lightingGood = sceneState.isLightingGood,
                backgroundClean = sceneState.isBackgroundClean,
                currentInstruction = gap.instruction,
                issueType = gap.type.name,
                whatISee = gap.whatISee,
                whyItMatters = gap.whyItMatters
            )
        )
    }

    LaunchedEffect(pendingVoiceAction) {
        when (pendingVoiceAction) {
            PhotographyVoiceAction.CAPTURE_PHOTO -> capturePhoto(
                announce = false,
                requireReadiness = true
            )
            PhotographyVoiceAction.SWITCH_CAMERA -> switchCamera()
            PhotographyVoiceAction.USE_FRONT_CAMERA -> selectCamera(CameraSelector.LENS_FACING_FRONT)
            PhotographyVoiceAction.USE_BACK_CAMERA -> selectCamera(CameraSelector.LENS_FACING_BACK)
            PhotographyVoiceAction.NONE,
            PhotographyVoiceAction.STOP_SPEAKING -> Unit
        }
        if (pendingVoiceAction != PhotographyVoiceAction.NONE) {
            onVoiceActionHandled()
        }
    }

    // Spoken live guidance is retained; conversational answers are spoken by MainActivity.
    LaunchedEffect(gap.instruction) {
        if (!isNormalMode) {
            ttsManager.speak(gap.instruction)
        }
    }

    // Rebind the analysis use case when switching between normal and guided camera modes.
    LaunchedEffect(lensFacing, previewView, isNormalMode) {
        val pView = previewView ?: return@LaunchedEffect
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)

        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            currentAnalyzer?.close()
            currentAnalyzer = null
            cameraProvider.unbindAll()

            val cameraSelector = CameraSelector.Builder()
                .requireLensFacing(lensFacing)
                .build()

            val preview = Preview.Builder().build().also {
                it.surfaceProvider = pView.surfaceProvider
            }

            val captureUseCase = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()

            imageCapture = captureUseCase

            if (!isNormalMode) {
                val analyzer = FrameAnalyzer(
                    isFrontCamera = (lensFacing == CameraSelector.LENS_FACING_FRONT)
                ) { updatedState ->
                    val (stateWithGuidance, currentGap) = gapAnalyzer.analyzeWithState(updatedState)
                    sceneState = stateWithGuidance
                    gap = currentGap
                    isReady = readyEvaluator.evaluate(
                        currentGap,
                        stateWithGuidance.photographerBrainResult.isReady
                    )
                }
                currentAnalyzer = analyzer

                val imageAnalyzer = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also {
                        it.setAnalyzer(executor, analyzer)
                    }

                try {
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        cameraSelector,
                        preview,
                        imageAnalyzer,
                        captureUseCase
                    )
                } catch (exception: Exception) {
                    exception.printStackTrace()
                }
            } else {
                try {
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        cameraSelector,
                        preview,
                        captureUseCase
                    )
                } catch (exception: Exception) {
                    exception.printStackTrace()
                }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    DisposableEffect(Unit) {
        onDispose {
            currentAnalyzer?.close()
            currentAnalyzer = null
            executor.shutdown()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    previewView = this
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (!isNormalMode) {
            GuidanceOverlay(
                sceneState = sceneState.copy(displayedReadinessPercent = displayedReadinessPercent),
                gap = gap,
                isReady = isReady,
                isDebugMode = isDebugMode,
                onToggleDebug = { isDebugMode = !isDebugMode },
                modifier = Modifier.fillMaxSize()
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(42.dp)
                    .background(Color.Black.copy(alpha = 0.50f), CircleShape)
                    .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color.Black.copy(alpha = 0.65f),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.15f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (isNormalMode) "Normal Camera" else mode.title.ifEmpty { "Professional Photo" },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!isNormalMode) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(top = 1.dp)
                            ) {
                                val statusColor by animateColorAsState(
                                    targetValue = when {
                                        isReady || displayedReadinessPercent >= 90 -> Color(0xFF10B981)
                                        displayedReadinessPercent >= 75 -> Color(0xFF38BDF8)
                                        else -> Color(0xFFF59E0B)
                                    },
                                    animationSpec = tween(durationMillis = 350),
                                    label = "statusColor"
                                )

                                val statusText = when {
                                    isReady || displayedReadinessPercent >= 90 -> "READY TO CAPTURE"
                                    displayedReadinessPercent >= 75 -> "ALMOST READY"
                                    else -> "NOT READY"
                                }

                                Text(
                                    text = "$displayedReadinessPercent%",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = statusColor
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = statusText,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = statusColor,
                                    letterSpacing = 0.5.sp
                                )
                            }
                        }
                    }
                }
            }

            IconButton(
                onClick = ::switchCamera,
                modifier = Modifier
                    .size(42.dp)
                    .background(Color.Black.copy(alpha = 0.50f), CircleShape)
                    .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Default.Cameraswitch,
                    contentDescription = "Switch Camera",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        VoiceAssistantOverlay(
            speechState = speechState,
            lastUserMessage = lastUserMessage,
            assistantMessage = assistantMessage,
            onStartVoice = onStartVoice,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 0.dp)
                .padding(bottom = 116.dp)
        )

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 24.dp)
        ) {
            val shutterBorderColor by animateColorAsState(
                targetValue = if (isNormalMode || isReady) Color(0xFF10B981) else Color.White.copy(alpha = 0.85f),
                animationSpec = tween(durationMillis = 350),
                label = "shutterBorderColor"
            )

            val shutterFillColor by animateColorAsState(
                targetValue = if (isNormalMode || isReady) Color(0xFF10B981) else Color.White,
                animationSpec = tween(durationMillis = 350),
                label = "shutterFillColor"
            )

            Box(
                modifier = Modifier
                    .size(76.dp)
                    .border(3.5.dp, shutterBorderColor, CircleShape)
                    .padding(5.dp)
                    .background(Color.Black.copy(alpha = 0.30f), CircleShape)
                    .clickable { capturePhoto() },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .background(shutterFillColor, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (isNormalMode || isReady) {
                        Icon(
                            imageVector = Icons.Default.Circle,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun takePhoto(
    context: Context,
    imageCapture: ImageCapture,
    lensFacing: Int,
    executor: java.util.concurrent.Executor,
    onSuccess: (Bitmap) -> Unit,
    onError: (Exception) -> Unit
) {
    imageCapture.takePicture(
        executor,
        object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(imageProxy: ImageProxy) {
                val bitmap = try {
                    imageProxyToBitmap(
                        imageProxy,
                        lensFacing == CameraSelector.LENS_FACING_FRONT
                    )
                } catch (exception: Exception) {
                    ContextCompat.getMainExecutor(context).execute { onError(exception) }
                    null
                } finally {
                    imageProxy.close()
                }

                if (bitmap != null) {
                    ContextCompat.getMainExecutor(context).execute { onSuccess(bitmap) }
                }
            }

            override fun onError(exception: ImageCaptureException) {
                ContextCompat.getMainExecutor(context).execute { onError(exception) }
            }
        }
    )
}

private fun imageProxyToBitmap(imageProxy: ImageProxy, isFront: Boolean): Bitmap {
    val buffer = imageProxy.planes[0].buffer
    val bytes = ByteArray(buffer.remaining())
    buffer.get(bytes)
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        ?: throw IllegalStateException("The camera returned an unreadable image.")

    val matrix = Matrix().apply {
        postRotate(imageProxy.imageInfo.rotationDegrees.toFloat())
        if (isFront) {
            postScale(-1f, 1f)
        }
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}
