package com.example.robot

import android.content.Context
import android.util.Log
import com.example.service.RobotHardwareManager
import kotlinx.coroutines.delay

/**
 * 课件 action 字符串 → 实测机器人控制参数。
 *
 * 手臂 robot_hand_control(type, 0)：
 *  0 双手复位 / 1 左抬 / 2 左放 / 3 左停 / 4 右抬 / 5 右放 / 6 右停 / 7 双停 / 8 左复位 / 9 右复位
 *
 * 头部 robot_head_control(type, 0)：
 *  0 回中 / 1 左转 / 2 右转 / 4 抬头 / 5 低头
 *  （禁止校准 2,1）
 *
 * 底盘：先 set_speed，再 motor_control；正式页慎用，课件里可用 motor_forward|毫秒 等短时动作。
 */
class RobotHardwareController(private val context: Context) {

    companion object {
        private const val TAG = "RobotAction"
    }

    fun moveHandNext() {
        RobotHardwareManager.controlHand(context, 4)
    }

    fun moveHandPrev() {
        RobotHardwareManager.controlHand(context, 1)
    }

    fun speak(text: String) {
        RobotHardwareManager.speakViaCloudApi(context, text)
    }

    fun stopHand() {
        RobotHardwareManager.controlHand(context, 7)
    }

    fun praise() {
        // 答对/点赞：右手抬起 + 点头鼓励
        RobotHardwareManager.controlHand(context, 4)
        RobotHardwareManager.controlHead(context, 4)
        RobotHardwareManager.speakViaCloudApi(context, "小朋友你太棒啦！为你点赞！")
    }

    fun emergencyStop() {
        RobotHardwareManager.setMotorSpeed(context, 0)
        RobotHardwareManager.controlMotor(context, 0)
        RobotHardwareManager.controlHand(context, 7)
        RobotHardwareManager.resetAllHardware(context)
    }

    /**
     * 解析课件 JSON 的 action 字段，分号分隔，顺序执行。
     * 例：raise_hand;sleep|600;shake_head
     *     head_up;sleep|700;head_center
     */
    suspend fun executeAction(actionStr: String) {
        if (actionStr.isBlank()) return
        val actions = actionStr.split(";")
        for (act in actions) {
            val trimmed = act.trim()
            if (trimmed.isEmpty()) continue
            try {
                dispatchOne(trimmed)
            } catch (e: Exception) {
                Log.e(TAG, "Action failed: $trimmed", e)
            }
        }
    }

