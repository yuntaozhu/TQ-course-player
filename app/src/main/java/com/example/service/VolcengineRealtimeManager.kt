package com.example.service

import android.util.Base64
import android.util.Log
import okhttp3.*
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

/**
 * VolcengineRealtimeManager handles the Realtime S2S v3 Duplex WebSocket connection.
 * Enhanced with state machine, intent interception, and paced data safety.
 */
object VolcengineRealtimeManager {
    private const val TAG = "VolcRealtimeManager"
    
    enum class State { IDLE, CONNECTING, READY, STREAMING, DISCONNECTED }
    @Volatile var currentState = State.IDLE
        private set

    private var client: OkHttpClient = getUnsafeOkHttpClient()

    private fun getUnsafeOkHttpClient(): OkHttpClient {
        return try {
            val trustAllCerts = arrayOf<javax.net.ssl.TrustManager>(object : javax.net.ssl.X509TrustManager {
                override fun checkClientTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
            })

            val sslContext = try {
                javax.net.ssl.SSLContext.getInstance("TLSv1.2")
            } catch (e: Exception) {
                javax.net.ssl.SSLContext.getInstance("TLS")
            }
            sslContext.init(null, trustAllCerts, java.security.SecureRandom())
            val tls12SocketFactory = Tls12SocketFactory(sslContext.socketFactory)

            OkHttpClient.Builder()
                .sslSocketFactory(tls12SocketFactory, trustAllCerts[0] as javax.net.ssl.X509TrustManager)
                .hostnameVerifier { _, _ -> true }
                .protocols(listOf(Protocol.HTTP_1_1))
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.SECONDS) 
                .writeTimeout(15, TimeUnit.SECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create OkHttpClient", e)
            OkHttpClient.Builder().build()
        }
    }

    private var webSocket: WebSocket? = null
    private var currentConfig: VolcRealtimeConfig? = null
    
    private var retryCount = 0
    private const val MAX_RETRIES = 3
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val robotResponseBuffer = StringBuilder()

    // Intent Detection Patterns (Simplified Chinese)
    private val drawIntentPattern = Pattern.compile("^.*(画出来|就画这个|画吧|帮我画|开始画|生成图片|画一个|画一只).*$")

