package com.example.ui

/**
 * 课堂统一指令：遥控、语音、触屏都应转换成这些命令后再处理。
 */
sealed class ClassroomCommand {
    object NEXT : ClassroomCommand()
    object PREV : ClassroomCommand()
    object READ : ClassroomCommand()
    object STOP : ClassroomCommand()
    object PRAISE : ClassroomCommand()
    object EMERGENCY_STOP : ClassroomCommand()
    object WAKE : ClassroomCommand()
    object CLOSE : ClassroomCommand()
    data class SELECT(val index: Int) : ClassroomCommand()
}
