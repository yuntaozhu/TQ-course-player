# 探奇/小飞机器人 课件播放器 (CourseSlidesPlayer) 升级与 AI 服务集成方案

---

## 一、 项目背景与核心目标

结合《D7 小艾机器人二次开发总体规划》、《接手提示词》以及 **Tanqi Bot AI 服务接口 (`https://tanqibot.up.railway.app/docs#/`)**，本项目旨在将传统的单向“静态课件播放器”升级为**“多模态交互式智能 AI 助教”**。

通过集成底层硬件驱动（头/手动作控制）、本地语音/手势识别，以及 **Tanqi Bot 云端 AI 服务**，让探奇机器人能够在播放课件时：
1. **能听会说**：支持语音控制翻页，并能随时回答孩子与老师的现场提问。
2. **智能互动**：一键呼叫探奇机器人开启 AI 对话，基于当前课件内容进行科普与延伸。
3. **肢体表达**：AI 在回答的同时自动推荐并触发机器人的头手动作与表情，增强课堂趣味性。

---

## 二、 Tanqi Bot AI 服务 API 深度集成分析 (`https://tanqibot.up.railway.app/docs#/`)

基于 `https://tanqibot.up.railway.app/docs#/` 提供的 AI 接口能力，可为课件播放器赋能以下 5 大核心场景：

### 1. 实时 AI 语音对话 (`/chat` / `/v1/chat/completions`)
* **集成方案**：在课件播放器右下角/右上角提供悬浮的 **“🤖 呼叫探奇机器人”** 按钮。
* **功能逻辑**：
  - 点击或长按按钮触发拾音（配合 `SpeechRecognizer` 或 API 语音识别）。
  - 将幼儿/老师的提问发送给 Tanqi AI 服务。
  - AI 吐出回答文本后，机器人通过 TTS 实时播报，并伴随头/手动作。

### 2. 课件上下文随堂问答 (`/course/qa` 或 带上下文的 `/chat`)
* **集成方案**：将当前课件页面的 `text`（讲解词）、`question`（问题）及 `image`（图片主题）作为 Prompt 上下文（Context）注入 AI 请求。
* **功能逻辑**：
  - 当孩子对当前页内容产生疑问（例如：“为什么纸飞机能飞起来？”）时，AI 能结合当前页“纸飞机发射器/弹力”知识点给出浅显易懂的幼教式解答。

### 3. AI 驱动的机器人动作生成 (`/action/recommend` 或 Chat JSON 响应)
* **集成方案**：要求 AI 接口在返回回答文本时，附带推荐的硬件动作指令字段（如 `{"text": "太棒啦！纸飞机飞得真远", "action": "nod_head;raise_hand"}`）。
* **功能逻辑**：
  - 播放器接收到 AI 响应后，解析 `action` 并同步调用 `robot_head_control` / `robot_hand_control`，让机器人“边说边做动作”。

### 4. 动态延伸提问与互动出题 (`/quiz/generate`)
* **集成方案**：在互动题页或课件结尾页，点击“AI 延伸提问”按钮。
* **功能逻辑**：
  - AI 根据课件主题（如齿轮、棘轮、橡皮筋弹力）自动生成 1~2 道趣味延伸思考题，丰富课堂互动。

### 5. 儿童回答智能评价与鼓励 (`/quiz/evaluate`)
* **集成方案**：在幼儿回答互动题或进行语音回答后，将答案发送给 AI。
* **功能逻辑**：
  - AI 给出个性化的鼓励性评语（如“答对啦！你的小眼睛真仔细！”），并触发机器人欢呼动作（如双手举起）。

---

## 三、 课件播放器 (CourseSlidesPlayer) 升级版架构与交互设计

### 1. “探奇机器人 AI 对话”悬浮交互面板
* **UI 布局**：
  - 在全屏播放器右上角设置醒目的 **“🤖 探奇 AI 对话”** 悬浮胶囊按钮（带霓虹脉冲光晕与微光动画）。
  - 点击后展开弹性的透明玻璃拟态对话面板（Bottom Sheet 或 Dialog Overlay），显示机器人实时打字机文本与对话历史。
* **交互流程**：
  - 1. 点击“探奇 AI 对话” -> 2. 触发语音录制或弹出快捷问答气泡 -> 3. 请求 Tanqi Bot API -> 4. 机器人打字机显示回答 + TTS 播报 + 肢体动作 -> 5. 完成对话后自动收起或留存气泡。

### 2. 语音控制与触屏手势双重导航
* **语音翻页指令**：“上一页”、“下一页”、“重新讲解”、“选A”、“发射”等。
* **手势翻页**：支持左右滑动手势（`detectHorizontalDragGestures`，阈值 40dp）。
* **视觉手势**：结合摄像头识别举手/挥手动作，实现无人触碰交互。

### 3. 沉浸式 1024x768 (4:3) 适配与系统栏隐藏
* **全屏保障**：使用 `statusBarsPadding()` 与 `navigationBarsPadding()`，结合 `activePlayingCourse == null` 状态切换，彻底覆盖顶部 Header 与底部 App 导航栏。
* **4:3 视距保护**：媒体容器保持 4:3 黄金比例，居中缩放显示图片与视频，下方留足讲义与导航 Padding。
* **视频播放防弹窗**：`VideoView` 拦截 `setOnErrorListener`，发生软/硬解码失败时自动降级展示静态图与说明，防止出现原生 "Can't play this video" 错误弹窗。

