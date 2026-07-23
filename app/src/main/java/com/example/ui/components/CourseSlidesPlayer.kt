package com.example.ui.components

import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import android.speech.tts.TextToSpeech
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.Course
import com.example.service.RobotHardwareManager
import com.example.service.VoicePageController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class CoursePage(
    val type: String,
    val text: String,
    val action: String = "",
    val duration: Long = 5000L,
    val image: String = "",
    val question: String? = null,
    val options: List<String>? = null,
    val correct: Int = 0,
    val successText: String = "",
    val failText: String = ""
)

data class AiChatMessage(
    val sender: String, // "user" or "assistant"
    val content: String
)

@Composable
fun CourseSlidesPlayer(
    course: Course,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val coroutineScope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            RobotHardwareManager.resetAllHardware(context)
        }
    }

    // TTS Voice synthesis setup
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(context) {
        var ttsInstance: TextToSpeech? = null
        ttsInstance = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsInstance?.language = Locale.CHINESE
            }
        }
        tts = ttsInstance
        onDispose {
            ttsInstance?.stop()
            ttsInstance?.shutdown()
        }
    }

    val pages = remember(course) { loadCoursePages(course, context) }
    var currentPageIndex by remember { mutableStateOf(0) }
    var selectedOption by remember { mutableStateOf<Int?>(null) }
    var answerSubmitted by remember { mutableStateOf(false) }

    val currentPage = pages[currentPageIndex]

    // Request RECORD_AUDIO permission for SpeechRecognizer
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasAudioPermission = isGranted
    }
    LaunchedEffect(Unit) {
        if (!hasAudioPermission) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // AI Chat Overlay State
    var showAiChatOverlay by remember { mutableStateOf(false) }
    var aiChatMessages by remember {
        mutableStateOf(
            listOf(
                AiChatMessage("assistant", "你好呀！我是探奇AI机器人助教。今天我们在学习《${course.title}》，有什么关于搭建或科学原理的问题，随时问我哦！🤖")
            )
        )
    }
    var userPromptInput by remember { mutableStateOf("") }
    var isAiLoading by remember { mutableStateOf(false) }
    var showVoiceSimulatorDialog by remember { mutableStateOf(false) }
    var isVoiceControlActive by remember { mutableStateOf(true) }

    // Execute Robot Hardware Action when page changes
    LaunchedEffect(currentPageIndex) {
        if (currentPage.action.isNotEmpty()) {
            executeRobotHardwareAction(context, currentPage.action)
        }
    }

    // Determine local resource directory for plane_course assets
    val courseDir = remember(course) {
        val internalPlaneDir = java.io.File(context.filesDir, "plane_course")
        val planeDir = java.io.File("/app/app/src/plane_course").takeIf { it.exists() }
            ?: java.io.File("/app/src/plane_course").takeIf { it.exists() }
            ?: internalPlaneDir

        when {
            java.io.File(course.id).isDirectory && java.io.File(course.id).exists() -> java.io.File(course.id)
            java.io.File(course.contentUrlOrPath).isDirectory && java.io.File(course.contentUrlOrPath).exists() -> java.io.File(course.contentUrlOrPath)
            java.io.File(course.contentUrlOrPath).parentFile?.exists() == true -> java.io.File(course.contentUrlOrPath).parentFile!!
            internalPlaneDir.exists() && internalPlaneDir.listFiles()?.isNotEmpty() == true -> internalPlaneDir
            else -> planeDir
        }
    }

    // Helper function to handle sending user message to Tanqi AI Service
    val sendQueryToTanqiAi: (String) -> Unit = { queryText ->
        if (queryText.isNotBlank() && !isAiLoading) {
            val userMsg = queryText.trim()
            userPromptInput = ""
            aiChatMessages = aiChatMessages + AiChatMessage("user", userMsg)
            isAiLoading = true

            coroutineScope.launch {
                val (reply, action) = fetchTanqiAiResponse(
                    userQuery = userMsg,
                    pageContext = currentPage.text,
                    questionContext = currentPage.question
                )
                isAiLoading = false
                aiChatMessages = aiChatMessages + AiChatMessage("assistant", reply)

                // Speak response via TTS
                tts?.speak(reply, TextToSpeech.QUEUE_FLUSH, null, null)

                // Trigger robot action if recommended or default friendly gesture
                executeRobotHardwareAction(context, action ?: "wave_hand;head_up;head_center")
            }
        }
    }

    // Voice Control setup via SpeechRecognizer & unified voice command handler
    var lastHeardCommand by remember { mutableStateOf("🎙️ 语音控制已就绪: 请说『上一页』、『下一页』或『探奇AI』") }

    val handleVoiceCommand: (String) -> Unit = { spoken ->
        android.util.Log.i("VoiceControlDebug", "handleVoiceCommand executed with text: \"$spoken\" at page index: $currentPageIndex")
        lastHeardCommand = "🎙️ 识别到指令: \"$spoken\""
        // Export logcat to USB when command is processed to aid debugging
        try {
            com.example.utils.LogManager(context).exportLogcatToUsb()
        } catch (e: Exception) {
            android.util.Log.e("VoiceControlDebug", "Failed to export logs on voice command", e)
        }

        when {
            spoken.contains("上一页") || spoken.contains("向前") || spoken.contains("退后") || spoken.contains("返回") -> {
                android.util.Log.i("VoiceControlDebug", "Matched command: PREV PAGE")
                if (currentPageIndex > 0) {
                    currentPageIndex--
                    selectedOption = null
                    answerSubmitted = false
                    tts?.speak("已为您切换到上一页", TextToSpeech.QUEUE_FLUSH, null, null)
                    executeRobotHardwareAction(context, "wave_hand;head_up")
                }
            }
            spoken.contains("下一页") || spoken.contains("向后") || spoken.contains("继续") || spoken.contains("发射") || spoken.contains("开始") || spoken.contains("下一步") -> {
                android.util.Log.i("VoiceControlDebug", "Matched command: NEXT PAGE")
                if (currentPageIndex < pages.size - 1) {
                    currentPageIndex++
                    selectedOption = null
                    answerSubmitted = false
                    tts?.speak("已为您切换到下一页", TextToSpeech.QUEUE_FLUSH, null, null)
                    executeRobotHardwareAction(context, "wave_hand;head_up")
                } else {
                    onClose()
                }
            }
            spoken.contains("小i") || spoken.contains("小I") || spoken.contains("小Ai") || spoken.contains("小AI") || spoken.contains("探奇") -> {
                if (spoken.length <= 6 || spoken == "小i" || spoken == "小i小i" || spoken.contains("唤醒")) {
                    android.util.Log.i("VoiceControlDebug", "Matched wake word: 小i (staying in CourseSlidesPlayer)")
                    lastHeardCommand = "🎙️ 小i已唤醒: 请说『上一页』或『下一页』"
                    tts?.speak("小i已唤醒，请说上一页或下一页", TextToSpeech.QUEUE_FLUSH, null, null)
                    executeRobotHardwareAction(context, "head_center;wave_hand")
                } else {
                    android.util.Log.i("VoiceControlDebug", "Matched AI query with wake word")
                    showAiChatOverlay = true
                    tts?.speak("小i随堂小助手为您解答", TextToSpeech.QUEUE_FLUSH, null, null)
                    sendQueryToTanqiAi(spoken)
                }
            }
            else -> {
                android.util.Log.i("VoiceControlDebug", "Matched command: QUERY AI with text: $spoken")
                if (showAiChatOverlay) {
                    sendQueryToTanqiAi(spoken)
                } else {
                    lastHeardCommand = "🎙️ 未识别指令: \"$spoken\" (请说上一页或下一页)"
                }
            }
        }
    }

    DisposableEffect(hasAudioPermission, isVoiceControlActive) {
        android.util.Log.i("VoiceControlDebug", "DisposableEffect triggered. hasAudioPermission = $hasAudioPermission, isVoiceControlActive = $isVoiceControlActive")

        if (!isVoiceControlActive) {
            android.util.Log.i("VoiceControlDebug", "isVoiceControlActive is false. Skipping voice listening.")
            return@DisposableEffect onDispose { }
        }

        val voicePageController = VoicePageController(context) { commandType ->
            if (isVoiceControlActive) {
                when (commandType) {
                    "PREV" -> handleVoiceCommand("上一页")
                    "NEXT" -> handleVoiceCommand("下一页")
                    "CLOSE" -> handleVoiceCommand("返回")
                    "WAKE" -> handleVoiceCommand("小i")
                }
            }
        }
        if (hasAudioPermission && isVoiceControlActive) {
            voicePageController.startListening()
        }

        if (!hasAudioPermission) {
            android.util.Log.w("VoiceControlDebug", "Record audio permission not granted. Skipping SpeechRecognizer setup.")
            return@DisposableEffect onDispose {
                voicePageController.stopListening()
            }
        }
        var speechRecognizer: android.speech.SpeechRecognizer? = null
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        var isListening = false

        val startVoiceListening = object : Runnable {
            override fun run() {
                if (speechRecognizer != null && !isListening) {
                    try {
                        android.util.Log.i("VoiceControlDebug", "Starting voice recognition listening...")
                        val intent = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                            putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                        }
                        speechRecognizer?.startListening(intent)
                        isListening = true
                    } catch (e: Exception) {
                        android.util.Log.e("VoiceControlDebug", "Exception in startListening", e)
                        mainHandler.postDelayed(this, 2000)
                    }
                } else {
                    android.util.Log.d("VoiceControlDebug", "Skipped startListening: speechRecognizer is null or already listening (isListening=$isListening)")
                }
            }
        }

        try {
            val isAvailable = android.speech.SpeechRecognizer.isRecognitionAvailable(context)
            android.util.Log.i("VoiceControlDebug", "SpeechRecognizer.isRecognitionAvailable = $isAvailable")
            if (isAvailable) {
                speechRecognizer = android.speech.SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(object : android.speech.RecognitionListener {
                        override fun onReadyForSpeech(params: android.os.Bundle?) {
                            android.util.Log.i("VoiceControlDebug", "SpeechRecognizer onReadyForSpeech")
                            isListening = true
                        }
                        override fun onBeginningOfSpeech() {
                            android.util.Log.i("VoiceControlDebug", "SpeechRecognizer onBeginningOfSpeech")
                        }
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {
                            android.util.Log.i("VoiceControlDebug", "SpeechRecognizer onEndOfSpeech")
                            isListening = false
                        }
                        override fun onError(error: Int) {
                            isListening = false
                            val errorDesc = when (error) {
                                android.speech.SpeechRecognizer.ERROR_AUDIO -> "ERROR_AUDIO"
                                android.speech.SpeechRecognizer.ERROR_CLIENT -> "ERROR_CLIENT"
                                android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "ERROR_INSUFFICIENT_PERMISSIONS"
                                android.speech.SpeechRecognizer.ERROR_NETWORK -> "ERROR_NETWORK"
                                android.speech.SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "ERROR_NETWORK_TIMEOUT"
                                android.speech.SpeechRecognizer.ERROR_NO_MATCH -> "ERROR_NO_MATCH"
                                android.speech.SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "ERROR_RECOGNIZER_BUSY"
                                android.speech.SpeechRecognizer.ERROR_SERVER -> "ERROR_SERVER"
                                android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "ERROR_SPEECH_TIMEOUT"
                                else -> "UNKNOWN_ERROR ($error)"
                            }
                            android.util.Log.e("VoiceControlDebug", "SpeechRecognizer onError: $errorDesc ($error)")
                            if (error == android.speech.SpeechRecognizer.ERROR_NO_MATCH || error == android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                                tts?.speak("未检测到有效语音指令，请说上一页、下一页或呼叫探奇AI", TextToSpeech.QUEUE_FLUSH, null, null)
                            }
                            // Export logcat on error for debugging
                            try {
                                com.example.utils.LogManager(context).exportLogcatToUsb()
                            } catch (ex: Exception) {
                                android.util.Log.e("VoiceControlDebug", "Failed to export logs on voice error", ex)
                            }
                            // Restart listening after 1 second on error/timeout
                            mainHandler.postDelayed(startVoiceListening, 1000)
                        }
                        override fun onResults(results: android.os.Bundle?) {
                            isListening = false
                            val matches = results?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)
                            android.util.Log.i("VoiceControlDebug", "SpeechRecognizer onResults: matches=$matches")
                            if (!matches.isNullOrEmpty()) {
                                handleVoiceCommand(matches[0])
                            }
                            mainHandler.postDelayed(startVoiceListening, 500)
                        }
                        override fun onPartialResults(partialResults: android.os.Bundle?) {
                            val matches = partialResults?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)
                            if (!matches.isNullOrEmpty()) {
                                val partialText = matches[0]
                                android.util.Log.d("VoiceControlDebug", "SpeechRecognizer onPartialResults: \"$partialText\"")
                                lastHeardCommand = "🎙️ 实时识别: \"$partialText\""
                                // Instant match for quick navigation
                                if (partialText.contains("上一页") || partialText.contains("下一页") || partialText.contains("探奇AI") || partialText.contains("小i") || partialText.contains("小I") || partialText.contains("小Ai") || partialText.contains("小AI")) {
                                    handleVoiceCommand(partialText)
                                }
                            }
                        }
                        override fun onEvent(eventType: Int, params: android.os.Bundle?) {
                            android.util.Log.d("VoiceControlDebug", "SpeechRecognizer onEvent: eventType=$eventType")
                        }
                    })
                    mainHandler.post(startVoiceListening)
                }
            } else {
                android.util.Log.e("VoiceControlDebug", "SpeechRecognizer is NOT available on this device/tablet.")
            }
        } catch (e: Exception) {
            android.util.Log.e("VoiceControlDebug", "Exception initializing SpeechRecognizer", e)
        }

        // Register robot voice broadcast receiver to listen for system/hardware voice commands (e.g. 小i, 上一页, 下一页)
        val voiceReceiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
                val action = intent?.action
                val text = intent?.getStringExtra("text")
                    ?: intent?.getStringExtra("query")
                    ?: intent?.getStringExtra("speech")
                    ?: intent?.getStringExtra("command")
                    ?: intent?.getStringExtra("result")
                    ?: intent?.getStringExtra("word")
                    ?: intent?.getStringArrayListExtra(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                android.util.Log.i("VoiceControlDebug", "Received robot voice broadcast: action=$action, text=$text")
                if (!text.isNullOrEmpty()) {
                    handleVoiceCommand(text)
                }
            }
        }
        val filter = android.content.IntentFilter().apply {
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
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(voiceReceiver, filter, android.content.Context.RECEIVER_EXPORTED)
            } else {
                context.registerReceiver(voiceReceiver, filter)
            }
            android.util.Log.i("VoiceControlDebug", "Successfully registered robot voice broadcast receiver.")
        } catch (e: Exception) {
            android.util.Log.e("VoiceControlDebug", "Failed to register robot voice broadcast receiver", e)
        }

        onDispose {
            android.util.Log.i("VoiceControlDebug", "DisposableEffect onDispose: destroying SpeechRecognizer, VoicePageController and unregistering voice receiver.")
            try {
                voicePageController.stopListening()
            } catch (e: Exception) {}
            try {
                context.unregisterReceiver(voiceReceiver)
            } catch (e: Exception) {}
            try {
                mainHandler.removeCallbacks(startVoiceListening)
                speechRecognizer?.stopListening()
                speechRecognizer?.destroy()
            } catch (e: Exception) {
                android.util.Log.e("VoiceControlDebug", "Exception during SpeechRecognizer cleanup", e)
            }
        }
    }

    // Audio effect player for page audio files
    DisposableEffect(currentPageIndex) {
        var mediaPlayer: android.media.MediaPlayer? = null
        val audioFileName = when {
            currentPage.image.contains("比赛") || currentPage.text.contains("比赛") -> "比赛音乐.mp3"
            currentPage.image.contains("改装") || currentPage.text.contains("改装") -> "改装音乐.mp3"
            currentPage.image.contains("零件") || currentPage.text.contains("零件") -> "收零件.mp3"
            currentPage.text.contains("鼓掌") || currentPage.text.contains("胜利") -> "喝彩鼓掌.mp3"
            currentPage.text.contains("掌声") -> "掌声.mp3"
            else -> null
        }

        if (audioFileName != null && courseDir != null) {
            val audioFile = java.io.File(courseDir, audioFileName)
            if (audioFile.exists()) {
                try {
                    mediaPlayer = android.media.MediaPlayer().apply {
                        setDataSource(audioFile.absolutePath)
                        prepare()
                        start()
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        onDispose {
            mediaPlayer?.stop()
            mediaPlayer?.release()
            mediaPlayer = null
        }
    }

    // True Immersive Full-Screen Layout (1024x768 4:3 aspect ratio scaling, no system/app headers, only 上一页 / 下一页)
    var dragOffsetX by remember { mutableStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        // Centered 1024x768 (4:3 aspect ratio) presentation content container with swipe gesture support
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0F0D17))
                .statusBarsPadding()
                .navigationBarsPadding()
                .pointerInput(currentPageIndex) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (dragOffsetX > 40f) {
                                if (currentPageIndex > 0) {
                                    currentPageIndex--
                                    selectedOption = null
                                    answerSubmitted = false
                                }
                            } else if (dragOffsetX < -40f) {
                                if (currentPageIndex < pages.size - 1) {
                                    currentPageIndex++
                                    selectedOption = null
                                    answerSubmitted = false
                                } else {
                                    onClose()
                                }
                            }
                            dragOffsetX = 0f
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            dragOffsetX += dragAmount
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top header space for buttons alignment
                Spacer(modifier = Modifier.height(36.dp))

                // Top Media Resource Container strictly scaled to 1024x768 (4:3)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .aspectRatio(4f / 3f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    val assetFile = java.io.File(courseDir, currentPage.image)
                    val isVideoAsset = currentPage.image.endsWith(".mp4", ignoreCase = true) || currentPage.image.contains("视频") || currentPage.image.contains("倒计时") || currentPage.image.endsWith(".webm", ignoreCase = true)

                    if (isVideoAsset) {
                        AndroidView(
                            factory = { ctx ->
                                android.widget.VideoView(ctx).apply {
                                    val videoPath = if (assetFile.exists()) {
                                        assetFile.absolutePath
                                    } else {
                                        "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4"
                                    }
                                    setVideoPath(videoPath)
                                    setOnPreparedListener { mp ->
                                        mp.isLooping = true
                                        start()
                                    }
                                    setMediaController(android.widget.MediaController(ctx).apply {
                                        setAnchorView(this@apply)
                                    })
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .aspectRatio(4f / 3f)
                        )
                    } else {
                        AndroidView(
                            factory = { ctx ->
                                android.widget.ImageView(ctx).apply {
                                    scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                                }
                            },
                            update = { imageView ->
                                val imageUrl = getImageUrlForPage(currentPage.image)
                                val targetSource = if (assetFile.exists()) assetFile else imageUrl
                                com.bumptech.glide.Glide.with(imageView.context)
                                    .load(targetSource)
                                    .fitCenter()
                                    .placeholder(android.R.drawable.ic_menu_gallery)
                                    .error(android.R.drawable.ic_menu_gallery)
                                    .into(imageView)
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .aspectRatio(4f / 3f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Bottom Narration and Question panel
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = Color(0xFF1E1B2E),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "🤖 小Ai: ",
                                color = Color(0xFFD0BCFF),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = currentPage.text,
                                color = Color.White,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (currentPage.type == "互动题页" && currentPage.question != null && currentPage.options != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = currentPage.question!!,
                                color = Color(0xFFFFD8E4),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            currentPage.options!!.forEachIndexed { index, option ->
                                val isSelected = selectedOption == index
                                val isCorrectAnswer = index == currentPage.correct

                                val backgroundColor = when {
                                    answerSubmitted && isCorrectAnswer -> Color(0xFF4CAF50).copy(alpha = 0.3f)
                                    answerSubmitted && isSelected && !isCorrectAnswer -> Color(0xFFE53935).copy(alpha = 0.3f)
                                    isSelected -> Color(0xFF6750A4)
                                    else -> Color(0xFF1D192B)
                                }

                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (!answerSubmitted) {
                                                selectedOption = index
                                            }
                                        },
                                    shape = RoundedCornerShape(8.dp),
                                    color = backgroundColor
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RadioButton(
                                            selected = selectedOption == index,
                                            onClick = {
                                                if (!answerSubmitted) {
                                                    selectedOption = index
                                                }
                                            }
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "${('A' + index)}. $option",
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    // Voice Control Status & Simulation Bar
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showVoiceSimulatorDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isVoiceControlActive) Color(0xFF1E2822) else Color(0xFF2B2640),
                        border = BorderStroke(1.dp, if (isVoiceControlActive) Color(0xFF4CAF50) else Color(0xFF4A4458))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(if (isVoiceControlActive) Color(0xFF4CAF50) else Color.Gray)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.Default.Mic,
                                    contentDescription = "语音",
                                    tint = if (isVoiceControlActive) Color(0xFF81C784) else Color.Gray,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = lastHeardCommand,
                                    color = Color(0xFFE8DEF8),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Surface(
                                    onClick = { handleVoiceCommand("上一页") },
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color(0xFF4A4458)
                                ) {
                                    Text("🎤上一页", color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
                                }
                                Surface(
                                    onClick = { handleVoiceCommand("下一页") },
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color(0xFF4A4458)
                                ) {
                                    Text("🎤下一页", color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
                                }
                                Surface(
                                    onClick = {
                                        isVoiceControlActive = !isVoiceControlActive
                                        if (isVoiceControlActive) {
                                            tts?.speak("语音控制课件已启动，请说上一页或下一页", TextToSpeech.QUEUE_FLUSH, null, null)
                                            executeRobotHardwareAction(context, "wave_hand;head_up")
                                            lastHeardCommand = "🎙️ 语音控制已启动: 请说『上一页』或『下一页』"
                                        } else {
                                            tts?.speak("语音控制已关闭", TextToSpeech.QUEUE_FLUSH, null, null)
                                            lastHeardCommand = "🎙️ 语音控制已关闭"
                                        }
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isVoiceControlActive) Color(0xFF2E7D32) else Color(0xFF4A4458)
                                ) {
                                    Text(
                                        text = if (isVoiceControlActive) "🎤语音开启中" else "🎙️开启语音控制",
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                    )
                                }
                                Surface(
                                    onClick = { handleVoiceCommand("探奇AI") },
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color(0xFF6750A4)
                                ) {
                                    Text("🤖探奇AI", color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    // Bottom Navigation Bar: Only 上一页 and 下一页
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF1D192B), RoundedCornerShape(12.dp))
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (currentPageIndex > 0) {
                                    currentPageIndex--
                                    selectedOption = null
                                    answerSubmitted = false
                                }
                            },
                            enabled = currentPageIndex > 0,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            modifier = Modifier.height(44.dp)
                        ) {
                            Text("上一页", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Mic,
                                contentDescription = "语音",
                                tint = Color(0xFF81C784),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "${currentPageIndex + 1} / ${pages.size}",
                                color = Color(0xFFD0BCFF),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Button(
                            onClick = {
                                if (currentPageIndex < pages.size - 1) {
                                    currentPageIndex++
                                    selectedOption = null
                                    answerSubmitted = false
                                } else {
                                    onClose()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6750A4)),
                            modifier = Modifier.height(44.dp)
                        ) {
                            Text(if (currentPageIndex < pages.size - 1) "下一页" else "完成", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // Top-Left Floating Close Button
        IconButton(
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(16.dp)
                .size(42.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.6f))
                .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape)
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "退出全屏",
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }

        // Top-Right Floating Actions: "🎤 语音控制课件" and "🤖 探奇 AI" Buttons
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 🎤 语音控制课件 Button
            Surface(
                onClick = {
                    isVoiceControlActive = !isVoiceControlActive
                    if (isVoiceControlActive) {
                        tts?.speak("语音控制课件已启动，请说上一页或下一页", TextToSpeech.QUEUE_FLUSH, null, null)
                        executeRobotHardwareAction(context, "wave_hand;head_up")
                        lastHeardCommand = "🎙️ 语音控制已启动: 请说『上一页』或『下一页』"
                    } else {
                        tts?.speak("语音控制已关闭", TextToSpeech.QUEUE_FLUSH, null, null)
                        lastHeardCommand = "🎙️ 语音控制已关闭 (点击开启)"
                    }
                },
                shape = RoundedCornerShape(20.dp),
                color = if (isVoiceControlActive) Color(0xFF2E7D32) else Color(0xFF4A4458),
                border = BorderStroke(1.5.dp, if (isVoiceControlActive) Color(0xFF81C784) else Color(0xFF938F99))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = "语音控制课件",
                        tint = if (isVoiceControlActive) Color(0xFFA5D6A7) else Color.LightGray,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isVoiceControlActive) "🎤 语音控制课件: 开启中" else "🎙️ 启动语音控制课件",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // 🤖 探奇 AI Button
            Surface(
                onClick = { showAiChatOverlay = true },
                shape = RoundedCornerShape(20.dp),
                color = Color(0xFF6750A4),
                border = BorderStroke(1.dp, Color(0xFFD0BCFF))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.SmartToy,
                        contentDescription = "探奇AI",
                        tint = Color(0xFFFFD8E4),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "🤖 探奇 AI 对话",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Tanqi AI Dialogue Overlay Panel
        if (showAiChatOverlay) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.75f)),
                color = Color.Transparent
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth(0.92f)
                            .fillMaxHeight(0.85f),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1D192B)),
                        border = BorderStroke(1.dp, Color(0xFF6750A4))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp)
                        ) {
                            // Header
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.SmartToy,
                                        contentDescription = null,
                                        tint = Color(0xFFD0BCFF),
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "探奇 AI 随堂小助手",
                                        color = Color.White,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                IconButton(onClick = { showAiChatOverlay = false }) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "关闭",
                                        tint = Color.White
                                    )
                                }
                            }

                            Divider(
                                modifier = Modifier.padding(vertical = 8.dp),
                                color = Color.White.copy(alpha = 0.1f)
                            )

                            // Quick Prompt Preset Chips
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val presets = listOf("解释原理", "出个测试题", "为什么能动？", "用大白话说说")
                                presets.forEach { chipText ->
                                    Surface(
                                        onClick = { sendQueryToTanqiAi(chipText) },
                                        shape = RoundedCornerShape(12.dp),
                                        color = Color(0xFF4A4458)
                                    ) {
                                        Text(
                                            text = chipText,
                                            color = Color(0xFFE8DEF8),
                                            fontSize = 11.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            // Chat Messages List
                            LazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(aiChatMessages) { msg ->
                                    val isUser = msg.sender == "user"
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(
                                                topStart = 16.dp,
                                                topEnd = 16.dp,
                                                bottomStart = if (isUser) 16.dp else 4.dp,
                                                bottomEnd = if (isUser) 4.dp else 16.dp
                                            ),
                                            color = if (isUser) Color(0xFF6750A4) else Color(0xFF2B2640),
                                            modifier = Modifier.widthIn(max = 280.dp)
                                        ) {
                                            Text(
                                                text = msg.content,
                                                color = Color.White,
                                                fontSize = 13.sp,
                                                lineHeight = 18.sp,
                                                modifier = Modifier.padding(12.dp)
                                            )
                                        }
                                    }
                                }
                                if (isAiLoading) {
                                    item {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.Start
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = Color(0xFF2B2640)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(12.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(16.dp),
                                                        color = Color(0xFFD0BCFF),
                                                        strokeWidth = 2.dp
                                                    )
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Text(
                                                        text = "探奇 AI 正在思考中...",
                                                        color = Color(0xFFCCC2DC),
                                                        fontSize = 12.sp
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            // Input Row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = userPromptInput,
                                    onValueChange = { userPromptInput = it },
                                    placeholder = { Text("问问探奇AI...", color = Color.Gray, fontSize = 13.sp) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(24.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = Color(0xFF252136),
                                        unfocusedContainerColor = Color(0xFF252136),
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White
                                    ),
                                    singleLine = true
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Button(
                                    onClick = { sendQueryToTanqiAi(userPromptInput) },
                                    enabled = userPromptInput.isNotBlank() && !isAiLoading,
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6750A4))
                                ) {
                                    Text("发送", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Voice Control Debug & Simulation Dialog
        if (showVoiceSimulatorDialog) {
            AlertDialog(
                onDismissRequest = { showVoiceSimulatorDialog = false },
                containerColor = Color(0xFF1D192B),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Mic, contentDescription = null, tint = Color(0xFF81C784))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("🎙️ 语音控制与调试面板", color = Color.White, fontSize = 16.sp)
                    }
                },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "如果当前设备或平板缺少内置Google语音识别服务导致系统麦克风未响应，您可以使用此面板进行一键模拟指令控制，或导出运行日志到USB：",
                            color = Color(0xFFE8DEF8),
                            fontSize = 13.sp
                        )
                        Text(
                            text = lastHeardCommand,
                            color = Color(0xFF81C784),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Divider(color = Color.White.copy(alpha = 0.1f))
                        Text(text = "快速语音指令测试：", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    handleVoiceCommand("上一页")
                                    showVoiceSimulatorDialog = false
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4A4458)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("上一页", fontSize = 12.sp)
                            }
                            Button(
                                onClick = {
                                    handleVoiceCommand("下一页")
                                    showVoiceSimulatorDialog = false
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4A4458)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("下一页", fontSize = 12.sp)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    handleVoiceCommand("探奇AI")
                                    showVoiceSimulatorDialog = false
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6750A4)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("呼叫探奇AI", fontSize = 12.sp)
                            }
                            Button(
                                onClick = {
                                    tts?.speak(currentPage.text, TextToSpeech.QUEUE_FLUSH, null, null)
                                    showVoiceSimulatorDialog = false
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2B2640)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("朗读当前页", fontSize = 12.sp)
                            }
                        }
                        Button(
                            onClick = {
                                val files = com.example.utils.LogManager(context).exportLogcatToUsb()
                                lastHeardCommand = "📁 已成功导出 ${files.size} 个日志文件到USB/内部存储"
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00695C)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("📥 立即导出Logcat日志到USB", fontSize = 12.sp)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showVoiceSimulatorDialog = false }) {
                        Text("关闭", color = Color(0xFFD0BCFF))
                    }
                }
            )
        }
    }
}

