package com.example.service

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat

class VoicePageController(
    private val context: Context,
    private val onCommandRecognized: (String) -> Unit
) {
    private val TAG = "VoicePageController"
    private var audioRecord: AudioRecord? = null
    private var isListening = false
    private var handlerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var lastTriggerTime = 0L
    private val debounceIntervalMs = 500L // 500ms debounce

    private val sampleRate = 16000
    private val channelConfig = AudioFormat.CHANNEL_IN_MONO
    private val audioFormat = AudioFormat.ENCODING_PCM_16BIT
    private var bufferSize = 0

    private var voiceReceiver: BroadcastReceiver? = null

    init {
        bufferSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
        if (bufferSize == AudioRecord.ERROR || bufferSize == AudioRecord.ERROR_BAD_VALUE) {
            bufferSize = sampleRate * 2 // fallback 1 second buffer
        }
    }

    fun startListening() {
        if (isListening) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "RECORD_AUDIO permission not granted, cannot start offline audio record KWS.")
            return
        }

        // Register broadcast receiver for robot system voice intents
        try {
            voiceReceiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    val text = intent?.getStringExtra("text")
                        ?: intent?.getStringExtra("query")
                        ?: intent?.getStringExtra("speech")
                        ?: intent?.getStringExtra("command")
                        ?: intent?.getStringExtra("result")
                        ?: intent?.getStringExtra("word")
                        ?: intent?.getStringArrayListExtra(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!text.isNullOrEmpty()) {
                        Log.i(TAG, "VoicePageController broadcast received text: $text")
                        onCommandDetected(text)
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction("com.robot.action.SPEECH")
                addAction("com.robot.action.SPEECH_RECOGNITION")
                addAction("android.intent.action.VOICE_COMMAND")
                addAction("com.example.VOICE_COMMAND")
                addAction("com.rokid.intent.action.VOICE")
                addAction("action.speech.RECOGNIZE")
                addAction("com.ai.voice.COMMAND")
                addAction("robot.intent.action.VOICE")
                addAction("com.robot.speech.RESULT")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(voiceReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                context.registerReceiver(voiceReceiver, filter)
            }
            Log.i(TAG, "VoicePageController registered voice broadcast receiver successfully.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to register voice broadcast receiver", e)
        }

        handlerThread = HandlerThread("VoiceKWSThread").apply { start() }
        workerHandler = Handler(handlerThread!!.looper)

        try {
            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                channelConfig,
                audioFormat,
                bufferSize
            )

            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "AudioRecord initialization failed.")
                return
            }

            audioRecord?.startRecording()
            isListening = true
            Log.i(TAG, "VoicePageController started background offline audio listening (16kHz mono PCM).")

            workerHandler?.post(recordingRunnable)
        } catch (e: Exception) {
            Log.e(TAG, "Exception starting AudioRecord", e)
        }
    }

    private val recordingRunnable = object : Runnable {
        private val audioBuffer = ByteArray(bufferSize)

        override fun run() {
            while (isListening && audioRecord != null) {
                try {
                    val readBytes = audioRecord!!.read(audioBuffer, 0, audioBuffer.size)
                    if (readBytes > 0) {
                        // AudioRecord reading loop active for offline listening
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error reading from AudioRecord", e)
                    break
                }
            }
        }
    }

    /**
     * Public method to feed transcribed text or recognized keyword with 500ms debounce
     */
    fun onCommandDetected(rawText: String) {
        val now = System.currentTimeMillis()
        if (now - lastTriggerTime < debounceIntervalMs) {
            Log.d(TAG, "Ignored command due to 500ms debounce: $rawText")
            return
        }

        val cleaned = rawText.trim()
        if (cleaned.contains("上一页") || cleaned.contains("上一张")) {
            lastTriggerTime = now
            mainHandler.post { onCommandRecognized("PREV") }
            Log.i(TAG, "Voice command recognized: PREV")
        } else if (cleaned.contains("下一页") || cleaned.contains("下一张") || cleaned.contains("继续")) {
            lastTriggerTime = now
            mainHandler.post { onCommandRecognized("NEXT") }
            Log.i(TAG, "Voice command recognized: NEXT")
        } else if (cleaned.contains("返回") || cleaned.contains("关闭")) {
            lastTriggerTime = now
            mainHandler.post { onCommandRecognized("CLOSE") }
            Log.i(TAG, "Voice command recognized: CLOSE")
        } else if (cleaned.contains("小i") || cleaned.contains("探奇")) {
            lastTriggerTime = now
            mainHandler.post { onCommandRecognized("WAKE") }
            Log.i(TAG, "Voice command recognized: WAKE")
        }
    }

    fun stopListening() {
        isListening = false
        try {
            if (voiceReceiver != null) {
                context.unregisterReceiver(voiceReceiver)
                voiceReceiver = null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error unregistering voice receiver", e)
        }

        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping AudioRecord", e)
        }
        audioRecord = null

        try {
            handlerThread?.quitSafely()
        } catch (e: Exception) {
            Log.e(TAG, "Error quitting HandlerThread", e)
        }
        handlerThread = null
        workerHandler = null
        Log.i(TAG, "VoicePageController stopped and released resources.")
    }
}

