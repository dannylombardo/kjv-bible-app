#!/bin/bash
# Decides whether an app has to be built again for the `latest` release. Mac runners use a private repository's
# free minutes ten times as fast as Linux ones, so a push that changes nothing in the app should not start one.
#
# Usage: needs-build.sh <file on the release> <path>...   (the paths the app is built from; .md files don't count)
# Prints build=true|false and label=<text> for $GITHUB_OUTPUT. The file is uploaded with that label, which
# names the exact sources it came from. If the file is missing from the release, or was made from other sources,
# or the release can't be read, the answer is to build.
set -eu
file="$1"; shift
for path in "$@"; do [ -e "$path" ] || { echo "No such path: $path" >&2; exit 1; }; done
sources=$(git ls-tree -r HEAD -- "$@" | grep -v '\.md$' | sha256sum | cut -c1-10)
label="$file ($sources)"
build=true
if [ "${GITHUB_EVENT_NAME:-}" = workflow_run ]; then
  published=$(gh release view latest --json assets --jq ".assets[] | select(.name == \"$file\") | .label" || true)
  echo "On the release: ${published:-nothing}. Now: $label." >&2
  [ "$published" != "$label" ] || build=false
fi
echo "build=$build"
echo "label=$label"
