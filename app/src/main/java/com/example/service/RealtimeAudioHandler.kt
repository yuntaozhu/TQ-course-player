package com.example.service

import android.annotation.SuppressLint
import android.media.*
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * RealtimeAudioHandler manages AudioRecord (Capture) and AudioTrack (Playback).
 * Features: Self-Healing Audio Source Fallback (MIC -> CAMCORDER -> DEFAULT) 
 * to bypass GSA mic locks, software resampling, 20ms paced streaming,
 * separate capture/playback sample rates, and high-performance primitive ring buffer to eliminate GC allocations.
 */
class RealtimeAudioHandler(
    private val captureSampleRate: Int = 16000,
    private val playbackSampleRate: Int = 24000,
    @Suppress("UNUSED_PARAMETER") private val targetSampleRate: Int = 16000,
    private val onAudioCaptured: (ByteArray) -> Unit
) {
    private val TAG = "RealtimeAudioHandler"
    private val mainHandler = Handler(Looper.getMainLooper())

    // Audio Source Candidates for Self-Healing
    private val sourceCandidates = intArrayOf(
        MediaRecorder.AudioSource.MIC,
        MediaRecorder.AudioSource.CAMCORDER,
        MediaRecorder.AudioSource.DEFAULT
    )
    private var currentSourceIndex = 0
    
    // Recording
    private var audioRecord: AudioRecord? = null
    @Volatile private var isRecording = false
    private var recordingThread: Thread? = null
    private var hardwareSampleRate = captureSampleRate

    // High-performance primitive ring buffer (no boxing, no object allocations)
    private val captureBuffer = PrimitiveRingBuffer(1024 * 128)
    private var pacingExecutor: ScheduledExecutorService? = null
    private var lastEnergyLogTime = 0L
    private var recordingStartTime = 0L

    // Playback
    private var audioTrack: AudioTrack? = null
    private var isPlaying = false
    private val playbackQueue = LinkedBlockingQueue<ByteArray>()
    private var playbackThread: Thread? = null

    @SuppressLint("MissingPermission")
    fun startRecording() {
        if (isRecording) return
        startRecordingInternal(sourceCandidates[currentSourceIndex])
    }

    @SuppressLint("MissingPermission")
    private fun startRecordingInternal(source: Int) {
        // 1. Defensive hardware initialization at specified audio source
        val rates = intArrayOf(44100, 48000, captureSampleRate, 8000)
        var found = false
        for (rate in rates) {
            val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf > 0) {
                try {
                    val recorder = AudioRecord(
                        source,
                        rate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf * 4
                    )
                    if (recorder.state == AudioRecord.STATE_INITIALIZED) {
                        audioRecord = recorder
                        hardwareSampleRate = rate
                        found = true
                        Log.i(TAG, "AudioRecord initialized using source $source at hardware rate: $rate Hz")
                        break
                    }
                    recorder.release()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to init AudioRecord at source $source, rate $rate: ${e.message}")
                }
            }
        }

        if (!found || audioRecord == null) {
            Log.e(TAG, "Failed to initialize AudioRecord with source $source. Trying fallback...")
            fallbackToNextSource()
            return
        }

        isRecording = true
        recordingStartTime = System.currentTimeMillis()
        captureBuffer.clear()
        audioRecord?.startRecording()

        // 2. Start Pacing Engine (20ms fixed interval)
        pacingExecutor = Executors.newSingleThreadScheduledExecutor()
        pacingExecutor?.scheduleWithFixedDelay({
            if (isRecording) {
                val frameSize = (captureSampleRate * 2 * 0.02).toInt() // 640 bytes for 16k 16bit
                val frame = ByteArray(frameSize)
                val bytesRead = captureBuffer.read(frame, frameSize)
                if (bytesRead > 0) {
                    onAudioCaptured(frame)
                }
            }
        }, 0, 20, TimeUnit.MILLISECONDS)

        // 3. Audio Capture, Energy Detection & Resampling Thread
        recordingThread = Thread {
            val bufSize = AudioRecord.getMinBufferSize(hardwareSampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val readBuffer = ShortArray(bufSize / 2)
            
            var consecutiveZeroFrames = 0
            var framesChecked = 0
            
            while (isRecording) {
                val read = audioRecord?.read(readBuffer, 0, readBuffer.size) ?: 0
                if (read <= 0) {
                    try {
                        Thread.sleep(10)
                    } catch (_: InterruptedException) {}
                    continue
                }

                val energy = calculateEnergy(readBuffer, read)
                
                // Self-healing silent stream checking
                framesChecked++
                if (energy == 0) {
                    consecutiveZeroFrames++
                } else {
                    consecutiveZeroFrames = 0
                }

                // If we have been recording for at least 2.5 seconds, and ALL frames read were silent (consecutiveZeroFrames == framesChecked),
                // trigger self-healing to cycle the audio source.
                val elapsed = System.currentTimeMillis() - recordingStartTime
                if (elapsed >= 2500 && consecutiveZeroFrames >= framesChecked) {
                    Log.w(TAG, "Audio Source $source returned constant silence for ${elapsed}ms. Activating self-healing...")
                    mainHandler.post {
                        fallbackToNextSource()
                    }
                    break
                }

                // Reset counters occasionally to prevent overflow on long-running quiet sessions
                if (framesChecked >= 300) {
                    framesChecked = 0
                    consecutiveZeroFrames = 0
                }

                // Periodic energy log for diagnostics
                val now = System.currentTimeMillis()
                if (now - lastEnergyLogTime >= 3000) {
                    lastEnergyLogTime = now
                    Log.d(TAG, "Mic Capture Energy: $energy (Source: $source, Rate: $hardwareSampleRate Hz)")
                }

                if (hardwareSampleRate == captureSampleRate) {
                    pushToCaptureBuffer(readBuffer, read)
                } else {
                    // Implement in-memory linear interpolation / SW resampler to downsample PCM from hardware rate (e.g. 44100 Hz) to target 16000 Hz
                    val resampled = resamplePcm(readBuffer, read, hardwareSampleRate, captureSampleRate)
                    pushToCaptureBuffer(resampled, resampled.size)
                }
            }
        }.apply { 
            name = "AudioCaptureThread"
            priority = Thread.MAX_PRIORITY 
            start() 
        }
    }

    private fun fallbackToNextSource() {
        if (!isRecording && audioRecord == null) return
        
        // Stop current recording safely without resetting the main target state
        isRecording = false
        pacingExecutor?.shutdownNow()
        pacingExecutor = null
        recordingThread?.interrupt()
        recordingThread = null
        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (_: Exception) {}
        audioRecord = null
        captureBuffer.clear()

        // Cycle index and start again
        currentSourceIndex = (currentSourceIndex + 1) % sourceCandidates.size
        val nextSource = sourceCandidates[currentSourceIndex]
        Log.w(TAG, "Self-Healing: Cycling to next audio source candidate: $nextSource")
        
        startRecordingInternal(nextSource)
    }

    private fun pushToCaptureBuffer(data: ShortArray, size: Int) {
        captureBuffer.write(data, size)
    }

    private fun calculateEnergy(buffer: ShortArray, size: Int): Int {
        var sum = 0.0
        for (i in 0 until size) {
            val sample = buffer[i]
            sum += sample.toDouble() * sample.toDouble()
        }
        return Math.sqrt(sum / size).toInt()
    }

    /**
     * Simple linear resampling for PCM 16bit.
     */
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

    fun stopRecording() {
        isRecording = false
        pacingExecutor?.shutdownNow()
        pacingExecutor = null
        recordingThread?.interrupt()
        recordingThread = null
        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping AudioRecord", e)
        }
        audioRecord = null
        captureBuffer.clear()
        currentSourceIndex = 0 // Reset to primary (MIC) for the next trigger
    }

    fun startPlayback() {
        if (isPlaying) return
        
        val channelConfig = AudioFormat.CHANNEL_OUT_MONO
        val audioFormat = AudioFormat.ENCODING_PCM_16BIT
        val minBufferSize = AudioTrack.getMinBufferSize(playbackSampleRate, channelConfig, audioFormat)

        audioTrack = AudioTrack(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
            AudioFormat.Builder()
                .setEncoding(audioFormat)
                .setSampleRate(playbackSampleRate)
                .setChannelMask(channelConfig)
                .build(),
            minBufferSize.coerceAtLeast(1024 * 16),
            AudioTrack.MODE_STREAM,
            AudioManager.AUDIO_SESSION_ID_GENERATE
        )

        if (audioTrack?.state != AudioTrack.STATE_INITIALIZED) {
            Log.e(TAG, "AudioTrack failed to initialize")
            return
        }

        isPlaying = true
        audioTrack?.play()

        playbackThread = Thread {
            var isPreRolling = true
            val preRollBuffer = mutableListOf<ByteArray>()
            val targetPreRoll = 3 // Buffer 3 packets (approx 150ms) before starting playback
            
            while (isPlaying) {
                try {
                    val pcmData = playbackQueue.take()
                    
                    if (isPreRolling) {
                        preRollBuffer.add(pcmData)
                        if (preRollBuffer.size >= targetPreRoll) {
                            isPreRolling = false
                            for (chunk in preRollBuffer) {
                                audioTrack?.write(chunk, 0, chunk.size)
                            }
                            preRollBuffer.clear()
                        }
                    } else {
                        audioTrack?.write(pcmData, 0, pcmData.size)
                        // If queue is completely exhausted, re-enable pre-rolling smoothly
                        if (playbackQueue.isEmpty()) {
                            isPreRolling = true
                        }
                    }
                } catch (e: InterruptedException) {
                    break
                }
            }
        }.apply { 
            name = "AudioPlaybackThread"
            start() 
        }
        
        Log.i(TAG, "Playback started at $playbackSampleRate Hz")
    }

    fun stopPlayback() {
        isPlaying = false
        playbackThread?.interrupt()
        playbackThread = null
        playbackQueue.clear()
        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping AudioTrack", e)
        }
        audioTrack = null
    }

    fun queueAudio(pcmData: ByteArray) {
        playbackQueue.offer(pcmData)
    }

    /**
     * Circular ring buffer designed specifically for primitive Short/Byte conversions.
     * Prevents object allocations and GC thrashing.
     */
    private class PrimitiveRingBuffer(capacity: Int) {
        private val data = ByteArray(capacity)
        private var head = 0
        private var tail = 0
        private var size = 0

        @Synchronized
        fun write(buffer: ShortArray, length: Int) {
            for (i in 0 until length) {
                val s = buffer[i]
                if (size >= data.size - 2) {
                    // Buffer overflow - drop oldest data (2 bytes) to make room
                    head = (head + 2) % data.size
                    size -= 2
                }
                data[tail] = (s.toInt() and 0xFF).toByte()
                tail = (tail + 1) % data.size
                data[tail] = ((s.toInt() shr 8) and 0xFF).toByte()
                tail = (tail + 1) % data.size
                size += 2
            }
        }

        @Synchronized
        fun read(output: ByteArray, length: Int): Int {
            val toRead = Math.min(length, size)
            for (i in 0 until toRead) {
                output[i] = data[head]
                head = (head + 1) % data.size
                size--
            }
            return toRead
        }

        @Synchronized
        fun clear() {
            head = 0
            tail = 0
            size = 0
        }
    }
}
