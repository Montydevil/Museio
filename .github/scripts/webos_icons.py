import struct
import sys
import zlib


def png(path, n):
    rows = bytearray()
    for y in range(n):
        rows.append(0)
        for x in range(n):
            d = ((x - n / 2) ** 2 + (y - n / 2) ** 2) ** 0.5
            rows += bytes([255, 255, 255, 255]) if d < n * 0.3 else bytes([11, 11, 15, 255])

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
