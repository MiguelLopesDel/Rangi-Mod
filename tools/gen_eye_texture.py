"""Generates the Cosmic Eye textures (2048x2048 RGBA atlases).

Usage:
    python3 tools/gen_eye_texture.py src/main/resources/assets/rangi/textures/entity

Writes two files with the same layout:
    cosmic_eye.png       base layers, alpha blended
    cosmic_eye_glow.png  bloom layers, drawn additively on top

Atlas layout (pixels x, y, w, h) - keep in sync with CosmicEyeRenderer:
    runes     0,    0, 1024, 1024   rotating rune circle
    tear   1024,    0, 1024,  512   jagged lens of space
    slit   1024,  512, 1024,  512   closed eyelid: glowing curved slit
    eye       0, 1024, 1024,  512   dark almond with veins and rim
    warp      0, 1536, 1024,  512   warp-speed streaks (animated over the tear)
    iris   1024, 1024,  512,  512
    pupil  1536, 1024,  128,  512   vertical slit pupil
    sparks 1024, 1536, 1024,  512   green/purple twinkling star sparkles
"""
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

rng = np.random.default_rng(7)
TOXIC = np.array([70, 255, 40.0])
CYAN = np.array([20, 170, 255.0])
MINT = np.array([130, 255, 210.0])
WHITE = np.array([235, 255, 250.0])
# Neon purple: the purple counterpart of TOXIC (same saturation, used the same way)
PURPLE = np.array([170, 40, 255.0])
PURPLE_CORE = np.array([225, 150, 255.0])


# ---------------------------------------------------------------- helpers

def noise(w, h, octaves=6, seed=0, base=4):
    r = np.random.default_rng(seed)
    out = np.zeros((h, w))
    for o in range(octaves):
        s = base * 2 ** o
        g = r.random((s + 1, s + 1))
        img = Image.fromarray((g * 255).astype(np.uint8)).resize((w, h), Image.BICUBIC)
        out += np.asarray(img, dtype=float) / 255.0 / (1.8 ** o)
    return (out - out.min()) / (out.max() - out.min())


def blur(arr, radius):
    """Gaussian blur of a float HxW or HxWx3 array (0..255 range kept)."""
    if arr.ndim == 2:
        img = Image.fromarray(np.clip(arr * 255 if arr.max() <= 1.0 else arr, 0, 255).astype(np.uint8))
        out = np.asarray(img.filter(ImageFilter.GaussianBlur(radius)), dtype=float)
        return out / 255.0 if arr.max() <= 1.0 else out
    chans = [np.asarray(Image.fromarray(np.clip(arr[..., c], 0, 255).astype(np.uint8))
                        .filter(ImageFilter.GaussianBlur(radius)), dtype=float) for c in range(3)]
    return np.dstack(chans)


class Layer:
    """Premultiplied-free RGBA float canvas with an "over" operator."""

    def __init__(self, w, h):
        self.w, self.h = w, h
        self.rgb = np.zeros((h, w, 3))
        self.a = np.zeros((h, w))

    def over(self, rgb, a):
        a = np.clip(a, 0, 1)
        rgb = np.broadcast_to(rgb, self.rgb.shape)
        out_a = a + self.a * (1 - a)
        safe = np.where(out_a > 1e-6, out_a, 1)
        self.rgb = (rgb * a[..., None] + self.rgb * self.a[..., None] * (1 - a[..., None])) / safe[..., None]
        self.a = out_a

    def add_light(self, rgb, strength):
        """Adds emitted light: brightens colour and makes it visible on transparent pixels."""
        strength = np.clip(strength, 0, None)
        self.rgb = self.rgb * self.a[..., None] + rgb * strength[..., None]
        self.a = np.clip(self.a + strength, 0, 1)
        safe = np.where(self.a > 1e-6, self.a, 1)
        self.rgb = self.rgb / safe[..., None]

    def bloom(self, radius, gain, threshold=170):
        lum = self.rgb.mean(axis=2) * self.a
        bright = self.rgb * (self.a * (lum > threshold))[..., None]
        glow = blur(bright, radius) / 255.0
        self.add_light(glow * 255, glow.max(axis=2) * gain)

    def image(self):
        arr = np.dstack([np.clip(self.rgb, 0, 255), np.clip(self.a * window(self.w, self.h), 0, 1) * 255]).astype(np.uint8)
        return Image.fromarray(arr, "RGBA")


