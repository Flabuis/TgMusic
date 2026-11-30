#!/usr/bin/env python3
"""Makes a small patch that turns the previous APK into the new one (bsdiff).

Format (read by Updater.applyPatch in the app):
  "TGMPATCH1"                      9 bytes
  new file size                    int64 little-endian
  SHA-256 of the new file          32 bytes
  zlib stream of records until the new file is complete:
    diffLen, extraLen, seek        int64 little-endian each
    diffLen bytes   -> added byte by byte to the old file at the current position
    extraLen bytes  -> copied as is
    then the old-file position moves by diffLen + seek
"""
import hashlib, struct, sys, zlib
import bsdiff4.core as core
from bsdiff4.format import unpack_control_block

old_path, new_path, out_path = sys.argv[1:4]
old = open(old_path, "rb").read()
new = open(new_path, "rb").read()
control_block, bdiff, bextra = core.diff(old, new)
controls = unpack_control_block(control_block)

z = zlib.compressobj(9)
parts = [b"TGMPATCH1", struct.pack("<q", len(new)), hashlib.sha256(new).digest()]
body = []
di = ei = 0
for x, y, s in controls:
    body.append(z.compress(struct.pack("<qqq", x, y, s)))
    body.append(z.compress(bdiff[di:di + x])); di += x
    body.append(z.compress(bextra[ei:ei + y])); ei += y
body.append(z.flush())
data = b"".join(parts) + b"".join(body)
open(out_path, "wb").write(data)
print(f"{out_path}: {len(data) / 1e6:.2f} MB (new APK {len(new) / 1e6:.2f} MB)")
