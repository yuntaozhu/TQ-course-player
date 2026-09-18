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
import androidx.compose.ui.draw.scale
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
import com.example.robot.RobotHardwareController
import com.example.ui.ClassroomCommand
import com.example.ui.CourseViewModel
import com.example.ui.PlaybackMode
import com.example.ui.playback.PlaybackModeState
import com.example.utils.SpeechUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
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
    val failText: String = "",
    val audio: String = ""
)

data class AiChatMessage(
    val sender: String, // "user" or "assistant"
    val content: String
)

@Composable
fun CourseSlidesPlayer(
    course: Course,
    viewModel: CourseViewModel,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val coroutineScope = rememberCoroutineScope()
    
    val currentMode by viewModel.currentMode.collectAsState()
    val autoReadOnFlip by viewModel.autoReadOnFlip.collectAsState()
    val modeHandler by viewModel.modeHandler.collectAsState()
    val hardwareController = remember(context) { RobotHardwareController(context) }

    DisposableEffect(Unit) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            RobotHardwareManager.resetAllHardware(context)
        }
    }

    val pages = remember(course) { loadCoursePages(course, context) }
    
    // Determine local resource directory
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
    var currentPageIndex by remember { mutableIntStateOf(0) }
    var selectedOption by remember { mutableStateOf<Int?>(null) }
    var answerSubmitted by remember { mutableStateOf(false) }
    
    // Voice Control State
    var isVoiceControlActive by remember { mutableStateOf(true) }
    var lastHeardCommand by remember { mutableStateOf("🎙️ 语音控制就绪") }
    var lastProcessedCommand by remember { mutableStateOf("") }
    var lastCommandTimestamp by remember { mutableLongStateOf(0L) }

    // Auto Mode Timer State
    var autoNextTimerSeconds by remember { mutableIntStateOf(60) }
    var isTimerActive by remember { mutableStateOf(false) }
    var isTimerPausedByTeacher by remember { mutableStateOf(false) }

    val currentPage = pages[currentPageIndex]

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

    // Use a reference to VoicePageController to avoid circular dependency in handleVoiceCommand
    var voicePageControllerRef by remember { mutableStateOf<VoicePageController?>(null) }

    // Background Music (BGM) Player state
    var bgmPlayer by remember { mutableStateOf<android.media.MediaPlayer?>(null) }
    var currentVideoView by remember { mutableStateOf<android.widget.VideoView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            bgmPlayer?.let {
                try {
                    if (it.isPlaying) it.stop()
                    it.release()
                } catch (_: Exception) {}
            }
            bgmPlayer = null
        }
    }

    // Unified voice speak helper with Audio Ducking & Voice Listening mute/unmute
    val speakPageText: (String, (() -> Unit)?) -> Unit = { text, onDone ->
        bgmPlayer?.let {
            try { it.setVolume(0.05f, 0.05f) } catch (_: Exception) {} // Duck to 5%
        }
        voicePageControllerRef?.setMute(true)
        RobotHardwareManager.speakViaCloudApi(
            context = context,
            text = text,
            onStart = {
                voicePageControllerRef?.setMute(true)
                bgmPlayer?.let {
                    try { it.setVolume(0.05f, 0.05f) } catch (_: Exception) {}
                }
            },
            onFinished = {
                voicePageControllerRef?.setMute(false)
                bgmPlayer?.let {
                    try { it.setVolume(0.2f, 0.2f) } catch (_: Exception) {} // Restore to 20%
                }
                onDone?.invoke()
            }
        )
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

                // Speak response via cloud API with BGM audio ducking & muting
                speakPageText(reply, null)

                // Trigger robot action
                hardwareController.executeAction(action ?: "wave_hand;head_up;head_center")
            }
        }
    }

    val handleVoiceCommand: (String) -> Unit = { spoken ->
        val now = System.currentTimeMillis()
        val normalized = spoken.lowercase().trim()
        
        if (normalized == lastProcessedCommand && (now - lastCommandTimestamp < 500)) {
            // Ignore
        } else {
            lastProcessedCommand = normalized
            lastCommandTimestamp = now
            lastHeardCommand = "🎙️ 识别到：\"$spoken\""
            
            when {
                normalized.contains("上一页") || normalized.contains("返回") -> {
                    if (currentPageIndex > 0) {
                        if (currentMode == PlaybackMode.AUTO) isTimerPausedByTeacher = true
                        currentPageIndex--
                        selectedOption = null
                        answerSubmitted = false
                        RobotHardwareManager.controlHand(context, 1) // Left arm up
                    }
                }
                normalized.contains("下一页") || normalized.contains("继续") -> {
                    if (currentPageIndex < pages.size - 1) {
                        if (currentMode == PlaybackMode.AUTO) isTimerPausedByTeacher = true
                        currentPageIndex++
                        selectedOption = null
                        answerSubmitted = false
                        RobotHardwareManager.controlHand(context, 4) // Right arm up
                    } else {
                        onClose()
                    }
                }
                normalized.contains("朗读") || normalized.contains("读一下") -> {
                    speakPageText(currentPage.text, null)
                }
                normalized.contains("小i") || normalized.contains("探奇") || normalized.contains("唤醒") -> {
                    speakPageText("小朋友你好，我是探奇AI！请说上一页或下一页控制课件。", null)
                    RobotHardwareManager.controlHand(context, 4)
                }
            }
        }
    }

    val currentHandleVoiceCommand by rememberUpdatedState(handleVoiceCommand)

    val voicePageController = remember(context) {
        val vpc = VoicePageController(context, null) { commandType ->
            if (isVoiceControlActive && currentMode == PlaybackMode.VOICE) {
                when (commandType) {
                    "PREV" -> currentHandleVoiceCommand("上一页")
                    "NEXT" -> currentHandleVoiceCommand("下一页")
                    "READ" -> currentHandleVoiceCommand("朗读")
                    "CLOSE" -> currentHandleVoiceCommand("返回")
                    "WAKE" -> currentHandleVoiceCommand("小i")
                }
            }
        }
        voicePageControllerRef = vpc
        vpc
    }

    DisposableEffect(voicePageController) {
        voicePageController.startListening()
        onDispose {
            voicePageController.stopListening()
        }
    }

    // Auto Mode Timer Logic
    LaunchedEffect(isTimerActive, isTimerPausedByTeacher) {
        if (isTimerActive && !isTimerPausedByTeacher) {
            while (autoNextTimerSeconds > 0) {
                delay(1000)
                autoNextTimerSeconds--
            }
            if (autoNextTimerSeconds == 0 && isTimerActive) {
                if (currentPageIndex < pages.size - 1) {
                    currentPageIndex++
                    selectedOption = null
                    answerSubmitted = false
                } else {
                    onClose()
                }
            }
        }
    }

    // Listen to Remote Commands from ViewModel
    LaunchedEffect(Unit) {
        viewModel.classroomCommand.collectLatest { command ->
            val contextText = when (command) {
                is ClassroomCommand.NEXT, is ClassroomCommand.PREV, is ClassroomCommand.READ -> pages[currentPageIndex].text
                else -> null
            }

            // Handle UI actions and media controls
            when (command) {
                is ClassroomCommand.NEXT -> {
                    if (currentPageIndex < pages.size - 1) {
                        currentPageIndex++
                        selectedOption = null
                        answerSubmitted = false
                    } else {
                        onClose()
                    }
                }
                is ClassroomCommand.PREV -> {
                    if (currentPageIndex > 0) {
                        currentPageIndex--
                        selectedOption = null
                        answerSubmitted = false
                    }
                }
                is ClassroomCommand.READ -> {
                    // Smart OK button toggle for video/audio play/pause, or reading
                    var handled = false
                    currentVideoView?.let { video ->
                        try {
                            if (video.isPlaying) {
                                video.pause()
                            } else {
                                video.start()
                            }
                            handled = true
                        } catch (_: Exception) {}
                    }
                    if (!handled) {
                        bgmPlayer?.let { bgm ->
                            try {
                                if (bgm.isPlaying) {
                                    bgm.pause()
                                } else {
                                    bgm.start()
                                }
                                handled = true
                            } catch (_: Exception) {}
                        }
                    }
                    if (!handled) {
                        contextText?.let { speakPageText(it, null) }
                    }
                }
                is ClassroomCommand.STOP -> {
                    RobotHardwareManager.stopSpeaking()
                    bgmPlayer?.let {
                        try {
                            if (it.isPlaying) it.pause()
                        } catch (_: Exception) {}
                    }
                    modeHandler.onCommand(command, hardwareController, null)
                }
                else -> {
                    modeHandler.onCommand(command, hardwareController, contextText)
                }
            }
        }
    }

    // Execute Robot Hardware Action & TTS reading when page changes
    LaunchedEffect(currentPageIndex) {
        // Stop and release previous page's BGM
        bgmPlayer?.let {
            try {
                if (it.isPlaying) it.stop()
                it.release()
            } catch (_: Exception) {}
            bgmPlayer = null
        }

        // Immediately halt any previous page speech playback
        RobotHardwareManager.stopSpeaking()
        voicePageController.setMute(false)

        isTimerActive = false
        isTimerPausedByTeacher = false
        autoNextTimerSeconds = 60
        
        modeHandler.onPageChanged(hardwareController, pages[currentPageIndex].text, autoReadOnFlip)

        if (currentPage.action.isNotEmpty()) {
            hardwareController.executeAction(currentPage.action)
        }

        // Load and play BGM if specified
        val pageAudio = currentPage.audio
        if (pageAudio.isNotEmpty()) {
            val audioFile = java.io.File(courseDir, pageAudio)
            if (audioFile.exists()) {
                try {
                    val player = android.media.MediaPlayer().apply {
                        setAudioAttributes(
                            android.media.AudioAttributes.Builder()
                                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build()
                        )
                        setDataSource(audioFile.absolutePath)
                        isLooping = true
                        setVolume(0.2f, 0.2f) // Default BGM low volume (20%)
                        prepare()
                        start()
                    }
                    bgmPlayer = player
                } catch (e: Exception) {
                    android.util.Log.e("CourseSlidesPlayer", "Failed to play page BGM: $pageAudio", e)
                }
            }
        }
        
        val shouldRead = currentMode == PlaybackMode.AUTO || currentMode == PlaybackMode.VOICE || autoReadOnFlip
        if (shouldRead) {
            speakPageText(currentPage.text) {
                if (currentMode == PlaybackMode.AUTO) isTimerActive = true
            }
        } else if (currentMode == PlaybackMode.AUTO) {
            isTimerActive = true
        }
    }

    var dragOffsetX by remember { mutableStateOf(0f) }

    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        // Centered 4:3 content container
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
                                    if (currentMode == PlaybackMode.AUTO) isTimerPausedByTeacher = true
                                    currentPageIndex--
                                    selectedOption = null
                                    answerSubmitted = false
                                }
                            } else if (dragOffsetX < -40f) {
                                if (currentPageIndex < pages.size - 1) {
                                    if (currentMode == PlaybackMode.AUTO) isTimerPausedByTeacher = true
                                    currentPageIndex++
                                    selectedOption = null
                                    answerSubmitted = false
                                } else { onClose() }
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
                modifier = Modifier.fillMaxSize().padding(12.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Unified Header Bar
                GlobalPlaybackHeader(
                    viewModel = viewModel,
                    onClose = onClose,
                    onOpenAiAssistant = { showAiChatOverlay = true },
                    autoTimerContent = {
                        if (currentMode == PlaybackMode.AUTO) {
                            Surface(
                                color = if (isTimerPausedByTeacher) Color(0xFFB3261E) else Color(0xFF1E2822),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, if (isTimerPausedByTeacher) Color.White else Color(0xFF4CAF50))
                            ) {
                                Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(text = if (isTimerPausedByTeacher) "已暂停" else "${autoNextTimerSeconds}s", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    if (isTimerPausedByTeacher) {
                                        TextButton(onClick = { isTimerPausedByTeacher = false; isTimerActive = true }, contentPadding = PaddingValues(0.dp), modifier = Modifier.height(24.dp)) {
                                            Text("继续", color = Color.White, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                )

                // Media Container
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f).aspectRatio(4f / 3f).clip(RoundedCornerShape(16.dp)).background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    val assetFile = java.io.File(courseDir, currentPage.image)
                    if (currentPage.image.endsWith(".mp4", ignoreCase = true) && assetFile.exists()) {
                         AndroidView(
                             factory = { ctx -> 
                                 android.widget.VideoView(ctx).apply { 
                                     setVideoPath(assetFile.absolutePath)
                                     setOnPreparedListener { 
                                         it.isLooping = true
                                         start() 
                                     } 
                                     currentVideoView = this
                                 } 
                             }, 
                             modifier = Modifier.fillMaxSize(),
                             onRelease = {
                                 currentVideoView = null
                             }
                         )
                    } else {
                        AndroidView(factory = { android.widget.ImageView(it).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER } }, update = { com.bumptech.glide.Glide.with(it.context).load(if (assetFile.exists()) assetFile else getImageUrlForPage(currentPage.image)).fitCenter().into(it) }, modifier = Modifier.fillMaxSize())
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Bottom Narration
                Surface(color = Color(0xFF1E1B2E), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(text = "🤖 小Ai: ", color = Color(0xFFD0BCFF), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(text = currentPage.text, color = Color.White, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
                    }
                }

                if (currentPage.type == "互动题页" && currentPage.question != null && currentPage.options != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(text = currentPage.question!!, color = Color(0xFFFFD8E4), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        currentPage.options!!.forEachIndexed { index, option ->
                            Surface(modifier = Modifier.fillMaxWidth().clickable { if (!answerSubmitted) selectedOption = index }, shape = RoundedCornerShape(8.dp), color = if (selectedOption == index) Color(0xFF6750A4) else Color(0xFF1D192B)) {
                                Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = selectedOption == index, onClick = { if (!answerSubmitted) selectedOption = index })
                                    Text(text = "${('A' + index)}. $option", color = Color.White, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Voice Status Bar
                Surface(modifier = Modifier.fillMaxWidth().clickable { showVoiceSimulatorDialog = true }, shape = RoundedCornerShape(10.dp), color = if (isVoiceControlActive) Color(0xFF1E2822) else Color(0xFF2B2640), border = BorderStroke(1.dp, if (isVoiceControlActive) Color(0xFF4CAF50) else Color(0xFF4A4458))) {
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(if (isVoiceControlActive) Color(0xFF4CAF50) else Color.Gray))
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(Icons.Default.Mic, contentDescription = null, tint = if (isVoiceControlActive) Color(0xFF81C784) else Color.Gray, modifier = Modifier.size(16.dp))
                            Text(text = lastHeardCommand, color = Color(0xFFE8DEF8), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                // Nav Buttons
                Row(modifier = Modifier.fillMaxWidth().background(Color(0xFF1D192B), RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { if (currentPageIndex > 0) { if (currentMode == PlaybackMode.AUTO) isTimerPausedByTeacher = true; currentPageIndex-- } }, enabled = currentPageIndex > 0, colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) { Text("上一页") }
                    Text(text = "${currentPageIndex + 1} / ${pages.size}", color = Color(0xFFD0BCFF), fontWeight = FontWeight.Bold)
                    Button(onClick = { if (currentPageIndex < pages.size - 1) { if (currentMode == PlaybackMode.AUTO) isTimerPausedByTeacher = true; currentPageIndex++ } else onClose() }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6750A4))) { Text(if (currentPageIndex < pages.size - 1) "下一页" else "完成") }
                }
            }
        }

        // Overlays
        if (showAiChatOverlay) {
            Surface(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.75f)), color = Color.Transparent) {
                Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Card(modifier = Modifier.fillMaxWidth(0.92f).fillMaxHeight(0.85f), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF1D192B)), border = BorderStroke(1.dp, Color(0xFF6750A4))) {
                        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.SmartToy, null, tint = Color(0xFFD0BCFF)); Text("探奇AI随堂助手", color = Color.White, fontWeight = FontWeight.Bold) }
                                IconButton(onClick = { showAiChatOverlay = false }) { Icon(Icons.Default.Close, null, tint = Color.White) }
                            }
                            LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) { items(aiChatMessages) { msg -> Surface(color = if (msg.sender == "user") Color(0xFF6750A4) else Color(0xFF2B2640), shape = RoundedCornerShape(12.dp)) { Text(msg.content, color = Color.White, modifier = Modifier.padding(12.dp)) } } }
                            OutlinedTextField(value = userPromptInput, onValueChange = { userPromptInput = it }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), singleLine = true)
                        }
                    }
                }
            }
        }
        
        if (showVoiceSimulatorDialog) {
             AlertDialog(
                onDismissRequest = { showVoiceSimulatorDialog = false },
                containerColor = Color(0xFF1D192B),
                title = { Text("🎙️ 语音调试", color = Color.White) },
                text = { Column { Button(onClick = { handleVoiceCommand("上一页"); showVoiceSimulatorDialog = false }) { Text("上一页") }; Button(onClick = { handleVoiceCommand("下一页"); showVoiceSimulatorDialog = false }) { Text("下一页") } } },
                confirmButton = { TextButton(onClick = { showVoiceSimulatorDialog = false }) { Text("关闭") } }
             )
        }
    }
}

