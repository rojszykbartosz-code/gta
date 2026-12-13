# Zamienia modele Blockbench (.bbmodel, tez mesh) na modele Minecrafta.
# Uzycie: python3 generate_pack.py && python3 convert_models.py <folder_z_bbmodel>   (wymaga numpy, pillow)
import json, sys, io, base64, zipfile, os
import numpy as np
from PIL import Image

SRC = sys.argv[1] if len(sys.argv) > 1 else "models"
ROOT = "resourcepack"; A = f"{ROOT}/assets/gta6"
# id: (plik, obrot_Y_zeby_przod_byl_na_polnoc, wokseli_na_dlugosc, malowalne)
MODELS = {
    "sport":   ("car.bbmodel", 0, 72, True),
    "classic": ("car__1_.bbmodel", 180, 56, True),
    "mustang": ("ford-mustang-65-69-modified.bbmodel", 0, 72, True),
    "truck":   ("white-low-poly-semi-truck.bbmodel", 0, 56, True),
    "f16":     ("f16.bbmodel", 0, 80, False),
    "heli":    ("kestrel-police-helicopter.bbmodel", 0, 72, False),
}

def rot(p, r, o):
    x, y, z = np.radians(r)
    cx, sx, cy, sy, cz, sz = np.cos(x), np.sin(x), np.cos(y), np.sin(y), np.cos(z), np.sin(z)
    X = np.array([[1,0,0],[0,cx,-sx],[0,sx,cx]]); Y = np.array([[cy,0,sy],[0,1,0],[-sy,0,cy]]); Z = np.array([[cz,-sz,0],[sz,cz,0],[0,0,1]])
    return (p - o) @ (Z @ Y @ X).T + o

