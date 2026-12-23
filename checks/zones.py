"""只读检查本地 R2000 初始副本中的出生点、七处地面和净空。"""
from pathlib import Path
import io, gzip, re, zlib, zipfile, sys, functools
z = zipfile.ZipFile(sys.argv[1])

def decode(b):
    read = io.BytesIO(b).read

    def number(n):
        return int.from_bytes(read(n), 'big', signed=True)

    def string():
        return read(number(2)).decode('utf8', 'replace')

    def tag(t):
        if t < 7:
            return number([0, 1, 2, 4, 8, 4, 8][t])
        if t == 8:
            return string()
        if t == 9:
            u = number(1)
            return [tag(u) for i in range(number(4))]
        if t == 10:
            d = {}
            while (u := number(1)):
                k = string()
                d[k] = tag(u)
            return d
        return read(number(4) * {7: 1, 11: 4, 12: 8}[t])
    assert number(1) == 10
    string()
    return tag(10)

@functools.cache
def region(x, w):
    return z.read(f'world/region/r.{x}.{w}.mca')

@functools.cache
def chunk(x, w):
    r = region(x // 32, w // 32)
    i = 4 * (x % 32 + w % 32 * 32)
    p = int.from_bytes(r[i:i + 3], 'big') * 4096
    assert p and r[p + 4] == 2
    return {s['Y']: s['block_states'] for s in decode(zlib.decompress(r[p + 5:p + 4 + int.from_bytes(r[p:p + 4], 'big')]))['sections'] if 'block_states' in s}

def block(x, y, w):
    s = chunk(x // 16, w // 16).get(y // 16)
    assert s
    pal = s['palette']
    n = max(4, (len(pal) - 1).bit_length())
    i, j = divmod(y % 16 * 256 + w % 16 * 16 + x % 16, 64 // n)
    v = int.from_bytes((s['data'] if len(pal) > 1 else b'')[8 * i:8 * i + 8], 'big') >> n * j
    return pal[v % 2 ** n]['Name'].removeprefix('minecraft:')
data = decode(gzip.decompress(z.read('world/level.dat')))['Data']
assert tuple((data['Spawn' + k] for k in 'XYZ')) == (209, 73, 79)
source = (Path(__file__).resolve().parents[1] / 'src/main/java/greytrade/Trips.java').read_text('utf8')
zones = re.findall('new Zone\\("([^"]+)", *(-?\\d+), *(-?\\d+), *(-?\\d+)\\)', source)
assert len(zones) == 7
for name, a, b, c in zones:
    x, y, w = map(int, (a, b, c))
    blocks = [block(x, y + h, w) for h in (-1, 0, 1, 2)]
    print(name, x, y, w, blocks)
    assert blocks == ['grass_block', 'air', 'air', 'air']
