#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""临时：用 Word COM 将 .doc 转为同目录 .md（markitdown 不支持旧 .doc）。"""
from __future__ import annotations

import re
import sys
from pathlib import Path

import win32com.client  # type: ignore


def main() -> int:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
        sys.stderr.reconfigure(encoding="utf-8", errors="replace")
    root = Path(sys.argv[1] if len(sys.argv) > 1 else r"F:\tqcourse\1册")
    pattern = sys.argv[2] if len(sys.argv) > 2 else r"第0[1-8]课"
    lessons = sorted(p for p in root.iterdir() if p.is_dir() and re.search(pattern, p.name))

    word = win32com.client.Dispatch("Word.Application")
    word.Visible = False
    word.DisplayAlerts = 0
    ok = fail = 0
    try:
        for lesson in lessons:
            docs = [
                d
                for d in list(lesson.glob("*.doc")) + list(lesson.glob("*.docx"))
                if d.suffix.lower() in (".doc", ".docx") and not d.name.startswith("~")
            ]
            if not docs:
                print(f"SKIP no doc: {lesson.name}")
                continue
            doc_path = docs[0]
            out_md = lesson / (doc_path.stem + ".md")
            try:
                doc = word.Documents.Open(str(doc_path), False, True)
                try:
                    text = doc.Content.Text or ""
                finally:
                    doc.Close(False)
                text = text.replace("\r\n", "\n").replace("\r", "\n")
                lines = [ln.strip() for ln in text.split("\n")]
                body = "\n".join(ln for ln in lines if ln).strip() + "\n"
                out_md.write_text(body, encoding="utf-8")
                print(f"OK  {lesson.name}  chars={len(body)}  -> {out_md.name}")
                ok += 1
            except Exception as e:
                print(f"FAIL {lesson.name}: {e}")
                fail += 1
    finally:
        word.Quit()
    print(f"Done ok={ok} fail={fail}")
    return 1 if fail else 0


if __name__ == "__main__":
    raise SystemExit(main())
