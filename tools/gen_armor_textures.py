"""Generates the Divine Plates armour textures: heavy dark plate with glowing seams.

Usage: python3 tools/gen_armor_textures.py src/main/resources/assets/rangi/textures [preview.png]

Writes:
    models/armor/divine_plate_layer_1.png   64x32 helmet, chestplate (with pauldrons), boots
    models/armor/divine_plate_layer_2.png   64x32 leggings (waist and legs)
    item/divine_plate_{helmet,chestplate,leggings,boots}.png   16x16 icons
and, if a preview path is given, the layers and icons scaled up side by side.

The layers follow the game's humanoid armour layout (each box laid out top, bottom, then the
four sides): every face is a plate of dark metal, bevelled light on its upper and left edges and
dark on the others, cut by darker seams into heavy bands, studded with rivets and crossed by
thin glowing lines (the visor slit, a line down the chest, rings on arms and knees).
"""
import os
import sys

from PIL import Image

DEEP = (16, 14, 20, 255)
DARK = (30, 28, 36, 255)
METAL = (44, 41, 52, 255)
LIGHT = (66, 62, 78, 255)
EDGE = (88, 84, 102, 255)
RIVET = (104, 100, 120, 255)
GLOW = (150, 232, 255, 255)
HALO = (58, 140, 178, 255)
CLEAR = (0, 0, 0, 0)


def faces(u, v, w, h, d):
    """The faces of a box laid out at (u, v): name -> (x, y, width, height)."""
    return {
        "top": (u + d, v, w, d),
        "bottom": (u + d + w, v, w, d),
        "right": (u, v + d, d, h),
        "front": (u + d, v + d, w, h),
        "left": (u + d + w, v + d, d, h),
        "back": (u + d + w + d, v + d, w, h),
    }


def plate(img, rect, bands=(), rivets=True):
    """A plate of metal over a face: bevelled edges, darker seams at the given rows, rivets in the corners."""
    x0, y0, w, h = rect
    px = img.load()
    for y in range(h):
        for x in range(w):
            c = METAL
            if x == 0 or y == 0:
                c = LIGHT
            if x == w - 1 or y == h - 1:
                c = DARK
            px[x0 + x, y0 + y] = c
    for b in bands:
        if 0 < b < h - 1:
            for x in range(w):
                px[x0 + x, y0 + b] = DEEP
                if b + 1 < h - 1:
                    px[x0 + x, y0 + b + 1] = LIGHT
    if rivets and w >= 4 and h >= 4:
        for (x, y) in ((1, 1), (w - 2, 1), (1, h - 2), (w - 2, h - 2)):
            px[x0 + x, y0 + y] = RIVET


def glow_line(img, points):
    """A glowing line through the given pixels, its halo on the pixels beside it."""
    px = img.load()
    w, h = img.size
    for (x, y) in points:
        for (dx, dy) in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nx, ny = x + dx, y + dy
            if 0 <= nx < w and 0 <= ny < h and px[nx, ny][3] and px[nx, ny] != GLOW:
                px[nx, ny] = HALO
    for (x, y) in points:
        px[x, y] = GLOW


def layer_1():
    img = Image.new("RGBA", (64, 32), CLEAR)
    # helmet (the head box): heavy, banded, a glowing visor slit across the front
    head = faces(0, 0, 8, 8, 8)
    for name, r in head.items():
        plate(img, r, bands=(3,) if name in ("front", "back", "left", "right") else ())
    fx, fy, _, _ = head["front"]
    glow_line(img, [(fx + x, fy + 4) for x in range(1, 7)])
    glow_line(img, [(fx + 3, fy + 5), (fx + 4, fy + 5)])
    # a crest along the top
    tx, ty, _, _ = head["top"]
    glow_line(img, [(tx + 3, ty + y) for y in range(1, 7)] + [(tx + 4, ty + y) for y in range(1, 7)])
    # chestplate (the body box): three heavy bands, a glowing line down the middle, a ring at the heart
    body = faces(16, 16, 8, 12, 4)
    for name, r in body.items():
        plate(img, r, bands=(4, 8) if name in ("front", "back") else (4, 8))
    bx, by, _, _ = body["front"]
    glow_line(img, [(bx + 3, by + y) for y in range(1, 11)] + [(bx + 4, by + y) for y in range(1, 11)])
    glow_line(img, [(bx + 2, by + 2), (bx + 5, by + 2), (bx + 2, by + 3), (bx + 5, by + 3)])
    kx, ky, _, _ = body["back"]
    glow_line(img, [(kx + 3, ky + y) for y in range(2, 10, 2)] + [(kx + 4, ky + y) for y in range(2, 10, 2)])
    # arms (pauldrons and vambraces): banded, a glowing ring at the elbow
    arm = faces(40, 16, 4, 12, 4)
    for name, r in arm.items():
        plate(img, r, bands=(3, 7) if name not in ("top", "bottom") else ())
    for name in ("front", "back", "left", "right"):
        x, y, w, _ = arm[name]
        glow_line(img, [(x + i, y + 6) for i in range(w)])
    # boots (the legs box, lower part): heavy sabatons, a glowing line at the ankle
    leg = faces(0, 16, 4, 12, 4)
    for name, r in leg.items():
        x, y, w, h = r
        if name in ("top",):
            continue
        if name == "bottom":
            plate(img, r, rivets=False)
            continue
        plate(img, (x, y + 6, w, h - 6), bands=(3,))
    for name in ("front", "back", "left", "right"):
        x, y, w, h = leg[name]
        glow_line(img, [(x + i, y + 7) for i in range(w)])
    return img


