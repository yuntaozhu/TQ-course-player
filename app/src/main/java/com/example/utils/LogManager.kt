package com.example.utils

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LogManager(private val context: Context) {

    companion object {
        private const val TAG = "LogManager"
    }

    /**
     * Captures current logcat logs and exports them to external USB root directories
     * and internal app files directory as a backup.
     * @return List of successfully written log files.
     */
    fun exportLogcatToUsb(): List<File> {
        val exportedFiles = mutableListOf<File>()
        try {
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            val logFileName = "robot_log_$timestamp.txt"

            val process = Runtime.getRuntime().exec("logcat -d")
            val logContent = process.inputStream.bufferedReader().use { it.readText() }

            val usbDirs = findUsbRootDirectories()
            for (usbDir in usbDirs) {
                try {
                    val logFile = File(usbDir, logFileName)
                    logFile.writeText(logContent, Charsets.UTF_8)
                    exportedFiles.add(logFile)
                    Log.i(TAG, "Successfully exported logcat to USB: ${logFile.absolutePath}")
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to write log to USB dir: ${usbDir.absolutePath}", e)
                }
            }

            // Backup to internal filesDir
            try {
                val backupFile = File(context.filesDir, logFileName)
                backupFile.writeText(logContent, Charsets.UTF_8)
                exportedFiles.add(backupFile)
                Log.i(TAG, "Backup log saved to internal storage: ${backupFile.absolutePath}")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to write backup log to internal storage", e)
            }

        } catch (e: Exception) {
            Log.e(TAG, "Failed to capture and export logcat", e)
        }
        return exportedFiles
    }

    /**
     * Discovers potential external USB OTG / UDisk root directories on Android.
     */
    private fun findUsbRootDirectories(): List<File> {
        val usbDirs = mutableListOf<File>()
        val candidatePaths = listOf(
            "/storage/usbotg",
            "/storage/usbcard",
            "/storage/usb_storage",
            "/storage/udisk",
            "/mnt/usb_storage",
            "/mnt/udisk",
            "/mnt/ext_sdcard",
            "/storage/extSdCard",
            "/storage/emulated/0/udisk"
        )
        for (path in candidatePaths) {
            val f = File(path)
            if (f.exists() && f.isDirectory && f.canWrite()) {
                usbDirs.add(f)
            }
        }
        listOf(File("/storage"), File("/mnt")).forEach { parent ->
            if (parent.exists() && parent.isDirectory) {
                parent.listFiles()?.forEach { sub ->
                    if (sub.isDirectory && !usbDirs.contains(sub)) {
                        val name = sub.name.lowercase()
                        // Exclude built-in emulated or internal sdcard mounts that give EPERM
                        if (name == "sdcard" || name == "emulated" || name == "self" || name == "asec" || name == "obb") {
                            return@forEach
                        }
                        if (name.contains("usb") || name.contains("udisk") || name.contains("otg") || name.contains("ext") || name.contains("storage") || name.contains("sdcard")) {
                            if (sub.canWrite()) {
                                usbDirs.add(sub)
                            }
                        }
                    }
                }
            }
        }
        return usbDirs
    }
}
