package com.example.utils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LogManager(private val context: Context) {

    companion object {
        private const val TAG = "LogManager"
    }

    /**
     * Captures current logcat logs, process list, and exports them to external USB root directories,
     * internal storage root, and internal app files directory.
     * @return List of successfully written log files.
     */
    fun exportLogcatToUsb(): List<File> {
        val exportedFiles = mutableListOf<File>()
        try {
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            val logFileName = "robot_diagnostic_$timestamp.txt"

            // 1. Capture Logcat
            val logcatProcess = Runtime.getRuntime().exec("logcat -d")
            val logContent = logcatProcess.inputStream.bufferedReader().use { it.readText() }

            // 2. Capture Process List (ps)
            val psContent = try {
                val psProcess = Runtime.getRuntime().exec("ps -A") // -A for all processes on newer Android
                val output = psProcess.inputStream.bufferedReader().use { it.readText() }
                if (output.isBlank()) {
                    // Fallback for older Android
                    Runtime.getRuntime().exec("ps").inputStream.bufferedReader().use { it.readText() }
                } else output
            } catch (_: Exception) {
                "Failed to capture ps"
            }

            // 3. Capture Speech Engine and System Status
            val systemStatus = StringBuilder("\n--- System Status ---\n")
            systemStatus.append("Device: ${android.os.Build.MODEL} (${android.os.Build.MANUFACTURER})\n")
            systemStatus.append("Android Version: ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT})\n")
            
            val permissions = listOf(
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
                "android.permission.READ_LOGS"
            )
            for (p in permissions) {
                val status = if (ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED) "GRANTED" else "DENIED"
                systemStatus.append("Permission $p: $status\n")
            }

            val speechEngineStatus = StringBuilder("\n--- Speech Engine Status ---\n")
            val speechPackages = listOf(
                "com.google.android.googlequicksearchbox",
                "com.iflytek.cyber",
                "com.iflytek.speechcloud",
                "com.baidu.speech",
                "com.aispeech.aios",
                "com.rokid.glass.voice",
                "com.nuance.nmsp.vde.vocon"
            )
            for (pkg in speechPackages) {
                try {
                    val info = context.packageManager.getPackageInfo(pkg, 0)
                    speechEngineStatus.append("$pkg: Installed (Version: ${info.versionName})\n")
                } catch (_: Exception) {
                    speechEngineStatus.append("$pkg: Not Found\n")
                }
            }

            val finalContent = """
                Diagnostic Log - $timestamp
                ===================================
                $systemStatus
                $speechEngineStatus
                
                --- Process List ---
                $psContent
                
                --- Logcat Output ---
                $logContent
            """.trimIndent()

            // Export to USB drives
            val usbDirs = findUsbRootDirectories()
            for (usbDir in usbDirs) {
                try {
                    val logFile = File(usbDir, logFileName)
                    logFile.writeText(finalContent, Charsets.UTF_8)
                    exportedFiles.add(logFile)
                    Log.i(TAG, "Successfully exported diagnostics to USB: ${logFile.absolutePath}")
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to write log to USB dir: ${usbDir.absolutePath}", e)
                }
            }

            // Export to Internal Storage Root
            try {
                val internalRoot = android.os.Environment.getExternalStorageDirectory()
                if (internalRoot.exists() && internalRoot.canWrite()) {
                    val logFile = File(internalRoot, logFileName)
                    logFile.writeText(finalContent, Charsets.UTF_8)
                    exportedFiles.add(logFile)
                    Log.i(TAG, "Exported diagnostics to Internal Storage Root: ${logFile.absolutePath}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to write log to Internal Storage Root", e)
            }

            // Backup to internal filesDir
            try {
                val backupFile = File(context.filesDir, logFileName)
                backupFile.writeText(finalContent, Charsets.UTF_8)
                exportedFiles.add(backupFile)
                Log.i(TAG, "Backup diagnostics saved to internal storage: ${backupFile.absolutePath}")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to write backup log to internal storage", e)
            }

        } catch (e: Exception) {
            Log.e(TAG, "Failed to capture and export diagnostics", e)
        }
        return exportedFiles
    }

    /**
     * Discovers potential external USB OTG / UDisk root directories on Android.
     */
    private fun findUsbRootDirectories(): List<File> {
        val usbDirs = mutableSetOf<File>()
        
        // 1. Use StorageManager via reflection for robust detection
        try {
            val sm = context.getSystemService(Context.STORAGE_SERVICE)
            val getVolumes = sm.javaClass.getMethod("getVolumes")
            val volumes = getVolumes.invoke(sm) as List<*>
            for (vol in volumes) {
                val path = vol?.javaClass?.getMethod("getPath")?.invoke(vol) as? File
                val state = vol?.javaClass?.getMethod("getState")?.invoke(vol) as? Int
                // 2 = mounted
                if (path != null && state == 2) {
                    val isRemovable = vol.javaClass.getMethod("isRemovable").invoke(vol) as? Boolean
                    if (isRemovable == true && path.canWrite()) {
                        usbDirs.add(path)
                        Log.i(TAG, "StorageManager found removable volume: ${path.absolutePath}")
                    }
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "StorageManager.getVolumes reflection failed: ${e.message}")
        }

        // 2. Known common mount points including udisk0 and USB storage
        val candidatePaths = listOf(
            "/storage/usbotg",
            "/storage/usbcard",
            "/storage/usb_storage",
            "/storage/udisk",
            "/storage/udisk0",
            "/storage/udisk1",
            "/mnt/usb_storage",
            "/mnt/udisk",
            "/mnt/media_rw/udisk0",
            "/mnt/media_rw/udisk1",
            "/storage/USB storage 1",
            "/storage/USB storage 2"
        )
        for (path in candidatePaths) {
            val f = File(path)
            if (f.exists() && f.isDirectory && f.canWrite()) {
                usbDirs.add(f)
            }
        }

        // 3. Dynamic scanning of /storage and /mnt
        listOf(File("/storage"), File("/mnt")).forEach { parent ->
            if (parent.exists() && parent.isDirectory) {
                parent.listFiles()?.forEach { sub ->
                    if (sub.isDirectory) {
                        val name = sub.name.lowercase()
                        // Exclude internal/system mounts
                        if (name == "sdcard" || name == "emulated" || name == "self" || name == "asec" || name == "obb" || name == "knox") {
                            return@forEach
                        }
                        if (name.contains("usb") || name.contains("udisk") || name.contains("otg") || name.contains("storage")) {
                            if (sub.canWrite()) {
                                usbDirs.add(sub)
                            } else {
                                Log.d(TAG, "Found potential USB but cannot write: ${sub.absolutePath}")
                            }
                        }
                    }
                }
            }
        }
        
        Log.i(TAG, "Final USB search found ${usbDirs.size} paths: ${usbDirs.map { it.absolutePath }}")
        return usbDirs.toList()
    }
}
