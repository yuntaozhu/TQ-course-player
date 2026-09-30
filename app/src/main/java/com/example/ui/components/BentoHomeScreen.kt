package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import com.example.data.Course
import com.example.ui.CourseViewModel
import com.example.ui.navigation.BentoNavigation
import com.example.ui.playback.CoursePlayerRegistry
import com.example.utils.LogManager
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun BentoHomeScreen(viewModel: CourseViewModel) {
    val context = LocalContext.current
    val logManager = remember(context) { LogManager(context) }
    val coroutineScope = rememberCoroutineScope()
    val allCourses by viewModel.allCourses.collectAsState()
    val playHistory by viewModel.playHistory.collectAsState()
    val isUsbConnected by viewModel.isUDiskConnected.collectAsState()
    val selectedCategory by viewModel.selectedCategory.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val activePlayingCourse by viewModel.activePlayingCourse.collectAsState()
    val currentNavTab by viewModel.currentNavTab.collectAsState()

    var showManualDialog by remember { mutableStateOf(false) }

    var showPrinterConfig by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(isUsbConnected) {
        if (isUsbConnected) {
            snackbarHostState.showSnackbar("已从内部存储加载课件")
        }
    }

    if (showManualDialog) {
        RobotManualDialog(onDismiss = { showManualDialog = false })
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (activePlayingCourse == null) {
            Scaffold(
                topBar = {
                    BentoHeaderBar(
                        viewModel = viewModel,
                        isUsbConnected = isUsbConnected,
                        onRescanUsb = {
                            coroutineScope.launch {
                                Toast.makeText(context, "正在重新扫描课件…", Toast.LENGTH_SHORT).show()
                                val result = viewModel.rescanStorageAwait()
                                Toast.makeText(context, result.toastMessage(), Toast.LENGTH_LONG).show()
                            }
                        },
                        searchQuery = searchQuery,
                        onSearchQueryChange = { query -> viewModel.setSearchQuery(query) },
                        onOpenManual = { showManualDialog = true },
                        onOpenDrawingStudio = { 
                            val intent = android.content.Intent(context, TanqiDrawingStudioActivity::class.java)
                            context.startActivity(intent)
                        },
                        onExportLogs = {
                            coroutineScope.launch {
                                Toast.makeText(context, "正在获取日志与系统诊断中...", Toast.LENGTH_SHORT).show()
                                val logs = withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    logManager.exportLogcatToUsb()
                                }
                                if (logs.isNotEmpty()) {
                                    Toast.makeText(context, "日志导出成功！共保存 ${logs.size} 处路径", Toast.LENGTH_LONG).show()
                                } else {
                                    Toast.makeText(context, "日志导出失败，请检查写入权限或重试", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        onExit = {
                            Toast.makeText(context, "正在完全释放资源并退出...", Toast.LENGTH_SHORT).show()
                            // Reset robot head to center before closing
                            com.example.robot.RobotHardWareHelper.controlHead(0, 0)
                            
                            val activity = context as? android.app.Activity
                            coroutineScope.launch {
                                kotlinx.coroutines.delay(200) // 200ms safe delay for serial command to reach motor registers
                                activity?.finishAffinity()
                                System.exit(0)
                            }
                        }
                    )
                },
                bottomBar = {
                    BentoBottomNav(
                        selectedTab = currentNavTab,
                        onTabSelected = { viewModel.setNavTab(it) }
                    )
                },
                snackbarHost = { SnackbarHost(snackbarHostState) },
                containerColor = Color(0xFFFEF7FF)
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    BentoNavigation.Content(
                        tab = currentNavTab,
                        viewModel = viewModel,
                        allCourses = allCourses,
                        playHistory = playHistory,
                        isUsbConnected = isUsbConnected,
                        selectedCategory = selectedCategory,
                        onOpenPrinterConfig = { showPrinterConfig = true }
                    )
                }
            }
        }

        // True Fullscreen Video or H5/Slides Player Overlay (covers top header and bottom navigation bar completely)
        activePlayingCourse?.let { course ->
            AnimatedVisibility(
                visible = true,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF0F0D17))
                ) {
                    CoursePlayerRegistry.RenderPlayer(
                        course = course,
                        viewModel = viewModel,
                        onClose = { viewModel.closePlayer() }
                    )
                }
            }
        }



        if (showPrinterConfig) {
            PrinterConnectDialog(onDismiss = { showPrinterConfig = false })
        }
    }
}
