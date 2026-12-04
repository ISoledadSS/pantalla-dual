# Copyright 2026 ISoledadSS
# SPDX-License-Identifier: Apache-2.0
import struct, zlib, sys

W = H = 192
BG = (16, 24, 38)
TOP = (46, 196, 182)
BOTTOM = (226, 232, 240)
HINGE = (90, 104, 128)

def rounded_rect(x0, y0, x1, y1, r, x, y):
    if x < x0 or x > x1 or y < y0 or y > y1:
        return False
    cx = min(max(x, x0 + r), x1 - r)
    cy = min(max(y, y0 + r), y1 - r)
    return (x - cx) ** 2 + (y - cy) ** 2 <= r * r

def pixel(x, y):
    # rounded square background (adaptive-looking)
    if not rounded_rect(4, 4, 187, 187, 40, x, y):
        return (0, 0, 0, 0)
    if rounded_rect(38, 22, 154, 92, 12, x, y):
        if rounded_rect(46, 30, 146, 84, 6, x, y):
            return (12, 60, 66, 255)
        return TOP + (255,)
    if 52 <= x <= 140 and 96 <= y <= 101:
        return HINGE + (255,)
    if rounded_rect(48, 105, 144, 170, 12, x, y):
        if rounded_rect(56, 113, 136, 162, 6, x, y):
            return (58, 66, 82, 255)
        return BOTTOM + (255,)
    return BG + (255,)

raw = bytearray()
for y in range(H):
    raw.append(0)
    for x in range(W):
        raw.extend(pixel(x, y))

def chunk(tag, data):
    c = struct.pack(">I", len(data)) + tag + data
    return c + struct.pack(">I", zlib.crc32(tag + data) & 0xffffffff)

png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", W, H, 8, 6, 0, 0, 0))
png += chunk(b"IDAT", zlib.compress(bytes(raw), 9)) + chunk(b"IEND", b"")
open(sys.argv[1], "wb").write(png)
