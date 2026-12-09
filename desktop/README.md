# KJV Bible for Windows and Linux

The same app as the Android version, for computers: the reader (verse or paragraph layout, red letters, the 1611 fonts and the full style page), Hebrew and Greek interlinear, Study (concordance, Strong's, cross references, highlights and bookmarks), Defending the KJV and Compare, Webster's 1828, reading plans, notes, the timeline, the Bible atlas with the 19 journeys, and the offline Ask assistant.

## Install

Sign in to GitHub first (the repo is private), then download from the `latest` release:

**Windows**
- Installer: https://github.com/dannylombardo/kjv-bible-app/releases/latest/download/kjv-bible-windows-setup.exe
- Or the MSI: https://github.com/dannylombardo/kjv-bible-app/releases/latest/download/kjv-bible-windows.msi
- Or no install: https://github.com/dannylombardo/kjv-bible-app/releases/latest/download/kjv-bible-windows-portable.zip (unzip, then run `KJV Bible.exe`)

The installer isn't code-signed, so Windows SmartScreen may say it "protected your PC": click **More info**, then **Run anyway**. New versions install over the old one.

**Linux (64-bit)**
- Debian, Ubuntu, Mint, Pop!_OS: https://github.com/dannylombardo/kjv-bible-app/releases/latest/download/kjv-bible-linux-amd64.deb, then `sudo apt install ./kjv-bible-linux-amd64.deb`. It appears in the app menu under Education.
- Any distribution: https://github.com/dannylombardo/kjv-bible-app/releases/latest/download/kjv-bible-linux-x64.tar.gz, extract it and run the program in its `bin` folder.

Your bookmarks, highlights, notes, plans and settings are kept in `%APPDATA%\KJV Bible` on Windows and `~/.local/share/KJV Bible` on Linux.

## Using it on a computer

- **Back:** Escape, the mouse's Back button, or the arrow at the top left.
- **Share** copies the text to the clipboard.
- **Next/previous chapter:** the buttons at the end of each chapter, the chapter title at the top, or a horizontal swipe on a touchpad.
- **The map** needs graphics acceleration (a normal graphics driver). In a virtual machine without it, the map shows a note instead; everything else works.
- **Ask** downloads a model the first time (0.9 GB or 2.7 GB) and then runs offline on the processor. Set `KJV_AI_GPU=1` to try the graphics card first.

## How it's built

`desktop/` is its own Gradle build (Compose Multiplatform for desktop), so the Android build is never affected. It compiles the Android app's own sources from `app/src/main/java` and its fonts and Bible database from `app/src/main`, so new Android features come to the desktop with them. The few Android APIs that code uses have small desktop stand-ins in `src/main/kotlin/android` and `src/main/kotlin/androidx` (SQLite through sqlite-jdbc, settings files, clipboard instead of share). Four files are desktop versions: the map and journeys screens (MapLibre for desktop through maplibre-compose), the model downloader, and the window (`app/kjvbible/desktop/Main.kt`).

If a change to the Android code uses a new Android API, the desktop build fails at compile time; add a stand-in for it here.

Build and run (needs JDK 25 and access to Google Maven):

```
cd desktop
./gradlew run                 # run from source
./gradlew packageDeb          # Linux .deb (on Linux)
./gradlew packageMsi packageExe   # Windows installers (on Windows)
```

`.github/workflows/desktop.yml` builds the Windows and Linux files on every push, and on `main` adds them to the `latest` release after the Android build. It also opens the app on several screens and pushes screenshots to the `desktop-screenshots` branch.
