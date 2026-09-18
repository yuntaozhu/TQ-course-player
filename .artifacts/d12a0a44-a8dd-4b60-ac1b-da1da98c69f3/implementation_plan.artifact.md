# Aligning Android Client with Live Story Scroll Backend - Design & Implementation Plan

This document presents the detailed architectural design and implementation plan for upgrading the client state machine to align with the newly launched **Story Scroll (画卷 / Seed / Seq)** API on the production backend (`https://tanqibot.up.railway.app`).

---

## Technical Specifications

### 1. Scroll Core Concepts & Data Modeling
To prevent the client from becoming out of sync or displaying black/green screens, we will track the state of the active scroll.
- **Scroll State**:
  - `currentScrollId: String?`: Identifies the active story thread.
  - `currentSeed: Long?`: Shared integer seed for all drawings inside the current scroll.
- **Node Upgrades (`StoryPanelNode`)**:
  - Add `seq: Int` to ensure strict sorting within the RecyclerView scroll.
  - Add `scrollId: String` to bind the node to its specific paper scroll, preventing leftover images from showing in a newly opened scroll.

---

## Proposed Changes

### [Component 1] Network layer (`AiDrawingApiService.kt`)

#### [MODIFY] [AiDrawingApiService.kt](file:///Users/lauvalery/StudioProjects/TQ-course-player1/app/src/main/java/com/example/service/AiDrawingApiService.kt)
We will add three endpoints to match the backend:
1. `createNewScroll()`: `POST /api/device/v1/scrolls/new` -> Returns `scroll_id` and `seed` to initialize a pristine scroll.
2. `getCurrentScroll()`: `GET /api/device/v1/scrolls/current` -> Recovers/rebuilds scroll state on cold start/foreground return.
3. `triggerScrollPrint(scrollId: String)`: `POST /api/device/v1/scrolls/{scroll_id}/print` -> Moves all `ready` images in this scroll to `queued` for printing.

---

### [Component 2] Business Logic & State Machine (`TanqiDrawingStudioActivity.kt`)

#### [MODIFY] [TanqiDrawingStudioActivity.kt](file:///Users/lauvalery/StudioProjects/TQ-course-player1/app/src/main/java/com/example/ui/components/TanqiDrawingStudioActivity.kt)
- **Active Scroll Recovery (On Start)**:
  - In `onCreate` / `loadSessionHistory`, first call `getCurrentScroll()`. If successful:
    - Save `currentScrollId` and `currentSeed`.
    - Populate `storyScrollNodes` with any returned images (`images` array with status `ready`), sorted by `seq`.
- **"开新轴" (New Scroll)**:
  - Clicking `btn_reset_drawing`:
    - **Check Unprinted Work**: If `storyScrollNodes` is not empty, prompt: *“这一卷还没打印，要先打印还是直接开新卷？”* with buttons: [直接开新卷] [先打印出来] [取消].
    - On confirmation: call `createNewScroll()`, clear `storyScrollNodes`, reset the scroll view to blank paper, and save the new `scroll_id` & `seed`.
    - **CRITICAL**: Do **NOT** clear the chat stream (`rvChatStream`) or reset conversation. It only starts a fresh new canvas.
- **Filtering Ready Drawings**:
  - In `startDrawingPoller()`, when fetching `/drawings/ready`:
    - Filter: Only accept drawings where `drawing.scroll_id == currentScrollId`.
    - If `scroll_id` does not match, ignore the image (it belongs to an older scroll).
- **Out-of-box Voice Printing**:
  - In `handleApiResponse()`, if the voice/chat reply returns `action.type == "print"` and `action.status == "queued"`:
    - Automatically trigger printout using the returned base64/hex payload immediately, then call `/complete`.
    - If `status == "waiting"` or `"none"`, play TTS but do NOT print.
- **Whole-Scroll Group Printing**:
  - Clicking `btn_print_drawing` ("连打整幅画卷"):
    - Call `POST /api/device/v1/scrolls/{scroll_id}/print` to transition all ready drawings on the server to `queued`.
    - Sequentially print each node's high-res bytes with a 1.5-second feed buffer.
- **Empty State & Loaders**:
  - No green/black screens. When `generating == true` in `/drawings/ready`, append a "探奇正在绘制中..." placeholder item at the end of the scroll list.

---

## Verification Plan

### Automated Compilation
- Run `assembleDebug` tasks.

### Manual Verification Scenarios
1. **Cold Start Rebuild**: Close the app, re-enter. The previous scroll images should restore automatically via `scrolls/current`.
2. **Prune Old Scroll Leftovers**: Start a new scroll. Ensure any late-arriving drawings from the previous scroll (old `scroll_id`) are discarded and do not pollute the new canvas.
3. **Voice Print Trigger**: Speak "帮我打印刚才画的那只小狗". Verify the robot replies "好的，这就打印出来！" and prints it instantly.

---

## User Review Required

> [!NOTE]
> **Open Question 1:** Should we persist `currentScrollId` in Android `SharedPreferences` so that if the robot is completely powered off and turned back on, it can safely fall back to the same scroll if the network fails? (Recommended: Yes, we will save it to SharedPreferences as a fallback).
>
> **Open Question 2:** In the double-confirmation prompt when starting a new scroll (*“这一卷还没打印，要先打印还是直接开新卷？”*), should clicking [先打印出来] print the whole scroll and then automatically start the new scroll afterwards? (Recommended: Yes, we can trigger the sequential group print and then proceed to open the new scroll).
