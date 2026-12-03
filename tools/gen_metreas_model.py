"""Generates Metreas's model: the Bedrock geometry, its texture and its glow texture.

Usage: python3 tools/gen_metreas_model.py src/main/resources/assets/rangi

Writes:
    geo/metreas.geo.json              the bones and cubes (front is -z in the file, as the editor saves it)
    textures/entity/metreas.png       every face's own patch of the atlas, flat colours
    textures/entity/metreas_glow.png  what shines: her silver eyes and the line down Tenente's blade

The style is the Mistress's: a texel of about half a model pixel, flat colours with a darker lowest row, a big head
with eyes as plates of 4 by 4 texels under a thick lash that stands out of the face, hair in chunky locks, details
(buttons, lapels, cuffs) as small cubes of their own. Metreas: red hair tied high in a long tail, silver eyes, a
frown of brows over them; a long dark frock coat with a high collar and silver trim, a white cravat, a crimson
waistcoat, pale breeches and tall black boots; Tenente in her right hand, its scabbard at her left hip.
"""
import json
import math
import os
import sys

import numpy as np
from PIL import Image

CELL = .475                 # one texel, in model pixels (as the Mistress's face is built)
D = 1 / CELL                # texels per model pixel

# ------------------------------------------------------------------ palette (flat)

SKIN, SKIN_EDGE, BLUSH, LIP = (255, 242, 237), (249, 229, 221), (250, 206, 204), (168, 82, 96)
HAIR_DEEP, HAIR, HAIR_MID, HAIR_LIGHT = (186, 3, 27), (249, 8, 30), (255, 38, 47), (255, 103, 98)
COAT, COAT_EDGE = (30, 32, 48), (20, 21, 33)
TRIM, BUTTON = (172, 180, 196), (206, 212, 222)
FACING = (60, 22, 34)
WAISTCOAT, WAISTCOAT_EDGE = (132, 14, 30), (96, 10, 24)
LINEN, LINEN_EDGE = (246, 244, 242), (216, 212, 208)
BREECHES, BREECHES_EDGE = (228, 220, 202), (200, 190, 170)
BOOT, BOOT_LIGHT, SOLE = (26, 24, 30), (50, 46, 58), (60, 40, 34)
GLOVE, GLOVE_EDGE = (34, 30, 34), (22, 20, 24)
LEATHER = (58, 36, 30)
STEEL, STEEL_EDGE, FULLER = (46, 44, 56), (200, 208, 220), (150, 232, 255)
LASH, LASH_TOP = (27, 28, 43), (52, 50, 72)
WHITE, SCLERA = (255, 255, 255), (240, 238, 246)
SILVER = [(34, 38, 54), (84, 94, 116), (138, 150, 172), (186, 196, 214), (226, 232, 244)]

# ------------------------------------------------------------------ painting


def flat(colour, edge=None, top=None):
    """One colour; the lowest row (and the top row, if given) another."""
    def paint(face, w, h):
        a = np.zeros((h, w, 4))
        a[..., :3] = colour
        a[..., 3] = 255
        if edge is not None and face not in ("up", "down") and h > 1:
            a[-1, :, :3] = edge
        if top is not None and face not in ("up", "down"):
            a[0, :, :3] = top
        return a, None
    return paint


def faces(default, **by_face):
    def paint(face, w, h):
        return (by_face.get(face) or default)(face, w, h)
    return paint


def trimmed(colour, trim, edge=None, rows=(-1,), cols=()):
    """A colour with silver trim along some rows and columns of its sides."""
    def paint(face, w, h):
        a, _ = flat(colour, edge)(face, w, h)
        if face not in ("up", "down"):
            for r in rows:
                a[r, :, :3] = trim
            for c in cols:
                a[:, c, :3] = trim
        return a, None
    return paint


