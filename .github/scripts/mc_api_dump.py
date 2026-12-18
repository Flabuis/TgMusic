"""Dev helper: prints the signatures of Minecraft / Fabric API classes the mod uses.
Run after Loom has set up the game, output goes to a text file published by CI."""
import os, re, subprocess, sys, zipfile

want = re.compile(sys.argv[2] if len(sys.argv) > 2 else r"$^")
listing = re.compile(sys.argv[3] if len(sys.argv) > 3 else r"$^")
out = open(sys.argv[1], "w", encoding="utf-8")

roots = [os.path.expanduser("~/.gradle/caches"), ".gradle", "build"]
jars = []
for r in roots:
    for dp, _, fs in os.walk(r):
        jars += [os.path.join(dp, f) for f in fs if f.endswith(".jar") and "sources" not in f]

seen = set()
for jar in jars:
    try:
        names = zipfile.ZipFile(jar).namelist()
    except Exception:
        continue
    hits = []
    for n in names:
        if not n.endswith(".class"):
            continue
        cls = n[:-6].replace("/", ".")
        if listing.search(cls) and "$" not in cls:
            out.write(f"LIST {cls}\n")
        if want.search(cls) and cls not in seen:
            seen.add(cls)
            hits.append(cls)
    if hits:
        out.write(f"\n##### {jar}\n")
        for i in range(0, len(hits), 40):
            res = subprocess.run(["javap", "-protected", "-cp", jar] + hits[i:i + 40], capture_output=True, text=True)
            out.write(res.stdout + res.stderr)
out.close()
print("classes dumped:", len(seen))
