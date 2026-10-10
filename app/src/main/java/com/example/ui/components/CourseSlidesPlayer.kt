package com.example.ui.components

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.runtime.key
import com.example.data.Course
import com.example.robot.RobotHardwareController
import com.example.service.RobotHardwareManager
import com.example.service.VoicePageController
import com.example.ui.ClassroomCommand
import com.example.ui.CourseViewModel
import com.example.ui.PlaybackMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.resume

data class CoursePage(
    val type: String,
    val text: String,
    val action: String = "",
    val duration: Long = 5000L,
    val wait: Boolean = true,
    val image: String = "",
    val question: String? = null,
    val options: List<String>? = null,
    val correct: Int = 0,
    val successText: String = "",
    val failText: String = "",
    val audio: String = ""
)

data class AiChatMessage(
    val sender: String,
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
            hardwareController.resetPageTurnState()
            RobotHardwareManager.resetAllHardware(context)
        }
    }

    val pages = remember(course) { loadCoursePages(course, context) }

    val courseDir = remember(course) {
        resolveCourseDir(course, context)
    }

    val courseVoiceByPage = remember(courseDir) { loadCourseVoice(courseDir) }

    var currentPageIndex by remember { mutableIntStateOf(0) }
    var selectedOption by remember { mutableStateOf<Int?>(null) }
    var answerSubmitted by remember { mutableStateOf(false) }
    var eliminatedOptions by remember { mutableStateOf(setOf<Int>()) }
    var wrongFlashIndex by remember { mutableStateOf<Int?>(null) }
    /** 本次进页来自老师翻页：延迟落地，并附带抬/落手势。 */
    val teacherFlipRef = remember { mutableStateOf(false) }

    var isVoiceControlActive by remember { mutableStateOf(true) }
    var lastHeardCommand by remember { mutableStateOf("🎙️ 语音控制就绪") }

    // Auto mode: countdown in seconds derived from page.duration
    var autoNextTimerSeconds by remember { mutableIntStateOf(0) }
    var isTimerActive by remember { mutableStateOf(false) }
    var isTimerPausedByTeacher by remember { mutableStateOf(false) }
    var pendingVideoAutoAdvance by remember { mutableStateOf(false) }
    var videoPaused by remember { mutableStateOf(false) }
    val narrationScroll = rememberScrollState()

    val currentPage = pages.getOrElse(currentPageIndex) { pages.first() }

    var showAiChatOverlay by remember { mutableStateOf(false) }
    var aiChatMessages by remember {
        mutableStateOf(
            listOf(
                AiChatMessage(
                    "assistant",
                    "你好呀！我是探奇AI机器人助教。今天我们在学习《${course.title}》，有什么关于搭建或科学原理的问题，随时问我哦！🤖"
                )
            )
        )
    }
    var userPromptInput by remember { mutableStateOf("") }
    var isAiLoading by remember { mutableStateOf(false) }
    var showVoiceSimulatorDialog by remember { mutableStateOf(false) }

    var voicePageControllerRef by remember { mutableStateOf<VoicePageController?>(null) }
    var bgmPlayer by remember { mutableStateOf<android.media.MediaPlayer?>(null) }
    var currentVideoView by remember { mutableStateOf<android.widget.VideoView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            releaseMediaPlayer(bgmPlayer)
            bgmPlayer = null
        }
    }

    fun duckBgm(low: Boolean) {
        bgmPlayer?.let {
            try {
                val v = if (low) 0.05f else 0.2f
                it.setVolume(v, v)
            } catch (_: Exception) {
            }
        }
    }

    fun beginSpeak(text: String, onDone: (() -> Unit)?, localFiles: List<File>?) {
        duckBgm(true)
        voicePageControllerRef?.setMute(true)
        val onStart: () -> Unit = {
            voicePageControllerRef?.setMute(true)
            duckBgm(true)
        }
        val onFinished = {
            voicePageControllerRef?.setMute(false)
            duckBgm(false)
            if (onDone != null) {
                onDone()
            }
        }
        if (!localFiles.isNullOrEmpty()) {
            RobotHardwareManager.speakLocalFiles(
                files = localFiles,
                onStart = onStart,
                onFinished = onFinished
            )
        } else {
            RobotHardwareManager.speakViaCloudApi(
                context = context,
                text = text,
                onStart = onStart,
                onFinished = onFinished
            )
        }
    }

    val speakPageText: (String, (() -> Unit)?) -> Unit = { text, onDone ->
        beginSpeak(text, onDone, localFiles = null)
    }

    fun speakPageNarration(pageIndex: Int, text: String, onDone: (() -> Unit)?) {
        val files = resolveNarrationVoiceFiles(courseDir, courseVoiceByPage, pageIndex, text)
        if (files != null) {
            android.util.Log.i("CourseSlidesPlayer", "Speak local voice page=$pageIndex files=${files.size}")
        }
        beginSpeak(text, onDone, files)
    }

    fun speakPageFeedback(pageIndex: Int, ok: Boolean, text: String, onDone: (() -> Unit)?) {
        val files = resolveFeedbackVoiceFiles(courseDir, courseVoiceByPage, pageIndex, ok, text)
        if (files != null) {
            android.util.Log.i("CourseSlidesPlayer", "Speak local feedback page=$pageIndex ok=$ok")
        }
        beginSpeak(text, onDone, files)
    }

    suspend fun speakAndAwait(pageIndex: Int, text: String) {
        if (text.isBlank()) return
        suspendCancellableCoroutine { cont ->
            var resumed = false
            fun finish() {
                if (!resumed) {
                    resumed = true
                    cont.resume(Unit)
                }
            }
            speakPageNarration(pageIndex, text) { finish() }
            cont.invokeOnCancellation {
                RobotHardwareManager.stopSpeaking()
                finish()
            }
        }
    }

    fun goToPage(index: Int, fromTeacher: Boolean = false) {
        if (index !in pages.indices) return
        teacherFlipRef.value = fromTeacher
        if (fromTeacher) {
            RobotHardwareManager.stopSpeaking()
            isTimerActive = false
        }
        currentPageIndex = index
        selectedOption = null
        answerSubmitted = false
        eliminatedOptions = emptySet()
        wrongFlashIndex = null
    }

    fun pauseAutoIfNeeded() {
        if (modeHandler.pauseAutoOnManualNav()) {
            isTimerPausedByTeacher = true
            isTimerActive = false
        }
    }

    fun submitQuizAnswer(optIndex: Int) {
        val page = pages.getOrNull(currentPageIndex) ?: return
        if (page.type != "互动题页" || answerSubmitted) return
        if (optIndex !in (page.options?.indices ?: IntRange.EMPTY)) return
        if (optIndex in eliminatedOptions) return

        val ok = optIndex == page.correct
        val feedback = if (ok) {
            page.successText.ifBlank { "答对啦！" }
        } else {
            page.failText.ifBlank { "再想一想～" }
        }
        lastHeardCommand = "🎙️ 选择了 ${('A' + optIndex)}"
        if (ok) {
            selectedOption = optIndex
            wrongFlashIndex = null
            answerSubmitted = true
            speakPageFeedback(currentPageIndex, true, feedback, null)
            val praise = "raise_hand;sleep|1400;nod_head;sleep|600;hand_reset"
            hardwareController.rememberActionPose(praise)
            coroutineScope.launch {
                hardwareController.executeAction(praise)
            }
            return
        }

        selectedOption = optIndex
        wrongFlashIndex = optIndex
        speakPageFeedback(currentPageIndex, false, feedback, null)
        coroutineScope.launch {
            hardwareController.executeAction("shake_head")
            delay(700)
            if (pages.getOrNull(currentPageIndex)?.type != "互动题页") return@launch
            eliminatedOptions = eliminatedOptions + optIndex
            if (selectedOption == optIndex) selectedOption = null
            if (wrongFlashIndex == optIndex) wrongFlashIndex = null
        }
    }

    /**
     * 统一课堂指令入口：语音 / 遥控 / 触屏 / 调试面板都走这里。
     * @param fromTeacher 老师主动操作（会暂停自动上课倒计时）
     */
    fun dispatchCommand(command: ClassroomCommand, fromTeacher: Boolean = true) {
        if (fromTeacher) pauseAutoIfNeeded()

        when (command) {
            is ClassroomCommand.NEXT -> {
                if (currentPageIndex < pages.size - 1) {
                    goToPage(currentPageIndex + 1, fromTeacher = true)
                } else {
                    onClose()
                }
            }
            is ClassroomCommand.PREV -> {
                if (currentPageIndex > 0) {
                    goToPage(currentPageIndex - 1, fromTeacher = true)
                }
            }
            is ClassroomCommand.READ -> {
                var handled = false
                currentVideoView?.let { video ->
                    try {
                        if (video.isPlaying) video.pause() else video.start()
                        handled = true
                    } catch (_: Exception) {
                    }
                }
                if (!handled) {
                    bgmPlayer?.let { bgm ->
                        try {
                            if (bgm.isPlaying) bgm.pause() else bgm.start()
                            handled = true
                        } catch (_: Exception) {
                        }
                    }
                }
                if (!handled) {
                    val page = pages[currentPageIndex]
                    speakPageNarration(currentPageIndex, page.text, null)
                }
            }
            is ClassroomCommand.STOP -> {
                RobotHardwareManager.stopSpeaking()
                bgmPlayer?.let {
                    try {
                        if (it.isPlaying) it.pause()
                    } catch (_: Exception) {
                    }
                }
                isTimerPausedByTeacher = true
                isTimerActive = false
                modeHandler.onHardwareCue(command, hardwareController)
            }
            is ClassroomCommand.PRAISE -> {
                modeHandler.onHardwareCue(command, hardwareController)
            }
            is ClassroomCommand.EMERGENCY_STOP -> {
                RobotHardwareManager.stopSpeaking()
                isTimerActive = false
                isTimerPausedByTeacher = true
                modeHandler.onHardwareCue(command, hardwareController)
            }
            is ClassroomCommand.WAKE -> {
                lastHeardCommand = "🎙️ 已唤醒，请说指令"
                speakPageText("小朋友你好，我是探奇AI！请说上一页、下一页或朗读。", null)
                modeHandler.onHardwareCue(command, hardwareController)
            }
            is ClassroomCommand.CLOSE -> onClose()
            is ClassroomCommand.SELECT -> submitQuizAnswer(command.index)
        }
    }

    val dispatchState by rememberUpdatedState<(ClassroomCommand, Boolean) -> Unit> { cmd, fromTeacher ->
        dispatchCommand(cmd, fromTeacher)
    }
    val modeHandlerState by rememberUpdatedState(modeHandler)
    val currentModeState by rememberUpdatedState(currentMode)
    val voiceActiveState by rememberUpdatedState(isVoiceControlActive)

    val voicePageController = remember(context) {
        val vpc = VoicePageController(context, null) { commandType ->
            if (voiceActiveState && currentModeState == PlaybackMode.VOICE) {
                lastHeardCommand = "🎙️ 识别到：$commandType"
                val cmd = when (commandType) {
                    "PREV" -> ClassroomCommand.PREV
                    "NEXT" -> ClassroomCommand.NEXT
                    "READ" -> ClassroomCommand.READ
                    "CLOSE" -> ClassroomCommand.CLOSE
                    "WAKE" -> ClassroomCommand.WAKE
                    "SELECT_A" -> ClassroomCommand.SELECT(0)
                    "SELECT_B" -> ClassroomCommand.SELECT(1)
                    "SELECT_C" -> ClassroomCommand.SELECT(2)
                    "SELECT_D" -> ClassroomCommand.SELECT(3)
                    "PRAISE" -> ClassroomCommand.PRAISE
                    else -> null
                }
                cmd?.let { dispatchState(it, true) }
            }
        }
        voicePageControllerRef = vpc
        vpc
    }

    // 仅语音模式开麦
    DisposableEffect(voicePageController, currentMode, isVoiceControlActive) {
        val shouldListen =
            modeHandler.shouldListenVoice() && isVoiceControlActive && currentMode == PlaybackMode.VOICE
        if (shouldListen) {
            lastHeardCommand = "🎙️ 语音模式就绪（探奇 / 下一页 / 朗读）"
            voicePageController.startListening()
        } else {
            voicePageController.stopListening()
            lastHeardCommand = when (currentMode) {
                PlaybackMode.AUTO -> "🤖 自动上课中（语音已关闭）"
                PlaybackMode.MANUAL_REMOTE -> "🎮 遥控模式（语音已关闭）"
                PlaybackMode.VOICE -> "🎙️ 麦克风已关闭"
            }
        }
        onDispose { voicePageController.stopListening() }
    }

    LaunchedEffect(currentPageIndex, pages) {
        val page = pages.getOrNull(currentPageIndex) ?: return@LaunchedEffect
        voicePageController.setExtraPhrases(
            if (page.type == "互动题页") page.options.orEmpty() else emptyList()
        )
    }

    DisposableEffect(voicePageController) {
        onDispose { voicePageController.release() }
    }

    // 切模式：停读、停表；若切到自动/遥控自动朗读则对当前页开讲（首帧跳过，避免与进页逻辑重复播报）
    var previousMode by remember { mutableStateOf<PlaybackMode?>(null) }
    LaunchedEffect(currentMode) {
        val prev = previousMode
        previousMode = currentMode
        if (prev == null) return@LaunchedEffect

        RobotHardwareManager.stopSpeaking()
        isTimerActive = false
        isTimerPausedByTeacher = false
        hardwareController.resetPageTurnState()
        RobotHardwareManager.resetAllHardware(context)

        val page = pages.getOrNull(currentPageIndex) ?: return@LaunchedEffect
        val policy = modeHandlerState
        val isQuiz = page.type == "互动题页"
        val canAutoAdvance = policy.shouldAutoAdvance() && !(isQuiz && policy.holdOnQuizPage())
        val durationSec = ((page.duration.coerceAtLeast(1000L) + 999) / 1000L).toInt()
        autoNextTimerSeconds = durationSec

        if (policy.shouldAutoRead(autoReadOnFlip) && page.text.isNotBlank()) {
            if (page.wait) {
                speakAndAwait(currentPageIndex, page.text)
                if (canAutoAdvance) {
                    autoNextTimerSeconds = durationSec
                    isTimerActive = true
                }
            } else {
                speakPageNarration(currentPageIndex, page.text, null)
                if (canAutoAdvance) {
                    autoNextTimerSeconds = durationSec
                    isTimerActive = true
                }
            }
        } else if (canAutoAdvance) {
            isTimerActive = true
        }
    }

    // 进页：老师翻页先等连点结束，再抬/落手臂并执行本页动作；自动翻页只做本页动作
    LaunchedEffect(currentPageIndex) {
        val fromTeacher = teacherFlipRef.value
        teacherFlipRef.value = false
        if (fromTeacher) delay(400)

        val page = pages.getOrNull(currentPageIndex) ?: return@LaunchedEffect
        val policy = modeHandlerState

        releaseMediaPlayer(bgmPlayer)
        bgmPlayer = null
        RobotHardwareManager.stopSpeaking()
        voicePageController.setMute(false)

        isTimerActive = false
        isTimerPausedByTeacher = false
        pendingVideoAutoAdvance = false
        videoPaused = false
        narrationScroll.scrollTo(0)

        val action = if (fromTeacher) {
            hardwareController.composeTeacherFlipAction(page.action)
        } else {
            page.action
        }
        if (action.isNotEmpty()) {
            hardwareController.executeAction(action)
        }

        val pageAudio = page.audio
        if (pageAudio.isNotEmpty()) {
            val audioFile = resolveAssetFile(courseDir, pageAudio)
            if (audioFile != null) {
                try {
                    val loopMusic = pageAudio.contains("音乐")
                    val player = android.media.MediaPlayer().apply {
                        setAudioAttributes(
                            android.media.AudioAttributes.Builder()
                                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                                .setContentType(
                                    if (loopMusic) android.media.AudioAttributes.CONTENT_TYPE_MUSIC
                                    else android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION
                                )
                                .build()
                        )
                        setDataSource(audioFile.absolutePath)
                        isLooping = loopMusic
                        setVolume(if (loopMusic) 0.25f else 0.8f, if (loopMusic) 0.25f else 0.8f)
                        prepare()
                        start()
                    }
                    bgmPlayer = player
                } catch (e: Exception) {
                    android.util.Log.e("CourseSlidesPlayer", "Failed to play page audio: $pageAudio", e)
                }
            }
        }

        val isQuiz = page.type == "互动题页"
        val canAutoAdvance = policy.shouldAutoAdvance() && !(isQuiz && policy.holdOnQuizPage())
        val isVideoPage = page.image.endsWith(".mp4", ignoreCase = true)
        // duration<=0：视频页等播完；否则按秒倒计时
        val durationSec = when {
            page.duration <= 0L -> 0
            else -> ((page.duration + 999) / 1000L).toInt().coerceAtLeast(1)
        }
        autoNextTimerSeconds = durationSec

        suspend fun startAutoAfterNarration() {
            if (!canAutoAdvance) return
            if (isVideoPage && page.duration <= 0L) {
                // 等 VideoView onCompletion（见下方 pendingVideoAutoAdvance）
                pendingVideoAutoAdvance = true
            } else {
                autoNextTimerSeconds = durationSec.coerceAtLeast(1)
                isTimerActive = true
            }
        }

        if (policy.shouldAutoRead(autoReadOnFlip) && page.text.isNotBlank()) {
            if (page.wait) {
                speakAndAwait(currentPageIndex, page.text)
                startAutoAfterNarration()
            } else {
                speakPageNarration(currentPageIndex, page.text, null)
                startAutoAfterNarration()
            }
        } else if (canAutoAdvance) {
            startAutoAfterNarration()
        }
    }

    // 自动上课倒计时（秒）—— 不要把 autoNextTimerSeconds 放进 key，否则每秒会重启协程
    LaunchedEffect(isTimerActive, isTimerPausedByTeacher) {
        if (!isTimerActive || isTimerPausedByTeacher) return@LaunchedEffect
        while (isTimerActive && !isTimerPausedByTeacher && autoNextTimerSeconds > 0) {
            delay(1000)
            if (isTimerActive && !isTimerPausedByTeacher && autoNextTimerSeconds > 0) {
                autoNextTimerSeconds--
            }
        }
        if (isTimerActive && !isTimerPausedByTeacher && autoNextTimerSeconds <= 0) {
            isTimerActive = false
            if (currentPageIndex < pages.size - 1) {
                goToPage(currentPageIndex + 1)
            } else {
                onClose()
            }
        }
    }

    // 遥控 / ViewModel 指令
    LaunchedEffect(Unit) {
        viewModel.classroomCommand.collectLatest { command ->
            dispatchState.invoke(command, true)
        }
    }

    var dragOffsetX by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0F0D17))
                .statusBarsPadding()
                .navigationBarsPadding()
                .pointerInput(currentPageIndex, currentMode) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            when {
                                dragOffsetX > 40f -> dispatchState(ClassroomCommand.PREV, true)
                                dragOffsetX < -40f -> dispatchState(ClassroomCommand.NEXT, true)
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
                GlobalPlaybackHeader(
                    viewModel = viewModel,
                    onClose = onClose,
                    onOpenAiAssistant = { showAiChatOverlay = true },
                    autoTimerContent = {
                        if (currentMode == PlaybackMode.AUTO) {
                            Surface(
                                color = if (isTimerPausedByTeacher) Color(0xFFB3261E) else Color(0xFF1E2822),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isTimerPausedByTeacher) Color.White else Color(0xFF4CAF50)
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = when {
                                            isTimerPausedByTeacher -> "已暂停"
                                            isTimerActive -> "${autoNextTimerSeconds}s"
                                            else -> "讲解中"
                                        },
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (isTimerPausedByTeacher) {
                                        TextButton(
                                            onClick = {
                                                isTimerPausedByTeacher = false
                                                isTimerActive = true
                                            },
                                            contentPadding = PaddingValues(0.dp),
                                            modifier = Modifier.height(24.dp)
                                        ) {
                                            Text("继续", color = Color.White, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .aspectRatio(4f / 3f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    val assetFile = resolveAssetFile(courseDir, currentPage.image)
                    if (currentPage.image.endsWith(".mp4", ignoreCase = true) && assetFile != null) {
                        val playOnce = currentPage.duration <= 0L
                        val pendingVideoState = rememberUpdatedState(pendingVideoAutoAdvance)
                        val dispatchVideoState = rememberUpdatedState(dispatchState)
                        fun toggleVideo() {
                            val video = currentVideoView ?: return
                            try {
                                if (video.isPlaying) {
                                    video.pause()
                                    videoPaused = true
                                } else {
                                    video.start()
                                    videoPaused = false
                                }
                            } catch (_: Exception) {
                            }
                        }
                        key(currentPageIndex, currentPage.image) {
                            AndroidView(
                                factory = { ctx ->
                                    android.widget.VideoView(ctx).apply {
                                        setVideoPath(assetFile.absolutePath)
                                        setOnPreparedListener { mp ->
                                            mp.isLooping = !playOnce
                                            start()
                                            videoPaused = false
                                        }
                                        setOnCompletionListener {
                                            videoPaused = true
                                            if (pendingVideoState.value) {
                                                pendingVideoAutoAdvance = false
                                                dispatchVideoState.value(ClassroomCommand.NEXT, false)
                                            }
                                        }
                                        setOnErrorListener { _, _, _ -> true }
                                        currentVideoView = this
                                    }
                                },
                                modifier = Modifier.fillMaxSize(),
                                onRelease = { currentVideoView = null }
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable { toggleVideo() }
                        )
                        Button(
                            onClick = { toggleVideo() },
                            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xCC1D192B))
                        ) {
                            Icon(
                                imageVector = if (videoPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (videoPaused) "播放" else "暂停",
                                tint = Color.White
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (videoPaused) "播放" else "暂停", color = Color.White)
                        }
                    } else {
                        AndroidView(
                            factory = {
                                android.widget.ImageView(it).apply {
                                    scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                                }
                            },
                            update = {
                                com.bumptech.glide.Glide.with(it.context)
                                    .load(assetFile ?: getImageUrlForPage(currentPage.image))
                                    .fitCenter()
                                    .into(it)
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Surface(
                    color = Color(0xFF1E1B2E),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 72.dp, max = 140.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(narrationScroll)
                            .padding(12.dp)
                    ) {
                        Text(
                            text = "🤖 小Ai",
                            color = Color(0xFFD0BCFF),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = currentPage.text,
                            color = Color.White,
                            fontSize = 15.sp,
                            lineHeight = 22.sp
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
                            if (index in eliminatedOptions) return@forEachIndexed
                            val flashingWrong = wrongFlashIndex == index
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (!answerSubmitted) {
                                            pauseAutoIfNeeded()
                                            submitQuizAnswer(index)
                                        }
                                    },
                                shape = RoundedCornerShape(8.dp),
                                color = when {
                                    flashingWrong -> Color(0xFFB3261E)
                                    selectedOption == index -> Color(0xFF6750A4)
                                    else -> Color(0xFF1D192B)
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = selectedOption == index && !flashingWrong,
                                        onClick = {
                                            if (!answerSubmitted) {
                                                pauseAutoIfNeeded()
                                                submitQuizAnswer(index)
                                            }
                                        }
                                    )
                                    Text(
                                        text = "${('A' + index)}. $option",
                                        color = Color.White,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // 模式状态条
                val statusActive = currentMode == PlaybackMode.VOICE && isVoiceControlActive
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (currentMode == PlaybackMode.VOICE) {
                                showVoiceSimulatorDialog = true
                            }
                        },
                    shape = RoundedCornerShape(10.dp),
                    color = when (currentMode) {
                        PlaybackMode.AUTO -> Color(0xFF1E2822)
                        PlaybackMode.VOICE -> if (statusActive) Color(0xFF1E2822) else Color(0xFF2B2640)
                        PlaybackMode.MANUAL_REMOTE -> Color(0xFF1A237E)
                    },
                    border = BorderStroke(
                        1.dp,
                        when (currentMode) {
                            PlaybackMode.AUTO -> Color(0xFF4CAF50)
                            PlaybackMode.VOICE -> if (statusActive) Color(0xFF4CAF50) else Color(0xFF4A4458)
                            PlaybackMode.MANUAL_REMOTE -> Color(0xFF90CAF9)
                        }
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(
                                    when (currentMode) {
                                        PlaybackMode.AUTO -> if (isTimerActive) Color(0xFF4CAF50) else Color(0xFFFFC107)
                                        PlaybackMode.VOICE -> if (statusActive) Color(0xFF4CAF50) else Color.Gray
                                        PlaybackMode.MANUAL_REMOTE -> Color(0xFF90CAF9)
                                    }
                                )
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        if (currentMode == PlaybackMode.VOICE) {
                            Icon(
                                Icons.Default.Mic,
                                contentDescription = null,
                                tint = if (statusActive) Color(0xFF81C784) else Color.Gray,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Text(
                            text = when (currentMode) {
                                PlaybackMode.AUTO ->
                                    if (isTimerPausedByTeacher) "🤖 自动已暂停 · 点「继续」或等讲解"
                                    else if (isTimerActive) "🤖 自动上课 · ${autoNextTimerSeconds}s 后翻页"
                                    else "🤖 自动上课 · 正在讲解"
                                PlaybackMode.VOICE -> lastHeardCommand
                                PlaybackMode.MANUAL_REMOTE ->
                                    "🎮 遥控模式 · 上一页/下一页 · 朗读并做本页动作"
                            },
                            color = Color(0xFFE8DEF8),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF1D192B), RoundedCornerShape(12.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { dispatchCommand(ClassroomCommand.PREV, true) },
                        enabled = currentPageIndex > 0,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                    ) { Text("上一页") }
                    Text(
                        text = "${currentPageIndex + 1} / ${pages.size}",
                        color = Color(0xFFD0BCFF),
                        fontWeight = FontWeight.Bold
                    )
                    Button(
                        onClick = { dispatchCommand(ClassroomCommand.NEXT, true) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6750A4))
                    ) {
                        Text(if (currentPageIndex < pages.size - 1) "下一页" else "完成")
                    }
                }
            }
        }

        if (showAiChatOverlay) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.75f)),
                color = Color.Transparent
            ) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        modifier = Modifier.fillMaxWidth(0.92f).fillMaxHeight(0.85f),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1D192B)),
                        border = BorderStroke(1.dp, Color(0xFF6750A4))
                    ) {
                        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.SmartToy, null, tint = Color(0xFFD0BCFF))
                                    Text("探奇AI随堂助手", color = Color.White, fontWeight = FontWeight.Bold)
                                }
                                IconButton(onClick = { showAiChatOverlay = false }) {
                                    Icon(Icons.Default.Close, null, tint = Color.White)
                                }
                            }
                            LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                items(aiChatMessages) { msg ->
                                    Surface(
                                        color = if (msg.sender == "user") Color(0xFF6750A4) else Color(0xFF2B2640),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text(msg.content, color = Color.White, modifier = Modifier.padding(12.dp))
                                    }
                                }
                            }
                            OutlinedTextField(
                                value = userPromptInput,
                                onValueChange = { userPromptInput = it },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(24.dp),
                                singleLine = true,
                                trailingIcon = {
                                    TextButton(
                                        onClick = {
                                            val q = userPromptInput.trim()
                                            if (q.isNotBlank() && !isAiLoading) {
                                                userPromptInput = ""
                                                aiChatMessages = aiChatMessages + AiChatMessage("user", q)
                                                isAiLoading = true
                                                coroutineScope.launch {
                                                    val (reply, action) = fetchTanqiAiResponse(
                                                        q,
                                                        currentPage.text,
                                                        currentPage.question
                                                    )
                                                    isAiLoading = false
                                                    aiChatMessages =
                                                        aiChatMessages + AiChatMessage("assistant", reply)
                                                    speakPageText(reply, null)
                                                    hardwareController.executeAction(
                                                        action ?: "wave_hand;head_up;head_center"
                                                    )
                                                }
                                            }
                                        }
                                    ) { Text("发送") }
                                }
                            )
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
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            dispatchCommand(ClassroomCommand.PREV)
                            showVoiceSimulatorDialog = false
                        }) { Text("上一页") }
                        Button(onClick = {
                            dispatchCommand(ClassroomCommand.NEXT)
                            showVoiceSimulatorDialog = false
                        }) { Text("下一页") }
                        Button(onClick = {
                            dispatchCommand(ClassroomCommand.READ)
                            showVoiceSimulatorDialog = false
                        }) { Text("朗读") }
                        Button(onClick = {
                            dispatchCommand(ClassroomCommand.WAKE)
                            showVoiceSimulatorDialog = false
                        }) { Text("唤醒") }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showVoiceSimulatorDialog = false }) { Text("关闭") }
                }
            )
        }
    }
}

