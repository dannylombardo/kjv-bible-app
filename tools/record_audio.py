#!/usr/bin/env python3
"""Records the KJV as an audio Bible: one MP3 per chapter, plus the second each verse starts.

The voice is Kokoro, a free speech model (Apache 2.0) that runs on this computer:

    pip install kokoro-onnx soundfile
    tools/record_audio.py --books 40-66 --out heart-nt     # New Testament
    tools/record_audio.py --books 1-39 --out heart-ot      # Old Testament

With an NVIDIA graphics card, add --gpu --jobs 4 (about 4.3 GB of its memory) and swap one package first:

    pip uninstall -y onnxruntime
    pip install "onnxruntime-gpu[cuda,cudnn]"

The model (350 MB) is downloaded on the first run. Finished chapters are kept, so a stopped run carries on where it
was. tools/pack_audio.py makes them small enough to go inside the apps.
"""

import argparse
import gzip
import json
import multiprocessing
import os
import re
import sqlite3
import subprocess
import sys
import tempfile
import time
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MODEL = "https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.0/"
MODEL_FILES = {"kokoro-v1.0.onnx": 325532387, "voices-v1.0.bin": 28214398}
RATE = 24000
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


def spoken(verse):
    """The verse as the reader should see it: no brackets or paragraph marks, and plain apostrophes."""
    return re.sub(r"\s+", " ", re.sub(r"[\[\]¶]", "", verse)).replace("’", "'").strip()


def fetch_model(folder):
    folder.mkdir(parents=True, exist_ok=True)
    for name, size in MODEL_FILES.items():
        f = folder / name
        if not f.exists() or f.stat().st_size != size:
            print(f"Downloading {name}…", flush=True)
            part = f.with_suffix(".part")
            urllib.request.urlretrieve(MODEL + name, part)
            if part.stat().st_size != size:
                raise SystemExit(f"{name} arrived with the wrong size; run again")
            part.replace(f)


def chapters(books):
    """(book, chapter, announcement, verses) for every chapter of the given books."""
    with tempfile.TemporaryDirectory() as tmp:
        db = Path(tmp) / "bible.db"
        db.write_bytes(gzip.decompress((ROOT / "app/src/main/assets/bible.dat").read_bytes()))
        con = sqlite3.connect(db)
        names = {i: (n, c) for i, n, c in con.execute("SELECT id, name, chapters FROM books")}
        out = []
        for b in books:
            name, count = names[b]
            for c in range(1, count + 1):
                verses = [spoken(t) for (t,) in con.execute("SELECT text FROM verses WHERE book=? AND chapter=? ORDER BY verse", (b, c))]
                out.append((b, c, announcement(name, c, count), verses))
        con.close()
    return out


_voice = None


def _start(model, voice, speed, gpu=False):
    """One model per process, each on one core: that gets more done than one model on every core."""
    global _voice
    import onnxruntime
    from kokoro_onnx import Kokoro

    options = onnxruntime.SessionOptions()
    options.intra_op_num_threads = 1
    providers = ["CPUExecutionProvider"]
    if gpu:
        onnxruntime.preload_dlls(directory="")  # from the pip packages, so no CUDA installation is needed
        # Every sentence has its own length. The default way of growing memory would hoard it.
        providers.insert(0, ("CUDAExecutionProvider", {"arena_extend_strategy": "kSameAsRequested", "cudnn_conv_algo_search": "HEURISTIC"}))
    session = onnxruntime.InferenceSession(str(model / "kokoro-v1.0.onnx"), options, providers=providers)
    if gpu and session.get_providers()[0] != "CUDAExecutionProvider":
        # Without this it would carry on at the speed of the processor, and nobody would know why.
        print("! the graphics card can't be used; see the messages above", flush=True)
        os._exit(3)
    if gpu:
        # Give memory back after every sentence; otherwise each process keeps growing until the card is full.
        shrink, run = onnxruntime.RunOptions(), session.run
        shrink.add_run_config_entry("memory.enable_memory_arena_shrinkage", "gpu:0")
        session.run = lambda names, inputs: run(names, inputs, shrink)
    kokoro = Kokoro.from_session(session, str(model / "voices-v1.0.bin"))
    lang = "en-gb" if voice[0] == "b" else "en-us"
    _voice = lambda text: kokoro.create(text, voice=voice, speed=speed, lang=lang)[0]  # noqa: E731


