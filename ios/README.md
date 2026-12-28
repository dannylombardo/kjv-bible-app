# KJV Bible for iPhone and iPad

The same app as the Android version: the reader, Hebrew and Greek interlinear, Study (concordance, Strong's, cross references, highlights and bookmarks), Defending the KJV and Compare, Webster's 1828, reading plans, notes, the timeline, the Bible atlas with the 19 journeys, all the reading styles, and the offline Ask assistant. Needs iOS 16 or later.

## Install

Apple only lets an app onto an iPhone if it is signed with an Apple ID, so `kjv-bible.ipa` can't simply be tapped like the Android APK. Download it from the `latest` release (sign in to GitHub first, the repo is private):

https://github.com/dannylombardo/kjv-bible-app/releases/latest/download/kjv-bible.ipa

**From a Windows PC or Mac, with a free Apple ID:**
1. Install [Sideloadly](https://sideloadly.io) and connect the iPhone with a cable.
2. Drag `kjv-bible.ipa` into it, enter your Apple ID and press Start.
3. On the iPhone, turn on Settings > Privacy & Security > Developer Mode, then trust your Apple ID under Settings > General > VPN & Device Management.

With a free Apple ID the app stops opening after 7 days until it is installed again the same way. Installing over the old one keeps your bookmarks, notes and plans. A paid Apple Developer account ($99 a year) makes that a year, and also allows TestFlight and the App Store.

**From a Mac with Xcode:** see "Build and run" below, and press Run with the iPhone connected.

## What differs from Android

- **Share** opens the iOS share sheet, and Back is also a swipe from the left edge.
- The two system fonts are Apple's (New York and San Francisco) instead of Noto Serif and Roboto.
- **Wallpaper** colors don't exist on iOS, so that palette is a fixed purple, as on the computer versions.
- **Ask** runs the same models. The large one needs an iPhone or iPad with 8 GB of memory.

## How it's built

`ios/` is its own Gradle build (Compose Multiplatform), so the Android build is never affected. It compiles the Android app's own sources from `app/src/main/java` and uses its fonts and Bible database, so new Android features come to iOS with them.

- `src/iosMain/kotlin/android`, `androidx` and `java` hold iOS versions of the few Android and Java calls that code makes.
- The map and journeys screens are the desktop build's (MapLibre through maplibre-compose).
- `build.gradle.kts` copies the shared sources with a few imports added and the words that name Android changed.
- `iosApp/` is the small Swift app around it. `StudyModel.swift` runs the assistant with Google's LiteRT-LM for Swift.

If a change to the Android code uses a new Android or Java call, the iOS build fails at compile time; add an iOS version of it here.

### Build and run (on a Mac with Xcode and JDK 21)

```
brew install xcodegen
cd ios
xcodegen
open KjvBible.xcodeproj
```

`./gradlew compileKotlinIosArm64` checks that the Kotlin code compiles, on Linux too. `./gradlew iosSimulatorArm64Test` runs the tests (Mac only).

`.github/workflows/ios.yml` builds the app, tests it and opens it on a simulator when a pull request that changes `ios/` is opened or marked ready for review, or when started by hand. On `main` it adds `kjv-bible.ipa` to the `latest` release when the app's files change.
