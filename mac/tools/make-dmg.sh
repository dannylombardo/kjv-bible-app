#!/bin/bash
# make-dmg.sh "KJV Bible.app" out.dmg: a disk image with the app beside a link to Applications.
set -euo pipefail
stage=$(mktemp -d)
cp -R "$1" "$stage/"
ln -s /Applications "$stage/Applications"
hdiutil create -volname "KJV Bible" -srcfolder "$stage" -format ULFO -ov "$2"
rm -rf "$stage"
