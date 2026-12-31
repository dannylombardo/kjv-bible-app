#!/bin/bash
# Makes the files the apps download, one per voice, and puts them on the `voices` release:
#   kjv-voice-heart-webm.tar    Android, Linux, Windows
#   kjv-voice-heart-apple.tar   Mac, iPhone
# Each holds index.json and the 1189 chapters, without folders. index.json comes last.
# Usage: publish-voices.sh webm|apple <folder made by tools/pack_audio.py or get-audio.sh>
# The apps know these names and sizes. A new recording needs a new name, or phones that already have the old one keep it.
set -euo pipefail
case "${1:-}" in webm) ending=webm ;; apple) ending=caf ;; *) echo "Usage: publish-voices.sh webm|apple <folder>" >&2; exit 1 ;; esac
export GH_REPO="${GITHUB_REPOSITORY:-dannylombardo/kjv-bible-app}"
out="$(mktemp -d)"
gh release view voices > /dev/null 2>&1 || gh release create voices --prerelease --target main --title "Voices for the audio Bible" \
  --notes "Not an app. The KJV Bible apps download these when you choose a voice under Listen."
for voice in heart michael george; do
  folder="$2/audio/$voice"
  file="$out/kjv-voice-$voice-$1.tar"
  (cd "$folder" && find . -maxdepth 1 -name "??-???.$ending" -printf '%f\n' | sort; echo index.json) > "$out/list"
  [ "$(wc -l < "$out/list")" = 1190 ] || { echo "$voice is incomplete." >&2; exit 1; }
  tar --format=ustar --owner=0 --group=0 --numeric-owner --mode=644 --mtime=@0 -C "$folder" -cf "$file" -T "$out/list"
  echo "$(stat -c %s "$file") $(sha256sum "$file" | cut -d' ' -f1) $(basename "$file")"
  gh release upload voices "$file" --clobber
  rm "$file"
done
