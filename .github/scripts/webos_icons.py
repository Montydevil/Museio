import struct
import sys
import zlib

BARS = [
    (35.6, 46.05, 61.95),
    (44.8, 38.0, 70.0),
    (54.0, 43.85, 64.15),
    (63.2, 38.0, 70.0),
    (72.4, 46.05, 61.95),
]
RADIUS = 3.0
BG = (11, 11, 15)
C0 = (170, 92, 195)
C1 = (0, 164, 220)


def seg_dist(px, py, x, y0, y1):
    cy = min(max(py, y0), y1)
    return ((px - x) ** 2 + (py - cy) ** 2) ** 0.5


def sample(vx, vy):
    cover = 0.0
    for x, y0, y1 in BARS:
        d = seg_dist(vx, vy, x, y0, y1)
        if d <= RADIUS:
            cover = 1.0
            break
    if cover == 0.0:
        return BG + (255,)
    t = min(max((vx - 32.0) / 44.0, 0.0), 1.0)
    col = tuple(int(C0[i] + (C1[i] - C0[i]) * t) for i in range(3))
    return col + (255,)


def pixel(x, y, n):
    span = 56.0
    off = 54.0 - span / 2
    acc = [0, 0, 0]
    ss = 3
    for sy in range(ss):
        for sx in range(ss):
            vx = off + (x + (sx + 0.5) / ss) / n * span
            vy = off + (y + (sy + 0.5) / ss) / n * span
            c = sample(vx, vy)
            for i in range(3):
                acc[i] += c[i]
    k = ss * ss
    return bytes([acc[0] // k, acc[1] // k, acc[2] // k, 255])


def png(path, n):
    rows = bytearray()
    for y in range(n):
        rows.append(0)
        for x in range(n):
            rows += pixel(x, y, n)

    def chunk(t, data):
        c = struct.pack('>I', len(data)) + t + data
        return c + struct.pack('>I', zlib.crc32(t + data) & 0xFFFFFFFF)

    out = b'\x89PNG\r\n\x1a\n'
    out += chunk(b'IHDR', struct.pack('>IIBBBBB', n, n, 8, 6, 0, 0, 0))
    out += chunk(b'IDAT', zlib.compress(bytes(rows)))
    out += chunk(b'IEND', b'')
    with open(path, 'wb') as f:
        f.write(out)


dest = sys.argv[1] if len(sys.argv) > 1 else 'webos'
png(dest + '/icon.png', 80)
png(dest + '/largeIcon.png', 130)
