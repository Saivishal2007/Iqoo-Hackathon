package com.frameguide.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.frameguide.app.audio.SpeechState

@Composable
fun VoiceAssistantOverlay(
    speechState: SpeechState,
    lastUserMessage: String,
    assistantMessage: String,
    onStartVoice: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isListening = speechState is SpeechState.Listening
    val isProcessing = speechState is SpeechState.Processing
    val statusText = when {
        isListening -> "LISTENING · SPEAK NOW"
        isProcessing -> "THINKING"
        speechState is SpeechState.Error -> "VOICE INPUT · TRY AGAIN"
        else -> "FRAMEGUIDE VOICE DIRECTOR"
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = Color(0xF20B1220),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.17f)),
        shadowElevation = 10.dp
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 10.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = statusText,
                    color = if (isListening) Color(0xFF38BDF8) else Color(0xFF94A3B8),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.9.sp
                )
                Spacer(modifier = Modifier.size(3.dp))
                if (lastUserMessage.isNotBlank()) {
                    Text(
                        text = "YOU  ·  $lastUserMessage",
                        color = Color(0xFFCBD5E1),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = assistantMessage.ifBlank {
                        "Ask me: “Am I ready?”, “What should I fix?” or “Give me a pose tip.”"
                    },
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 16.sp
                )
                if (speechState is SpeechState.Error) {
                    Text(
                        text = speechState.message,
                        color = Color(0xFFFCA5A5),
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = onStartVoice,
                enabled = !isListening && !isProcessing,
                modifier = Modifier
                    .size(46.dp)
                    .background(
                        color = if (isListening) Color(0xFFE11D48) else Color(0xFF0284C7),
                        shape = CircleShape
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Default.Mic,
                    contentDescription = "Ask FrameGuide a question",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}
