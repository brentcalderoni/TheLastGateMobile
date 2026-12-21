#!/usr/bin/env python3
"""Fold explored maps into default.map, the map the game ships with.

    python3 merge_map.py explored-map-2026-12-20-1830.map [more.map ...]

Each file is an export from the login screen's Export map (or a TLG.map): the
same format as TLG.map (engine.c xmap_write), a 12-byte head (magic "TLGM",
the screen's colour layout, the compressed size) and the 2048 x 2048 minimap
as 16-bit colours, zlib-compressed. The files are laid over default.map in the
order given: a pixel one of them has explored replaces what was there, so put
the newest last. Pixels none of them explored stay as they were.

The game fills what a player hasn't explored from default.map when it reads
TLG.map (engine.c xmap_default); the iOS, Android and web builds copy it into
their game data (bundle-game.sh, Makefile.web).
"""
import os
import struct
import sys
import zlib
from array import array

MAGIC = 0x544C474D
SIDE = 2048
HERE = os.path.dirname(os.path.abspath(__file__))
DEFAULT = os.path.join(HERE, "default.map")


def read(path):
    with open(path, "rb") as f:
        data = f.read()
    if len(data) < 12:
        sys.exit(f"{path}: not a map file")
    magic, rgbm, size = struct.unpack("<III", data[:12])
    if magic != MAGIC or size != len(data) - 12:
        sys.exit(f"{path}: not a map file")
    px = array("H")
    px.frombytes(zlib.decompress(data[12:]))
    if len(px) != SIDE * SIDE:
        sys.exit(f"{path}: not a whole map")
    if sys.byteorder != "little":
        px.byteswap()
    return rgbm, px


def write(path, rgbm, px):
    out = array("H", px)
    if sys.byteorder != "little":
        out.byteswap()
    z = zlib.compress(out.tobytes(), 9)
    tmp = path + ".tmp"
    with open(tmp, "wb") as f:
        f.write(struct.pack("<III", MAGIC, rgbm, len(z)))
        f.write(z)
    os.replace(tmp, path)
    return 12 + len(z)


def main():
    files = sys.argv[1:]
    if not files:
        sys.exit(__doc__)
    if os.path.exists(DEFAULT):
        rgbm, px = read(DEFAULT)
    else:
        rgbm, px = None, array("H", bytes(SIDE * SIDE * 2))
    before = sum(1 for v in px if v)
    for path in files:
        r, new = read(path)
        if rgbm is None:
            rgbm = r
        elif r != rgbm:
            sys.exit(f"{path}: made with another colour layout ({r}, default.map has {rgbm})")
        added = changed = 0
        for i, v in enumerate(new):
            if v and v != 0xFFFF and v != px[i]:
                if px[i]:
                    changed += 1
                else:
                    added += 1
                px[i] = v
        print(f"{os.path.basename(path)}: {added} new pixels, {changed} redrawn")
    size = write(DEFAULT, rgbm, px)
    after = sum(1 for v in px if v)
    print(f"default.map: {after} explored pixels (was {before}), {size // 1024} KB")


if __name__ == "__main__":
    main()