    // Callbacks
    var onConnected: (() -> Unit)? = null
    var onDisconnected: (() -> Unit)? = null
    var onMessageReceived: ((String) -> Unit)? = null
    var onAudioReceived: ((ByteArray) -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    var onIntentDetected: ((String) -> Unit)? = null

    fun connect(config: VolcRealtimeConfig) {
        if (currentState == State.CONNECTING || currentState == State.READY || currentState == State.STREAMING) return
        
        currentState = State.CONNECTING
        currentConfig = config
        Log.i(TAG, "Connecting to v3 Duplex WebSocket...")
        
        val request = try {
            Request.Builder()
                .url(config.url)
                .addHeader("X-Api-Key", config.apiKey)
                .addHeader("User-Agent", "CoursePlayerAndroid/1.1")
                .build()
        } catch (e: Exception) {
            Log.e(TAG, "Malformed URL", e)
            onError?.invoke("Invalid URL")
            currentState = State.IDLE
            return
        }

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.i(TAG, "WebSocket Opened. Sending SessionCreate.")
                currentState = State.READY
                retryCount = 0
                sendSessionCreate() 
                onConnected?.invoke()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleJsonMessage(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                currentState = State.DISCONNECTED
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                currentState = State.IDLE
                onDisconnected?.invoke()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.e(TAG, "WebSocket Failure: ${t.message}")
                currentState = State.IDLE
                
                if (retryCount < MAX_RETRIES) {
                    retryCount++
                    mainHandler.postDelayed({ connect(config) }, 2000)
                } else {
                    onError?.invoke(t.message ?: "Connection failed")
                    onDisconnected?.invoke()
                }
            }
        })
    }

    fun disconnect() {
        webSocket?.close(1000, "Normal closure")
        webSocket = null
        currentState = State.IDLE
    }

    private fun mapTimbreToOfficialId(voiceType: String): String {
        return when (voiceType) {
            "Anna" -> "zh_female_vv_uranus_bigtts"
            "Mia" -> "zh_female_xiaohe_uranus_bigtts"
            "Bella" -> "zh_female_peiqi_uranus_bigtts"
            else -> {
                if (voiceType.contains("_bigtts")) {
                    voiceType
                } else {
                    "zh_female_vv_uranus_bigtts"
                }
            }
        }
    }

    private fun sendSessionCreate(voiceType: String = "Anna") {
        val officialVoice = mapTimbreToOfficialId(voiceType)
        val event = JSONObject().apply {
            put("type", "session.create")
            put("session", JSONObject().apply {
                put("model", currentConfig?.model ?: "1.2.6.1")
                put("instructions", "你是一个亲切的小助手，可以和小朋友聊天。当小朋友说想画画时，请确认他想画的主题。")
                put("voice", officialVoice)
                put("modalities", org.json.JSONArray().apply { put("text"); put("audio") })
                put("turn_detection", JSONObject().apply { put("type", "server_vad") })
                put("audio", JSONObject().apply {
                    put("voice", officialVoice)
                    put("input", JSONObject().apply {
                        put("format", JSONObject().apply {
                            put("type", "pcm")
                            put("sample_rate", 16000)
                        })
                    })
                    put("output", JSONObject().apply {
                        put("format", JSONObject().apply {
                            put("type", "pcm_s16le")
                            put("sample_rate", 24000)
                        })
                    })
                })
                put("input_audio_transcription", JSONObject().apply {
                    put("model", "seed-asr-v1")
                })
            })
        }
        sendText(event.toString())
    }

    private fun sendSessionUpdate(voiceType: String = "Anna") {
        val officialVoice = mapTimbreToOfficialId(voiceType)
        val modelVersion = currentConfig?.model ?: "1.2.6.1"
        val event = JSONObject().apply {
            put("type", "session.update")
            put("session", JSONObject().apply {
                put("model", modelVersion)
                put("instructions", "你是一个亲切的探奇小画师，引导小朋友进行创作。")
                put("voice", officialVoice)
                put("modalities", org.json.JSONArray().apply { put("text"); put("audio") })
                put("turn_detection", JSONObject().apply { put("type", "server_vad") })
                put("audio", JSONObject().apply {
                    put("voice", officialVoice)
                    put("input", JSONObject().apply {
                        put("format", JSONObject().apply {
                            put("type", "pcm")
                            put("sample_rate", 16000)
                        })
                    })
                    put("output", JSONObject().apply {
                        put("format", JSONObject().apply {
                            put("type", "pcm_s16le")
                            put("sample_rate", 24000)
                        })
                    })
                })
                put("input_audio_transcription", JSONObject().apply {
                    put("model", "seed-asr-v1")
                })
            })
        }
        sendText(event.toString())
    }

    fun startSession(voiceType: String = "Anna") {
        if (currentState != State.READY && currentState != State.STREAMING) return
        sendSessionUpdate(voiceType)
        currentState = State.STREAMING
    }

    fun sendAudio(pcmData: ByteArray) {
        if (currentState != State.STREAMING) return
        
        val base64Audio = Base64.encodeToString(pcmData, Base64.NO_WRAP)
        val event = JSONObject().apply {
            put("type", "input_audio_buffer.append")
            put("audio", base64Audio)
        }
        sendText(event.toString())
    }

    fun sendTextMessage(text: String) {
        if (currentState != State.STREAMING) return
        
        // 1. Create conversation item
        val itemId = UUID.randomUUID().toString()
        val itemEvent = JSONObject().apply {
            put("type", "conversation.item.create")
            put("item", JSONObject().apply {
                put("id", itemId)
                put("type", "message")
                put("role", "user")
                put("content", org.json.JSONArray().apply {
                    put(JSONObject().apply {
                        put("type", "input_text")
                        put("text", text)
                    })
                })
            })
        }
        sendText(itemEvent.toString())
        
        // 2. Trigger response generation
        val responseEvent = JSONObject().apply {
            put("type", "response.create")
        }
        sendText(responseEvent.toString())
    }

    fun commitAudio() {
        if (currentState != State.STREAMING) return
        val event = JSONObject().apply { put("type", "input_audio_buffer.commit") }
        sendText(event.toString())
    }

    private fun sendText(text: String) {
        Log.d(TAG, "WebSocket Sending Event: $text")
        webSocket?.send(text)
    }

    private fun handleJsonMessage(text: String) {
        try {
            val json = JSONObject(text)
            val type = json.optString("type")
            Log.d(TAG, "Inbound WebSocket Event: $type")
            
            when (type) {
                "response.audio.delta", "response.output_audio.delta" -> {
                    val base64Delta = json.optString("delta")
                    if (base64Delta.isNotEmpty()) {
                        val audioData = Base64.decode(base64Delta, Base64.DEFAULT)
                        // Strip RIFF/WAVE header if present to avoid clicking/static noise
                        val cleanPcm = if (audioData.size > 44 && 
                            audioData[0].toInt().toChar() == 'R' && 
                            audioData[1].toInt().toChar() == 'I' && 
                            audioData[2].toInt().toChar() == 'F' && 
                            audioData[3].toInt().toChar() == 'F') {
                            audioData.copyOfRange(44, audioData.size)
                        } else {
                            audioData
                        }
                        onAudioReceived?.invoke(cleanPcm)
                    }
                }
                "response.text.delta", "response.output_text.delta" -> {
                    val deltaText = json.optString("delta")
                    if (deltaText.isNotEmpty()) {
                        val legacyMsg = JSONObject().apply {
                            put("text_response", deltaText)
                            put("type", "text_delta")
                        }
                        onMessageReceived?.invoke(legacyMsg.toString())
                        // Accumulate robot history chunk
                        robotResponseBuffer.append(deltaText)
                    }
                }
                "response.audio_transcript.done", "transcript" -> {
                    val transcript = json.optString("text").takeIf { it.isNotEmpty() }
                        ?: json.optString("transcript")
                    if (!transcript.isNullOrEmpty()) {
                        Log.i(TAG, "Transcript: $transcript")
                        // Many v3 servers use 'transcript' for user speech
                        // If it's a final transcript, we treat it as user input
                        if (json.optBoolean("is_final", true)) {
                            ConversationHistoryManager.addMessage("user", transcript)
                            val legacyMsg = JSONObject().apply {
                                put("text_response", transcript)
                                put("type", "input_transcription")
                            }
                            onMessageReceived?.invoke(legacyMsg.toString())
                            checkIntent(transcript)
                        }
                    }
                }
                "response.done", "response.complete" -> {
                    // Commit buffered robot response to history
                    val fullResponse = robotResponseBuffer.toString()
                    if (fullResponse.isNotEmpty()) {
                        ConversationHistoryManager.addMessage("robot", fullResponse)
                        robotResponseBuffer.setLength(0)
                    }
                }
                "conversation.item.input_audio_transcription.completed" -> {
                    val transcript = json.optString("transcript")
                    if (transcript.isNotEmpty()) {
                        Log.i(TAG, "ASR Final: $transcript")
                        // Accumulate user history
                        ConversationHistoryManager.addMessage("user", transcript)
                        
                        val legacyMsg = JSONObject().apply {
                            put("text_response", transcript)
                            put("type", "input_transcription")
                        }
                        onMessageReceived?.invoke(legacyMsg.toString())
                        checkIntent(transcript)
                    }
                }
                "error" -> {
                    val msg = json.optJSONObject("error")?.optString("message") ?: "Server error"
                    Log.e(TAG, "Server Error: $msg")
                    onError?.invoke(msg)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "JSON Parse Error", e)
        }
    }

    private fun checkIntent(text: String) {
        val matcher = drawIntentPattern.matcher(text)
        if (matcher.find()) {
            Log.i(TAG, "Drawing Intent Detected: $text")
            onIntentDetected?.invoke(text) // Pass full user utterance for complete context
        }
    }
}
