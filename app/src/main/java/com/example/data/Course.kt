package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "courses")
data class Course(
    @PrimaryKey val id: String,
    val title: String,
    val category: String,
    val coverPath: String,
    val description: String,
    val lastPosition: Long = 0L,
    val totalDuration: Long = 0L,
    val isVideo: Boolean,
    val contentUrlOrPath: String,
    val lastPlayedTimestamp: Long = 0L,
    val colorVariant: String = "blue" // "featured", "h5", "blue", "purple", "green"
) {
    val type: CourseType
        get() = when {
            contentUrlOrPath == "airplane_course_json" || 
            contentUrlOrPath.endsWith("course.json") || 
            java.io.File(contentUrlOrPath).exists() && !isVideo -> CourseType.SLIDES
            isVideo -> CourseType.VIDEO
            else -> CourseType.H5
        }
}

enum class CourseType {
    SLIDES, VIDEO, H5
}
