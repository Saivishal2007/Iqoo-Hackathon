package com.frameguide.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.frameguide.app.domain.ArrowDirection
import com.frameguide.app.domain.Gap
import com.frameguide.app.domain.SceneState
import com.frameguide.app.engine.GapAnalyzer

@Composable
fun GuidanceOverlay(
    sceneState: SceneState,
    gap: Gap,
    isReady: Boolean,
    isDebugMode: Boolean,
    onToggleDebug: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isShowMaskOverlay by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize()) {

        // Canvas Layer: Professional Camera Director HUD & Dashed Framing Guide
        Canvas(modifier = Modifier.fillMaxSize()) {
            val width = size.width
            val height = size.height

            val targetLeft = width * GapAnalyzer.MIN_FACE_CENTER_X
            val targetRight = width * GapAnalyzer.MAX_FACE_CENTER_X
            val targetTop = height * GapAnalyzer.MIN_FACE_CENTER_Y
            val targetBottom = height * GapAnalyzer.MAX_FACE_CENTER_Y

            val targetBoxColor = if (isReady) Color(0xFF10B981) else Color(0x33FFFFFF)

            // Subtle dashed composition HUD box
            drawRoundRect(
                color = targetBoxColor,
                topLeft = Offset(targetLeft, targetTop),
                size = Size(targetRight - targetLeft, targetBottom - targetTop),
                cornerRadius = CornerRadius(24f, 24f),
                style = Stroke(
                    width = if (isReady) 3f else 2f,
                    pathEffect = if (isReady) null else PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
                )
            )

            // Developer-only Debug Overlays
            if (isDebugMode) {
                sceneState.faceBoundsNormalized?.let { bounds ->
                    val faceLeft = bounds.left * width
                    val faceTop = bounds.top * height
                    val faceWidth = bounds.width() * width
                    val faceHeight = bounds.height() * height

                    drawRoundRect(
                        color = if (isReady) Color(0xFF10B981) else Color(0xFFFF9800),
                        topLeft = Offset(faceLeft, faceTop),
                        size = Size(faceWidth, faceHeight),
                        cornerRadius = CornerRadius(16f, 16f),
                        style = Stroke(width = 3f)
                    )

                    drawCircle(
                        color = Color(0xFF0EA5E9),
                        radius = 5f,
                        center = Offset(sceneState.faceCenterX * width, sceneState.faceCenterY * height)
                    )
                }

                if (isShowMaskOverlay) {
                    val maskGrid = sceneState.latestMaskResult.dilatedMaskGrid
                    val rows = 32
                    val cols = 32
                    val cellW = width / cols
                    val cellH = height / rows

                    for (r in 0 until rows) {
                        for (c in 0 until cols) {
                            if (maskGrid[r][c]) {
                                val displayCol = if (sceneState.isFrontCamera) (cols - 1 - c) else c
                                drawRect(
                                    color = Color(0x4410B981),
                                    topLeft = Offset(displayCol * cellW, r * cellH),
                                    size = Size(cellW, cellH)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Floating Lower Third: Premium Translucent Glass Guidance Card
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 110.dp, start = 20.dp, end = 20.dp)
        ) {
            FloatingGuidanceCard(
                gap = gap,
                isReady = isReady
            )
        }

        // Floating Debug Toggle Icon (Discreet at Top Left)
        IconButton(
            onClick = onToggleDebug,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(top = 70.dp, start = 16.dp)
                .background(
                    if (isDebugMode) Color(0xFF0EA5E9) else Color.Black.copy(alpha = 0.40f),
                    CircleShape
                )
                .size(32.dp)
        ) {
            Icon(
                imageVector = Icons.Default.BugReport,
                contentDescription = "Toggle Developer Telemetry",
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
        }

        // Developer Telemetry Panel (Displayed ONLY when isDebugMode == true)
        if (isDebugMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(top = 110.dp, start = 16.dp, end = 16.dp)
            ) {
                DeveloperTelemetryPanel(
                    sceneState = sceneState,
                    gap = gap,
                    isShowMaskOverlay = isShowMaskOverlay,
                    onToggleMask = { isShowMaskOverlay = !isShowMaskOverlay }
                )
            }
        }
    }
}

/**
 * Floating Guidance Card in lower third:
 * Visual Focus: DO THIS main action (17-18sp bold white text) -> WHAT I SEE category badge -> WHY IT MATTERS secondary explanation.
 */
@Composable
private fun FloatingGuidanceCard(
    gap: Gap,
    isReady: Boolean
) {
    val cardBgColor by animateColorAsState(
        targetValue = if (isReady) Color(0xFF064E3B).copy(alpha = 0.92f) else Color(0xFF0F172A).copy(alpha = 0.85f),
        animationSpec = tween(durationMillis = 350),
        label = "cardBgColor"
    )

    val borderColor by animateColorAsState(
        targetValue = if (isReady) Color(0xFF10B981) else Color(0xFF38BDF8).copy(alpha = 0.35f),
        animationSpec = tween(durationMillis = 350),
        label = "borderColor"
    )

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cardBgColor,
        border = androidx.compose.foundation.BorderStroke(1.dp, borderColor),
        shadowElevation = 12.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Category Badge (WHAT I SEE)
            if (gap.whatISee.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isReady) Color(0xFF10B981).copy(alpha = 0.22f) else Color(0xFF38BDF8).copy(alpha = 0.18f),
                    modifier = Modifier.padding(bottom = 6.dp)
                ) {
                    Text(
                        text = gap.whatISee.uppercase(),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isReady) Color(0xFF10B981) else Color(0xFF38BDF8),
                        letterSpacing = 0.8.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }

            // DO THIS: Primary Visual Focus (17-18sp Bold White Action)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(vertical = 2.dp)
            ) {
                val arrowIcon = when (gap.arrowDirection) {
                    ArrowDirection.LEFT -> Icons.AutoMirrored.Filled.ArrowBack
                    ArrowDirection.RIGHT -> Icons.AutoMirrored.Filled.ArrowForward
                    ArrowDirection.UP -> Icons.Default.ArrowUpward
                    ArrowDirection.DOWN -> Icons.Default.ArrowDownward
                    ArrowDirection.IN -> Icons.Default.ZoomIn
                    ArrowDirection.OUT -> Icons.Default.ZoomOut
                    ArrowDirection.NONE -> if (isReady) Icons.Default.CheckCircle else null
                }

                if (arrowIcon != null) {
                    Icon(
                        imageVector = arrowIcon,
                        contentDescription = null,
                        tint = if (isReady) Color(0xFF10B981) else Color(0xFF38BDF8),
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }

                AnimatedContent(
                    targetState = gap.instruction,
                    transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(200)) },
                    label = "instructionText"
                ) { text ->
                    Text(
                        text = text,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // WHY IT MATTERS: Secondary Context Explanation
            if (gap.whyItMatters.isNotBlank()) {
                Text(
                    text = gap.whyItMatters,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Normal,
                    color = Color(0xFF94A3B8),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

/**
 * Developer Telemetry Panel (Rendered ONLY when developer debug mode is explicitly toggled ON).
 */
@Composable
private fun DeveloperTelemetryPanel(
    sceneState: SceneState,
    gap: Gap,
    isShowMaskOverlay: Boolean,
    onToggleMask: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.Black.copy(alpha = 0.90f),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF0EA5E9))
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "PERCEPTION TELEMETRY",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF38BDF8),
                    fontFamily = FontFamily.Monospace
                )
                Button(
                    onClick = onToggleMask,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isShowMaskOverlay) Color(0xFF10B981) else Color(0xFF334155)
                    ),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    modifier = Modifier.height(24.dp)
                ) {
                    Text(
                        text = if (isShowMaskOverlay) "HIDE MASK" else "SHOW MASK",
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            val handObs = sceneState.handObstructionResult
            val obs = sceneState.sceneObservation

            Text(text = "People: ${obs.subjectCount} / conf: %.2f".format(obs.subjectConfidence), fontSize = 8.5.sp, color = Color.White, fontFamily = FontFamily.Monospace)
            Text(text = "Face: ${if (sceneState.faceDetected) "visible" else "missing"} / conf: 1.00", fontSize = 8.5.sp, color = Color.White, fontFamily = FontFamily.Monospace)
            Text(text = "Hand: ${handObs.observation.name} / conf: %.2f (face:%.0f%% head:%.0f%%)".format(handObs.confidence, handObs.faceOverlapPct, handObs.headOverlapPct), fontSize = 8.5.sp, color = if (handObs.isObstructionPresent) Color(0xFFFF9800) else Color.White, fontFamily = FontFamily.Monospace)
            Text(text = "Posture: ${sceneState.postureObservation.name} (leaning: ${sceneState.isBodyLeaning})", fontSize = 8.5.sp, color = Color.White, fontFamily = FontFamily.Monospace)
            Text(text = "Head: yaw:%.1f° pitch:%.1f° roll:%.1f°".format(sceneState.smoothedYaw, sceneState.headPitch ?: 0f, sceneState.headRoll ?: 0f), fontSize = 8.5.sp, color = Color.White, fontFamily = FontFamily.Monospace)
            Text(text = "Eyes: ${obs.eyes.name} (open: ${sceneState.areEyesOpen})", fontSize = 8.5.sp, color = Color.White, fontFamily = FontFamily.Monospace)
            Text(text = "Expression: ${sceneState.reactionState.name} (smile: %.2f)".format(sceneState.smilingProb ?: 0f), fontSize = 8.5.sp, color = Color.White, fontFamily = FontFamily.Monospace)
            Text(text = "Background: ${sceneState.backgroundStatus.name} (head:%.2f shoulder:%.2f near:%.2f)".format(sceneState.headAdjacentDistraction, sceneState.shoulderAdjacentDistraction, sceneState.nearbyDistractionScore), fontSize = 8.5.sp, color = Color.White, fontFamily = FontFamily.Monospace)
            Text(text = "Composition: ${sceneState.compositionStatus.name} (headroom: %.2f)".format(sceneState.headroomEstimate), fontSize = 8.5.sp, color = Color.White, fontFamily = FontFamily.Monospace)
            Text(text = "Camera: ${sceneState.cameraHeightStatus.name} / conf: %.2f".format(sceneState.cameraHeightConfidence), fontSize = 8.5.sp, color = Color.White, fontFamily = FontFamily.Monospace)
            Text(text = "Lighting: ${sceneState.lightingStatus.name} / conf: %.2f".format(sceneState.lightingConfidence), fontSize = 8.5.sp, color = Color.White, fontFamily = FontFamily.Monospace)
            Text(text = "Stability: ${if (sceneState.isStable) "STABLE" else "UNSTABLE"} / score: %.2f".format(sceneState.stabilityScore), fontSize = 8.5.sp, color = Color.White, fontFamily = FontFamily.Monospace)

            HorizontalDivider(modifier = Modifier.padding(vertical = 3.dp), color = Color(0xFF334155))

            val brainDom = sceneState.photographerBrainResult.dominantEvidence
            val readiness = sceneState.captureReadiness ?: sceneState.photographerBrainResult.captureReadiness
            val rawReadiness = readiness?.scorePercent ?: 0
            val displayedReadiness = sceneState.displayedReadinessPercent.takeIf { it > 0 } ?: rawReadiness
            val nowMs = System.currentTimeMillis()
            val lockAgeMs = (nowMs - sceneState.guidanceLockTimestampMs).coerceAtLeast(0L)
            val switchAllowed = lockAgeMs >= 2000L || sceneState.guidanceCandidateGap == com.frameguide.app.domain.GapType.READY || gap.type == com.frameguide.app.domain.GapType.READY

            Text(text = "CONTRACT: Professional Profile", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color(0xFF38BDF8), fontFamily = FontFamily.Monospace)
            Text(text = "BRAIN DOMAIN: ${brainDom?.domain?.name ?: "NONE"}", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = if (brainDom == null) Color(0xFF10B981) else Color(0xFFFF9800), fontFamily = FontFamily.Monospace)
            Text(text = "BRAIN ACTION: ${brainDom?.suggestedGapType?.name ?: "READY"}", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = if (brainDom == null) Color(0xFF10B981) else Color(0xFFFF9800), fontFamily = FontFamily.Monospace)
            Text(text = "LOCK STATE: ${gap.type.name} (${lockAgeMs}ms/2000ms) | Cand: ${sceneState.guidanceCandidateGap.name} (${sceneState.guidanceCandidateFrames}f) | Switch: ${if (switchAllowed) "YES" else "NO"}", fontSize = 8.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF59E0B), fontFamily = FontFamily.Monospace)
            Text(text = "READINESS: Raw ${rawReadiness}% | Disp ${displayedReadiness}% (${readiness?.state?.name ?: "N/A"})", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color(0xFF38BDF8), fontFamily = FontFamily.Monospace)
        }
    }
}
