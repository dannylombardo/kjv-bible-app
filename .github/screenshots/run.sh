#!/usr/bin/env bash
# Installs the release APK on the emulator and screenshots each main screen in light and dark.
set -x
PKG=app.kjvbible
mkdir -p shots
adb wait-for-device
sleep 25
adb shell settings put global hide_error_dialogs 1 || true
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS || true
adb install -r app/build/outputs/apk/release/app-release.apk
adb logcat -c || true

# First launch unpacks the Bible database.
adb shell am start -W -n $PKG/.MainActivity
sleep 25

shot() {
  local name=$1 route=$2 wait=${3:-7}
  if [ -z "$route" ]; then
    adb shell "am start -S -W -n $PKG/.MainActivity" > /dev/null
  else
    adb shell "am start -S -W -n $PKG/.MainActivity --es route '$route'" > /dev/null
  fi
  sleep "$wait"
  adb exec-out screencap -p > "shots/$name.png"
}

# Taps the first on-screen element whose text is exactly $1.
tapText() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  local xy
  xy=$(adb shell cat /sdcard/ui.xml | python3 -c "
import sys,re,html
x=sys.stdin.read()
for m in re.finditer(r'<node [^>]*>', x):
    n=m.group(0)
    t=re.search(r' text=\"([^\"]*)\"', n); b=re.search(r'bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"', n)
    if t and b and html.unescape(t.group(1))==sys.argv[1]:
        a=list(map(int,b.groups())); print((a[0]+a[2])//2, (a[1]+a[3])//2); break
" "$1")
  [ -n "$xy" ] && adb shell input tap $xy
  sleep 3
}

for mode in no yes; do
  adb shell cmd uimode night $mode
  sleep 2
  s=light; [ "$mode" = yes ] && s=dark
  shot "01-home-$s" ""
  shot "02-read-$s" "read"
  shot "03-study-$s" "study"
  shot "03b-redletter-$s" "read/40/5"
  shot "04-map-verse-$s" "map?book=40&chapter=2&verse=1" 14
  shot "05-map-all-$s" "map?book=0&chapter=0&verse=0" 14
  if [ "$s" = light ]; then
    shot "06-concordance-$s" "concordance?word=charity"
    shot "07-strongs-$s" "strongs/G0026"
    shot "08-xrefs-$s" "xrefs/43003016"
    shot "09-words-$s" "words/1/1/1"
    shot "10-fonts-$s" "fonts"
    shot "11-style-$s" "style"
    shot "12-lexicon-$s" "lexicon?q="
    shot "13-search-$s" "search"
    shot "14-defense-$s" "defense"
    shot "15-blood-$s" "defense/blood"
    shot "16-compare-$s" "compare?book=51&chapter=1&verse=14"
    shot "17-changes-$s" "changes?v=1&word="
    shot "18-ask-$s" "ask?verse=0&q="
    # Reading plans and notes
    shot "22-plans-$s" "plans"
    tapText "Bible in a Year"; tapText "Start"; sleep 3
    adb exec-out screencap -p > "shots/23-plan-$s.png"
    tapText "Mark day 1 read"; sleep 2
    adb exec-out screencap -p > "shots/24-plan-day2-$s.png"
    shot "25-plan-new-$s" "plan-new"
    tapText "New Testament"; tapText "90 days"
    adb exec-out screencap -p > "shots/26-plan-new-nt-$s.png"
    shot "27-note-$s" "note?id=0&verse=43003016&end=0"
    adb shell input text "God%sso%sloved%sthe%sworld"; sleep 2
    adb exec-out screencap -p > "shots/28-note-typed-$s.png"
    adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 3
    shot "29-notes-$s" "notes"
    shot "30-read-note-$s" "read/43/3"
    shot "31-home-plan-$s" ""
    # Timeline and journeys
    shot "32-timeline-$s" "timeline?item=0&tab=0" 8
    tapText "Creation to the Flood"; sleep 2
    adb exec-out screencap -p > "shots/33-timeline-kings-$s.png"
    adb shell input swipe 1000 504 80 504 400; sleep 1; adb shell input swipe 1000 504 80 504 400; sleep 1; tapText "Life of Christ"; sleep 2
    adb exec-out screencap -p > "shots/34-timeline-christ-$s.png"
    shot "34b-timeline-future-$s" "timeline?item=16&tab=0" 8
    adb shell input keyevent 4; sleep 2
    adb shell input swipe 300 1500 900 1500 120; sleep 0.4
    adb exec-out screencap -p > "shots/34c-timeline-fling-$s.png"
    shot "35-kings-$s" "timeline?item=0&tab=2"
    shot "36-books-$s" "timeline?item=0&tab=3"
    tapText "Genesis"; sleep 2
    adb exec-out screencap -p > "shots/37-book-sheet-$s.png"
    shot "38-journey-paul2-$s" "journeys?id=17" 14
    adb shell input tap 330 1746; sleep 9  # the live map keeps uiautomator from going idle
    adb exec-out screencap -p > "shots/39-journey-paul2-play-$s.png"
    shot "40-journey-exodus-$s" "journeys?id=4" 14
    shot "41-read-acts16-$s" "read/44/16"
  fi
done

# Study assistant end to end: give the app the model and ask real questions.
ask() {
  local name=$1 q=$2 wait=$3 backend=$4
  local enc
  enc=$(python3 -c "import urllib.parse,sys;print(urllib.parse.quote(sys.argv[1]))" "$q")
  adb shell "am start -S -W -n $PKG/.MainActivity --es aiBackend $backend --es route 'ask?verse=0&auto=1&q=$enc'" > /dev/null
  sleep "$wait"
  adb exec-out screencap -p > "shots/$name.png"
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 && adb shell cat /sdcard/ui.xml | \
    python3 -c "import sys,re,html;print('\n'.join(html.unescape(t) for t in re.findall(r'text=\"([^\"]+)\"', sys.stdin.read())))" > "shots/$name.txt" || true
  adb logcat -d -s KjvAi:* litert:E tflite:E >> "shots/$name.txt" || true
}
if [ -s model.litertlm ]; then
  adb shell mkdir -p /sdcard/Android/data/$PKG/files/models
  adb push model.litertlm /sdcard/Android/data/$PKG/files/models/qwen3-1.7b.litertlm > /dev/null && echo pushed >> shots/models.txt
  adb shell cmd uimode night no
  adb shell cat /proc/cpuinfo | grep -c processor >> shots/models.txt || true
  # The emulator's processor is far too slow to answer within minutes (ai-bench.yml times the model on a plain runner
  # instead), so only check that the model loads and the question gets its verses.
  ask "20-ask-blood" "Why do modern versions take the blood out of Colossians 1:14?" 120 cpu
fi

# Check the study assistant's model downloads are reachable without a Hugging Face login.
for u in \
  https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm \
  https://huggingface.co/litert-community/Qwen3.5-4B/resolve/main/Qwen3.5-4B_mixed_int4_gpu_composite_v0200.litertlm; do
  echo "== $u" >> shots/models.txt
  curl -sIL "$u" | grep -iE "^HTTP|^content-length|^x-error" >> shots/models.txt || true
done

cp host-bench.txt shots/ 2>/dev/null || true
adb logcat -d -b crash > shots/crash.txt || true
adb logcat -d -t 400 '*:E' > shots/errors.txt || true
ls -la shots
true
