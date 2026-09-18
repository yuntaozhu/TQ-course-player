package com.example.ui.components

import android.Manifest
import android.app.Dialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.Animation
import android.view.animation.ScaleAnimation
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.robot.RobotHardWareHelper
import com.example.service.*
import com.example.ui.theme.CoursePlayerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.sse.EventSource
import org.json.JSONArray
import org.json.JSONObject

class TanqiDrawingStudioActivity : AppCompatActivity() {

    private val TAG = "TanqiDrawingStudioAct"
    private val RECORD_AUDIO_PERMISSION_REQUEST_CODE = 200

    private lateinit var tvPrinterStatus: TextView
    private lateinit var btnCloseStudio: ImageButton
    private lateinit var tvProtagonistTitle: TextView
    private lateinit var ivMainCanvas: ImageView
    private lateinit var tvCanvasTitle: TextView
    private lateinit var btnResetDrawing: Button
    private lateinit var btnPrintDrawing: Button
    private lateinit var layoutSceneBadges: LinearLayout
    private lateinit var rvChatStream: RecyclerView
    private lateinit var tvStatusIndicator: TextView
    private lateinit var btnVoiceRecord: ImageButton
    private lateinit var etTextInput: EditText
    private lateinit var btnSendText: ImageButton

    private lateinit var chatAdapter: ChatAdapter
    private val messagesList = mutableListOf<DrawingChatMessage>()

    private var isRecording = false
    private var isProcessing = false
    private var voicePageController: VoicePageController? = null
    private val audioQueuePlayer by lazy { AudioQueuePlayer(this) }

    private lateinit var audioHandler: RealtimeAudioHandler
    private val recordedPcmBuffer = mutableListOf<ByteArray>()

    private var drawingPollingJob: Job? = null
    private var isCallInProgress = false
    private var currentScrollId: String? = null
    private var currentSeed: Long? = null

    // Caches for the single-image focused mode
    private var lastBitmap: Bitmap? = null
    private var rawHighResImageData: ByteArray? = null
    private var lastJobId: String? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(com.example.R.layout.activity_tanqi_drawing_studio)

        initViews()
        setupChatStream()
        setupListeners()

        audioHandler = RealtimeAudioHandler(captureSampleRate = 16000, playbackSampleRate = 24000) { pcm ->
            if (isRecording) {
                recordedPcmBuffer.add(pcm)
            }
        }

        updatePrinterStatusIndicator(ThermalPrinterManager.connectionState.value, ThermalPrinterManager.connectedDeviceName.value)
        
        lifecycleScope.launch(Dispatchers.IO) {
            val controller = VoicePageController(this@TanqiDrawingStudioActivity, { recognizedText ->
                if (isRecording && !isProcessing && recognizedText.isNotBlank()) {
                    mainHandler.post {
                        etTextInput.setText(recognizedText)
                        
                        // Send recognized text to AI
                        handleTextSend(recognizedText)
                        
                        // Keyword Trigger: If kid says "Draw" words, stop mic and wait
                        val lower = recognizedText.lowercase()
                        if (lower.contains("画") || lower.contains("画出来") || lower.contains("出纸") || lower.contains("打印")) {
                            Log.i(TAG, "ASR Keyword Trigger: $recognizedText. Stopping continuous dialogue.")
                            toggleVoiceRecording(false) 
                        }
                    }
                }
            }, { command ->
                if (command == "CLOSE") finish()
            })
            withContext(Dispatchers.Main) {
                voicePageController = controller
            }
        }

