"""Copies the Google Maven artifacts from Gradle's cache into a Maven folder layout.

Used by desktop-deps.yml so a build environment that can't reach Google Maven can use them with
-PlocalRepo=<folder>.
"""
import os
import shutil
import sys

cache = os.path.expanduser("~/.gradle/caches/modules-2/files-2.1")
out = sys.argv[1]
count = 0
for group in sorted(os.listdir(cache)):
    if not (group.startswith("androidx.") or group.startswith("com.google.")):
        continue
    if group.startswith("com.google.ai.edge"):
        continue
    for module in os.listdir(os.path.join(cache, group)):
        for version in os.listdir(os.path.join(cache, group, module)):
            vdir = os.path.join(cache, group, module, version)
            dest = os.path.join(out, *group.split("."), module, version)
            for sha in os.listdir(vdir):
                for f in os.listdir(os.path.join(vdir, sha)):
                    os.makedirs(dest, exist_ok=True)
                    shutil.copy2(os.path.join(vdir, sha, f), os.path.join(dest, f))
                    count += 1
print(f"copied {count} files to {out}")
