package com.example.data

import android.content.Context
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

    /**
     * 扫描内部存储 course/（1册、3册、5册、7册），找出含 course.json 的课时。
     */
    suspend fun scanStorageForCourses(): Boolean = withContext(Dispatchers.IO) {
        val scanned = linkedMapOf<String, Course>()
        val visited = mutableSetOf<String>()
        var foundCourseRoot = false

        val roots = CourseStoragePaths.internalCourseDirs()
            .filter { it.isDirectory }
            .distinctBy { it.absolutePath }

        if (roots.isNotEmpty()) foundCourseRoot = true

        for (root in roots) {
            try {
                Log.i(TAG, "Scanning course root: ${root.absolutePath}")
                recursiveScan(root, scanned, visited, depth = 0)
            } catch (e: Exception) {
                Log.e(TAG, "Scan failed for ${root.absolutePath}", e)
            }
        }

        if (scanned.isNotEmpty()) {
            courseDao.insertOrUpdateCourses(scanned.values.toList())
            courseDao.deleteCoursesNotIn(scanned.keys.toList())
            Log.i(TAG, "Indexed ${scanned.size} courses from internal course/")
        } else {
            seedBuiltinIfEmpty()
        }

        foundCourseRoot || scanned.isNotEmpty()
    }

    private fun recursiveScan(
        dir: File,
        out: MutableMap<String, Course>,
        visited: MutableSet<String>,
        depth: Int
    ) {
        if (depth > 8) return
        val abs = try {
            dir.canonicalPath
        } catch (_: Exception) {
            dir.absolutePath
        }
        if (!visited.add(abs)) return

        val courseJson = File(dir, "course.json").takeIf { it.isFile }
            ?: File(dir, "manifest.json").takeIf { it.isFile }

        if (courseJson != null) {
            parseCourseDir(dir, courseJson)?.let { out[it.id] = it }
            // 课时目录内不再下钻
            return
        }

        val children = dir.listFiles() ?: return
        for (child in children) {
            if (!child.isDirectory) continue
            val name = child.name
            if (name.startsWith(".") || name.equals("System Volume Information", true)) continue
            recursiveScan(child, out, visited, depth + 1)
        }
    }

    private fun parseCourseDir(dir: File, manifest: File): Course? {
        return try {
            val json = JSONObject(manifest.readText())
            val title = json.optString("title", dir.name)
            val category = json.optString("category", inferCategory(dir))
            val description = json.optString("description", "探奇机器人互动课件")
            val coverRel = json.optString("coverPath", "")
            val coverPath = resolveCover(dir, coverRel)
            val variant = json.optString("colorVariant", "featured")

            Course(
                id = dir.absolutePath,
                title = title,
                category = category,
                coverPath = coverPath,
                description = description,
                isVideo = false,
                contentUrlOrPath = manifest.absolutePath,
                colorVariant = variant
            )
        } catch (e: Exception) {
            Log.e(TAG, "Parse course.json failed: ${manifest.absolutePath}", e)
            null
        }
    }

    private fun inferCategory(dir: File): String {
        // .../1册/第1册第13课电话 或 .../第1册/...
        var p: File? = dir
        repeat(3) {
            val n = p?.name ?: return@repeat
            val m = Regex("第?(\\d+)册").find(n)
            if (m != null) return "第${m.groupValues[1]}册"
            p = p?.parentFile
        }
        return "科学探索"
    }

    private fun resolveCover(dir: File, coverRel: String): String {
        if (coverRel.isNotBlank()) {
            val f = File(dir, coverRel)
            if (f.isFile) return f.absolutePath
            // coverRel may already be absolute
            if (File(coverRel).isFile) return coverRel
        }
        val candidates = listOf(
            "resource/作品图.png",
            "resource/导入.png",
            "resource/零件.png",
            "作品图.png",
            "纸飞机图.png"
        )
        for (rel in candidates) {
            val f = File(dir, rel)
            if (f.isFile) return f.absolutePath
        }
        return ""
    }

    private suspend fun seedBuiltinIfEmpty() {
        val existing = courseDao.getAllCoursesOnce()
        if (existing.isNotEmpty()) return

        // 尝试从 assets 复制演示课
        ensureBuiltinPlaneCourse()

        val planeDir = File(context.filesDir, "plane_course")
        val jsonFile = File(planeDir, "course.json")
        if (jsonFile.exists()) {
            parseCourseDir(planeDir, jsonFile)?.let {
                courseDao.insertCourse(it)
                return
            }
        }

        courseDao.insertCourse(
            Course(
                id = "sample_airplane",
                title = "飞机发射器 (内置演示)",
                category = "第1册",
                coverPath = "",
                description = "探奇机器人内置演示课件",
                isVideo = false,
                contentUrlOrPath = "airplane_course_json",
                colorVariant = "featured"
            )
        )
    }

    private fun ensureBuiltinPlaneCourse() {
        val dest = File(context.filesDir, "plane_course")
        if (File(dest, "course.json").exists()) return
        try {
            dest.mkdirs()
            context.assets.open("plane_course/course.json").use { input ->
                File(dest, "course.json").outputStream().use { output -> input.copyTo(output) }
            }
            // 可选：拷贝 assets 下其它资源
            val assetFiles = context.assets.list("plane_course") ?: return
            for (name in assetFiles) {
                if (name == "course.json") continue
                try {
                    context.assets.open("plane_course/$name").use { input ->
                        File(dest, name).outputStream().use { output -> input.copyTo(output) }
                    }
                } catch (_: Exception) {
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Copy builtin plane_course failed", e)
        }
    }

    companion object {
        private const val TAG = "CourseRepo"
    }
}