private suspend fun fetchTanqiAiResponse(userQuery: String, pageContext: String, questionContext: String?): Pair<String, String?> {
    return withContext(Dispatchers.IO) {
        try {
            val url = java.net.URL("https://tanqibot.up.railway.app/api/device/v1/chat")
            val conn = url.openConnection() as java.net.HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.doOutput = true
            val bodyJson = JSONObject().apply { put("text", "Context: $pageContext Query: $userQuery") }
            conn.outputStream.use { it.write(bodyJson.toString().toByteArray()) }
            val resText = conn.inputStream.bufferedReader().use { it.readText() }
            val resObj = JSONObject(resText)
            Pair(resObj.optString("reply", "小探奇听到啦！"), resObj.optString("action", null))
        } catch (e: Exception) {
            Pair("连接 AI 服务器失败，请检查网络。", null)
        }
    }
}

private fun getImageUrlForPage(imageName: String): String {
    return "https://images.unsplash.com/photo-1517976487492-5750f3195933?w=800"
}

private fun loadCoursePages(course: Course, context: android.content.Context): List<CoursePage> {
    val planeDir = java.io.File(context.filesDir, "plane_course")
    val file = java.io.File(planeDir, "course.json")
    if (file.exists()) {
        try {
            val jsonStr = file.readText()
            val jsonObj = JSONObject(jsonStr)
            val pagesArr = jsonObj.optJSONArray("pages")
            if (pagesArr != null) {
                val list = mutableListOf<CoursePage>()
                for (i in 0 until pagesArr.length()) {
                    val p = pagesArr.getJSONObject(i)
                    list.add(CoursePage(
                        type = p.optString("type", "讲解页"),
                        text = p.optString("text", ""),
                        action = p.optString("action", ""),
                        duration = p.optLong("duration", 5000L),
                        image = p.optString("image", ""),
                        audio = p.optString("audio", "")
                    ))
                }
                if (list.isNotEmpty()) return list
            }
        } catch (e: Exception) {}
    }
    return getAirplaneCoursePages()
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
            text = "那 we 今天就来搭建一个飞机发射器,看一看哪个小朋友的飞机飞得最远. 小朋友,请你们观察一下发射器是由几部分组成的呢?",
            action = "",
            duration = 5000L,
            image = "发射器图.png"
        ),
        CoursePage(
            type = "讲解页",
            text = "发射器分为支架和发射装置两个部分. 小朋友们,你们清楚发射器的各部分了吗?太棒了,现在请小朋友们大眼睛向前看、小手放在膝盖上,小嘴巴保持安静。",
            action = "",
            duration = 5000L,
            image = "分部图.png"
        ),
        CoursePage(
            type = "讲解页",
            text = "首先请将零件宝箱盖子打开放在桌子上. 接下来,请根据零件清单,找出搭建飞机发射器所需要的对应零件,分类并整齐的放在盖子上!小朋友们,零件都找全了吗?",
            action = "",
            duration = 5000L,
            image = "零件.png"
        ),
        CoursePage(
            type = "讲解页",
            text = "非常棒,请你们将装有零件的盖子扣回宝箱上. 搭建的时候请小朋友们先仔细观察老师是怎样操作的,等老师讲完小朋友们再动手操作,好不好呀?小朋友们太棒啦,下面我们开始神奇的搭建之旅吧!",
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
            text = "接下来让我们来进行飞机飞行比赛吧!请每一组小朋友从老师手中领取纸飞机,拉动皮筋连接在小齿轮上,并将飞机放置在皮筋上,当老师喊出3、2、1的时候,就打开短梁,飞机就能飞出去了. 准备好了吗?",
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
            text = "刚刚谁的飞机发射的最远,获得胜利了呢?快快举起你的小手让老师看一下吧. 哇,有这么多小朋友呀,你们可太厉害!为你们鼓掌哦!",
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
            text = "今天搭建的飞机发射器,主要分为支架 and 发射装置. 我们利用了皮筋的弹力使飞机飞得更远. 还用到了棘轮、棘爪机构,让齿轮只能往一个方向转动. 你们记住了吗?",
            action = "",
            duration = 8000L,
            image = "结构图.png"
        ),
        CoursePage(
            type = "讲解页",
            text = "请各位小朋友回家和爸爸妈妈分享一下今天的作品,并一起折一个纸飞机比比看. 最后,让我们挥挥小手一起说再见吧!",
            action = "shake_head",
            duration = 5000L,
            image = "作品图.png"
        )
    )
}
