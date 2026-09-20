#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
从 G:\\课件 下每课的 .doc + resource/ 生成 course.json。

教案约定（探奇机器人课）：
  - 正文中 @文件名 绑定本页媒体
  - +N 表示停留/活动秒数
  - @音频.mp3*次数 为背景/音效
  - {点名} 为课堂互动占位，生成时改写成友好提示
"""

from __future__ import annotations

import json
import os
import re
import sys
from pathlib import Path

ROOT = Path(r"G:\课件")
OUT_REPORT = Path(r"E:\project\TQ-course-player\tools\generate_report.txt")

# 媒体标记
MEDIA_RE = re.compile(r"@([^\s@]+)")
DURATION_RE = re.compile(r"\+(\d+)")
STAR_AUDIO_RE = re.compile(r"@([^@\s]+\.(?:mp3|wav))\*(\d+)", re.I)


def extract_doc_text(doc_path: Path) -> str:
    """用 Word COM 抽取 .doc 纯文本。"""
    import win32com.client  # type: ignore

    word = win32com.client.Dispatch("Word.Application")
    word.Visible = False
    word.DisplayAlerts = 0
    try:
        doc = word.Documents.Open(str(doc_path), False, True)
        try:
            text = doc.Content.Text
        finally:
            doc.Close(False)
        return text or ""
    finally:
        word.Quit()


def find_resource_dir(lesson_dir: Path) -> Path:
    res = lesson_dir / "resource"
    return res if res.is_dir() else lesson_dir


def resolve_media(name: str, res_dir: Path) -> str | None:
    """返回相对课时目录的路径，如 resource/导入.png。"""
    base = name.strip()
    candidates = [
        res_dir / base,
        lesson_parent_resource(res_dir) / base if res_dir.name == "resource" else res_dir / base,
    ]
    # also try basename
    for c in (res_dir / Path(base).name,):
        candidates.append(c)
    for c in candidates:
        if c.is_file():
            if c.parent.name == "resource":
                return f"resource/{c.name}"
            return c.name
    # 文件可能稍后拷贝，仍写 resource/ 相对路径
    if (res_dir / Path(base).name).parent.name == "resource" or res_dir.name == "resource":
        return f"resource/{Path(base).name}"
    return f"resource/{Path(base).name}"


def lesson_parent_resource(res_dir: Path) -> Path:
    return res_dir


def lesson_title_from_folder(folder_name: str) -> str:
    # 第1册第13课电话 -> 第13课 电话
    m = re.search(r"第(\d+)册第0*(\d+)课(.+)", folder_name)
    if m:
        return f"第{int(m.group(2))}课 {m.group(3)}"
    return folder_name


def category_from_folder(folder_name: str, book_name: str) -> str:
    m = re.search(r"第(\d+)册", folder_name) or re.search(r"(\d+)册", book_name)
    if m:
        return f"第{m.group(1)}册"
    return book_name


def clean_speech(text: str) -> str:
    t = text
    t = STAR_AUDIO_RE.sub("", t)
    t = MEDIA_RE.sub("", t)
    t = DURATION_RE.sub("", t)
    t = t.replace("{点名}", "请一位小朋友")
    t = re.sub(r"\s+", " ", t).strip()
    t = t.replace(" ,", "，").strip(" ，。;；")
    if t and t[-1] not in "。！？…":
        t += "。"
    return t


def parse_doc_to_pages(raw: str, res_dir: Path, work_name: str) -> list[dict]:
    """
    将教案按「主视觉变化」合并为页。
    同一 @png/@mp4 连续段落合并；音频挂到当前页。
    """
    # 统一换行
    text = raw.replace("\r\n", "\n").replace("\r", "\n")
    # 有些 Word 导出用 \x07 等，清掉
    text = re.sub(r"[\x00-\x08\x0b\x0c\x0e-\x1f]", " ", text)

    # 按 @媒体 或换行切成片段；保留顺序
    # 先按行拆，空行忽略
    lines = [ln.strip() for ln in text.split("\n") if ln.strip()]
    if len(lines) <= 1:
        # 可能整段在一行，用 @ 再切
        parts = re.split(r"(?=@)", text)
        lines = [p.strip() for p in parts if p.strip()]

    pages: list[dict] = []
    cur: dict | None = None

    def flush():
        nonlocal cur
        if cur is None:
            return
        speech = clean_speech(cur["raw_text"])
        if not speech and not cur.get("image"):
            cur = None
            return
        if not speech:
            speech = f"请看大屏幕，我们一起学习{work_name}。"
        page = {
            "type": "讲解页",
            "text": speech,
            "action": cur.get("action", ""),
            "wait": True,
            "duration": int(cur.get("duration_sec", 8)) * 1000,
            "image": cur.get("image", ""),
        }
        if cur.get("audio"):
            page["audio"] = cur["audio"]
        pages.append(page)
        cur = None

    for line in lines:
        medias = MEDIA_RE.findall(line)
        star_audios = STAR_AUDIO_RE.findall(line)
        durations = [int(x) for x in DURATION_RE.findall(line)]
        duration_sec = max(durations) if durations else None

        image = None
        audio = None
        for m in medias:
            low = m.lower()
            if low.endswith((".png", ".jpg", ".jpeg", ".webp", ".gif", ".mp4", ".webm")):
                image = resolve_media(m, res_dir)
            elif low.endswith((".mp3", ".wav", ".ogg")):
                audio = resolve_media(m, res_dir)
        for a, _times in star_audios:
            audio = resolve_media(a, res_dir)

        # 新主视觉则开新页
        if image and cur and cur.get("image") and image != cur.get("image"):
            flush()

        if cur is None:
            cur = {
                "raw_text": "",
                "image": image or "",
                "audio": audio or "",
                "duration_sec": duration_sec or 8,
                "action": "",
            }
            if image and "导入" in image:
                cur["action"] = "head_up;sleep|700;head_center"
            if image and ("点赞" in image or "分享" in image):
                cur["action"] = "shake_head"
        else:
            if image and not cur.get("image"):
                cur["image"] = image
            if audio:
                cur["audio"] = audio
            if duration_sec is not None:
                # 活动时间取更大值（搭建等待等）
                cur["duration_sec"] = max(cur.get("duration_sec", 8), duration_sec)

        cur["raw_text"] = (cur["raw_text"] + " " + line).strip()

    flush()

    # 视频页：duration 可为 0，靠 wait；若教案给了很长 +N 保留
    for p in pages:
        img = p.get("image", "")
        if img.lower().endswith(".mp4"):
            # 搭建视频：若 duration 很大（活动时间）保留；否则 0 表示等播完
            if p["duration"] < 60000:
                p["duration"] = 0

    # 追加互动题：只拆「今天我们搭建了什么作品？」这一句，后续结束语单独成页
    new_pages: list[dict] = []
    for p in pages:
        text = p.get("text", "")
        if "今天我们搭建了什么作品" in text or (
            "搭建了什么作品" in text and p.get("image", "").endswith("作品图.png")
        ):
            # 拆成：互动题 + 可能的结束语
            parts = re.split(r"(今天我们搭建了什么作品？)", text, maxsplit=1)
            before = ""
            question_line = "今天我们搭建了什么作品？"
            after = text
            if len(parts) >= 3:
                before = parts[0].strip()
                after = parts[2].strip()
            if before:
                bp = dict(p)
                bp["text"] = clean_speech(before) if before else before
                if bp["text"]:
                    new_pages.append(bp)
            new_pages.append(
                {
                    "type": "互动题页",
                    "text": question_line,
                    "action": "",
                    "wait": True,
                    "duration": 10000,
                    "image": p.get("image")
                    or resolve_media("作品图.png", res_dir)
                    or "resource/作品图.png",
                    "question": question_line,
                    "options": [work_name, "小房子", "大风车", "小汽车"],
                    "correct": 0,
                    "successText": "答对啦，你听课真认真！",
                    "failText": f"不对哦，再想一想，我们今天搭的是{work_name}。",
                }
            )
            if after:
                rest = clean_speech(after)
                if rest:
                    new_pages.append(
                        {
                            "type": "讲解页",
                            "text": rest,
                            "action": "shake_head",
                            "wait": True,
                            "duration": 8000,
                            "image": p.get("image")
                            or resolve_media("作品图.png", res_dir)
                            or "resource/作品图.png",
                        }
                    )
        else:
            new_pages.append(p)

    # 导入页补动作
    for p in new_pages:
        img = p.get("image", "")
        if "导入" in img and not p.get("action"):
            p["action"] = "head_up;sleep|700;head_center"

    return new_pages


def work_name_from_title(title: str) -> str:
    # 第13课 电话 -> 电话
    m = re.search(r"课\s*(.+)$", title)
    return m.group(1).strip() if m else title


def build_course_json(lesson_dir: Path, book_name: str, raw_text: str) -> dict:
    title = lesson_title_from_folder(lesson_dir.name)
    work = work_name_from_title(title)
    res_dir = find_resource_dir(lesson_dir)
    pages = parse_doc_to_pages(raw_text, res_dir, work)

    cover = None
    for name in ("作品图.png", "导入.png", "零件.png"):
        rel = resolve_media(name, res_dir)
        if rel and (lesson_dir / rel).exists():
            cover = rel
            break
    if cover is None:
        cover = "resource/作品图.png"

    return {
        "title": title,
        "category": category_from_folder(lesson_dir.name, book_name),
        "description": f"探奇机器人互动课件：{title}",
        "coverPath": cover,
        "colorVariant": "featured",
        "pages": pages,
    }


def iter_lessons(root: Path):
    for book in sorted(root.iterdir()):
        if not book.is_dir():
            continue
        for lesson in sorted(book.iterdir()):
            if not lesson.is_dir():
                continue
            docs = list(lesson.glob("*.doc")) + list(lesson.glob("*.docx"))
            if not docs:
                continue
            yield book.name, lesson, docs[0]


def main():
    if not ROOT.exists():
        print(f"ROOT not found: {ROOT}", file=sys.stderr)
        sys.exit(1)

    # win32com
    try:
        import win32com.client  # noqa: F401
    except ImportError:
        os.system(f'"{sys.executable}" -m pip install pywin32 -q')
        import win32com.client  # noqa: F401

    report = []
    ok = 0
    fail = 0

    # 复用同一个 Word 实例更快
    import win32com.client

    word = win32com.client.Dispatch("Word.Application")
    word.Visible = False
    word.DisplayAlerts = 0

    try:
        for book_name, lesson_dir, doc_path in iter_lessons(ROOT):
            try:
                doc = word.Documents.Open(str(doc_path), False, True)
                try:
                    raw = doc.Content.Text or ""
                finally:
                    doc.Close(False)
                course = build_course_json(lesson_dir, book_name, raw)
                out = lesson_dir / "course.json"
                out.write_text(
                    json.dumps(course, ensure_ascii=False, indent=2) + "\n",
                    encoding="utf-8",
                )
                ok += 1
                report.append(f"OK  {lesson_dir}  pages={len(course['pages'])}")
                print(report[-1])
            except Exception as e:
                fail += 1
                report.append(f"FAIL {lesson_dir}: {e}")
                print(report[-1], file=sys.stderr)
    finally:
        word.Quit()

    summary = f"\nDone. ok={ok} fail={fail}\n"
    print(summary)
    OUT_REPORT.parent.mkdir(parents=True, exist_ok=True)
    OUT_REPORT.write_text("\n".join(report) + summary, encoding="utf-8")


if __name__ == "__main__":
    main()
