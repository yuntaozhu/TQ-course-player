package com.example.service

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * RobotHardwareManager for D7 Robot (Android 5.1.1, RK3288).
 * Handles hardware control via reflection and cloud-based Chinese TTS.
 */
object RobotHardwareManager {
    private const val TAG = "RobotHardware"
    private const val TTS_CONNECT_TIMEOUT_MS = 6_000
    private const val TTS_READ_TIMEOUT_MS = 20_000
    private const val TTS_MAX_CHUNK_CHARS = 80

    private val executor = Executors.newSingleThreadExecutor()
    private val ttsExecutor = Executors.newSingleThreadExecutor()
    private val audioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentPlayer: MediaPlayer? = null
    private var activeTtsTask: Future<*>? = null
    @Volatile private var speechEpoch = 0
    private val pendingOnFinished = AtomicReference<(() -> Unit)?>(null)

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
        activeTtsTask = null
        val finished = pendingOnFinished.getAndSet(null)
        audioExecutor.execute {
            try {
                currentPlayer?.let { player ->
                    try {
                        if (player.isPlaying) {
                            player.stop()
                        }
                    } catch (_: Exception) {
                    }
                    try {
                        player.release()
                    } catch (_: Exception) {
                    }
                }
                currentPlayer = null
            } catch (e: Exception) {
                Log.e(TAG, "Error stopping speech playback", e)
            }
        }
        // 打断时也回调，避免 CourseSlidesPlayer mute/BGM duck 卡住
        if (finished != null) {
            mainHandler.post { finished() }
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
                            1 -> {
                                m.invoke(mgr, primary)
                                invoked = true
                            }
                            2 -> {
                                m.invoke(mgr, primary, secondary)
                                invoked = true
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Reflection failed for $methodName: ${e.message}")
            }

            if (!invoked) {
                val action = if (secondary != 0) {
                    "${methodName}_${primary}_${secondary}"
                } else {
                    "${methodName}_${primary}"
                }
                sendHttpAction(action)
            }
        }
    }

    private fun getManager(context: Context): Any? {
        if (robotManagerInstance == null) {
            val classes = listOf(
                "android.hardware.RobotManager",
                "android.app.RobotManager",
                "com.robot.RobotManager"
            )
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
                        val getInst = clazz.methods.find {
                            it.name == "getInstance" || it.name == "getDefault"
                        }
                        robotManagerInstance = getInst?.invoke(null) ?: clazz.newInstance()
                    }
                    if (robotManagerInstance != null) {
                        Log.i(TAG, "RobotManager linked via $className")
                        break
                    }
                } catch (_: Exception) {
                }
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
        } catch (_: Exception) {
        }
    }

    /**
     * Legacy TTS Fallback（本机 8080 / 广播）。同步版供云端失败时在 ttsExecutor 内调用，避免死锁。
     */
    fun speakText(context: Context, text: String) {
        if (text.isBlank()) return
        Log.i(TAG, "Requesting Legacy TTS: $text")
        ttsExecutor.execute { speakTextInternal(context, text) }
    }

    private fun speakTextInternal(context: Context, text: String) {
        var success = false
        try {
            val encoded = URLEncoder.encode(text, "UTF-8")
            val url = URL("http://127.0.0.1:8080/tts?text=$encoded")
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 1000
            if (conn.responseCode == 200) success = true
            conn.disconnect()
        } catch (_: Exception) {
        }

        if (!success) {
            try {
                val intent = android.content.Intent("com.robot.tts.SPEAK").apply {
                    putExtra("text", text)
                }
                context.sendBroadcast(intent)
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Cloud TTS: POST JSON → 缓存 mp3 → MediaPlayer。
     * 分段串行；speechEpoch 取消；失败走本机兜底并等待估算时长，避免与下一段竞态。
     */
    fun speakViaCloudApi(
        context: Context,
        text: String,
        voice: String = "default",
        speed: Float = 1.0f,
        onStart: () -> Unit = {},
        onFinished: () -> Unit = {}
    ) {
        if (text.isBlank()) {
            onFinished()
            return
        }
        val parts = splitNarration(text)
        if (parts.isEmpty()) {
            onFinished()
            return
        }
        val normalizedVoice = normalizeVoice(voice)
        val clampedSpeed = clampSpeed(speed)
        Log.i(TAG, "Requesting Cloud TTS in ${parts.size} parts voice=$normalizedVoice speed=$clampedSpeed")

        stopSpeaking()
        val epoch = speechEpoch
        pendingOnFinished.set(onFinished)
        mainHandler.post { onStart() }
        speakPart(context.applicationContext, parts, 0, epoch, normalizedVoice, clampedSpeed)
    }

    /**
     * 串行播放预生成的本地 mp3（coursevoice.json / resource/voice）。
     */
    fun speakLocalFiles(
        files: List<File>,
        onStart: () -> Unit = {},
        onFinished: () -> Unit = {}
    ) {
        val playable = files.filter { it.isFile && it.length() > 0L }
        if (playable.isEmpty()) {
            onFinished()
            return
        }
        Log.i(TAG, "Playing ${playable.size} local voice file(s)")
        stopSpeaking()
        val epoch = speechEpoch
        pendingOnFinished.set(onFinished)
        mainHandler.post { onStart() }
        playLocalQueue(playable, 0, epoch)
    }

    private fun playLocalQueue(files: List<File>, index: Int, epoch: Int) {
        if (epoch != speechEpoch) return
        if (index >= files.size) {
            completeSpeech(epoch)
            return
        }
        val file = files[index]
        Log.i(TAG, "Local voice ${index + 1}/${files.size}: ${file.name} (${file.length()} bytes)")
        playLocalMp3File(file, epoch) {
            if (epoch == speechEpoch) {
                playLocalQueue(files, index + 1, epoch)
            }
        }
    }

    private fun completeSpeech(epoch: Int) {
        if (epoch != speechEpoch) return
        val finished = pendingOnFinished.getAndSet(null)
        if (finished != null) {
            mainHandler.post { finished() }
        }
    }

    private fun speakPart(
        context: Context,
        parts: List<String>,
        index: Int,
        epoch: Int,
        voice: String,
        speed: Float
    ) {
        if (epoch != speechEpoch) return
        if (index >= parts.size) {
            completeSpeech(epoch)
            return
        }
        val part = parts[index]
        Log.i(TAG, "TTS part ${index + 1}/${parts.size}: ${part.take(40)}")
        activeTtsTask = ttsExecutor.submit {
            if (epoch != speechEpoch) return@submit
            try {
                val file = downloadTtsFile(context, part, voice, speed)
                if (epoch != speechEpoch) return@submit
                if (file != null && file.length() > 0L) {
                    playLocalMp3File(file, epoch) {
                        if (epoch == speechEpoch) {
                            speakPart(context, parts, index + 1, epoch, voice, speed)
                        }
                    }
                } else {
                    Log.w(TAG, "TTS chunk failed, fallback speak: $part")
                    speakTextInternal(context, part)
                    // 本机 TTS 无完成回调：按字数估算等待，避免立刻播下一段互相打断
                    val waitMs = (part.length * 180).coerceIn(800, 8_000).toLong()
                    try {
                        Thread.sleep(waitMs)
                    } catch (_: InterruptedException) {
                        return@submit
                    }
                    if (epoch == speechEpoch) {
                        speakPart(context, parts, index + 1, epoch, voice, speed)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Cloud API POST failed", e)
                completeSpeech(epoch)
            }
        }
    }

    private fun downloadTtsFile(
        context: Context,
        text: String,
        voice: String,
        speed: Float
    ): File? {
        val cacheFile = ttsCacheFile(context, text, voice, speed)
        if (cacheFile.exists() && cacheFile.length() > 0L) {
            Log.i(TAG, "TTS cache hit: ${cacheFile.name} (${cacheFile.length()} bytes)")
            return cacheFile
        }

        val url = URL("${TanqiApiConfig.BASE_URL}/api/v1/tts")
        val conn = url.openConnection() as HttpURLConnection
        if (conn is HttpsURLConnection) {
            conn.sslSocketFactory = getUnsafeSslSocketFactory()
            conn.hostnameVerifier = HostnameVerifier { _, _ -> true }
        }
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        conn.setRequestProperty("Accept", "audio/mpeg, audio/*, */*")
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 5.1.1)")
        conn.doOutput = true
        conn.doInput = true
        conn.connectTimeout = TTS_CONNECT_TIMEOUT_MS
        conn.readTimeout = TTS_READ_TIMEOUT_MS
        val jsonBody = JSONObject().apply {
            put("text", text)
            put("voice", voice)
            put("speed", speed.toDouble())
        }
        conn.outputStream.use {
            it.write(jsonBody.toString().toByteArray(Charsets.UTF_8))
        }
        return try {
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_OK) {
                val contentType = conn.contentType.orEmpty()
                val tmp = File(context.cacheDir, "tts_dl_${System.nanoTime()}.mp3")
                if (tmp.exists()) tmp.delete()
                conn.inputStream.use { input ->
                    FileOutputStream(tmp).use { output -> input.copyTo(output) }
                }
                if (tmp.length() <= 0L) {
                    Log.e(TAG, "Cloud TTS empty body, contentType=$contentType")
                    tmp.delete()
                    return null
                }
                // 误把 JSON 错误当音频
                if (contentType.contains("json", ignoreCase = true) || looksLikeJsonFile(tmp)) {
                    val err = tmp.readText(Charsets.UTF_8).take(300)
                    Log.e(TAG, "Cloud TTS returned JSON instead of audio: $err")
                    tmp.delete()
                    return null
                }
                try {
                    if (cacheFile.exists()) cacheFile.delete()
                    if (!tmp.renameTo(cacheFile)) {
                        tmp.copyTo(cacheFile, overwrite = true)
                        tmp.delete()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "TTS cache write failed, using temp file", e)
                    return tmp
                }
                Log.i(TAG, "Cloud TTS downloaded: ${cacheFile.length()} bytes type=$contentType")
                cacheFile
            } else {
                val errorText = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val detail = parseTtsErrorDetail(errorText)
                Log.e(TAG, "Cloud TTS Error $code: $detail")
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun parseTtsErrorDetail(raw: String): String {
        if (raw.isBlank()) return "(no body)"
        return try {
            val json = JSONObject(raw)
            when (val detail = json.opt("detail")) {
                is String -> detail
                else -> raw.take(400)
            }
        } catch (_: Exception) {
            raw.take(400)
        }
    }

    private fun looksLikeJsonFile(file: File): Boolean {
        return try {
            file.inputStream().use { input ->
                val buf = ByteArray(1)
                if (input.read(buf) != 1) return false
                val c = buf[0].toInt().toChar()
                c == '{' || c == '['
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun ttsCacheFile(context: Context, text: String, voice: String, speed: Float): File {
        val dir = File(context.cacheDir, "tts_cache").also { it.mkdirs() }
        val key = "$text|$voice|${"%.2f".format(Locale.US, speed)}"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { b -> "%02x".format(b.toInt() and 0xff) }
            .take(32)
        return File(dir, "$digest.mp3")
    }

    private fun normalizeVoice(voice: String): String {
        return when (voice.trim().lowercase()) {
            "", "default", "child_friendly" -> "default"
            "teacher_female" -> "teacher_female"
            else -> voice.trim().ifBlank { "default" }
        }
    }

    private fun clampSpeed(speed: Float): Float = speed.coerceIn(0.5f, 2.0f)

    private fun splitNarration(text: String): List<String> {
        val clean = text.replace("\n", " ").replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return emptyList()
        val sentences = clean.split(Regex("(?<=[。！？!?；;])"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf(clean) }
        val out = mutableListOf<String>()
        for (sentence in sentences) {
            if (sentence.length <= TTS_MAX_CHUNK_CHARS) {
                out += sentence
            } else {
                var start = 0
                while (start < sentence.length) {
                    val end = (start + TTS_MAX_CHUNK_CHARS).coerceAtMost(sentence.length)
                    out += sentence.substring(start, end)
                    start = end
                }
            }
        }
        return out
    }

    private fun playLocalMp3File(audioFile: File, epoch: Int, onFinished: () -> Unit) {
        audioExecutor.execute {
            if (epoch != speechEpoch) {
                mainHandler.post { onFinished() }
                return@execute
            }
            try {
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

                mediaPlayer.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )

                mediaPlayer.setDataSource(audioFile.absolutePath)

                mediaPlayer.setOnPreparedListener { mp ->
                    if (epoch != speechEpoch) {
                        audioExecutor.execute {
                            try {
                                mp.release()
                            } catch (_: Exception) {
                            }
                            if (currentPlayer == mp) currentPlayer = null
                            mainHandler.post { onFinished() }
                        }
                        return@setOnPreparedListener
                    }
                    mp.start()
                }

                mediaPlayer.setOnCompletionListener { mp ->
                    Log.i(TAG, "TTS local playback completed.")
                    audioExecutor.execute {
                        try {
                            mp.release()
                        } catch (_: Exception) {
                        }
                        if (currentPlayer == mp) currentPlayer = null
                        mainHandler.post { onFinished() }
                    }
                }

                mediaPlayer.setOnErrorListener { mp, what, extra ->
                    Log.e(TAG, "MediaPlayer error: $what, $extra")
                    audioExecutor.execute {
                        try {
                            mp.release()
                        } catch (_: Exception) {
                        }
                        if (currentPlayer == mp) currentPlayer = null
                        mainHandler.post { onFinished() }
                    }
                    true
                }

                mediaPlayer.prepareAsync()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to play local MP3 file", e)
                val mp = currentPlayer
                audioExecutor.execute {
                    try {
                        mp?.release()
                    } catch (_: Exception) {
                    }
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
