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
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.StorageService
import java.io.IOException

/**
 * VoicePageController handles command routing using manual AudioRecord capture and Vosk ASR.
 * Enhanced with dynamic hardware sample rate detection and in-memory software resampling to bypass RK3288 16kHz capture bugs.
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

    private var voskModel: Model? = null
    @Volatile private var voskRecognizer: Recognizer? = null
    @Volatile private var isAsrReady = false

    private var audioRecord: AudioRecord? = null
    private var isMuted = false

    private var lastTriggerTime = 0L
    private val debounceIntervalMs = 1000L

    // Vosk Target Configuration (16kHz Mono)
    private val targetSampleRate = 16000
    private var hardwareSampleRate = targetSampleRate

    init {
        initVosk()
    }

    private fun initVosk() {
        Log.i(TAG, "Initializing Vosk ASR Engine...")
        StorageService.unpack(context, "vosk-model-cn", "model",
            { model: Model? ->
                voskModel = model
                Thread {
                    try {
                        val recognizer = Recognizer(model, 16000.0f)
                        synchronized(this) {
                            voskRecognizer = recognizer
                            isAsrReady = true
                        }
                        Log.i(TAG, "Vosk ASR Model loaded successfully (Free Recognition Mode) on background thread.")
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to create Vosk Recognizer on background thread", e)
                    }
                }.start()
            },
            { e: IOException ->
                Log.e(TAG, "Failed to unpack Vosk model. CHECK IF 'assets/vosk-model-cn' EXISTS!", e)
            }
        )
    }

    @SuppressLint("MissingPermission")
    fun startListening() {
        if (isRecording) {
            Log.d(TAG, "Already listening, ignoring start command.")
            return
        }
        isRecording = true
        
        recordingThread = Thread {
            try {
                // Initialize AudioRecord defensively by checking hardware compatible rates first
                if (audioRecord == null || audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                    if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        Log.e(TAG, "RECORD_AUDIO permission NOT granted")
                        isRecording = false
                        return@Thread
                    }

                    audioRecord?.release()
                    
                    val rates = intArrayOf(44100, 48000, targetSampleRate, 8000)
                    var found = false
                    for (rate in rates) {
                        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                        if (minBuf > 0) {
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
                                    Log.i(TAG, "VoicePageController AudioRecord initialized at hardware rate: $rate Hz")
                                    break
                                }
                                recorder.release()
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed to init AudioRecord at rate $rate: ${e.message}")
                            }
                        }
                    }

                    if (!found || audioRecord == null) {
                        Log.e(TAG, "Failed to initialize any AudioRecord for VoicePageController")
                        isRecording = false
                        return@Thread
                    }
                }

                if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                    Log.e(TAG, "AudioRecord failed to initialize")
                    isRecording = false
                    return@Thread
                }

                if (audioRecord?.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    audioRecord?.startRecording()
                }
                
                Log.i(TAG, "VoicePageController capture started (Hardware rate: $hardwareSampleRate Hz)")

                val bufSize = AudioRecord.getMinBufferSize(hardwareSampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val readBuffer = ShortArray(bufSize / 2)
                
                while (isRecording && !Thread.currentThread().isInterrupted) {
                    val read = audioRecord?.read(readBuffer, 0, readBuffer.size) ?: 0
                    if (read > 0) {
                        // 1. Process Resampling and obtain standard 16kHz PCM
                        val standardShorts = if (hardwareSampleRate == targetSampleRate) {
                            readBuffer.copyOf(read)
                        } else {
                            resamplePcm(readBuffer, read, hardwareSampleRate, targetSampleRate)
                        }

                        // 2. Convert standard Shorts to standard Bytes for Vosk
                        val standardBytes = ByteArray(standardShorts.size * 2)
                        for (i in standardShorts.indices) {
                            val s = standardShorts[i]
                            standardBytes[i * 2] = (s.toInt() and 0xFF).toByte()
                            standardBytes[i * 2 + 1] = ((s.toInt() shr 8) and 0xFF).toByte()
                        }

                        // 3. Software Gain Boost (2.0x) on standard Bytes
                        applyPcmGain(standardBytes, standardBytes.size, 2.0f)
                        
                        // 4. Feed to Vosk if not muted
                        if (!isMuted) {
                            processVosk(standardBytes, standardBytes.size)
                        }
                        
                        // 5. Periodic energy log for diagnostics
                        if (System.currentTimeMillis() % 3000 < 50) {
                            val energy = calculateEnergy(standardBytes, standardBytes.size)
                            Log.d(TAG, "Vosk Mic Energy: $energy (Hardware Rate: $hardwareSampleRate Hz)")
                        }
                    }
                }
                
                // Fetch the remaining ASR text upon exiting loop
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

    private fun resamplePcm(src: ShortArray, size: Int, fromRate: Int, toRate: Int): ShortArray {
        val ratio = fromRate.toDouble() / toRate.toDouble()
        val outSize = (size / ratio).toInt()
        val output = ShortArray(outSize)
        for (i in 0 until outSize) {
            val srcIdx = i * ratio
            val j = srcIdx.toInt()
            val fraction = srcIdx - j
            if (j + 1 < size) {
                output[i] = ((1.0 - fraction) * src[j] + fraction * src[j + 1]).toInt().toShort()
            } else {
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

    private fun applyPcmGain(pcmBuffer: ByteArray, bytesRead: Int, gain: Float) {
        var i = 0
        while (i < bytesRead - 1) {
            var sample = (pcmBuffer[i].toInt() and 0xFF) or (pcmBuffer[i + 1].toInt() shl 8)
            if (sample >= 32768) sample -= 65536
            
            var boosted = (sample * gain).toInt()
            if (boosted > 32767) boosted = 32767
            if (boosted < -32768) boosted = -32768
            
            pcmBuffer[i] = (boosted and 0xFF).toByte()
            pcmBuffer[i + 1] = ((boosted shr 8) and 0xFF).toByte()
            i += 2
        }
    }

    private fun calculateEnergy(buffer: ByteArray, size: Int): Int {
        var sum = 0.0
        var i = 0
        while (i < size - 1) {
            var sample = (buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)
            if (sample >= 32768) sample -= 65536
            sum += sample.toDouble() * sample.toDouble()
            i += 2
        }
        return Math.sqrt(sum / (size / 2)).toInt()
    }

    private fun processVosk(buffer: ByteArray, size: Int) {
        val recognizer = voskRecognizer ?: return
        if (!isAsrReady) return

        if (recognizer.acceptWaveForm(buffer, size)) {
            val text = parseTextFromJson(recognizer.result)
            if (text.isNotEmpty()) {
                Log.i(TAG, "Vosk Final: \"$text\"")
                val cmdMatched = onCommandDetected(text)
                if (!cmdMatched && onTextRecognized != null) {
                    mainHandler.post { onTextRecognized.invoke(text) }
                }
            }
        } else {
            val partialText = parseTextFromJson(recognizer.partialResult)
            if (partialText.isNotEmpty()) {
                if (partialText.contains("下一页") || partialText.contains("上一页") || 
                    partialText.contains("返回") || partialText.contains("退出")) {
                    Log.i(TAG, "Vosk Partial Match: \"$partialText\"")
                    onCommandDetected(partialText)
                    recognizer.reset()
                }
            }
        }
    }

    private fun parseTextFromJson(json: String): String {
        return try {
            val obj = JSONObject(json)
            obj.optString("text", obj.optString("partial", ""))
        } catch (e: Exception) {
            ""
        }
    }

    private var recentTextBuffer = ""
    private var lastTextTime = 0L

    fun onCommandDetected(rawText: String): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastTriggerTime < debounceIntervalMs) return false

        val cleanText = rawText.replace("\\s+".toRegex(), "")
                               .replace("[^\\u4e00-\\u9fa5a-zA-Z0-9]".toRegex(), "")
                               .lowercase()
        
        if (cleanText.isEmpty()) return false

        if (now - lastTextTime < 800) {
            recentTextBuffer += cleanText
        } else {
            recentTextBuffer = cleanText
        }
        lastTextTime = now

        Log.i(TAG, "ASR Result: '$cleanText', Combined Buffer: '$recentTextBuffer' (Raw: '$rawText')")

        val target = recentTextBuffer
        val cmd = when {
            target.contains("下一页") || target.contains("下一张") || 
            target.contains("下页") || target.contains("继续") ||
            target.contains("后一页") -> "NEXT"

            target.contains("上一页") || target.contains("上一张") || 
            target.contains("上页") || target.contains("返回") ||
            target.contains("前一页") || target.contains("上衣") ||
            target.contains("一夜") || target.contains("少爷") -> "PREV"

            target.contains("朗读") || target.contains("读一") || 
            target.contains("念一") || target.contains("当前页") ||
            target.contains("读下") || target.contains("贩毒") ||
            target.contains("狼毒") || target.contains("感情说") -> "READ"

            target.contains("探奇") || target.contains("小i") || 
            target.contains("小ai") || target.contains("唤醒") -> "WAKE"

            target.contains("关闭") || target.contains("退出") -> "CLOSE"
            else -> null
        }

        return if (cmd != null) {
            lastTriggerTime = now
            recentTextBuffer = ""
            Log.i(TAG, "Command MATCHED: $cmd")
            mainHandler.post { onCommandRecognized(cmd) }
            true
        } else {
            false
        }
    }

    fun stopListening() {
        isRecording = false
        recordingThread?.interrupt()
        recordingThread = null
    }

    fun setMute(muted: Boolean) {
        this.isMuted = muted
        if (muted) {
            Log.d(TAG, "ASR Muted (Suppression Active)")
        } else {
            Log.d(TAG, "ASR Unmuted")
            recentTextBuffer = ""
        }
    }
}
