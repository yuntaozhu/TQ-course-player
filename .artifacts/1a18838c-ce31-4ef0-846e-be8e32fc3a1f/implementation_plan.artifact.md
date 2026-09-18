# Implementation Plan - Fix TanqiDrawingStudioActivity Crash

The application crashes with `java.lang.IllegalStateException: You need to use a Theme.AppCompat theme (or descendant) with this activity.` when opening `TanqiDrawingStudioActivity`. This is because the activity extends `AppCompatActivity` but uses a platform theme (`android:Theme.Material.Light.NoActionBar`) instead of an `AppCompat` theme.

## User Review Required

> [!IMPORTANT]
> The proposed fix involves changing the global application theme parent from `android:Theme.Material.Light.NoActionBar` to `Theme.AppCompat.DayNight.NoActionBar`. This might cause minor visual changes in elements using platform styles, but it is necessary for `AppCompatActivity` compatibility.

## Proposed Changes

### [app]

#### [MODIFY] [themes.xml](file:///Users/lauvalery/StudioProjects/TQ-course-player1/app/src/main/res/values/themes.xml)
- Change the parent of `Theme.MyApplication` to `Theme.AppCompat.DayNight.NoActionBar` (or `Theme.AppCompat.Light.NoActionBar` to match the current "Light" parent).
- Given the UI in `activity_tanqi_drawing_studio.xml` is dark-themed (`#1A1829`), `Theme.AppCompat.DayNight.NoActionBar` or a Dark theme might be more appropriate, but `Theme.AppCompat.Light.NoActionBar` is a safer drop-in for the current platform Light theme.

## Verification Plan

### Manual Verification
- Deploy the app to the emulator.
- Navigate to `TanqiDrawingStudioActivity`.
- Verify the activity launches without crashing.
- Verify the UI components (Buttons, EditText, RecyclerView) look correct.