def window(w, h, margin=0.05):
    """Fades to zero near the borders so quads never show a rectangular edge."""
    y, x = np.mgrid[0:h, 0:w]
    fx = np.clip(np.minimum(x, w - 1 - x) / (w * margin), 0, 1)
    fy = np.clip(np.minimum(y, h - 1 - y) / (h * margin), 0, 1)
    return (fx * fy) ** 0.5


def lines_mask(w, h, segments, width=1):
    """Draws polylines (list of (points, intensity)) into a float mask."""
    img = Image.new("L", (w, h), 0)
    d = ImageDraw.Draw(img)
    for pts, inten in segments:
        d.line(pts, fill=int(255 * inten), width=width)
    return np.asarray(img, dtype=float) / 255.0


def lightning(start, angle, length, steps, jitter, branch=0.0):
    pts = [start]
    x, y = start
    seg = length / steps
    for _ in range(steps):
        angle += rng.normal(0, jitter)
        x += seg * math.cos(angle)
        y += seg * math.sin(angle)
        pts.append((x, y))
    return pts


def lens_metric(w, h, sx, sy, power, jag_amp, seed):
    y, x = np.mgrid[0:h, 0:w]
    u = (x - w / 2) / (w / 2 * sx)
    v = (y - h / 2) / (h / 2 * sy)
    ang = np.arctan2((y - h / 2) * 2, x - w / 2)
    jag = noise(w, h, seed=seed, base=6)
    m = np.abs(v) / np.clip(1 - u ** 2, 1e-4, None) ** power
    m += jag_amp * ((jag - 0.5) * 1.0 + 0.35 * np.sin(ang * 53) * jag + 0.25 * np.sin(ang * 17 + 2))
    return m, u, v, ang


# ---------------------------------------------------------------- layers

def runes():
    s = 1024
    c = s / 2
    img = Image.new("L", (s, s), 0)
    d = ImageDraw.Draw(img)
    for rad, w in ((500, 6), (484, 2), (420, 2), (404, 6), (330, 2), (318, 4)):
        d.ellipse([c - rad, c - rad, c + rad, c + rad], outline=255, width=w)
    for k in range(180):  # tick marks
        a = k / 180 * math.tau
        r1, r2 = (404, 394) if k % 5 else (404, 384)
        d.line([(c + r1 * math.cos(a), c + r1 * math.sin(a)), (c + r2 * math.cos(a), c + r2 * math.sin(a))], fill=200, width=2)
    for ring_r, count, size in ((452, 56, 15), (362, 40, 12)):
        for k in range(count):
            a = k / count * math.tau
            gx, gy = c + ring_r * math.cos(a), c + ring_r * math.sin(a)
            for _ in range(rng.integers(2, 4)):
                pts = [(gx + rng.integers(-size, size + 1), gy + rng.integers(-size, size + 1)) for _ in range(rng.integers(2, 5))]
                d.line(pts, fill=255, width=3)
            if rng.random() < 0.3:
                d.ellipse([gx - 4, gy - 4, gx + 4, gy + 4], outline=255, width=2)
    for k in range(6):  # arc segments between rings
        a0 = rng.random() * 360
        d.arc([c - 290, c - 290, c + 290, c + 290], a0, a0 + 25 + rng.random() * 30, fill=180, width=3)
    m = np.asarray(img, dtype=float) / 255.0
    # inner band (rings at 330/318 and the 362 glyph ring) becomes neon purple
    yy, xx = np.mgrid[0:s, 0:s]
    rr = np.hypot(xx - c, yy - c)
    inner = (rr < 385).astype(float)
    layer = Layer(s, s)
    layer.over(0.55 * TOXIC + 0.45 * MINT, m * (1 - inner))
    layer.over(PURPLE * 0.8 + PURPLE_CORE * 0.2, m * inner)
    layer.bloom(10, 1.2, threshold=60)
    layer.bloom(28, 0.6, threshold=60)
    return layer


