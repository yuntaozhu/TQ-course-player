package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.service.RobotHardwareManager
import com.example.ui.CourseViewModel
import com.example.ui.PlaybackMode

@Composable
fun GlobalPlaybackHeader(
    viewModel: CourseViewModel,
    onClose: () -> Unit,
    onOpenAiAssistant: () -> Unit,
    // Mode specific optional content
    autoTimerContent: @Composable (() -> Unit)? = null
) {
    val currentMode by viewModel.currentMode.collectAsState()
    val autoReadOnFlip by viewModel.autoReadOnFlip.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current

    Surface(
        color = Color.Black.copy(alpha = 0.6f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.15f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onClose,
                modifier = Modifier.height(40.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB3261E))
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("退出本节课", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }

            // Center: Mode Selector (The 3 modes requested)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlaybackMode.entries.forEach { mode ->
                    val isSelected = currentMode == mode
                    Surface(
                        onClick = {
                            RobotHardwareManager.resetAllHardware(context)
                            viewModel.setPlaybackMode(mode)
                        },
                        shape = RoundedCornerShape(20.dp),
                        color = if (isSelected) Color(0xFFD0BCFF) else Color.Transparent,
                        border = if (!isSelected) BorderStroke(1.dp, Color.White.copy(alpha = 0.3f)) else null,
                        modifier = Modifier.height(36.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = when (mode) {
                                    PlaybackMode.AUTO -> "🤖 自动模式"
                                    PlaybackMode.VOICE -> "🎙️ 语音模式"
                                    PlaybackMode.MANUAL_REMOTE -> "🎮 遥控模式"
                                },
                                color = if (isSelected) Color(0xFF21005D) else Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Right: AI Assistant + Mode specific status
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Show timer if in AUTO mode
                if (currentMode == PlaybackMode.AUTO && autoTimerContent != null) {
                    autoTimerContent()
                }

                // Show auto-read toggle if in REMOTE mode
                if (currentMode == PlaybackMode.MANUAL_REMOTE) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .background(Color.White.copy(alpha = 0.1f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("自动朗读", color = Color.White, fontSize = 11.sp)
                        Switch(
                            checked = autoReadOnFlip,
                            onCheckedChange = { viewModel.autoReadOnFlip.value = it },
                            modifier = Modifier.scale(0.65f)
                        )
                    }
                }

                // AI Assistant Button
                Surface(
                    onClick = onOpenAiAssistant,
                    shape = RoundedCornerShape(20.dp),
                    color = Color(0xFF6750A4),
                    border = BorderStroke(1.dp, Color(0xFFD0BCFF))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.SmartToy,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "AI助手",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    val showDialog by viewModel.showModeSelectionDialog.collectAsState()
    if (showDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.showModeSelectionDialog.value = false },
            title = {
                Text(
                    text = "⚙️ 选择控制模式",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    PlaybackMode.entries.forEach { mode ->
                        val isSelected = currentMode == mode
                        Surface(
                            onClick = {
                                RobotHardwareManager.resetAllHardware(context)
                                viewModel.setPlaybackMode(mode)
                                viewModel.showModeSelectionDialog.value = false
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) Color(0xFF6750A4) else Color(0xFF1D192B),
                            border = BorderStroke(1.dp, if (isSelected) Color(0xFFD0BCFF) else Color.White.copy(alpha = 0.15f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = when (mode) {
                                        PlaybackMode.AUTO -> "🤖 自动讲课模式"
                                        PlaybackMode.VOICE -> "🎙️ 语音控制模式"
                                        PlaybackMode.MANUAL_REMOTE -> "🎮 手动遥控模式"
                                    },
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Text(
                                        text = "✓",
                                        color = Color(0xFFD0BCFF),
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.showModeSelectionDialog.value = false }) {
                    Text("取消", color = Color(0xFFD0BCFF))
                }
            },
            containerColor = Color(0xFF1C1B1F),
            shape = RoundedCornerShape(24.dp)
        )
    }
}
