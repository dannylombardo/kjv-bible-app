#!/bin/bash
# Opens the app at several screens on an iPhone simulator and saves a PNG of each. Fails if the app isn't
# running any more after a screen has opened.
# Usage: screenshots.sh <path to KJV Bible.app> <output folder>
set -u
app="$1"; out="$2"; id=app.kjvbible
mkdir -p "$out"
out="$(cd "$out" && pwd)" # simctl refuses to launch the app when a log path is relative
phone=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
all = [d for runtime in json.load(sys.stdin)["devices"].values() for d in runtime]
phones = [d for d in all if d["name"].startswith("iPhone") and "SE" not in d["name"]]
pro = [d for d in phones if d["name"].endswith("Pro")]
print((pro or phones)[-1]["udid"])')
xcrun simctl boot "$phone" && xcrun simctl bootstatus "$phone" -b > /dev/null
xcrun simctl status_bar "$phone" override --time 9:41 --batteryState charged --batteryLevel 100
xcrun simctl install "$phone" "$app"
failed=0
shot() {
  local name="$1" route="$2" delay="${3:-5}"
  xcrun simctl terminate "$phone" $id > /dev/null 2>&1
  local pid
  pid=$(SIMCTL_CHILD_KJV_ROUTE="$route" xcrun simctl launch --stdout="$out/$name.log" --stderr="$out/$name.log" "$phone" $id | awk '{print $2}')
  sleep "$delay"
  xcrun simctl io "$phone" screenshot "$out/$name.png" > /dev/null 2>&1
  if kill -0 "$pid" 2> /dev/null; then echo "ok      $name"; else echo "CRASHED $name"; tail -40 "$out/$name.log"; failed=1; fi
}
# The first launch unpacks the Bible database.
shot first home 25
if [ $failed = 1 ]; then
  # No point in trying the other screens; say what the system thought of the app instead.
  xcrun simctl spawn "$phone" log show --last 2m --style compact \
    --predicate 'eventMessage CONTAINS[c] "kjvbible" AND messageType IN {"error","fault"}' | tail -40 | cut -c1-600
  find ~/Library/Logs/DiagnosticReports -name 'KJV*' -mmin -5 -exec head -c 9000 {} \;
  exit 1
fi
shot home home
shot reader read/43/3
# The scroll bar: short in the longest chapter, full in the shortest.
shot reader-longest read/19/119
shot reader-shortest read/19/117
shot interlinear words/43/1/1
shot search search
shot study study
shot style style
shot compare "compare?book=43&chapter=1&verse=0"
shot timeline "timeline?item=0&tab=0"
shot plans plans
shot ask "ask?verse=0&q=&auto=0"
shot map "map?book=40&chapter=2&verse=1&place=0" 15
shot journeys "journeys?id=0" 15
shot hebrew words/1/1/1
shot concordance "concordance?word=charity"
shot strongs strongs/G0026
shot xrefs xrefs/43003016
shot lexicon "lexicon?q="
shot fonts fonts
shot defense defense
shot changes "changes?v=1&word="
shot note "note?id=0&verse=43003016&end=0"
shot kings "timeline?item=0&tab=2"
xcrun simctl ui "$phone" appearance dark
shot home-dark home
shot reader-dark read/19/23
# An iPad, held upright.
pad=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
print([d["udid"] for r in json.load(sys.stdin)["devices"].values() for d in r if d["name"].startswith("iPad")][-1])')
xcrun simctl shutdown "$phone"
phone="$pad"
xcrun simctl boot "$phone" && xcrun simctl bootstatus "$phone" -b > /dev/null
xcrun simctl install "$phone" "$app"
shot ipad-home home 25
shot ipad-reader read/43/3
shot ipad-timeline "timeline?item=0&tab=0"
# Crash reports the system wrote, if any.
find ~/Library/Logs/DiagnosticReports -name 'KJV*' -newer "$out/first.log" -exec head -c 6000 {} \; 2> /dev/null
exit $failed