private fun releaseMediaPlayer(player: android.media.MediaPlayer?) {
    player?.let {
        try {
            if (it.isPlaying) it.stop()
            it.release()
        } catch (_: Exception) {
        }
    }
}

private fun resolveCourseDir(course: Course, context: android.content.Context): File {
    // 1) contentUrlOrPath 指向 course.json → 父目录即课时根
    val content = File(course.contentUrlOrPath)
    if (content.isFile && content.name.endsWith(".json", true) && content.parentFile?.exists() == true) {
        return content.parentFile!!
    }
    // 2) content / id 本身是课时目录
    if (content.isDirectory) return content
    val byId = File(course.id)
    if (byId.isDirectory) return byId
    // 3) 内置演示
    val internal = File(context.filesDir, "plane_course")
    if (internal.exists()) return internal
    return internal
}

private fun resolveAssetFile(courseDir: File, relative: String): File? {
    if (relative.isBlank()) return null
    val direct = File(courseDir, relative)
    if (direct.exists()) return direct
    val inResource = File(courseDir, "resource/${File(relative).name}")
    if (inResource.exists()) return inResource
    val byName = File(courseDir, File(relative).name)
    if (byName.exists()) return byName
    return null
}

private suspend fun fetchTanqiAiResponse(
    userQuery: String,
    pageContext: String,
    questionContext: String?
): Pair<String, String?> = withContext(Dispatchers.IO) {
    try {
        val url = java.net.URL("${com.example.service.TanqiApiConfig.BASE_URL}/api/device/v1/chat")
        val conn = url.openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/json")
        conn.doOutput = true
        val bodyJson = JSONObject().apply {
            put("text", "Context: $pageContext Query: $userQuery")
        }
        conn.outputStream.use { it.write(bodyJson.toString().toByteArray()) }
        val resText = conn.inputStream.bufferedReader().use { it.readText() }
        val resObj = JSONObject(resText)
        Pair(resObj.optString("reply", "小探奇听到啦！"), resObj.optString("action", null))
    } catch (_: Exception) {
        Pair("连接 AI 服务器失败，请检查网络。", null)
    }
}