// Helper to call Tanqi AI Service API (https://tanqibot.up.railway.app/chat)
private suspend fun fetchTanqiAiResponse(
    userQuery: String,
    pageContext: String,
    questionContext: String?
): Pair<String, String?> {
    return withContext(Dispatchers.IO) {
        try {
            val url = java.net.URL("https://tanqibot.up.railway.app/chat")
            val conn = url.openConnection() as java.net.HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.connectTimeout = 6000
            conn.readTimeout = 10000
            conn.doOutput = true

            val promptText = "【当前课件内容】: $pageContext " +
                    (if (!questionContext.isNullOrEmpty()) "【当前问题】: $questionContext " else "") +
                    "\n【提问】: $userQuery"

            val bodyJson = JSONObject().apply {
                put("message", promptText)
                put("system_prompt", "你是探奇机器人，专为幼儿园小朋友解答科学与搭建问题的可爱助手，用简短、充满鼓励的童趣口吻回答。")
                val messagesArray = JSONArray().apply {
                    put(JSONObject().apply {
                        put("role", "system")
                        put("content", "你是探奇机器人，专为幼儿园小朋友解答科学与搭建问题的可爱助手，用简短、充满鼓励的童趣口吻回答。")
                    })
                    put(JSONObject().apply {
                        put("role", "user")
                        put("content", promptText)
                    })
                }
                put("messages", messagesArray)
            }

            conn.outputStream.use { os ->
                os.write(bodyJson.toString().toByteArray(Charsets.UTF_8))
            }

            val statusCode = conn.responseCode
            val responseStream = if (statusCode in 200..299) conn.inputStream else conn.errorStream
            val responseText = responseStream.bufferedReader().use { it.readText() }

            if (statusCode in 200..299) {
                val resObj = JSONObject(responseText)
                val reply = resObj.optString("reply", resObj.optString("response", resObj.optString("text", "")))
                val action = if (resObj.has("action")) resObj.optString("action") else null
                if (reply.isNotEmpty()) {
                    Pair(reply, action)
                } else {
                    val choices = resObj.optJSONArray("choices")
                    if (choices != null && choices.length() > 0) {
                        val msg = choices.getJSONObject(0).optJSONObject("message")
                        val content = msg?.optString("content", "") ?: ""
                        Pair(content, action)
                    } else {
                        Pair("小探奇听到啦！这个现象非常有趣，让我们一起接着探索吧！", "wave_hand;head_up")
                    }
                }
            } else {
                Pair("小探奇正在思考中呢，让我们继续探索下一页吧！", "head_up;head_center")
            }
        } catch (e: Exception) {
            e.printStackTrace()
            // Kid-friendly intelligent fallback responses
            val fallbackReply = when {
                userQuery.contains("原理") || userQuery.contains("为什么") -> "这是因为我们利用了力学的原理，通过结构的组合让它变得非常稳定和好玩哦！"
                userQuery.contains("测试") || userQuery.contains("难题") || userQuery.contains("题") -> "思考小难题时间到！请问小朋友，今天作品里最关键的零件叫什么名字呢？"
                userQuery.contains("用大白话说") || userQuery.contains("听得懂") -> "就像小朋友用积木搭城堡一样，只要按顺序扣紧，飞机就能顺畅发射出去啦！"
                else -> "小探奇收到你的提问啦！跟着小Ai老师继续看课件，就能找到答案哦！"
            }
            Pair(fallbackReply, "wave_hand;head_up;head_center")
        }
    }
}

