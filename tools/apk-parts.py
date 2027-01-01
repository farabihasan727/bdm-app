"""Writes where the large parts of an APK are, as JSON: [[offset, bytes, sha256], ...] in the order of the file.

The installed app compares this list with its own APK. Parts that it has already are copied on the phone, and only the
rest is downloaded. That works from every older version, because nothing here depends on what was released before.

Usage: python3 apk-parts.py BDM.apk
"""
import hashlib
import json
import struct
import sys
import zipfile

# Smaller parts are quicker to download than to ask for separately.
SMALLEST = 64 * 1024

path = sys.argv[1]
parts = []
with zipfile.ZipFile(path) as apk, open(path, "rb") as raw:
    for entry in apk.infolist():
        if entry.compress_size < SMALLEST:
            continue
        raw.seek(entry.header_offset)
        header = raw.read(30)
        if header[:4] != b"PK\x03\x04":
            sys.exit("The APK could not be read.")
        name, extra = struct.unpack("<HH", header[26:30])
        offset = entry.header_offset + 30 + name + extra
        raw.seek(offset)
        parts.append([offset, entry.compress_size, hashlib.sha256(raw.read(entry.compress_size)).hexdigest()])
parts.sort()
print(json.dumps(parts, separators=(",", ":")))
