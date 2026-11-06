"""Generates the erase (death) effect textures.

Usage: python3 tools/gen_fx_textures.py src/main/resources/assets/rangi/textures

Writes:
    entity/erase_cracks_1..3.png   256x256 tileable glowing fracture network, in three
                                   cumulative stages (main fissures, branches, fine cracks)
    particle/green_flame_0..7.png  32x32 neon green flame frames (full flame -> dying tongue)
    particle/green_ember_0..1.png  8x8 ember sprites
    entity/black_heart.png         64x64 black heart sprite (glow halo)
    entity/black_heart_surface.png 256x128 surface of the 3D black heart
    entity/petrified_stone.png     64x64 tileable stone of petrified bodies

Cracks are a domain-warped Voronoi fracture pattern (the same geometry as dried mud or
cooling lava), so they tile seamlessly over any model's UV layout.
"""
import math
import os
import sys

import numpy as np
from PIL import Image

rng = np.random.default_rng(23)
CORE = np.array([225, 255, 235.0])
TOXIC = np.array([70, 255, 40.0])
DEEP = np.array([10, 120, 30.0])


# ---------------------------------------------------------------- periodic helpers

def periodic_noise(size, octaves, seed, base=2, amp_decay=0.55):
    """Sum of sines with integer frequencies: tiles perfectly on [0, 1)."""
    r = np.random.default_rng(seed)
    y, x = np.mgrid[0:size, 0:size] / size
    out = np.zeros((size, size))
    amp = 1.0
    for o in range(octaves):
        f = base * 2 ** o
        for _ in range(3):
            fx, fy = r.integers(-f, f + 1), r.integers(-f, f + 1)
            if fx == 0 and fy == 0:
                fx = f
            out += amp * np.sin(2 * math.pi * (fx * x + fy * y) + r.random() * 6.283)
        amp *= amp_decay
    return out / np.max(np.abs(out))


def voronoi_edges(size, count, seed, warp):
    """Distance to the nearest Voronoi edge (F2 - F1), tileable, with domain warp."""
    r = np.random.default_rng(seed)
    pts = r.random((count, 2))
    tiles = np.concatenate([pts + [dx, dy] for dx in (-1, 0, 1) for dy in (-1, 0, 1)])
    y, x = np.mgrid[0:size, 0:size] / size
    x = x + warp * periodic_noise(size, 4, seed + 100, base=3)
    y = y + warp * periodic_noise(size, 4, seed + 200, base=3)
    d = np.sqrt((x[..., None] - tiles[:, 0]) ** 2 + (y[..., None] - tiles[:, 1]) ** 2)
    d.sort(axis=2)
    return d[..., 1] - d[..., 0]


def crack_layer(size, count, seed, width, warp, keep):
    edge = voronoi_edges(size, count, seed, warp)
    w = width * (0.55 + 0.45 * (periodic_noise(size, 3, seed + 300, base=2) * 0.5 + 0.5))
    core = np.exp(-(edge / w) ** 2)
    glow = np.exp(-edge / (w * 5))
    # break some edges up so the network is not a closed honeycomb
    gate = np.clip((periodic_noise(size, 3, seed + 400, base=2) * 0.5 + 0.5 - (1 - keep)) / 0.15, 0, 1)
    return core * gate, glow * gate


def cracks_stages(size=256):
    layers = [
        crack_layer(size, 9, 1, 0.006, 0.035, 0.95),   # main fissures
        crack_layer(size, 26, 2, 0.0035, 0.025, 0.6),  # branches
        crack_layer(size, 70, 3, 0.002, 0.015, 0.45),  # fine cracks
    ]
    stages = []
    core = np.zeros((size, size))
    glow = np.zeros((size, size))
    for c, g in layers:
        core = np.maximum(core, c)
        glow = np.maximum(glow, g)
        hot = np.clip(core * 1.3, 0, 1)
        warm = np.clip(glow, 0, 1)
        col = CORE * hot[..., None] + TOXIC * (warm * (1 - hot))[..., None] + DEEP * ((1 - warm) * 0)[..., None]
        col = np.where(warm[..., None] < 0.35, DEEP + (TOXIC - DEEP) * (warm[..., None] / 0.35), col)
        alpha = np.clip(hot + warm * 0.55, 0, 1)
        stages.append(Image.fromarray(np.dstack([np.clip(col, 0, 255), alpha * 255]).astype(np.uint8), "RGBA"))
    return stages


