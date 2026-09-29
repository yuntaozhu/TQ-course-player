package com.example.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import javax.net.ssl.*

/**
 * RobotHardwareManager for D7 Robot (Android 5.1.1, RK3288).
 * Handles hardware control via reflection and cloud-based Chinese TTS.
 */
object RobotHardwareManager {
    private const val TAG = "RobotHardware"
    private val executor = Executors.newSingleThreadExecutor()
    private val audioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentPlayer: MediaPlayer? = null
    private var activeTtsTask: java.util.concurrent.Future<*>? = null
    @Volatile private var speechEpoch = 0
    
    private var robotManagerInstance: Any? = null
    private var robotManagerClass: Class<*>? = null

    /**
     * Hand control: 0: Reset, 1: Left up, 4: Right up, 8: Left reset, 9: Right reset, 7: Stop
     */
    fun controlHand(context: Context, type: Int, param: Int = 0) {
        Log.i(TAG, "controlHand: type=$type, param=$param")
        safeInvoke(context, "robot_hand_control", type, param)
    }

    /**
     * Head control: 0: Center, 1: Left, 2: Right, 4: Up, 5: Down
     */
    fun controlHead(context: Context, type: Int, param: Int = 0) {
        if (type == 2 && param == 1) {
            Log.e(TAG, "BLOCKED: Forbidden head calibration command")
            return
        }
        Log.i(TAG, "controlHead: type=$type, param=$param")
        safeInvoke(context, "robot_head_control", type, param)
    }

    /**
     * Motor control: 0: Stop, 1: Forward, 2: Backward, 3: Left, 4: Right
     */
    fun controlMotor(context: Context, dir: Int, param: Int = 0) {
        Log.i(TAG, "controlMotor: dir=$dir, param=$param")
        safeInvoke(context, "robot_motor_control", dir, param)
    }

    fun setMotorSpeed(context: Context, speed: Int) {
        Log.i(TAG, "setMotorSpeed: speed=$speed")
        safeInvoke(context, "robot_motor_set_speed", speed)
    }

    fun resetAllHardware(context: Context) {
        Log.i(TAG, "Executing safety hardware reset...")
        controlHand(context, 0)
        controlHead(context, 0)
        controlMotor(context, 0)
    }

    fun stopSpeaking() {
        Log.i(TAG, "stopSpeaking requested")
        speechEpoch++
        activeTtsTask?.cancel(true)
        audioExecutor.execute {
            try {
                currentPlayer?.let { player ->
                    try {
                        if (player.isPlaying) {
                            player.stop()
                        }
                    } catch (_: Exception) {}
                    try {
                        player.release()
                    } catch (_: Exception) {}
                }
                currentPlayer = null
            } catch (e: Exception) {
                Log.e(TAG, "Error stopping speech playback", e)
            }
        }
    }

