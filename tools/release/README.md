# Building and publishing

GitHub's free plan includes a small amount of build time a month for a private repository, and Mac machines use it up ten times as fast as Linux ones. So everything that can be tested elsewhere is, and GitHub's machines are kept for the apps that need a Mac and for publishing.

| App | Test and build | Where |
| --- | --- | --- |
| Android | `tools/release/build-android.sh` | Linux, including a Claude cloud session |
| Linux | `tools/release/build-linux.sh` | Ubuntu 24.04 as root, including a Claude cloud session |
| Windows | `windows/build.ps1` | A Windows computer with the .NET 10 SDK and Inno Setup 6 |
| Mac | `.github/workflows/mac.yml` | GitHub |
| iPhone and iPad | `.github/workflows/ios.yml` | GitHub. `cd ios && ./gradlew compileKotlinIosArm64` checks the Kotlin code on Linux |

The files land in `dist/`. Test pull requests with these; it costs nothing.

## The audio Bible

The apps carry all three voices inside, about 1.7 GB, which is too much for the repository. Recording and packing need a computer with an NVIDIA graphics card (about 6 hours) and ffmpeg:

    tools/record_audio.py --gpu --jobs 4 --voice af_heart --books 40-66 --out recordings/heart-nt   # and so on
    tools/pack_audio.py recordings packed
    KJV_AUDIO=$PWD/packed tools/release/build-android.sh

`KJV_AUDIO` works with every build here. Without it, an app builds and runs but says that it came without the recordings, so set it for anything people will install. The Mac and iPhone take recordings packed with `--apple`, passed to xcodebuild as `KJV_AUDIO=<folder>`. A finished app must stay under 2 GB, the most that a GitHub release takes in one file.

GitHub's builds take the packed recordings from the repository's private `audio` release, through `tools/release/get-audio.sh`. A build on `main` stops at once when they are missing or incomplete, so nothing is published without voices; pull requests build without them. To put them there, from a computer with a signed-in GitHub CLI:

    tar -cf kjv-audio-webm.tar -C packed audio
    tar -cf kjv-audio-apple.tar -C packed-apple audio
    gh release create audio --prerelease --title "Recordings for the builds" --notes "Not an app: the builds take their voices from here." kjv-audio-webm.tar kjv-audio-apple.tar

## Publishing

The Mac and iPhone workflows publish by themselves when their app changes on `main`. For the others, merge everything that is ready first, then start the workflow of each app that changed, once, on `main`: "Android build", "Linux build" or "Windows app". Each takes a few minutes of the allowance. A Claude cloud session may start workflows but not change the release page, so it can't publish its own files:

    gh api -X POST repos/dannylombardo/kjv-bible-app/actions/workflows/build.yml/dispatches -f ref=main

From a computer with a signed-in GitHub CLI, files built on an up-to-date `main` can be published without using any allowance:

    tools/release/publish.sh dist/kjv-bible.apk

It takes any of the files on the release page, refuses work that isn't on `main`, and swaps each file in without breaking its link.

A cloud session needs these addresses allowed to build: `dl.google.com`, `dl.flathub.org` and `download.gnome.org`.

## GitHub builds

- The Mac and iPhone workflows build a pull request once, when it is opened or marked ready for review. Work in a draft; pushes don't start builds. After a fix, start the workflow by hand on the branch.
- On `main` they run only when the app's own files changed, and publish by themselves.
- The Android, Linux, Windows and screenshot workflows only run when started by hand.
- The Android and Linux build number is the number of commits on `main`, so it is the same wherever the app is built and always grows. Merge pull requests with merge commits: squashing would make the number grow too slowly, or not at all.
- If a Mac or iPhone build on `main` fails or is cancelled, nothing retries it: start it by hand on `main`.
- Every publish rewrites the release notes, so don't let two overlap.
