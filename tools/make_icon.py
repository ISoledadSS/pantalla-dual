# Copyright 2026 ISoledadSS
# SPDX-License-Identifier: Apache-2.0
#
# Draws the launcher icon (res/drawable-nodpi/icon.png) from the app's mark: two screens under a
# measuring line, on ink. Same shapes as Drawings.Mark, with 4 x 4 samples per pixel for smooth edges.
# Usage: python3 tools/make_icon.py res/drawable-nodpi/icon.png [size]
import struct
import sys
import zlib

SIZE = int(sys.argv[2]) if len(sys.argv) > 2 else 192
INK = (13, 25, 48)
WHITE = (255, 255, 255)
BLUE = (138, 181, 255)
SAMPLES = 4

# the mark, on its 52.8 x 38 grid
LINES = [
    (11.5, 2.2, 51.5, 4.8), (10.2, 0.0, 12.8, 7.0), (50.2, 0.0, 52.8, 7.0),
    (2.2, 11.5, 4.8, 36.7), (0.0, 10.2, 7.0, 12.8), (0.0, 35.4, 7.0, 38.0),
]
MAIN_OUTER = (11.5, 11.5, 29.9, 36.7, 2.3)
MAIN_INNER = (14.1, 14.1, 27.3, 34.1, 0.0)
SECOND = (33.1, 11.5, 51.5, 36.7, 1.5)


def in_round_rect(x, y, rect):
    x0, y0, x1, y1, r = rect
    if x < x0 or x > x1 or y < y0 or y > y1:
        return False
    if r <= 0:
        return True
    cx = min(max(x, x0 + r), x1 - r)
    cy = min(max(y, y0 + r), y1 - r)
    return (x - cx) ** 2 + (y - cy) ** 2 <= r * r


def sample(px, py):
    """Color at a point of the icon, in pixels; None outside the rounded square."""
    inset = SIZE * 4 / 192
    if not in_round_rect(px, py, (inset, inset, SIZE - inset, SIZE - inset, SIZE * 40 / 192)):
        return None
    scale = (SIZE - 2 * inset) * 0.70 / 52.8
    mx = (px - (SIZE - 52.8 * scale) / 2) / scale
    my = (py - (SIZE - 38.0 * scale) / 2) / scale
    for x0, y0, x1, y1 in LINES:
        if x0 <= mx <= x1 and y0 <= my <= y1:
            return WHITE
    if in_round_rect(mx, my, MAIN_OUTER) and not in_round_rect(mx, my, MAIN_INNER):
        return WHITE
    if in_round_rect(mx, my, SECOND):
        return BLUE
    return INK


def pixel(x, y):
    r = g = b = a = 0
    for sy in range(SAMPLES):
        for sx in range(SAMPLES):
            c = sample(x + (sx + 0.5) / SAMPLES, y + (sy + 0.5) / SAMPLES)
            if c is not None:
                r += c[0]
                g += c[1]
                b += c[2]
                a += 1
    if a == 0:
        return (0, 0, 0, 0)
    return (round(r / a), round(g / a), round(b / a), round(255 * a / (SAMPLES * SAMPLES)))


raw = bytearray()
for y in range(SIZE):
    raw.append(0)
    for x in range(SIZE):
        raw.extend(pixel(x, y))


def chunk(tag, data):
    c = struct.pack(">I", len(data)) + tag + data
    return c + struct.pack(">I", zlib.crc32(tag + data) & 0xffffffff)


png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", SIZE, SIZE, 8, 6, 0, 0, 0))
png += chunk(b"IDAT", zlib.compress(bytes(raw), 9)) + chunk(b"IEND", b"")
with open(sys.argv[1], "wb") as f:
    f.write(png)
