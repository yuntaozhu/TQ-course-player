# 课件 course.json 生成与播放说明

## 目录约定（开发机 → U 盘）

```
G:\课件\1册\第1册第01课长颈鹿和小蜗牛\
  xxx.md                 ← markitdown 从 Word 转换
  course.json            ← 本脚本由 MD 生成
  resource\*.png|mp3|mp4
```

拷贝到机器人：

```
/mnt/usb_storage/USB_DISK2/udisk0/1册/.../course.json
```

播放器打开某一课时，**只读该课目录下的 `course.json`**，再按相对路径加载 `resource/`。

## 重新生成

```bat
python tools/generate_course_json.py
```

优先读 `.md`；无 md 时回退 Word COM。

## 教案标记 → JSON

| 标记 | 含义 |
|------|------|
| `@导入.png` | 本页主图/视频 |
| `@改装音乐.mp3` / `@xx.mp3*3` | 页内音频 |
| `+10` | 停留秒数 |
| `{点名}` | 「请一位小朋友」+ `raise_hand;sleep\|600;shake_head` |
| 课后复习问句 | `type: 互动题页` |

## 机器人 action 词表（实测参数）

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