def picture(rows, glow=None):
    """A face painted texel by texel (rows as seen, top first); the other faces take the first row's colour."""
    def paint(face, w, h):
        a = np.zeros((h, w, 4))
        g = np.zeros((h, w, 4))
        if face == "north":
            for y in range(h):
                for x in range(w):
                    a[y, x, :3] = rows[min(y, len(rows) - 1)][min(x, len(rows[0]) - 1)]
                    if glow is not None:
                        k = glow[min(y, len(glow) - 1)][min(x, len(glow[0]) - 1)]
                        g[y, x, :3] = np.array(a[y, x, :3]) * k
                        g[y, x, 3] = 255 if k > 0 else 0
        else:
            a[..., :3] = rows[0][0]
        a[..., 3] = 255
        return a, (g if glow is not None and face == "north" else None)
    return paint


def hair_lock(tone):
    """A lock: its tone, the shine along the top, the shadow along the bottom."""
    light = {HAIR: HAIR_MID, HAIR_MID: HAIR_LIGHT, HAIR_DEEP: HAIR}[tone]
    def paint(face, w, h):
        a, _ = flat(tone, HAIR_DEEP, light)(face, w, h)
        if h >= 4 and face not in ("up", "down"):
            a[h // 3, :max(1, w - 1), :3] = light
        # A restrained red fill keeps the cel colours legible on shaded faces.
        g = a.copy()
        g[..., :3] *= (0.24, 0.12, 0.12)
        return a, g
    return paint


# ------------------------------------------------------------------ the model

bones = []
cubes = {}


def bone(name, parent, pivot, rotation=None):
    b = {"name": name, "pivot": [round(v, 4) for v in pivot]}
    if parent:
        b["parent"] = parent
    if rotation:
        b["rotation"] = rotation
    bones.append(b)
    cubes[name] = []
    return name


def cube(owner, lo, hi, paint, rotation=None, pivot=None, skip=(), texels=None):
    """A cube between two corners (file coordinates, front -z). texels: a fixed (w, h) for its front face."""
    origin = [min(lo[k], hi[k]) for k in range(3)]
    size = [abs(hi[k] - lo[k]) for k in range(3)]
    c = {"origin": [round(v, 4) for v in origin], "size": [round(v, 4) for v in size], "paint": paint,
         "skip": set(skip), "texels": texels}
    if rotation:
        c["rotation"] = rotation
        c["pivot"] = [round(v, 4) for v in (pivot or [origin[k] + size[k] / 2 for k in range(3)])]
    cubes[owner].append(c)


def box(owner, centre, size, paint, **kw):
    lo = [centre[k] - size[k] / 2 for k in range(3)]
    hi = [centre[k] + size[k] / 2 for k in range(3)]
    cube(owner, lo, hi, paint, **kw)


# ---- legs: pale breeches, tall black boots with a turned-down top

HIP, KNEE = 19.0, 9.6
body = bone("body", None, [0, HIP, 0])
for side, s in (("right", -1), ("left", 1)):
    x = 1.75 * s
    thigh = bone(f"{side}_leg", "body", [x, HIP, 0])
    box(thigh, [x, (HIP + 14.6) / 2, 0], [3.35, HIP - 14.6, 3.35], flat(BREECHES, BREECHES_EDGE))
    box(thigh, [x, (14.7 + KNEE) / 2, 0], [2.95, 14.7 - KNEE, 3.0], flat(BREECHES, BREECHES_EDGE))
    shin = bone(f"{side}_shin", thigh, [x, KNEE, 0])
    box(shin, [x, (4.4 + KNEE) / 2, 0.1], [3.15, KNEE - 4.4, 3.2], flat(BOOT, BOOT))
    box(shin, [x, 2.7, 0], [2.7, 3.6, 2.8], flat(BOOT, BOOT))
    box(shin, [x, KNEE + 0.1, 0], [3.45, 1.45, 3.55], flat(BOOT_LIGHT, BOOT, BOOT_LIGHT))            # the turned top
    box(shin, [x, 0.8, -0.55], [3.05, 1.6, 4.15], faces(flat(BOOT, BOOT), up=flat(BOOT_LIGHT)))      # the foot
    box(shin, [x, 0.25, 0.4], [2.9, 0.64, 2.6], flat(SOLE))                                         # the heel

# ---- the trunk

box(body, [0, 18.6, 0], [6.6, 2.8, 3.4], flat(BREECHES, BREECHES_EDGE))
box(body, [0, 19.75, 0], [6.8, 0.7, 3.6], flat(LEATHER))                                             # the belt
box(body, [0, 19.75, -1.85], [1.2, 0.8, 0.25], flat(BUTTON))                                          # its buckle

chest = bone("chest", body, [0, 20.2, 0])
# the waistcoat where the coat opens, the coat over the ribs and shoulders, the bust
box(chest, [0, 21.3, 0], [6.0, 2.2, 3.3], faces(flat(COAT, COAT_EDGE), north=flat(WAISTCOAT, WAISTCOAT_EDGE)))
box(chest, [0, 25.0, 0], [6.8, 5.2, 3.6], flat(COAT, COAT_EDGE))
box(chest, [0, 23.65, -1.94], [2.65, 3.3, 0.46], flat(WAISTCOAT, WAISTCOAT_EDGE))
for s in (-1, 1):
    box(chest, [2.05 * s, 24.3, -1.98], [1.95, 3.65, 0.62], flat(COAT, COAT_EDGE),
        rotation=[0, 0, -6 * s])
box(chest, [0, 27.9, 0], [7.6, 1.4, 3.8], flat(COAT, COAT_EDGE))
# the lapels turned back from the collar, silver at their edge
for s in (-1, 1):
    box(chest, [1.6 * s, 26.4, -2.0], [1.5, 2.6, 0.4], trimmed(FACING, TRIM, cols=(0,) if s > 0 else (-1,)),
        rotation=[0, 0, 22 * s])
# two rows of buttons closing the coat over the bust and below it
for s in (-1, 1):
    for y in (21.6, 23.4, 24.9):
        box(chest, [1.35 * s, y, -2.45 if y > 23 else -1.75], [0.55, 0.55, 0.3], flat(BUTTON))
# Slanted pocket flaps frame the fitted waist below the double breast.
for s in (-1, 1):
    box(chest, [2.15 * s, 21.7, -1.78], [1.55, 0.48, 0.24],
        trimmed(FACING, TRIM), rotation=[0, 0, 10 * s])
# A split silver diamond clasps the cravat, echoing the blade's pale edge.
box(chest, [0, 26.75, -2.56], [0.98, 0.98, 0.28], flat(TRIM), rotation=[0, 0, 45])
box(chest, [0, 26.75, -2.74], [0.59, 0.59, 0.16], flat(HAIR_MID), rotation=[0, 0, 45])
# the cravat and its fall of lace
box(chest, [0, 27.2, -2.05], [2.0, 2.4, 0.6], flat(LINEN, LINEN_EDGE))
box(chest, [0, 25.6, -2.55], [1.6, 1.6, 0.5], flat(LINEN, LINEN_EDGE))
box(chest, [0, 24.6, -2.65], [1.1, 0.9, 0.4], flat(LINEN_EDGE))
neck = bone("neck", chest, [0, 28.6, 0])
box(neck, [0, 29.45, 0], [2.35, 2.4, 2.35], flat(SKIN, SKIN_EDGE))
# the high collar standing behind and beside the neck
box(chest, [0, 29.6, 1.55], [4.8, 3.2, 0.6], faces(trimmed(COAT, TRIM, rows=(0,)), north=flat(FACING)), rotation=[-12, 0, 0],
    pivot=[0, 28.4, 1.55])
for s in (-1, 1):
    box(chest, [2.25 * s, 29.4, 0.0], [0.55, 2.6, 3.0], trimmed(COAT, TRIM, rows=(0,)), rotation=[0, 0, -8 * s],
        pivot=[2.25 * s, 28.4, 0])

# ---- the coat's skirts: to below the knee, open in front, the back split

skirt = trimmed(COAT, TRIM, COAT_EDGE)
for side, s in (("right", -1), ("left", 1)):
    back = bone(f"coat_back_{side}", body, [1.7 * s, 20.2, 1.9], [-5, 0, 0])
    cube(back, [0.05 * s, 14.1, 1.75], [3.75 * s, 20.6, 2.3], flat(COAT))
    hem = bone(f"coat_hem_{side}", back, [1.9 * s, 14.2, 2.0], [-4, 0, -2 * s])
    cube(hem, [0.24 * s, 7.6, 1.78], [3.69 * s, 14.3, 2.28], skirt)
    flank = bone(f"coat_side_{side}", body, [3.55 * s, 20.2, 0], [0, 0, -4 * s])
    cube(flank, [3.35 * s, 10.7, -1.6], [3.85 * s, 20.6, 1.8], skirt)
    front = bone(f"coat_front_{side}", body, [2.6 * s, 20.2, -1.9], [4, 0, -6 * s])
    cube(front, [1.95 * s, 12.4, -2.35], [3.6 * s, 20.6, -1.85], faces(skirt, south=flat(FACING)))

# ---- the scabbard at her left hip
scabbard = bone("scabbard", body, [4.2, 18.6, -0.8], [-62, 0, 6])
cube(scabbard, [3.8, 18.0, -2.6], [4.75, 19.3, 13.2], trimmed(LEATHER, TRIM, rows=(1,)))
cube(scabbard, [3.7, 17.9, -3.1], [4.85, 19.4, -2.4], flat(TRIM))
cube(scabbard, [3.85, 18.05, 12.6], [4.7, 19.25, 13.5], flat(TRIM))

# ---- arms: coat sleeves, turned-back cuffs, lace, black gloves

SHOULDER, ELBOW, WRIST = 28.2, 23.4, 18.3
for side, s in (("right", -1), ("left", 1)):
    x = 4.3 * s
    upper = bone(f"{side}_arm", chest, [x, SHOULDER, 0])
    box(upper, [x, (ELBOW + SHOULDER) / 2, 0], [2.6, SHOULDER - ELBOW + 0.2, 2.6], flat(COAT, COAT_EDGE))
    box(upper, [x + 0.1 * s, SHOULDER - 0.35, 0], [2.9, 1.55, 3.1], flat(COAT, COAT_EDGE), rotation=[0, 0, -9 * s])                # shoulder
    lower = bone(f"{side}_forearm", upper, [x, ELBOW, 0])
    box(lower, [x, (WRIST + ELBOW) / 2 + 0.6, 0], [2.4, ELBOW - WRIST - 1.0, 2.4], flat(COAT, COAT_EDGE))
    box(lower, [x, WRIST + 0.95, 0], [3.3, 1.5, 3.3], trimmed(FACING, TRIM, rows=(0,)))                    # cuff
    box(lower, [x, WRIST - 0.2, 0], [2.7, 0.9, 2.7], flat(LINEN, LINEN_EDGE))                              # lace
    hand = bone(f"{side}_hand", lower, [x, WRIST - 0.5, 0])
    box(hand, [x, WRIST - 1.8, 0], [2.1, 2.4, 2.2], flat(GLOVE, GLOVE_EDGE))
    box(hand, [x - 1.1 * s, WRIST - 1.3, -0.5], [0.6, 1.2, 1.0], flat(GLOVE, GLOVE_EDGE))                  # thumb

# ---- Tenente, in the right hand (pointing forward with the arm hanging, as items are held)

GX, GY = -4.3, WRIST - 1.9
tenente = bone("tenente", "right_hand", [GX, GY, 0])


def blade(face, w, h):
    a = np.zeros((h, w, 4))
    a[..., :3] = STEEL
    a[..., 3] = 255
    if face in ("east", "west"):
        g = np.zeros((h, w, 4))
        a[0, :, :3] = STEEL_EDGE
        a[-1, :, :3] = STEEL_EDGE
        mid = h // 2
        a[mid, 1:w - 3, :3] = FULLER
        g[mid, 1:w - 3, :3] = FULLER
        g[mid, 1:w - 3, 3] = 255
        return a, g
    a[..., :3] = STEEL_EDGE
    return a, None


box(tenente, [GX, GY, 0.1], [0.75, 0.75, 3.0], flat(LEATHER))                       # grip
box(tenente, [GX, GY, 1.95], [1.1, 1.1, 1.0], flat(BUTTON))                         # pommel
box(tenente, [GX, GY, -1.65], [0.8, 4.0, 0.6], flat(TRIM, None, BUTTON))           # guard
box(tenente, [GX, GY, -10.6], [0.38, 1.6, 17.3], blade)                            # blade
box(tenente, [GX, GY, -19.7], [0.3, 0.9, 1.0], flat(STEEL_EDGE))                   # point

# ---- the head: the face, her eyes under a frown, red hair tied back in a long tail

HEAD_Y, HEAD = 30.55, 6.65
FRONT = -HEAD / 2
head = bone("head", neck, [0, HEAD_Y, 0])
TOP = HEAD_Y + HEAD


def face_skin(face, w, h):
    a, _ = flat(SKIN, SKIN_EDGE)(face, w, h)
    if face == "north":
        # a little blush under each eye (rows from the top; the face is 14 texels square)
        for x in (1, 2, 11, 12):
            a[9, x, :3] = BLUSH
    return a, None


box(head, [0, HEAD_Y + HEAD / 2, 0], [HEAD, HEAD, HEAD], face_skin, texels=(14, 14))

EYE_X, EYE_BOTTOM = 1.95, HEAD_Y + 3 * CELL
EYE = 4 * CELL
for side, s in (("right", -1), ("left", 1)):
    d, k, m, b, l = SILVER
    pupil = (28, 30, 40)
    # the eye as seen: the catchlight high on the light side, the iris brightening to the bottom
    light_left = s < 0
    rows = [[d, d, d, d],
            [k, WHITE, pupil, k] if light_left else [k, pupil, WHITE, k],
            [m, pupil, pupil, m],
            [b, l, b, b] if light_left else [b, b, l, b]]
    glow = [[.05] * 4, [.2, 1, .05, .2] if light_left else [.2, .05, 1, .2], [.2, .05, .05, .2], [.22, .5, .22, .22]]
    eye = bone(f"{side}_eye", head, [EYE_X * s, EYE_BOTTOM + EYE / 2, FRONT])
    cube(eye, [EYE_X * s - EYE / 2, EYE_BOTTOM, FRONT - 0.12], [EYE_X * s + EYE / 2, EYE_BOTTOM + EYE, FRONT - 0.02],
         picture(rows, glow), texels=(4, 4))
    # the lash: thick, standing out of the face, its outer end swept up; tilted down to the nose (the frown)
    lash = bone(f"{side}_lash", head, [EYE_X * s, EYE_BOTTOM + EYE, FRONT], [0, 0, -10 * s])
    cube(lash, [EYE_X * s - EYE / 2 - 0.05, EYE_BOTTOM + EYE - CELL / 2, FRONT - 0.7],
         [EYE_X * s + EYE / 2 + 0.05, EYE_BOTTOM + EYE + CELL * 1.5, FRONT + 0.25], flat(LASH, None, LASH_TOP))
    cube(lash, [EYE_X * s + (EYE / 2) * s, EYE_BOTTOM + EYE, FRONT - 0.55],
         [EYE_X * s + (EYE / 2 + 0.75) * s, EYE_BOTTOM + EYE + CELL * 1.5, FRONT + 0.25], flat(LASH, None, LASH_TOP),
         rotation=[0, 0, -14 * s], pivot=[EYE_X * s + (EYE / 2) * s, EYE_BOTTOM + EYE, FRONT])
    # the brow over it, red, drawn down to the nose
    brow = bone(f"{side}_brow", head, [EYE_X * s, EYE_BOTTOM + EYE + 2.0 * CELL, FRONT], [0, 0, -18 * s])
    cube(brow, [EYE_X * s - 1.05, EYE_BOTTOM + EYE + 1.75 * CELL, FRONT - 0.45],
         [EYE_X * s + 1.05, EYE_BOTTOM + EYE + 2.45 * CELL, FRONT + 0.1], flat(HAIR, None, HAIR_MID))
# the mouth: a short firm line
mouth = bone("mouth", head, [0, HEAD_Y + 1.5 * CELL, FRONT])
cube(mouth, [-CELL * 1.5, HEAD_Y + 1.6 * CELL, FRONT - 0.09], [CELL * 1.5, HEAD_Y + 2.1 * CELL, FRONT - 0.01],
     flat(LIP), texels=(3, 1))

opened = bone("mouth_open", head, [0, HEAD_Y + 1.5 * CELL, FRONT])
cube(opened, [-CELL * 1.3, HEAD_Y + 1.1 * CELL, FRONT - 0.1],
     [CELL * 1.3, HEAD_Y + 2.15 * CELL, FRONT - 0.02],
     picture([[LIP, (83, 34, 48), LIP], [LIP, (120, 53, 64), LIP]]), texels=(3, 2))

# hair: the cap over the crown, the back and the sides; locks framing the face; bangs that stop above the lash
BANGS_ABOVE = EYE_BOTTOM + EYE + 3.0 * CELL
cube(head, [-3.75, TOP - 3.6, -3.6], [3.75, TOP + 0.55, 3.75], hair_lock(HAIR), skip=("down",))
cube(head, [-3.69, HEAD_Y + 0.4, 3.2], [3.69, TOP - 3.4, 3.8], hair_lock(HAIR))
for s in (-1, 1):
    cube(head, [3.3 * s, HEAD_Y + 0.6, -3.2], [3.85 * s, TOP - 3.4, 3.3], hair_lock(HAIR_MID))
    # the locks framing the face, down past the jaw
    cube(head, [3.0 * s, HEAD_Y + 0.2, -3.8], [3.85 * s, TOP - 1.6, -3.1], hair_lock(HAIR), rotation=[0, 0, 5 * s],
         pivot=[3.4 * s, TOP - 1.6, -3.5])
    cube(head, [3.35 * s, HEAD_Y - 0.6, -2.8], [4.1 * s, TOP - 2.6, -0.6], hair_lock(HAIR_DEEP), rotation=[0, 0, 8 * s],
         pivot=[3.7 * s, TOP - 2.6, -1.7])
# the bangs, lock by lock across the brow, of different lengths and leans
for x0, x1, bottom, lean, tone in ((-2.6, -1.1, BANGS_ABOVE + 0.1, -6, HAIR_MID), (-1.3, 0.2, BANGS_ABOVE - 0.35, 4, HAIR),
                                   (0.0, 1.5, BANGS_ABOVE + 0.25, -5, HAIR_MID), (1.3, 2.7, BANGS_ABOVE, 7, HAIR)):
    cube(head, [x0, bottom, -3.95 - 0.055 * x0], [x1, TOP + 0.2, -3.3], hair_lock(tone), rotation=[0, 0, lean], pivot=[(x0 + x1) / 2, TOP, -3.6])
# A tapered forelock breaks the straight fringe and leaves the silver eyes clear.
forelock = bone("forelock", head, [-0.6, TOP + 0.25, -4.04], [0, 0, -14])
cube(forelock, [-1.2, BANGS_ABOVE - 0.5, -4.24], [0.12, TOP + 0.3, -3.82], hair_lock(HAIR_MID))
cube(forelock, [-1.0, BANGS_ABOVE - 1.08, -4.18], [-0.25, BANGS_ABOVE - 0.45, -3.87], hair_lock(HAIR))
# a few locks on the crown, for volume
for x, z, lean, tone in ((-2.0, -1.5, (8, 0, 14), HAIR_MID), (1.8, -1.0, (6, 0, -12), HAIR), (0.0, 1.2, (-10, 0, 4), HAIR_MID)):
    box(head, [x, TOP + 0.6, z], [3.0, 1.0, 3.2], hair_lock(tone), rotation=list(lean))

# the tail: tied high at the back of the crown, in three chunky links so it can swing
tie = bone("hair_tie", head, [0, TOP - 1.0, 3.9], [-24, 0, 0])
box(tie, [0, TOP - 1.0, 4.1], [1.9, 1.3, 1.2], flat(WAISTCOAT, WAISTCOAT_EDGE))
y0, z0, prev = TOP - 1.6, 4.4, tie
for k, (length, wide, deep, lean, tone) in enumerate(((5.2, 2.9, 2.2, 14, HAIR), (5.0, 2.5, 1.9, 6, HAIR_MID), (4.6, 1.9, 1.5, 3, HAIR))):
    link = bone(f"hair_tail_{k}", prev, [0, y0, z0], [lean, 0, 0])
    cube(link, [-wide / 2, y0 - length, z0 - deep / 2], [wide / 2, y0 + 0.3, z0 + deep / 2], hair_lock(tone))
    prev, y0 = link, y0 - length
box(prev, [0, y0 - 0.5, z0], [1.0, 1.2, 1.0], hair_lock(HAIR_DEEP))

# ------------------------------------------------------------------ atlas, write out

FACE_DIMS = {"north": (0, 1), "south": (0, 1), "east": (2, 1), "west": (2, 1), "up": (0, 2), "down": (0, 2)}


# Keep the eyes, lashes, locks and their hinges in the same frame as the face.
def scale_head(point):
    return [round(point[0] * 1.08, 4), round(HEAD_Y + (point[1] - HEAD_Y) * 1.08, 4),
            round(point[2] * 1.08, 4)]


head_bones = {head}
for b in bones:
    if b.get("parent") in head_bones:
        head_bones.add(b["name"])
    if b["name"] in head_bones:
        b["pivot"] = scale_head(b["pivot"])
        for c in cubes[b["name"]]:
            c["origin"] = scale_head(c["origin"])
            c["size"] = [round(v * 1.08, 4) for v in c["size"]]
            if "pivot" in c:
                c["pivot"] = scale_head(c["pivot"])


def write(out):
    faces_ = []
    for name in cubes:
        for c in cubes[name]:
            for face, (i, j) in FACE_DIMS.items():
                if face in c["skip"]:
                    continue
                if c["texels"] and face == "north":
                    w, h = c["texels"]
                else:
                    w = max(1, int(round(c["size"][i] * D)))
                    h = max(1, int(round(c["size"][j] * D)))
                faces_.append((c, face, w, h))
    W = 256
    order = sorted(range(len(faces_)), key=lambda k: -faces_[k][3])
    x = y = shelf = 0
    spot = {}
    for k in order:
        _, _, w, h = faces_[k]
        if x + w > W:
            x, y, shelf = 0, y + shelf, 0
        spot[k] = (x, y)
        x += w
        shelf = max(shelf, h)
    H = 1 << int(math.ceil(math.log2(y + shelf)))
    tex = np.zeros((H, W, 4))
    glow = np.zeros((H, W, 4))
    for k, (c, face, w, h) in enumerate(faces_):
        px, py = spot[k]
        a, g = c["paint"](face, w, h)
        tex[py:py + h, px:px + w] = a[:h, :w]
        if g is not None:
            glow[py:py + h, px:px + w] = g[:h, :w]
        c.setdefault("uv", {})[face] = {"uv": [px, py], "uv_size": [w, h]}
    geo_bones = []
    for b in bones:
        b = dict(b)
        cs = []
        for c in cubes[b["name"]]:
            oc = {"origin": c["origin"], "size": c["size"], "uv": c["uv"]}
            if "rotation" in c:
                oc["pivot"] = c["pivot"]
                oc["rotation"] = c["rotation"]
            cs.append(oc)
        if cs:
            b["cubes"] = cs
        geo_bones.append(b)
    geo = {"format_version": "1.12.0", "minecraft:geometry": [{
        "description": {"identifier": "geometry.metreas", "texture_width": W, "texture_height": H,
                        "visible_bounds_width": 3, "visible_bounds_height": 3.5, "visible_bounds_offset": [0, 1.2, 0]},
        "bones": geo_bones}]}
    os.makedirs(os.path.join(out, "geo"), exist_ok=True)
    os.makedirs(os.path.join(out, "textures", "entity"), exist_ok=True)
    with open(os.path.join(out, "geo", "metreas.geo.json"), "w") as f:
        json.dump(geo, f, indent=1)
    Image.fromarray(np.clip(tex, 0, 255).astype(np.uint8)).save(os.path.join(out, "textures", "entity", "metreas.png"))
    Image.fromarray(np.clip(glow, 0, 255).astype(np.uint8)).save(os.path.join(out, "textures", "entity", "metreas_glow.png"))
    print(f"{len(bones)} bones, {sum(len(v) for v in cubes.values())} cubes, atlas {W}x{H}")


if __name__ == "__main__":
    write(sys.argv[1])
