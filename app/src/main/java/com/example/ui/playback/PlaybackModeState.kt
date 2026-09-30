package com.example.ui.playback

import com.example.robot.RobotHardwareController
import com.example.ui.ClassroomCommand
import com.example.ui.PlaybackMode

/**
 * 三种上课模式的策略差异：谁自动读、谁自动翻页、谁开麦。
 * 翻页/朗读等 UI 副作用由 CourseSlidesPlayer 统一处理；这里只描述策略与硬件伴随动作。
 */
interface PlaybackModeState {
    val mode: PlaybackMode

    /** 进入新页时是否自动朗读讲解词 */
    fun shouldAutoRead(autoReadOnFlip: Boolean): Boolean

    /** 朗读结束后（或无需朗读时）是否启动自动下一页倒计时 */
    fun shouldAutoAdvance(): Boolean

    /** 是否启用 Vosk 语音监听 */
    fun shouldListenVoice(): Boolean

    /** 老师手动翻页/遥控翻页时，是否暂停自动倒计时 */
    fun pauseAutoOnManualNav(): Boolean

    /** 互动题页是否禁止自动翻页（等老师或语音作答） */
    fun holdOnQuizPage(): Boolean = true

    /** 指令对应的硬件伴随动作（举手等），不含翻页/朗读本身 */
    fun onHardwareCue(command: ClassroomCommand, controller: RobotHardwareController)
}

class AutoPlaybackState : PlaybackModeState {
    override val mode = PlaybackMode.AUTO

    override fun shouldAutoRead(autoReadOnFlip: Boolean) = true

    override fun shouldAutoAdvance() = true

    override fun shouldListenVoice() = false

    override fun pauseAutoOnManualNav() = true

    override fun onHardwareCue(command: ClassroomCommand, controller: RobotHardwareController) {
        DefaultPlaybackState.hardwareCue(command, controller)
    }
}

class VoicePlaybackState : PlaybackModeState {
    override val mode = PlaybackMode.VOICE

    /** 语音模式：默认不抢读，等老师说「朗读」或遥控 OK */
    override fun shouldAutoRead(autoReadOnFlip: Boolean) = false

    override fun shouldAutoAdvance() = false

    override fun shouldListenVoice() = true

    override fun pauseAutoOnManualNav() = false

    override fun onHardwareCue(command: ClassroomCommand, controller: RobotHardwareController) {
        DefaultPlaybackState.hardwareCue(command, controller)
    }
}

class ManualPlaybackState : PlaybackModeState {
    override val mode = PlaybackMode.MANUAL_REMOTE

    /** 遥控模式：翻上一页 / 下一页即朗读该页 */
    override fun shouldAutoRead(autoReadOnFlip: Boolean) = true

    override fun shouldAutoAdvance() = false

    override fun shouldListenVoice() = false

    override fun pauseAutoOnManualNav() = false

    /**
     * 遥控翻页不附加固定抬手。
     * 页内点名、摇头、抬头等由 course.json 的 action 在进页时执行。
     * 互动题答对/答错仍走答题反馈动作。
     */
    override fun onHardwareCue(command: ClassroomCommand, controller: RobotHardwareController) {
        when (command) {
            is ClassroomCommand.NEXT, is ClassroomCommand.PREV -> Unit
            else -> DefaultPlaybackState.hardwareCue(command, controller)
        }
    }
}

object DefaultPlaybackState {
    fun hardwareCue(command: ClassroomCommand, controller: RobotHardwareController) {
        when (command) {
            is ClassroomCommand.NEXT -> controller.moveHandNext()
            is ClassroomCommand.PREV -> controller.moveHandPrev()
            is ClassroomCommand.STOP -> controller.stopHand()
            is ClassroomCommand.PRAISE -> controller.praise()
            is ClassroomCommand.EMERGENCY_STOP -> controller.emergencyStop()
            is ClassroomCommand.WAKE -> controller.moveHandNext()
            else -> Unit
        }
    }
}
