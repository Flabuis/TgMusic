"""Manifest and patch for the PC app's delta updates.

usage: pc_update.py APP_DIR VERSION OUT_DIR [PREV_MANIFEST]

Writes OUT_DIR/manifest.json (every file of the app with SHA-256 and size, and "patch":
the files that differ from PREV_MANIFEST) and OUT_DIR/patch.zip with only those files.
Without PREV_MANIFEST every file goes into the patch.
"""
import hashlib
import json
import os
import sys
import zipfile


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 16), b""):
            h.update(chunk)
    return h.hexdigest()


def main():
    app_dir, version, out_dir = sys.argv[1:4]
    prev_path = sys.argv[4] if len(sys.argv) > 4 else None

    files = {}
    for base, _, names in os.walk(app_dir):
        for n in names:
            full = os.path.join(base, n)
            rel = os.path.relpath(full, app_dir).replace(os.sep, "/")
            files[rel] = {"sha256": sha256(full), "size": os.path.getsize(full)}

    prev = {}
    if prev_path and os.path.exists(prev_path):
        with open(prev_path, encoding="utf-8") as f:
            prev = json.load(f).get("files", {})

    patch = sorted(p for p, e in files.items() if prev.get(p, {}).get("sha256") != e["sha256"])

    os.makedirs(out_dir, exist_ok=True)
    with open(os.path.join(out_dir, "manifest.json"), "w", encoding="utf-8") as f:
        json.dump({"version": version, "files": files, "patch": patch}, f, indent=1, sort_keys=True)

    with zipfile.ZipFile(os.path.join(out_dir, "patch.zip"), "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for p in patch:
            z.write(os.path.join(app_dir, p), p)

    size = sum(files[p]["size"] for p in patch)
    print(f"{len(files)} files, {len(patch)} changed ({size / 1024:.0f} KB unpacked)")
    for p in patch[:50]:
        print("  ", p)


if __name__ == "__main__":
    main()
