#!/bin/bash
# Prints the build number: how many commits lead to this one. It only grows on main, wherever the build is made,
# and Android and Debian refuse to update to a lower number.
set -eu
cd "$(dirname "$0")/../.."
if [ "$(git rev-parse --is-shallow-repository)" = true ]; then
  echo "This is a shallow clone, so its commits can't be counted. Run: git fetch --unshallow" >&2
  exit 1
fi
git rev-list --count HEAD