// Helper to execute hardware robot head/hand actions via RobotHardwareManager
private fun executeRobotHardwareAction(context: android.content.Context, actionStr: String) {
    if (actionStr.isEmpty()) return
    val actions = actionStr.split(";")
    for (act in actions) {
        val trimmed = act.trim()
        when {
            trimmed.contains("head_up") -> {
                RobotHardwareManager.controlHead(context, 4, 0)
            }
            trimmed.contains("head_center") -> {
                RobotHardwareManager.controlHead(context, 0, 0)
            }
            trimmed.contains("shake_head") -> {
                RobotHardwareManager.controlHead(context, 1, 0)
            }
            trimmed.contains("wave_hand") || trimmed.contains("raise_hand") -> {
                RobotHardwareManager.controlHand(context, 1, 0)
            }
            trimmed.contains("reset") -> {
                RobotHardwareManager.resetAllHardware(context)
            }
        }
    }
}

private fun getAirplaneCoursePages(): List<CoursePage> {
    return listOf(
        CoursePage(
            type = "讲解页",
            text = "小朋友们大家好,今天又到了机器人课程的时间了。今天我们要搭建什么作品呢?让我们一起来看一看吧!小朋友们,你们玩过这个玩具吗?没错,是纸飞机。小朋友们,你们知道怎么让纸飞机飞得更远吗?",
            action = "head_up;sleep|700;head_center",
            duration = 7000L,
            image = "纸飞机图.png"
        ),
        CoursePage(
            type = "讲解页",
            text = "那我们今天就来搭建一个飞机发射器,看一看哪个小朋友的飞机飞得最远。小朋友,请你们观察一下发射器是由几部分组成的呢?",
            action = "",
            duration = 5000L,
            image = "发射器图.png"
        ),
        CoursePage(
            type = "讲解页",
            text = "发射器分为支架和发射装置两个部分。小朋友们,你们清楚发射器的各部分了吗?太棒了,现在请小朋友们大眼睛向前看、小手放在膝盖上,小嘴巴保持安静。",
            action = "",
            duration = 5000L,
            image = "分部图.png"
        ),
        CoursePage(
            type = "讲解页",
            text = "首先请将零件宝箱盖子打开放在桌子上。接下来,请根据零件清单,找出搭建飞机发射器所需要的对应零件,分类并整齐的放在盖子上!小朋友们,零件都找全了吗?",
            action = "",
            duration = 5000L,
            image = "零件.png"
        ),
        CoursePage(
            type = "讲解页",
            text = "非常棒,请你们将装有零件的盖子扣回宝箱上。搭建的时候请小朋友们先仔细观察老师是怎样操作的,等老师讲完小朋友们再动手操作,好不好呀?小朋友们太棒啦,下面我们开始神奇的搭建之旅吧!",
            action = "",
            duration = 8000L,
            image = "1.mp4"
        ),
        CoursePage(
            type = "讲解页",
            text = "小朋友们,你们的飞机发射器都搭建出来了吗?哇,你们可太棒了,下面请小朋友们发挥想象改装一下自己的作品吧。",
            action = "head_up;sleep|700;head_center",
            duration = 5000L,
            image = "改装.png"
        ),
        CoursePage(
            type = "讲解页",
            text = "接下来让我们来进行飞机飞行比赛吧!请每一组小朋友从老师手中领取纸飞机,拉动皮筋连接在小齿轮上,并将飞机放置在皮筋上,当老师喊出3、2、1的时候,就打开短梁,飞机就能飞出去了。准备好了吗?",
            action = "",
            duration = 8000L,
            image = "比赛.png"
        ),
        CoursePage(
            type = "讲解页",
            text = "准备!3——2——1——发射!",
            action = "",
            duration = 5000L,
            image = "倒计时.mp4"
        ),
        CoursePage(
            type = "讲解页",
            text = "刚刚谁的飞机发射的最远,获得胜利了呢?快快举起你的小手让老师看一下吧。哇,有这么多小朋友呀,你们可太厉害!为你们鼓掌哦!",
            action = "shake_head",
            duration = 5000L,
            image = "比赛.png"
        ),
        CoursePage(
            type = "互动题页",
            text = "让我们一起再来回顾一下今天的内容吧。",
            action = "",
            duration = 5000L,
            image = "作品图.png",
            question = "我们今天搭建的作品是什么？",
            options = listOf("飞机发射器", "小房子", "大风车", "小汽车"),
            correct = 0,
            successText = "答对啦，你听课真认真！",
            failText = "不对哦，再想一想我们刚才搭了什么？"
        ),
        CoursePage(
            type = "讲解页",
            text = "今天搭建的飞机发射器,主要分为支架和发射装置。我们利用了皮筋的弹力使飞机飞得更远。还用到了棘轮、棘爪机构,让齿轮只能往一个方向转动。你们记住了吗?",
            action = "",
            duration = 8000L,
            image = "结构图.png"
        ),
        CoursePage(
            type = "讲解页",
            text = "请各位小朋友回家和爸爸妈妈分享一下今天的作品,并一起折一个纸飞机比比看。最后,让我们挥挥小手一起说再见吧!",
            action = "shake_head",
            duration = 5000L,
            image = "作品图.png"
        )
    )
}

