package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.bumptech.glide.Glide
import com.example.data.Course
import java.io.File

@Composable
fun FeaturedCourseCard(
    course: Course,
    onPlay: (Course) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = Color(0xFF1E1B2E),
        shape = RoundedCornerShape(28.dp),
        modifier = modifier
            .fillMaxWidth()
            .clickable { onPlay(course) }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
        ) {
            CourseCoverThumb(
                course = course,
                modifier = Modifier
                    .fillMaxHeight()
                    .width(168.dp)
                    .clip(RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp))
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Surface(
                        color = Color(0xFF6750A4),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Text(
                            text = course.category.ifBlank { "互动课件" },
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = course.title,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = course.description,
                        color = Color(0xFFCAC4D0),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFD0BCFF)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = "开始上课",
                            tint = Color(0xFF21005D),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "开始上课",
                        color = Color(0xFFD0BCFF),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
fun H5InteractiveCourseCard(
    course: Course,
    onPlay: (Course) -> Unit,
    modifier: Modifier = Modifier
) {
    SecondaryCourseCard(course, onPlay, modifier)
}

@Composable
fun SecondaryCourseCard(
    course: Course,
    onPlay: (Course) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = Color(0xFFF7F2FA),
        shape = RoundedCornerShape(24.dp),
        modifier = modifier
            .fillMaxWidth()
            .clickable { onPlay(course) }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            CourseCoverThumb(
                course = course,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = course.title,
                        color = Color(0xFF1D192B),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = course.category,
                        color = Color(0xFF6750A4),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFE8DEF8)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "进入",
                        tint = Color(0xFF21005D),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CourseCoverThumb(course: Course, modifier: Modifier = Modifier) {
    val path = course.coverPath
    Box(
        modifier = modifier.background(Color(0xFF2B2640)),
        contentAlignment = Alignment.Center
    ) {
        if (path.isNotBlank() && (path.startsWith("http") || File(path).exists())) {
            AndroidView(
                factory = { ctx ->
                    android.widget.ImageView(ctx).apply {
                        scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                    }
                },
                update = { iv ->
                    Glide.with(iv.context)
                        .load(path)
                        .centerCrop()
                        .into(iv)
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = "📚",
                fontSize = 36.sp
            )
        }
    }
}
