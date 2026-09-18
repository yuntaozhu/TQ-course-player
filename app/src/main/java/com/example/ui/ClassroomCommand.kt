package com.example.ui

sealed class ClassroomCommand {
    object NEXT : ClassroomCommand()
    object PREV : ClassroomCommand()
    object READ : ClassroomCommand()
    object STOP : ClassroomCommand()
    object PRAISE : ClassroomCommand()
    object EMERGENCY_STOP : ClassroomCommand()
}