---

## 四、 分阶段实施路线图 (Roadmap)

| 阶段 | 核心模块 | 主要任务与交付物 |
| :--- | :--- | :--- |
| **Phase 1** | **硬件动作与 UI 适配** | 1. 1024x768 4:3 居中沉浸式布局与安全边距调整。<br>2. 建立 `action` 字符串到机器人硬件 SDK (`robot_head_control`, `robot_hand_control`) 的协程解析器。<br>3. `VideoView` 异常拦截与自动降级。 |
| **Phase 2** | **Tanqi Bot AI 接口集成** | 1. 建立 `TanqiApiClient` 网络请求层（支持 `/chat` 与 `/course/qa`）。<br>2. 新增右上角 **“🤖 探奇 AI 对话”** 悬浮按钮与交互弹窗。<br>3. 实现课件上下文（当前页讲解词）自动带入 AI 请求。 |
| **Phase 3** | **语音/手势与 AI 播报联动** | 1. 扩展语音识别指令集与 UI 麦克风状态指示器。<br>2. 左右滑动手势优化。<br>3. AI 回答文本吐出时，同步触发 TTS 播报与动作推荐。 |
| **Phase 4** | **课堂智能拓展功能** | 1. 互动题 AI 智能评价与鼓励。<br>2. 基于 Tanqi API 的动态延伸提问功能。<br>3. U 盘课件导入与本地离线降级方案测试。 |

---

## 五、 给 AI 开发者的接手与开发提示词 (Detailed Prompt for AI Agent)

以下提示词可直接复制发送给 AI Coding Agent（如 Cursor, OpenClaw, Gemini 等）进行代码实现与维护：

```markdown
### 任务目标
请重构并升级小飞/探奇机器人 Android 项目中的课件播放器组件 `CourseSlidesPlayer.kt`，接入 **Tanqi Bot AI 服务 API (`https://tanqibot.up.railway.app/docs#/`)**，并新增“探奇 AI 对话”按钮、课件上下文随堂问答、语音/手势控制以及机器人头手动作配合。

### 核心实现规范与代码指引

1. **目标文件**：
   - 课件播放器：`app/src/main/java/com/example/ui/components/CourseSlidesPlayer.kt`
   - 主界面入口：`app/src/main/java/com/example/ui/components/BentoHomeScreen.kt`

2. **Tanqi Bot AI 服务 API 接入 (`https://tanqibot.up.railway.app/docs#/`)**：
   - **基础 Endpoint**：`https://tanqibot.up.railway.app/`
   - **AI 对话请求**：发送 POST 请求至 AI 对话接口（格式包含 `messages` 数组及当前课件页 context）。
   - **系统提示词 (System Prompt)**：设定角色为“探奇机器人，专为幼儿园小朋友解答科学与搭建问题的可爱助手，用简短、充满鼓励的童趣口吻回答”。
   - **上下文注入**：将 `currentPage.text`（讲义内容）和 `currentPage.question` 作为 Context 附在 Prompt 中。

3. **“🤖 探奇 AI 对话”悬浮按钮与 UI 面板**：
   - 在全屏播放器右上角（退出按钮下方）添加醒目的按钮：`TextButton` 或 `Card` 样式，标有 `"🤖 探奇 AI"`。
   - 点击后弹出一半屏弹窗或 Overlay 面板：
     - 展示历史对话列表（用户提问与 AI 回答）。
     - 提供按住/点击说话（语音输入）或快捷提问按键（如：“解释一下原理”、“再讲详细点”）。
     - AI 吐出回答时，调用系统的 TTS（如 `TextToSpeech`）进行语音播报，同时触发机器人打招呼/点头动作。

4. **机器人硬件动作映射**：
   解析 `currentPage.action` 或 AI 返回的 `action` 字段：
   - `"wave_hand"`：触发双手复位 + 头部左右轻晃。
   - `"head_up"` / `"head_center"`：触发抬头 (`4,0`) 与回中 (`0,0`)。
   - `"raise_hand"`：触发左手或右手抬起 (`1,0` / `4,0`)。
   在切换页面时通过 `LaunchedEffect(currentPageIndex)` 顺序执行，并在页面销毁时复位。

5. **全屏沉浸与 4:3 比例**：
   - 确保 `CourseSlidesPlayer` 占据全屏，并且在 `BentoHomeScreen` 中当 `activePlayingCourse != null` 时隐藏 App Header 与 Bottom Navigation Bar。
   - 课件主媒体容器保持 `aspectRatio(4f / 3f)` 居中显示，留出底部讲义与导航按钮的 Padding（至少 16.dp）。
   - 为 `VideoView` 捕获 `setOnErrorListener` 返回 `true`，防止产生原生 "Can't play this video" 错误弹窗。

### 交付验证
1. 使用 `compile_applet` 确保构建成功无语法错误。
2. 界面配色符合 M3 暗色调（`0xFF0F0D17`），整体高颜值、易操作、适应幼儿园教学环境。
```

---

## 六、 总结

本次升级将 **Tanqi Bot AI 服务的智能问答能力** 与 **小艾/探奇机器人的半人形硬件躯体** 深度融合。课件播放器不再仅仅是静态的图片/视频展示板，而是成为一个**能够实时听懂提问、能结合课件内容科普、能同步做出肢体动作的幼教机器人助教**。
