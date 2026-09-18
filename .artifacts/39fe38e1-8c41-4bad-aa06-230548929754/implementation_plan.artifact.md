# Implementation Plan - Classroom Mode UI Visibility Fix

The user reported that the classroom mode selection is missing. Analysis shows that the mode selector UI is being obscured by floating buttons (Close and AI Chat) because they share the same screen space at the top of the `CourseSlidesPlayer`.

## User Review Required

> [!IMPORTANT]
> I will restructure the top bar of the slides player to integrate the **Close Button**, **Mode Selector**, and **AI Chat Button** into a single, cohesive header. This ensures all interactive elements are visible and accessible without overlapping.

## Proposed Changes

### UI Components

#### [MODIFY] [CourseSlidesPlayer.kt](file:///Users/lauvalery/StudioProjects/TQ-course-player1/app/src/main/java/com/example/ui/components/CourseSlidesPlayer.kt)
- **Header Restructuring**:
    - Remove the independent floating `IconButton` (onClose) and `Surface` (AI Chat).
    - Create a unified `HeaderBar` at the top of the main `Box`.
    - Place the **Close Button** at the start of this header.
    - Place the **Mode Selector** (Auto, Voice, Remote) in the center.
    - Place the **AI Chat Button** and **Timer/Switch** at the end.
- **Styling**:
    - Add a semi-transparent background to the header to ensure legibility against various course images.
    - Adjust padding to ensure buttons are large enough for comfortable touch on the D7 robot screen.

## Verification Plan

### Manual Verification
- **Visual Check**: Open any course and verify that the "自动上课", "语音上课", and "手动/遥控" chips are clearly visible at the top.
- **Interaction Check**:
    - Tap each mode and verify the selection state updates (highlighted color).
    - Tap the "Close" button to exit the course.
    - Tap the "AI Chat" button to open the overlay.
- **Overlap Verification**: Ensure that the AI Chat overlay or system status bars do not hide the mode chips.