private fun getImageUrlForPage(imageName: String): String {
    return when {
        imageName.contains("纸飞机") -> "https://images.unsplash.com/photo-1517976487492-5750f3195933?w=800"
        imageName.contains("发射器") -> "https://images.unsplash.com/photo-1485827404703-89b55fcc595e?w=800"
        imageName.contains("分部") -> "https://images.unsplash.com/photo-1518770660439-4636190af475?w=800"
        imageName.contains("零件") -> "https://images.unsplash.com/photo-1581092160607-ee22621dd758?w=800"
        imageName.contains("改装") -> "https://images.unsplash.com/photo-1531746790731-6c087fecd65a?w=800"
        imageName.contains("比赛") -> "https://images.unsplash.com/photo-1511512578047-dfb367046420?w=800"
        imageName.contains("作品") -> "https://images.unsplash.com/photo-1563245372-f21724e3856d?w=800"
        imageName.contains("结构") -> "https://images.unsplash.com/photo-1509228468518-180dd4864904?w=800"
        else -> "https://images.unsplash.com/photo-1517976487492-5750f3195933?w=800"
    }
}

private fun loadCoursePages(course: Course, context: android.content.Context): List<CoursePage> {
    val planeDir = java.io.File("/app/src/plane_course").takeIf { it.exists() }
        ?: java.io.File(context.filesDir, "plane_course").takeIf { it.exists() }

    val candidateFiles = listOfNotNull(
        if (course.contentUrlOrPath.isNotEmpty()) java.io.File(course.contentUrlOrPath) else null,
        if (course.id.isNotEmpty()) java.io.File(course.id, "course.json") else null,
        if (planeDir != null) java.io.File(planeDir, "course.json") else null,
        java.io.File("/course.json").takeIf { it.exists() }
    )

    for (file in candidateFiles) {
        if (file.exists() && file.isFile) {
            try {
                val jsonStr = file.readText()
                val jsonObj = org.json.JSONObject(jsonStr)
                val pagesArr = jsonObj.optJSONArray("pages")
                if (pagesArr != null && pagesArr.length() > 0) {
                    val pageList = mutableListOf<CoursePage>()
                    for (i in 0 until pagesArr.length()) {
                        val p = pagesArr.getJSONObject(i)
                        val type = p.optString("type", "讲解页")
                        val text = p.optString("text", "")
                        val action = p.optString("action", "")
                        val duration = p.optLong("duration", 5000L)
                        val image = p.optString("image", "")
                        val question = if (p.has("question")) p.optString("question") else null
                        val options = if (p.has("options")) {
                            val opts = p.optJSONArray("options")
                            val list = mutableListOf<String>()
                            if (opts != null) {
                                for (j in 0 until opts.length()) {
                                    list.add(opts.getString(j))
                                }
                            }
                            list
                        } else null
                        val correct = p.optInt("correct", 0)
                        val successText = p.optString("successText", "答对啦，你听课真认真！")
                        val failText = p.optString("failText", "不对哦，再想一想我们刚才搭了什么？")

                        pageList.add(
                            CoursePage(
                                type = type,
                                text = text,
                                action = action,
                                duration = duration,
                                image = image,
                                question = question,
                                options = options,
                                correct = correct,
                                successText = successText,
                                failText = failText
                            )
                        )
                    }
                    if (pageList.isNotEmpty()) {
                        return pageList
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
    return getAirplaneCoursePages()
}
