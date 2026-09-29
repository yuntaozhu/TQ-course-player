package com.example.data

import android.os.Environment
import java.io.File

/**
 * 课件放在内部存储的 course 目录（文件管理器「内部存储设备/course」）。
 * 下面有 1册、3册、5册、7册。
 */
object CourseStoragePaths {
    const val COURSE_DIR_NAME = "course"

    fun internalCourseDirs(): List<File> {
        val roots = linkedSetOf<File>()
        val external = Environment.getExternalStorageDirectory()
        if (external != null) {
            roots += File(external, COURSE_DIR_NAME)
        }
        roots += File("/sdcard/course")
        roots += File("/storage/emulated/0/course")
        return roots.toList()
    }
}