def load(path):
    d = json.load(open(path))
    tex = []
    for t in d["textures"]:
        im = np.array(Image.open(io.BytesIO(base64.b64decode(t["source"].split(",", 1)[1]))).convert("RGBA"))
        uw = t.get("uv_width") or d["resolution"]["width"]; uh = t.get("uv_height") or d["resolution"]["height"]
        tex.append((im, uw, uh))
    groups = {g["uuid"]: g for g in d.get("groups", [])}
    chain = {}
    def walk(nodes, up):
        for n in nodes:
            if isinstance(n, str): chain[n] = up
            else:
                g = {**groups.get(n["uuid"], {}), **{k: v for k, v in n.items() if k in ("rotation", "origin")}}
                walk(n.get("children", []), [g] + up)
    walk(d.get("outliner", []), [])
    tris = []   # (nazwa, punkty 3x3, uv 3x2 (0..1), tekstura)
    for e in d["elements"]:
        if e.get("export") is False or e.get("visibility") is False: continue
        t = e.get("type", "cube"); o = np.array(e.get("origin", [0,0,0]), float); r = e.get("rotation", [0,0,0])
        polys = []
        if t == "cube":
            inf = e.get("inflate", 0)
            x1,y1,z1 = [v - inf for v in e["from"]]; x2,y2,z2 = [v + inf for v in e["to"]]
            corners = {   # kolejnosc: lewy-gorny, prawy-gorny, prawy-dolny, lewy-dolny
                "north": [(x2,y2,z1),(x1,y2,z1),(x1,y1,z1),(x2,y1,z1)], "south": [(x1,y2,z2),(x2,y2,z2),(x2,y1,z2),(x1,y1,z2)],
                "east":  [(x2,y2,z2),(x2,y2,z1),(x2,y1,z1),(x2,y1,z2)], "west":  [(x1,y2,z1),(x1,y2,z2),(x1,y1,z2),(x1,y1,z1)],
                "up":    [(x1,y2,z1),(x2,y2,z1),(x2,y2,z2),(x1,y2,z2)], "down":  [(x1,y1,z2),(x2,y1,z2),(x2,y1,z1),(x1,y1,z1)]}
            for side, f in e["faces"].items():
                if f.get("texture") is None: continue
                u1,v1,u2,v2 = f["uv"]; uv = [(u1,v1),(u2,v1),(u2,v2),(u1,v2)]
                k = int(f.get("rotation", 0) // 90); uv = uv[-k:] + uv[:-k] if k else uv
                polys.append((rot(np.array(corners[side], float), r, o), uv, f["texture"]))
        elif t == "mesh":
            V = {k: rot(np.array(v, float), r, 0) + o for k, v in e["vertices"].items()}
            for f in e["faces"].values():
                ks = f["vertices"]
                if len(ks) < 3 or f.get("texture") is None: continue
                P = np.array([V[k] for k in ks])
                if len(ks) == 4:   # ulozenie wierzcholkow po obwodzie
                    c = P.mean(0); n = np.cross(P[1]-P[0], P[2]-P[0]); a = P[0]-c; b = np.cross(n, a)
                    order = np.argsort(np.arctan2((P-c) @ b, (P-c) @ a)); P = P[order]; ks = [ks[i] for i in order]
                polys.append((P, [f["uv"][k] for k in ks], f["texture"]))
        for P, uv, ti in polys:
            for g in chain.get(e["uuid"], []):
                P = rot(P, g.get("rotation", [0,0,0]), np.array(g.get("origin", [0,0,0]), float))
            im, uw, uh = tex[ti]
            uv = np.array(uv, float) / [uw, uh]
            for i in range(1, len(P) - 1):
                tris.append((e.get("name", ""), P[[0,i,i+1]], uv[[0,i,i+1]], im))
    return tris

def voxelize(tris, lo, step):
    vox = {}
    for _, P, UV, im in tris:
        n = int(max(np.linalg.norm(P[1]-P[0]), np.linalg.norm(P[2]-P[0]), np.linalg.norm(P[2]-P[1])) / (step * .45)) + 2
        i, j = np.meshgrid(np.arange(n+1), np.arange(n+1)); m = i + j <= n
        w = np.stack([n - i[m] - j[m], i[m], j[m]], 1) / n
        w = w * .998 + .002 / 3
        pts = w @ P; uv = w @ UV
        h, W = im.shape[:2]
        col = im[np.clip((uv[:,1]*h).astype(int), 0, h-1), np.clip((uv[:,0]*W).astype(int), 0, W-1)]
        keep = col[:,3] > 100
        for k, c in zip(map(tuple, np.floor((pts[keep]-lo)/step).astype(int)), col[keep,:3]):
            a = vox.setdefault(k, [0,0,0,0]); a[0]+=int(c[0]); a[1]+=int(c[1]); a[2]+=int(c[2]); a[3]+=1
    return {k: np.array(v[:3])/v[3] for k, v in vox.items()}

def palette(vox, paintable):
    keys = list(vox); C = np.array([vox[k] for k in keys]).clip(0,255).astype(np.uint8)
    q = Image.fromarray(C[None]).quantize(24, dither=Image.Dither.NONE)
    pal = np.array(q.getpalette()[:72]).reshape(-1,3); idx = np.array(q)[0]
    tint = set()
    if paintable:   # lakier = dominujacy kolor karoserii (nie czarne opony/szyby)
        cnt = np.bincount(idx, minlength=len(pal)).astype(float)
        lum = pal @ [.3,.59,.11]; sat = pal.max(1) - pal.min(1)
        score = cnt * np.where(lum < 55, 0, 1) * np.where(sat > 50, 3, 1)
        b = pal[score.argmax()].astype(float); bn = b / np.linalg.norm(b)
        for i, c in enumerate(pal.astype(float)):
            if lum[i] > 40 and np.dot(c / (np.linalg.norm(c)+1e-9), bn) > .985 and np.ptp(c) >= np.ptp(b)*.5 - 8 and abs(np.ptp(c)-np.ptp(b)) < 90:
                tint.add(i)
        top = max((lum[i] for i in tint), default=255)
        for i in tint: pal[i] = [int(min(255, 245 * lum[i] / top))]*3
    return {k: int(i) for k, i in zip(keys, idx)}, pal, tint

def greedy(cells):
    left = dict(cells); boxes = []
    for k in sorted(cells):
        if k not in left: continue
        c = left[k]; x,y,z = k; x2,y2,z2 = x+1,y+1,z+1
        while left.get((x2,y,z)) == c: x2 += 1
        while all(left.get((i,y,z2)) == c for i in range(x,x2)): z2 += 1
        while all(left.get((i,y2,j)) == c for i in range(x,x2) for j in range(z,z2)): y2 += 1
        for i in range(x,x2):
            for j in range(y,y2):
                for l in range(z,z2): del left[(i,j,l)]
        boxes.append((x,y,z,x2,y2,z2,c))
    return boxes

def write(name, cells, pal, tint, step, off):
    os.makedirs(f"{A}/textures/item", exist_ok=True)
    img = Image.new("RGBA", (16,16), (0,0,0,255))
    for i, c in enumerate(pal): img.putpixel((i%8*2, i//8*2), (*map(int,c),255)); [img.putpixel((i%8*2+a, i//8*2+b), (*map(int,c),255)) for a in (0,1) for b in (0,1)]
    img.save(f"{A}/textures/item/{name}.png")
    E = []
    for x1,y1,z1,x2,y2,z2,c in greedy(cells):
        faces = {}
        u, v = c%8*2 + .5, c//8*2 + .5
        for side, (ax, d) in {"west":(0,-1),"east":(0,1),"down":(1,-1),"up":(1,1),"north":(2,-1),"south":(2,1)}.items():
            lo3 = [x1,y1,z1]; hi3 = [x2,y2,z2]
            fixed = hi3[ax] if d > 0 else lo3[ax]-1
            o = [a for a in range(3) if a != ax]
            hidden = True
            for i in range(lo3[o[0]], hi3[o[0]]):
                for j in range(lo3[o[1]], hi3[o[1]]):
                    p = [0,0,0]; p[ax] = fixed; p[o[0]] = i; p[o[1]] = j
                    if tuple(p) not in cells: hidden = False; break
                if not hidden: break
            if hidden: continue
            faces[side] = {"texture": "#t", "uv": [u, v, u+1, v+1]}
            if c in tint: faces[side]["tintindex"] = 0
        if faces:
            E.append({"from": [round(off[i] + (x1,y1,z1)[i]*step, 3) for i in range(3)],
                      "to":   [round(off[i] + (x2,y2,z2)[i]*step, 3) for i in range(3)], "faces": faces})
    t = f"gta6:item/{name}"
    json.dump({"textures": {"t": t, "particle": t}, "elements": E}, open(f"{A}/models/item/{name}.json","w"), separators=(",",":"))
    json.dump({"model": {"type":"minecraft:model","model":f"gta6:item/{name}","tints":[{"type":"minecraft:custom_model_data","index":0,"default":16777215}]}},
              open(f"{A}/items/{name}.json","w"))
    return len(E)

def preview(vox, idx, pal, tint):
    out = []
    for ax, up, flip in ((0,1,False),(2,1,False),(1,2,False)):   # bok, przod(-Z), gora
        h = 0 if ax != 0 else 2
        best = {}
        for k, i in idx.items():
            p = (k[h], k[up]); d = k[ax] if ax == 1 else -k[ax]
            if p not in best or d > best[p][0]: best[p] = (d, i)
        xs=[p[0] for p in best]; ys=[p[1] for p in best]
        im = Image.new("RGB", (max(xs)-min(xs)+1, max(ys)-min(ys)+1), (90,140,200))
        for (a,b),(_,i) in best.items(): im.putpixel((a-min(xs), b-min(ys) if up==2 else max(ys)-b), tuple(map(int,pal[i])))
        out.append(im.resize((im.width*4, im.height*4), Image.NEAREST))
    return out

prev = []; info = []
for name, (file, yaw, res, paint) in MODELS.items():
    tris = load(os.path.join(SRC, file))
    tris = [(n, rot(P, [0,yaw,0], 0), uv, im) for n, P, uv, im in tris]
    allP = np.concatenate([t[1] for t in tris]); mn, mx = allP.min(0), allP.max(0)
    size = mx - mn
    step = size.max() / res
    # srodek obrotu: x/z = 8, spod modelu = y 0
    cen = (mn + mx) / 2
    unit = 47.0 / size.max()      # jednostki Minecrafta na jednostke Blockbencha (limit -16..32)
    off = np.array([8 - (cen[0]-mn[0])*unit, 0, 8 - (cen[2]-mn[2])*unit])
    parts = {name: tris}
    if name == "heli":
        isrot = lambda n: n.startswith(("rotor", "blade"))
        parts = {name: [t for t in tris if not isrot(t[0])]}
        rt = [t for t in tris if isrot(t[0])]
        hubP = np.concatenate([t[1] for t in rt]); hub = (hubP.min(0)+hubP.max(0))/2
        parts["heli_rotor"] = rt
    for part, tr in parts.items():
        lo = mn
        if part == "heli_rotor":
            unit_r = min(unit, 47.0 / np.ptp(np.concatenate([t[1] for t in tr]),axis=0).max())
            vox = voxelize(tr, lo, step); u = unit
            off_p = np.array([8 - (hub[0]-mn[0])*unit, 0, 8 - (hub[2]-mn[2])*unit])
            info.append(("rotor_hub_offset_units", float((hub[0]-cen[0])*unit), float((hub[2]-cen[2])*unit)))
        else:
            vox = voxelize(tr, lo, step); off_p = off
        idx, pal, tint = palette(vox, paint)
        n = write(part, idx, pal, tint, step*unit, off_p)
        ext = np.ptp(np.array(list(vox)),axis=0)*step*unit
        info.append((part, "elementy", n, "dl/szer/wys", [round(float(v),1) for v in ext[[2,0,1]]], "tint", len(tint)))
        if part != "heli_rotor": prev.append((part, preview(vox, idx, pal, tint)))

sheet = Image.new("RGB", (1300, 420*len(prev)), (40,40,40))
from PIL import ImageDraw
for r, (n, ims) in enumerate(prev):
    x = 0
    for im in ims:
        im.thumbnail((430,410), Image.NEAREST); sheet.paste(im, (x, r*420)); x += 435
    ImageDraw.Draw(sheet).text((5, r*420+5), n, fill=(255,255,255))
sheet.save("preview.png")

# ukrycie serc (pasek zycia rysuje plugin)
hp = f"{ROOT}/assets/minecraft/textures/gui/sprites/hud/heart"; os.makedirs(hp, exist_ok=True)
empty = Image.new("RGBA", (9,9), (0,0,0,0))
names = ["container", "container_blinking", "container_hardcore", "container_hardcore_blinking",
         "vehicle_container", "vehicle_full", "vehicle_half"]
for k in ["", "poisoned_", "withered_", "absorbing_", "frozen_"]:
    for hc in ["", "hardcore_"]:
        for s in ["full", "half", "full_blinking", "half_blinking"]:
            names.append(k + hc + s if k else hc + s)
for n in names: empty.save(f"{hp}/{n}.png")

with zipfile.ZipFile("GTA6-ResourcePack.zip", "w", zipfile.ZIP_DEFLATED) as z:
    for d, _, fs in os.walk(ROOT):
        for f in fs:
            p = os.path.join(d, f); z.write(p, os.path.relpath(p, ROOT))
for i in info: print(*i)
