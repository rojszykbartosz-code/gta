# Generuje resource pack z modelami aut (low-poly, malowalne) dla pluginu GTA6.
# Uruchom: python3 generate_pack.py  -> powstaje GTA6-ResourcePack.zip
import json, os, zipfile
ROOT = "resourcepack"
MD = f"{ROOT}/assets/gta6/models/item"
IT = f"{ROOT}/assets/gta6/items"
os.makedirs(MD, exist_ok=True); os.makedirs(IT, exist_ok=True)
json.dump({"pack": {"pack_format": 46, "description": "GTA 6 - auta"}}, open(f"{ROOT}/pack.mcmeta", "w"))

TEX = {"body": "minecraft:block/white_concrete", "black": "minecraft:block/black_concrete",
       "light": "minecraft:block/yellow_concrete", "red": "minecraft:block/red_concrete",
       "chrome": "minecraft:block/light_gray_concrete", "blue": "minecraft:block/blue_concrete", "particle": "minecraft:block/white_concrete"}

def box(x1, y1, z1, x2, y2, z2, tex, tint=False):
    f = {}
    for side in ("north", "east", "south", "west", "up", "down"):
        f[side] = {"texture": "#" + tex}
        if tint: f[side]["tintindex"] = 0
    return {"from": [x1, y1, z1], "to": [x2, y2, z2], "faces": f}

# id: (dlugosc, szerokosc, wys_karoserii, wys_kabiny, kabina_start, kabina_koniec, extra)
CARS = {
 "porsche":    (36, 19, 4.5, 3.5, .35, .75, ""),
 "gclass":     (34, 19, 7.0, 6.0, .12, .92, "spare"),
 "urus":       (38, 20, 6.0, 4.5, .22, .85, ""),
 "ferrari":    (38, 19, 4.0, 3.0, .38, .72, ""),
 "bugatti":    (40, 20, 4.5, 3.5, .33, .78, ""),
 "mclaren":    (38, 20, 3.8, 3.0, .38, .70, ""),
 "mustang":    (38, 19, 5.0, 3.5, .34, .74, ""),
 "bmw":        (37, 19, 5.0, 4.0, .28, .78, ""),
 "supra":      (36, 19, 4.5, 3.5, .36, .76, ""),
 "cybertruck": (42, 21, 6.0, 4.0, .10, .78, ""),
 "police":     (37, 19, 5.0, 4.0, .28, .78, "police"),
}

def save(name, elements):
    json.dump({"textures": TEX, "elements": elements}, open(f"{MD}/{name}.json", "w"))
    json.dump({"model": {"type": "minecraft:model", "model": f"gta6:item/{name}",
               "tints": [{"type": "minecraft:custom_model_data", "index": 0, "default": 16777215}]}},
              open(f"{IT}/{name}.json", "w"))

