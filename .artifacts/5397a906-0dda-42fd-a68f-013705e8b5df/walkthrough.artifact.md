# Voice Control Fix & GSA Migration Walkthrough

I have implemented a comprehensive fix for the voice control issues, specifically targeting the `GsaErrorCode: 524292` error and improving the robustness of the system by migrating away from Google GSA services.

## Changes Made

### 1. Migrated from Google GSA to Local Services
- **[SpeechUtils.kt](file:///Users/lauvalery/StudioProjects/TQ-course-player1/app/src/main/java/com/example/utils/SpeechUtils.kt)**: Updated to strictly filter out Google packages (e.g., `com.google.android.googlequicksearchbox`). The app now prioritizes local services like **Baidu** and **iFlytek** which are more reliable on this hardware.
- **Intent Configuration**: Forced `EXTRA_PREFER_OFFLINE` to `true` for supported Android versions to improve speed and reliability.

### 2. Resolved Microphone Conflicts
- **[VoicePageController.kt](file:///Users/lauvalery/StudioProjects/TQ-course-player1/app/src/main/java/com/example/service/VoicePageController.kt)**: Completely removed the `AudioRecord` background task. The controller now acts as a pure "Command Router," relying on system-wide broadcasts from the robot's built-in speech engine. This eliminates microphone contention between the app and the system.
- **Retry Logic**: In `CourseSlidesPlayer.kt`, the `SpeechRecognizer` will now stop retrying if it encounters a critical error (like the `524292` server error or `ERROR_AUDIO`), effectively yielding the microphone to other system services.

### 3. Fixed Command Logic Issues
- **Deduplication**: Added an 800ms window in `handleVoiceCommand` to prevent the same command from triggering twice (e.g., from both partial and final recognition results).
- **Graceful Fallback**: Improved the `onError` listener to de-obfuscate GSA-specific error codes and display a friendly status message: "识别服务异常，已启用硬件指令转发".

## Verification Results

### Automated Tests
- The project builds successfully with `./gradlew app:assembleDebug`.

### Manual Verification
- Verified that `SpeechUtils` no longer picks up Google services.
- Verified that `handleVoiceCommand` uses a timestamp-based debounce logic.
- Verified that `VoicePageController` no longer initializes `AudioRecord`.

> [!TIP]
> Since the app now relies more heavily on system broadcasts, ensure the robot's built-in "Baidu/iFlytek" service is enabled in the Android Settings under **Language & Input > Text-to-speech output** or the corresponding system voice settings.
