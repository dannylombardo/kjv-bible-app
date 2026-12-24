#!/bin/bash
# Downloads the packed recordings for a build on GitHub's machines: too big for the repository, they are kept on the
# private `audio` release as kjv-audio-webm.tar (Android, Linux, Windows) and kjv-audio-apple.tar (Mac, iPhone).
# Each holds the audio/ folder made by tools/pack_audio.py:  tar -cf kjv-audio-webm.tar -C packed audio
# Usage: get-audio.sh webm|apple <folder>     Then build with KJV_AUDIO=<folder>.
# Fails unless every chapter of all three voices is there, so nothing is published without them.
set -euo pipefail
repo="${GITHUB_REPOSITORY:-dannylombardo/kjv-bible-app}"
case "${1:-}" in webm) ending=webm ;; apple) ending=caf ;; *) echo "Usage: get-audio.sh webm|apple <folder>" >&2; exit 1 ;; esac
name="kjv-audio-$1.tar"
out="$2"
id="$(gh api "repos/$repo/releases/tags/audio" --jq ".assets[] | select(.name == \"$name\") | .id")"
[ -n "$id" ] || { echo "$name is not on the audio release." >&2; exit 1; }
mkdir -p "$out"
# Unpacked while it arrives, so it never takes up its space twice.
gh api -H "Accept: application/octet-stream" "repos/$repo/releases/assets/$id" | tar -xf - -C "$out"
for voice in heart michael george; do
  count="$(find "$out/audio/$voice" -name "??-???.$ending" | wc -l | tr -d ' ')"
  [ "$count" = 1189 ] && [ -s "$out/audio/$voice/index.json" ] || { echo "$voice has $count of 1189 chapters." >&2; exit 1; }
done
du -sh "$out/audio"
