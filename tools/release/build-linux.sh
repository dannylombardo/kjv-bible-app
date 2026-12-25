#!/bin/bash
# Builds, tests and photographs the Linux app on this computer (Ubuntu 24.04, as root):
# dist/kjv-bible-linux-amd64.deb and dist/kjv-bible-linux.flatpak, with pictures in dist/linux-shots.
# Usage: build-linux.sh [deb|flatpak]   (both when neither is given)
# KJV_AUDIO is the folder made by tools/pack_audio.py. Without it the app has no voices.
set -euo pipefail
cd "$(dirname "$0")/../.."
what="${1:-all}"
version="2.0.$(tools/release/build-number.sh)"
export GTK_A11Y=none DEBIAN_FRONTEND=noninteractive
python=/usr/bin/python3.12
screen=(xvfb-run -a -s "-screen 0 1240x820x24" dbus-run-session --)
mkdir -p dist

if [ "$what" != flatpak ]; then
  apt-get update -qq || true  # an unrelated package source may be down
  apt-get install -y -qq meson lintian desktop-file-utils appstream libglib2.0-dev-bin gtk-update-icon-cache xvfb dbus-x11 > /dev/null
  linux/packaging/build-deb.sh "$version"
  meson test -C linux/build/meson --print-errorlogs
  lintian --fail-on error --suppress-tags embedded-library linux/dist/kjv-bible-linux-amd64.deb
  apt-get install -y -qq --reinstall --allow-downgrades ./linux/dist/kjv-bible-linux-amd64.deb > /dev/null
  test "$("$python" /usr/bin/kjv-bible -p john 11:35 | tail -1)" = "35  Jesus wept."
  tests="$(mktemp -d)"
  cp -r linux/tests "$tests/"
  (cd "$tests" && PYTHONPATH=/usr/share/kjv-bible "${screen[@]}" "$python" -m unittest tests.test_data tests.test_app)
  (cd "$tests" && PYTHONPATH=/usr/share/kjv-bible "${screen[@]}" "$python" -m unittest tests.test_listen)
  KJV_APP=/usr/share/kjv-bible "${screen[@]}" "$python" linux/tools/tour.py "$PWD/dist/linux-shots"
  cp linux/dist/kjv-bible-linux-amd64.deb dist/
fi

if [ "$what" != deb ]; then
  apt-get install -y -qq flatpak flatpak-builder elfutils dbus-x11 > /dev/null
  flatpak remote-add --user --if-not-exists flathub https://dl.flathub.org/repo/flathub.flatpakrepo
  cd linux
  kept="$(mktemp)"
  cp meson.build "$kept"
  trap 'cp "$kept" meson.build' EXIT  # the version is only written in for this build
  sed -i "s/version: '2.0.0'/version: '$version'/" meson.build
  manifest=io.github.dannylombardo.KJVBible.json
  if [ -n "${KJV_AUDIO:-}" ]; then
    manifest=with-recordings.json
    trap 'cp "$kept" meson.build; rm -f with-recordings.json' EXIT
    "$python" - "$KJV_AUDIO" << 'END'
import json, os, sys
m = json.load(open("io.github.dannylombardo.KJVBible.json"))
app = m["modules"][-1]
app["config-opts"].append("-Daudio=/run/build/kjv-bible/recordings")
app["sources"].append({"type": "dir", "path": os.path.abspath(sys.argv[1]), "dest": "recordings"})
json.dump(m, open("with-recordings.json", "w"))
END
  fi
  dbus-run-session -- flatpak-builder --user --install --install-deps-from=flathub --disable-rofiles-fuse \
    --repo=build/repo --force-clean build/flatpak "$manifest"
  flatpak build-bundle build/repo ../dist/kjv-bible-linux.flatpak io.github.dannylombardo.KJVBible \
    --runtime-repo=https://dl.flathub.org/repo/flathub.flatpakrepo
  # Running it needs a system message bus and a runtime folder, which a cloud session doesn't have by itself.
  # The socket file can outlive its bus, so ask the bus itself.
  dbus-send --system --print-reply --dest=org.freedesktop.DBus / org.freedesktop.DBus.GetId > /dev/null 2>&1 ||
    { mkdir -p /run/dbus && rm -f /run/dbus/pid && dbus-daemon --system --fork; }
  [ -n "${XDG_RUNTIME_DIR:-}" ] || { XDG_RUNTIME_DIR="$(mktemp -d)"; export XDG_RUNTIME_DIR; }
  test "$(dbus-run-session -- flatpak run --user io.github.dannylombardo.KJVBible -p john 11:35 | tail -1)" = "35  Jesus wept."
fi
