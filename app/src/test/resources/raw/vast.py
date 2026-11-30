# Writes vast.jxl: a 16384x8192 picture of one colour, three 16-bit samples a pixel, losslessly at libjxl's fastest
# effort as a Galaxy writes an Expert RAW strip. 134 megapixels in 71 kB: more than a decoder that holds the whole
# frame can have in a test's heap (2 GB, app/build.gradle.kts), for a test of reading it a group at a time.
# Needs numpy and imagecodecs, and about 1 GB of memory.
import sys, numpy as np, imagecodecs
H, W = 8192, 16384
a = np.empty((H, W, 3), dtype=np.uint16)
a[...] = [1000, 2000, 50000]
data = imagecodecs.jpegxl_encode(a, lossless=True, bitspersample=16, effort=1)
open(sys.argv[1], 'wb').write(data)
