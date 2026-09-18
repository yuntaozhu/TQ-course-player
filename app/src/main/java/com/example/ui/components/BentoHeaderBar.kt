package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.CourseViewModel
import com.example.ui.PlaybackMode
import com.example.ui.theme.BentoStatusConnected
import com.example.ui.theme.BentoStatusDisconnected

@Composable
fun BentoHeaderBar(
    viewModel: CourseViewModel,
    isUsbConnected: Boolean,
    onRescanUsb: () -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onOpenManual: () -> Unit,
    onOpenDrawingStudio: () -> Unit = {},
    onExportLogs: () -> Unit = {},
    onExit: () -> Unit = {}
) {
    val currentMode by viewModel.currentMode.collectAsState()
    var isSearchExpanded by remember { mutableStateOf(false) }

    Surface(
        color = Color.White.copy(alpha = 0.9f),
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSearchExpanded) {
                // Search Input Field Bar
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("搜索课程名称或分类...", fontSize = 14.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    trailingIcon = {
                        IconButton(onClick = {
                            onSearchQueryChange("")
                            isSearchExpanded = false
                        }) {
                            Icon(Icons.Default.Close, contentDescription = "关闭搜索")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                // Main Header Title & USB Status Pill
                Column {
                    Text(
                        text = "探奇机器人课件",
                        color = Color(0xFF6750A4),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .clickable { onRescanUsb() }
                    ) {
                        val infiniteTransition = rememberInfiniteTransition(label = "pulse")
                        val alpha by infiniteTransition.animateFloat(
                            initialValue = 0.4f,
                            targetValue = 1.0f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(800, easing = LinearEasing),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "alpha"
                        )

                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isUsbConnected) BentoStatusConnected.copy(alpha = alpha)
                                    else BentoStatusDisconnected.copy(alpha = alpha)
                                )
                        )

                        Spacer(modifier = Modifier.width(6.dp))

                        Text(
                            text = if (isUsbConnected) "USB 设备已连接" else "未检测到 USB (点击重试)",
                            color = if (isUsbConnected) Color(0xFF475569) else BentoStatusDisconnected,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )

                        if (!isUsbConnected) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "重新扫描",
                                tint = BentoStatusDisconnected,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }

                // Global Mode Selector (Added to Home Screen)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 8.dp)
                ) {
                    PlaybackMode.entries.forEach { mode ->
                        val isSelected = currentMode == mode
                        Surface(
                            onClick = { viewModel.setPlaybackMode(mode) },
                            shape = RoundedCornerShape(16.dp),
                            color = if (isSelected) Color(0xFFD0BCFF) else Color(0xFFF1F5F9),
                            border = if (!isSelected) BorderStroke(1.dp, Color(0xFFE2E8F0)) else null
                        ) {
                            Text(
                                text = when (mode) {
                                    PlaybackMode.AUTO -> "🤖 自动"
                                    PlaybackMode.VOICE -> "🎙️ 语音"
                                    PlaybackMode.MANUAL_REMOTE -> "🎮 遥控"
                                },
                                color = if (isSelected) Color(0xFF21005D) else Color(0xFF475569),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                // Header Action Buttons
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    // AI Drawing Studio Button
                    IconButton(
                        onClick = onOpenDrawingStudio,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFFFD8E4))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Palette,
                            contentDescription = "探奇 AI 魔法画室",
                            tint = Color(0xFF31111D),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Manual Button
                    IconButton(
                        onClick = onOpenManual,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFEADDFF))
                    ) {
                        Icon(
                            imageVector = Icons.Default.MenuBook,
                            contentDescription = "机器人说明书",
                            tint = Color(0xFF21005D),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Search Button
                    IconButton(
                        onClick = { isSearchExpanded = true },
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFEADDFF))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "搜索",
                            tint = Color(0xFF21005D),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Storage Rescan Button
                    IconButton(
                        onClick = onRescanUsb,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFEADDFF))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Usb,
                            contentDescription = "存储设备",
                            tint = Color(0xFF21005D),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Log Export Button
                    IconButton(
                        onClick = onExportLogs,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFEADDFF))
                    ) {
                        Icon(
                            imageVector = Icons.Default.BugReport,
                            contentDescription = "导出日志",
                            tint = Color(0xFF21005D),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Exit App Button
                    IconButton(
                        onClick = onExit,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFF9DEDC))
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                            contentDescription = "退出程序",
                            tint = Color(0xFF410E0B),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}