private fun getImageUrlForPage(imageName: String): String {
    return "https://images.unsplash.com/photo-1517976487492-5750f3195933?w=800"
}

private fun parsePagesFromJson(jsonStr: String): List<CoursePage> {
    val jsonObj = JSONObject(jsonStr)
    val pagesArr = jsonObj.optJSONArray("pages") ?: return emptyList()
    val list = mutableListOf<CoursePage>()
    for (i in 0 until pagesArr.length()) {
        val p = pagesArr.getJSONObject(i)
        val optionsArr = p.optJSONArray("options")
        val options = if (optionsArr != null) {
            List(optionsArr.length()) { idx -> optionsArr.getString(idx) }
        } else null
        list.add(
            CoursePage(
                type = p.optString("type", "讲解页"),
                text = p.optString("text", ""),
                action = p.optString("action", ""),
                duration = p.optLong("duration", 5000L),
                wait = p.optBoolean("wait", true),
                image = p.optString("image", ""),
                question = if (p.has("question")) p.optString("question").takeIf { it.isNotBlank() } else null,
                options = options,
                correct = p.optInt("correct", 0),
                successText = p.optString("successText", ""),
                failText = p.optString("failText", ""),
                audio = p.optString("audio", "")
            )
        )
    }
    return list
}

private data class CourseVoiceClip(
    val file: String,
    val text: String,
    val textHash: String = ""
)

