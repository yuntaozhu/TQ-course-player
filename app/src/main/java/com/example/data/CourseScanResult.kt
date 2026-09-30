package com.example.data

/**
 * 重新扫描内部存储课件的结果，供 UI Toast / 日志展示。
 */
data class CourseScanResult(
    val courseCount: Int,
    val rootsChecked: List<String>,
    val rootsUsed: List<String>,
    val sampleTitles: List<String> = emptyList()
) {
    val hasCourses: Boolean get() = courseCount > 0

    fun toastMessage(): String {
        return if (hasCourses) {
            val samples = sampleTitles.take(3).joinToString("、")
            val more = if (courseCount > 3) " 等" else ""
            "重新扫描完成：找到 ${courseCount} 节课" +
                if (samples.isNotEmpty()) "（$samples$more）" else ""
        } else {
            val checked = rootsChecked.take(4).joinToString("\n")
            buildString {
                append("未找到课件。请确认内部存储存在 course/1册/…/course.json\n")
                if (checked.isNotEmpty()) {
                    append("已检查：\n")
                    append(checked)
                } else {
                    append("未发现可用的 course 目录")
                }
            }
        }
    }
}
