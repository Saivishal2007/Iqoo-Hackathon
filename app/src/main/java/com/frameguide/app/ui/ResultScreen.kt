package com.frameguide.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.frameguide.app.domain.Mode
import com.frameguide.app.vision.ImageAdjustmentSuggestions
import com.frameguide.app.vision.SuggestedAdjustmentsCalculator
import kotlin.math.roundToInt

@Composable
fun ResultScreen(
    mode: Mode,
    bitmap: Bitmap?,
    isReady: Boolean = true,
    onRetake: () -> Unit,
    onDone: () -> Unit
) {
    val scrollState = rememberScrollState()
    val calculator = remember { SuggestedAdjustmentsCalculator() }

    val initialSuggestions = remember(bitmap) {
        bitmap?.let { calculator.calculateSuggestions(it) } ?: ImageAdjustmentSuggestions(0, 0, 0, 0, 0)
    }

    // Slider State Variables
    var brightnessVal by remember { mutableFloatStateOf(initialSuggestions.brightnessDelta.toFloat()) }
    var contrastVal by remember { mutableFloatStateOf(initialSuggestions.contrastDelta.toFloat()) }
    var saturationVal by remember { mutableFloatStateOf(initialSuggestions.saturationDelta.toFloat()) }
    var exposureVal by remember { mutableFloatStateOf(initialSuggestions.exposureDelta.toFloat()) }
    var sharpnessVal by remember { mutableFloatStateOf(initialSuggestions.sharpnessDelta.toFloat()) }

    var isBeforeMode by remember { mutableStateOf(false) }

    // Re-render enhanced bitmap whenever slider values change
    val displayedBitmap = remember(bitmap, brightnessVal, contrastVal, saturationVal, exposureVal, sharpnessVal, isBeforeMode) {
        if (bitmap == null) null
        else if (isBeforeMode) bitmap
        else {
            calculator.applyAdjustments(
                original = bitmap,
                brightnessDelta = brightnessVal.roundToInt(),
                contrastDelta = contrastVal.roundToInt(),
                saturationDelta = saturationVal.roundToInt(),
                exposureDelta = exposureVal.roundToInt(),
                sharpnessDelta = sharpnessVal.roundToInt()
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF090D16))
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .verticalScroll(scrollState),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {

        val isPerfectShot = isReady || mode == Mode.NORMAL_CAMERA
        val bannerBgColor = if (isPerfectShot) Color(0xFF10B981).copy(alpha = 0.15f) else Color(0xFFF59E0B).copy(alpha = 0.15f)
        val bannerBorderColor = if (isPerfectShot) Color(0xFF10B981).copy(alpha = 0.3f) else Color(0xFFF59E0B).copy(alpha = 0.4f)
        val bannerTextColor = if (isPerfectShot) Color(0xFF10B981) else Color(0xFFF59E0B)
        val bannerText = if (mode == Mode.NORMAL_CAMERA) "PHOTO CAPTURED" else if (isPerfectShot) "PERFECT SHOT CAPTURED" else "PHOTO CAPTURED — NEEDS ADJUSTMENT"

        // Header Title
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = bannerBgColor,
                border = androidx.compose.foundation.BorderStroke(1.dp, bannerBorderColor),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = bannerTextColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = bannerText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = bannerTextColor,
                        letterSpacing = 0.8.sp
                    )
                }
            }

            Text(
                text = mode.title.ifEmpty { "Professional Profile" },
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )

            Text(
                text = if (mode == Mode.NORMAL_CAMERA) "Clean photo capture." else "FrameGuide helped you get the shot.",
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal,
                color = Color(0xFF94A3B8),
                modifier = Modifier.padding(top = 2.dp)
            )
        }

        // Captured Photo Preview Card (Hero Element)
        Box(
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .aspectRatio(3f / 4f)
                .clip(RoundedCornerShape(24.dp))
                .border(1.5.dp, bannerBorderColor, RoundedCornerShape(24.dp))
                .background(Color(0xFF1E293B))
        ) {
            if (displayedBitmap != null) {
                Image(
                    bitmap = displayedBitmap.asImageBitmap(),
                    contentDescription = "Captured Photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = "Photo Captured", color = Color.White, fontSize = 18.sp)
                }
            }

            // Mode Badge (Before vs After)
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp),
                shape = RoundedCornerShape(8.dp),
                color = if (isBeforeMode) Color(0xFFFF9800) else Color(0xFF0EA5E9)
            ) {
                Text(
                    text = if (isBeforeMode) "BEFORE" else "AFTER",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        // Quality Analysis Clean Checklist Card
        if (mode != Mode.NORMAL_CAMERA) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = Color(0xFF131B2E),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2A364F))
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "SHOT QUALITY VERIFIED",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF64748B),
                        letterSpacing = 1.sp
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricCheckBadge("Framing")
                            MetricCheckBadge("Head position")
                            MetricCheckBadge("Eyes")
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricCheckBadge("Background")
                            MetricCheckBadge("Lighting")
                            MetricCheckBadge("Composition")
                        }
                    }
                }
            }
        }

        // Camera Editing Enhancements Section (Secondary Controls)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF131B2E),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2A364F))
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.AutoFixHigh,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "IMAGE ENHANCEMENTS",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFE2E8F0),
                            letterSpacing = 0.5.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Adjustment Sliders
                EnhancementSlider(
                    label = "Brightness",
                    value = brightnessVal,
                    range = -15f..15f,
                    onValueChange = { brightnessVal = it; isBeforeMode = false }
                )
                EnhancementSlider(
                    label = "Contrast",
                    value = contrastVal,
                    range = -15f..15f,
                    onValueChange = { contrastVal = it; isBeforeMode = false }
                )
                EnhancementSlider(
                    label = "Saturation",
                    value = saturationVal,
                    range = -15f..15f,
                    onValueChange = { saturationVal = it; isBeforeMode = false }
                )
                EnhancementSlider(
                    label = "Exposure",
                    value = exposureVal,
                    range = -15f..15f,
                    onValueChange = { exposureVal = it; isBeforeMode = false }
                )
                EnhancementSlider(
                    label = "Sharpness",
                    value = sharpnessVal,
                    range = 0f..15f,
                    onValueChange = { sharpnessVal = it; isBeforeMode = false }
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Action Controls: [Apply Suggestions], [Reset], [Before / After]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            brightnessVal = initialSuggestions.brightnessDelta.toFloat()
                            contrastVal = initialSuggestions.contrastDelta.toFloat()
                            saturationVal = initialSuggestions.saturationDelta.toFloat()
                            exposureVal = initialSuggestions.exposureDelta.toFloat()
                            sharpnessVal = initialSuggestions.sharpnessDelta.toFloat()
                            isBeforeMode = false
                        },
                        modifier = Modifier.weight(1.3f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0EA5E9)),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Icon(imageVector = Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(text = "Apply Suggestions", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = {
                            brightnessVal = 0f
                            contrastVal = 0f
                            saturationVal = 0f
                            exposureVal = 0f
                            sharpnessVal = 0f
                            isBeforeMode = false
                        },
                        modifier = Modifier.weight(0.9f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Icon(imageVector = Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(text = "Reset", fontSize = 11.sp)
                    }

                    OutlinedButton(
                        onClick = { isBeforeMode = !isBeforeMode },
                        modifier = Modifier.weight(1.1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (isBeforeMode) Color(0xFFFF9800) else Color(0xFF38BDF8)
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Icon(imageVector = Icons.Default.Compare, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(text = if (isBeforeMode) "Before" else "Before/After", fontSize = 11.sp)
                    }
                }
            }
        }

        // Final Action Buttons: [Retake] and [Use Photo]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            OutlinedButton(
                onClick = onRetake,
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF475569)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
            ) {
                Icon(imageVector = Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = "Retake", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }

            Button(
                onClick = onDone,
                modifier = Modifier
                    .weight(1.2f)
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981))
            ) {
                Icon(imageVector = Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = "Use Photo", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun EnhancementSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    val roundedVal = value.roundToInt()
    val formattedStr = if (roundedVal > 0) "+$roundedVal" else "$roundedVal"

    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, fontSize = 12.sp, color = Color(0xFF94A3B8), fontWeight = FontWeight.Medium)
            Text(
                text = formattedStr,
                fontSize = 12.sp,
                color = if (roundedVal != 0) Color(0xFF38BDF8) else Color.White,
                fontWeight = FontWeight.Bold
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Color(0xFF38BDF8),
                activeTrackColor = Color(0xFF0EA5E9),
                inactiveTrackColor = Color(0xFF334155)
            ),
            modifier = Modifier.height(28.dp)
        )
    }
}

@Composable
private fun MetricCheckBadge(label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = Icons.Default.CheckCircle,
            contentDescription = null,
            tint = Color(0xFF10B981),
            modifier = Modifier.size(15.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White
        )
    }
}