# ---------------------------------------------------------------- flames

def flame_frame(frame, frames=8, size=32):
    """Turbulent flame: a teardrop body broken into tongues by upward-scrolling noise."""
    y, x = np.mgrid[0:size, 0:size].astype(float)
    u = (x + 0.5) / size - 0.5          # -0.5..0.5
    t = 1.0 - (y + 0.5) / size          # 0 bottom .. 1 top
    life = frame / (frames - 1)         # flames thin out as the particle dies
    height = 0.97 - 0.3 * life
    phase = frame * 1.9
    sway = 0.06 * np.sin(t * 7 + phase) * t + 0.03 * np.sin(t * 13 - phase * 1.3) * t
    width = 0.44 * (1 - life * 0.3) * np.clip(1 - t / height, 0, 1) ** 0.55 * np.clip(t * 6, 0, 1) ** 0.5
    body = np.clip(1 - np.abs(u - sway) / np.maximum(width, 1e-4), 0, 1)
    # tongues: noise scrolling upwards, strongest near the top
    n = np.zeros((size, size))
    for k, (fx, fy, a) in enumerate(((3, 5, 0.6), (7, 9, 0.3), (13, 17, 0.15))):
        n += a * np.sin(2 * math.pi * (fx * u + fy * (t - frame * 0.11)) + k * 2.1)
    # tongues only cut into the flame body, never paint outside it
    heat = np.clip(body * (1.0 - t / height * 0.35) + n * 0.2 * t * np.clip(body * 3, 0, 1), 0, 1) * (t < height)
    heat = heat ** 1.2
    col = np.where(heat[..., None] > 0.7, CORE + (TOXIC - CORE) * ((1 - heat[..., None]) / 0.3),
                   np.where(heat[..., None] > 0.3, TOXIC, DEEP + (TOXIC - DEEP) * (heat[..., None] / 0.3)))
    alpha = np.clip(heat * 1.6, 0, 1)
    return Image.fromarray(np.dstack([np.clip(col, 0, 255), alpha * 255]).astype(np.uint8), "RGBA")


def ember(i, size=8):
    y, x = np.mgrid[0:size, 0:size].astype(float)
    r = np.hypot(x + 0.5 - size / 2, y + 0.5 - size / 2) / (size / 2)
    core = np.exp(-(r / (0.35 + 0.1 * i)) ** 2)
    col = CORE * core[..., None] + TOXIC * (1 - core[..., None])
    alpha = np.clip(np.exp(-(r / 0.7) ** 2) * 1.2, 0, 1)
    return Image.fromarray(np.dstack([col, alpha * 255]).astype(np.uint8), "RGBA")


def black_heart(size=64):
    """A black heart with dark purple veins and a violet rim, plus a soft glow halo."""
    y, x = np.mgrid[0:size, 0:size].astype(float)
    u = (x + 0.5 - size / 2) / (size * 0.36)
    v = -(y + 0.5 - size * 0.46) / (size * 0.36)
    f = (u * u + v * v - 1) ** 3 - u * u * v ** 3      # classic heart curve, < 0 inside
    inside = f < 0
    edge = np.exp(-(np.clip(f, 0, None) / 0.06)) * (f >= 0)
    rim = np.exp(-(np.abs(f) / 0.035))
    veins = np.abs(periodic_noise(size, 4, 77, base=2)) < 0.035
    col = np.zeros((size, size, 3)) + np.array([8, 2, 14.0])
    col[inside & veins] = np.array([70, 14, 120.0])
    shade = np.clip(1 - np.hypot(u + 0.35, v - 0.35) * 0.6, 0, 1)
    col[inside] += (shade[inside, None] * np.array([10, 3, 16.0]))
    col = col * (1 - rim[..., None]) + np.array([200, 110, 255.0]) * rim[..., None]
    alpha = np.where(inside, 1.0, 0.0)
    alpha = np.maximum(alpha, rim)
    alpha = np.maximum(alpha, edge * 0.55)
    col = np.where((~inside)[..., None], np.array([150, 40, 255.0]), col)
    return Image.fromarray(np.dstack([np.clip(col, 0, 255), np.clip(alpha, 0, 1) * 255]).astype(np.uint8), "RGBA")