def layer_2():
    img = Image.new("RGBA", (64, 32), CLEAR)
    # waist (the body box, lower part): a heavy belt plate
    body = faces(16, 16, 8, 12, 4)
    for name, r in body.items():
        x, y, w, h = r
        if name in ("front", "back", "left", "right"):
            plate(img, (x, y + 7, w, h - 7), bands=(2,))
        elif name == "bottom":
            plate(img, r, rivets=False)
    bx, by, _, _ = body["front"]
    glow_line(img, [(bx + i, by + 8) for i in range(1, 7)])
    # legs: greaves banded at the knee, a glowing ring on it
    leg = faces(0, 16, 4, 12, 4)
    for name, r in leg.items():
        if name == "bottom":
            continue
        plate(img, r, bands=(4, 8) if name not in ("top",) else ())
    for name in ("front", "left", "right"):
        x, y, w, _ = leg[name]
        glow_line(img, [(x + i, y + 5) for i in range(w)])
    return img


ICONS = {
    # '#': plate, '+': light edge, '-': dark edge, '*': glow, '.': clear
    "helmet": [
        "................",
        "......####......",
        ".....##**##.....",
        "....###**###....",
        "...+########-...",
        "...+########-...",
        "...+##----##-...",
        "...+#*****#-#...",
        "...+##----##-...",
        "...+###--###-...",
        "...+###..###-...",
        "....+##..##-....",
        "................",
        "................",
        "................",
        "................",
    ],
    "chestplate": [
        "................",
        "..+###....###-..",
        ".+####-..+####-.",
        ".+#####**#####-.",
        ".+####-**+####-.",
        "..+###-**+###-..",
        "...+##-**+##-...",
        "...+####**##-...",
        "...+##-**+##-...",
        "...+###**###-...",
        "...+##-**-##-...",
        "...+########-...",
        "....+######-....",
        "................",
        "................",
        "................",
    ],
    "leggings": [
        "................",
        "...+########-...",
        "...+***##***-...",
        "...+########-...",
        "...+###..###-...",
        "...+###..###-...",
        "...+##-..+##-...",
        "...+***..***-...",
        "...+###..###-...",
        "...+###..###-...",
        "...+##-..+##-...",
        "...+###..###-...",
        "....###..###....",
        "................",
        "................",
        "................",
    ],
    "boots": [
        "................",
        "................",
        "................",
        "................",
        "................",
        "...+##-..+##-...",
        "...+##-..+##-...",
        "...+***..***-...",
        "...+##-..+##-...",
        "..+###-..+###-..",
        "..+####..+####-.",
        "..+####..+####-.",
        "..-----..------.",
        "................",
        "................",
        "................",
    ],
}
SHADE = {"#": METAL, "+": EDGE, "-": DEEP, "*": GLOW, ".": CLEAR}


def icon(rows):
    img = Image.new("RGBA", (16, 16), CLEAR)
    px = img.load()
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            px[x, y] = SHADE[ch]
    return img


def main():
    out = sys.argv[1]
    os.makedirs(os.path.join(out, "models", "armor"), exist_ok=True)
    os.makedirs(os.path.join(out, "item"), exist_ok=True)
    l1, l2 = layer_1(), layer_2()
    l1.save(os.path.join(out, "models", "armor", "divine_plate_layer_1.png"))
    l2.save(os.path.join(out, "models", "armor", "divine_plate_layer_2.png"))
    icons = {name: icon(rows) for name, rows in ICONS.items()}
    for name, img in icons.items():
        img.save(os.path.join(out, "item", f"divine_plate_{name}.png"))
    if len(sys.argv) > 2:
        scale = 8
        sheet = Image.new("RGBA", (64 * scale * 2 + 16, 32 * scale + 16 + 16 * scale), (90, 90, 96, 255))
        sheet.paste(l1.resize((64 * scale, 32 * scale), Image.NEAREST), (0, 0))
        sheet.paste(l2.resize((64 * scale, 32 * scale), Image.NEAREST), (64 * scale + 16, 0))
        for i, img in enumerate(icons.values()):
            sheet.paste(img.resize((16 * scale, 16 * scale), Image.NEAREST), (i * (16 * scale + 16), 32 * scale + 16))
        sheet.save(sys.argv[2])


if __name__ == "__main__":
    main()
