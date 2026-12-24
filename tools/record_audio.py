#!/usr/bin/env python3
"""Records the KJV as an audio Bible with ElevenLabs: one MP3 per chapter, plus the time each verse starts.

    export ELEVENLABS_API_KEY=...
    tools/record_audio.py --books 40-66 --out audio --dry-run          # what it would cost
    tools/record_audio.py --books 40-66 --out audio --max-dollars 80   # record it

Chapters already in the output folder are skipped, so an interrupted run continues where it stopped and nothing is
paid for twice. The apps read index.json and the MP3s from a public web folder (see AUDIO_URL in each app); the key is
only ever used here and must not go into an app.
"""

import argparse
import base64
import gzip
import json
import os
import re
import sqlite3
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
API = "https://api.elevenlabs.io/v1/text-to-speech"
DOLLARS_PER_1000 = {"eleven_v4": 0.08, "eleven_v4_turbo": 0.04, "eleven_multilingual_v2": 0.08, "eleven_flash_v2_5": 0.04}
VOICE = "Gj4bPyvBnru0tcI8cFh8"  # Asher
WORDS = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split()
TENS = "zero ten twenty thirty forty fifty sixty seventy eighty ninety".split()
ORDINALS = {"1": "First", "2": "Second", "3": "Third"}


def number(n):
    if n >= 100:
        rest = n % 100
        return f"{WORDS[n // 100]} hundred" + (f" and {number(rest)}" if rest else "")
    if n < 20:
        return WORDS[n]
    return TENS[n // 10] + (f"-{WORDS[n % 10]}" if n % 10 else "")


def announcement(book, chapter, chapters):
    """What the reader says first: "Psalm twenty-three.", "First Corinthians, chapter thirteen.", "Jude."."""
    book = re.sub(r"^([123]) ", lambda m: ORDINALS[m[1]] + " ", book)
    if book == "Psalms":
        return f"Psalm {number(chapter)}."
    if chapters == 1:
        return f"{book}."
    return f"{book}, chapter {number(chapter)}."


def script(book, chapter, chapters, verses):
    """The text to read, and where each verse starts in it."""
    text, starts = announcement(book, chapter, chapters) + "\n\n", []
    for i, verse in enumerate(verses):
        if i:
            text += "\n"
        starts.append(len(text))
        text += re.sub(r"[\[\]¶]", "", verse).strip()
    return text, starts


def verse_times(text, starts, alignment):
    """Looks up when each verse's first letter is spoken."""
    chars, times = alignment["characters"], alignment["character_start_times_seconds"]
    if "".join(chars) != text:
        raise ValueError("the timings are for a different text")
    out = [round(times[s], 2) for s in starts]
    if any(b <= a for a, b in zip(out, out[1:])):
        raise ValueError("the verse times are not in order")
    return out


def speak(key, voice, model, text):
    body = {"text": text, "model_id": model, "language_code": "en", "seed": 1611}
    req = urllib.request.Request(f"{API}/{voice}/with-timestamps?output_format=mp3_44100_128", json.dumps(body).encode(),
                                 {"xi-api-key": key, "Content-Type": "application/json"})
    for wait in (5, 20, 60, None):
        try:
            with urllib.request.urlopen(req, timeout=900) as r:
                return json.load(r)
        except urllib.error.HTTPError as e:
            detail = e.read().decode(errors="replace")[:500]
            # Only "slow down" is safe to repeat: after any other failure the chapter may already have been charged.
            if e.code != 429 or wait is None or "quota" in detail:
                sys.exit(f"ElevenLabs answered {e.code}: {detail}")
            time.sleep(wait)


def duration(path):
    out = subprocess.run(["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", str(path)], capture_output=True, text=True, check=True)
    return float(out.stdout)


def compress(source, target, kbps):
    """Evens out the loudness and makes a small mono file. The original stays in originals/, since it cost money."""
    part = target.with_suffix(".part.mp3")
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", str(source), "-af", "loudnorm=I=-18:TP=-1.5:LRA=11", "-ac", "1", "-ar", "44100",
                    "-codec:a", "libmp3lame", "-b:a", f"{kbps}k", "-map_metadata", "-1", str(part)], check=True)
    part.replace(target)


def save_json(path, data):
    part = path.with_suffix(".part")
    part.write_text(json.dumps(data, separators=(",", ":"), ensure_ascii=False))
    part.replace(path)


