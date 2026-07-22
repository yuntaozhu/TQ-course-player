package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import com.example.data.Course

@Composable
fun FeaturedCourseCard(
    course: Course,
    onPlay: (Course) -> Unit,
    modifier: Modifier = Modifier
) {
    val progressPercent = if (course.totalDuration > 0) {
        ((course.lastPosition.toFloat() / course.totalDuration.toFloat()) * 100).toInt().coerceIn(0, 100)
    } else 85

    Surface(
        color = Color(0xFFD0BCFF),
        shape = RoundedCornerShape(32.dp),
        modifier = modifier
            .fillMaxWidth()
            .clickable { onPlay(course) }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        ) {
            // Background Play Decorative Icon
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = null,
                tint = Color(0xFF21005D).copy(alpha = 0.12f),
                modifier = Modifier
                    .size(100.dp)
                    .align(Alignment.TopEnd)
                    .offset(x = 10.dp, y = (-10).dp)
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    // Tag
                    Surface(
                        color = Color.White.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Text(
                            text = if (course.lastPosition > 0) "继续学习" else "推荐课程",
                            color = Color(0xFF21005D),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = course.title,
                        color = Color(0xFF21005D),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Text(
                        text = if (course.lastPosition > 0) "上次播放至 ${formatTime(course.lastPosition)}" else course.description,
                        color = Color(0xFF49454F),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color.White),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "播放",
                                tint = Color(0xFF6750A4),
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Text(
                            text = "${if (course.isVideo) "视频课程" else "H5 课件"} · ${course.category}",
                            color = Color(0xFF21005D),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Text(
                        text = "$progressPercent%",
                        color = Color(0xFF21005D),
                        fontSize = 18.sp,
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
    Surface(
        color = Color(0xFFFFD8E4),
        shape = RoundedCornerShape(32.dp),
        modifier = modifier
            .fillMaxHeight()
            .clickable { onPlay(course) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Code,
                    contentDescription = null,
                    tint = Color(0xFF880E4F),
                    modifier = Modifier.size(22.dp)
                )
            }

            Column {
                Text(
                    text = course.title,
                    color = Color(0xFF31111D),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "H5 离线互动课件",
                    color = Color(0xFF633B48),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            LinearProgressIndicator(
                progress = { 0.4f },
                color = Color(0xFF880E4F),
                trackColor = Color(0xFFF9DEDC),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
            )
        }
    }
}

@Composable
fun SecondaryCourseCard(
    course: Course,
    onPlay: (Course) -> Unit,
    modifier: Modifier = Modifier
) {
    val (bgColor, textColor, tagText) = when (course.colorVariant) {
        "blue" -> Triple(Color(0xFFC2E7FF), Color(0xFF001D35), "视频")
        "purple" -> Triple(Color(0xFFE8DEF8), Color(0xFF1D192B), "交互件")
        "green" -> Triple(Color(0xFFC4EED0), Color(0xFF072100), "实验")
        else -> Triple(Color(0xFFC2E7FF), Color(0xFF001D35), if (course.isVideo) "视频" else "H5")
    }

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(28.dp),
        modifier = modifier
            .fillMaxWidth()
            .clickable { onPlay(course) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = course.title,
                color = textColor,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tagText,
                    color = textColor.copy(alpha = 0.7f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )

                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "进入",
                        tint = textColor,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
