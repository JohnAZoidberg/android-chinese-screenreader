"""Run python3 tools/pack_strokes.py graphics.txt with Make Me a Hanzi data."""
import gzip
import json
import struct
import sys
from pathlib import Path

notice = b"2026-12-22 DianDu grouped Make Me a Hanzi graphics.txt outlines and medians by character. Arphic Public License, see licenses/Arphic-english.txt.\n"
records = {}
with open(sys.argv[1], encoding="utf8") as source:
    for line in source:
        glyph = json.loads(line)
        strokes = []
        for outline, median in zip(glyph["strokes"], glyph["medians"], strict=True):
            tokens = outline.split()
            i = 0
            while i < len(tokens):
                count = {"M": 2, "L": 2, "Q": 4, "C": 6, "Z": 0}[tokens[i]]
                assert len(list(map(float, tokens[i+1:i+1+count]))) == count
                i += count + 1
            points = " ".join(str(n) for pair in median for n in pair)
            strokes.append(points + "|" + " ".join(tokens))
        records[ord(glyph["character"])] = gzip.compress("\n".join(strokes).encode(), mtime=0)

with Path("app/src/main/assets/strokes.bin").open("wb") as out:
    out.write(notice)
    out.write(struct.pack(">I", len(records)))
    offset = out.tell() + 12 * len(records)
    for code, data in records.items():
        out.write(struct.pack(">III", code, offset, len(data)))
        offset += len(data)
    for data in records.values():
        out.write(data)
