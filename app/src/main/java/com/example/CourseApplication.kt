package com.example

import android.app.Application
import android.content.Context
import android.os.Build
import android.util.Log
import com.example.utils.LogManager
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CourseApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        com.example.robot.RobotHardWareHelper.init(this)
        setupGlobalExceptionHandler()
        copyPlaneCourseAssets()
        Thread {
            LogManager(this).exportLogcatToUsb()
        }.start()
    }

    private fun copyPlaneCourseAssets() {
        try {
            val planeDir = File(filesDir, "plane_course")
            if (!planeDir.exists()) {
                planeDir.mkdirs()
            }
            val assetManager = assets
            try {
                val assetFiles = assetManager.list("plane_course")
                if (assetFiles != null) {
                    for (filename in assetFiles) {
                        val outFile = File(planeDir, filename)
                        if (!outFile.exists() || outFile.length() == 0L) {
                            assetManager.open("plane_course/$filename").use { input ->
                                FileOutputStream(outFile).use { output ->
                                    input.copyTo(output)
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                // Ignore
            }

            val devPlaneDir = File("/app/app/src/plane_course")
            if (devPlaneDir.exists() && devPlaneDir.isDirectory) {
                val files = devPlaneDir.listFiles()
                if (files != null) {
                    for (f in files) {
                        if (f.isFile) {
                            val outFile = File(planeDir, f.name)
                            if (!outFile.exists() || outFile.length() == 0L) {
                                f.copyTo(outFile, overwrite = true)
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to copy plane course assets", e)
        }
    }

    private fun setupGlobalExceptionHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                logCrashToFile(thread, throwable)
            } catch (e: Throwable) {
                Log.e(TAG, "Error while saving crash log", e)
            } finally {
                // Pass to original handler so system can process or exit
                defaultHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    private fun logCrashToFile(thread: Thread, throwable: Throwable) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault()).format(Date())
        val sw = StringWriter()
        val pw = PrintWriter(sw)
        throwable.printStackTrace(pw)
        val stackTrace = sw.toString()

        val logMessage = StringBuilder().apply {
            append("=================== CRASH LOG ===================\n")
            append("Time: ").append(timestamp).append("\n")
            append("Thread: ").append(thread.name).append(" (ID: ").append(thread.id).append(")\n")
            append("Device Model: ").append(Build.MODEL).append("\n")
            append("Manufacturer: ").append(Build.MANUFACTURER).append("\n")
            append("Android OS Version: ").append(Build.VERSION.RELEASE).append(" (SDK: ").append(Build.VERSION.SDK_INT).append(")\n")
            append("CPU ABI: ").append(Build.CPU_ABI).append("\n")
            append("Hardware: ").append(Build.HARDWARE).append("\n")
            append("Exception Class: ").append(throwable.javaClass.name).append("\n")
            append("Message: ").append(throwable.message ?: "No message").append("\n")
            append("Stack Trace:\n").append(stackTrace).append("\n")
            append("=================================================\n\n")
        }.toString()

        Log.e(TAG, "FATAL UNCAUGHT EXCEPTION:\n$logMessage")

        // 1. Save to Internal Storage: context.filesDir/crash_log.txt
        try {
            val logFile = File(filesDir, CRASH_LOG_FILENAME)
            FileOutputStream(logFile, true).use { fos ->
                fos.write(logMessage.toByteArray(Charsets.UTF_8))
            }
            Log.i(TAG, "Crash saved to internal storage: ${logFile.absolutePath}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write internal crash log", e)
        }

        // 2. Also try external files dir if accessible
        try {
            val extDir = getExternalFilesDir(null)
            if (extDir != null) {
                val extLogFile = File(extDir, CRASH_LOG_FILENAME)
                FileOutputStream(extLogFile, true).use { fos ->
                    fos.write(logMessage.toByteArray(Charsets.UTF_8))
                }
                Log.i(TAG, "Crash saved to external storage: ${extLogFile.absolutePath}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write external crash log", e)
        }
    }

    companion object {
        private const val TAG = "CourseApplication"
        const val CRASH_LOG_FILENAME = "crash_log.txt"

        fun getCrashLog(context: Context): String? {
            return try {
                val internalFile = File(context.filesDir, CRASH_LOG_FILENAME)
                if (internalFile.exists() && internalFile.length() > 0) {
                    internalFile.readText(Charsets.UTF_8)
                } else {
                    val extDir = context.getExternalFilesDir(null)
                    val extFile = if (extDir != null) File(extDir, CRASH_LOG_FILENAME) else null
                    if (extFile != null && extFile.exists() && extFile.length() > 0) {
                        extFile.readText(Charsets.UTF_8)
                    } else null
                }
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }

        fun clearCrashLog(context: Context) {
            try {
                File(context.filesDir, CRASH_LOG_FILENAME).delete()
                val extDir = context.getExternalFilesDir(null)
                if (extDir != null) {
                    File(extDir, CRASH_LOG_FILENAME).delete()
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}
