# Thermal Printer Disconnect & Optimization Implementation Plan

Fix thermal printer disconnection (`UsbDeviceConnectionJNI close` / power drop / USB reset) when printing AI drawing bitmaps.

## Proposed Changes

### [Service]

#### [MODIFY] [ThermalPrinterManager.kt](file:///Users/lauvalery/StudioProjects/TQ-course-player1/app/src/main/java/com/example/service/ThermalPrinterManager.kt)
- Add a thread-safe mutex/lock (`Mutex` or `ReentrantLock`) around `printDrawingImage` to prevent concurrent printing jobs from flooding the printer buffer.
- Add height restriction / chunking safeguard for tall bitmaps to prevent memory pressure and USB bus buffer overflow.
- Add short delays between transfer batches if needed.

### [UI Components]

#### [MODIFY] [TanqiDrawingStudioDialog.kt](file:///Users/lauvalery/StudioProjects/TQ-course-player1/app/src/main/java/com/example/ui/components/TanqiDrawingStudioDialog.kt)
- Remove the automatic background print trigger (`drawingBitmap?.let { ... ThermalPrinterManager.printDrawingImage(...) }`) inside `handleApiResponse`.
- Rely entirely on the user explicitly clicking the "🖨️ 打印这幅画作" button to avoid double-printing conflicts and power surges.

## Verification Plan

### Automated Tests
- Build project with `./gradlew assembleDebug` to verify no compilation errors.

### Manual Verification
- Deploy to D7 robot hardware, open AI Drawing Studio, generate an image, and click print. Verify that the printer completes successfully without disconnecting.