def tear():
    w, h = 1024, 512
    m, u, v, ang = lens_metric(w, h, 0.90, 0.78, 0.55, 0.22, seed=3)
    y, x = np.mgrid[0:h, 0:w]
    rad = np.hypot(u, v * 0.55)
    body = np.clip((1 - m) / 0.02, 0, 1)

    space = Layer(w, h)
    rgb = np.zeros((h, w, 3)) + np.array([3, 8, 18.0])
    neb1 = noise(w, h, seed=11) ** 2.2
    neb2 = noise(w, h, seed=12) ** 2.6
    rgb += neb1[..., None] * np.array([0, 110, 95.0]) + neb2[..., None] * np.array([20, 70, 190.0])
    core = np.exp(-rad / 0.09)
    rgb += core[..., None] * np.array([120, 255, 220.0]) * 0.55
    space.over(rgb, body)
    # dense star field with tiny glows
    stars = np.zeros((h, w))
    idx = rng.random((h, w))
    stars[idx > 0.988] = rng.random((idx > 0.988).sum()) * 0.8 + 0.2
    star_glow = blur(stars, 1.2) * 2.5 + stars
    space.add_light(WHITE, np.clip(star_glow, 0, 1) * body)
    # warp streaks
    segs = []
    for _ in range(2200):
        a = rng.random() * math.tau
        r0 = rng.random() ** 0.7 * 0.95
        ln = 0.04 + r0 * 0.25 * rng.random()
        p0 = (w / 2 + math.cos(a) * r0 * w / 2, h / 2 + math.sin(a) * r0 * h / 2 * 1.0)
        p1 = (w / 2 + math.cos(a) * (r0 + ln) * w / 2, h / 2 + math.sin(a) * (r0 + ln) * h / 2 * 1.0)
        segs.append(([p0, p1], 0.25 + 0.75 * r0))
    streaks = lines_mask(w, h, segs, width=1) * body
    space.add_light(0.75 * MINT + 0.25 * CYAN, streaks * 0.45)
    # electric veins hugging the inner edge
    veins = []
    for _ in range(26):
        a = rng.random() * math.tau
        sx = w / 2 + math.cos(a) * w * 0.40
        sy = h / 2 + math.sin(a) * h * 0.30
        veins.append((lightning((sx, sy), a + math.pi + rng.normal(0, 0.8), 60 + rng.random() * 140, 14, 0.5), 1.0))
    vm = lines_mask(w, h, veins[:13], width=2) * body
    space.add_light(TOXIC, blur(vm, 3) * 1.5 + vm)
    vp = lines_mask(w, h, veins[13:], width=2) * body
    space.add_light(PURPLE, blur(vp, 3) * 1.8 + vp * 0.6)
    space.add_light(PURPLE_CORE, vp * 0.5)

    # glowing jagged edge and outward flames
    edge = np.exp(-((m - 1) / 0.035) ** 2)
    inner_line = np.exp(-((m - 0.93) / 0.012) ** 2)
    flames = (np.sin(ang * 160 + noise(w, h, seed=14) * 40) > 0.6) * np.exp(-np.clip(m - 1, 0, None) / 0.10) * (m > 1)
    space.add_light(TOXIC, edge * 1.3)
    space.add_light(MINT, inner_line * 0.8)
    space.add_light(TOXIC * 0.9, flames * 0.6)
    halo = np.exp(-np.clip(m - 1, 0, None) / 0.18) * (m > 1)
    space.add_light(TOXIC * 0.7, halo * 0.55)
    # Purple contour: follows the green edge outside it, displaced by fractal noise so it
    # reads as living energy instead of a regular wave; thickness varies along it.
    n1 = noise(w, h, seed=31, base=3)
    n2 = noise(w, h, seed=32, base=10)
    n3 = noise(w, h, seed=33, base=6)
    mp = m - 0.07 * (n1 - 0.5) - 0.035 * (n2 - 0.5)
    width = 0.016 + 0.03 * n3
    edge2 = np.exp(-((mp - 1.14) / width) ** 2)
    wisps = np.clip((noise(w, h, seed=34, base=20) - 0.55) / 0.2, 0, 1)
    flames2 = wisps * np.exp(-np.clip(mp - 1.14, 0, None) / 0.06) * (mp > 1.14)
    halo2 = np.exp(-np.clip(mp - 1.14, 0, None) / 0.12) * (mp > 1.14)
    space.add_light(PURPLE, edge2 * 0.85)
    space.add_light(PURPLE_CORE, edge2 * 0.08)
    space.add_light(PURPLE, flames2 * 0.6)
    space.add_light(PURPLE * 0.7, halo2 * 0.4)
    space.bloom(6, 0.5, threshold=210)
    return space


