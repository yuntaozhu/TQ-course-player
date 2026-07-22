package com.example.ui.components

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.Course

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun H5PlayerOverlay(
    course: Course,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity

    var isLoading by remember { mutableStateOf(true) }
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }

    // Keep screen awake for H5 interactive courseware
    DisposableEffect(Unit) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF1D192B))
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF21005D))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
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
                            text = "探奇 H5 离线互动课件",
                            color = Color(0xFFD0BCFF),
                            fontSize = 12.sp
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    IconButton(
                        onClick = { webViewInstance?.reload() },
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.15f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "重新加载",
                            tint = Color.White
                        )
                    }

                    Surface(
                        color = Color(0xFFFFD8E4),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Code,
                                contentDescription = null,
                                tint = Color(0xFF31111D),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "互动模式",
                                color = Color(0xFF31111D),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // WebView Area
            Box(modifier = Modifier.weight(1f)) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )

                            settings.apply {
                                javaScriptEnabled = true
                                allowFileAccess = true
                                @Suppress("DEPRECATION")
                                allowUniversalAccessFromFileURLs = true
                                @Suppress("DEPRECATION")
                                allowFileAccessFromFileURLs = true
                                domStorageEnabled = true
                                databaseEnabled = true
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                cacheMode = WebSettings.LOAD_DEFAULT
                            }

                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    super.onPageStarted(view, url, favicon)
                                    isLoading = true
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    isLoading = false
                                }
                            }

                            webChromeClient = WebChromeClient()

                            // Load HTML content or URL
                            if (course.contentUrlOrPath.startsWith("http") || course.contentUrlOrPath.startsWith("file://")) {
                                loadUrl(course.contentUrlOrPath)
                            } else if (course.contentUrlOrPath.endsWith(".html")) {
                                loadUrl("file://${course.contentUrlOrPath}")
                            } else {
                                // Default offline interactive HTML fallback template
                                val offlineHtml = getSampleInteractiveH5(course.title, course.category)
                                loadDataWithBaseURL("file:///android_asset/", offlineHtml, "text/html", "UTF-8", null)
                            }
                        }.also { webViewInstance = it }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF1D192B).copy(alpha = 0.8f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = Color(0xFFD0BCFF))
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "正在装载探奇互动课件...",
                                color = Color.White,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

// Interactive sample HTML canvas for embedded offline gameplay
private fun getSampleInteractiveH5(title: String, category: String): String {
    return """
        <!DOCTYPE html>
        <html>
        <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0, user-scalable=no">
            <style>
                body {
                    margin: 0;
                    padding: 0;
                    background: #120D1D;
                    color: #FFFFFF;
                    font-family: system-ui, -apple-system, sans-serif;
                    display: flex;
                    flex-direction: column;
                    align-items: center;
                    justify-content: center;
                    height: 100vh;
                    overflow: hidden;
                    user-select: none;
                }
                .container {
                    text-align: center;
                    background: #21005D;
                    padding: 30px;
                    border-radius: 28px;
                    box-shadow: 0 10px 30px rgba(0,0,0,0.5);
                    max-width: 90%;
                    width: 500px;
                }
                h1 { color: #D0BCFF; font-size: 24px; margin-bottom: 8px; }
                p { color: #EADDFF; font-size: 14px; margin-bottom: 20px; }
                .game-board {
                    display: grid;
                    grid-template-columns: repeat(3, 1fr);
                    gap: 12px;
                    margin: 20px 0;
                }
                .cell {
                    background: #6750A4;
                    color: white;
                    border-radius: 16px;
                    height: 70px;
                    display: flex;
                    align-items: center;
                    justify-content: center;
                    font-size: 20px;
                    font-weight: bold;
                    cursor: pointer;
                    transition: transform 0.1s, background 0.2s;
                }
                .cell:active { transform: scale(0.92); background: #FFD8E4; color: #31111D; }
                .score-bar {
                    background: #49454F;
                    padding: 10px 20px;
                    border-radius: 20px;
                    font-size: 16px;
                    font-weight: bold;
                    color: #FFD8E4;
                }
            </style>
        </head>
        <body>
            <div class="container">
                <h1>🤖 $title</h1>
                <p>分类: $category · 点击数字单元格指挥探奇机器人完成指令集！</p>
                <div class="game-board">
                    <div class="cell" onclick="tapCell(this, 10)">↑ 前进</div>
                    <div class="cell" onclick="tapCell(this, 20)">⚡ 抓取</div>
                    <div class="cell" onclick="tapCell(this, 15)">↺ 左转</div>
                    <div class="cell" onclick="tapCell(this, 25)">↓ 后退</div>
                    <div class="cell" onclick="tapCell(this, 30)">★ 探奇</div>
                    <div class="cell" onclick="tapCell(this, 15)">↻ 右转</div>
                </div>
                <div class="score-bar">探奇能量值: <span id="score">100</span> PTS</div>
            </div>
            <script>
                let score = 100;
                function tapCell(el, pts) {
                    score += pts;
                    document.getElementById('score').innerText = score;
                    el.style.background = '#FFD8E4';
                    el.style.color = '#31111D';
                    setTimeout(() => {
                        el.style.background = '#6750A4';
                        el.style.color = '#FFFFFF';
                    }, 300);
                }
            </script>
        </body>
        </html>
    """.trimIndent()
}
