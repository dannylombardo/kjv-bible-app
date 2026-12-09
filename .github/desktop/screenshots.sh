#!/bin/bash
# Opens the desktop app at several screens (under a virtual display) and saves a PNG of each to $1.
# Used by desktop.yml; the PNGs are pushed to the desktop-screenshots branch.
set -u
out="$1"; mkdir -p "$out"
cd "$(dirname "$0")/../../desktop"
# Usage: screenshots.sh <dir> [screen names...]  (all screens when none are given)
shift
only=" $* "
if command -v xvfb-run > /dev/null; then display=(xvfb-run -a -s "-screen 0 1280x900x24"); else display=(); fi
shot() {
  local name="$1" route="$2" delay="${3:-9000}"
  if [ "$only" != "  " ] && [[ "$only" != *" $name "* ]]; then return; fi
  echo "== $name ($route)"
  # A crash report from an earlier screen would cover this one.
  rm -f "$HOME/.local/share/KJV Bible/files/last_crash.txt" "${APPDATA:-/nonexistent}/KJV Bible/files/last_crash.txt"
  timeout 240 "${display[@]}" ./gradlew -q --no-daemon run \
    -Proute="$route" -Pshot="$out/$name.png" -PshotDelay="$delay" > "$out/$name.log" 2>&1
  echo "exit $?"; grep -v '^\s*at ' "$out/$name.log" | grep -iE 'exception|error|warn' | head -8
}
# Compile first, so the first screen's time limit isn't spent building.
./gradlew -q --no-daemon classes slimIcons > "$out/build.log" 2>&1 || { echo "build failed"; tail -30 "$out/build.log"; }
shot home home 12000
shot reader read/43/3
shot map "map?book=40&chapter=2&verse=1&place=0" 15000
shot atlas "map?book=0&chapter=0&verse=0&place=0" 15000
shot journeys "journeys?id=0" 15000
shot timeline "timeline?item=0&tab=0"
shot interlinear words/43/1/1
shot compare "compare?book=43&chapter=1&verse=0"
shot defense defense
shot dictionary "dictionary?word=charity"
shot ask "ask?verse=0&q=&auto=0"
shot plans plans
shot style style
shot study study
ls -la "$out"
