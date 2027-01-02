#!/bin/bash
# make-dmg.sh "KJV Bible.app" out.dmg: a disk image with the app beside a link to Applications.
set -euo pipefail
stage=$(mktemp -d)
cp -R "$1" "$stage/"
ln -s /Applications "$stage/Applications"
# hdiutil's own guess at the size is sometimes too small for the app. Empty room takes no space in the compressed image.
size=$(( $(du -sm "$stage" | cut -f1) * 5 / 4 + 50 ))
df -h "$stage" | tail -1
hdiutil create -volname "KJV Bible" -size ${size}m -srcfolder "$stage" -format ULFO -ov "$2"
rm -rf "$stage"
