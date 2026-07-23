package com.example.ui.components

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.Course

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

@Composable
fun CourseSlidesPlayer(
    course: Course,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity

    DisposableEffect(Unit) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val pages = remember(course) { loadCoursePages(course, context) }
    var currentPageIndex by remember { mutableStateOf(0) }
    var selectedOption by remember { mutableStateOf<Int?>(null) }
    var answerSubmitted by remember { mutableStateOf(false) }

    val currentPage = pages[currentPageIndex]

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

    // Voice Control setup via SpeechRecognizer
    var lastHeardCommand by remember { mutableStateOf("🎙️ 语音控制已就绪: 请说『上一页』或『下一页』") }

    DisposableEffect(Unit) {
        var speechRecognizer: android.speech.SpeechRecognizer? = null
        try {
            if (android.speech.SpeechRecognizer.isRecognitionAvailable(context)) {
                speechRecognizer = android.speech.SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(object : android.speech.RecognitionListener {
                        override fun onReadyForSpeech(params: android.os.Bundle?) {}
                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {}
                        override fun onError(error: Int) {
                            try {
                                startListening(android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                                })
                            } catch (e: Exception) {}
                        }
                        override fun onResults(results: android.os.Bundle?) {
                            val matches = results?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)
                            if (!matches.isNullOrEmpty()) {
                                val spoken = matches[0]
                                lastHeardCommand = "🎙️ 识别到指令: \"$spoken\""
                                when {
                                    spoken.contains("上一页") || spoken.contains("向前") || spoken.contains("退后") || spoken.contains("返回") -> {
                                        if (currentPageIndex > 0) {
                                            currentPageIndex--
                                            selectedOption = null
                                            answerSubmitted = false
                                        }
                                    }
                                    spoken.contains("下一页") || spoken.contains("向后") || spoken.contains("继续") || spoken.contains("发射") || spoken.contains("开始") || spoken.contains("下一步") -> {
                                        if (currentPageIndex < pages.size - 1) {
                                            currentPageIndex++
                                            selectedOption = null
                                            answerSubmitted = false
                                        } else {
                                            onClose()
                                        }
                                    }
                                    spoken.contains("小Ai") || spoken.contains("小AI") -> {
                                        lastHeardCommand = "🤖 小Ai机器人: 收到！随时为您服务"
                                    }
                                }
                            }
                            try {
                                startListening(android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                                })
                            } catch (e: Exception) {}
                        }
                        override fun onPartialResults(partialResults: android.os.Bundle?) {}
                        override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
                    })
                    startListening(android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                    })
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        onDispose {
            try {
                speechRecognizer?.stopListening()
                speechRecognizer?.destroy()
            } catch (e: Exception) {}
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
                // Top header space for close button alignment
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

                    if (isVideoAsset && assetFile.exists()) {
                        AndroidView(
                            factory = { ctx ->
                                android.widget.VideoView(ctx).apply {
                                    setVideoPath(assetFile.absolutePath)
                                    setOnPreparedListener { mp ->
                                        mp.isLooping = true
                                        start()
                                    }
                                    setOnErrorListener { _, _, _ ->
                                        // Suppress error dialog and fallback smoothly
                                        true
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

        // Floating Close Button at Top-Left Corner with safe padding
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
