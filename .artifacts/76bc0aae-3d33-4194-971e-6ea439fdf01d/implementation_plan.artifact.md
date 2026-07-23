# Implementation Plan - Fix Unresolved Reference 'test' in Instrumented Tests

The user is encountering an `Unresolved reference 'test'` error in `ExampleInstrumentedTest.kt`. This is because the required AndroidX Test dependencies are added using `testImplementation` (for unit tests) instead of `androidTestImplementation` (for instrumented tests).

## Proposed Changes

### [Component Name] :app module

#### [MODIFY] [app/build.gradle.kts](file:///Users/lauvalery/StudioProjects/TQ-course-player1/app/build.gradle.kts)
- Add `androidTestImplementation` dependencies for `junit`, `androidx.junit`, `androidx.core`, `androidx.runner`, and `androidx.espresso.core`.

## Verification Plan

### Automated Tests
- Run `./gradlew :app:compileDebugAndroidTestKotlin` to verify that the instrumented tests now compile successfully.
