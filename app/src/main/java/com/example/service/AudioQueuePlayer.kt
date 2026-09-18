package com.example.service

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Base64
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.LinkedBlockingQueue

class AudioQueuePlayer(private val context: Context) {
    private val TAG = "AudioQueuePlayer"
    private val audioQueue = LinkedBlockingQueue<File>()
    private var mediaPlayer: MediaPlayer? = null
    private var isPlaying = false

    fun queueAudio(base64Data: String) {
        try {
            val audioBytes = Base64.decode(base64Data, Base64.DEFAULT)
            val tempFile = File.createTempFile("sse_audio_", ".mp3", context.cacheDir)
            FileOutputStream(tempFile).use { it.write(audioBytes) }
            audioQueue.put(tempFile)
            
            if (!isPlaying) {
                playNext()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to queue audio", e)
        }
    }

    private fun playNext() {
        val nextFile = audioQueue.poll()
        if (nextFile == null) {
            isPlaying = false
            return
        }

        isPlaying = true
        mediaPlayer?.release()
        
        mediaPlayer = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            setDataSource(nextFile.absolutePath)
            setOnPreparedListener { start() }
            setOnCompletionListener {
                nextFile.delete()
                playNext()
            }
            setOnErrorListener { _, _, _ ->
                nextFile.delete()
                playNext()
                true
            }
            prepareAsync()
        }
    }

    fun stopAndClear() {
        audioQueue.clear()
        mediaPlayer?.stop()
        mediaPlayer?.release()
        mediaPlayer = null
        isPlaying = false
    }
}
