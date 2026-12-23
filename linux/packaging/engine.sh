#!/bin/sh
# Fetches the study assistant's engine (Google's LiteRT-LM, Apache 2.0) into the folder given.
# Usage: engine.sh DIR
set -e
version=0.21.0
sha256=abd1741a9236016f6d43d0ee64a5bc9e40752181021a314eaac48e2879656709
wheel="litert_lm_api-$version-py3-none-manylinux_2_27_x86_64.whl"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
python3 -m pip download --quiet --no-deps --only-binary :all: --platform manylinux_2_27_x86_64 --dest "$tmp" "litert-lm-api==$version"
echo "$sha256  $tmp/$wheel" | sha256sum --check --quiet
mkdir -p "$1"
python3 -m zipfile -e "$tmp/$wheel" "$1"
