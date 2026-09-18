package com.example.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.service.AiApiResponse
import com.example.service.AiDrawingApiService
import com.example.service.AiAction
import com.example.service.AudioQueuePlayer
import com.example.service.SseChatListener
import com.example.service.RobotHardwareManager
import com.example.service.ThermalPrinterManager
import okhttp3.sse.EventSource
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import java.io.File
import java.io.FileOutputStream

data class DrawingChatMessage(
    val sender: String, // "child" or "robot"
    val text: String,
    val drawingBitmap: Bitmap? = null,
    val drawingImageUrl: String? = null,
    val drawingPrompt: String? = null,
    val jobId: String? = null
)

@Composable
fun TanqiDrawingStudioDialog(
    onDismiss: () -> Unit,
    onOpenPrinterConfig: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val printerState by ThermalPrinterManager.connectionState.collectAsState()
    val connectedDeviceName by ThermalPrinterManager.connectedDeviceName.collectAsState()

    var messages by remember {
        mutableStateOf(
            listOf(
                DrawingChatMessage(
                    sender = "robot",
                    text = "你好呀！我是探奇小画师 🎨！快对我说你想画什么吧（例如：“画一只可爱的小企鹅”），我画好后还可以为你打印出来哦！"
                )
            )
        )
    }

    var textInput by remember { mutableStateOf("") }
    var isRecording by remember { mutableStateOf(false) }
    var isProcessing by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }

    val audioQueuePlayer = remember { AudioQueuePlayer(context) }
    var currentSseSource: EventSource? by remember { mutableStateOf(null) }

    // Audio recording state
    var audioRecord: AudioRecord? by remember { mutableStateOf(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (!isGranted) {
            Toast.makeText(context, "请授予麦克风权限以使用语音绘图对话", Toast.LENGTH_SHORT).show()
        }
    }

    val performSseChat: (startStream: (SseChatListener) -> EventSource) -> Unit = { startStream ->
        val robotMsgId = messages.size
        messages = messages + DrawingChatMessage("robot", "")
        
        coroutineScope.launch {
            val watchdog = launch {
                delay(30000) // Slightly longer to allow for drawing
                if (isProcessing) {
                    currentSseSource?.cancel()
                    isProcessing = false
                    statusText = ""
                    val updatedList = messages.toMutableList()
                    if (updatedList.size > robotMsgId) {
                         updatedList[robotMsgId] = updatedList[robotMsgId].copy(text = "哎呀，探奇网络有点卡顿，请再试一次吧！")
                         messages = updatedList
                    }
                }
            }

            currentSseSource = startStream(object : SseChatListener {
                override fun onText(delta: String) {
                    coroutineScope.launch(Dispatchers.Main) {
                        val updatedList = messages.toMutableList()
                        if (updatedList.size > robotMsgId) {
                            val current = updatedList[robotMsgId]
                            updatedList[robotMsgId] = current.copy(text = current.text + delta)
                            messages = updatedList
                        }
                    }
                }

                override fun onAudio(base64: String) {
                    audioQueuePlayer.queueAudio(base64)
                }

                override fun onAction(action: AiAction) {
                    coroutineScope.launch(Dispatchers.Main) {
                        val updatedList = messages.toMutableList()
                        if (updatedList.size > robotMsgId) {
                            val current = updatedList[robotMsgId]
                            var updated = current.copy(
                                drawingPrompt = action.prompt,
                                jobId = action.jobId,
                                drawingImageUrl = action.imageUrl
                            )
                            
                            // Try to pre-decode if it's a data URI or raw Base64 for instant display
                            action.imageUrl?.let { dataUri ->
                                try {
                                    val prefix = "data:image"
                                    val base64Data = if (dataUri.startsWith(prefix)) {
                                        dataUri.substringAfter(",")
                                    } else if (!dataUri.startsWith("http")) {
                                        dataUri
                                    } else null
                                    
                                    if (base64Data != null) {
                                        val bytes = Base64.decode(base64Data, Base64.DEFAULT)
                                        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                        updated = updated.copy(drawingBitmap = bitmap)
                                    }
                                } catch (e: Exception) { e.printStackTrace() }
                            }
                            updatedList[robotMsgId] = updated
                            messages = updatedList
                        }
                    }
                }

                override fun onCompleted() {
                    coroutineScope.launch(Dispatchers.Main) {
                        isProcessing = false
                        statusText = ""
                        watchdog.cancel()
                    }
                }

                override fun onError(t: Throwable) {
                    coroutineScope.launch(Dispatchers.Main) {
                        isProcessing = false
                        statusText = ""
                        watchdog.cancel()
                        if (messages.size > robotMsgId && 
                            messages[robotMsgId].text.isEmpty() && 
                            messages[robotMsgId].drawingBitmap == null &&
                            messages[robotMsgId].drawingImageUrl == null) {
                            val updatedList = messages.toMutableList()
                            updatedList[robotMsgId] = updatedList[robotMsgId].copy(text = "探奇网络遇到点小问题，请稍后再试。")
                            messages = updatedList
                        }
                    }
                }
            })
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            currentSseSource?.cancel()
            audioQueuePlayer.stopAndClear()
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color.Black.copy(alpha = 0.85f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .fillMaxHeight(0.92f),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF141218)),
                border = BorderStroke(1.5.dp, Color(0xFF6750A4))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                ) {
                    // Header Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Palette,
                                contentDescription = null,
                                tint = Color(0xFFD0BCFF),
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "探奇 AI 魔法画室",
                                color = Color.White,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        // Printer Connection Pill Launcher
                        Surface(
                            modifier = Modifier.clickable { onOpenPrinterConfig() },
                            shape = RoundedCornerShape(20.dp),
                            color = if (printerState == "已连接") Color(0xFF1E2822) else Color(0xFF2B2640),
                            border = BorderStroke(
                                1.dp,
                                if (printerState == "已连接") Color(0xFF4CAF50) else Color(0xFFFFB4AB)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Print,
                                    contentDescription = null,
                                    tint = if (printerState == "已连接") Color(0xFF81C784) else Color(0xFFFFB4AB),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (printerState == "已连接") "已连打印机: ${connectedDeviceName ?: ""}" else "未连打印机 (点击配置)",
                                    color = if (printerState == "已连接") Color(0xFF81C784) else Color(0xFFFFB4AB),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "关闭", tint = Color.White)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Chat Messages Stream
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(messages) { msg ->
                            DrawingBubble(
                                message = msg,
                                onPrintDrawing = { bitmap, jobId ->
                                    ThermalPrinterManager.printDrawingImage(
                                        originalBitmap = bitmap,
                                        onSuccess = {
                                            Toast.makeText(context, "画作已成功发送至打印机！", Toast.LENGTH_SHORT).show()
                                            jobId?.let {
                                                coroutineScope.launch {
                                                    AiDrawingApiService.completePrintJob(it)
                                                }
                                            }
                                        },
                                        onError = { err ->
                                            Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                                        }
                                    )
                                }
                            )
                        }
                    }

                    if (statusText.isNotEmpty()) {
                        Text(
                            text = statusText,
                            color = Color(0xFFD0BCFF),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Input Bar (Voice & Text)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Voice Microphone Button
                        Surface(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .clickable {
                                    if (ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO
                                        ) != PackageManager.PERMISSION_GRANTED
                                    ) {
                                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    } else {
                                        if (!isRecording) {
                                            val rec = startVoiceRecording(context) { wav ->
                                                coroutineScope.launch {
                                                    if (wav.exists() && wav.length() > 0) {
                                                        isProcessing = true
                                                        statusText = "语音分析与绘画构思中..."
                                                        messages = messages + DrawingChatMessage("child", "🎤 [语音指令]")
                                                        performSseChat { listener ->
                                                            AiDrawingApiService.streamVoiceWav(wav, listener)
                                                        }
                                                    } else {
                                                        Toast.makeText(context, "未录制到有效语音，请重试", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            }
                                            if (rec != null) {
                                                audioRecord = rec
                                                isRecording = true
                                                statusText = "🎙️ 正在录音中... 对探奇说出你想画的内容，再次点击发送"
                                            } else {
                                                Toast.makeText(context, "无法启动麦克风录音，请检查权限和设备设置", Toast.LENGTH_SHORT).show()
                                            }
                                        } else {
                                            isRecording = false
                                            statusText = "发送语音给探奇老师处理中..."
                                            stopVoiceRecording(audioRecord)
                                            audioRecord = null
                                        }
                                    }
                                },
                            color = if (isRecording) Color(0xFFB3261E) else Color(0xFF6750A4)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                                    contentDescription = "语音",
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(10.dp))

                        // Text Field
                        OutlinedTextField(
                            value = textInput,
                            onValueChange = { textInput = it },
                            placeholder = { Text("输入你想画的内容，例如“画一只太空猫”...", color = Color.Gray, fontSize = 13.sp) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(24.dp),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = Color(0xFFD0BCFF),
                                unfocusedBorderColor = Color(0xFF49454F)
                            )
                        )

                        Spacer(modifier = Modifier.width(10.dp))

                        // Send Button
                        IconButton(
                            onClick = {
                                if (textInput.isNotBlank() && !isProcessing) {
                                    val text = textInput.trim()
                                    textInput = ""
                                    isProcessing = true
                                    messages = messages + DrawingChatMessage("child", text)
                                    statusText = "探奇思考中..."

                                    performSseChat { listener ->
                                        AiDrawingApiService.streamDeviceChat(text, listener)
                                    }
                                }
                            },
                            enabled = textInput.isNotBlank() && !isProcessing,
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(if (textInput.isNotBlank()) Color(0xFF6750A4) else Color(0xFF2B2640))
                        ) {
                            if (isProcessing) {
                                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp))
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Send,
                                    contentDescription = "发送",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawingBubble(
    message: DrawingChatMessage,
    onPrintDrawing: (Bitmap, String?) -> Unit
) {
    val isChild = message.sender == "child"
    val isPrintingDrawing by ThermalPrinterManager.isPrinting.collectAsState()

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isChild) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isChild) 16.dp else 4.dp,
                bottomEnd = if (isChild) 4.dp else 16.dp
            ),
            color = if (isChild) Color(0xFF6750A4) else Color(0xFF2B2640),
            modifier = Modifier.widthIn(max = 340.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = if (isChild) "小朋友" else "🤖 探奇小画师",
                    color = Color(0xFFD0BCFF),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = message.text,
                    color = Color.White,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )

                // Generated Drawing Image Card OR Skeleton
                if (message.drawingPrompt != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    
                    val hasImage = message.drawingBitmap != null || message.drawingImageUrl != null
                    
                    if (hasImage) {
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White)
                        ) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                if (message.drawingBitmap != null) {
                                    Image(
                                        bitmap = message.drawingBitmap.asImageBitmap(),
                                        contentDescription = message.drawingPrompt,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 220.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                    )
                                } else if (message.drawingImageUrl != null) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(LocalContext.current)
                                            .data(message.drawingImageUrl)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = message.drawingPrompt,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 220.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                    )
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                Button(
                                    onClick = { 
                                        message.drawingBitmap?.let { onPrintDrawing(it, message.jobId) }
                                        // TODO: If only URL is available, we might need to download it first for printing
                                    },
                                    enabled = !isPrintingDrawing && message.drawingBitmap != null,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6750A4)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (isPrintingDrawing) {
                                        CircularProgressIndicator(
                                            color = Color.White,
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("正在打印画作中...", color = Color.White, fontSize = 13.sp)
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Print,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (message.drawingBitmap != null) "🖨️ 打印这幅画作" else "🎨 图片加载中...", color = Color.White, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    } else {
                        // Skeleton/Loading state when prompt received but image URL still processing
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(200.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF49454F))
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(color = Color(0xFFD0BCFF))
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text("🎨 探奇正在努力为你绘画中...", color = Color.White, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


private var isDrawingRecording = false

private fun startVoiceRecording(context: Context, onRecordingFinished: (File) -> Unit): AudioRecord? {
    val targetSampleRate = 16000
    var hardwareSampleRate = targetSampleRate
    val channelConfig = AudioFormat.CHANNEL_IN_MONO
    val audioFormat = AudioFormat.ENCODING_PCM_16BIT

    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
        return null
    }

    val rates = intArrayOf(44100, 48000, targetSampleRate, 8000)
    var recorder: AudioRecord? = null
    var found = false
    
    for (rate in rates) {
        val minBuf = AudioRecord.getMinBufferSize(rate, channelConfig, audioFormat)
        if (minBuf > 0) {
            try {
                val tempRecorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    rate,
                    channelConfig,
                    audioFormat,
                    minBuf * 4
                )
                if (tempRecorder.state == AudioRecord.STATE_INITIALIZED) {
                    recorder = tempRecorder
                    hardwareSampleRate = rate
                    found = true
                    android.util.Log.i("VoiceDrawing", "WAV AudioRecord initialized at hardware rate: $rate Hz")
                    break
                }
                tempRecorder.release()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    if (!found || recorder == null) {
        return null
    }

    val finalRecorder = recorder

    val outputFile = File(context.cacheDir, "voice_drawing_input.wav")

    try {
        finalRecorder.startRecording()
    } catch (e: Exception) {
        e.printStackTrace()
        try {
            finalRecorder.release()
        } catch (re: Exception) {
            re.printStackTrace()
        }
        return null
    }

    isDrawingRecording = true
    android.util.Log.i("VoiceDrawing", "startVoiceRecording: Recording started successfully.")

    Thread {
        try {
            val rawPcm = File(context.cacheDir, "temp_voice.pcm")
            val bufSize = AudioRecord.getMinBufferSize(hardwareSampleRate, channelConfig, audioFormat)
            val readBuffer = ShortArray(bufSize / 2)
            
            FileOutputStream(rawPcm).use { fos ->
                while (isDrawingRecording) {
                    val read = finalRecorder.read(readBuffer, 0, readBuffer.size)
                    if (read > 0) {
                        // 1. Resample to standard 16kHz
                        val standardShorts = if (hardwareSampleRate == targetSampleRate) {
                            readBuffer.copyOf(read)
                        } else {
                            val ratio = hardwareSampleRate.toDouble() / targetSampleRate.toDouble()
                            val outSize = (read / ratio).toInt()
                            val output = ShortArray(outSize)
                            for (i in 0 until outSize) {
                                val srcIdx = i * ratio
                                val j = srcIdx.toInt()
                                val fraction = srcIdx - j
                                if (j + 1 < read) {
                                    output[i] = ((1.0 - fraction) * readBuffer[j] + fraction * readBuffer[j + 1]).toInt().toShort()
                                } else {
                                    output[i] = readBuffer[j]
                                }
                            }
                            output
                        }

                        // 2. Convert standard Shorts to standard Bytes
                        val standardBytes = ByteArray(standardShorts.size * 2)
                        for (i in standardShorts.indices) {
                            val s = standardShorts[i]
                            standardBytes[i * 2] = (s.toInt() and 0xFF).toByte()
                            standardBytes[i * 2 + 1] = ((s.toInt() shr 8) and 0xFF).toByte()
                        }

                        fos.write(standardBytes, 0, standardBytes.size)
                    } else if (read < 0) {
                        android.util.Log.e("VoiceDrawing", "Error reading audio buffer: $read")
                        break
                    }
                }
            }
            
            try {
                finalRecorder.stop()
                finalRecorder.release()
                android.util.Log.i("VoiceDrawing", "AudioRecord released safely on background thread.")
            } catch (ex: Exception) {
                android.util.Log.e("VoiceDrawing", "Error stopping/releasing AudioRecord", ex)
            }

            // Convert PCM to WAV
            convertPcmToWav(rawPcm, outputFile, targetSampleRate, 1, 16)
            rawPcm.delete()
            
            // Trigger completion callback!
            android.util.Log.i("VoiceDrawing", "startVoiceRecording: WAV file generated. FileSize=${outputFile.length()} bytes. Triggering callback.")
            onRecordingFinished(outputFile)
        } catch (e: Exception) {
            android.util.Log.e("VoiceDrawing", "Error inside voice recording background thread", e)
        }
    }.start()

    return finalRecorder
}

private fun stopVoiceRecording(recorder: AudioRecord?) {
    try {
        android.util.Log.i("VoiceDrawing", "stopVoiceRecording: Requesting thread shutdown...")
        isDrawingRecording = false
    } catch (e: Exception) {
        e.printStackTrace()
    }
}

private fun convertPcmToWav(
    pcmFile: File,
    wavFile: File,
    sampleRate: Int,
    channels: Int,
    bitDepth: Int
) {
    val pcmSize = pcmFile.length()
    val totalDataLen = pcmSize + 36
    val byteRate = sampleRate * channels * bitDepth / 8

    FileOutputStream(wavFile).use { out ->
        // Write WAV Header
        out.write("RIFF".toByteArray())
        out.write(intToByteArray(totalDataLen.toInt()))
        out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray())
        out.write(intToByteArray(16)) // Subchunk1Size (16 for PCM)
        out.write(shortToByteArray(1.toShort())) // AudioFormat (1 for PCM)
        out.write(shortToByteArray(channels.toShort()))
        out.write(intToByteArray(sampleRate))
        out.write(intToByteArray(byteRate))
        out.write(shortToByteArray((channels * bitDepth / 8).toShort()))
        out.write(shortToByteArray(bitDepth.toShort()))
        out.write("data".toByteArray())
        out.write(intToByteArray(pcmSize.toInt()))

        pcmFile.inputStream().use { input ->
            input.copyTo(out)
        }
    }
}

private fun intToByteArray(value: Int): ByteArray {
    return byteArrayOf(
        (value and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
        ((value shr 16) and 0xFF).toByte(),
        ((value shr 24) and 0xFF).toByte()
    )
}

private fun shortToByteArray(value: Short): ByteArray {
    return byteArrayOf(
        (value.toInt() and 0xFF).toByte(),
        ((value.toInt() shr 8) and 0xFF).toByte()
    )
}
