#!/bin/bash
# Puts a new APK on the rolling `latest` release. The release is updated in place, never deleted: the other apps'
# files stay on it until their own workflows replace them, and those skip the build when nothing changed.
# Usage: publish-apk.sh <apk> <build number>
set -eu
cp "$1" kjv-bible.apk
intro="Build $2 from ${GITHUB_SHA::7}. On your phone, tap kjv-bible.apk below to download it, then open it to install or update."
title="KJV Bible (latest build)"
# Every file the workflows publish. Anything else is left over from an app that was replaced.
current=" kjv-bible.apk kjv-bible.ipa kjv-bible-mac.dmg kjv-bible-windows-setup.exe kjv-bible-windows-portable.zip kjv-bible-linux-amd64.deb kjv-bible-linux.flatpak "

if ! gh release view latest > /dev/null 2>&1; then
  gh release create latest kjv-bible.apk --title "$title" --notes "$intro" --target "$GITHUB_SHA" --latest
  exit 0
fi

gh release upload latest kjv-bible.apk --clobber
gh release view latest --json assets --jq '.assets[].name' | while read -r name; do
  [[ "$current" == *" $name "* ]] || gh release delete-asset latest "$name" --yes
done
# The first line is about this build; the other lines were added by the other apps' workflows.
others="$(gh release view latest --json body --jq .body | tr -d '\r' | sed -e 1d -e '/kjv-bible-windows\.msi/d')"
gh release edit latest --title "$title" --latest --notes "$intro
$others"
# Only the source code links on the release depend on the tag, so a refusal here must not fail the build.
gh api -X PATCH "repos/$GITHUB_REPOSITORY/git/refs/tags/latest" -f sha="$GITHUB_SHA" -F force=true > /dev/null ||
  echo "::warning::The latest tag still points to an older commit."