        loadSessionHistory()
    }

    private fun initViews() {
        tvPrinterStatus = findViewById(com.example.R.id.tv_printer_status)
        btnCloseStudio = findViewById(com.example.R.id.btn_close_studio)
        tvProtagonistTitle = findViewById(com.example.R.id.tv_protagonist_title)
        ivMainCanvas = findViewById(com.example.R.id.iv_main_canvas)
        tvCanvasTitle = findViewById(com.example.R.id.tv_canvas_title)
        btnResetDrawing = findViewById(com.example.R.id.btn_reset_drawing)
        btnPrintDrawing = findViewById(com.example.R.id.btn_print_drawing)
        layoutSceneBadges = findViewById(com.example.R.id.layout_scene_badges)
        rvChatStream = findViewById(com.example.R.id.rv_chat_stream)
        tvStatusIndicator = findViewById(com.example.R.id.tv_status_indicator)
        btnVoiceRecord = findViewById(com.example.R.id.btn_voice_record)
        etTextInput = findViewById(com.example.R.id.et_text_input)
        btnSendText = findViewById(com.example.R.id.btn_send_text)
    }

    private fun setupChatStream() {
        chatAdapter = ChatAdapter(messagesList)
        rvChatStream.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        rvChatStream.adapter = chatAdapter

        if (messagesList.isEmpty()) {
            addChatMessage(DrawingChatMessage(sender = "robot", text = "你好呀！我是探奇小画师 🎨！快对我说你想画什么吧（例如：“画一只可爱的小狗”），我画好后还可以为你打印出来哦！"))
        }
    }

    private fun setupListeners() {
        btnCloseStudio.setOnClickListener { finish() }
        btnSendText.setOnClickListener { handleTextSend() }
        etTextInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) { handleTextSend(); true } else false
        }
        btnResetDrawing.setOnClickListener { handleNewScrollFlow() }
        btnPrintDrawing.setOnClickListener { handlePrintDrawing() }
        btnVoiceRecord.setOnClickListener { handleRealtimeVoiceRecording() }
        tvPrinterStatus.setOnClickListener { showPrinterConnectDialog() }

        lifecycleScope.launch {
            ThermalPrinterManager.connectionState.collect { state ->
                updatePrinterStatusIndicator(state, ThermalPrinterManager.connectedDeviceName.value)
            }
        }
    }

    private fun updatePrinterStatusIndicator(state: String, deviceName: String?) {
        tvPrinterStatus.text = if (state == "已连接") "🖨️ 已连接打印机: ${deviceName ?: "Ready"}" else "⚠️ 未连接打印机"
        val color = if (state == "已连接") 0xFF81C784.toInt() else 0xFFFFB4AB.toInt()
        tvPrinterStatus.setTextColor(color)
    }

    private fun addChatMessage(msg: DrawingChatMessage) {
        messagesList.add(msg)
        chatAdapter.notifyItemInserted(messagesList.size - 1)
        rvChatStream.scrollToPosition(messagesList.size - 1)
    }

    private fun setStatusText(text: String) {
        tvStatusIndicator.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        tvStatusIndicator.text = text
    }

    private fun handleTextSend(manualPrompt: String? = null) {
        val text = manualPrompt ?: etTextInput.text.toString().trim()
        if (text.isBlank() || isProcessing) return
        if (manualPrompt == null) etTextInput.text.clear()

        isProcessing = true
        isCallInProgress = true
        if (manualPrompt == null) setStatusText("探奇思考中...")
        triggerThinkingMotion()

        addChatMessage(DrawingChatMessage(sender = "child", text = text))
        addChatMessage(DrawingChatMessage(sender = "robot", text = "..."))
        val currentRobotMsgIdx = messagesList.size - 1

        lifecycleScope.launch {
            try {
                val response = AiDrawingApiService.sendChatText(text)
                if (response != null) handleApiResponse(response, currentRobotMsgIdx)
                else {
                    setStatusText("探奇掉线了...")
                    if (currentRobotMsgIdx >= 0) {
                        messagesList[currentRobotMsgIdx] = messagesList[currentRobotMsgIdx].copy(text = "（请求超时，请重试）")
                        chatAdapter.notifyItemChanged(currentRobotMsgIdx)
                    }
                }
            } catch (e: Exception) { Log.e(TAG, "Chat error", e) } finally { isProcessing = false }
        }
    }

    private fun triggerThinkingMotion() {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                RobotHardWareHelper.controlHead(1, 0)
                delay(800)
                RobotHardWareHelper.controlHead(2, 0)
                delay(800)
                RobotHardWareHelper.controlHead(0, 0)
            } catch (e: Exception) { e.printStackTrace() }
        }
    }

    private fun loadCanvasImageUrl(imageUrl: String, prompt: String, jobId: String = "") {
        if (imageUrl.isEmpty()) return
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val imageBytes = if (imageUrl.startsWith("data:image")) Base64.decode(imageUrl.substringAfter(","), Base64.DEFAULT)
                else downloadImageBytes(imageUrl) ?: return@launch
                
                rawHighResImageData = imageBytes
                val options = BitmapFactory.Options().apply { inSampleSize = 2; inPreferredConfig = Bitmap.Config.RGB_565 }
                val bitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, options)
                
                withContext(Dispatchers.Main) {
                    if (bitmap != null) {
                        lastBitmap = bitmap
                        ivMainCanvas.setImageBitmap(bitmap)
                        tvCanvasTitle.text = generateChildlikeTitle(prompt)
                        updateProtagonistBadge(prompt)
                        lastJobId = if (jobId.isNotEmpty()) jobId else lastJobId ?: java.util.UUID.randomUUID().toString()
                    }
                    setStatusText("")
                }
            } catch (e: Exception) { Log.e(TAG, "Image error", e) }
        }
    }

    private fun downloadImageBytes(url: String): ByteArray? {
        return try { OkHttpClient().newCall(Request.Builder().url(url).build()).execute().use { it.body?.bytes() } } catch (e: Exception) { null }
    }

    private fun loadSessionHistory() {
        lifecycleScope.launch {
            try {
                setStatusText("正在恢复对话...")
                val currentScroll = AiDrawingApiService.getCurrentScroll()
                if (currentScroll != null && currentScroll.success) {
                    currentScrollId = currentScroll.scroll_id
                    currentSeed = currentScroll.seed
                    currentScroll.images.lastOrNull { it.status == "ready" && it.image_url != null }?.let { img ->
                        loadCanvasImageUrl(img.image_url!!, img.prompt ?: "", img.job_id)
                    }
                }
                val historyString = AiDrawingApiService.getConversationHistory(20)
                if (historyString != null) {
                    val history = JSONObject(historyString).optJSONArray("history")
                    if (history != null) {
                        messagesList.clear()
                        for (i in 0 until history.length()) {
                            val item = history.getJSONObject(i)
                            messagesList.add(DrawingChatMessage(sender = if (item.getString("sender") == "robot") "robot" else "child", text = item.getString("text")))
                        }
                        chatAdapter.notifyDataSetChanged()
                    }
                }
                setStatusText("")
            } catch (e: Exception) { setStatusText("") }
        }
    }

    private fun handleNewScrollFlow() {
        if (lastBitmap != null) {
            AlertDialog.Builder(this).setTitle("🏮 提示").setMessage("要开启新画轴吗？").setPositiveButton("确定") { _, _ -> executeNewScroll() }.setNegativeButton("取消", null).show()
        } else executeNewScroll()
    }

    private fun executeNewScroll() {
        lifecycleScope.launch {
            try {
                drawingPollingJob?.cancel()
                rawHighResImageData = null
                setStatusText("正在开启新画轴...")
                val result = AiDrawingApiService.createNewScroll()
                if (result != null && result.success) {
                    currentScrollId = result.scroll_id
                    currentSeed = result.seed
                    ivMainCanvas.setImageBitmap(null)
                    tvCanvasTitle.text = "🎨 妙趣画作"
                    lastBitmap = null
                    lastJobId = null
                    Toast.makeText(this@TanqiDrawingStudioActivity, "新画轴已铺开！", Toast.LENGTH_SHORT).show()
                }
                setStatusText("")
            } catch (e: Exception) { setStatusText("") }
        }
    }

    private fun handlePrintDrawing() {
        val jobId = lastJobId
        val rawBytes = rawHighResImageData
        if (jobId == null || rawBytes == null) {
            Toast.makeText(this, "还没有画好画哦！", Toast.LENGTH_SHORT).show()
            return
        }
        btnPrintDrawing.isEnabled = false
        btnPrintDrawing.text = "正在打印..."
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { if (!jobId.contains("-")) AiDrawingApiService.triggerPrint(jobId) }
                val bitmap = withContext(Dispatchers.IO) { BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) }
                if (bitmap != null) {
                    ThermalPrinterManager.printDrawingImage(bitmap, onSuccess = {
                        Toast.makeText(this@TanqiDrawingStudioActivity, "打印成功！", Toast.LENGTH_SHORT).show()
                        if (!jobId.contains("-")) completePrintJob(jobId)
                        resetPrintButton()
                    }, onError = { resetPrintButton() })
                } else resetPrintButton()
            } catch (e: Exception) { resetPrintButton() }
        }
    }

    private fun resetPrintButton() {
        btnPrintDrawing.isEnabled = true
        btnPrintDrawing.text = "🖨️ 打印这幅画作"
    }

    private fun fallbackPrintWithManager(record: DrawingRecord, bytes: ByteArray?) {
        val rawBytes = bytes ?: rawHighResImageData ?: return
        lifecycleScope.launch(Dispatchers.IO) {
            val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
            withContext(Dispatchers.Main) {
                if (bitmap != null) {
                    ThermalPrinterManager.printDrawingImage(bitmap, onSuccess = {
                        if (record.job_id.isNotEmpty()) completePrintJob(record.job_id)
                    }, onError = {})
                }
            }
        }
    }

    private fun completePrintJob(jobId: String) { lifecycleScope.launch { AiDrawingApiService.completePrintJob(jobId) } }

    private fun handleRealtimeVoiceRecording() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), RECORD_AUDIO_PERMISSION_REQUEST_CODE)
            return
        }
        toggleVoiceRecording(!isRecording)
    }

    private fun toggleVoiceRecording(start: Boolean) {
        if (start) {
            isRecording = true
            setStatusText("🎙️ 正在倾听中... ")
            startMicrophonePulsingAnimation()
            RobotHardWareHelper.controlHead(4, 0)
            voicePageController?.startListening()
        } else {
            isRecording = false
            setStatusText("")
            btnVoiceRecord.clearAnimation()
            voicePageController?.stopListening()
        }
    }

    private fun handleApiResponse(response: AiApiResponse, updateIdx: Int = -1) {
        setStatusText("")
        isCallInProgress = false
        response.textResponse?.let { text ->
            if (updateIdx >= 0) {
                messagesList[updateIdx] = messagesList[updateIdx].copy(text = text)
                chatAdapter.notifyItemChanged(updateIdx)
            } else addChatMessage(DrawingChatMessage(sender = "robot", text = text))
        }
        response.audioBase64?.let { audioQueuePlayer.queueAudio(it) }
        response.action?.let { action ->
            if (action.type == "print" && action.status == "queued") {
                val bytes = if (action.imageUrl?.startsWith("data:image") == true) Base64.decode(action.imageUrl.substringAfter(","), Base64.DEFAULT) else null
                fallbackPrintWithManager(DrawingRecord(action.jobId ?: "", "queued", action.imageUrl, action.bitmapHex, action.prompt), bytes)
            } else if (action.status == "generating") {
                setStatusText("🎨 探奇正在画画中...")
                if (isRecording) toggleVoiceRecording(false)
                startDrawingPoller(action.jobId)
            } else if (action.status == "ready" || action.type == "draw") {
                action.imageUrl?.let { loadCanvasImageUrl(it, action.prompt ?: "") }
                lastJobId = action.jobId
            }
        }
    }

    private fun startDrawingPoller(jobId: String?) {
        val targetId = if (jobId.isNullOrEmpty()) null else jobId
        drawingPollingJob?.cancel()
        drawingPollingJob = lifecycleScope.launch {
            var attempts = 0
            while (attempts < 30) {
                attempts++
                val result = AiDrawingApiService.getReadyDrawings()
                if (result?.generating == true) setStatusText("🎨 探奇正在绘制中...")
                result?.latest?.let { latest ->
                    if (latest.status == "ready" && latest.job_id != lastJobId) {
                        loadCanvasImageUrl(latest.image_url ?: "", latest.prompt ?: "", latest.job_id)
                        lastJobId = latest.job_id
                        if (result.generating == false) { setStatusText(""); return@launch }
                    }
                }
                delay(2000)
            }
        }
    }

    private fun generateChildlikeTitle(prompt: String): String {
        val clean = prompt.lowercase()
        return when {
            clean.contains("狗") -> "🐶 调皮小狗"
            clean.contains("猫") -> "🐱 跑跳猫咪"
            clean.contains("兔") -> "🐰 乖乖粉兔"
            clean.contains("太阳") -> "☀️ 温暖太阳"
            else -> "🎨 魔法画作"
        }
    }

    private fun updateProtagonistBadge(prompt: String) {
        val clean = prompt.lowercase()
        val p = when {
            clean.contains("狗") -> "小猎犬 🐶"
            clean.contains("猫") -> "小猫咪 🐱"
            else -> null
        }
        if (p != null) tvProtagonistTitle.text = "🏮 画中主角：$p"
    }

    private fun startMicrophonePulsingAnimation() {
        btnVoiceRecord.startAnimation(ScaleAnimation(1.0f, 1.2f, 1.0f, 1.2f, Animation.RELATIVE_TO_SELF, 0.5f, Animation.RELATIVE_TO_SELF, 0.5f).apply { duration = 600; repeatMode = Animation.REVERSE; repeatCount = Animation.INFINITE })
    }

    private fun showPrinterConnectDialog() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val cv = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@TanqiDrawingStudioActivity); setViewTreeViewModelStoreOwner(this@TanqiDrawingStudioActivity); setViewTreeSavedStateRegistryOwner(this@TanqiDrawingStudioActivity)
            setContent { CoursePlayerTheme { PrinterConnectDialog(onDismiss = { dialog.dismiss() }) } }
        }
        dialog.setContentView(cv)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        dialog.show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, p: Array<out String>, g: IntArray) {
        super.onRequestPermissionsResult(requestCode, p, g)
        if (requestCode == RECORD_AUDIO_PERMISSION_REQUEST_CODE && g.isNotEmpty() && g[0] == PackageManager.PERMISSION_GRANTED) handleRealtimeVoiceRecording()
    }

    override fun onDestroy() {
        super.onDestroy()
        drawingPollingJob?.cancel(); voicePageController?.stopListening(); audioQueuePlayer.stopAndClear()
        try { audioHandler.stopRecording(); audioHandler.stopPlayback() } catch (e: Exception) {}
        VolcengineRealtimeManager.disconnect()
    }

    private class ChatAdapter(private val list: List<DrawingChatMessage>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemViewType(position: Int): Int = if (list[position].sender == "child") 1 else 0
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == 1) ChildViewHolder(inflater.inflate(com.example.R.layout.item_chat_message_right, parent, false))
            else RobotViewHolder(inflater.inflate(com.example.R.layout.item_chat_message_left, parent, false))
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val msg = list[position]
            if (h is ChildViewHolder) { h.tvName.text = "小朋友"; h.tvText.text = msg.text }
            else if (h is RobotViewHolder) { h.tvName.text = "🤖 探奇小画师"; h.tvText.text = msg.text }
        }
        override fun getItemCount(): Int = list.size
        class RobotViewHolder(v: View) : RecyclerView.ViewHolder(v) {
            val tvName: TextView = v.findViewById(com.example.R.id.tv_sender_name_left)
            val tvText: TextView = v.findViewById(com.example.R.id.tv_message_text_left)
        }
        class ChildViewHolder(v: View) : RecyclerView.ViewHolder(v) {
            val tvName: TextView = v.findViewById(com.example.R.id.tv_sender_name_right)
            val tvText: TextView = v.findViewById(com.example.R.id.tv_message_text_right)
        }
    }
}