for cid, (L, W, bh, ch, f0, f1, extra) in CARS.items():
    zf, zr = 8 - L / 2, 8 + L / 2            # przod = -z (polnoc)
    xl, xr = 8 - W / 2, 8 + W / 2
    yb = 2.5; yt = yb + bh; yc = yt + ch
    cz0, cz1 = zf + L * f0, zf + L * f1
    E = []
    E.append(box(xl, yb, zf, xr, yt, zr, "body", True))                       # karoseria
    E.append(box(xl + 1.5, yt, cz0, xr - 1.5, yc - 0.8, cz1, "black"))        # szyby
    E.append(box(xl + 1.5, yc - 0.8, cz0, xr - 1.5, yc, cz1, "body", True))   # dach
    E.append(box(xl + 1, yb, zf - 0.5, xr - 1, yb + bh * 0.35, zf + 0.3, "black"))   # zderzak przod
    E.append(box(xl + 1, yb, zr - 0.3, xr - 1, yb + bh * 0.35, zr + 0.5, "black"))   # zderzak tyl
    E.append(box(8 - W * 0.28, yb + bh * 0.4, zf - 0.2, 8 + W * 0.28, yb + bh * 0.7, zf + 0.2, "black"))  # grill
    for s in (-1, 1):
        cx = 8 + s * (W / 2 - 3)
        E.append(box(cx - 1.8, yt - 2.2, zf - 0.2, cx + 1.8, yt - 0.7, zf + 0.25, "light"))  # reflektory
        E.append(box(cx - 1.8, yt - 2.2, zr - 0.25, cx + 1.8, yt - 0.9, zr + 0.2, "red"))     # tylne swiatla
        mx1, mx2 = (xl - 1.8, xl) if s < 0 else (xr, xr + 1.8)
        E.append(box(mx1, yt + 0.4, cz0 - 0.3, mx2, yt + 2.2, cz0 + 1.6, "black"))      # lusterko
        wx1, wx2 = (xl - 0.6, xl + 2.4) if s < 0 else (xr - 2.4, xr + 0.6)
        for wz in (zf + L * 0.2, zr - L * 0.2):
            E.append(box(wx1, 0, wz - 3, wx2, 6, wz + 3, "black"))
            hx1, hx2 = (wx1 - 0.2, wx1 + 0.3) if s < 0 else (wx2 - 0.3, wx2 + 0.2)
            E.append(box(hx1, 1.5, wz - 1.5, hx2, 4.5, wz + 1.5, "chrome"))                  # felga
    if extra == "spare":
        E.append(box(8 - 3, 3, zr, 8 + 3, 9.5, zr + 2.5, "black"))
    if extra == "police":
        mid = (cz0 + cz1) / 2
        E.append(box(8 - 5, yc, mid - 1.5, 8, yc + 1.3, mid + 1.5, "red"))
        E.append(box(8, yc, mid - 1.5, 8 + 5, yc + 1.3, mid + 1.5, "blue"))
    save(cid, E)
    # naklejka: pas wzdluz auta
    save(cid + "_stripe", [box(8 - 1.5, yt + 0.02, zf + 0.2, 8 + 1.5, yt + 0.12, zr - 0.2, "body", True),
                           box(8 - 1.5, yc + 0.02, cz0, 8 + 1.5, yc + 0.12, cz1, "body", True)])
    # spojler maly
    save(cid + "_spoiler_s", [box(xl + 2, yt, zr - 4, xr - 2, yt + 1.3, zr - 1, "body", True)])
    # spojler wing
    wing = [box(xl + 4, yt, zr - 3, xl + 5.5, yt + 3.5, zr - 1.5, "black"),
            box(xr - 5.5, yt, zr - 3, xr - 4, yt + 3.5, zr - 1.5, "black"),
            box(xl + 1, yt + 3.5, zr - 5, xr - 1, yt + 4.3, zr - 0.5, "body", True)]
    save(cid + "_spoiler_w", wing)

# ---- smiglowiec policyjny ----
H = [box(3.5, 4, -1, 12.5, 11, 13, "body", True), box(4, 5, -3, 12, 10, -1, "black"),
     box(6.8, 8, 13, 9.2, 10.5, 30, "body", True), box(7.6, 8, 27, 8.4, 14, 30, "body", True),
     box(8.5, 9, 27.5, 9, 13, 28.5, "black"), box(6.3, 11, 7.3, 9.7, 13, 8.7, "black")]
for sg in (-1, 1):
    H.append(box(8 + sg * 5 - 0.5, 0, 0, 8 + sg * 5 + 0.5, 1, 14, "chrome"))
    H.append(box(8 + sg * 4.2 - 0.4, 1, 3, 8 + sg * 4.2 + 0.4, 5, 4, "chrome"))
    H.append(box(8 + sg * 4.2 - 0.4, 1, 10, 8 + sg * 4.2 + 0.4, 5, 11, "chrome"))
save("heli", H)
save("heli_rotor", [box(-14, 13, 7.2, 30, 13.4, 8.8, "black"), box(7.2, 13, -14, 8.8, 13.4, 30, "black")])

with zipfile.ZipFile("GTA6-ResourcePack.zip", "w", zipfile.ZIP_DEFLATED) as z:
    for d, _, fs in os.walk(ROOT):
        for f in fs:
            p = os.path.join(d, f); z.write(p, os.path.relpath(p, ROOT))
print("OK: GTA6-ResourcePack.zip")
