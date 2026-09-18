package com.example.service

import java.util.Collections

/**
 * ConversationHistoryManager is a thread-safe accumulator for multi-turn dialogue context.
 * Used to synthesize high-quality image prompts for Doubao Image Generation.
 */
object ConversationHistoryManager {
    private val history = Collections.synchronizedList(mutableListOf<ChatMessage>())

    data class ChatMessage(val role: String, val content: String)

    fun addMessage(role: String, content: String) {
        history.add(ChatMessage(role, content))
        // Keep last 10 turns to avoid context overflow
        if (history.size > 20) {
            history.removeAt(0)
        }
    }

    fun clear() {
        history.clear()
    }

    fun getHistorySummary(): String {
        return history.joinToString("\n") { "${it.role}: ${it.content}" }
    }

    fun synthesizePrompt(triggerText: String): String {
        // Find the last user subjects mentioned before the trigger
        // Filter out common trigger phrases to avoid polluting the prompt
        val contextBuffer = history.filter { 
            it.role == "user" && !it.content.contains(Regex(".*(画出来|就画这个|画吧|帮我画|开始画|生成图片).*")) 
        }
        val lastUserMsgs = contextBuffer.takeLast(3).joinToString("，") { it.content }
        
        return if (lastUserMsgs.isNotEmpty()) {
            "请根据以下描述画一幅画：$lastUserMsgs。要求风格可爱，色彩鲜艳。"
        } else {
            // If no prior context, try to clean up the trigger text
            triggerText.replace(Regex(".*(画出来|画吧|帮我画|开始画|生成图片)"), "").trim().takeIf { it.isNotEmpty() }
                ?.let { "请画一幅关于“$it”的画，要求色彩丰富、活泼。" }
                ?: "请画一幅可爱的小动物，正在草地上玩耍。"
        }
    }
}
