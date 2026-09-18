package com.example.ui.navigation

import androidx.compose.runtime.Composable
import com.example.ui.CourseViewModel
import com.example.ui.components.CategoryFilterRow
import com.example.ui.components.HistoryScreen
import com.example.ui.components.SettingsScreen
import com.example.data.Course
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import com.example.ui.components.FeaturedCourseCard
import com.example.ui.components.H5InteractiveCourseCard
import com.example.ui.components.SecondaryCourseCard
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

object BentoNavigation {

    @Composable
    fun Content(
        tab: Int,
        viewModel: CourseViewModel,
        allCourses: List<Course>,
        playHistory: List<Course>,
        isUsbConnected: Boolean,
        selectedCategory: String,
        onOpenPrinterConfig: () -> Unit = {}
    ) {
        when (tab) {
            0 -> CourseHome(viewModel, allCourses, selectedCategory)
            1 -> HistoryScreen(playHistory = playHistory, onPlayCourse = { viewModel.startPlaying(it) })
            2 -> SettingsScreen(
                isUsbConnected = isUsbConnected,
                onRescanUsb = { viewModel.rescanStorage() },
                onOpenPrinterConfig = onOpenPrinterConfig
            )
        }
    }

    @Composable
    private fun CourseHome(
        viewModel: CourseViewModel,
        allCourses: List<Course>,
        selectedCategory: String
    ) {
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
}
