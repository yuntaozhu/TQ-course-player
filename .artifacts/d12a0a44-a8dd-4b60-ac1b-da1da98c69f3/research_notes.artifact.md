# Research Notes - Voice Interaction Issues

## Identified Issues

### 1. Audio Sample Rate Mismatch
- **VolcengineRealtimeManager**: Requests 24000 Hz output from server.
- **RealtimeAudioHandler**: Plays at 16000 Hz.
- **Result**: Audio sounds slow and deep, or triggers system errors due to resampling pressure.

### 2. AudioTrack Initialization (AUDIO_OUTPUT_FLAG_FAST)
- Current code uses deprecated `AudioTrack` constructor.
- Denied `FAST` flag on RK3288 Android 5.1.1 is likely due to:
    - Sample rate (16k) not being native (usually 44.1k/48k).
    - Missing `AudioAttributes`.
    - Buffer size not being a multiple of hardware period.

### 3. TanqiDrawingStudioActivity Crash
- **Error**: `java.lang.IndexOutOfBoundsException: Invalid index 4, size is 1`.
- **Cause**: `robotMsgIdx` is a local variable captured in the SSE lambda. If `messagesList` is cleared (e.g. by `handleResetConversation`) while a delta is received, the app crashes.

### 4. Duplex Communication Logic
- `handleRealtimeVoiceRecording` only calls `commitAudio()` on stop (PTT behavior).
- The `silenceGenerator` sends zero-energy frames every 20ms. This might confuse the server's VAD.

## Proposed Solutions

1. **Standardize Sample Rate**: Force both input and output to 16000 Hz in `VolcengineRealtimeManager` to match `RealtimeAudioHandler`.
2. **Modernize AudioTrack**: Use `AudioAttributes` and `AudioFormat` builders. Use `STREAM_VOICE_CALL` for better priority.
3. **Fix Crash**: Add a safety check before accessing `messagesList` in the SSE callback.
4. **Refine Duplex**: Ensure the server is configured for the correct sample rate.