    private fun safeInvoke(context: Context, methodName: String, primary: Int, secondary: Int = 0) {
        executor.execute {
            var invoked = false
            try {
                val mgr = getManager(context)
                val clazz = robotManagerClass
                if (mgr != null && clazz != null) {
                    val method = clazz.methods.firstOrNull { it.name == methodName }
                    method?.let { m ->
                        m.isAccessible = true
                        when (m.parameterTypes.size) {
                            1 -> { m.invoke(mgr, primary); invoked = true }
                            2 -> { m.invoke(mgr, primary, secondary); invoked = true }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Reflection failed for $methodName: ${e.message}")
            }

            if (!invoked) {
                val action = if (secondary != 0) "${methodName}_${primary}_${secondary}" else "${methodName}_${primary}"
                sendHttpAction(action)
            }
        }
    }

    private fun getManager(context: Context): Any? {
        if (robotManagerInstance == null) {
            val classes = listOf("android.hardware.RobotManager", "android.app.RobotManager", "com.robot.RobotManager")
            val keys = listOf("robot", "robot_manager")
            for (className in classes) {
                try {
                    val clazz = Class.forName(className)
                    robotManagerClass = clazz
                    for (key in keys) {
                        robotManagerInstance = context.getSystemService(key)
                        if (robotManagerInstance != null) break
                    }
                    if (robotManagerInstance == null) {
                        val getInst = clazz.methods.find { it.name == "getInstance" || it.name == "getDefault" }
                        robotManagerInstance = getInst?.invoke(null) ?: clazz.newInstance()
                    }
                    if (robotManagerInstance != null) {
                        Log.i(TAG, "RobotManager linked via $className")
                        break
                    }
                } catch (_: Exception) {}
            }
        }
        return robotManagerInstance
    }

    private fun sendHttpAction(action: String) {
        try {
            val url = URL("http://127.0.0.1:8080/action?name=$action")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 500
            conn.responseCode
            conn.disconnect()
        } catch (_: Exception) {}
    }

    /**
     * Legacy TTS Fallback
     */
    fun speakText(context: Context, text: String) {
        if (text.isBlank()) return
        Log.i(TAG, "Requesting Legacy TTS: $text")
        executor.execute {
            var success = false
            try {
                val encoded = URLEncoder.encode(text, "UTF-8")
                val url = URL("http://127.0.0.1:8080/tts?text=$encoded")
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 1000
                if (conn.responseCode == 200) success = true
                conn.disconnect()
            } catch (_: Exception) {}

            if (!success) {
                try {
                    val intent = android.content.Intent("com.robot.tts.SPEAK").apply { putExtra("text", text) }
                    context.sendBroadcast(intent)
                } catch (_: Exception) {}
            }
        }
    }

    /**
     * FINAL FIX: POST JSON Cloud TTS with SSL bypass and local cache playback.
     * Prevents URL length limits and MediaPlayer -1003 errors on Android 5.1.1.
     */
    fun speakViaCloudApi(
        context: Context,
        text: String,
        voice: String = "default",
        speed: Float = 1.0f,
        onStart: () -> Unit = {},
        onFinished: () -> Unit = {}
    ) {
        if (text.isBlank()) return
        val parts = splitNarration(text)
        if (parts.isEmpty()) {
            onFinished()
            return
        }
        Log.i(TAG, "Requesting Cloud TTS in ${parts.size} parts")

        stopSpeaking()
        val epoch = speechEpoch
        mainHandler.post { onStart() }
        speakPart(context, parts, 0, epoch, voice, speed, onFinished)
    }

    private fun speakPart(
        context: Context,
        parts: List<String>,
        index: Int,
        epoch: Int,
        voice: String,
        speed: Float,
        onFinished: () -> Unit
    ) {
        if (epoch != speechEpoch) return
        if (index >= parts.size) {
            mainHandler.post { onFinished() }
            return
        }
        val part = parts[index]
        activeTtsTask = executor.submit {
            if (epoch != speechEpoch) return@submit
            try {
                val file = downloadTtsFile(context, part, voice, speed, epoch, index)
                if (epoch != speechEpoch) return@submit
                if (file != null) {
                    mainHandler.post {
                        if (epoch != speechEpoch) return@post
                        playLocalMp3File(file) {
                            if (epoch == speechEpoch) {
                                speakPart(context, parts, index + 1, epoch, voice, speed, onFinished)
                            }
                        }
                    }
                } else {
                    Log.w(TAG, "TTS chunk failed, fallback speak: $part")
                    speakText(context, part)
                    mainHandler.post {
                        if (epoch == speechEpoch) {
                            speakPart(context, parts, index + 1, epoch, voice, speed, onFinished)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Cloud API POST failed", e)
                mainHandler.post {
                    if (epoch == speechEpoch) onFinished()
                }
            }
        }
    }

    private fun downloadTtsFile(
        context: Context,
        text: String,
        voice: String,
        speed: Float,
        epoch: Int,
        index: Int
    ): File? {
        val url = URL("${TanqiApiConfig.BASE_URL}/api/v1/tts")
        val conn = url.openConnection() as HttpURLConnection
        if (conn is HttpsURLConnection) {
            conn.sslSocketFactory = getUnsafeSslSocketFactory()
            conn.hostnameVerifier = HostnameVerifier { _, _ -> true }
        }
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        conn.setRequestProperty("Accept", "audio/mpeg, audio/wav, */*")
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 5.1.1)")
        conn.doOutput = true
        conn.doInput = true
        conn.connectTimeout = 6000
        conn.readTimeout = 20000
        val jsonBody = JSONObject().apply {
            put("text", text)
            put("voice", voice)
            put("speed", speed)
        }
        conn.outputStream.use { it.write(jsonBody.toString().toByteArray(Charsets.UTF_8)) }
        return try {
            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                val tempFile = File(context.cacheDir, "tts_${epoch}_$index.mp3")
                if (tempFile.exists()) tempFile.delete()
                conn.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output -> input.copyTo(output) }
                }
                Log.i(TAG, "Cloud TTS part $index downloaded: ${tempFile.length()} bytes")
                tempFile
            } else {
                val errorText = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                Log.e(TAG, "Cloud API Error ${conn.responseCode}: $errorText")
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun splitNarration(text: String): List<String> {
        val clean = text.replace("\n", " ").replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return emptyList()
        val sentences = clean.split(Regex("(?<=[。！？!?；;])"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf(clean) }
        val maxChars = 80
        val out = mutableListOf<String>()
        for (sentence in sentences) {
            if (sentence.length <= maxChars) {
                out += sentence
            } else {
                var start = 0
                while (start < sentence.length) {
                    val end = (start + maxChars).coerceAtMost(sentence.length)
                    out += sentence.substring(start, end)
                    start = end
                }
            }
        }
        return out
    }

    private fun playLocalMp3File(audioFile: File, onFinished: () -> Unit) {
        audioExecutor.execute {
            try {
                // Release previous player if any to prevent leaks and FinalizerWatchdogDaemon timeout
                // We do this on audioExecutor to avoid blocking the main thread if the driver is hung
                currentPlayer?.let {
                    try {
                        if (it.isPlaying) it.stop()
                        it.release()
                    } catch (e: Exception) {
                        Log.e(TAG, "Error releasing old player", e)
                    }
                }

                val mediaPlayer = MediaPlayer()
                currentPlayer = mediaPlayer

                // Use AudioAttributes for speech to mitigate AUDIO_OUTPUT_FLAG_FAST denied
                mediaPlayer.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )

                mediaPlayer.setDataSource(audioFile.absolutePath)

                mediaPlayer.setOnPreparedListener { mp ->
                    mp.start()
                }

                mediaPlayer.setOnCompletionListener { mp ->
                    Log.i(TAG, "TTS local playback completed.")
                    audioExecutor.execute {
                        try {
                            mp.release()
                        } catch (_: Exception) {}
                        if (currentPlayer == mp) currentPlayer = null
                        mainHandler.post { onFinished() }
                    }
                }

                mediaPlayer.setOnErrorListener { mp, what, extra ->
                    Log.e(TAG, "MediaPlayer error: $what, $extra")
                    audioExecutor.execute {
                        try {
                            mp.release()
                        } catch (_: Exception) {}
                        if (currentPlayer == mp) currentPlayer = null
                        mainHandler.post { onFinished() }
                    }
                    true // error handled
                }

                mediaPlayer.prepareAsync()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to play local MP3 file", e)
                val mp = currentPlayer
                audioExecutor.execute {
                    try {
                        mp?.release()
                    } catch (_: Exception) {}
                    if (currentPlayer == mp) currentPlayer = null
                    mainHandler.post { onFinished() }
                }
            }
        }
    }

    private fun getUnsafeSslSocketFactory(): SSLSocketFactory {
        val trustAllCerts = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        })
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, trustAllCerts, SecureRandom())
        return sslContext.socketFactory
    }
}
