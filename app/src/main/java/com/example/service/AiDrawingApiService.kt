package com.example.service

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import java.security.SecureRandom
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import okhttp3.Response

data class AiAction(
    val type: String?,
    val status: String? = null, // e.g., "generating", "ready"
    val prompt: String?,
    val jobId: String?,
    val imageUrl: String?,
    val message: String? = null,
    val scrollId: String? = null,
    val seed: Long? = null,
    val seq: Int? = null,
    val success: Boolean = false,
    val bitmapHex: String? = null
)

data class AiApiResponse(
    val textResponse: String?,
    val audioBase64: String?,
    val action: AiAction?,
    val requiresDrawing: Boolean = false,
    val sttEmpty: Boolean = false,
    val userTranscript: String? = null
)

data class DrawingRecord(
    val job_id: String,
    val status: String,
    val image_url: String?,
    val bitmap_hex: String?,
    val prompt: String?,
    val scroll_id: String? = null,
    val seed: Long? = null,
    val seq: Int? = null
)

data class ReadyDrawingsResponse(
    val has_drawing: Boolean,
    val generating: Boolean = false,
    val count: Int,
    val scroll_id: String? = null,
    val seed: Long? = null,
    val latest: DrawingRecord? = null,
    val drawings: List<DrawingRecord> = emptyList()
)

data class ScrollResponse(
    val success: Boolean,
    val scroll_id: String,
    val seed: Long,
    val generating: Boolean = false,
    val images: List<DrawingRecord> = emptyList()
)

data class VolcRealtimeConfig(
    val url: String,
    val apiKey: String,
    val model: String = "1.2.6.1"
)

object AiDrawingApiService {
    private const val TAG = "AiDrawingApiService"
    var baseUrl: String = "https://tanqibot.up.railway.app"
    var deviceToken: String = "test-token-123"

    private val client = getUnsafeOkHttpClient()

