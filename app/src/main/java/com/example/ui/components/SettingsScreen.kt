package com.example.ui.components

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.service.ThermalPrinterManager
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    isUsbConnected: Boolean,
    onRescanUsb: () -> Unit,
    onOpenPrinterConfig: () -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var keepScreenOn by remember { mutableStateOf(true) }
    var autoPlayNext by remember { mutableStateOf(false) }
    var isRescanning by remember { mutableStateOf(false) }

    val printerState by ThermalPrinterManager.connectionState.collectAsState()
    val connectedDeviceName by ThermalPrinterManager.connectedDeviceName.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "探奇机器人设备设置",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF21005D)
        )

        // U-Disk Storage Card
        Surface(
            color = Color.White,
            shape = RoundedCornerShape(24.dp),
            shadowElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.SdStorage,
                        contentDescription = null,
                        tint = Color(0xFF6750A4),
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "内部存储课件",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF1D192B)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = if (isUsbConnected) "状态：已找到课件目录" else "状态：尚未找到课件（请点下方重新扫描）",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isUsbConnected) Color(0xFF1B5E20) else Color(0xFFB3261E)
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "将课件放到「内部存储设备/course」下的 1册、3册、5册、7册。重新扫描会自动发现多种挂载路径。",
                    fontSize = 12.sp,
                    color = Color(0xFF49454F)
                )

                Spacer(modifier = Modifier.height(6.dp))

                com.example.data.CourseStoragePaths.candidateCoursePathStrings().take(6).forEach { path ->
                    Text(
                        text = "• $path",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF21005D)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = {
                        if (isRescanning) return@Button
                        isRescanning = true
                        onRescanUsb()
                        Toast.makeText(context, "正在重新扫描课件…", Toast.LENGTH_SHORT).show()
                        // onRescanUsb 由上层负责 await+Toast；此处仅防抖
                        coroutineScope.launch {
                            kotlinx.coroutines.delay(800)
                            isRescanning = false
                        }
                    },
                    enabled = !isRescanning,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6750A4)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isRescanning) "扫描中…" else "重新扫描课件", fontWeight = FontWeight.Bold)
                }
            }
        }

        // Thermal Printer Settings Card
        Surface(
            color = Color.White,
            shape = RoundedCornerShape(24.dp),
            shadowElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Print,
                        contentDescription = null,
                        tint = Color(0xFF6750A4),
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "热敏打印机配置 (佳博/Gainscha SDK)",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF1D192B)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "打印机连接状态",
                            fontSize = 12.sp,
                            color = Color(0xFF49454F)
                        )
                        Text(
                            text = if (printerState == "已连接") "已连接: ${connectedDeviceName ?: ""}" else printerState,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (printerState == "已连接") Color(0xFF2E7D32) else Color(0xFFB3261E)
                        )
                    }

                    Button(
                        onClick = onOpenPrinterConfig,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6750A4)),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text(if (printerState == "已连接") "切换/管理" else "扫描连接")
                    }
                }
            }
        }

        // Hardware & Display Settings
        Surface(
            color = Color.White,
            shape = RoundedCornerShape(24.dp),
            shadowElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Tv,
                        contentDescription = null,
                        tint = Color(0xFF6750A4),
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "机器人屏幕与播放偏好",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF1D192B)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("播放时保持屏幕常亮", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("防止机器人嵌入式屏幕超时熄屏", fontSize = 12.sp, color = Color(0xFF49454F))
                    }
                    Switch(
                        checked = keepScreenOn,
                        onCheckedChange = { keepScreenOn = it }
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = Color(0xFFE2E8F0))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("连续播放模式", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("完成当前视频后自动装载下一课", fontSize = 12.sp, color = Color(0xFF49454F))
                    }
                    Switch(
                        checked = autoPlayNext,
                        onCheckedChange = { autoPlayNext = it }
                    )
                }
            }
        }

        // Robot Specs Info
        Surface(
            color = Color(0xFFEADDFF),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = Color(0xFF21005D),
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Column {
                    Text(
                        text = "探奇机器人 终端内核",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF21005D)
                    )
                    Text(
                        text = "Target API: 22 (Android 5.1.1 Lollipop) · 离线混合引擎 v1.0",
                        fontSize = 12.sp,
                        color = Color(0xFF21005D).copy(alpha = 0.8f)
                    )
                }
            }
        }
    }
}