def record(job):
    import numpy as np
    import soundfile as sf

    (book, chapter, title, verses), out = job
    began = time.time()
    pause = lambda s: np.zeros(int(RATE * s), "float32")  # noqa: E731
    parts, starts, at = [], [], 0

    def add(a):
        nonlocal at
        parts.append(a)
        at += len(a)

    add(pause(0.3))
    add(_voice(title))
    add(pause(0.9))
    for v in verses:
        starts.append(round(at / RATE, 2))
        a = _voice(v)
        # Far from the usual pace, words were probably skipped or repeated.
        rate = len(v) / (len(a) / RATE)
        if len(v) > 40 and not 9 <= rate <= 22:
            print(f"! {book}:{chapter}:{len(starts)} is read at {rate:.0f} characters a second; listen to it", flush=True)
        add(a)
        add(pause(0.45))
    add(pause(0.8))
    sound = np.concatenate(parts)
    # The same loudness in every chapter, without clipping.
    speech = sound[np.abs(sound) > 0.01]
    sound = np.clip(sound * min(0.1 / float(np.sqrt(np.mean(speech**2))), 0.97 / float(np.abs(sound).max())), -1, 1)
    name = f"{book:02}-{chapter:03}"
    part = out / f"{name}.part"
    sf.write(part, sound, RATE, format="MP3", subtype="MPEG_LAYER_III", bitrate_mode="CONSTANT", compression_level=0.6)
    part.replace(out / f"{name}.mp3")
    info = {"bytes": (out / f"{name}.mp3").stat().st_size, "seconds": round(len(sound) / RATE, 2), "verses": starts}
    save_json(out / f"{name}.json", info)
    return name, info["seconds"], time.time() - began


def save_json(path, data):
    part = path.with_suffix(".tmp")
    part.write_text(json.dumps(data, separators=(",", ":")))
    part.replace(path)


def wanted(spec):
    ids = set()
    for part in spec.split(","):
        a, _, b = part.partition("-")
        ids.update(range(int(a), int(b or a) + 1))
    return sorted(ids)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--books", default="40-66", help="book numbers, such as 43 or 1-39 (default: the New Testament)")
    p.add_argument("--chapters", default="", help="only these chapters of each book")
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--voice", default="af_heart")
    p.add_argument("--speed", type=float, default=0.9)
    p.add_argument("--jobs", type=int, default=max(1, (os.cpu_count() or 2) - 1), help="how many chapters to record at once")
    p.add_argument("--gpu", action="store_true", help="use an NVIDIA graphics card, which is many times faster")
    p.add_argument("--model", type=Path, default=Path.home() / ".cache/kjv-kokoro")
    a = p.parse_args()

    if a.gpu:  # a worker that dies in a pool is replaced without end, so try the card here first
        fetch_model(a.model)
        test = f"import sys; sys.path.insert(0, {str(Path(__file__).parent)!r}); import record_audio as r; from pathlib import Path; r._start(Path({str(a.model)!r}), {a.voice!r}, {a.speed}, True)"
        if subprocess.run([sys.executable, "-c", test]).returncode:
            raise SystemExit(1)
    a.out.mkdir(parents=True, exist_ok=True)
    settings, made_with = a.out / "voice.txt", f"{a.voice} {a.speed}"
    if settings.exists() and settings.read_text() != made_with:
        raise SystemExit(f"{a.out} was recorded with {settings.read_text()}; use another folder for {made_with}")
    settings.write_text(made_with)
    only = wanted(a.chapters) if a.chapters else None
    todo = [c for c in chapters(wanted(a.books)) if (only is None or c[1] in only) and not (a.out / f"{c[0]:02}-{c[1]:03}.json").exists()]
    print(f"{len(todo)} chapters to record", flush=True)
    if todo:
        fetch_model(a.model)
        began, done = time.time(), 0.0
        with multiprocessing.get_context("spawn").Pool(a.jobs, _start, (a.model, a.voice, a.speed, a.gpu)) as pool:
            for i, (name, seconds, took) in enumerate(pool.imap_unordered(record, [(c, a.out) for c in todo]), 1):
                done += seconds
                print(f"{name}  {seconds / 60:4.1f} min of audio in {took / 60:4.1f} min  ({i}/{len(todo)}, {done / (time.time() - began):.1f}x real time)", flush=True)
    index = {}
    for f in sorted(a.out.glob("??-???.json")):
        info = json.loads(f.read_text())
        mp3 = f.with_suffix(".mp3")
        if mp3.exists() and mp3.stat().st_size == info["bytes"]:
            index[f"{int(f.stem[:2])}-{int(f.stem[3:])}"] = info
    save_json(a.out / "index.json", {"voice": a.voice, "chapters": index})
    print(f"index.json lists {len(index)} chapters")


if __name__ == "__main__":
    main()