def warp():
    """Streaks only, used as a zooming overlay to fake motion through space."""
    w, h = 1024, 512
    m, u, v, _ = lens_metric(w, h, 0.90, 0.78, 0.55, 0.22, seed=3)
    rad = np.hypot(u, v * 0.55)
    segs = []
    for _ in range(900):
        a = rng.random() * math.tau
        r0 = 0.1 + rng.random() * 0.8
        ln = 0.05 + r0 * 0.3 * rng.random()
        p0 = (w / 2 + math.cos(a) * r0 * w / 2, h / 2 + math.sin(a) * r0 * h / 2)
        p1 = (w / 2 + math.cos(a) * (r0 + ln) * w / 2, h / 2 + math.sin(a) * (r0 + ln) * h / 2)
        segs.append(([p0, p1], 0.4 + 0.6 * r0))
    s = lines_mask(w, h, segs, width=2)
    fade = np.clip((1 - m) / 0.15, 0, 1) * np.clip(rad / 0.15, 0, 1)
    layer = Layer(w, h)
    layer.add_light(0.7 * MINT + 0.3 * WHITE, (blur(s, 1.5) * 1.2 + s) * fade * 0.6)
    return layer


def slit():
    w, h = 1024, 512
    y, x = np.mgrid[0:h, 0:w]
    u = (x - w / 2) / (w / 2 * 0.98)
    centre = h / 2 + 100 * (1 - u ** 2) - 50
    thick = 26 * np.clip(1 - u ** 2, 0, None) ** 0.7 + 1.0
    dist = np.abs(y - centre) / thick
    inside = np.abs(u) < 1
    layer = Layer(w, h)
    layer.add_light(PURPLE, np.exp(-dist / 6.0) * inside * 0.6)
    layer.add_light(0.55 * MINT + 0.45 * CYAN, np.exp(-dist / 3.0) * inside * 0.9)
    layer.add_light(MINT, np.exp(-dist ** 2 / 2.0) * inside)
    layer.add_light(WHITE, np.exp(-dist ** 2 * 3.0) * inside * 1.2)
    sparks = np.zeros((h, w))
    for _ in range(160):
        px = rng.random() * 2 - 1
        cx = int(w / 2 + px * w / 2 * 0.98)
        cy = int(h / 2 + 100 * (1 - px ** 2) - 50 + rng.normal(0, 30 * (1 - px ** 2) + 2))
        if 0 <= cx < w and 0 <= cy < h:
            sparks[cy, cx] = 1
    layer.add_light(WHITE, np.clip(blur(sparks, 1.5) * 6 + sparks, 0, 1))
    layer.bloom(10, 0.9, threshold=120)
    return layer


def eye():
    w, h = 1024, 512
    y, x = np.mgrid[0:h, 0:w]
    u = (x - w / 2) / (w / 2 * 0.98)
    v = (y - h / 2) / (h / 2 * 0.90)
    alm = np.abs(v) / np.clip(1 - u ** 2, 1e-4, None)
    inside = np.clip((1 - alm) / 0.01, 0, 1)
    layer = Layer(w, h)
    shade = np.clip(1 - alm, 0, 1) ** 0.6
    rgb = np.array([1, 10, 9.0]) + (shade * noise(w, h, seed=5))[..., None] * np.array([0, 38, 42.0])
    layer.over(rgb, inside)
    # glowing cracks: thin iso-lines of a few noise fields
    cracks = np.zeros((h, w))
    for seed, width in ((4, 0.010), (21, 0.007)):
        n = noise(w, h, seed=seed, base=3)
        cracks = np.maximum(cracks, np.clip(1 - np.abs(n - 0.5) / width, 0, 1))
    cracks *= inside * (0.35 + 0.65 * (1 - shade))
    layer.add_light(0.5 * MINT + 0.5 * TOXIC, blur(cracks, 3) * 1.3 + cracks)
    n = noise(w, h, seed=22, base=3)
    pc = np.clip(1 - np.abs(n - 0.5) / 0.006, 0, 1) * inside * (0.35 + 0.65 * (1 - shade))
    layer.add_light(PURPLE, blur(pc, 3) * 1.6 + pc * 0.7)
    layer.add_light(PURPLE_CORE, pc * 0.4)
    rim = np.exp(-((alm - 1) / 0.035) ** 2) * (np.abs(u) < 1)
    rim2 = np.exp(-((alm - 1.12) / 0.02) ** 2) * (np.abs(u) < 0.97)
    layer.add_light(MINT, rim * 1.4)
    layer.add_light(PURPLE, rim2 * 1.3)
    layer.add_light(PURPLE_CORE, rim2 * 0.3)
    layer.bloom(8, 0.9, threshold=110)
    return layer


