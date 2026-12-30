"""Fails the build if the PC app would not start on Windows 7.

usage: win7_check.py APP_DIR

Windows 7 refuses to load a DLL that asks for even one function it doesn't have, and new versions of
Visual Studio, Java or a library bring such calls in silently. So every exe and dll of the app, also
those inside jars, is checked: each imported function must be in the app itself or in Windows 7.
Functions loaded on demand (delay import) are only printed: the program looks before it uses them.
"""
import collections
import os
import sys
import zipfile

import pefile

HERE = os.path.dirname(os.path.abspath(__file__))
IMPORT = pefile.DIRECTORY_ENTRY["IMAGE_DIRECTORY_ENTRY_IMPORT"]
DELAY = pefile.DIRECTORY_ENTRY["IMAGE_DIRECTORY_ENTRY_DELAY_IMPORT"]
AMD64 = 0x8664


def binaries(root):
    """(name, bytes) of every exe and dll under root, jars included."""
    for base, _, names in os.walk(root):
        for n in names:
            path = os.path.join(base, n)
            rel = os.path.relpath(path, root).replace(os.sep, "/")
            if n.lower().endswith((".dll", ".exe")):
                with open(path, "rb") as f:
                    yield rel, f.read()
            elif n.lower().endswith(".jar"):
                with zipfile.ZipFile(path) as z:
                    for e in z.namelist():
                        if e.lower().endswith((".dll", ".exe")):
                            yield f"{rel}!{e}", z.read(e)


def main():
    newer = {}
    with open(os.path.join(HERE, "win7_missing.txt"), encoding="utf-8") as f:
        for line in f:
            if line.strip() and not line.startswith("#"):
                dll, _, names = line.partition(":")
                newer[dll.strip()] = set(names.split())

    app = list(binaries(sys.argv[1]))
    own = {name.replace("!", "/").rsplit("/", 1)[-1].lower() for name, _ in app}
    bad = collections.defaultdict(list)
    checked = 0
    for name, data in app:
        pe = pefile.PE(data=data, fast_load=True)
        if pe.FILE_HEADER.Machine != AMD64:
            continue  # 32-bit and ARM copies inside jars are never loaded
        checked += 1
        pe.parse_data_directories(directories=[IMPORT, DELAY])
        for attr, on_demand in (("DIRECTORY_ENTRY_IMPORT", False), ("DIRECTORY_ENTRY_DELAY_IMPORT", True)):
            for entry in getattr(pe, attr, []):
                dll = entry.dll.decode().lower()
                if dll in own:
                    continue
                if dll not in newer:
                    problems = ["(the whole DLL)"]
                else:
                    problems = [i.name.decode() for i in entry.imports if i.name and i.name.decode() in newer[dll]]
                for p in problems:
                    if on_demand:
                        print(f"on demand only: {name} -> {dll} {p}")
                    else:
                        bad[name].append(f"{dll} {p}")
        # Windows looks at this mark in programs only, not in DLLs.
        subsystem = (pe.OPTIONAL_HEADER.MajorSubsystemVersion, pe.OPTIONAL_HEADER.MinorSubsystemVersion)
        if name.lower().endswith(".exe") and subsystem > (6, 1):
            bad[name].append(f"marked for Windows {subsystem[0]}.{subsystem[1]} and newer")

    print(f"{checked} files checked for Windows 7")
    for name, problems in sorted(bad.items()):
        print(f"::error::{name} won't load on Windows 7: {', '.join(problems)}")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
