"""Membuat app/src/main/assets/pembuka/kota.bin: potongan peta pusat kota Medan untuk layar pembuka.

Pakai: py alat/buat_peta_pembuka.py osm.json rute.json
osm.json  = jawaban Overpass (out tags geom) untuk building, highway, waterway, leisure, dan landuse.
rute.json = jawaban OSRM (geometries=geojson) dari 3.5897,98.6738 ke 3.5752,98.6837.
Data (c) kontributor OpenStreetMap, lisensi ODbL.

Isi (big endian, koordinat dalam desimeter): titik rute, segitiga tanah per warna, lalu gedung
(tinggi, titik sudut berlawanan jarum jam, segitiga atap).
"""
import json, math, os, random, struct, sys

LA, LO = 3.5855, 98.6780
K = 111320 * math.cos(math.radians(LA))
JAUH = 430  # meter dari rute
pt = lambda lon, lat: ((lon - LO) * K, (lat - LA) * 110574)
osm = json.load(open(sys.argv[1], encoding='utf8'))['elements']
p = [pt(*c) for c in json.load(open(sys.argv[2]))['routes'][0]['geometry']['coordinates']]

s, j = 0, [(0, p[0])]
for a, b in zip(p, p[1:]): s += math.dist(a, b); j.append((s, b))
def di(x):
    for (s0, a), (s1, b) in zip(j, j[1:]):
        if s0 <= x <= s1 and s1 > s0:
            t = (x - s0) / (s1 - s0); return a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t
def rata(q, n=6):
    r = []
    for i in range(len(q)):
        m = min(n, i, len(q) - 1 - i); z = q[i - m:i + m + 1]; r.append((sum(a[0] for a in z) / len(z), sum(a[1] for a in z) / len(z)))
    return r
rute = rata(rata([di(330 + 3 * i) for i in range(219)]))
jarak = lambda q: min(math.dist(q, z) for z in rute[::8])
luas = lambda g: sum(a[0] * b[1] - b[0] * a[1] for a, b in zip(g, g[1:] + g[:1])) / 2

def telinga(g):
    """Potong poligon berlawanan jarum jam menjadi segitiga."""
    n = list(range(len(g))); hasil = []
    sil = lambda a, b, c: (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
    while len(n) > 3:
        for i in range(len(n)):
            a, b, c = n[i - 1], n[i], n[(i + 1) % len(n)]
            if sil(g[a], g[b], g[c]) <= 0: continue
            if any(sil(g[a], g[b], g[k]) >= 0 and sil(g[b], g[c], g[k]) >= 0 and sil(g[c], g[a], g[k]) >= 0 for k in n if k not in (a, b, c)): continue
            hasil.append((a, b, c)); n.pop(i); break
        else: return hasil  # poligon rusak: pakai yang sudah ada
    return hasil + [tuple(n)]
def rapi(g):
    """Buang titik kembar dan titik yang nyaris segaris."""
    g = [a for i, a in enumerate(g) if math.dist(a, g[i - 1]) > .4]
    r = [b for a, b, c in zip(g[-1:] + g, g, g[1:] + g[:1]) if abs((b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])) / max(.1, math.dist(a, c)) > .35]
    return r if len(r) >= 3 else g

tanah = {'hijau': [], 'air': [], 'kecil': [], 'besar': []}
def jalur(ke, g, w):
    for a, b in zip(g, g[1:]):
        L = math.dist(a, b)
        if L < .5: continue
        n = max(1, round(L / 60)); nx, ny = -(b[1] - a[1]) / L * w / 2, (b[0] - a[0]) / L * w / 2
        for i in range(n):
            q = [(a[0] + (b[0] - a[0]) * k / n, a[1] + (b[1] - a[1]) * k / n) for k in (i, i + 1)]
            if jarak(q[0]) > JAUH: continue
            (x0, y0), (x1, y1) = q
            ke += [(x0 + nx, y0 + ny), (x0 - nx, y0 - ny), (x1 + nx, y1 + ny), (x1 + nx, y1 + ny), (x0 - nx, y0 - ny), (x1 - nx, y1 - ny)]
    for x, y in g[1:-1] if w > 5 else []:
        if jarak((x, y)) <= JAUH:
            h = [(x + math.cos(math.pi * k / 3) * w / 2, y + math.sin(math.pi * k / 3) * w / 2) for k in range(6)]
            for k in range(1, 5): ke += [h[0], h[k], h[k + 1]]
random.seed(3); gedung = []
for e in osm:
    g = [pt(z['lon'], z['lat']) for z in e.get('geometry', [])]; t = e['tags']
    if len(g) < 2: continue
    if 'building' in t or not ('highway' in t or 'waterway' in t):
        if jarak(g[0]) > JAUH + (0 if 'building' in t else 200): continue
        g = rapi(g[:-1])
        if len(g) < 3: continue
        if luas(g) < 0: g.reverse()
        L = luas(g); seg = telinga(g)
        if 'building' in t:
            try: h = float(t.get('building:levels', 0)) * 3.4
            except ValueError: h = 0
            if L > 45 and len(g) < 120: gedung.append((h or (random.uniform(5, 9) if L < 250 else random.uniform(9, 17)), g, seg))
        else: tanah['hijau'] += [g[i] for k in seg for i in k]
    elif 'waterway' in t: jalur(tanah['air'], g, 12)
    else:
        w = {'trunk': 17, 'primary': 16, 'secondary': 13, 'tertiary': 10, 'residential': 6.5, 'unclassified': 6.5, 'living_street': 5, 'service': 3.5}.get(t['highway'].replace('_link', ''), 7)
        jalur(tanah['besar' if w > 9 else 'kecil'], g, w)
f = lambda q: struct.pack('>hh', *(max(-32000, min(32000, round(v * 10))) for v in q))
o = struct.pack('>h', len(rute)) + b''.join(map(f, rute))
for v in tanah.values(): o += struct.pack('>i', len(v)) + b''.join(map(f, v))
o += struct.pack('>h', len(gedung))
for h, g, seg in gedung: o += struct.pack('>hBB', round(h * 10), len(g), len(seg)) + b''.join(map(f, g)) + bytes(i for k in seg for i in k)
d = os.path.join(os.path.dirname(__file__), '../app/src/main/assets/pembuka'); os.makedirs(d, exist_ok=True)
open(d + '/kota.bin', 'wb').write(o)
print(len(o) // 1024, 'KB;', {k: len(v) for k, v in tanah.items()}, len(gedung), 'gedung;', sum(len(g) * 6 + len(q) * 3 for _, g, q in gedung), 'titik gambar')
