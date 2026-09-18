package com.example.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.util.Log
import com.example.service.AiDrawingApiService
import com.example.service.RealtimeAudioHandler
import com.example.service.VolcengineRealtimeManager
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * RealtimeVoiceInteractionScreen provides a kid-friendly UI for Doubao Realtime S2S.
 * Features a pulsing interaction ball and timbre selection.
 */
@Composable
fun RealtimeVoiceInteractionScreen(
    onDismiss: () -> Unit,
    onMessageReceived: (JSONObject) -> Unit
) {
    var isConnected by remember { mutableStateOf(false) }
    var transcript by remember { mutableStateOf("正在连接探奇老师...") }
    var currentTimbre by remember { mutableStateOf("Anna") }
    var energyLevel by remember { mutableStateOf(0f) }
    var isRecording by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (!isGranted) {
            transcript = "需要麦克风权限才能进行语音交互"
        }
    }

    val audioHandler = remember {
        RealtimeAudioHandler(targetSampleRate = 16000) { pcm ->
            VolcengineRealtimeManager.sendAudio(pcm)
            // Simple energy calculation for animation
            var sum = 0L
            for (i in pcm.indices step 2) {
                val sample = (pcm[i].toInt() and 0xFF) or (pcm[i+1].toInt() shl 8)
                sum += (sample * sample).toLong()
            }
            energyLevel = (Math.sqrt((sum / (pcm.size / 2)).toDouble()) / 10000.0).toFloat().coerceIn(0f, 1f)
        }
    }

    LaunchedEffect(Unit) {
        val config = AiDrawingApiService.getRealtimeConfig()
        if (config != null) {
            VolcengineRealtimeManager.onConnected = {
                isConnected = true
                transcript = "我准备好啦！跟我说话吧"
                VolcengineRealtimeManager.startSession(currentTimbre)
            }
            VolcengineRealtimeManager.onMessageReceived = { msg ->
                try {
                    val json = JSONObject(msg)
                    val type = json.optString("type")
                    val textResponse = json.optString("text_response")
                    
                    if (textResponse.isNotEmpty()) {
                        when (type) {
                            "text_delta" -> {
                                // If it's a new turn, we might want to clear. 
                                // But for simplicity, we just append or replace based on how the server sends it.
                                // In v3, text.delta is usually incremental chunks.
                                if (transcript == "探奇思考中..." || transcript == "我准备好啦！跟我说话吧") {
                                    transcript = textResponse
                                } else {
                                    transcript += textResponse
                                }
                            }
                            "input_transcription" -> {
                                transcript = "你好像在说: $textResponse"
                            }
                            else -> {
                                transcript = textResponse
                            }
                        }
                    }
                    onMessageReceived(json)
                } catch (e: Exception) {
                    Log.e("RealtimeScreen", "Failed to parse message", e)
                }
            }
            VolcengineRealtimeManager.onAudioReceived = { audio ->
                audioHandler.queueAudio(audio)
            }
            VolcengineRealtimeManager.onDisconnected = {
                isConnected = false
                isRecording = false
            }
            VolcengineRealtimeManager.onError = { err ->
                transcript = "连接遇到点小问题: $err"
                isConnected = false
                isRecording = false
            }
            VolcengineRealtimeManager.connect(config)
        } else {
            transcript = "无法获取配置，请检查网络"
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            audioHandler.stopRecording()
            audioHandler.stopPlayback()
            VolcengineRealtimeManager.disconnect()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF121212).copy(alpha = 0.95f)
    ) {
        val scope = rememberCoroutineScope()

        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "探奇 AI 实时语音",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "关闭", tint = Color.White)
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Interaction Ball
            VoiceInteractionBall(energy = energyLevel, isRecording = isRecording) {
                val hasPermission = androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.RECORD_AUDIO
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED

                if (!hasPermission) {
                    permissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                    return@VoiceInteractionBall
                }

                if (!isConnected) {
                    transcript = "正在重新连接..."
                    scope.launch {
                        val config = AiDrawingApiService.getRealtimeConfig()
                        if (config != null) {
                            VolcengineRealtimeManager.connect(config)
                        } else {
                            transcript = "重连失败，请检查网络"
                        }
                    }
                    return@VoiceInteractionBall
                }

                if (!isRecording) {
                    audioHandler.startRecording()
                    audioHandler.startPlayback()
                    isRecording = true
                    transcript = "正在听你说话..."
                } else {
                    audioHandler.stopRecording()
                    VolcengineRealtimeManager.commitAudio() // Trigger ASR and response generation
                    isRecording = false
                    transcript = "探奇思考中..."
                }
            }

            Spacer(modifier = Modifier.height(32.dp))

            // Transcript
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1D192B))
            ) {
                Text(
                    text = transcript,
                    color = Color(0xFFD0BCFF),
                    fontSize = 16.sp,
                    modifier = Modifier.padding(16.dp)
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            // Timbre Selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TimbreChip("Anna", currentTimbre == "Anna") { 
                    currentTimbre = "Anna"
                    VolcengineRealtimeManager.startSession("Anna")
                }
                Spacer(modifier = Modifier.width(8.dp))
                TimbreChip("Mia", currentTimbre == "Mia") { 
                    currentTimbre = "Mia"
                    VolcengineRealtimeManager.startSession("Mia")
                }
                Spacer(modifier = Modifier.width(8.dp))
                TimbreChip("Bella", currentTimbre == "Bella") { 
                    currentTimbre = "Bella"
                    VolcengineRealtimeManager.startSession("Bella")
                }
            }
            
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
fun VoiceInteractionBall(
    energy: Float,
    isRecording: Boolean,
    onClick: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition()
    val baseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        )
    )

    val energyScale = 1f + energy * 0.5f

    Box(
        modifier = Modifier
            .size(150.dp)
            .scale(if (isRecording) energyScale else baseScale)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFFD0BCFF), Color(0xFF6750A4))
                )
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isRecording) Icons.Default.Mic else Icons.Default.Mic,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(48.dp)
        )
    }
}

@Composable
fun TimbreChip(name: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.clickable { onClick() },
        shape = RoundedCornerShape(12.dp),
        color = if (selected) Color(0xFF6750A4) else Color(0xFF2B2640)
    ) {
        Text(
            text = name,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            fontSize = 14.sp
        )
    }
}
