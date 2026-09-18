package com.example.utils

import java.nio.ByteBuffer
import java.nio.ByteOrder

object AudioUtils {
    /**
     * Wrap raw PCM data into a standard WAV format with a 44-byte RIFF header.
     * Required by backend API for reliable ASR processing.
     */
    fun pcmToWav(pcmData: ByteArray, sampleRate: Int = 16000, channels: Int = 1, bitDepth: Int = 16): ByteArray {
        val header = ByteArray(44)
        val totalAudioLen = pcmData.size
        val totalDataLen = totalAudioLen + 36
        val byteRate = sampleRate * channels * bitDepth / 8
        val blockAlign = (channels * bitDepth / 8).toShort()

        // RIFF header
        header[0] = 'R'.code.toByte()
        header[1] = 'I'.code.toByte()
        header[2] = 'F'.code.toByte()
        header[3] = 'F'.code.toByte()
        
        val totalDataLenBuffer = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(totalDataLen)
        System.arraycopy(totalDataLenBuffer.array(), 0, header, 4, 4)

        header[8] = 'W'.code.toByte()
        header[9] = 'A'.code.toByte()
        header[10] = 'V'.code.toByte()
        header[11] = 'E'.code.toByte()

        // fmt chunk
        header[12] = 'f'.code.toByte()
        header[13] = 'm'.code.toByte()
        header[14] = 't'.code.toByte()
        header[15] = ' '.code.toByte()
        header[16] = 16 // Subchunk1Size for PCM
        header[17] = 0
        header[18] = 0
        header[19] = 0
        header[20] = 1 // AudioFormat (1 = PCM)
        header[21] = 0
        header[22] = channels.toByte()
        header[23] = 0
        
        val sampleRateBuffer = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(sampleRate)
        System.arraycopy(sampleRateBuffer.array(), 0, header, 24, 4)
        
        val byteRateBuffer = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(byteRate)
        System.arraycopy(byteRateBuffer.array(), 0, header, 28, 4)

        header[32] = (blockAlign.toInt() and 0xFF).toByte()
        header[33] = ((blockAlign.toInt() shr 8) and 0xFF).toByte()
        header[34] = bitDepth.toByte()
        header[35] = 0

        // data chunk
        header[36] = 'd'.code.toByte()
        header[37] = 'a'.code.toByte()
        header[38] = 't'.code.toByte()
        header[39] = 'a'.code.toByte()
        
        val totalAudioLenBuffer = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(totalAudioLen)
        System.arraycopy(totalAudioLenBuffer.array(), 0, header, 40, 4)

        return header + pcmData
    }
}
