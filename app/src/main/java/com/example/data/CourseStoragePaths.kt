package com.example.data

import android.os.Environment
import android.util.Log
import java.io.File

/**
 * 课件放在内部存储的 course 目录（文件管理器「内部存储设备/course」）。
 * 下面有 1册、3册、5册、7册。
 *
 * D7 等设备上「内部存储」挂载点不统一，除常见路径外还会浅层发现名为 course/课件 的目录。
 */
object CourseStoragePaths {
    private const val TAG = "CourseStoragePaths"
    const val COURSE_DIR_NAME = "course"

    private val SKIP_DIR_NAMES = setOf(
        ".", "..", "Android", "android", "data", "obb", "asec", "knox",
        "self", "emulated", "legacy", "media_rw", "secure", "tmp", "cache",
        "System Volume Information", "LOST.DIR", "lost+found"
    )

    /** 固定候选（不要求事先存在） */
    fun candidateCoursePathStrings(): List<String> {
        val list = linkedSetOf<String>()
        try {
            Environment.getExternalStorageDirectory()?.let {
                list += File(it, COURSE_DIR_NAME).absolutePath
            }
        } catch (_: Exception) {
        }
        list += "/sdcard/course"
        list += "/storage/emulated/0/course"
        list += "/storage/sdcard0/course"
        list += "/mnt/sdcard/course"
        list += "/mnt/internal_sd/course"
        list += "/mnt/internal_sd/0/course"
        list += "/mnt/shell/emulated/0/course"
        return list.toList()
    }

    /**
     * 返回实际可用于扫描的 course 根目录（存在且像课件根）。
     * 含固定候选 + 在 /storage、/mnt、/sdcard 下浅层发现。
     */
    fun resolveCourseRoots(): List<File> {
        val found = linkedMapOf<String, File>()

        fun consider(dir: File?, reason: String) {
            if (dir == null) return
            val exists = dir.exists()
            val isDir = dir.isDirectory
            Log.i(TAG, "Candidate [$reason] path=${dir.absolutePath} exists=$exists isDir=$isDir")
            if (!isDir) return
            if (!looksLikeCourseRoot(dir)) {
                Log.i(TAG, "  skip (not a course root layout): ${dir.absolutePath}")
                return
            }
            val key = try {
                dir.canonicalPath
            } catch (_: Exception) {
                dir.absolutePath
            }
            if (found.put(key, dir) == null) {
                Log.i(TAG, "  accepted course root: $key")
            }
        }

        for (path in candidateCoursePathStrings()) {
            consider(File(path), "fixed")
        }

        val discovered = linkedSetOf<File>()
        for (base in listOf("/storage", "/mnt", "/sdcard")) {
            findNamedCourseDirs(File(base), depth = 0, maxDepth = 3, out = discovered)
        }
        for (dir in discovered) {
            consider(dir, "discovered")
        }

        return found.values.toList()
    }

    /** 目录名是否像课件根，或内容含册/course.json */
    fun looksLikeCourseRoot(dir: File): Boolean {
        if (!dir.isDirectory) return false
        if (File(dir, "course.json").isFile || File(dir, "manifest.json").isFile) return true
        val children = dir.listFiles() ?: return false
        if (children.any { it.isFile && (it.name.equals("course.json", true) || it.name.equals("manifest.json", true)) }) {
            return true
        }
        // course/1册/... 或 course/第1册...
        if (children.any { child ->
                child.isDirectory && (
                    child.name.contains("册") ||
                        File(child, "course.json").isFile ||
                        child.listFiles()?.any { g ->
                            g.isDirectory && File(g, "course.json").isFile
                        } == true
                    )
            }
        ) {
            return true
        }
        // 名为 course/课件 且有子目录，允许进入再递归找 course.json
        val nameOk = dir.name.equals(COURSE_DIR_NAME, true) || dir.name == "课件"
        return nameOk && children.any { it.isDirectory }
    }

    private fun findNamedCourseDirs(base: File, depth: Int, maxDepth: Int, out: MutableSet<File>) {
        if (depth > maxDepth) return
        if (!base.isDirectory) return
        val children = try {
            base.listFiles()
        } catch (_: Exception) {
            null
        } ?: return

        for (child in children) {
            if (!child.isDirectory) continue
            val name = child.name
            if (name.startsWith(".") || SKIP_DIR_NAMES.contains(name)) continue
            if (name.equals(COURSE_DIR_NAME, ignoreCase = true) || name == "课件") {
                out += child
            }
            if (depth < maxDepth) {
                findNamedCourseDirs(child, depth + 1, maxDepth, out)
            }
        }
    }

    /** 兼容旧调用 */
    fun internalCourseDirs(): List<File> = resolveCourseRoots()
}
