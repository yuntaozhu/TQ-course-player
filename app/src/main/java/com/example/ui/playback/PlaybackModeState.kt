package com.example.ui.playback

import com.example.ui.ClassroomCommand
import com.example.ui.PlaybackMode
import com.example.robot.RobotHardwareController

/**
 * Interface for Playback Mode specific behaviors (State Pattern).
 */
interface PlaybackModeState {
    val mode: PlaybackMode
    fun onCommand(command: ClassroomCommand, controller: RobotHardwareController, contextText: String? = null)
    fun onPageChanged(controller: RobotHardwareController, pageText: String, autoRead: Boolean)
}

class AutoPlaybackState : PlaybackModeState {
    override val mode = PlaybackMode.AUTO
    
    override fun onCommand(command: ClassroomCommand, controller: RobotHardwareController, contextText: String?) {
        // In Auto mode, some commands might be ignored or handled differently
        DefaultPlaybackState.handle(command, controller, contextText)
    }

    override fun onPageChanged(controller: RobotHardwareController, pageText: String, autoRead: Boolean) {
        if (autoRead) {
            controller.speak(pageText)
        }
    }
}

class VoicePlaybackState : PlaybackModeState {
    override val mode = PlaybackMode.VOICE
    
    override fun onCommand(command: ClassroomCommand, controller: RobotHardwareController, contextText: String?) {
        DefaultPlaybackState.handle(command, controller, contextText)
    }

    override fun onPageChanged(controller: RobotHardwareController, pageText: String, autoRead: Boolean) {
        // Voice mode might not auto-read by default
    }
}

class ManualPlaybackState : PlaybackModeState {
    override val mode = PlaybackMode.MANUAL_REMOTE
    
    override fun onCommand(command: ClassroomCommand, controller: RobotHardwareController, contextText: String?) {
        DefaultPlaybackState.handle(command, controller, contextText)
    }

    override fun onPageChanged(controller: RobotHardwareController, pageText: String, autoRead: Boolean) {
        // Manual mode stays quiet until commanded
    }
}

object DefaultPlaybackState {
    fun handle(command: ClassroomCommand, controller: RobotHardwareController, contextText: String?) {
        when (command) {
            is ClassroomCommand.NEXT -> {
                controller.moveHandNext()
            }
            is ClassroomCommand.PREV -> {
                controller.moveHandPrev()
            }
            is ClassroomCommand.READ -> {
                contextText?.let { controller.speak(it) }
            }
            is ClassroomCommand.STOP -> {
                controller.stopHand()
            }
            is ClassroomCommand.PRAISE -> {
                controller.praise()
            }
            is ClassroomCommand.EMERGENCY_STOP -> {
                controller.emergencyStop()
            }
        }
    }
}
