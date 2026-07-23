package com.example.data

import android.content.Context
import android.os.Environment
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

class CourseRepository(
    private val context: Context,
    private val courseDao: CourseDao
) {
    val allCourses: Flow<List<Course>> = courseDao.getAllCourses()
    val playHistory: Flow<List<Course>> = courseDao.getPlayHistory()

    suspend fun getCourseById(id: String): Course? = courseDao.getCourseById(id)

    suspend fun updateCourseProgress(id: String, position: Long, duration: Long) {
        val timestamp = System.currentTimeMillis()
        courseDao.updateProgress(id, position, duration, timestamp)
    }

    suspend fun scanStorageForCourses(): Boolean = withContext(Dispatchers.IO) {
        val internalPlaneDir = File(context.filesDir, "plane_course")
        if (!internalPlaneDir.exists()) {
            internalPlaneDir.mkdirs()
        }

        val planeCourseDir = File("/app/app/src/plane_course").takeIf { it.exists() }
            ?: File("/app/src/plane_course").takeIf { it.exists() }
            ?: internalPlaneDir

        val possibleUDiskPaths = listOfNotNull(
            internalPlaneDir.absolutePath,
            planeCourseDir.absolutePath,
            "/storage/udisk0",
            "/storage/udisk0/xiaofei_courses",
            "/mnt/usb_storage",
            "/storage/usbotg",
            "/storage",
            Environment.getExternalStorageDirectory().absolutePath + "/xiaofei_courses",
            Environment.getExternalStorageDirectory().absolutePath + "/udisk0"
        )

        val scannedCourses = mutableListOf<Course>()
        var foundUDisk = false

        for (pathStr in possibleUDiskPaths) {
            try {
                val dir = File(pathStr)
                if (dir.exists() && dir.isDirectory) {
                    val files = dir.listFiles()
                    if (files != null && files.isNotEmpty()) {
                        foundUDisk = true
                        scanDirectoryForCourses(dir, scannedCourses)
                    }
                }
            } catch (e: Exception) {
                Log.e("CourseRepo", "Error accessing path $pathStr", e)
            }
        }

        // If physical courses scanned from U-Disk
        if (scannedCourses.isNotEmpty()) {
            courseDao.insertOrUpdateCourses(scannedCourses)
        } else {
            // Seed built-in robot courses if no USB courses present, ensuring instant playback availability
            seedSampleCoursesIfEmpty()
        }

        return@withContext foundUDisk
    }

    private fun scanDirectoryForCourses(dir: File, resultList: MutableList<Course>) {
        // First check if dir itself contains course.json or manifest.json
        val rootManifest = File(dir, "course.json").takeIf { it.exists() }
            ?: File(dir, "manifest.json").takeIf { it.exists() }

        if (rootManifest != null) {
            try {
                val jsonStr = rootManifest.readText()
                val json = JSONObject(jsonStr)
                val title = json.optString("title", dir.name)
                val category = json.optString("category", "科学探索")
                val description = json.optString("description", "探奇机器人互动课件")
                val isVideo = json.optBoolean("isVideo", false)
                val contentPath = rootManifest.absolutePath
                val coverPath = File(dir, "纸飞机图.png").takeIf { it.exists() }?.absolutePath
                    ?: json.optString("coverPath", "https://images.unsplash.com/photo-1517976487492-5750f3195933?w=800")
                val variant = json.optString("colorVariant", "featured")

                resultList.add(
                    Course(
                        id = dir.absolutePath,
                        title = title,
                        category = category,
                        coverPath = coverPath,
                        description = description,
                        isVideo = isVideo,
                        contentUrlOrPath = contentPath,
                        colorVariant = variant
                    )
                )
            } catch (e: Exception) {
                Log.e("CourseRepo", "Error parsing root manifest in ${dir.absolutePath}", e)
            }
        }

        val files = dir.listFiles() ?: return
        for (file in files) {
            if (file.isDirectory) {
                // Check if directory has manifest.json or course.json
                val manifestFile = File(file, "manifest.json").takeIf { it.exists() }
                    ?: File(file, "course.json").takeIf { it.exists() }
                
                val indexHtml = File(file, "index.html")

                if (manifestFile != null) {
                    try {
                        val jsonStr = manifestFile.readText()
                        val json = JSONObject(jsonStr)
                        val title = json.optString("title", file.name)
                        val category = json.optString("category", "科学探索")
                        val description = json.optString("description", "探奇机器人互动课件")
                        val isVideo = json.optBoolean("isVideo", !indexHtml.exists())
                        val contentPath = if (isVideo) {
                            json.optString("videoPath", File(file, "main.mp4").absolutePath)
                        } else {
                            manifestFile.absolutePath
                        }
                        val coverPath = File(file, "纸飞机图.png").takeIf { it.exists() }?.absolutePath
                            ?: json.optString("coverPath", "")
                        val variant = json.optString("colorVariant", if (isVideo) "featured" else "h5")

                        resultList.add(
                            Course(
                                id = file.absolutePath,
                                title = title,
                                category = category,
                                coverPath = coverPath,
                                description = description,
                                isVideo = isVideo,
                                contentUrlOrPath = contentPath,
                                colorVariant = variant
                            )
                        )
                    } catch (e: Exception) {
                        Log.e("CourseRepo", "Error parsing course manifest", e)
                    }
                } else if (indexHtml.exists()) {
                    // Offline H5 course directory
                    resultList.add(
                        Course(
                            id = file.absolutePath,
                            title = file.name,
                            category = "趣味编程",
                            coverPath = "",
                            description = "H5 离线互动课件",
                            isVideo = false,
                            contentUrlOrPath = indexHtml.absolutePath,
                            colorVariant = "h5"
                        )
                    )
                } else {
                    // Check for video files in folder
                    val videoFile = file.listFiles()?.firstOrNull { it.name.endsWith(".mp4") || it.name.endsWith(".webm") }
                    if (videoFile != null) {
                        resultList.add(
                            Course(
                                id = videoFile.absolutePath,
                                title = file.name,
                                category = "科学探索",
                                coverPath = "",
                                description = "高清机器人视频课程",
                                isVideo = true,
                                contentUrlOrPath = videoFile.absolutePath,
                                colorVariant = "featured"
                            )
                        )
                    }
                }
            }
        }
    }

    private suspend fun seedSampleCoursesIfEmpty() {
        val internalPlaneDir = File(context.filesDir, "plane_course")
        val planeDir = File("/app/app/src/plane_course").takeIf { it.exists() && it.listFiles()?.isNotEmpty() == true }
            ?: File("/app/src/plane_course").takeIf { it.exists() && it.listFiles()?.isNotEmpty() == true }
            ?: internalPlaneDir

        val planeCourseId = if (planeDir.exists()) planeDir.absolutePath else "sample_airplane"
        val planeContentPath = if (planeDir.exists() && File(planeDir, "course.json").exists()) {
            File(planeDir, "course.json").absolutePath
        } else "airplane_course_json"

        val planeCoverPath = if (planeDir.exists() && File(planeDir, "纸飞机图.png").exists()) {
            File(planeDir, "纸飞机图.png").absolutePath
        } else "https://images.unsplash.com/photo-1517976487492-5750f3195933?w=800"

        val sampleCourses = listOf(
            Course(
                id = planeCourseId,
                title = "飞机发射器 (官方互动课件)",
                category = "科学探索",
                coverPath = planeCoverPath,
                description = "探奇机器人官方纸飞机发射器搭建与飞行比赛互动课件，包含12个精彩环节与互动问答。",
                lastPosition = 0L,
                totalDuration = 12 * 60 * 1000L,
                isVideo = false,
                contentUrlOrPath = planeContentPath,
                lastPlayedTimestamp = System.currentTimeMillis(),
                colorVariant = "featured"
            ),
            Course(
                id = "sample_1",
                title = "机器人基础原理",
                category = "科学探索",
                coverPath = "https://images.unsplash.com/photo-1485827404703-89b55fcc595e?w=800",
                description = "了解机器人的关节电机、传感器与主控芯片工作机制。",
                lastPosition = 12 * 60 * 1000L + 45 * 1000L, // 12:45
                totalDuration = 24 * 60 * 1000L, // 24 min
                isVideo = true,
                contentUrlOrPath = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
                lastPlayedTimestamp = System.currentTimeMillis() - 3600000L,
                colorVariant = "blue"
            ),
            Course(
                id = "sample_2",
                title = "星际探险：坐标学习",
                category = "逻辑数学",
                coverPath = "https://images.unsplash.com/photo-1618005182384-a83a8bd57fbe?w=800",
                description = "在二维网格坐标系中指挥探奇机器人收集星际能源晶体！",
                lastPosition = 0L,
                totalDuration = 0L,
                isVideo = false,
                contentUrlOrPath = "https://html5test.com", // Fallback web game / interactive canvas
                lastPlayedTimestamp = System.currentTimeMillis() - 7200000L,
                colorVariant = "h5"
            ),
            Course(
                id = "sample_3",
                title = "电路的秘密",
                category = "科学探索",
                coverPath = "https://images.unsplash.com/photo-1518770660439-4636190af475?w=800",
                description = "认识串联电路与并联电路，学习用导线连接开关和发光二极管。",
                lastPosition = 3 * 60 * 1000L,
                totalDuration = 15 * 60 * 1000L,
                isVideo = true,
                contentUrlOrPath = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4",
                lastPlayedTimestamp = System.currentTimeMillis() - 14400000L,
                colorVariant = "blue"
            ),
            Course(
                id = "sample_4",
                title = "编程逻辑训练",
                category = "趣味编程",
                coverPath = "https://images.unsplash.com/photo-1555066931-4365d14bab8c?w=800",
                description = "掌握顺序、循环与条件分支结构，为探奇机器人编写动作指令。",
                lastPosition = 0L,
                totalDuration = 0L,
                isVideo = false,
                contentUrlOrPath = "https://scratch.mit.edu",
                lastPlayedTimestamp = 0L,
                colorVariant = "purple"
            ),
            Course(
                id = "sample_5",
                title = "智能传感器大作战",
                category = "科学探索",
                coverPath = "https://images.unsplash.com/photo-1531746790731-6c087fecd65a?w=800",
                description = "探索超声波避障、红外巡线与陀螺仪姿态传感器的魔法。",
                lastPosition = 0L,
                totalDuration = 18 * 60 * 1000L,
                isVideo = true,
                contentUrlOrPath = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4",
                lastPlayedTimestamp = 0L,
                colorVariant = "green"
            ),
            Course(
                id = "sample_6",
                title = "英语趣味单词卡",
                category = "语言启蒙",
                coverPath = "https://images.unsplash.com/photo-1503676260728-1c00da094a0b?w=800",
                description = "跟探奇机器人一起学习 50 个常用机器人与科学单词！",
                lastPosition = 0L,
                totalDuration = 0L,
                isVideo = false,
                contentUrlOrPath = "https://bing.com",
                lastPlayedTimestamp = 0L,
                colorVariant = "h5"
            )
        )

        for (c in sampleCourses) {
            courseDao.insertCourse(c)
        }
    }
}
