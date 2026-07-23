package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.Course
import com.example.ui.CourseViewModel

@Composable
fun BentoHomeScreen(viewModel: CourseViewModel) {
    val allCourses by viewModel.allCourses.collectAsState()
    val playHistory by viewModel.playHistory.collectAsState()
    val isUsbConnected by viewModel.isUDiskConnected.collectAsState()
    val selectedCategory by viewModel.selectedCategory.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val activePlayingCourse by viewModel.activePlayingCourse.collectAsState()
    val currentNavTab by viewModel.currentNavTab.collectAsState()

    var showManualDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(isUsbConnected) {
        if (isUsbConnected) {
            snackbarHostState.showSnackbar("检测到U盘已连接，课程资源已自动更新")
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
                        isUsbConnected = isUsbConnected,
                        onRescanUsb = { viewModel.rescanStorage() },
                        searchQuery = searchQuery,
                        onSearchQueryChange = { viewModel.setSearchQuery(it) },
                        onOpenManual = { showManualDialog = true }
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
                    when (currentNavTab) {
                        0 -> { // Bento Course Grid Home
                            Column(modifier = Modifier.fillMaxSize()) {
                                CategoryFilterRow(
                                    selectedCategory = selectedCategory,
                                    onCategorySelected = { viewModel.selectCategory(it) }
                                )

                                if (allCourses.isEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(32.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "没有找到匹配的探奇课件",
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF49454F)
                                        )
                                    }
                                } else {
                                    // Bento Grid Layout
                                    val featuredCourse = allCourses.firstOrNull { it.colorVariant == "featured" } ?: allCourses.first()
                                    val remainingCourses = allCourses.filter { it.id != featuredCourse.id }
                                    val h5Course = remainingCourses.firstOrNull { !it.isVideo } ?: remainingCourses.firstOrNull()
                                    val secondaryList = remainingCourses.filter { it.id != h5Course?.id }

                                    LazyVerticalGrid(
                                        columns = GridCells.Fixed(2),
                                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        // Row 1: Featured Big Card (Spans full width)
                                        item(span = { GridItemSpan(2) }) {
                                            FeaturedCourseCard(
                                                course = featuredCourse,
                                                onPlay = { viewModel.startPlaying(it) }
                                            )
                                        }

                                        // Row 2 Left: Interactive H5 Card (Height aligned)
                                        h5Course?.let { h5 ->
                                            item(span = { GridItemSpan(1) }) {
                                                H5InteractiveCourseCard(
                                                    course = h5,
                                                    onPlay = { viewModel.startPlaying(it) },
                                                    modifier = Modifier.height(180.dp)
                                                )
                                            }
                                        }

                                        // Secondary Cards
                                        items(secondaryList) { course ->
                                            SecondaryCourseCard(
                                                course = course,
                                                onPlay = { viewModel.startPlaying(it) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        1 -> { // Play History Screen
                            HistoryScreen(
                                playHistory = playHistory,
                                onPlayCourse = { viewModel.startPlaying(it) }
                            )
                        }

                        2 -> { // Settings Screen
                            SettingsScreen(
                                isUsbConnected = isUsbConnected,
                                onRescanUsb = { viewModel.rescanStorage() }
                            )
                        }
                    }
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
                    if (course.contentUrlOrPath == "airplane_course_json" || course.contentUrlOrPath.endsWith("course.json") || java.io.File(course.contentUrlOrPath).exists()) {
                        CourseSlidesPlayer(
                            course = course,
                            onClose = { viewModel.closePlayer() }
                        )
                    } else if (course.isVideo) {
                        VideoPlayerOverlay(
                            course = course,
                            onClose = { viewModel.closePlayer() },
                            onSaveProgress = { pos, dur ->
                                viewModel.saveProgress(pos, dur)
                            }
                        )
                    } else {
                        H5PlayerOverlay(
                            course = course,
                            onClose = { viewModel.closePlayer() }
                        )
                    }
                }
            }
        }
    }
}
