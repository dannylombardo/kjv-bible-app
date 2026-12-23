# KJV Bible for Mac

A Mac app in SwiftUI and AppKit, for macOS 14 or later on Apple silicon and Intel. It has the features of the Android app, laid out for a Mac: a sidebar, an inspector beside the page, menus and keyboard shortcuts, several windows and tabs, printing, and Apple Maps.

## Installing

Download [kjv-bible-mac.dmg](https://github.com/dannylombardo/kjv-bible-app/releases/latest/download/kjv-bible-mac.dmg) (sign in to GitHub first), open it, and drag KJV Bible to Applications.

The app isn't signed with a paid Apple developer account, so macOS stops it the first time. Open it once, then go to System Settings > Privacy & Security, scroll down, and click Open Anyway.

## Keyboard

| Keys | |
| --- | --- |
| ⌘L | Go to a passage |
| ← → | Previous or next chapter |
| ⌥⌘↑ ⌥⌘↓ | Previous or next verse |
| ⌥⌘F, ⌘F | Search the Bible, find in the chapter |
| ⌘[ ⌘] | Back, forward |
| ⌘D, ⇧⌘N, ⇧⌘C | Bookmark, add a note, copy with the reference |
| ⌃⌘1 to ⌃⌘6 | Highlight |
| ⌘+ ⌘- | Text size |
| ⌥⌘I | Show or hide the inspector |

⌘-click or ⇧-click selects several verses. Links such as `kjvbible://John 3:16` open the app from elsewhere.

## Building

    brew install xcodegen
    xcodegen
    open KJVBible.xcodeproj

- `KJVCore/` has everything but the screens: the Bible, search, plans, notes and timeline. It also builds on Linux. `KJV_DB=<unpacked bible.dat> swift test` runs its tests.
- `App/` has the screens. The Bible and fonts are copied from the Android app when it builds.
- Notes, highlights, bookmarks and plans are in `~/Library/Application Support/KJV Bible/user.db`, in the same format as the Android app.
- `KJV_TOUR=<folder>` makes the app open every screen, save a picture of each and quit. The Mac build workflow uses it.
