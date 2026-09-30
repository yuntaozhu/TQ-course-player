package com.example.ui.navigation

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.Course
import com.example.ui.CourseViewModel
import com.example.ui.components.CategoryFilterRow
import com.example.ui.components.FeaturedCourseCard
import com.example.ui.components.HistoryScreen
import com.example.ui.components.SecondaryCourseCard
import com.example.ui.components.SettingsScreen
import kotlinx.coroutines.launch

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
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        when (tab) {
            0 -> CourseHome(viewModel, allCourses, selectedCategory)
            1 -> HistoryScreen(playHistory = playHistory, onPlayCourse = { viewModel.startPlaying(it) })
            2 -> SettingsScreen(
                isUsbConnected = isUsbConnected,
                onRescanUsb = {
                    scope.launch {
                        val result = viewModel.rescanStorageAwait()
                        Toast.makeText(context, result.toastMessage(), Toast.LENGTH_LONG).show()
                    }
                },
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
                        text = "未找到课件\n请放到内部存储 course（1册、3册、5册、7册）\n然后点击顶部「重新扫描」",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF49454F),
                        lineHeight = 22.sp
                    )
                }
            } else {
                val featured = allCourses.first()
                val rest = allCourses.drop(1)

                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(span = { GridItemSpan(2) }) {
                        FeaturedCourseCard(
                            course = featured,
                            onPlay = { viewModel.startPlaying(it) }
                        )
                    }
                    items(rest, key = { it.id }) { course ->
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
