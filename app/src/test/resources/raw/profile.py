# Writes profile.jxl: steps.jxl's picture (steps.py) behind an image header that embeds an ICC profile, as a non-XYB
# Galaxy strip may. The profile's tone curves are tables, so that libjxl keeps it as ICC rather than as a colour
# space it names. libjxl's cjxl writes the header with the profile; the frame is steps.jxl's, which jxlatte reads by
# groups (cjxl 0.7's own frame it reads whole). Both headers end on a byte. Needs numpy, imagecodecs, cjxl, and
# steps.jxl beside this script. libjxl decodes the result to steps.jxl's samples.
import os, struct, subprocess, sys, tempfile, zlib
import numpy as np, imagecodecs

def s15(v): return struct.pack('>i', round(v * 65536))
def xyz(x, y, z): return b'XYZ \0\0\0\0' + s15(x) + s15(y) + s15(z)
curve = b'curv\0\0\0\0' + struct.pack('>I', 256) + b''.join(struct.pack('>H', round((i / 255) ** 2.1 * 65535)) for i in range(256))
text = b'Latent table curve\0'
tags = [(b'desc', b'desc\0\0\0\0' + struct.pack('>I', len(text)) + text + b'\0' * 79),
        (b'wtpt', xyz(0.9642, 1.0, 0.8249)), (b'rXYZ', xyz(0.4361, 0.2225, 0.0139)),
        (b'gXYZ', xyz(0.3851, 0.7169, 0.0971)), (b'bXYZ', xyz(0.1431, 0.0606, 0.7141)),
        (b'rTRC', curve), (b'gTRC', curve), (b'bTRC', curve), (b'cprt', b'text\0\0\0\0Public domain\0')]
start = 128 + 4 + 12 * len(tags)
table = body = b''
for name, data in tags:
    data += b'\0' * (-len(data) % 4)
    table += name + struct.pack('>II', start + len(body), len(data))
    body += data
header = struct.pack('>I', start + len(body)) + b'none' + bytes([2, 0x10, 0, 0]) + b'mntrRGB XYZ ' + b'\0' * 12 + b'acsp' + b'\0' * 28 + xyz(0.9642, 1.0, 0.8249)[8:] + b'\0' * 48
icc = header + struct.pack('>I', len(tags)) + table + body

here = os.path.dirname(os.path.abspath(__file__))
steps = open(os.path.join(here, 'steps.jxl'), 'rb').read()
samples = imagecodecs.jpegxl_decode(steps)
height, width, _ = samples.shape

def chunk(kind, data): return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data))
rows = b''.join(b'\0' + samples[y].astype('>u2').tobytes() for y in range(height))
png = b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 16, 2, 0, 0, 0)) + chunk(b'iCCP', b'latent\0\0' + zlib.compress(icc)) + chunk(b'IDAT', zlib.compress(rows)) + chunk(b'IEND', b'')

def codestream(data):
    """The codestream of a JPEG XL file, bare or in its container's jxlc or jxlp boxes."""
    if data[:2] == b'\xff\x0a': return data
    out, at = b'', 0
    while at < len(data):
        size, kind = struct.unpack('>I4s', data[at:at + 8])
        size = size or len(data) - at
        if kind == b'jxlc': out += data[at + 8:at + size]
        if kind == b'jxlp': out += data[at + 12:at + size]
        at += size
    return out

with tempfile.TemporaryDirectory() as work:
    with open(os.path.join(work, 'in.png'), 'wb') as f: f.write(png)
    subprocess.run(['cjxl', os.path.join(work, 'in.png'), os.path.join(work, 'out.jxl'), '-d', '0', '-e', '1', '--quiet'], check=True)
    profiled = codestream(open(os.path.join(work, 'out.jxl'), 'rb').read())
# jxlatte's ImageHeader.read ends after bit 1848 of cjxl's stream (the profile included), and after bit 80 of steps'.
data = profiled[:231] + codestream(steps)[10:]
assert (imagecodecs.jpegxl_decode(data) == samples).all()
open(sys.argv[1], 'wb').write(data)
