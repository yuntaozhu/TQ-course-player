package com.example.service

import android.content.Context
import android.os.Environment
import android.util.Log
import com.example.data.Course
import com.example.data.CourseDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

class CourseScannerService(
    private val context: Context,
    private val courseDao: CourseDao
) {
    companion object {
        private const val TAG = "CourseScannerService"
    }

    suspend fun scanExternalStorageForCourses(): Boolean = withContext(Dispatchers.IO) {
        val storageVolumes = mutableListOf<File>()

        // 1. Check standard external storage directories and removable media
        val externalDirs = context.getExternalFilesDirs(null)
        for (dir in externalDirs) {
            if (dir != null) {
                var parent: File? = dir
                while (parent != null && parent.absolutePath != "/") {
                    if (parent.name.contains("storage") || parent.name.contains("mnt") || parent.name.contains("usb")) {
                        storageVolumes.add(parent)
                        break
                    }
                    parent = parent.parentFile
                }
            }
        }

        // Add common U-Disk / USB OTG mount points explicitly
        val standardMounts = listOf(
            "/storage/usb_storage2",
            "/storage/usb_storage1",
            "/storage/usb_storage",
            "/storage/udisk0",
            "/storage/udisk1",
            "/storage/usbotg",
            "/mnt/usb_storage2",
            "/mnt/usb_storage",
            "/mnt/usbotg",
            "/mnt/udisk",
            "/mnt/media_rw",
            "/storage/sdcard1",
            "/storage",
            "/mnt",
            Environment.getExternalStorageDirectory().absolutePath
        )

        for (path in standardMounts) {
            val file = File(path)
            if (file.exists() && file.isDirectory) {
                storageVolumes.add(file)
                // If it's /storage or /mnt, add all its subdirectories as volumes
                if (path == "/storage" || path == "/mnt") {
                    file.listFiles()?.forEach { sub ->
                        if (sub.isDirectory) {
                            storageVolumes.add(sub)
                        }
                    }
                }
            }
        }

        val discoveredCourses = mutableListOf<Course>()
        var foundUDisk = false

        val visitedDirs = mutableSetOf<String>()

        for (volume in storageVolumes) {
            if (volume.exists() && volume.isDirectory) {
                foundUDisk = true
                recursiveScan(volume, discoveredCourses, visitedDirs)
            }
        }

        if (discoveredCourses.isNotEmpty()) {
            courseDao.insertOrUpdateCourses(discoveredCourses)
            Log.d(TAG, "Successfully scanned ${discoveredCourses.size} courses from external storage / USB.")
        }

        return@withContext foundUDisk
    }

    private fun recursiveScan(dir: File, courses: MutableList<Course>, visited: MutableSet<String>) {
        val absolutePath = dir.absolutePath
        if (!visited.add(absolutePath)) return

        val files = dir.listFiles() ?: return
        
        // Check if current directory contains course.json or manifest.json
        val courseJson = File(dir, "course.json").takeIf { it.exists() }
            ?: File(dir, "manifest.json").takeIf { it.exists() }

        if (courseJson != null) {
            try {
                val jsonStr = courseJson.readText()
                val json = JSONObject(jsonStr)
                val title = json.optString("title", dir.name)
                val category = json.optString("category", "科学探索")
                val description = json.optString("description", "U盘导入智能课件")
                val indexHtml = File(dir, "index.html")
                val isVideo = json.optBoolean("isVideo", !indexHtml.exists())
                val contentPath = if (isVideo) {
                    json.optString("videoPath", File(dir, "main.mp4").absolutePath)
                } else {
                    indexHtml.absolutePath
                }
                val coverPath = json.optString("coverPath", "")
                val colorVariant = json.optString("colorVariant", "featured")

                courses.add(
                    Course(
                        id = dir.absolutePath,
                        title = title,
                        category = category,
                        coverPath = coverPath,
                        description = description,
                        isVideo = isVideo,
                        contentUrlOrPath = contentPath,
                        colorVariant = colorVariant
                    )
                )
                Log.d(TAG, "Found course.json in: ${dir.absolutePath} -> Title: $title")
                return
            } catch (e: Exception) {
                Log.e(TAG, "Error parsing course.json at ${dir.absolutePath}", e)
            }
        }

        // Recurse subdirectories
        for (file in files) {
            if (file.isDirectory) {
                recursiveScan(file, courses, visited)
            }
        }
    }
}
