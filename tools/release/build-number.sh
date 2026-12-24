#!/bin/bash
# Prints the build number: how many commits lead to this one. It only grows on main, wherever the build is made,
# and Android and Debian refuse to update to a lower number.
set -eu
cd "$(dirname "$0")/../.."
# A shallow clone, as cloud sessions have, would count too few.
if [ "$(git rev-parse --is-shallow-repository)" = true ]; then git fetch --quiet --unshallow origin >&2; fi
git rev-list --count HEAD
