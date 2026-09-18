package com.example.utils

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.util.Log

object SpeechUtils {
    private const val TAG = "SpeechUtils"

    /**
     * Finds the best Speech Recognition service on the device.
     * Prefers local Baidu or iFlytek services and explicitly avoids Google.
     */
    fun getRecognitionService(context: Context): ComponentName? {
        val pm = context.packageManager
        val services = pm.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        
        Log.i(TAG, "Available Recognition Services: ${services.size}")
        services.forEach { 
            Log.d(TAG, "Found Service: ${it.serviceInfo.packageName} / ${it.serviceInfo.name}")
        }
        
        // Filter out the faulty Google Search App (GSA) service
        val nonGsaServices = services.filter { 
            val pkg = it.serviceInfo.packageName.lowercase()
            val isGsa = pkg.contains("com.google.android.googlequicksearchbox")
            if (isGsa) {
                Log.w(TAG, "Filtering out GSA Service: $pkg")
            }
            !isGsa
        }
        
        if (nonGsaServices.isEmpty()) {
            Log.w(TAG, "No suitable recognition services found (Blocked GSA or none available).")
            return null
        }

        val candidates = nonGsaServices

        // Priority 1: iFlytek, Baidu, Aispeech, Rokid, Sogou, Xiaodu, or general "voice" services
        candidates.firstOrNull { 
            val pkg = it.serviceInfo.packageName.lowercase()
            pkg.contains("iflytek") || pkg.contains("baidu") || pkg.contains("aispeech") || 
            pkg.contains("rokid") || pkg.contains("nuance") || pkg.contains("sogou") ||
            pkg.contains("turing") || pkg.contains("xiaodu") || pkg.contains("voice") ||
            pkg.contains("speech")
        }?.let {
            val component = ComponentName(it.serviceInfo.packageName, it.serviceInfo.name)
            Log.i(TAG, "Selected Priority 1 (Local/Speech Service): ${it.serviceInfo.packageName}")
            return component
        }

        // Priority 2: Robot/Hardware specific
        candidates.firstOrNull { 
            val pkg = it.serviceInfo.packageName.lowercase()
            pkg.contains("robot") || pkg.contains("hardware") || pkg.contains("device")
        }?.let {
            val component = ComponentName(it.serviceInfo.packageName, it.serviceInfo.name)
            Log.i(TAG, "Selected Priority 2 (Robot/Hardware): ${it.serviceInfo.packageName}")
            return component
        }

        // Priority 3: Any non-GSA service
        nonGsaServices.firstOrNull()?.let {
            val component = ComponentName(it.serviceInfo.packageName, it.serviceInfo.name)
            Log.i(TAG, "Selected Priority 3 (Non-GSA fallback): ${it.serviceInfo.packageName}")
            return component
        }

        return null
    }

    /**
     * Creates a voice recognition intent with preferred settings for this application.
     */
    fun createVoiceIntent(language: String = "zh-CN"): Intent {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            // Extra safety to force offline if the service supports it
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
        }
        return intent
    }
}
