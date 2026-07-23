# Fix androidx.compose.ui:ui-test-junit4 Resolution

The error "Failed to resolve: androidx.compose.ui:ui-test-junit4" is caused by the dependency being declared without a version in `libs.versions.toml`, and the Compose BOM (which would provide the version) only being applied to the `implementation` configuration. Test configurations like `androidTestImplementation` and `testImplementation` need their own `platform(libs.androidx.compose.bom)` declaration to resolve Compose dependencies correctly.

## User Review Required
> [!NOTE]
> This change adds the Compose BOM to the test configurations to ensure all Compose-related test dependencies use the same version as the main app.

## Proposed Changes

### app module

#### [MODIFY] [app/build.gradle.kts](file:///Users/lauvalery/StudioProjects/TQ-course-player1/app/build.gradle.kts)
- Add `androidTestImplementation(platform(libs.androidx.compose.bom))` to the dependencies block.
- Add `testImplementation(platform(libs.androidx.compose.bom))` to the dependencies block.

## Verification Plan

### Automated Tests
- Run `gradlew :app:assembleAndroidTest` to verify that dependencies are resolved.
- Run `gradlew :app:assembleDebug` to ensure no regressions.

### Manual Verification
- Perform a Gradle Sync in Android Studio.
