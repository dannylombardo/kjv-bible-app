# KJV Bible for Linux

A Bible app written for the Linux desktop with GTK 4 and libadwaita. It reads the same database as the phone app (`app/src/main/assets/bible.dat`) and shares nothing else with it.

## Install

- **Ubuntu 24.04, Debian 13, Mint 22 or newer:** `sudo apt install ./kjv-bible-linux-amd64.deb`. It replaces the earlier Linux app.
- **Any other distribution:** `flatpak install kjv-bible-linux.flatpak`. The first install also fetches the GNOME runtime from Flathub.

The first start copies bookmarks, highlights, notes, reading plans and the reading style from the earlier app, and uses a study assistant model it already downloaded.

## What it does

- **Read** in tabs, with a study pane beside the text: each Hebrew or Greek word, cross references, other versions, places, dates and notes for the verse you select.
- **Listen** to a chapter in one of three voices, slower or faster. The verse being read is marked and kept in sight. Each voice is a download of about 600 MB, made once in the app; after that it plays offline.
- **Study** with a concordance, Strong's lexicon, Webster's 1828 dictionary, side-by-side comparison, Defending the KJV, a zoomable timeline and an atlas with Bible journeys. The atlas has a map built in, and draws a more detailed one when online.
- **Keep** bookmarks, highlights, notes and reading plans.
- **Ask** an assistant that runs on this computer after one model download.
- **Fits the desktop:** follows the system's light or dark style, and its accent color on GNOME 47 or newer. Verses show up in GNOME's overview and KDE's KRunner. `kjv:` links open here. There is printing, a daily verse notification (Preferences, .deb only), and a layout that works down to phone width.

From a terminal:

```sh
kjv-bible 1 cor 13               # open a passage
kjv-bible -p "Psalm 23"          # print it
kjv-bible -p -s faith hope       # search
kjv-bible -p                     # verse of the day
```

Press Ctrl+? in the app for its keyboard shortcuts.

## Work on it

```sh
sudo apt install python3-gi python3-gi-cairo gir1.2-gtk-4.0 gir1.2-adw-1 gir1.2-shumate-1.0 gir1.2-soup-3.0 gir1.2-gstreamer-1.0 gstreamer1.0-plugins-good libglib2.0-dev-bin
cd linux
gzip -dc -S .dat ../app/src/main/assets/bible.dat > data/bible.db
glib-compile-schemas data
python3 -m kjv_bible
python3 -m unittest                                  # tests; the last one needs a display
sh packaging/engine.sh data/vendor                   # the assistant's engine
packaging/build-deb.sh 2.0.0                         # dist/kjv-bible-linux-amd64.deb (needs meson)
flatpak-builder --user --install --install-deps-from=flathub --force-clean build/flatpak io.github.dannylombardo.KJVBible.json
```

| File | What is in it |
|---|---|
| `kjv_bible/bible.py` | Everything read from the database |
| `kjv_bible/user.py`, `plans.py` | What the reader saves |
| `kjv_bible/window.py`, `reader.py`, `study.py` | The window, the text and the study pane |
| `kjv_bible/narrator.py`, `listen.py` | The audio Bible and its player |
| `kjv_bible/library.py`, `studies.py`, `timeline.py`, `atlas.py`, `ask.py` | The other pages |
| `kjv_bible/assistant.py`, `ai_worker.py` | The assistant; the model runs in its own process |
| `kjv_bible/desktop_search.py` | GNOME and KDE search |
| `tools/build_basemap.py`, `extract_defense.py` | Make `data/basemap.db` (from Natural Earth) and `data/defense.json` (from the phone app's text) |
| `tools/tour.py` | Opens every screen and saves a picture of it |

`tools/release/build-linux.sh` builds, installs, tests and photographs both packages, and `.github/workflows/linux.yml`, started by hand on `main`, puts them on the `latest` release.

## Sources

The Bible data's sources and licenses are listed in the [main README](../README.md#data) and in the app under About. Offline map: Natural Earth (public domain). Detailed map: OpenFreeMap, © OpenMapTiles, © OpenStreetMap contributors. Assistant: LiteRT-LM and Qwen models (Apache 2.0).
