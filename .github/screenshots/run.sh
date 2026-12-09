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
  ask "20-ask-blood" "Why do modern versions take the blood out of Colossians 1:14?" 480 cpu
  ask "21-ask-word" "What does conversation mean in Philippians 1:27?" 300 cpu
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
