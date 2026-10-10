package com.example.robot

import android.content.Context
import android.util.Log
import com.example.service.RobotHardwareManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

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
        private val actionGeneration = AtomicInteger(0)
        /**
         * 上一页/下一页共用交替相位。
         * false → 下一次奇数相：左手抬 + 右手落
         * true  → 下一次偶数相：左手落 + 右手抬
         */
        private val nextIsEvenFlip = AtomicBoolean(false)
        /** 手臂抬起到位大约需要的时间，短于这个值下一条指令会打断举手。 */
        private const val ARM_RAISE_MS = 1400L
        private const val ARM_RESET_MS = 900L
        private const val HEAD_MOVE_MS = 600L
        /** 左右臂同时发令时的短间隔，避免总线冲突。 */
        private const val OPPOSITE_ARM_GAP_MS = 120L
    }

    /**
     * 老师翻页时并入的手臂指令。上一页与下一页共用一组单手抬落循环：
     * 奇数次左手抬右手落，偶数次左手落右手抬。
     * 本页课件动作里已有举手时不再额外做翻页手势，避免叠在一起。
     */
    fun composeTeacherFlipAction(pageAction: String): String {
        val pageRaises = containsHandRaise(pageAction)
        val gesture = when {
            pageRaises -> ""
            nextIsEvenFlip.get() -> "flip_right_up"
            else -> "flip_left_up"
        }
        val combined = listOf(gesture, pageAction.trim())
            .filter { it.isNotEmpty() }
            .joinToString(";")
        syncHandFlag(combined)
        return combined
    }

    /** 退出本节课或切换模式：取消未完成动作，并清零抬手计数。 */
    fun resetPageTurnState() {
        nextIsEvenFlip.set(false)
        actionGeneration.incrementAndGet()
    }

    private fun containsHandRaise(action: String): Boolean {
        val lower = action.lowercase()
        return lower.contains("raise_hand") ||
            lower.contains("raise_right") ||
            lower.contains("raise_left") ||
            lower.contains("flip_left_up") ||
            lower.contains("flip_right_up") ||
            lower.contains("右手抬起") ||
            lower.contains("左手抬起")
    }

    private fun syncHandFlag(action: String) {
        var evenNext = nextIsEvenFlip.get()
        for (token in action.lowercase().split(';')) {
            val t = token.trim()
            if (t.isEmpty()) continue
            when {
                t == "flip_left_up" || t.contains("raise_left") || t.contains("左手抬起") ->
                    evenNext = true
                t == "flip_right_up" || t.contains("raise_hand") || t.contains("raise_right") ||
                    t.contains("右手抬起") ->
                    evenNext = false
                t.contains("hand_reset") || t.contains("双手复位") ||
                    t == "reset" || t.contains("reset_all") || t == "复位" ->
                    evenNext = false
            }
        }
        nextIsEvenFlip.set(evenNext)
    }

    /** 答题等非翻页动作结束后，让抬/落计数跟手臂实际指令对齐。 */
    fun rememberActionPose(action: String) {
        syncHandFlag(action)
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
     * 新的一段动作会作废上一段；翻页取消时不再继续发后面的指令。
     * 举手、抬头等动作自带最短到位时间，短于实物行程的 sleep 会被拉长。
     */
    suspend fun executeAction(actionStr: String) {
        if (actionStr.isBlank()) return
        val generation = actionGeneration.incrementAndGet()
        val actions = actionStr.split(";")
        var settleMs = 0L
        try {
            for (act in actions) {
                ensureCurrent(generation)
                val trimmed = act.trim()
                if (trimmed.isEmpty()) continue
                if (trimmed.lowercase().startsWith("sleep")) {
                    val requested = trimmed.substringAfter("|", "500").toLongOrNull() ?: 500L
                    delay(maxOf(requested.coerceIn(0L, 30_000L), settleMs))
                    settleMs = 0L
                } else {
                    if (settleMs > 0L) {
                        delay(settleMs)
                        settleMs = 0L
                        ensureCurrent(generation)
                    }
                    settleMs = dispatchOne(trimmed)
                }
            }
            if (settleMs > 0L) {
                ensureCurrent(generation)
                delay(settleMs)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Action failed: $actionStr", e)
        }
    }

    private suspend fun ensureCurrent(generation: Int) {
        if (generation != actionGeneration.get() || !currentCoroutineContext().isActive) {
            throw CancellationException()
        }
    }

    /** @return 这条指令发出后、下一条指令之前至少要等的毫秒数。复合动作已在内部等完，返回 0。 */
    private suspend fun dispatchOne(raw: String): Long {
        val lower = raw.lowercase()
        return when {
            lower.startsWith("sleep") -> {
                val ms = raw.substringAfter("|", "500").toLongOrNull() ?: 500L
                delay(ms.coerceIn(0L, 30_000L))
                0L
            }

            lower == "head_up" || lower == "抬头" || lower.contains("head_up") -> {
                RobotHardwareManager.controlHead(context, 4)
                HEAD_MOVE_MS
            }
            lower == "head_center" || lower == "head_reset" || lower == "回中" || lower.contains("head_center") -> {
                RobotHardwareManager.controlHead(context, 0)
                HEAD_MOVE_MS
            }
            lower == "head_down" || lower == "低头" -> {
                RobotHardwareManager.controlHead(context, 5)
                HEAD_MOVE_MS
            }
            lower == "head_left" || lower == "左转头" -> {
                RobotHardwareManager.controlHead(context, 1)
                HEAD_MOVE_MS
            }
            lower == "head_right" || lower == "右转头" -> {
                RobotHardwareManager.controlHead(context, 2)
                HEAD_MOVE_MS
            }
            lower == "shake_head" || lower == "摇头" || lower.contains("shake_head") -> {
                shakeHead()
                0L
            }
            lower == "nod_head" || lower == "点头" -> {
                nodHead()
                0L
            }

            lower == "flip_left_up" || lower == "左手抬右手落" -> {
                // 奇数相：左右臂同时换位，只等一轮到位时间
                RobotHardwareManager.controlHand(context, 1)
                delay(OPPOSITE_ARM_GAP_MS)
                RobotHardwareManager.controlHand(context, 5)
                ARM_RAISE_MS
            }
            lower == "flip_right_up" || lower == "左手落右手抬" -> {
                // 偶数相：左右臂同时换位
                RobotHardwareManager.controlHand(context, 2)
                delay(OPPOSITE_ARM_GAP_MS)
                RobotHardwareManager.controlHand(context, 4)
                ARM_RAISE_MS
            }
            lower == "raise_hand" || lower == "raise_right" || lower == "右手抬起" || lower.contains("raise_hand") -> {
                RobotHardwareManager.controlHand(context, 4)
                ARM_RAISE_MS
            }
            lower == "raise_left" || lower == "左手抬起" -> {
                RobotHardwareManager.controlHand(context, 1)
                ARM_RAISE_MS
            }
            lower == "wave_hand" || lower == "招手" || lower.contains("wave_hand") -> {
                waveHand()
                0L
            }
            lower == "hand_reset" || lower == "reset_hands" || lower == "双手复位" -> {
                RobotHardwareManager.controlHand(context, 0)
                ARM_RESET_MS
            }
            lower == "left_hand_reset" || lower == "左手复位" -> {
                RobotHardwareManager.controlHand(context, 8)
                ARM_RESET_MS
            }
            lower == "right_hand_reset" || lower == "右手复位" -> {
                RobotHardwareManager.controlHand(context, 9)
                ARM_RESET_MS
            }
            lower == "hand_stop" || lower == "stop_hands" || lower == "双手停止" -> {
                RobotHardwareManager.controlHand(context, 7)
                200L
            }
            lower == "left_hand_stop" -> {
                RobotHardwareManager.controlHand(context, 3)
                200L
            }
            lower == "right_hand_stop" -> {
                RobotHardwareManager.controlHand(context, 6)
                200L
            }
            lower == "left_hand_down" || lower == "左手放下" -> {
                RobotHardwareManager.controlHand(context, 2)
                ARM_RAISE_MS
            }
            lower == "right_hand_down" || lower == "右手放下" -> {
                RobotHardwareManager.controlHand(context, 5)
                ARM_RAISE_MS
            }

            lower.startsWith("motor_forward") || lower.startsWith("前进") -> {
                runMotorBrief(1, parseDurationMs(raw, 800L))
                0L
            }
            lower.startsWith("motor_back") || lower.startsWith("motor_backward") || lower.startsWith("后退") -> {
                runMotorBrief(2, parseDurationMs(raw, 800L))
                0L
            }
            lower.startsWith("motor_left") || lower.startsWith("底盘左转") -> {
                runMotorBrief(3, parseDurationMs(raw, 600L))
                0L
            }
            lower.startsWith("motor_right") || lower.startsWith("底盘右转") -> {
                runMotorBrief(4, parseDurationMs(raw, 600L))
                0L
            }
            lower == "motor_stop" || lower == "急停" || lower == "stop_motor" -> {
                RobotHardwareManager.setMotorSpeed(context, 0)
                RobotHardwareManager.controlMotor(context, 0)
                200L
            }

            lower == "reset" || lower == "reset_all" || lower == "复位" || lower.contains("reset") -> {
                RobotHardwareManager.resetAllHardware(context)
                ARM_RESET_MS
            }

            else -> {
                Log.w(TAG, "Unknown action token: $raw")
                0L
            }
        }
    }

    private fun parseDurationMs(raw: String, defaultMs: Long): Long {
        val part = raw.substringAfter("|", "")
        return part.toLongOrNull()?.coerceIn(0L, 5_000L) ?: defaultMs
    }

    private suspend fun shakeHead() {
        RobotHardwareManager.controlHead(context, 1)
        delay(500)
        RobotHardwareManager.controlHead(context, 2)
        delay(500)
        RobotHardwareManager.controlHead(context, 0)
        delay(HEAD_MOVE_MS)
    }

    private suspend fun nodHead() {
        RobotHardwareManager.controlHead(context, 4)
        delay(550)
        RobotHardwareManager.controlHead(context, 0)
        delay(HEAD_MOVE_MS)
    }

    private suspend fun waveHand() {
        RobotHardwareManager.controlHand(context, 1)
        delay(ARM_RAISE_MS)
        RobotHardwareManager.controlHand(context, 8)
        delay(400)
        RobotHardwareManager.controlHand(context, 1)
        delay(ARM_RAISE_MS)
        RobotHardwareManager.controlHand(context, 0)
        delay(ARM_RESET_MS)
    }

    private suspend fun runMotorBrief(dir: Int, durationMs: Long) {
        RobotHardwareManager.setMotorSpeed(context, 20)
        RobotHardwareManager.controlMotor(context, dir)
        delay(durationMs)
        RobotHardwareManager.setMotorSpeed(context, 0)
        RobotHardwareManager.controlMotor(context, 0)
    }
}
