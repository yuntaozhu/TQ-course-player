package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CourseDao {
    @Query("SELECT * FROM courses ORDER BY lastPlayedTimestamp DESC, title ASC")
    fun getAllCourses(): Flow<List<Course>>

    @Query("SELECT * FROM courses ORDER BY title ASC")
    suspend fun getAllCoursesOnce(): List<Course>

    @Query("SELECT * FROM courses WHERE lastPlayedTimestamp > 0 ORDER BY lastPlayedTimestamp DESC")
    fun getPlayHistory(): Flow<List<Course>>

    @Query("SELECT * FROM courses WHERE id = :id LIMIT 1")
    suspend fun getCourseById(id: String): Course?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCourse(course: Course)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateCourses(courses: List<Course>)

    @Query("UPDATE courses SET lastPosition = :position, totalDuration = :duration, lastPlayedTimestamp = :timestamp WHERE id = :id")
    suspend fun updateProgress(id: String, position: Long, duration: Long, timestamp: Long)

    @Query("DELETE FROM courses WHERE id NOT IN (:ids)")
    suspend fun deleteCoursesNotIn(ids: List<String>)

    @Query("DELETE FROM courses")
    suspend fun deleteAllCourses()
}
