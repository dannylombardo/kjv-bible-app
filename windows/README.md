# KJV Bible for Windows

A native Windows app: C#, WinUI 3 (Windows App SDK) and .NET 10. It has the features of the phone app, laid out for a
mouse, a keyboard and a large screen. Windows 10 (2004) or later, 64-bit.

## Install

From the [latest release](https://github.com/dannylombardo/kjv-bible-app/releases/latest) (sign in to GitHub first):

- `kjv-bible-windows-setup.exe` installs it for your account, without an administrator. It offers to remove the earlier
  desktop version. Bookmarks, highlights, notes, plans and settings carry over.
- `kjv-bible-windows-portable.zip` needs no install: unzip it and run `KJV Bible.exe`.

The app is not signed with a paid certificate, so Windows may show "Windows protected your PC" the first time. Choose
*More info*, then *Run anyway*.

## Keys

| Key | Does |
| --- | --- |
| Ctrl+E, Ctrl+F or Ctrl+G | Search, or go to a verse such as `jn 3 16` |
| Ctrl+T, Ctrl+W, Ctrl+Tab | New tab, close tab, next tab |
| Left, Right | Previous and next chapter |
| Ctrl+Up, Ctrl+Down | Pick the verse above or below (add Shift to pick several) |
| Ctrl+D, Ctrl+N, Ctrl+Shift+C | Bookmark, add a note, copy the picked verses |
| Ctrl+plus, Ctrl+minus, Ctrl+0 | Text size |
| F9 | Study pane |
| F11 | Full screen |
| Alt+Left, Alt+Right | Back and forward |

`kjvbible:` links open the app, for example `kjvbible:Romans 8:28`.

## Layout

- `KjvBible.Core`: the Bible database, search, notes and plans. No user interface; runs on any system.
- `KjvBible.Tests`: tests for it (`dotnet test windows/KjvBible.Tests`).
- `KjvBible`: the app. Pages are written in C#; `Styles.xaml` holds the shared styles.
- `installer`: the Inno Setup script.

The Bible database and the fonts are the phone app's own (`app/src/main/assets/bible.dat`, `app/src/main/res/font`), so
`tools/build_db.py` still feeds every version.

## Build

On Windows with the .NET 10 SDK: `dotnet run --project windows/KjvBible`.

The XAML compiler needs Windows. On other systems, `dotnet build -t:Compile -p:CheckOnly=true` in `windows/KjvBible`
still checks the C#.

`windows/build.ps1` runs the tests, photographs every page and builds the installer and the portable zip on a Windows
computer; `tools/release/publish.sh` puts them on the `latest` release. `.github/workflows/windows.yml` does the same on
GitHub when started by hand, and also installs, upgrades and uninstalls the app.

## Data and licenses

Your data is in `%APPDATA%\KJV Bible`; downloaded models and the map cache are in `%LOCALAPPDATA%\KJV Bible`.
The map uses [MapLibre GL JS](https://maplibre.org) (BSD) with [OpenFreeMap](https://openfreemap.org) tiles
(© OpenStreetMap contributors), and [Natural Earth](https://www.naturalearthdata.com) (public domain) when offline.
The assistant runs Qwen models (Apache 2.0) with [LLamaSharp](https://github.com/SciSharp/LLamaSharp) (MIT).
