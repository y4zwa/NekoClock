"""Injects app/assets into the APK with forward-slash entry names (aapt2 on Windows
writes backslashes, which AssetManager cannot resolve)."""
import os
import sys
import zipfile

apk = sys.argv[1]
assets = sys.argv[2]

existing = set()
with zipfile.ZipFile(apk) as z:
    existing = set(z.namelist())

count = 0
with zipfile.ZipFile(apk, "a", zipfile.ZIP_DEFLATED) as z:
    for root, dirs, files in os.walk(assets):
        dirs.sort()
        for name in sorted(files):
            full = os.path.join(root, name)
            rel = os.path.relpath(full, assets).replace("\\", "/")
            entry = "assets/" + rel
            if entry in existing:
                continue
            z.write(full, entry, zipfile.ZIP_DEFLATED)
            count += 1

print("assets injected:", count)
