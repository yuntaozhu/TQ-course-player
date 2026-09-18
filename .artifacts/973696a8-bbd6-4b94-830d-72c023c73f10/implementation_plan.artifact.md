# Implementation Plan - Enhanced Diagnostic Logging for Voice Control

This plan aims to improve the diagnostic capabilities of the app by capturing detailed logs related to voice control and exporting them to both USB storage and the internal storage root.

## User Review Required

> [!IMPORTANT]
> - **Internal Storage Root**: The "system root" copy will be placed in the root of the user-accessible internal storage (e.g., `/sdcard` or `/storage/emulated/0`).
> - **Process Recording**: The log will now include a snapshot of running processes (`ps`) to help identify which speech services are active or failing.

## Proposed Changes

### [Component Name] log-utils

#### [MODIFY] [LogManager.kt](file:///Users/lauvalery/StudioProjects/TQ-course-player1/app/src/main/java/com/example/utils/LogManager.kt)
- **Enhanced Log Content**:
    - Capture full `logcat -d`.
    - Capture `ps -A` (or `ps`) to list all processes.
    - Specifically check for and log the status of common speech packages:
        - `com.google.android.googlequicksearchbox`
        - `com.iflytek.*`
        - `com.baidu.speech.*`
        - `com.aispeech.*`
- **Dual Export**:
    - Export to all discovered USB drives.
    - Export to the root of internal storage (`Environment.getExternalStorageDirectory()`).
- **Improved Feedback**:
    - Return a summary of where logs were saved to display in the UI.

### [Component Name] ui-components

#### [MODIFY] [CourseSlidesPlayer.kt](file:///Users/lauvalery/StudioProjects/TQ-course-player1/app/src/main/java/com/example/ui/components/CourseSlidesPlayer.kt)
- Update the "导出Logcat日志" button action to use the enhanced `LogManager` and show a more detailed toast/message about the save locations.

## Verification Plan

### Manual Verification
1.  **Trigger Export**: Use the button in the Voice Simulator Dialog.
2.  **Check USB**: Verify the log file exists on the USB drive.
3.  **Check Internal Storage**: Verify the log file exists at `/sdcard` or the internal storage root.
4.  **Verify Content**: Open the log file and ensure it contains:
    *   Logcat output.
    *   Process list (`ps`).
    *   Specific speech service status logs.
