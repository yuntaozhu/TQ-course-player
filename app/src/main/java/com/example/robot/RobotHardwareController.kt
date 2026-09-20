package com.example.robot

import android.content.Context
import com.example.service.RobotHardwareManager
import kotlinx.coroutines.delay

/**
 * High-level controller for Robot Hardware actions.
 * Encapsulates the specific parameters for RobotHardwareManager.
 */
class RobotHardwareController(private val context: Context) {

    fun moveHandNext() {
        RobotHardwareManager.controlHand(context, 4) // Right up
    }

    fun moveHandPrev() {
        RobotHardwareManager.controlHand(context, 1) // Left up
    }

    fun speak(text: String) {
        RobotHardwareManager.speakViaCloudApi(context, text)
    }

    fun stopHand() {
        RobotHardwareManager.controlHand(context, 0)
    }

    fun praise() {
        RobotHardwareManager.controlHand(context, 4)
        RobotHardwareManager.speakViaCloudApi(context, "小朋友你太棒啦！为你点赞！")
    }

    fun emergencyStop() {
        RobotHardwareManager.resetAllHardware(context)
    }

    /**
     * 解析课件 action 字符串，支持：
     * head_up / head_center / shake_head / wave_hand / reset / sleep|毫秒
     */
    suspend fun executeAction(actionStr: String) {
        if (actionStr.isBlank()) return
        val actions = actionStr.split(";")
        for (act in actions) {
            val trimmed = act.trim()
            if (trimmed.isEmpty()) continue
            when {
                trimmed.startsWith("sleep", ignoreCase = true) -> {
                    val ms = trimmed.substringAfter("|", "500").toLongOrNull() ?: 500L
                    delay(ms.coerceIn(0L, 10_000L))
                }
                trimmed.contains("head_up") -> RobotHardwareManager.controlHead(context, 4)
                trimmed.contains("head_center") -> RobotHardwareManager.controlHead(context, 0)
                trimmed.contains("shake_head") -> RobotHardwareManager.controlHead(context, 1)
                trimmed.contains("wave_hand") -> RobotHardwareManager.controlHand(context, 1)
                trimmed.contains("raise_hand") -> RobotHardwareManager.controlHand(context, 4)
                trimmed.contains("reset") -> RobotHardwareManager.resetAllHardware(context)
            }
        }
    }
}