    private suspend fun dispatchOne(raw: String) {
        val lower = raw.lowercase()
        when {
            lower.startsWith("sleep") -> {
                val ms = raw.substringAfter("|", "500").toLongOrNull() ?: 500L
                delay(ms.coerceIn(0L, 30_000L))
            }

            // —— 头部 ——
            lower == "head_up" || lower == "抬头" ->
                RobotHardwareManager.controlHead(context, 4)
            lower == "head_center" || lower == "head_reset" || lower == "回中" ->
                RobotHardwareManager.controlHead(context, 0)
            lower == "head_down" || lower == "低头" ->
                RobotHardwareManager.controlHead(context, 5)
            lower == "head_left" || lower == "左转头" ->
                RobotHardwareManager.controlHead(context, 1)
            lower == "head_right" || lower == "右转头" ->
                RobotHardwareManager.controlHead(context, 2)
            lower == "shake_head" || lower == "摇头" -> shakeHead()
            lower == "nod_head" || lower == "点头" -> nodHead()

            // —— 手臂（正式页优先抬起/复位/停止，慎用放下）——
            lower == "raise_hand" || lower == "raise_right" || lower == "右手抬起" ->
                RobotHardwareManager.controlHand(context, 4)
            lower == "raise_left" || lower == "左手抬起" ->
                RobotHardwareManager.controlHand(context, 1)
            lower == "wave_hand" || lower == "招手" -> waveHand()
            lower == "hand_reset" || lower == "reset_hands" || lower == "双手复位" ->
                RobotHardwareManager.controlHand(context, 0)
            lower == "left_hand_reset" || lower == "左手复位" ->
                RobotHardwareManager.controlHand(context, 8)
            lower == "right_hand_reset" || lower == "右手复位" ->
                RobotHardwareManager.controlHand(context, 9)
            lower == "hand_stop" || lower == "stop_hands" || lower == "双手停止" ->
                RobotHardwareManager.controlHand(context, 7)
            lower == "left_hand_stop" ->
                RobotHardwareManager.controlHand(context, 3)
            lower == "right_hand_stop" ->
                RobotHardwareManager.controlHand(context, 6)
            // 放下：仅显式指令才执行（越过复位位）
            lower == "left_hand_down" || lower == "左手放下" ->
                RobotHardwareManager.controlHand(context, 2)
            lower == "right_hand_down" || lower == "右手放下" ->
                RobotHardwareManager.controlHand(context, 5)

            // —— 底盘短时动作 motor_forward|1500 ——
            lower.startsWith("motor_forward") || lower.startsWith("前进") ->
                runMotorBrief(1, parseDurationMs(raw, 800L))
            lower.startsWith("motor_back") || lower.startsWith("motor_backward") || lower.startsWith("后退") ->
                runMotorBrief(2, parseDurationMs(raw, 800L))
            lower.startsWith("motor_left") || lower.startsWith("底盘左转") ->
                runMotorBrief(3, parseDurationMs(raw, 600L))
            lower.startsWith("motor_right") || lower.startsWith("底盘右转") ->
                runMotorBrief(4, parseDurationMs(raw, 600L))
            lower == "motor_stop" || lower == "急停" || lower == "stop_motor" -> {
                RobotHardwareManager.setMotorSpeed(context, 0)
                RobotHardwareManager.controlMotor(context, 0)
            }

            // —— 全局复位 ——
            lower == "reset" || lower == "reset_all" || lower == "复位" ->
                RobotHardwareManager.resetAllHardware(context)

            // 兼容旧写法 contains
            lower.contains("head_up") -> RobotHardwareManager.controlHead(context, 4)
            lower.contains("head_center") -> RobotHardwareManager.controlHead(context, 0)
            lower.contains("shake_head") -> shakeHead()
            lower.contains("wave_hand") -> waveHand()
            lower.contains("raise_hand") -> RobotHardwareManager.controlHand(context, 4)
            lower.contains("reset") -> RobotHardwareManager.resetAllHardware(context)

            else -> Log.w(TAG, "Unknown action token: $raw")
        }
    }

    private fun parseDurationMs(raw: String, defaultMs: Long): Long {
        val part = raw.substringAfter("|", "")
        return part.toLongOrNull()?.coerceIn(0L, 5_000L) ?: defaultMs
    }

    private suspend fun shakeHead() {
        RobotHardwareManager.controlHead(context, 1)
        delay(350)
        RobotHardwareManager.controlHead(context, 2)
        delay(350)
        RobotHardwareManager.controlHead(context, 0)
    }

    private suspend fun nodHead() {
        RobotHardwareManager.controlHead(context, 4)
        delay(400)
        RobotHardwareManager.controlHead(context, 0)
    }

    private suspend fun waveHand() {
        RobotHardwareManager.controlHand(context, 1)
        delay(450)
        RobotHardwareManager.controlHand(context, 8)
        delay(200)
        RobotHardwareManager.controlHand(context, 1)
        delay(450)
        RobotHardwareManager.controlHand(context, 0)
    }

    private suspend fun runMotorBrief(dir: Int, durationMs: Long) {
        RobotHardwareManager.setMotorSpeed(context, 20)
        RobotHardwareManager.controlMotor(context, dir)
        delay(durationMs)
        RobotHardwareManager.setMotorSpeed(context, 0)
        RobotHardwareManager.controlMotor(context, 0)
    }
}