    private fun getUnsafeOkHttpClient(): OkHttpClient {
        val trustAllCerts = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        })

        val sslContext = try {
            SSLContext.getInstance("TLSv1.2")
        } catch (e: Exception) {
            SSLContext.getInstance("TLS")
        }
        sslContext.init(null, trustAllCerts, SecureRandom())
        val tls12SocketFactory = Tls12SocketFactory(sslContext.socketFactory)

        val customSpec = okhttp3.ConnectionSpec.Builder(okhttp3.ConnectionSpec.MODERN_TLS)
            .allEnabledCipherSuites()
            .allEnabledTlsVersions()
            .build()

        return OkHttpClient.Builder()
            .sslSocketFactory(tls12SocketFactory, trustAllCerts[0] as X509TrustManager)
            .hostnameVerifier { _, _ -> true }
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectionSpecs(listOf(customSpec, okhttp3.ConnectionSpec.CLEARTEXT))
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS) // Aligned with v2 voice call requirements
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    suspend fun sendChatText(text: String): AiApiResponse? = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "Starting sendChatText: $text")
            val json = JSONObject().apply {
                put("text", text)
            }
            val requestBody = json.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder()
                .url("$baseUrl/api/device/v1/chat?stream=false")
                .header("x-device-token", deviceToken)
                .header("Authorization", "Bearer $deviceToken")
                .header("User-Agent", "CoursePlayerAndroid/1.0")
                .post(requestBody)
                .build()

            client.newCall(request).execute().use { response ->
                Log.d(TAG, "sendChatText response code: ${response.code}")
                if (response.isSuccessful) {
                    val bodyString = response.body?.string() ?: return@withContext null
                    return@withContext parseApiResponse(JSONObject(bodyString))
                } else {
                    Log.e(TAG, "Chat request failed code ${response.code}")
                    return@withContext null
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "sendChatText error", e)
            return@withContext null
        }
    }

    fun streamDeviceChat(text: String, listener: SseChatListener): EventSource {
        val json = JSONObject().apply {
            put("text", text)
        }
        val requestBody = json.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder()
            .url("$baseUrl/api/device/v1/chat?stream=true")
            .header("x-device-token", deviceToken)
            .header("Authorization", "Bearer $deviceToken")
            .header("Accept", "text/event-stream")
            .header("User-Agent", "CoursePlayerAndroid/1.0")
            .post(requestBody)
            .build()

        val factory = EventSources.createFactory(client)
        return factory.newEventSource(request, createSseListener(listener))
    }

    fun streamVoiceWav(wavFile: File, listener: SseChatListener): EventSource {
        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("voice", "drawing.wav", wavFile.asRequestBody("audio/wav".toMediaType()))
            .build()

        val request = Request.Builder()
            .url("$baseUrl/api/device/v1/chat?stream=true")
            .header("x-device-token", deviceToken)
            .header("Authorization", "Bearer $deviceToken")
            .header("Accept", "text/event-stream")
            .header("User-Agent", "CoursePlayerAndroid/1.0")
            .post(requestBody)
            .build()

        val factory = EventSources.createFactory(client)
        return factory.newEventSource(request, createSseListener(listener))
    }

    private fun createSseListener(listener: SseChatListener): EventSourceListener {
        return object : EventSourceListener() {
            override fun onOpen(eventSource: EventSource, response: Response) {
                Log.d(TAG, "SSE Opened")
            }

            override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                Log.v(TAG, "SSE raw data: $data")
                val trimmed = data.trim()
                if (trimmed.startsWith("{")) {
                    try {
                        val jsonResponse = JSONObject(trimmed)
                        val textDelta = jsonResponse.optString("text")
                        val audioDelta = jsonResponse.optString("tts")
                        val actionObj = jsonResponse.optJSONObject("action")

                        if (textDelta.isNotEmpty()) {
                            listener.onText(textDelta)
                        }
                        if (audioDelta.isNotEmpty()) {
                            listener.onAudio(audioDelta)
                        }
                        if (actionObj != null) {
                            listener.onAction(parseAiAction(actionObj))
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Error parsing SSE JSON event: $data", e)
                        listener.onText(data)
                    }
                } else {
                    // It's a raw text delta (e.g. "?" or punctuation)
                    listener.onText(data)
                }
            }

            override fun onClosed(eventSource: EventSource) {
                Log.d(TAG, "SSE Closed")
                listener.onCompleted()
            }

            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                Log.e(TAG, "SSE Failure", t)
                listener.onError(t ?: Exception("Unknown SSE error"))
            }
        }
    }

    private fun parseAiAction(json: JSONObject): AiAction {
        return AiAction(
            type = json.optString("type"),
            status = json.optString("status").takeIf { it.isNotEmpty() },
            prompt = json.optString("prompt"),
            jobId = json.optString("job_id"),
            imageUrl = json.optString("url").takeIf { it.isNotEmpty() } ?: json.optString("image_url"),
            message = json.optString("message"),
            scrollId = json.optString("scroll_id").takeIf { it.isNotEmpty() },
            seed = json.optLong("seed", -1L).takeIf { it != -1L },
            seq = json.optInt("seq", -1).takeIf { it != -1 },
            success = json.optBoolean("success", false),
            bitmapHex = json.optString("bitmap_hex").takeIf { it.isNotEmpty() }
        )
    }

    suspend fun sendVoiceWav(wavData: ByteArray): AiApiResponse? = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "Starting sendVoiceWav, size: ${wavData.size} bytes")
            val requestBody = wavData.toRequestBody("audio/wav".toMediaType())
            val request = Request.Builder()
                .url("$baseUrl/api/device/v1/voice")
                .header("x-device-token", deviceToken)
                .header("Authorization", "Bearer $deviceToken")
                .header("User-Agent", "CoursePlayerAndroid/1.0")
                .post(requestBody)
                .build()

            client.newCall(request).execute().use { response ->
                Log.d(TAG, "sendVoiceWav response code: ${response.code}")
                if (response.isSuccessful) {
                    val bodyString = response.body?.string() ?: return@withContext null
                    return@withContext parseApiResponse(JSONObject(bodyString))
                } else if (response.code == 422) {
                    Log.w(TAG, "Server rejected audio: No audible speech detected (422)")
                    return@withContext AiApiResponse(
                        textResponse = "对不起宝贝，探奇刚才没有听到声音，请大声一点再说一次吧！",
                        audioBase64 = null,
                        action = null,
                        sttEmpty = true
                    )
                } else {
                    Log.e(TAG, "Voice request failed code ${response.code}")
                    return@withContext null
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "sendVoiceWav error", e)
            return@withContext null
        }
    }

    suspend fun getConversationHistory(limit: Int = 20): String? = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "Starting getConversationHistory")
            val request = Request.Builder()
                .url("$baseUrl/api/device/v1/conversation-history?limit=$limit")
                .header("x-device-token", deviceToken)
                .header("Authorization", "Bearer $deviceToken")
                .header("User-Agent", "CoursePlayerAndroid/1.0")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                Log.d(TAG, "getConversationHistory response code: ${response.code}")
                if (response.isSuccessful) {
                    return@withContext response.body?.string()
                } else {
                    Log.e(TAG, "getConversationHistory failed code ${response.code}")
                    return@withContext null
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "getConversationHistory error", e)
            return@withContext null
        }
    }
    suspend fun resetConversation(): Boolean = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$baseUrl/api/device/v1/conversation-reset")
                .header("x-device-token", deviceToken)
                .header("Authorization", "Bearer $deviceToken")
                .header("User-Agent", "CoursePlayerAndroid/1.0")
                .post("".toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    return@withContext true
                } else {
                    Log.e(TAG, "resetConversation failed code ${response.code}")
                    return@withContext false
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "resetConversation error", e)
            return@withContext false
        }
    }

    suspend fun completePrintJob(jobId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$baseUrl/api/device/v1/print-jobs/$jobId/complete")
                .header("x-device-token", deviceToken)
                .header("Authorization", "Bearer $deviceToken")
                .post("".toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                return@withContext response.isSuccessful
            }
        } catch (e: Exception) {
            Log.e(TAG, "completePrintJob error", e)
            return@withContext false
        }
    }

    suspend fun getRealtimeConfig(): VolcRealtimeConfig? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$baseUrl/api/device/v1/realtime-config")
                .header("x-device-token", deviceToken)
                .header("Authorization", "Bearer $deviceToken")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string() ?: return@withContext null
                Log.d(TAG, "getRealtimeConfig raw body: $body")
                
                if (response.isSuccessful) {
                    val root = JSONObject(body)
                    
                    if (root.optBoolean("success", true)) {
                        // Priority: duplex v3 -> legacy v2 -> root
                        val duplex = root.optJSONObject("realtime_api_v3_duplex")
                        val legacy = root.optJSONObject("realtime_api_v2_legacy")
                        val data = root.optJSONObject("data") ?: root.optJSONObject("config") ?: root

                        val target = duplex ?: legacy ?: data
                        
                        val apiKey = target.optString("api_key").takeIf { it.isNotEmpty() }
                            ?: target.optString("access_key").takeIf { it.isNotEmpty() }
                            ?: root.optString("api_key").takeIf { it.isNotEmpty() }
                            ?: root.optString("access_key")
                        val model = target.optString("model").takeIf { it.isNotEmpty() } ?: "1.2.6.1"
                        
                        return@withContext VolcRealtimeConfig(
                            url = target.optString("url"),
                            apiKey = apiKey,
                            model = model
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "getRealtimeConfig error", e)
        }
        return@withContext null
    }

    internal fun parseStreamOrJsonResponse(bodyString: String): AiApiResponse {
        val trimmed = bodyString.trim()
        if (trimmed.startsWith("{")) {
            return parseApiResponse(JSONObject(trimmed))
        }

        val textBuilder = StringBuilder()
        var action: AiAction? = null
        var audioBase64: String? = null
        var textResponseFromObj: String? = null

        val lines = trimmed.split("\n")
        for (line in lines) {
            val trimmedLine = line.trim()
            if (trimmedLine.startsWith("data:")) {
                val dataContent = trimmedLine.substring(5).trim()
                if (dataContent.isEmpty()) continue

                if (dataContent.startsWith("{")) {
                    try {
                        val json = JSONObject(dataContent)
                        if (json.has("action") && !json.isNull("action")) {
                            val actObj = json.optJSONObject("action")
                            if (actObj != null) {
                                action = parseAiAction(actObj)
                            }
                        }
                        if (json.has("audio_base64")) {
                            val audio = json.optString("audio_base64")
                            if (audio.isNotEmpty()) {
                                audioBase64 = audio
                            }
                        }
                        if (json.has("text_response")) {
                            val tr = json.optString("text_response")
                            if (tr.isNotEmpty()) {
                                textResponseFromObj = tr
                            }
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to parse JSON inside SSE line: $dataContent", e)
                    }
                } else {
                    textBuilder.append(dataContent)
                }
            }
        }
        val textResponse = textResponseFromObj ?: textBuilder.toString().takeIf { it.isNotEmpty() }
        return AiApiResponse(
            textResponse = textResponse,
            audioBase64 = audioBase64,
            action = action
        )
    }

    private fun parseApiResponse(json: JSONObject): AiApiResponse {
        val textResponse = json.optString("text_response").takeIf { it.isNotEmpty() }
        val audioBase64 = json.optString("audio_base64").takeIf { it.isNotEmpty() }
        val requiresDrawing = json.optBoolean("requires_drawing", false)
        val sttEmpty = json.optBoolean("stt_empty", false)
        val userTranscript = json.optString("user_transcript").takeIf { it.isNotEmpty() }

        var action: AiAction? = null
        if (json.has("action") && !json.isNull("action")) {
            val actObj = json.optJSONObject("action")
            if (actObj != null) {
                action = parseAiAction(actObj)
            }
        }

        return AiApiResponse(
            textResponse = textResponse,
            audioBase64 = audioBase64,
            action = action,
            requiresDrawing = requiresDrawing,
            sttEmpty = sttEmpty,
            userTranscript = userTranscript
        )
    }

    /**
     * Poll for drawings that are in 'ready' state.
     */
    suspend fun getReadyDrawings(): ReadyDrawingsResponse? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$baseUrl/api/device/v1/drawings/ready")
                .header("x-device-token", deviceToken)
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val bodyString = response.body?.string() ?: return@withContext null
                    val json = JSONObject(bodyString)
                    val list = mutableListOf<DrawingRecord>()
                    val drawingsArr = json.optJSONArray("drawings")
                    if (drawingsArr != null) {
                        for (i in 0 until drawingsArr.length()) {
                            val obj = drawingsArr.getJSONObject(i)
                            list.add(DrawingRecord(
                                job_id = obj.getString("job_id"),
                                status = obj.getString("status"),
                                image_url = obj.optString("image_url"),
                                bitmap_hex = obj.optString("bitmap_hex"),
                                prompt = obj.optString("prompt"),
                                scroll_id = obj.optString("scroll_id").takeIf { it.isNotEmpty() },
                                seed = obj.optLong("seed", -1L).takeIf { it != -1L },
                                seq = obj.optInt("seq", -1).takeIf { it != -1 }
                            ))
                        }
                    }
                    val latestObj = json.optJSONObject("latest")
                    var latestRecord: DrawingRecord? = null
                    if (latestObj != null && !json.isNull("latest")) {
                        latestRecord = DrawingRecord(
                            job_id = latestObj.getString("job_id"),
                            status = latestObj.getString("status"),
                            image_url = latestObj.optString("image_url"),
                            bitmap_hex = latestObj.optString("bitmap_hex"),
                            prompt = latestObj.optString("prompt"),
                            scroll_id = latestObj.optString("scroll_id").takeIf { it.isNotEmpty() },
                            seed = latestObj.optLong("seed", -1L).takeIf { it != -1L },
                            seq = latestObj.optInt("seq", -1).takeIf { it != -1 }
                        )
                    }
                    return@withContext ReadyDrawingsResponse(
                        has_drawing = json.optBoolean("has_drawing", false),
                        generating = json.optBoolean("generating", false),
                        count = json.optInt("count", 0),
                        scroll_id = json.optString("scroll_id").takeIf { it.isNotEmpty() },
                        seed = json.optLong("seed", -1L).takeIf { it != -1L },
                        latest = latestRecord,
                        drawings = list
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "getReadyDrawings error", e)
        }
        return@withContext null
    }

    /**
     * Transition a 'ready' drawing to 'queued' for printing.
     */
    suspend fun triggerPrint(jobId: String): DrawingRecord? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$baseUrl/api/device/v1/print-jobs/$jobId/print")
                .header("x-device-token", deviceToken)
                .post("".toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val bodyString = response.body?.string() ?: return@withContext null
                    val obj = JSONObject(bodyString)
                    return@withContext DrawingRecord(
                        job_id = obj.getString("job_id"),
                        status = obj.getString("status"),
                        image_url = obj.optString("image_url"),
                        bitmap_hex = obj.optString("bitmap_hex"),
                        prompt = obj.optString("prompt")
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "triggerPrint error", e)
        }
        return@withContext null
    }

    suspend fun createNewScroll(): ScrollResponse? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$baseUrl/api/device/v1/scrolls/new")
                .header("x-device-token", deviceToken)
                .header("Authorization", "Bearer $deviceToken")
                .header("User-Agent", "CoursePlayerAndroid/1.0")
                .post("".toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val bodyString = response.body?.string() ?: return@withContext null
                    val json = JSONObject(bodyString)
                    val imagesList = mutableListOf<DrawingRecord>()
                    val imagesArr = json.optJSONArray("images")
                    if (imagesArr != null) {
                        for (i in 0 until imagesArr.length()) {
                            val obj = imagesArr.getJSONObject(i)
                            imagesList.add(DrawingRecord(
                                job_id = obj.getString("job_id"),
                                status = obj.getString("status"),
                                image_url = obj.optString("image_url"),
                                bitmap_hex = obj.optString("bitmap_hex"),
                                prompt = obj.optString("prompt"),
                                scroll_id = obj.optString("scroll_id").takeIf { it.isNotEmpty() },
                                seed = obj.optLong("seed", -1L).takeIf { it != -1L },
                                seq = obj.optInt("seq", -1).takeIf { it != -1 }
                            ))
                        }
                    }
                    return@withContext ScrollResponse(
                        success = json.optBoolean("success", false),
                        scroll_id = json.getString("scroll_id"),
                        seed = json.getLong("seed"),
                        generating = json.optBoolean("generating", false),
                        images = imagesList
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "createNewScroll error", e)
        }
        return@withContext null
    }

    suspend fun getCurrentScroll(): ScrollResponse? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$baseUrl/api/device/v1/scrolls/current")
                .header("x-device-token", deviceToken)
                .header("Authorization", "Bearer $deviceToken")
                .header("User-Agent", "CoursePlayerAndroid/1.0")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val bodyString = response.body?.string() ?: return@withContext null
                    val json = JSONObject(bodyString)
                    val imagesList = mutableListOf<DrawingRecord>()
                    val imagesArr = json.optJSONArray("images")
                    if (imagesArr != null) {
                        for (i in 0 until imagesArr.length()) {
                            val obj = imagesArr.getJSONObject(i)
                            imagesList.add(DrawingRecord(
                                job_id = obj.getString("job_id"),
                                status = obj.getString("status"),
                                image_url = obj.optString("image_url"),
                                bitmap_hex = obj.optString("bitmap_hex"),
                                prompt = obj.optString("prompt"),
                                scroll_id = obj.optString("scroll_id").takeIf { it.isNotEmpty() },
                                seed = obj.optLong("seed", -1L).takeIf { it != -1L },
                                seq = obj.optInt("seq", -1).takeIf { it != -1 }
                            ))
                        }
                    }
                    return@withContext ScrollResponse(
                        success = json.optBoolean("success", false),
                        scroll_id = json.getString("scroll_id"),
                        seed = json.getLong("seed"),
                        generating = json.optBoolean("generating", false),
                        images = imagesList
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "getCurrentScroll error", e)
        }
        return@withContext null
    }

    suspend fun triggerScrollPrint(scrollId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$baseUrl/api/device/v1/scrolls/$scrollId/print")
                .header("x-device-token", deviceToken)
                .header("Authorization", "Bearer $deviceToken")
                .header("User-Agent", "CoursePlayerAndroid/1.0")
                .post("".toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                return@withContext response.isSuccessful
            }
        } catch (e: Exception) {
            Log.e(TAG, "triggerScrollPrint error", e)
        }
        return@withContext false
    }
}
