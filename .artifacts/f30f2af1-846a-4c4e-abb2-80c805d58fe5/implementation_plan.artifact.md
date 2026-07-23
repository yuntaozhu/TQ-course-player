# Implementation Plan - Fix Compose Test Dependency Resolution

The project is failing to resolve `androidx.compose.ui:ui-test-junit4` because it lacks a version. The project uses the Compose Bill of Materials (BOM) to manage versions, but it is currently only applied to the `implementation` configuration. This prevents test configurations (`testImplementation`, `androidTestImplementation`, `debugImplementation`) from correctly resolving Compose dependency versions.

## Proposed Changes

### [Component Name] app module

#### [MODIFY] [app/build.gradle.kts](file:///Users/lauvalery/StudioProjects/TQ-course-player1/app/build.gradle.kts)
- Add `platform(libs.androidx.compose.bom)` to `testImplementation`, `androidTestImplementation`, and `debugImplementation` configurations to ensure all Compose dependencies in these scopes can resolve their versions.

## Verification Plan

### Automated Tests
- Run `./gradlew app:assembleDebugAndroidTest` to verify that instrumentation test dependencies are resolved.
- Run `./gradlew app:testDebugUnitTest` to verify that unit test dependencies are resolved.

### Manual Verification
- Trigger a project sync in Android Studio.