def iris():
    s = 512
    y, x = np.mgrid[0:s, 0:s]
    r = np.hypot(x - s / 2, y - s / 2) / (s / 2 * 0.88)
    ang = np.arctan2(y - s / 2, x - s / 2)
    t = np.clip(r, 0, 1)
    layer = Layer(s, s)
    col = np.where((t < 0.5)[..., None],
                   (1 - t[..., None] * 2) * WHITE + (t[..., None] * 2) * CYAN,
                   (2 - t[..., None] * 2) * CYAN + (t[..., None] * 2 - 1) * TOXIC)
    fib = noise(s, s, seed=6, base=8)
    fibers = (np.sin(ang * 180 + fib * 50) * 0.5 + 0.5) ** 4 + 0.6 * (np.sin(ang * 61 + fib * 20) * 0.5 + 0.5) ** 8
    col = col * (0.55 + 0.6 * fibers[..., None])
    rings = 0.85 + 0.15 * np.sin(r * 40 + fib * 6)
    col *= rings[..., None]
    limbal = np.exp(-((r - 1) / 0.07) ** 2)
    col *= (1 - 0.7 * limbal)[..., None]
    a = np.clip((1.0 - r) / 0.02, 0, 1)
    layer.over(col, a)
    ring = np.exp(-((r - 0.80) / 0.045) ** 2) * (0.55 + 0.45 * fibers)
    layer.add_light(PURPLE, ring * 1.1 * (r < 1))
    corona = np.exp(-((r - 0.18) / 0.10) ** 2)
    layer.add_light(WHITE, corona * 0.7 * (r < 1))
    sparks = np.zeros((s, s))
    for _ in range(140):
        aa = rng.random() * math.tau
        rr = rng.random() * 0.95
        px, py = int(s / 2 + math.cos(aa) * rr * s / 2 * 0.88), int(s / 2 + math.sin(aa) * rr * s / 2 * 0.88)
        sparks[py, px] = 1
    layer.add_light(WHITE, np.clip(blur(sparks, 1.2) * 5 + sparks, 0, 1))
    outer = np.exp(-np.clip(r - 1, 0, None) / 0.06) * (r > 1)
    layer.add_light(TOXIC, outer * 0.6)
    layer.bloom(6, 0.6, threshold=150)
    return layer


def pupil():
    w, h = 128, 512
    y, x = np.mgrid[0:h, 0:w]
    e = ((x - w / 2) / (w / 2 * 0.85)) ** 2 + ((y - h / 2) / (h / 2 * 0.97)) ** 2
    layer = Layer(w, h)
    inner = np.clip((1 - e) / 0.06, 0, 1)
    rgb = np.array([0, 4, 4.0]) + (np.clip(1 - e, 0, 1) ** 3)[..., None] * np.array([0, 20, 18.0])
    layer.over(rgb, inner)
    edge = np.exp(-((e - 1) / 0.12) ** 2)
    layer.add_light(MINT, edge * 0.9)
    return layer


def sparks():
    """Four-point star sparkles in green and purple, spread around the tear."""
    w, h = 1024, 512
    layer = Layer(w, h)
    y, x = np.mgrid[0:h, 0:w]
    for _ in range(140):
        a = rng.random() * math.tau
        rr = 0.25 + rng.random() * 0.75
        cx = w / 2 + math.cos(a) * rr * w * 0.46
        cy = h / 2 + math.sin(a) * rr * h * 0.44
        size = 6 + rng.random() ** 2 * 30
        col = [TOXIC, PURPLE][rng.integers(0, 2)]
        x0, x1 = int(max(cx - size * 2, 0)), int(min(cx + size * 2, w))
        y0, y1 = int(max(cy - size * 2, 0)), int(min(cy + size * 2, h))
        if x0 >= x1 or y0 >= y1:
            continue
        dx = x[y0:y1, x0:x1] - cx
        dy = y[y0:y1, x0:x1] - cy
        cross = np.exp(-np.abs(dx) / (size * 0.08)) * np.exp(-np.abs(dy) / size) \
            + np.exp(-np.abs(dy) / (size * 0.08)) * np.exp(-np.abs(dx) / size)
        core = np.exp(-(dx ** 2 + dy ** 2) / (size * 0.25) ** 2)
        light = np.zeros((h, w))
        light[y0:y1, x0:x1] = np.clip(cross * 0.9 + core, 0, 1)
        tint = np.zeros((h, w, 3))
        hot = PURPLE_CORE if col is PURPLE else MINT
        tint[y0:y1, x0:x1] = col * (1 - core[..., None] * 0.6) + hot * core[..., None] * 0.6
        layer.add_light(tint, light)
    return layer


# ---------------------------------------------------------------- atlas

