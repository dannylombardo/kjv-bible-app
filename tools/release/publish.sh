#!/bin/bash
# Puts built files on the rolling `latest` release, whose links always serve the newest build:
#   https://github.com/dannylombardo/kjv-bible-app/releases/latest/download/<file name>
# Usage: publish.sh <file>...   from a clean checkout of main; the names below are the only ones accepted.
# Works on a build machine and in a cloud session: it only uses GitHub's REST interface, through `gh api`.
set -euo pipefail
repo="${GITHUB_REPOSITORY:-dannylombardo/kjv-bible-app}"
known=" kjv-bible.apk kjv-bible.ipa kjv-bible-mac.dmg kjv-bible-windows-setup.exe kjv-bible-windows-portable.zip kjv-bible-linux-amd64.deb kjv-bible-linux.flatpak "

[ $# -gt 0 ] || { echo "Usage: publish.sh <file>..." >&2; exit 1; }
for file in "$@"; do
  [ -s "$file" ] || { echo "No such file: $file" >&2; exit 1; }
  [ "$(wc -c < "$file")" -lt 2147483648 ] || { echo "GitHub only takes files under 2 GiB: $file" >&2; exit 1; }
  [[ "$known" == *" $(basename "$file") "* ]] || { echo "Not a file the release page serves: $file" >&2; exit 1; }
done

# Only what is on main is published, so the downloads never hold unmerged work.
root="$(cd "$(dirname "$0")/../.." && pwd)"
commit="$(git -C "$root" rev-parse HEAD)"
[ -z "$(git -C "$root" status --porcelain --untracked-files=no)" ] || { echo "There are uncommitted changes." >&2; exit 1; }
where="$(gh api "repos/$repo/compare/main...$commit" --jq .status)"
[ "$where" = identical ] || [ "$where" = behind ] || { echo "This commit is not on main." >&2; exit 1; }

release="$(gh api "repos/$repo/releases/tags/latest" --jq .id)"
assets() { gh api "repos/$repo/releases/$release/assets?per_page=100" --jq "$1"; }

for file in "$@"; do
  name="$(basename "$file")"
  # Uploaded under another name first, so the link works until the new file is complete.
  for old in $(assets ".[] | select(.name == \"new-$name\") | .id"); do gh api -X DELETE "repos/$repo/releases/assets/$old"; done
  new="$(gh api -X POST "https://uploads.github.com/repos/$repo/releases/$release/assets?name=new-$name" \
    -H "Content-Type: application/octet-stream" --input "$file" --jq '[.id, .size] | @tsv')"
  read -r id size <<< "$new"
  [ "$size" = "$(wc -c < "$file" | tr -d ' ')" ] || { echo "$name arrived incomplete." >&2; exit 1; }
  for old in $(assets ".[] | select(.name == \"$name\") | .id"); do gh api -X DELETE "repos/$repo/releases/assets/$old"; done
  gh api -X PATCH "repos/$repo/releases/assets/$id" -f name="$name" -f label="$name (${commit:0:7})" --jq '"Published \(.name), \(.size) bytes"'
done

# The old Windows app also came as an .msi; the new installer replaces it.
if [[ " $* " == *kjv-bible-windows-setup.exe* ]]; then
  for old in $(assets '.[] | select(.name == "kjv-bible-windows.msi") | .id'); do gh api -X DELETE "repos/$repo/releases/assets/$old"; done
fi

# The notes list whatever is on the release now.
names=" $(assets '.[].name' | tr '\n' ' ')"
has() { [[ "$names" == *" $1 "* ]]; }
notes="On your phone, tap kjv-bible.apk below to download it, then open it to install or update."
if has kjv-bible-windows-setup.exe; then
  notes+=$'\n\n**Windows 10 and 11:** kjv-bible-windows-setup.exe (installer), or kjv-bible-windows-portable.zip (unzip it and run KJV Bible.exe).'
fi
if has kjv-bible-linux-amd64.deb; then
  notes+=$'\n\n**Linux:** kjv-bible-linux-amd64.deb for Ubuntu 24.04, Debian 13, Mint 22 and newer (sudo apt install ./kjv-bible-linux-amd64.deb), or kjv-bible-linux.flatpak for any other distribution (flatpak install kjv-bible-linux.flatpak).'
fi
if has kjv-bible-mac.dmg; then
  notes+=$'\n\n**Mac:** kjv-bible-mac.dmg (macOS 14 or later). The first time, macOS asks you to allow it; see mac/README.md.'
fi
if has kjv-bible.ipa; then
  notes+=$'\n\n**iPhone and iPad:** kjv-bible.ipa. It has to be signed with your Apple ID to install; see ios/README.md.'
fi
gh api -X PATCH "repos/$repo/releases/$release" -f name="KJV Bible (latest build)" -f body="$notes" -f make_latest=true > /dev/null
# Only the source code links on the release page depend on the tag, so a refusal here is not a failure.
gh api -X PATCH "repos/$repo/git/refs/tags/latest" -f sha="$commit" -F force=true > /dev/null 2>&1 ||
  echo "The latest tag still points to an older commit." >&2
