# Writes steps.jxl: a 300x260 picture of three 16-bit samples a pixel, losslessly at libjxl's fastest effort, as a
# Galaxy writes an Expert RAW strip: in several groups, with one colour transform (RCT) for the whole frame, which
# every group has to be put through. Needs numpy and imagecodecs.
import sys, numpy as np, imagecodecs
H, W = 260, 300
y, x = np.mgrid[0:H, 0:W]
a = np.stack([(x // 16) * 300 + (y // 16) * 200, (x // 32 + y // 8) * 150 + 77, 50000 - (x // 8) * 100 - (y // 64) * 1000], axis=-1).astype(np.uint16)
data = imagecodecs.jpegxl_encode(a, lossless=True, bitspersample=16, effort=1)
assert (imagecodecs.jpegxl_decode(data) == a).all()
open(sys.argv[1], 'wb').write(data)
