# 课件 course.json / 语音生成说明（小i）

## 双机器人文件约定

同一课目录可并存 Bumi 与小i 规格，**共用** `resource/voice/*.mp3`：

| 角色 | 课件+动作 | 语音索引 | 动作字段 |
|------|-----------|----------|----------|
| 小i（本播放器） | `course.json` | `coursevoice_i.json` | `pages[].action` |
| Bumi | `courserobot.json` | `coursevoice.json` | `pages[].bumi` |
| 共用 | — | — | `resource/` 媒体与 `resource/voice/` |

本仓库脚本只生成小i 的 `course.json` / `coursevoice_i.json`，**不覆盖** Bumi 文件。

## 目录约定

```
F:\tqcourse\1册\第1册第01课长颈鹿和小蜗牛\
  xxx.md                 ← markitdown 从 Word 转换
  course.json            ← 小i：generate_course_json.py
  coursevoice_i.json     ← 小i：generate_course_voice.py
  courserobot.json       ← Bumi（若有，勿覆盖）
  coursevoice.json       ← Bumi（若有，勿覆盖）
  resource\*.png|mp3|mp4
  resource\voice\*.mp3   ← 旁白 TTS（共用）
```

拷贝到机器人后，播放器读取该课目录下的 `course.json`，语音优先 `coursevoice_i.json`。

## Word → MD

旧版 `.doc`（OLE）markitdown 不支持，请用 Word COM：

```bat
python tools/doc_to_md.py F:\tqcourse\1册 "第0[1-9]课"
```

`.docx` 可用 conda `markitdown`：

```bat
conda activate markitdown
markitdown "xxx.docx" -o "xxx.md"
```

## 重新生成 course.json

```bat
python tools/generate_course_json.py --root F:\tqcourse --lessons 1-9
python tools/generate_course_json.py --lesson "F:\tqcourse\1册\第1册第09课望远镜"
```

优先读 `.md`；无 md 时回退 Word COM。

## 预生成旁白 MP3

```bat
set DOUBAO_TTS_API_KEY=...
python tools/generate_course_voice.py --root F:\tqcourse --lessons 1-9
```

输出 `coursevoice_i.json`；已有同名 mp3 且未 `--force` 时跳过合成。

## 教案标记 → JSON

| 标记 | 含义 |
|------|------|
| `@导入.png` | 本页主图/视频 |
| `@改装音乐.mp3` / `@xx.mp3*3` | 页内音频 |
| `+10` | 停留秒数 |
| `{点名}` | 「请一位小朋友」+ `raise_hand;sleep\|1500;shake_head` |
| 课后复习问句 | `type: 互动题页` |

## 小i action 词表（实测参数）

写入 `pages[].action`，分号顺序执行：

| action | 硬件 |
|--------|------|
| `head_up` / `head_center` / `head_down` / `head_left` / `head_right` | 头 |
| `shake_head` | 左→右→回中 |
| `nod_head` | 抬头→回中 |
| `raise_hand` / `raise_left` | 右/左臂抬起 |
| `wave_hand` | 左手招手 |
| `hand_reset` / `hand_stop` | 双手复位/停止 |
| `sleep\|600` | 等待毫秒 |
| `motor_forward\|800` 等 | 短时底盘（结束后自动停） |
| `reset` | 头手复位 |

正式课件优先「抬起、复位、停止」；慎用手臂「放下」。禁止头部校准 `(2,1)`。
