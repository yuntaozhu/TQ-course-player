package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.service.ThermalPrinterManager
import com.gainscha.sdk2.model.PrinterDevice

@Composable
fun PrinterConnectDialog(onDismiss: () -> Unit) {
    val connectionState by ThermalPrinterManager.connectionState.collectAsState()
    val connectedDeviceName by ThermalPrinterManager.connectedDeviceName.collectAsState()
    val discoveredPrinters by ThermalPrinterManager.discoveredPrinters.collectAsState()
    val isSearching by ThermalPrinterManager.isSearching.collectAsState()

    LaunchedEffect(Unit) {
        ThermalPrinterManager.searchPrinters()
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color.Black.copy(alpha = 0.7f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth(0.85f)
                    .fillMaxHeight(0.85f),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1D192B))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp)
                ) {
                    // Title Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Print,
                                contentDescription = null,
                                tint = Color(0xFFD0BCFF),
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "连接热敏打印机 (佳博/Gainscha SDK)",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "关闭", tint = Color.White)
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Status Pill Card
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = if (connectionState == "已连接") Color(0xFF1E2822) else Color(0xFF2B2640),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (connectionState == "已连接") Color(0xFF4CAF50) else Color(0xFF4A4458)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "当前打印机状态",
                                    color = Color(0xFFCAC4D0),
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = if (connectionState == "已连接") "已连接: ${connectedDeviceName ?: ""}" else connectionState,
                                    color = if (connectionState == "已连接") Color(0xFF81C784) else Color(0xFFFFB4AB),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            if (connectionState == "已连接") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { ThermalPrinterManager.printSelfTest() },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6750A4))
                                    ) {
                                        Text("打印自检页", color = Color.White, fontSize = 12.sp)
                                    }
                                    Button(
                                        onClick = { ThermalPrinterManager.disconnect() },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB3261E))
                                    ) {
                                        Text("断开", color = Color.White, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Scanner Action Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "扫描到的设备 (${discoveredPrinters.size})",
                            color = Color(0xFFE8DEF8),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )

                        TextButton(
                            onClick = { ThermalPrinterManager.searchPrinters() },
                            enabled = !isSearching
                        ) {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isSearching) "扫描中..." else "重新扫描")
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Printer Device List
                    if (discoveredPrinters.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSearching) {
                                CircularProgressIndicator(color = Color(0xFFD0BCFF))
                            } else {
                                Text(
                                    text = "未发现可用热敏打印机，请确保打印机电源已开启，或通过 USB 连接至设备",
                                    color = Color(0xFFCAC4D0),
                                    fontSize = 14.sp
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(discoveredPrinters.size) { index ->
                                val device = discoveredPrinters[index]
                                PrinterDeviceItem(
                                    device = device,
                                    onConnect = { ThermalPrinterManager.connect(device) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrinterDeviceItem(
    device: PrinterDevice,
    onConnect: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onConnect() },
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF2B2640)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF4A4458)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Usb,
                        contentDescription = null,
                        tint = Color(0xFFD0BCFF),
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = device.printerName ?: "热敏打印机",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "端口: ${device.printerName ?: "USB/蓝牙"}",
                        color = Color(0xFFCAC4D0),
                        fontSize = 12.sp
                    )
                }
            }

            Button(
                onClick = onConnect,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6750A4))
            ) {
                Text("连接", color = Color.White, fontSize = 12.sp)
            }
        }
    }
}
