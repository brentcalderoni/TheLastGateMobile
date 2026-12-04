#!/usr/bin/env python3
"""Build pnglib.dat / pnglib.idx from a folder of NNNNN.png sprites.

Linux replacement for create_pnglib() in conv.c (and the PNG half of
CompileGFX.exe). Output format, as read by init_pnglib()/load_pnglib():
  pnglib.dat: "SCAR" followed by the PNG files back to back
  pnglib.idx: MAXSPRITE little-endian int32 offsets into pnglib.dat (0 = none)

usage: make_pnglib.py <gfx dir> <output dir>
"""
import os
import struct
import sys

MAXSPRITE = 2000 + 128 * 1024   # must match inter.h


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    src, dst = sys.argv[1], sys.argv[2]

    sprites = {}
    for name in os.listdir(src):
        stem, ext = os.path.splitext(name)
        if ext.lower() != '.png' or not stem.isdigit():
            continue
        nr = int(stem)
        if 0 <= nr < MAXSPRITE:
            sprites[nr] = os.path.join(src, name)

    idx = [0] * MAXSPRITE
    off = 4
    with open(os.path.join(dst, 'pnglib.dat'), 'wb') as dat:
        dat.write(b'SCAR')
        for nr in sorted(sprites):
            with open(sprites[nr], 'rb') as f:
                data = f.read()
            if not data:
                continue
            dat.write(data)
            idx[nr] = off
            off += len(data)

    with open(os.path.join(dst, 'pnglib.idx'), 'wb') as f:
        f.write(struct.pack('<%di' % MAXSPRITE, *idx))

    print('pnglib: %d sprites, %d bytes' % (len(sprites), off))


if __name__ == '__main__':
    main()
