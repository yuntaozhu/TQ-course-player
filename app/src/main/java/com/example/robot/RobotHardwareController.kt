package com.example.robot

import android.content.Context
import com.example.service.RobotHardwareManager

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
    fun executeAction(actionStr: String) {
        if (actionStr.isEmpty()) return
        val actions = actionStr.split(";")
        for (act in actions) {
            val trimmed = act.trim()
            when {
                trimmed.contains("head_up") -> RobotHardwareManager.controlHead(context, 4)
                trimmed.contains("head_center") -> RobotHardwareManager.controlHead(context, 0)
                trimmed.contains("shake_head") -> RobotHardwareManager.controlHead(context, 1)
                trimmed.contains("wave_hand") -> RobotHardwareManager.controlHand(context, 1)
                trimmed.contains("reset") -> RobotHardwareManager.resetAllHardware(context)
            }
        }
    }
}
