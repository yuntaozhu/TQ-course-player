package com.example.ui.playback

import androidx.compose.runtime.Composable
import com.example.data.Course
import com.example.data.CourseType
import com.example.ui.CourseViewModel
import com.example.ui.components.CourseSlidesPlayer
import com.example.ui.components.H5PlayerOverlay
import com.example.ui.components.VideoPlayerOverlay

object CoursePlayerRegistry {
    
    @Composable
    fun RenderPlayer(
        course: Course,
        viewModel: CourseViewModel,
        onClose: () -> Unit
    ) {
        when (course.type) {
            CourseType.SLIDES -> {
                CourseSlidesPlayer(
                    course = course,
                    viewModel = viewModel,
                    onClose = onClose
                )
            }
            CourseType.VIDEO -> {
                VideoPlayerOverlay(
                    course = course,
                    viewModel = viewModel,
                    onClose = onClose,
                    onSaveProgress = { pos, dur ->
                        viewModel.saveProgress(pos, dur)
                    }
                )
            }
            CourseType.H5 -> {
                H5PlayerOverlay(
                    course = course,
                    viewModel = viewModel,
                    onClose = onClose
                )
            }
        }
    }
}