def wanted(spec):
    ids = set()
    for part in spec.split(","):
        a, _, b = part.partition("-")
        ids.update(range(int(a), int(b or a) + 1))
    return ids


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--books", default="40-66", help="book numbers, such as 43 or 1-39,43 (default: the New Testament)")
    p.add_argument("--chapters", default="", help="only these chapters of each book")
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--voice", default=VOICE)
    p.add_argument("--voice-name", default="Asher")
    p.add_argument("--model", default="eleven_v4", choices=DOLLARS_PER_1000)
    p.add_argument("--kbps", type=int, default=64)
    p.add_argument("--max-dollars", type=float, default=1.0, help="stop before spending more than this in one run (default: 1)")
    p.add_argument("--dry-run", action="store_true")
    a = p.parse_args()

    with tempfile.TemporaryDirectory() as tmp:
        db = Path(tmp) / "bible.db"
        db.write_bytes(gzip.decompress((ROOT / "app/src/main/assets/bible.dat").read_bytes()))
        con = sqlite3.connect(db)
        books = {i: (n, c) for i, n, c in con.execute("SELECT id, name, chapters FROM books")}
        only = wanted(a.chapters) if a.chapters else None
        jobs = []
        for b in sorted(wanted(a.books)):
            name, count = books[b]
            for c in range(1, count + 1):
                if only is None or c in only:
                    verses = [t for (t,) in con.execute("SELECT text FROM verses WHERE book=? AND chapter=? ORDER BY verse", (b, c))]
                    jobs.append((b, c, *script(name, c, count, verses)))
        con.close()

    originals = a.out / "originals"
    originals.mkdir(parents=True, exist_ok=True)
    index_file = a.out / "index.json"
    index = json.loads(index_file.read_text()) if index_file.exists() else {"voice": a.voice_name, "chapters": {}}
    if index["voice"] != a.voice_name:
        sys.exit(f"{a.out} holds {index['voice']}'s recording; use another folder for {a.voice_name}")

    def cost(text):
        return len(text) * DOLLARS_PER_1000[a.model] / 1000

    todo = [j for j in jobs if not (originals / f"{j[0]:02}-{j[1]:03}.json").exists()]
    print(f"{len(jobs)} chapters, {len(todo)} still to record: {sum(len(j[2]) for j in todo):,} characters, about ${sum(cost(j[2]) for j in todo):.2f}")
    if a.dry_run:
        return
    key = os.environ.get("ELEVENLABS_API_KEY")
    if todo and not key:
        sys.exit("Set ELEVENLABS_API_KEY first")

    spent = 0.0
    for b, c, text, starts in jobs:
        name = f"{b:02}-{c:03}"
        original, timing = originals / f"{name}.mp3", originals / f"{name}.json"
        if not timing.exists():
            if spent + cost(text) > a.max_dollars:
                print(f"Stopped before {name}: it would pass the ${a.max_dollars:.2f} limit. Run again to continue.")
                break
            answer = speak(key, a.voice, a.model, text)
            spent += cost(text)
            original.write_bytes(base64.b64decode(answer["audio_base64"]))
            save_json(timing, {"text": text, "alignment": answer["alignment"]})
        kept = json.loads(timing.read_text())
        if kept["text"] != text:
            print(f"! {name}: the Bible text changed since it was recorded; delete originals/{name}.* to record it again")
            continue
        target = a.out / f"{name}.mp3"
        try:
            times = verse_times(text, starts, kept["alignment"])
        except (ValueError, TypeError) as e:
            print(f"! {name}: {e}; left out of the index")
            continue
        if not target.exists():
            compress(original, target, a.kbps)
        length = duration(target)
        # Reading aloud runs at 10 to 20 characters a second; far outside that, words were skipped or repeated.
        rate = len(text) / length
        if not 9 <= rate <= 22 or times[-1] >= length:
            print(f"! {name}: {rate:.1f} characters a second looks wrong; listen to it")
        index["chapters"][f"{b}-{c}"] = {"bytes": target.stat().st_size, "seconds": round(length, 2), "verses": times}
        save_json(index_file, index)
        print(f"{name}  {length / 60:5.1f} min  ${spent:.2f} so far", flush=True)


if __name__ == "__main__":
    main()
