#!/usr/bin/env python3
"""Shrinks the recordings and lays them out the way the apps carry them inside.

    tools/pack_audio.py recordings packed              # Opus in WebM: Android, Windows and Linux
    tools/pack_audio.py recordings packed-apple --apple  # Opus in Core Audio files: Mac, iPhone and iPad

The first folder holds what tools/record_audio.py made: heart-ot, heart-nt, michael-ot and so on. The second gets
audio/<voice>/43-003.webm and audio/<voice>/index.json. Building an app with KJV_AUDIO set to that second folder puts
the recordings in it. All three voices take about 1.7 GB: 18 kbit/s, which Opus makes sound close to the original.
Chapters that are already packed are skipped. Needs ffmpeg with libopus (6 or 7 for --apple; later ones can't write it).
"""

import argparse
import json
import os
import subprocess
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

VOICES = ("heart", "michael", "george")
CHAPTERS = 1189


def pack(ffmpeg, source, target, apple):
    if target.exists() and target.stat().st_mtime >= source.stat().st_mtime:
        return
    part = target.with_name(f"{target.stem}.part{target.suffix}")
    # Long frames save room. Core Audio files have only been tried with the usual 20 milliseconds.
    how = ["-b:a", "17k", "-frame_duration", "20"] if apple else ["-b:a", "18k", "-frame_duration", "60", "-application", "voip"]
    subprocess.run([ffmpeg, "-v", "error", "-y", "-i", source, "-map_metadata", "-1", "-ac", "1", "-c:a", "libopus", *how, part], check=True)
    part.replace(target)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("recordings", type=Path)
    p.add_argument("out", type=Path)
    p.add_argument("--apple", action="store_true")
    p.add_argument("--ffmpeg", default="ffmpeg")
    p.add_argument("--jobs", type=int, default=max(1, (os.cpu_count() or 2) - 1))
    a = p.parse_args()

    total = 0
    for voice in VOICES:
        folder = a.out / "audio" / voice
        folder.mkdir(parents=True, exist_ok=True)
        done = sorted((f for part in ("ot", "nt") for f in (a.recordings / f"{voice}-{part}").glob("??-???.json")), key=lambda f: f.name)
        targets = [folder / f"{f.stem}.{'caf' if a.apple else 'webm'}" for f in done]
        with ThreadPoolExecutor(a.jobs) as pool:
            list(pool.map(lambda f, t: pack(a.ffmpeg, f.with_suffix(".mp3"), t, a.apple), done, targets))
        chapters = {}
        for f in done:
            c = json.loads(f.read_text())
            chapters[f"{int(f.stem[:2])}-{int(f.stem[3:])}"] = {"seconds": c["seconds"], "verses": c["verses"]}
        (folder / "index.json").write_text(json.dumps({"chapters": chapters}, separators=(",", ":")))
        size = sum(t.stat().st_size for t in targets)
        total += size
        print(f"{voice}: {len(done)} of {CHAPTERS} chapters, {size / 1e6:.0f} MB", flush=True)
    print(f"{total / 1e9:.2f} GB in all")


if __name__ == "__main__":
    main()
