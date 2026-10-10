#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
从课件根目录下每课的 .md（markitdown 从 Word 转换）+ resource/ 生成小i用 course.json。

优先读取同目录 .md；若无 md 再回退 .docx / .doc（Word COM）。
不覆盖 Bumi 的 courserobot.json / coursevoice.json。

用法:
  python tools/generate_course_json.py --root F:\\tqcourse --lessons 1-9
  python tools/generate_course_json.py --lesson "F:\\tqcourse\\1册\\第1册第09课望远镜"

教案约定（探奇机器人课）：
  - 正文中 @文件名 绑定本页媒体
  - +N 表示停留/活动秒数 → duration = N * 1000
  - @音频.mp3*次数 为背景/音效（*N 供播放器侧循环参考，JSON 只写 audio 路径）
  - {点名} 为课堂点名互动 → 文案改为「请一位小朋友」，并配机器人动作
  - 课后复习问句 → 互动题页（课件互动）
"""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
from pathlib import Path

DEFAULT_ROOT = Path(r"F:\tqcourse")
OUT_REPORT = Path(r"E:\project\TQ-course-player\tools\generate_report.txt")

# markitdown 会把 * 转义成 \*
MEDIA_RE = re.compile(r"@([^\s@\\]+)")
DURATION_RE = re.compile(r"\+(\d+)")
STAR_AUDIO_RE = re.compile(r"@([^@\s]+\.(?:mp3|wav))\\?\*(\d+)", re.I)
ROLLCALL_RE = re.compile(r"\{点名\}")

# 课后复习题（课件互动）
QUIZ_WORK_RE = re.compile(
    r"(今天我们)?(搭建了|搭了)(什么作品|哪两位动物朋友|哪.个.+)？"
)
GENERIC_QUIZ_END_RE = re.compile(r".+[？?]\s*$")


def normalize_raw(raw: str) -> str:
    text = raw.replace("\r\n", "\n").replace("\r", "\n")
    text = text.replace("\\*", "*")
    text = re.sub(r"[\x00-\x08\x0b\x0c\x0e-\x1f]", " ", text)
    return text


def extract_doc_text(doc_path: Path) -> str:
    """用 Word COM 抽取 .doc/.docx 纯文本（仅作回退）。"""
    import win32com.client  # type: ignore

    word = win32com.client.Dispatch("Word.Application")
    word.Visible = False
    word.DisplayAlerts = 0
    try:
        doc = word.Documents.Open(str(doc_path), False, True)
        try:
            return doc.Content.Text or ""
        finally:
            doc.Close(False)
    finally:
        word.Quit()


def load_lesson_text(lesson_dir: Path) -> tuple[str, str]:
    """返回 (文本, 来源说明)。优先 .md。"""
    mds = sorted(lesson_dir.glob("*.md"))
    # 排除日志类
    mds = [p for p in mds if not p.name.startswith("_")]
    if mds:
        return mds[0].read_text(encoding="utf-8"), f"md:{mds[0].name}"

    for pattern in ("*.docx", "*.doc"):
        docs = sorted(lesson_dir.glob(pattern))
        docs = [p for p in docs if p.suffix.lower() in (".doc", ".docx")]
        if docs:
            return extract_doc_text(docs[0]), f"word:{docs[0].name}"
    raise FileNotFoundError(f"无 md/doc: {lesson_dir}")


def find_resource_dir(lesson_dir: Path) -> Path:
    res = lesson_dir / "resource"
    return res if res.is_dir() else lesson_dir


def resolve_media(name: str, res_dir: Path) -> str:
    """返回相对课时目录的路径，如 resource/导入.png。"""
    base = Path(name.strip()).name
    return f"resource/{base}"


def lesson_title_from_folder(folder_name: str) -> str:
    m = re.search(r"第(\d+)册第0*(\d+)课(.+)", folder_name)
    if m:
        return f"第{int(m.group(2))}课 {m.group(3)}"
    return folder_name


def category_from_folder(folder_name: str, book_name: str) -> str:
    m = re.search(r"第(\d+)册", folder_name) or re.search(r"(\d+)册", book_name)
    if m:
        return f"第{m.group(1)}册"
    return book_name


def work_name_from_title(title: str) -> str:
    m = re.search(r"课\s*(.+)$", title)
    return m.group(1).strip() if m else title


def clean_speech(text: str) -> str:
    t = text
    t = STAR_AUDIO_RE.sub("", t)
    t = MEDIA_RE.sub("", t)
    t = DURATION_RE.sub("", t)
    t = ROLLCALL_RE.sub("请一位小朋友", t)
    t = re.sub(r"\s+", " ", t).strip()
    t = t.replace(" ,", "，").strip(" ，。;；")
    if t and t[-1] not in "。！？…":
        # 问句保留问号
        if not t.endswith("？") and not t.endswith("?"):
            t += "。"
    return t


def default_robot_action(image: str, has_rollcall: bool) -> str:
    if has_rollcall:
        return "raise_hand;sleep|1500;shake_head"
    if not image:
        return ""
    if "导入" in image:
        return "head_up;sleep|700;head_center"
    if "分享" in image or "点赞" in image:
        return "shake_head"
    return ""


def build_quiz_page(
    question: str,
    work_name: str,
    image: str,
    duration_ms: int,
) -> dict:
    q = question.strip()
    if not q.endswith("？") and not q.endswith("?"):
        q = q.rstrip("。.") + "？"

    options: list[str]
    correct = 0
    success = "答对啦，你听课真认真！"
    fail = f"不对哦，再想一想，我们今天搭的是{work_name}。"

    if re.search(r"搭建了什么作品|搭了什么作品", q):
        options = [work_name, "小房子", "大风车", "小汽车"]
    elif re.search(r"哪两位动物朋友|哪两个", q):
        options = [work_name, "大象和狮子", "小猫和小狗", "小鸟和青蛙"]
        fail = f"不对哦，再想一想，今天的朋友是{work_name}。"
    elif re.search(r"什么地方长长的|哪里长长的", q):
        options = ["脖子", "尾巴", "耳朵", "嘴巴"]
        fail = "不对哦，再看一看长颈鹿哪里长长的。"
    elif re.search(r"背上有什么", q):
        options = ["壳", "翅膀", "轮子", "帽子"]
        fail = "不对哦，小蜗牛背上有一个壳。"
    elif re.search(r"左右两边一样吗|两边的样子一样吗", q):
        options = ["一样", "不一样", "只有一边", "看不出来"]
        # 小怪物课：对称故事，答案一般是一样
        fail = "再仔细看看左右两边哦。"
    elif re.search(r"能不能站稳|站稳了吗", q):
        options = ["能站稳", "容易倒", "要看怎么搭", "不知道"]
        correct = 2
        fail = "再想想，怎样搭才能站得更稳。"
        success = "很会动脑筋！"
    elif re.search(r"重要部分|连接方法|怎样活动", q):
        # 开放题：用作品名作正确项，引导选与本课相关的描述
        options = [
            f"{work_name}的重要部分",
            "和小房子一样",
            "和大风车一样",
            "没有重要部分",
        ]
        fail = f"再观察一下{work_name}的结构吧。"
    else:
        options = [work_name, "小房子", "大风车", "小汽车"]

    return {
        "type": "互动题页",
        "text": q,
        "action": "head_up;sleep|500;head_center",
        "wait": True,
        "duration": max(duration_ms, 10000),
        "image": image or f"resource/作品图.png",
        "question": q,
        "options": options,
        "correct": correct,
        "successText": success,
        "failText": fail,
    }


def is_review_quiz_line(speech: str, passed_cleanup: bool) -> bool:
    """课后复习区的问句 → 互动题。"""
    if not speech:
        return False
    s = speech.strip()
    if not (s.endswith("？") or s.endswith("?")):
        return False
    if QUIZ_WORK_RE.search(s):
        return True
    if not passed_cleanup:
        return False
    # 整理零件之后、结束语之前的短问句
    if len(s) <= 40 and GENERIC_QUIZ_END_RE.match(s):
        # 排除过程性提问（导入/搭建中）
        skip_kw = ("准备好了吗", "你想改哪里", "愿意用一句话", "你认识它吗", "叫什么吗")
        if any(k in s for k in skip_kw):
            return False
        return True
    return False


def is_closing_narration(speech: str) -> bool:
    return bool(
        re.search(
            r"今天我们完成了|今天，我们认识了|回家后|课程结束了|小朋友们，再见",
            speech or "",
        )
    )


def parse_doc_to_pages(raw: str, res_dir: Path, work_name: str) -> list[dict]:
    """
    将教案按「主视觉变化 / 点名 / 复习题」切页。
    同一 @png/@mp4 连续段落可合并；点名与互动题单独成页。
    """
    text = normalize_raw(raw)
    lines = [ln.strip() for ln in text.split("\n") if ln.strip()]
    if len(lines) <= 1:
        parts = re.split(r"(?=@|\{点名\})", text)
        lines = [p.strip() for p in parts if p.strip()]

    pages: list[dict] = []
    cur: dict | None = None
    passed_cleanup = False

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

        # 复习互动题
        if cur.get("force_quiz") or is_review_quiz_line(speech, passed_cleanup):
            pages.append(
                build_quiz_page(
                    speech,
                    work_name,
                    cur.get("image") or resolve_media("作品图.png", res_dir),
                    int(cur.get("duration_sec", 10)) * 1000,
                )
            )
            cur = None
            return

        image = cur.get("image", "") or (
            pages[-1].get("image", "") if pages else ""
        )
        page = {
            "type": "讲解页",
            "text": speech,
            "action": cur.get("action")
            or default_robot_action(image, cur.get("has_rollcall", False)),
            "wait": True,
            "duration": int(cur.get("duration_sec", 8)) * 1000,
            "image": image,
        }
        if cur.get("audio"):
            page["audio"] = cur["audio"]
        pages.append(page)
        cur = None

    for line in lines:
        if "整理零件" in line or "收零件" in line:
            passed_cleanup = True

        has_rollcall = bool(ROLLCALL_RE.search(line))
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

        # 点名：单独成页（机器人互动）
        if has_rollcall:
            flush()
            cur = {
                "raw_text": line,
                "image": image or (pages[-1].get("image") if pages else "") or resolve_media(
                    "分享.png", res_dir
                ),
                "audio": audio or "",
                "duration_sec": duration_sec or 30,
                "action": "raise_hand;sleep|1500;shake_head",
                "has_rollcall": True,
            }
            # 若后续紧跟掌声，在下一轮挂上；先 flush 点名页
            flush()
            continue

        # 纯音频行：挂到上一页
        if audio and not image and not clean_speech(line):
            if pages:
                pages[-1]["audio"] = audio
            elif cur is not None:
                cur["audio"] = audio
            continue

        # 预判是否复习题（需结合当前 image 行文本）
        tentative_speech = clean_speech(line)
        force_quiz = is_review_quiz_line(tentative_speech, passed_cleanup) and not is_closing_narration(
            tentative_speech
        )

        if force_quiz:
            flush()
            cur = {
                "raw_text": line,
                "image": image or resolve_media("作品图.png", res_dir),
                "audio": audio or "",
                "duration_sec": duration_sec or 10,
                "action": "",
                "force_quiz": True,
            }
            flush()
            continue

        # 新主视觉则开新页
        if image and cur and cur.get("image") and image != cur.get("image"):
            flush()

        if cur is None:
            cur = {
                "raw_text": "",
                "image": image or "",
                "audio": audio or "",
                "duration_sec": duration_sec or 8,
                "action": default_robot_action(image or "", False),
                "has_rollcall": False,
            }
        else:
            if image and not cur.get("image"):
                cur["image"] = image
            if audio:
                cur["audio"] = audio
            if duration_sec is not None:
                cur["duration_sec"] = max(cur.get("duration_sec", 8), duration_sec)
            if not cur.get("action"):
                cur["action"] = default_robot_action(cur.get("image", ""), False)

        cur["raw_text"] = (cur["raw_text"] + " " + line).strip()

    flush()

    # 视频页：短 duration → 0 表示等播完
    for p in pages:
        img = p.get("image", "")
        if img.lower().endswith(".mp4") and p.get("type") == "讲解页":
            if p["duration"] < 60000:
                p["duration"] = 0

    # 结束鼓励页补动作
    for p in pages:
        if p.get("type") != "讲解页":
            continue
        if is_closing_narration(p.get("text", "")) and not p.get("action"):
            p["action"] = "shake_head"
        img = p.get("image", "")
        if "导入" in img and not p.get("action"):
            p["action"] = "head_up;sleep|700;head_center"

    # 若整课没有任何互动题，在结束前提补一道作品题
    if not any(p.get("type") == "互动题页" for p in pages):
        insert_at = len(pages)
        for i, p in enumerate(pages):
            if is_closing_narration(p.get("text", "")):
                insert_at = i
                break
        pages.insert(
            insert_at,
            build_quiz_page(
                "今天我们搭建了什么作品？",
                work_name,
                resolve_media("作品图.png", res_dir),
                10000,
            ),
        )

    return pages


def build_course_json(lesson_dir: Path, book_name: str, raw_text: str) -> dict:
    title = lesson_title_from_folder(lesson_dir.name)
    work = work_name_from_title(title)
    res_dir = find_resource_dir(lesson_dir)
    pages = parse_doc_to_pages(raw_text, res_dir, work)

    cover = None
    for name in ("作品图.png", "导入.png", "零件.png"):
        rel = resolve_media(name, res_dir)
        if (lesson_dir / rel).exists():
            cover = rel
            break
    if cover is None:
        cover = "resource/作品图.png"

    return {
        "version": 1,
        "robot": "xiaoi",
        "title": title,
        "category": category_from_folder(lesson_dir.name, book_name),
        "description": f"探奇小i互动课件：{title}",
        "coverPath": cover,
        "colorVariant": "featured",
        "workName": work,
        "pages": pages,
    }


def parse_lesson_filter(spec: str) -> set[int] | None:
    """解析 '1-9' / '1,2,5' / '01-09' → 课序号集合；空则不过滤。"""
    spec = (spec or "").strip()
    if not spec:
        return None
    out: set[int] = set()
    for part in spec.split(","):
        part = part.strip()
        if not part:
            continue
        if "-" in part:
            a, b = part.split("-", 1)
            lo, hi = int(a), int(b)
            if lo > hi:
                lo, hi = hi, lo
            out.update(range(lo, hi + 1))
        else:
            out.add(int(part))
    return out


def lesson_number(folder_name: str) -> int | None:
    m = re.search(r"第0*(\d+)课", folder_name)
    return int(m.group(1)) if m else None


def _lesson_source_dir(lesson: Path) -> Path | None:
    """定位含教案的目录（兼容多嵌一层的文件夹）。"""
    if list(lesson.glob("*.md")) or list(lesson.glob("*.docx")) or list(lesson.glob("*.doc")):
        return lesson
    # 例如 第3册第07课猫头鹰/第3册第07课猫头鹰/*.md
    for child in sorted(lesson.iterdir()):
        if not child.is_dir():
            continue
        if list(child.glob("*.md")) or list(child.glob("*.docx")) or list(child.glob("*.doc")):
            return child
    return None


def iter_lessons(root: Path):
    for book in sorted(root.iterdir()):
        if not book.is_dir() or book.name.startswith("."):
            continue
        for lesson in sorted(book.iterdir()):
            if not lesson.is_dir():
                continue
            src_dir = _lesson_source_dir(lesson)
            if src_dir is None:
                continue
            yield book.name, src_dir


def main() -> int:
    parser = argparse.ArgumentParser(description="生成小i课件 course.json（不覆盖 Bumi 文件）")
    parser.add_argument("--root", default=str(DEFAULT_ROOT), help="课件根目录，默认 F:\\tqcourse")
    parser.add_argument("--lesson", default="", help="单课目录（优先）")
    parser.add_argument(
        "--lessons",
        default="",
        help="课序号过滤，如 1-9 或 1,3,5（仅 --root 批量时有效）",
    )
    parser.add_argument(
        "--book",
        default="",
        help="仅处理指定册目录名，如 1册（可选）",
    )
    args = parser.parse_args()

    lesson_filter = parse_lesson_filter(args.lessons)
    report: list[str] = []
    ok = 0
    fail = 0
    quiz_total = 0
    rollcall_total = 0

    if args.lesson:
        lesson_dir = Path(args.lesson)
        if not lesson_dir.is_dir():
            print(f"lesson not found: {lesson_dir}", file=sys.stderr)
            return 1
        book_name = lesson_dir.parent.name
        jobs = [(book_name, lesson_dir)]
    else:
        root = Path(args.root)
        if not root.exists():
            print(f"ROOT not found: {root}", file=sys.stderr)
            return 1
        jobs = []
        for book_name, lesson_dir in iter_lessons(root):
            if args.book and book_name != args.book and not book_name.endswith(args.book):
                # 允许 "1册" 匹配
                if args.book not in book_name:
                    continue
            num = lesson_number(lesson_dir.name)
            if lesson_filter is not None and (num is None or num not in lesson_filter):
                continue
            jobs.append((book_name, lesson_dir))

    if not jobs:
        print("未找到课时", file=sys.stderr)
        return 1

    for book_name, lesson_dir in jobs:
        try:
            raw, source = load_lesson_text(lesson_dir)
            course = build_course_json(lesson_dir, book_name, raw)
            out = lesson_dir / "course.json"
            out.write_text(
                json.dumps(course, ensure_ascii=False, indent=2) + "\n",
                encoding="utf-8",
            )
            n_quiz = sum(1 for p in course["pages"] if p.get("type") == "互动题页")
            n_roll = sum(
                1
                for p in course["pages"]
                if "raise_hand" in (p.get("action") or "")
                or "请一位小朋友" in (p.get("text") or "")
            )
            quiz_total += n_quiz
            rollcall_total += n_roll
            ok += 1
            msg = (
                f"OK  {lesson_dir.name}  src={source}  "
                f"pages={len(course['pages'])} quiz={n_quiz} rollcall≈{n_roll}"
            )
            report.append(msg)
            print(msg)
        except Exception as e:
            fail += 1
            msg = f"FAIL {lesson_dir}: {e}"
            report.append(msg)
            print(msg, file=sys.stderr)

    summary = (
        f"\nDone. ok={ok} fail={fail} "
        f"quiz_pages={quiz_total} rollcall_pages≈{rollcall_total}\n"
    )
    print(summary)
    OUT_REPORT.parent.mkdir(parents=True, exist_ok=True)
    OUT_REPORT.write_text("\n".join(report) + summary, encoding="utf-8")
    return 1 if fail else 0


if __name__ == "__main__":
    raise SystemExit(main())
