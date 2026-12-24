#!/usr/bin/env python3
"""Puts finished chapters of the audio Bible where the apps download them: the releases of the public repository.

    tools/publish_audio.py heart nt recordings/heart-nt

Run it again whenever more chapters are done. Only new or changed ones are uploaded, and the list the apps read
(index.json) goes last, so it never names a chapter that isn't there yet. Needs the gh command, signed in.
"""

import argparse
import json
import subprocess
import tempfile
import time
from pathlib import Path

REPO = "dannylombardo/kjv-bible"
UPLOADS = f"https://uploads.github.com/repos/{REPO}/releases"
PARTS = {"ot": "Old Testament", "nt": "New Testament"}


def gh(*args):
    for wait in (2, 8, 30, 0):
        r = subprocess.run(["gh", "api", *args], capture_output=True, text=True)
        if r.returncode == 0 or "HTTP 404" in r.stderr:
            break
        time.sleep(wait)
    return r


def release(tag, title, notes):
    r = gh(f"repos/{REPO}/releases/tags/{tag}")
    if r.returncode:
        r = gh("-X", "POST", f"repos/{REPO}/releases", "-f", f"tag_name={tag}", "-f", f"name={title}", "-f", f"body={notes}", "-f", "make_latest=false")
    if r.returncode:
        raise SystemExit(r.stderr)
    return json.loads(r.stdout)["id"]


def assets(rid):
    found, page = {}, 1
    while True:
        r = gh(f"repos/{REPO}/releases/{rid}/assets?per_page=100&page={page}")
        if r.returncode:
            raise SystemExit(r.stderr)
        some = json.loads(r.stdout)
        found |= {a["name"]: a for a in some}
        if len(some) < 100:
            return found
        page += 1


def upload(rid, file, there, kind):
    if file.name in there:
        gh("-X", "DELETE", f"repos/{REPO}/releases/assets/{there[file.name]['id']}")
    r = gh("-X", "POST", f"{UPLOADS}/{rid}/assets?name={file.name}", "-H", f"Content-Type: {kind}", "--input", str(file))
    if r.returncode:
        raise SystemExit(f"{file.name}: {r.stderr}")


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("voice", choices=["heart", "michael", "george"])
    p.add_argument("part", choices=PARTS)
    p.add_argument("folder", type=Path)
    a = p.parse_args()

    about = f"Chapters read by {a.voice.title()}, a voice of the free Kokoro speech model (Apache 2.0). The KJV Bible apps download these."
    rid = release(f"audio-{a.voice}-{a.part}", f"Audio Bible: {PARTS[a.part]}, {a.voice.title()}", about)
    there = assets(rid)
    chapters, sent = {}, 0
    for f in sorted(a.folder.glob("??-???.json")):
        info, mp3 = json.loads(f.read_text()), f.with_suffix(".mp3")
        if not mp3.exists() or mp3.stat().st_size != info["bytes"]:
            continue
        old = there.get(mp3.name)
        if not old or old["size"] != info["bytes"] or old["state"] != "uploaded":
            upload(rid, mp3, there, "audio/mpeg")
            sent += 1
        chapters[f"{int(f.stem[:2])}-{int(f.stem[3:])}"] = info
    # Chapters published from another folder stay in the list.
    if "index.json" in there:
        url = f"https://github.com/{REPO}/releases/download/audio-{a.voice}-{a.part}/index.json"
        r = subprocess.run(["curl", "-fsSL", url], capture_output=True, text=True, check=True)
        chapters = json.loads(r.stdout)["chapters"] | chapters
    with tempfile.TemporaryDirectory() as tmp:
        index = Path(tmp) / "index.json"
        index.write_text(json.dumps({"voice": a.voice, "chapters": chapters}, separators=(",", ":")))
        upload(rid, index, there, "application/json")
    print(f"{sent} chapters uploaded; {len(chapters)} are listed")


if __name__ == "__main__":
    main()
