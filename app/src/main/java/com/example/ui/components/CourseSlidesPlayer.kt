package com.example.ui.components

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import android.widget.VideoView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
        val planeDir = java.io.File("/app/src/plane_course").takeIf { it.exists() }
            ?: java.io.File(context.filesDir, "plane_course").takeIf { it.exists() }

        when {
            java.io.File(course.id).isDirectory -> java.io.File(course.id)
            java.io.File(course.contentUrlOrPath).isDirectory -> java.io.File(course.contentUrlOrPath)
            java.io.File(course.contentUrlOrPath).parentFile?.exists() == true -> java.io.File(course.contentUrlOrPath).parentFile
            planeDir != null -> planeDir
            else -> java.io.File(context.filesDir, "plane_course")
        }
    }

    // Audio effect player for page audio files (e.g., 比赛音乐.mp3, 改装音乐.mp3, 收零件.mp3, 喝彩鼓掌.mp3, 掌声.mp3)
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF1D192B))
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF21005D))
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.2f))
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = Color.White
                        )
                    }

                    Spacer(modifier = Modifier.width(16.dp))

                    Column {
                        Text(
                            text = course.title,
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "页面 ${currentPageIndex + 1} / ${pages.size} · 探奇智能互动课件",
                            color = Color(0xFFD0BCFF),
                            fontSize = 12.sp
                        )
                    }
                }

                Surface(
                    color = Color(0xFFFFD8E4),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = currentPage.type,
                        color = Color(0xFF31111D),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            // Main Content Area
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 800.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF2B263F))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Top Section: Image / Video Display from U-Disk course directory or Question
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFF1D192B))
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            val assetFile = java.io.File(courseDir, currentPage.image)
                            val isVideoAsset = currentPage.image.endsWith(".mp4", ignoreCase = true) || currentPage.image.contains("视频") || currentPage.image.contains("倒计时") || currentPage.image.endsWith(".webm", ignoreCase = true)

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Surface(
                                    color = Color(0xFF6750A4).copy(alpha = 0.3f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Info,
                                            contentDescription = null,
                                            tint = Color(0xFFEADDFF),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (assetFile.exists()) "U盘资源已加载: ${currentPage.image}" else "探奇智能互动多媒体教学: ${currentPage.image.ifEmpty { "飞机发射器" }}",
                                            color = if (assetFile.exists()) Color(0xFF81C784) else Color(0xFFD0BCFF),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(12.dp))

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
                                                // Add media controller for playback controls
                                                setMediaController(android.widget.MediaController(ctx).apply {
                                                    setAnchorView(this@apply)
                                                })
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(220.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                    )
                                } else {
                                    AndroidView(
                                        factory = { ctx ->
                                            android.widget.ImageView(ctx).apply {
                                                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                                            }
                                        },
                                        update = { imageView ->
                                            val imageUrl = getImageUrlForPage(currentPage.image)
                                            val targetSource = if (assetFile.exists()) assetFile else imageUrl
                                            com.bumptech.glide.Glide.with(imageView.context)
                                                .load(targetSource)
                                                .placeholder(android.R.drawable.ic_menu_gallery)
                                                .error(android.R.drawable.ic_menu_gallery)
                                                .into(imageView)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(220.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                    )
                                }

                                if (currentPage.action.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Surface(
                                        color = Color(0xFFFFD8E4),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = "机器人动作触发: ${currentPage.action}",
                                            color = Color(0xFF31111D),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // Middle Section: Narration Text or Question Options
                        Column(
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            // Speech bubble narration
                            Surface(
                                color = Color(0xFF49454F).copy(alpha = 0.5f),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        text = "🤖 小Ai老师: ",
                                        color = Color(0xFFD0BCFF),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = currentPage.text,
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        lineHeight = 22.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            // If Question page
                            if (currentPage.type == "互动题页" && currentPage.question != null && currentPage.options != null) {
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = currentPage.question!!,
                                    color = Color(0xFFFFD8E4),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(12.dp))

                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    currentPage.options!!.forEachIndexed { index, option ->
                                        val isSelected = selectedOption == index
                                        val isCorrectAnswer = index == currentPage.correct

                                        val backgroundColor = when {
                                            answerSubmitted && isCorrectAnswer -> Color(0xFF4CAF50).copy(alpha = 0.3f)
                                            answerSubmitted && isSelected && !isCorrectAnswer -> Color(0xFFE53935).copy(alpha = 0.3f)
                                            isSelected -> Color(0xFF6750A4)
                                            else -> Color(0xFF1D192B)
                                        }

                                        val borderColor = when {
                                            answerSubmitted && isCorrectAnswer -> Color(0xFF4CAF50)
                                            answerSubmitted && isSelected && !isCorrectAnswer -> Color(0xFFE53935)
                                            isSelected -> Color(0xFFD0BCFF)
                                            else -> Color.Transparent
                                        }

                                        Surface(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .border(2.dp, borderColor, RoundedCornerShape(12.dp))
                                                .clickable {
                                                    if (!answerSubmitted) {
                                                        selectedOption = index
                                                    }
                                                },
                                            shape = RoundedCornerShape(12.dp),
                                            color = backgroundColor
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(14.dp),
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
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = "${('A' + index)}. $option",
                                                    color = Color.White,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                        }
                                    }
                                }

                                if (!answerSubmitted) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Button(
                                        onClick = {
                                            if (selectedOption != null) {
                                                answerSubmitted = true
                                            }
                                        },
                                        enabled = selectedOption != null,
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6750A4)),
                                        modifier = Modifier.align(Alignment.End)
                                    ) {
                                        Text("提交答案")
                                    }
                                } else {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    val isWin = selectedOption == currentPage.correct
                                    Text(
                                        text = if (isWin) "🎉 ${currentPage.successText}" else "❌ ${currentPage.failText}",
                                        color = if (isWin) Color(0xFF81C784) else Color(0xFFE57373),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        // Bottom Navigation Footer
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 16.dp),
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
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                            ) {
                                Text("上一页")
                            }

                            Text(
                                text = "${currentPageIndex + 1} / ${pages.size}",
                                color = Color(0xFFD0BCFF),
                                fontSize = 14.sp
                            )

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
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6750A4))
                            ) {
                                Text(if (currentPageIndex < pages.size - 1) "下一页" else "完成课程")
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