LAYOUT = [
    (runes, (0, 0)),
    (tear, (1024, 0)),
    (slit, (1024, 512)),
    (eye, (0, 1024)),
    (warp, (0, 1536)),
    (iris, (1024, 1024)),
    (pupil, (1536, 1024)),
    (sparks, (1024, 1536)),
]


def glow_of(layer, radius):
    """Additive bloom map (black = no light) from a layer's bright parts."""
    lum = layer.rgb.mean(axis=2)
    bright = layer.rgb * (layer.a * np.clip((lum - 140) / 100, 0, 1))[..., None]
    glow = (blur(bright, radius) * 1.2 + blur(bright, radius * 3) * 0.7) * window(layer.w, layer.h)[..., None]
    return Image.fromarray(np.dstack([np.clip(glow, 0, 255), np.full(glow.shape[:2], 255)]).astype(np.uint8), "RGBA")


def sky_stars():
    """Dense star field with green/purple neon stars and faint nebula, for the sky cube."""
    s = 1024
    layer = Layer(s, s)
    neb_g = noise(s, s, seed=41, base=3) ** 3
    neb_p = noise(s, s, seed=42, base=3) ** 3
    layer.add_light(TOXIC * 0.5 + CYAN * 0.5, neb_g * 0.18)
    layer.add_light(PURPLE, neb_p * 0.18)
    y, x = np.mgrid[0:s, 0:s]
    stars = np.zeros((s, s))
    tint = np.zeros((s, s, 3))
    for _ in range(2600):
        cx, cy = rng.random() * s, rng.random() * s
        size = 0.6 + rng.random() ** 6 * 4.5
        col = [WHITE, WHITE, WHITE, MINT, TOXIC, PURPLE_CORE, PURPLE][rng.integers(0, 7)]
        x0, x1 = int(max(cx - size * 4, 0)), int(min(cx + size * 4 + 1, s))
        y0, y1 = int(max(cy - size * 4, 0)), int(min(cy + size * 4 + 1, s))
        dx, dy = x[y0:y1, x0:x1] - cx, y[y0:y1, x0:x1] - cy
        g = np.exp(-(dx ** 2 + dy ** 2) / (size * 0.7) ** 2)
        if size > 2.5:  # cross sparkle on the big ones
            g = np.maximum(g, np.exp(-np.abs(dx) / (size * 0.15)) * np.exp(-np.abs(dy) / (size * 2.2)) * 0.8)
            g = np.maximum(g, np.exp(-np.abs(dy) / (size * 0.15)) * np.exp(-np.abs(dx) / (size * 2.2)) * 0.8)
        g *= 0.4 + 0.6 * rng.random()
        stars[y0:y1, x0:x1] = np.maximum(stars[y0:y1, x0:x1], g)
        tint[y0:y1, x0:x1] = np.where(g[..., None] > 0.05, col, tint[y0:y1, x0:x1])
    layer.add_light(tint, stars)
    return layer


def sky_glow():
    """Radial light behind the eye: neon green core fading through purple."""
    s = 512
    y, x = np.mgrid[0:s, 0:s]
    r = np.hypot(x - s / 2, y - s / 2) / (s / 2)
    layer = Layer(s, s)
    layer.add_light(MINT, np.exp(-(r / 0.22) ** 2) * 0.9)
    layer.add_light(TOXIC, np.exp(-(r / 0.45) ** 2) * 0.55)
    layer.add_light(PURPLE, np.exp(-((r - 0.55) / 0.3) ** 2) * 0.4 * (r < 1))
    layer.a *= np.clip((1 - r) / 0.2, 0, 1)
    return layer


def main(out_dir):
    base = Image.new("RGBA", (2048, 2048), (0, 0, 0, 0))
    glow = Image.new("RGBA", (2048, 2048), (0, 0, 0, 255))
    for fn, pos in LAYOUT:
        layer = fn()
        base.paste(layer.image(), pos)
        glow.paste(glow_of(layer, 6 if layer.w > 256 else 3), pos)
    base.save(os.path.join(out_dir, "cosmic_eye.png"), optimize=True)
    glow.convert("RGB").convert("RGBA").save(os.path.join(out_dir, "cosmic_eye_glow.png"), optimize=True)
    sky_stars().image().save(os.path.join(out_dir, "cosmic_sky_stars.png"), optimize=True)
    sky_glow().image().save(os.path.join(out_dir, "cosmic_sky_glow.png"), optimize=True)


if __name__ == "__main__":
    main(sys.argv[1])
