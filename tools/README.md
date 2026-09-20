# 课件 course.json 生成说明

## 目录约定（开发机 → U 盘）

```
G:\课件\1册\第1册第13课电话\
  course.json          ← 本脚本生成
  第1册第13课电话.doc
  resource\*.png|mp3|mp4
```

拷贝到机器人：

```
/mnt/usb_storage/USB_DISK2/udisk0/1册/第1册第13课电话/...
```

## 重新生成

```bat
python tools/generate_course_json.py
```

依赖：本机安装 Microsoft Word + `pip install pywin32`

## 教案标记

| 标记 | 含义 |
|------|------|
| `@导入.png` | 本页主图/视频 |
| `@改装音乐.mp3` / `@xx.mp3*3` | 页内音频 |
| `+10` | 停留秒数（活动时间） |
| `{点名}` | 生成时改为「请一位小朋友」 |