def heart_surface(w=256, h=128):
    """Surface texture for the 3D black heart (u around the outline, v front to back)."""
    y, x = np.mgrid[0:h, 0:w].astype(float)
    big = np.zeros((h, w))
    for seed, width, gain in ((81, 0.03, 1.0), (82, 0.018, 0.7), (83, 0.01, 0.45)):
        # periodic in u only: sum of sines with integer frequencies along x
        r = np.random.default_rng(seed)
        field = np.zeros((h, w))
        for o in range(5):
            fx = r.integers(1, 4) * (o + 1)
            fy = r.random() * 3 + o
            field += np.sin(2 * math.pi * (fx * x / w) + fy * y / h * math.pi * 2 + r.random() * 6.28) / (o + 1)
        field /= np.max(np.abs(field))
        big = np.maximum(big, np.clip(1 - np.abs(field) / width, 0, 1) * gain)
    shade = 0.6 + 0.4 * np.sin(y / h * math.pi)            # a little lighter mid-body
    col = np.array([9, 4, 14.0]) * shade[..., None]
    col = col * (1 - big[..., None]) + np.array([120, 30, 200.0]) * big[..., None]
    gloss = np.exp(-((y / h - 0.35) / 0.08) ** 2) * 0.25      # soft glossy band
    col += gloss[..., None] * np.array([90, 70, 120.0])
    return Image.fromarray(np.dstack([np.clip(col, 0, 255), np.full((h, w), 255)]).astype(np.uint8), "RGBA")


def limbo_streaks(size=256):
    """Faint vertical light streaks for the Limbo sky (scrolled up and down at once)."""
    r = np.random.default_rng(91)
    y, x = np.mgrid[0:size, 0:size].astype(float)
    light = np.zeros((size, size))
    for _ in range(70):
        cx = r.random() * size
        cy = r.random() * size
        length = 10 + r.random() * 60
        width = 0.4 + r.random() * 1.2
        dx = np.minimum(np.abs(x - cx), size - np.abs(x - cx))
        dy = (y - cy) % size
        streak = np.exp(-(dx / width) ** 2) * np.clip(1 - dy / length, 0, 1) * (dy < length)
        light = np.maximum(light, streak * (0.3 + 0.7 * r.random()))
    col = np.dstack([light * 170, light * 255, light * 230])
    return Image.fromarray(np.dstack([np.clip(col, 0, 255), np.clip(light, 0, 1) * 255]).astype(np.uint8), "RGBA")


def petrified_stone(size=64):
    """Tileable dark stone for petrified bodies: basalt-grey with a violet cast and fine cracks."""
    base = periodic_noise(size, 5, 501, base=2) * 0.5 + 0.5
    grain = periodic_noise(size, 3, 502, base=8) * 0.5 + 0.5
    cracks = voronoi_edges(size, 14, 503, 0.03)
    crack = np.exp(-(cracks / 0.012) ** 2)
    v = 0.30 + 0.32 * base + 0.12 * grain
    v = v * (1 - 0.55 * crack)
    col = np.dstack([v * 118, v * 108, v * 132]) + np.array([6, 2, 12.0])
    return Image.fromarray(np.dstack([np.clip(col, 0, 255), np.full((size, size), 255)]).astype(np.uint8), "RGBA")


def main(root):
    os.makedirs(os.path.join(root, "entity"), exist_ok=True)
    os.makedirs(os.path.join(root, "particle"), exist_ok=True)
    for i, img in enumerate(cracks_stages(), start=1):
        img.save(os.path.join(root, "entity", f"erase_cracks_{i}.png"))
    for f in range(8):
        flame_frame(f).save(os.path.join(root, "particle", f"green_flame_{f}.png"))
    for i in range(2):
        ember(i).save(os.path.join(root, "particle", f"green_ember_{i}.png"))
    black_heart().save(os.path.join(root, "entity", "black_heart.png"))
    heart_surface().save(os.path.join(root, "entity", "black_heart_surface.png"))
    os.makedirs(os.path.join(root, "environment"), exist_ok=True)
    limbo_streaks().save(os.path.join(root, "environment", "limbo_streaks.png"))
    petrified_stone().save(os.path.join(root, "entity", "petrified_stone.png"))


if __name__ == "__main__":
    main(sys.argv[1])
