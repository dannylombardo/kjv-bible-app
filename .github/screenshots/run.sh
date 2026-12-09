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

# Check the study assistant's model downloads are reachable without a Hugging Face login.
for u in \
  https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm \
  https://huggingface.co/litert-community/Qwen3.5-4B/resolve/main/Qwen3.5-4B_mixed_int4_gpu_composite_v0200.litertlm; do
  echo "== $u" >> shots/models.txt
  curl -sIL "$u" | grep -iE "^HTTP|^content-length|^x-error" >> shots/models.txt || true
done

adb logcat -d -b crash > shots/crash.txt || true
adb logcat -d -t 400 '*:E' > shots/errors.txt || true
ls -la shots
true
