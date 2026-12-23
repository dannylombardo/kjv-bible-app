#!/usr/bin/env python3
"""Copies the "Defending the KJV" text and the verse-of-the-day list out of the Android sources.

Run from the repository root after changing DefenseContent.kt:
    python3 linux/tools/extract_defense.py
"""
import json
import re
from pathlib import Path

SRC = Path("app/src/main/java/app/kjvbible/data")
OUT = Path("linux/data")


def vid(b, c, n):
    return b * 1_000_000 + c * 1000 + n


def literal(text, start):
    """Evaluates the Kotlin expression that starts at `start` (string concatenation or listOf(...))."""
    depth, i, quoted = 0, start, False
    while i < len(text):
        ch = text[i]
        if quoted:
            if ch == "\\":
                i += 1
            elif ch == '"':
                quoted = False
        elif ch == '"':
            quoted = True
        elif ch in "([{":
            depth += 1
        elif ch in ")]}":
            depth -= 1
            if depth <= 0:
                i += 1 if depth == 0 else 0
                break
        elif ch == "\n" and depth == 0 and not text[start:i].rstrip().endswith(("+", "=")) and text[start:i].strip():
            break
        i += 1
    return eval("(" + text[start:i].strip() + ")", {
        "listOf": lambda *a: list(a),
        "v": vid,
        "Argument": lambda title, text, refs=(): {"title": title, "text": text, "refs": list(refs)},
        "HistoryEvent": lambda year, title, text: {"year": year, "title": title, "text": text},
        "DefenseVerse": lambda id, title, note, end=0: {"id": id, "title": title, "note": note, "end": end},
        "DefenseTopic": lambda key, title, subtitle, intro, verses: {
            "key": key, "title": title, "subtitle": subtitle, "intro": intro, "verses": verses},
    })


def main():
    src = (SRC / "DefenseContent.kt").read_text(encoding="utf-8")
    out = {}
    for key, name in (("intro", "const val INTRO"), ("arguments", "val arguments"), ("history", "val history"),
                      ("two_texts", "const val TWO_TEXTS"), ("topics", "val topics")):
        m = re.search(re.escape(name) + r"\s*=", src)
        out[key] = literal(src, m.end())
    (OUT / "defense.json").write_text(json.dumps(out, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")

    repo = (SRC / "BibleRepository.kt").read_text(encoding="utf-8")
    block = repo[repo.index("DAILY_VERSES = intArrayOf("):]
    block = block[: block.index("\n        )")]
    daily = [vid(*map(int, m)) for m in re.findall(r"verseId\((\d+), (\d+), (\d+)\)", block)]
    (OUT / "daily.json").write_text(json.dumps(daily) + "\n", encoding="utf-8")
    print(len(out["topics"]), "topics,", sum(len(t["verses"]) for t in out["topics"]), "passages,", len(daily), "daily verses")


if __name__ == "__main__":
    main()
