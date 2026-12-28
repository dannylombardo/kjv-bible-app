#!/bin/bash
# Builds dist/kjv-bible-linux-amd64.deb for Ubuntu 24.04, Debian 13 and anything newer.
# Usage: packaging/build-deb.sh [VERSION]   (with KJV_AUDIO set to a folder made by tools/pack_audio.py, the recordings go in)
set -euo pipefail
cd "$(dirname "$0")/.."
version=${1:-2.0.0}
root=build/deb
rm -rf build/meson "$root"
meson setup build/meson --prefix=/usr -Dapp_version="$version" -Daudio="${KJV_AUDIO:-}" > /dev/null
meson compile -C build/meson
DESTDIR="$PWD/$root" meson install -C build/meson --skip-subprojects --quiet
sh packaging/engine.sh "$root/usr/lib/kjv-bible"
rm -rf "$root"/usr/lib/kjv-bible/litert_lm/model_sync

# These are made on the computer it is installed on.
rm -f "$root/usr/share/glib-2.0/schemas/gschemas.compiled" "$root/usr/share/applications/mimeinfo.cache" "$root/usr/share/icons/hicolor/icon-theme.cache"

doc="$root/usr/share/doc/kjv-bible"
mkdir -p "$doc" "$root/DEBIAN"
cp packaging/copyright "$doc/copyright"
printf 'kjv-bible (%s) stable; urgency=low\n\n  * Built from %s.\n\n -- KJV Bible <noreply@github.com>  %s\n' \
  "$version" "$(git rev-parse --short HEAD)" "$(date -R)" | gzip -9n > "$doc/changelog.gz"
gzip -9n "$root/usr/share/man/man1/kjv-bible.1"

cat > "$root/DEBIAN/control" <<END
Package: kjv-bible
Version: $version
Architecture: amd64
Section: education
Priority: optional
Maintainer: KJV Bible <noreply@github.com>
Homepage: https://github.com/dannylombardo/kjv-bible-app
Installed-Size: $(du -sk --exclude=DEBIAN "$root" | cut -f1)
Depends: python3 (>= 3.11), python3-gi, python3-gi-cairo, gir1.2-gtk-4.0 (>= 4.14), gir1.2-adw-1 (>= 1.5), gir1.2-pango-1.0, libfontconfig1, libc6, libstdc++6, libgcc-s1, dconf-gsettings-backend | gsettings-backend, gir1.2-gstreamer-1.0, gstreamer1.0-plugins-base, gstreamer1.0-plugins-good
Recommends: gir1.2-shumate-1.0 (>= 1.2~), gir1.2-soup-3.0
Suggests: gnome-shell | plasma-workspace
Description: read and study the King James Bible
 The King James Bible with the Hebrew and Greek underneath it, a concordance,
 Strong's lexicon, Webster's 1828 dictionary, version comparison, reading plans,
 notes, a timeline, a Bible atlas and an offline study assistant.
END
cat > "$root/DEBIAN/postinst" <<'END'
#!/bin/sh
set -e
if [ "$1" = configure ] && command -v py3compile > /dev/null; then
    py3compile -p kjv-bible /usr/share/kjv-bible /usr/lib/kjv-bible
fi
END
cat > "$root/DEBIAN/prerm" <<'END'
#!/bin/sh
set -e
if command -v py3clean > /dev/null; then
    py3clean -p kjv-bible
fi
END
chmod 755 "$root/DEBIAN/postinst" "$root/DEBIAN/prerm"
find "$root" -type d -exec chmod 755 {} +
find "$root/usr/lib" "$root/usr/share" -type f -exec chmod 644 {} +

mkdir -p dist
# The recordings are compressed already, and xz would spend an hour on them.
dpkg-deb --root-owner-group $([ -n "${KJV_AUDIO:-}" ] && echo "-Zzstd -z6" || echo -Zxz) --build "$root" dist/kjv-bible-linux-amd64.deb
