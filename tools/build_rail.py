"""Build app/src/main/assets/rail.json from an Overpass export of Sri Lankan railways.

Usage: python3 -I build_rail.py export.json out.json
"""
import heapq, json, math, re, sys, collections

R = 6371000.0
def hav(a, b):
    la1, lo1, la2, lo2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    h = math.sin((la2 - la1) / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin((lo2 - lo1) / 2) ** 2
    return 2 * R * math.asin(math.sqrt(min(1, h)))

def project(pts, cum, p):
    """Same maths as Track.project in the app: returns (chainage, offtrack)."""
    lat, lng = p
    c = math.cos(math.radians(lat)); k = math.pi / 180 * R
    best = (1e18, 0.0)
    for i in range(len(pts) - 1):
        ax = (pts[i][1] - lng) * k * c; ay = (pts[i][0] - lat) * k
        bx = (pts[i + 1][1] - lng) * k * c; by = (pts[i + 1][0] - lat) * k
        dx, dy = bx - ax, by - ay
        l2 = dx * dx + dy * dy
        t = 0 if l2 == 0 else max(0, min(1, -(ax * dx + ay * dy) / l2))
        px, py = ax + t * dx, ay + t * dy
        off = math.hypot(px, py)
        if off < best[0]:
            best = (off, cum[i] + t * (cum[i + 1] - cum[i]))
    return best[1], best[0]

def cumulative(pts):
    cum = [0.0]
    for a, b in zip(pts, pts[1:]): cum.append(cum[-1] + hav(a, b))
    return cum

def simplify(pts, tol=8.0):
    """Douglas-Peucker in a local metric frame."""
    if len(pts) < 3: return pts
    lat0 = pts[0][0]; c = math.cos(math.radians(lat0)); k = math.pi / 180 * R
    xy = [((p[1]) * k * c, p[0] * k) for p in pts]
    keep = [False] * len(pts); keep[0] = keep[-1] = True
    stack = [(0, len(pts) - 1)]
    while stack:
        a, b = stack.pop()
        ax, ay = xy[a]; bx, by = xy[b]; dx, dy = bx - ax, by - ay; l = math.hypot(dx, dy)
        best, bi = 0, -1
        for i in range(a + 1, b):
            px, py = xy[i]
            d = abs(dy * (px - ax) - dx * (py - ay)) / l if l else math.hypot(px - ax, py - ay)
            if d > best: best, bi = d, i
        if best > tol:
            keep[bi] = True; stack += [(a, bi), (bi, b)]
    return [p for p, k_ in zip(pts, keep) if k_]

# ---------------------------------------------------------------- load
E = json.load(open(sys.argv[1]))['elements']
RAIL = ('rail', 'narrow_gauge')
SKIP_SERVICE = {'yard', 'siding', 'spur', 'crossover'}

coords = {}
adj = collections.defaultdict(dict)
for e in E:
    t = e.get('tags', {})
    if e['type'] != 'way' or t.get('railway') not in RAIL or 'geometry' not in e: continue
    cost = 4.0 if t.get('service') in SKIP_SERVICE else 1.0
    gs = [g for g in e['geometry'] if g]
    # No node ids in "out geom": shared nodes have identical coordinates, so key by coordinate.
    ns = [(round(g['lat'], 7), round(g['lon'], 7)) for g in gs]
    for n in ns: coords[n] = n
    for a, b in zip(ns, ns[1:]):
        if a in coords and b in coords:
            d = hav(coords[a], coords[b]) * cost
            if d < adj[a].get(b, 1e18): adj[a][b] = d; adj[b][a] = d

# Bridge small gaps between way ends (mapping errors), but only between dangling ends.
ends = [n for n in adj if len(adj[n]) == 1]
grid = collections.defaultdict(list)
for n in adj: grid[(round(coords[n][0], 3), round(coords[n][1], 3))].append(n)
bridged = 0
for n in ends:
    la, lo = coords[n]
    endset = set(ends)
    for dla in (-0.002, -0.001, 0, 0.001, 0.002):
        for dlo in (-0.002, -0.001, 0, 0.001, 0.002):
            for m in grid[(round(la + dla, 3), round(lo + dlo, 3))]:
                if m != n and m not in adj[n]:
                    d = hav(coords[n], coords[m])
                    if d < 60 or (m in endset and d < 200): adj[n][m] = d * 2; adj[m][n] = d * 2; bridged += 1
print('graph nodes', len(adj), 'bridged', bridged)

# ---------------------------------------------------------------- stations
JUNK = {'diesel electric locomotive shed', '?'}
def clean(name):
    n = name.strip()
    n = re.sub(r'(?i)^railway station[\s,\-]*', '', n)
    n = re.sub(r'(?i)\s*(railway|train)?\s*station$', '', n)
    n = re.sub(r'(?i)\bjct\.?$', 'Junction', n)
    n = re.sub(r'(?i)\bjunction\b', 'Junction', n)
    n = n.replace('Galoya', 'Gal Oya').replace('Ja ela', 'Ja-Ela').replace('Sub Railway', '').strip()
    n = re.sub(r'\s+', ' ', n)
    return n[:1].upper() + n[1:] if n else n

raw = []
for e in E:
    t = e.get('tags', {})
    if e['type'] == 'way' and t.get('railway') in RAIL: continue
    name = t.get('name:en') or t.get('name')
    if not name or name.lower() in JUNK: continue
    if t.get('railway') not in ('station', 'halt') and not (t.get('public_transport') == 'station' and t.get('train') == 'yes'): continue
    if t.get('usage') == 'freight' or t.get('railway:traffic_mode') == 'freight': continue
    p = (e['lat'], e['lon']) if 'lat' in e else (e['center']['lat'], e['center']['lon'])
    raw.append((clean(name), p))

def key(n): return re.sub(r'[^a-z]', '', n.lower())
stations = []  # merged duplicates: same normalised name within 1.5 km
for name, p in raw:
    for s in stations:
        if key(s['name']) == key(name) and hav(s['p'], p) < 3000:
            # prefer the shorter / cleaner name, average position
            if len(name) < len(s['name']): s['name'] = name
            s['pts'].append(p); break
    else:
        stations.append({'name': name, 'p': p, 'pts': [p]})
for s in stations:
    s['p'] = (sum(q[0] for q in s['pts']) / len(s['pts']), sum(q[1] for q in s['pts']) / len(s['pts']))
print('stations', len(raw), '->', len(stations))

byname = collections.defaultdict(list)
for s in stations: byname[key(s['name'])].append(s)
def st(name):
    c = byname[key(name)]
    if len(c) != 1:
        print(f'  ?? station {name!r}: {len(c)} matches', [x['p'] for x in c])
        if not c: raise SystemExit(1)
    return c[0]

# nearest graph node per station
gnodes = list(adj)
gridn = collections.defaultdict(list)
for n in gnodes: gridn[(int(coords[n][0] * 50), int(coords[n][1] * 50))].append(n)
def snap(p, maxd=1500):
    best, bd = None, maxd
    gx, gy = int(p[0] * 50), int(p[1] * 50)
    for dx in (-1, 0, 1):
        for dy in (-1, 0, 1):
            for n in gridn[(gx + dx, gy + dy)]:
                d = hav(p, coords[n])
                if d < bd: best, bd = n, d
    return best, bd

def path(a, b):
    dist = {a: 0}; prev = {}; pq = [(0, a)]
    while pq:
        d, x = heapq.heappop(pq)
        if x == b: break
        if d > dist[x]: continue
        for y, w in adj[x].items():
            nd = d + w
            if nd < dist.get(y, 1e18): dist[y] = nd; prev[y] = x; heapq.heappush(pq, (nd, y))
    if b not in dist: return None
    out = [b]
    while out[-1] != a: out.append(prev[out[-1]])
    return out[::-1]

# ---------------------------------------------------------------- routes (vias in order)
FORT_RAGAMA = ['Colombo Fort', 'Maradana', 'Ragama']
FORT_POLGAHAWELA = FORT_RAGAMA + ['Veyangoda', 'Polgahawela Junction']
FORT_MAHO = FORT_POLGAHAWELA + ['Kurunegala', 'Maho Junction']
ROUTES = [
    ('main', 'Main Line', FORT_POLGAHAWELA + ['Rambukkana', 'Kadugannawa', 'Peradeniya Junction', 'Gampola', 'Nawalapitiya', 'Hatton', 'Nanu Oya', 'Pattipola', 'Bandarawela', 'Ella', 'Badulla']),
    ('kandy', 'Kandy & Matale Line', FORT_POLGAHAWELA + ['Rambukkana', 'Kadugannawa', 'Peradeniya Junction', 'Kandy', 'Katugastota', 'Matale']),
    ('coastal', 'Coastal Line', ['Colombo Fort', 'Kollupitiya', 'Mount Lavinia', 'Moratuwa', 'Panadura', 'Kalutara South', 'Aluthgama', 'Ambalangoda', 'Hikkaduwa', 'Galle', 'Weligama', 'Matara', 'Beliatte']),
    ('puttalam', 'Puttalam Line', FORT_RAGAMA + ['Ja-Ela', 'Negombo', 'Chilaw', 'Puttalam']),
    ('kelani', 'Kelani Valley Line', ['Maradana', 'Baseline Road', 'Narahenpita', 'Nugegoda', 'Maharagama', 'Homagama', 'Padukka', 'Avissawella']),
    ('northern', 'Northern Line', FORT_MAHO + ['Anuradhapura', 'Medawachchiya', 'Vavuniya', 'Killinochchi', 'Jaffna', 'Kankesanturai']),
    ('mannar', 'Mannar Line', FORT_MAHO + ['Anuradhapura', 'Medawachchiya', 'Madhu Road', 'Mannar', 'Talaimannar']),
    ('batticaloa', 'Batticaloa Line', FORT_MAHO + ['Gal Oya Junction', 'Polonnaruwa', 'Valaichchenai', 'Batticaloa']),
    ('trincomalee', 'Trincomalee Line', FORT_MAHO + ['Gal Oya Junction', 'Kantale', 'Trincomalee']),
    ('mihintale', 'Mihintale Line', ['Anuradhapura', 'Mihintale Junction', 'Mihintale']),
]

used = {}
out_routes = []
for rid, rname, vias in ROUTES:
    vs = [st(v) for v in vias]
    nodes = []
    for a, b in zip(vs, vs[1:]):
        na, da = snap(a['p']); nb, db = snap(b['p'])
        seg = path(na, nb) if na and nb else None
        if seg is None or sum(adj[x][y] for x, y in zip(seg, seg[1:])) > 3 * hav(a['p'], b['p']) + 2000:
            print(f'  !! {rid}: no track {a["name"]} -> {b["name"]}, via stations')
            S = hav(a['p'], b['p'])
            mids = []
            for s2 in stations:
                if s2 is a or s2 is b: continue
                da_, db_ = hav(a['p'], s2['p']), hav(s2['p'], b['p'])
                if da_ + db_ < S + 2500: mids.append((da_, s2['p']))
            seg_pts = [a['p']] + [q for _, q in sorted(mids)] + [b['p']]
            nodes += [None]  # marker
            pts_seg = seg_pts
        else:
            pts_seg = [coords[n] for n in seg]
            L = sum(adj[x][y] for x, y in zip(seg, seg[1:])); S = hav(a['p'], b['p'])
            if L > 1.35 * S + 1500: print(f'  ~~ {rid}: {a["name"]} -> {b["name"]} track {L/1000:.1f} km vs straight {S/1000:.1f} km')
        if nodes and nodes[-1] is not None and isinstance(nodes[-1], tuple) and nodes[-1] == pts_seg[0]:
            pts_seg = pts_seg[1:]
        nodes += pts_seg
    pts = [p for p in nodes if p is not None]
    # dedupe consecutive
    pts = [p for i, p in enumerate(pts) if i == 0 or p != pts[i - 1]]
    pts = simplify(pts)
    cum = cumulative(pts)
    stops = []
    for s in stations:
        km, off = project(pts, cum, s['p'])
        if off < 300: stops.append((km, off, s))
    stops.sort(key=lambda x: x[0])
    # if two stops project within 150 m, keep the closer one to the track
    ded = []
    for km, off, s in stops:
        if ded and km - ded[-1][0] < 150:
            if off < ded[-1][1]: ded[-1] = (km, off, s)
        else: ded.append((km, off, s))
    for v in vs:
        if not any(x[2] is v for x in ded): print(f'  !! {rid}: via {v["name"]} not on track')
    out_routes.append({'id': rid, 'name': rname, 'desc': f'{vias[0]} – {vias[-1]}',
                       'track': [round(c, 5) for p in pts for c in p],
                       'stops': [[None, round(km, 1)] for km, _, s in ded], '_st': [s for _, _, s in ded]})
    print(f'{rid:12s} {cum[-1]/1000:6.1f} km  {len(pts):5d} pts  {len(ded):3d} stops')

# ids
ids = {}
def sid(s):
    if id(s) in ids: return ids[id(s)]
    base = re.sub(r'[^a-z0-9]+', '-', s['name'].lower()).strip('-'); i = base; k = 2
    while i in ids.values(): i = f'{base}-{k}'; k += 1
    ids[id(s)] = i; return i
allst = {}
for r in out_routes:
    for st_, pair in zip(r.pop('_st'), r['stops']):
        pair[0] = sid(st_); allst[pair[0]] = st_
out = {'version': 1, 'source': 'OpenStreetMap contributors, ODbL',
       'stations': [{'id': k, 'name': v['name'], 'lat': round(v['p'][0], 6), 'lng': round(v['p'][1], 6)} for k, v in sorted(allst.items())],
       'routes': out_routes}
json.dump(out, open(sys.argv[2], 'w'), separators=(',', ':'), ensure_ascii=False)
print('stations used', len(allst), 'unused', len(stations) - len(allst))
print('unused:', ', '.join(sorted(s['name'] for s in stations if id(s) not in ids)))