private data class CourseVoicePage(
    val index: Int,
    val textHash: String,
    val segments: List<CourseVoiceClip>,
    val success: CourseVoiceClip? = null,
    val fail: CourseVoiceClip? = null
)

private fun courseVoiceTextHash(text: String): String {
    val norm = text.trim().replace(Regex("\\s+"), " ")
    val digest = MessageDigest.getInstance("SHA-256").digest(norm.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { b -> "%02x".format(b.toInt() and 0xff) }.take(16)
}

private fun parseVoiceClip(obj: JSONObject?): CourseVoiceClip? {
    if (obj == null) return null
    val file = obj.optString("file", "")
    if (file.isBlank()) return null
    return CourseVoiceClip(
        file = file,
        text = obj.optString("text", ""),
        textHash = obj.optString("textHash", "")
    )
}

private fun loadCourseVoice(courseDir: File): Map<Int, CourseVoicePage> {
    // 小i 优先 coursevoice_i.json；兼容旧目录里的 coursevoice.json
    val file = listOf("coursevoice_i.json", "coursevoice.json")
        .map { File(courseDir, it) }
        .firstOrNull { it.isFile }
    if (file == null) {
        android.util.Log.i(
            "CourseSlidesPlayer",
            "No coursevoice_i.json / coursevoice.json in ${courseDir.absolutePath}"
        )
        return emptyMap()
    }
    return try {
        val json = JSONObject(file.readText())
        val pagesArr = json.optJSONArray("pages") ?: return emptyMap()
        val map = linkedMapOf<Int, CourseVoicePage>()
        for (i in 0 until pagesArr.length()) {
            val p = pagesArr.getJSONObject(i)
            val segmentsArr = p.optJSONArray("segments")
            val segments = mutableListOf<CourseVoiceClip>()
            if (segmentsArr != null) {
                for (s in 0 until segmentsArr.length()) {
                    parseVoiceClip(segmentsArr.optJSONObject(s))?.let { segments += it }
                }
            }
            val index = p.optInt("index", i)
            map[index] = CourseVoicePage(
                index = index,
                textHash = p.optString("textHash", ""),
                segments = segments,
                success = parseVoiceClip(p.optJSONObject("success")),
                fail = parseVoiceClip(p.optJSONObject("fail"))
            )
        }
        android.util.Log.i(
            "CourseSlidesPlayer",
            "Loaded ${file.name} ${map.size} pages from ${file.absolutePath}"
        )
        map
    } catch (e: Exception) {
        android.util.Log.w("CourseSlidesPlayer", "Parse ${file.name} failed: ${file.absolutePath}", e)
        emptyMap()
    }
}

private fun existingVoiceFiles(courseDir: File, clips: List<CourseVoiceClip>): List<File>? {
    if (clips.isEmpty()) return null
    val files = clips.map { clip -> resolveAssetFile(courseDir, clip.file) }
    if (files.any { it == null || !it.isFile || it.length() <= 0L }) {
        android.util.Log.w("CourseSlidesPlayer", "Missing local voice files, fallback to cloud TTS")
        return null
    }
    return files.filterNotNull()
}

private fun resolveNarrationVoiceFiles(
    courseDir: File,
    voiceByPage: Map<Int, CourseVoicePage>,
    pageIndex: Int,
    text: String
): List<File>? {
    val page = voiceByPage[pageIndex] ?: return null
    val hash = courseVoiceTextHash(text)
    if (page.textHash.isNotBlank() && page.textHash != hash) {
        android.util.Log.w(
            "CourseSlidesPlayer",
            "Voice hash mismatch page=$pageIndex json=${page.textHash} now=$hash, fallback cloud"
        )
        return null
    }
    return existingVoiceFiles(courseDir, page.segments)
}

private fun resolveFeedbackVoiceFiles(
    courseDir: File,
    voiceByPage: Map<Int, CourseVoicePage>,
    pageIndex: Int,
    ok: Boolean,
    text: String
): List<File>? {
    val page = voiceByPage[pageIndex] ?: return null
    val clip = if (ok) page.success else page.fail
    if (clip == null) return null
    val expectedHash = clip.textHash.ifBlank { courseVoiceTextHash(clip.text) }
    val nowHash = courseVoiceTextHash(text)
    if (expectedHash.isNotBlank() && expectedHash != nowHash) {
        android.util.Log.w(
            "CourseSlidesPlayer",
            "Feedback voice hash mismatch page=$pageIndex ok=$ok, fallback cloud"
        )
        return null
    }
    return existingVoiceFiles(courseDir, listOf(clip))
}

/**
 * 打开某一课时，必须读取该课目录下的 course.json（由 MD 教案生成）。
 * 仅在完全找不到该课 JSON 时，才回退内置演示课。
 */
private fun loadCoursePages(course: Course, context: android.content.Context): List<CoursePage> {
    val candidates = linkedSetOf<File>()

    fun addJsonCandidate(f: File?) {
        if (f == null) return
        when {
            f.isFile && f.name.endsWith(".json", true) -> candidates += f
            f.isDirectory -> {
                candidates += File(f, "course.json")
                candidates += File(f, "manifest.json")
            }
        }
    }

    addJsonCandidate(File(course.contentUrlOrPath))
    addJsonCandidate(File(course.id))
    // contentUrlOrPath 已是 json 时，其父目录再探一次（防路径写成目录+json 混用）
    File(course.contentUrlOrPath).parentFile?.let { addJsonCandidate(it) }

    for (file in candidates) {
        if (!file.isFile) continue
        try {
            val list = parsePagesFromJson(file.readText())
            if (list.isNotEmpty()) {
                android.util.Log.i(
                    "CourseSlidesPlayer",
                    "Loaded ${list.size} pages from ${file.absolutePath} (course=${course.title})"
                )
                return list
            }
        } catch (e: Exception) {
            android.util.Log.w("CourseSlidesPlayer", "Parse failed: ${file.absolutePath}", e)
        }
    }

    android.util.Log.w(
        "CourseSlidesPlayer",
        "No course.json for ${course.title} / ${course.contentUrlOrPath}, fallback to builtin"
    )

    val builtin = File(context.filesDir, "plane_course/course.json")
    if (builtin.isFile) {
        try {
            val list = parsePagesFromJson(builtin.readText())
            if (list.isNotEmpty()) return list
        } catch (_: Exception) {
        }
    }

    try {
        context.assets.open("plane_course/course.json").bufferedReader().use {
            val list = parsePagesFromJson(it.readText())
            if (list.isNotEmpty()) return list
        }
    } catch (_: Exception) {
    }

    return getAirplaneCoursePages()
}

private fun getAirplaneCoursePages(): List<CoursePage> {
    return listOf(
        CoursePage(
            type = "讲解页",
            text = "小朋友们大家好，今天又到了机器人课程的时间了。今天我们要搭建什么作品呢？让我们一起来看一看吧！小朋友们，你们玩过这个玩具吗？没错，是纸飞机。小朋友们，你们知道怎么让纸飞机飞得更远吗？",
            action = "head_up;sleep|700;head_center",
            wait = true,
            duration = 7000L,
            image = "纸飞机图.png"
        ),
        CoursePage(
            type = "讲解页",
            text = "那我们今天就来搭建一个飞机发射器，看一看哪个小朋友的飞机飞得最远。小朋友，请你们观察一下发射器是由几部分组成的呢？",
            wait = true,
            duration = 5000L,
            image = "发射器图.png"
        ),
        CoursePage(
            type = "讲解页",
            text = "发射器分为支架和发射装置两个部分。小朋友们，你们清楚发射器的各部分了吗？太棒了，现在请小朋友们大眼睛向前看、小手放在膝盖上，小嘴巴保持安静。",
            wait = true,
            duration = 5000L,
            image = "分部图.png"
        ),
        CoursePage(
            type = "讲解页",
            text = "首先请将零件宝箱盖子打开放在桌子上。接下来，请根据零件清单，找出搭建飞机发射器所需要的对应零件，分类并整齐的放在盖子上！小朋友们，零件都找全了吗？",
            wait = true,
            duration = 5000L,
            image = "零件.png"
        ),
        CoursePage(
            type = "讲解页",
            text = "非常棒，请你们将装有零件的盖子扣回宝箱上。搭建的时候请小朋友们先仔细观察老师是怎样操作的，等老师讲完小朋友们再动手操作，好不好呀？小朋友们太棒啦，下面我们开始神奇的搭建之旅吧！",
            wait = true,
            duration = 8000L,
            image = "1.mp4"
        ),
        CoursePage(
            type = "讲解页",
            text = "小朋友们，你们的飞机发射器都搭建出来了吗？哇，你们可太棒了，下面请小朋友们发挥想象改装一下自己的作品吧。",
            action = "head_up;sleep|700;head_center",
            wait = true,
            duration = 5000L,
            image = "改装.png"
        ),
        CoursePage(
            type = "讲解页",
            text = "接下来让我们来进行飞机飞行比赛吧！请每一组小朋友从老师手中领取纸飞机，拉动皮筋连接在小齿轮上，并将飞机放置在皮筋上，当老师喊出3、2、1的时候，就打开短梁，飞机就能飞出去了。准备好了吗？",
            wait = true,
            duration = 8000L,
            image = "比赛.png"
        ),
        CoursePage(
            type = "讲解页",
            text = "准备！3——2——1——发射！",
            wait = true,
            duration = 5000L,
            image = "倒计时.mp4"
        ),
        CoursePage(
            type = "讲解页",
            text = "刚刚谁的飞机发射的最远，获得胜利了呢？快快举起你的小手让老师看一下吧。哇，有这么多小朋友呀，你们可真厉害！为你们鼓掌哦！",
            action = "shake_head",
            wait = true,
            duration = 5000L,
            image = "比赛.png"
        ),
        CoursePage(
            type = "互动题页",
            text = "让我们一起再来回顾一下今天的内容吧。",
            wait = true,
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
            text = "今天搭建的飞机发射器，主要分为支架和发射装置。我们利用了皮筋的弹力使飞机飞得更远。还用到了棘轮、棘爪机构，让齿轮只能往一个方向转动。你们记住了吗？",
            wait = true,
            duration = 8000L,
            image = "结构图.png"
        ),
        CoursePage(
            type = "讲解页",
            text = "请各位小朋友回家和爸爸妈妈分享一下今天的作品，并一起折一个纸飞机比比看。最后，让我们挥挥小手一起说再见吧！",
            action = "shake_head",
            wait = true,
            duration = 5000L,
            image = "作品图.png"
        )
    )
}
