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
     * 扫描内部存储 course/（含 D7 多种挂载路径与浅层发现），
     * 找出含 course.json 的课时并写入数据库。
     * 扫到真课时会清掉内置演示课；扫到 0 节时清空库并提示，不再保留长颈鹿兜底。
     */
    suspend fun scanStorageForCourses(): CourseScanResult = withContext(Dispatchers.IO) {
        val scanned = linkedMapOf<String, Course>()
        val visited = mutableSetOf<String>()
        val rootsChecked = CourseStoragePaths.candidateCoursePathStrings().toMutableList()
        val rootsUsed = mutableListOf<String>()

        val roots = CourseStoragePaths.resolveCourseRoots()
        for (root in roots) {
            val path = root.absolutePath
            if (path !in rootsChecked) rootsChecked += path
            try {
                Log.i(TAG, "Scanning course root: $path")
                val before = scanned.size
                recursiveScan(root, scanned, visited, depth = 0)
                val added = scanned.size - before
                Log.i(TAG, "  root $path -> +$added courses (total=${scanned.size})")
                if (added > 0) rootsUsed += path
            } catch (e: Exception) {
                Log.e(TAG, "Scan failed for $path", e)
            }
        }

        if (scanned.isNotEmpty()) {
            val existing = courseDao.getAllCoursesOnce().associateBy { it.id }
            val merged = scanned.values.map { fresh ->
                val old = existing[fresh.id] ?: return@map fresh
                fresh.copy(
                    lastPosition = old.lastPosition,
                    totalDuration = old.totalDuration,
                    lastPlayedTimestamp = old.lastPlayedTimestamp
                )
            }
            courseDao.insertOrUpdateCourses(merged)
            courseDao.deleteCoursesNotIn(scanned.keys.toList())
            Log.i(TAG, "Indexed ${scanned.size} courses from internal course/")
        } else {
            // 明确清空，避免库里残留 plane_course 演示课挡住真实课件
            courseDao.deleteAllCourses()
            Log.w(
                TAG,
                "No courses found. Cleared DB. Checked roots: $rootsChecked ; resolved=${roots.map { it.absolutePath }}"
            )
        }

        CourseScanResult(
            courseCount = scanned.size,
            rootsChecked = rootsChecked.distinct(),
            rootsUsed = rootsUsed.distinct(),
            sampleTitles = scanned.values.map { it.title }.take(5)
        )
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
            // 跳过 App 私有目录里的内置演示，避免和真课混在一起
            if (abs.contains("${File.separator}files${File.separator}plane_course")) {
                Log.i(TAG, "Skip builtin plane_course: $abs")
                return
            }
            parseCourseDir(dir, courseJson)?.let { out[it.id] = it }
            return
        }

        val children = dir.listFiles() ?: return
        for (child in children) {
            if (!child.isDirectory) continue
            val name = child.name
            if (name.startsWith(".") || name.equals("System Volume Information", true)) continue
            if (name.equals("resource", true) || name.equals("voice", true)) continue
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

    companion object {
        private const val TAG = "CourseRepo"
    }
}
