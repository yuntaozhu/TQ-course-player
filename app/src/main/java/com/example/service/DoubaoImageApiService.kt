package com.example.service

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * DoubaoImageApiService handles integration with VolcEngine CV / Ark Text-to-Image API.
 * Currently uses the proxy endpoint at Railway.
 */
object DoubaoImageApiService {
    private const val TAG = "DoubaoImageApiService"
    private var baseUrl: String = "https://tanqibot.up.railway.app"
    private var deviceToken: String = "test-token-123"

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    suspend fun generateImage(prompt: String): String? = withContext(Dispatchers.IO) {
        try {
            val json = JSONObject().apply {
                put("prompt", prompt)
            }
            val requestBody = json.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder()
                .url("$baseUrl/api/device/v1/draw") // Using the established drawing endpoint
                .header("x-device-token", deviceToken)
                .header("Authorization", "Bearer $deviceToken")
                .header("User-Agent", "CoursePlayerAndroid/1.1")
                .post(requestBody)
                .build()

            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val bodyString = response.body?.string() ?: return@withContext null
                    val jsonResponse = JSONObject(bodyString)
                    // Expecting {"success": true, "image_url": "..."} or similar
                    return@withContext jsonResponse.optString("image_url")
                        .takeIf { it.isNotEmpty() } ?: jsonResponse.optString("url")
                } else {
                    Log.e(TAG, "Image generation failed code ${response.code}")
                    return@withContext null
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "generateImage error", e)
            return@withContext null
        }
    }
}
