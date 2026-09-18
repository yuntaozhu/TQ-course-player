package com.example.service

interface SseChatListener {
    fun onText(delta: String)
    fun onAudio(base64: String)
    fun onAction(action: AiAction)
    fun onCompleted()
    fun onError(t: Throwable)
}
