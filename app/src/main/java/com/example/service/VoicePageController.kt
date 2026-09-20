package com.example.service

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.StorageService
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Classroom / studio voice control via Vosk.
 *
 * - COMMAND mode: constrained grammar (翻页/朗读/唤醒等)，命中率高、误触少
 * - FREE mode: open dictation（绘画工坊等需要整句听写时使用）
 *
 * 优化点：语法识别、唤醒后指令窗、能量门限（无 2x 增益）、播报时丢弃音频并 reset。
 */
class VoicePageController(
    private val context: Context,
    private val onTextRecognized: ((String) -> Unit)? = null,
    private val onCommandRecognized: (String) -> Unit
) {
    private val TAG = "VoicePageController"
    private var isRecording = false
    private var recordingThread: Thread? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private val asrExecutor = Executors.newSingleThreadExecutor()

    private var voskModel: Model? = null
    @Volatile private var voskRecognizer: Recognizer? = null
    @Volatile private var isAsrReady = false

    private var audioRecord: AudioRecord? = null
    @Volatile private var isMuted = false

    private var lastTriggerTime = 0L
    private val debounceIntervalMs = 900L

    private val targetSampleRate = 16000
    private var hardwareSampleRate = targetSampleRate

    /** 低于此 RMS 能量的帧不送入 Vosk，减少噪声误识别 */
    private val energyGateRms = 280

    /** 唤醒后允许接受翻页/朗读等指令的时间窗 */
    private val commandWindowMs = 5500L
    @Volatile private var commandWindowUntil = 0L
    /** 是否允许不经唤醒直接说短指令（语法模式下默认开启，课堂更顺手） */
    @Volatile private var allowDirectCommands = true

    private val baseCommandPhrases = listOf(
        "下一页", "下一张", "下页", "继续", "后一页",
        "上一页", "上一张", "上页", "前一页",
        "朗读", "再讲一遍", "读一下", "念一下", "当前页",
        "探奇", "小艾", "小爱", "唤醒",
        "关闭", "退出", "返回",
        "选A", "选B", "选C", "选D",
        "选项A", "选项B", "选项C", "选项D",
        "点赞", "真棒"
    )

    @Volatile private var extraPhrases: List<String> = emptyList()

    private enum class AsrMode { COMMAND, FREE }

    private val asrMode: AsrMode =
        if (onTextRecognized != null) AsrMode.FREE else AsrMode.COMMAND

    init {
        initVosk()
    }

    private fun initVosk() {
        Log.i(TAG, "Initializing Vosk ASR Engine (mode=$asrMode)...")
        StorageService.unpack(
            context,
            "vosk-model-cn",
            "model",
            { model: Model? ->
                voskModel = model
                asrExecutor.execute {
                    rebuildRecognizer("init")
                }
            },
            { e: IOException ->
                Log.e(TAG, "Failed to unpack Vosk model. CHECK IF 'assets/vosk-model-cn' EXISTS!", e)
            }
        )
    }

    /**
     * 互动题等场景可动态追加词表（如选项原文）。
     */
    fun setExtraPhrases(phrases: List<String>) {
        extraPhrases = phrases
            .map { it.replace("\\s+".toRegex(), "").trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        asrExecutor.execute { rebuildRecognizer("extraPhrases") }
    }

    fun setAllowDirectCommands(allow: Boolean) {
        allowDirectCommands = allow
        Log.i(TAG, "allowDirectCommands=$allow")
    }

    private fun buildGrammarJson(): String {
        val arr = JSONArray()
        (baseCommandPhrases + extraPhrases).distinct().forEach { arr.put(it) }
        arr.put("[unk]")
        return arr.toString()
    }

    private fun rebuildRecognizer(reason: String) {
        val model = voskModel ?: return
        try {
            val recognizer = if (asrMode == AsrMode.COMMAND) {
                val grammar = buildGrammarJson()
                Log.i(TAG, "Building grammar recognizer ($reason): $grammar")
                Recognizer(model, targetSampleRate.toFloat(), grammar)
            } else {
                Log.i(TAG, "Building free recognizer ($reason)")
                Recognizer(model, targetSampleRate.toFloat())
            }
            synchronized(this) {
                val oldRecognizer = voskRecognizer
                voskRecognizer = recognizer
                isAsrReady = true
                try {
                    oldRecognizer?.close()
                } catch (_: Exception) {
                }
            }
            Log.i(TAG, "Vosk Recognizer ready (mode=$asrMode, reason=$reason)")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create Vosk Recognizer ($reason)", e)
            // Grammar 失败时回退自由识别，保证仍能听
            if (asrMode == AsrMode.COMMAND) {
                try {
                    val fallback = Recognizer(model, targetSampleRate.toFloat())
                    synchronized(this) {
                        val oldRecognizer = voskRecognizer
                        voskRecognizer = fallback
                        isAsrReady = true
                        try {
                            oldRecognizer?.close()
                        } catch (_: Exception) {
                        }
                    }
                    Log.w(TAG, "Fell back to free recognizer after grammar failure")
                } catch (e2: Exception) {
                    Log.e(TAG, "Fallback recognizer also failed", e2)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startListening() {
        if (isRecording) {
            Log.d(TAG, "Already listening, ignoring start command.")
            return
        }
        isRecording = true
        isMuted = false

        recordingThread = Thread {
            try {
                if (audioRecord == null || audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                    if (ContextCompat.checkSelfPermission(
                            context,
                            android.Manifest.permission.RECORD_AUDIO
                        ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                    ) {
                        Log.e(TAG, "RECORD_AUDIO permission NOT granted")
                        isRecording = false
                        return@Thread
                    }

                    audioRecord?.release()

                    val rates = intArrayOf(44100, 48000, targetSampleRate, 8000)
                    var found = false
                    for (rate in rates) {
                        val minBuf = AudioRecord.getMinBufferSize(
                            rate,
                            AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT
                        )
                        if (minBuf > 0) {
                            try {
                                val recorder = AudioRecord(
                                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                                    rate,
                                    AudioFormat.CHANNEL_IN_MONO,
                                    AudioFormat.ENCODING_PCM_16BIT,
                                    minBuf * 4
                                )
                                if (recorder.state == AudioRecord.STATE_INITIALIZED) {
                                    audioRecord = recorder
                                    hardwareSampleRate = rate
                                    found = true
                                    Log.i(TAG, "AudioRecord initialized at $rate Hz")
                                    break
                                }
                                recorder.release()
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed to init AudioRecord at $rate: ${e.message}")
                            }
                        }
                    }

                    // VOICE_RECOGNITION 不可用时回退 MIC
                    if (!found) {
                        for (rate in rates) {
                            val minBuf = AudioRecord.getMinBufferSize(
                                rate,
                                AudioFormat.CHANNEL_IN_MONO,
                                AudioFormat.ENCODING_PCM_16BIT
                            )
                            if (minBuf <= 0) continue
                            try {
                                val recorder = AudioRecord(
                                    MediaRecorder.AudioSource.MIC,
                                    rate,
                                    AudioFormat.CHANNEL_IN_MONO,
                                    AudioFormat.ENCODING_PCM_16BIT,
                                    minBuf * 4
                                )
                                if (recorder.state == AudioRecord.STATE_INITIALIZED) {
                                    audioRecord = recorder
                                    hardwareSampleRate = rate
                                    found = true
                                    Log.i(TAG, "AudioRecord MIC fallback at $rate Hz")
                                    break
                                }
                                recorder.release()
                            } catch (_: Exception) {
                            }
                        }
                    }

                    if (!found || audioRecord == null) {
                        Log.e(TAG, "Failed to initialize any AudioRecord")
                        isRecording = false
                        return@Thread
                    }
                }

                if (audioRecord?.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    audioRecord?.startRecording()
                }

                Log.i(TAG, "Capture started (hw=$hardwareSampleRate Hz, mode=$asrMode)")

                val bufSize = AudioRecord.getMinBufferSize(
                    hardwareSampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val readBuffer = ShortArray((bufSize / 2).coerceAtLeast(1600))

                while (isRecording && !Thread.currentThread().isInterrupted) {
                    val read = audioRecord?.read(readBuffer, 0, readBuffer.size) ?: 0
                    if (read <= 0) continue

                    if (isMuted) continue

                    val standardShorts = if (hardwareSampleRate == targetSampleRate) {
                        readBuffer.copyOf(read)
                    } else {
                        resamplePcm(readBuffer, read, hardwareSampleRate, targetSampleRate)
                    }

                    val standardBytes = shortsToBytes(standardShorts)
                    val energy = calculateEnergy(standardBytes, standardBytes.size)

                    if (energy < energyGateRms) {
                        continue
                    }

                    processVosk(standardBytes, standardBytes.size)

                    if (System.currentTimeMillis() % 4000 < 40) {
                        Log.d(TAG, "Mic energy=$energy hw=$hardwareSampleRate armed=${isCommandArmed()}")
                    }
                }

                flushFinalResult()
            } catch (e: Exception) {
                Log.e(TAG, "Recording loop error: ${e.message}", e)
            } finally {
                stopAudioInternal()
            }
        }.apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    private fun flushFinalResult() {
        try {
            synchronized(this) {
                voskRecognizer?.finalResult?.let { finalRes ->
                    val text = parseTextFromJson(finalRes)
                    if (text.isNotEmpty()) {
                        Log.i(TAG, "Vosk Final on Stop: \"$text\"")
                        val cmdMatched = onCommandDetected(text)
                        if (!cmdMatched && onTextRecognized != null) {
                            mainHandler.post { onTextRecognized.invoke(text) }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "flushFinalResult failed: ${e.message}")
        }
    }

    private fun shortsToBytes(shorts: ShortArray): ByteArray {
        val bytes = ByteArray(shorts.size * 2)
        for (i in shorts.indices) {
            val s = shorts[i].toInt()
            bytes[i * 2] = (s and 0xFF).toByte()
            bytes[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
        return bytes
    }

    private fun resamplePcm(src: ShortArray, size: Int, fromRate: Int, toRate: Int): ShortArray {
        val ratio = fromRate.toDouble() / toRate.toDouble()
        val outSize = (size / ratio).toInt().coerceAtLeast(1)
        val output = ShortArray(outSize)
        for (i in 0 until outSize) {
            val srcIdx = i * ratio
            val j = srcIdx.toInt()
            val fraction = srcIdx - j
            if (j + 1 < size) {
                output[i] = ((1.0 - fraction) * src[j] + fraction * src[j + 1]).toInt().toShort()
            } else if (j < size) {
                output[i] = src[j]
            }
        }
        return output
    }

    private fun stopAudioInternal() {
        try {
            if (audioRecord?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                audioRecord?.stop()
            }
            audioRecord?.release()
            audioRecord = null
            Log.i(TAG, "AudioRecord released safely.")
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing AudioRecord", e)
        }
    }

    private fun calculateEnergy(buffer: ByteArray, size: Int): Int {
        if (size < 2) return 0
        var sum = 0.0
        var count = 0
        var i = 0
        while (i < size - 1) {
            var sample = (buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)
            if (sample >= 32768) sample -= 65536
            sum += sample.toDouble() * sample.toDouble()
            count++
            i += 2
        }
        if (count == 0) return 0
        return Math.sqrt(sum / count).toInt()
    }

    private fun processVosk(buffer: ByteArray, size: Int) {
        if (!isAsrReady) return

        try {
            synchronized(this) {
                val recognizer = voskRecognizer ?: return
                if (recognizer.acceptWaveForm(buffer, size)) {
                    val text = parseTextFromJson(recognizer.result)
                    if (text.isNotEmpty()) {
                        Log.i(TAG, "Vosk Final: \"$text\"")
                        val cmdMatched = onCommandDetected(text)
                        if (!cmdMatched && onTextRecognized != null) {
                            mainHandler.post { onTextRecognized.invoke(text) }
                        }
                    }
                } else if (asrMode == AsrMode.COMMAND) {
                    // 语法模式下 partial 已足够短，可提前命中翻页类指令
                    val partialText = parseTextFromJson(recognizer.partialResult)
                    if (partialText.isNotEmpty() && isFastCommandPhrase(partialText)) {
                        Log.i(TAG, "Vosk Partial Match: \"$partialText\"")
                        if (onCommandDetected(partialText)) {
                            recognizer.reset()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "processVosk error: ${e.message}")
        }
    }

    private fun isFastCommandPhrase(text: String): Boolean {
        val t = text.replace("\\s+".toRegex(), "")
        return t.contains("下一页") || t.contains("下一张") ||
            t.contains("上一页") || t.contains("上一张") ||
            t.contains("退出") || t.contains("关闭")
    }

    private fun parseTextFromJson(json: String): String {
        return try {
            val obj = JSONObject(json)
            obj.optString("text", obj.optString("partial", "")).trim()
        } catch (_: Exception) {
            ""
        }
    }

    private fun isCommandArmed(): Boolean {
        return allowDirectCommands || System.currentTimeMillis() < commandWindowUntil
    }

    private fun armCommandWindow() {
        commandWindowUntil = System.currentTimeMillis() + commandWindowMs
        Log.i(TAG, "Command window armed for ${commandWindowMs}ms")
    }

    fun onCommandDetected(rawText: String): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastTriggerTime < debounceIntervalMs) return false

        val cleanText = rawText
            .replace("\\s+".toRegex(), "")
            .replace("[^\\u4e00-\\u9fa5a-zA-Z0-9]".toRegex(), "")
            .lowercase()

        if (cleanText.isEmpty() || cleanText == "unk") return false

        Log.i(TAG, "ASR Result: '$cleanText' (Raw: '$rawText') armed=${isCommandArmed()}")

        // 唤醒词：打开指令窗 + 回调 WAKE
        val isWake = cleanText.contains("探奇") ||
            cleanText.contains("小艾") ||
            cleanText.contains("小爱") ||
            cleanText.contains("小ai") ||
            cleanText.contains("小i") ||
            cleanText.contains("唤醒")

        if (isWake) {
            armCommandWindow()
            lastTriggerTime = now
            Log.i(TAG, "Command MATCHED: WAKE")
            mainHandler.post { onCommandRecognized("WAKE") }
            return true
        }

        if (asrMode == AsrMode.COMMAND && !isCommandArmed()) {
            Log.d(TAG, "Ignoring non-wake phrase outside command window: $cleanText")
            return false
        }

        val cmd = when {
            cleanText.contains("下一页") || cleanText.contains("下一张") ||
                cleanText.contains("下页") || cleanText.contains("继续") ||
                cleanText.contains("后一页") -> "NEXT"

            cleanText.contains("上一页") || cleanText.contains("上一张") ||
                cleanText.contains("上页") || cleanText.contains("前一页") -> "PREV"

            cleanText.contains("朗读") || cleanText.contains("再讲一遍") ||
                cleanText.contains("读一下") || cleanText.contains("念一下") ||
                cleanText.contains("当前页") -> "READ"

            cleanText.contains("关闭") || cleanText.contains("退出") -> "CLOSE"

            // 「返回」在课件里更接近上一页；绘画工坊仍可通过 CLOSE 退出
            cleanText.contains("返回") -> if (asrMode == AsrMode.FREE) "CLOSE" else "PREV"

            cleanText.contains("选a") || cleanText.contains("选项a") -> "SELECT_A"
            cleanText.contains("选b") || cleanText.contains("选项b") -> "SELECT_B"
            cleanText.contains("选c") || cleanText.contains("选项c") -> "SELECT_C"
            cleanText.contains("选d") || cleanText.contains("选项d") -> "SELECT_D"

            cleanText.contains("点赞") || cleanText.contains("真棒") -> "PRAISE"

            else -> matchExtraPhraseCommand(cleanText)
        }

        return if (cmd != null) {
            lastTriggerTime = now
            Log.i(TAG, "Command MATCHED: $cmd")
            mainHandler.post { onCommandRecognized(cmd) }
            true
        } else {
            false
        }
    }

    private fun matchExtraPhraseCommand(cleanText: String): String? {
        extraPhrases.forEachIndexed { index, phrase ->
            val p = phrase.replace("\\s+".toRegex(), "").lowercase()
            if (p.isNotEmpty() && cleanText.contains(p)) {
                return when (index) {
                    0 -> "SELECT_A"
                    1 -> "SELECT_B"
                    2 -> "SELECT_C"
                    3 -> "SELECT_D"
                    else -> null
                }
            }
        }
        return null
    }

    fun stopListening() {
        isRecording = false
        recordingThread?.interrupt()
        recordingThread = null
        commandWindowUntil = 0L
    }

    /**
     * TTS / 讲解播报期间调用：丢弃音频并 reset，避免回声误触。
     * 比 stopListening 更快恢复，无需重建 AudioRecord。
     */
    fun setMute(muted: Boolean) {
        this.isMuted = muted
        if (muted) {
            Log.d(TAG, "ASR muted (drop frames + reset)")
            synchronized(this) {
                try {
                    voskRecognizer?.reset()
                } catch (_: Exception) {
                }
            }
        } else {
            Log.d(TAG, "ASR unmuted")
            synchronized(this) {
                try {
                    voskRecognizer?.reset()
                } catch (_: Exception) {
                }
            }
        }
    }

    fun release() {
        stopListening()
        asrExecutor.shutdown()
        synchronized(this) {
            isAsrReady = false
            try {
                voskRecognizer?.close()
            } catch (_: Exception) {
            }
            voskRecognizer = null
            try {
                voskModel?.close()
            } catch (_: Exception) {
            }
            voskModel = null
        }
    }
}
