# Building and publishing

GitHub's free plan includes a small amount of build time a month for a private repository, and Mac machines use it up ten times as fast as Linux ones. So everything that can be built elsewhere is, and GitHub's machines are kept for the apps that need a Mac.

| App | Test and build | Where |
| --- | --- | --- |
| Android | `tools/release/build-android.sh` | Linux, including a Claude cloud session |
| Linux | `tools/release/build-linux.sh` | Ubuntu 24.04 as root, including a Claude cloud session |
| Windows | `windows/build.ps1` | A Windows computer with the .NET 10 SDK and Inno Setup 6 |
| Mac | `.github/workflows/mac.yml` | GitHub |
| iPhone and iPad | `.github/workflows/ios.yml` | GitHub. `cd ios && ./gradlew compileKotlinIosArm64` checks the Kotlin code on Linux |

The files land in `dist/`. After a merge, build on an up-to-date `main` and publish:

    tools/release/publish.sh dist/kjv-bible.apk

It takes any of the files on the release page, refuses work that isn't on `main`, and swaps each file in without breaking its link. A cloud session needs these addresses allowed: `dl.google.com`, `dl.flathub.org` and `download.gnome.org`.

## GitHub builds

- The Mac and iPhone workflows build a pull request once, when it is opened or marked ready for review. Work in a draft; pushes don't start builds. After a fix, start the workflow by hand on the branch.
- On `main` they run only when the app's own files changed, and publish by themselves.
- The Android, Linux, Windows and screenshot workflows only run when started by hand, as a spare.
- The build number is the number of commits on `main`, so it is the same wherever the app is built and always grows.
