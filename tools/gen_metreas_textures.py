"""Generates the Tenente sword icon (Metreas's own model and texture come from gen_metreas_model.py).

Usage: python3 tools/gen_metreas_textures.py src/main/resources/assets/rangi/textures [preview.png]

Writes:
    item/tenente.png     16x16 icon: a long dark blade with a pale edge and a glowing line down the fuller
"""
import os
import sys

from PIL import Image

CLEAR = (0, 0, 0, 0)


BLADE = [
    "...............+",
    "..............+*",
    ".............+*#",
    "............+*#.",
    "...........+*#..",
    "..........+*#...",
    ".........+*#....",
    "........+*#.....",
    ".......+*#......",
    "..ggg.+*#.......",
    "...gg+*#........",
    "....gg#.........",
    "...h.gg.........",
    "..h...g.........",
    ".p..............",
    "................",
]
SHADE = {"+": (196, 204, 214, 255), "*": (150, 232, 255, 255), "#": (40, 38, 48, 255), "g": (88, 84, 102, 255),
         "h": (26, 24, 30, 255), "p": (150, 232, 255, 255), ".": CLEAR}


def tenente():
    img = Image.new("RGBA", (16, 16), CLEAR)
    px = img.load()
    for y, row in enumerate(BLADE):
        for x, ch in enumerate(row):
            px[x, y] = SHADE[ch]
    return img


def main():
    out = sys.argv[1]
    os.makedirs(os.path.join(out, "item"), exist_ok=True)
    t = tenente()
    t.save(os.path.join(out, "item", "tenente.png"))
    if len(sys.argv) > 2:
        t.resize((128, 128), Image.NEAREST).save(sys.argv[2])


if __name__ == "__main__":
    main()
