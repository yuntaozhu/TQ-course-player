# Fix Voice Control and Migrate from Google GSA

The goal is to resolve the `GsaErrorCode: 524292` issue by disabling Google GSA and switching to the robot's built-in Baidu/iFlytek services. Additionally, we will fix logic flaws like microphone conflicts and double-triggered commands.

## User Review Required

> [!IMPORTANT]
> **Cancellation of Google GSA**: We will strictly filter out Google services in `SpeechUtils`. If no other `SpeechRecognizer` service (like Baidu or iFlytek) is found, the app will rely solely on the robot's system Broadcasts.
> **VoicePageController Audio Recording**: We will disable the manual `AudioRecord` in `VoicePageController` because it likely competes for the microphone with the robot's built-in Baidu/iFlytek services, causing them to fail.

## Proposed Changes

### [Speech Utilities]

#### [MODIFY] [SpeechUtils.kt](file:///Users/lauvalery/StudioProjects/TQ-course-player1/app/src/main/java/com/example/utils/SpeechUtils.kt)
- Update `getRecognitionService` to **return null** if only Google packages are available. This prevents the app from using the faulty GSA engine.
- Refine candidate filtering to be more robust for local Chinese services.

### [UI Components]

#### [MODIFY] [CourseSlidesPlayer.kt](file:///Users/lauvalery/StudioProjects/TQ-course-player1/app/src/main/java/com/example/ui/components/CourseSlidesPlayer.kt)
- **Deduplication Logic**: Add a `lastCommandTime` and `lastCommandText` to `handleVoiceCommand` to prevent processing the same command multiple times (e.g., once from partial results and once from final results).
- **Fix Microphone Conflict**:
    - Ensure `SpeechRecognizer` is only initialized if a non-Google service is found.
    - Remove the automatic retry of `SpeechRecognizer` if it continues to fail with "fat" error codes.
- **Broadcast Receiver**: Ensure the robot's voice broadcast receiver is robust and handles all known intent actions for Baidu/iFlytek.

### [Voice Services]

#### [MODIFY] [VoicePageController.kt](file:///Users/lauvalery/StudioProjects/TQ-course-player1/app/src/main/java/com/example/service/VoicePageController.kt)
- Disable `AudioRecord` initialization to avoid MIC occupation.
- Transform this class into a pure "Command Router" that receives events from the system and forwards them to the UI, relying on the robot's built-in STT services.

## Verification Plan

### Automated Tests
- Run existing unit tests to ensure no regressions in course navigation.

### Manual Verification
1. Deploy to the robot hardware.
2. Observe Logcat for `VoiceControlDebug` tags.
3. Verify that `SpeechRecognizer` does NOT use Google (it should either use Baidu/iFlytek or not start at all).
4. Speak "下一页" (Next Page) and "上一页" (Previous Page).
5. Confirm that the page changes exactly once per command.
6. Verify that "探奇AI" wake word still works via the broadcast receiver.
