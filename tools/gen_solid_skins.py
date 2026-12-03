#!/usr/bin/env python3
"""The skins of solid skill effects (textures/effect/solid), drawn by the solid shader (shaders/core/solid.fsh).

Each picture holds four things:
  red    heat: light running from the effect's hue to white where it is hottest (a cutting edge, a vein, a crack)
  green  the dissolve noise: the vertex alpha says how much of the body is left, and what is gone burns away along it
  blue   grain: how much the surface darkens the body's own colour (1 = none)
  alpha  how much of what is behind it the body hides (only the glass render type blends; 1 for the solid ones)

All of them tile both ways. Run from the repo root:  python3 tools/gen_solid_skins.py [--preview <png>]
"""
import json
import os
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gen_skill_skins import fbm, pnoise, ridged, smooth, stretch  # noqa: E402

OUT = "src/main/resources/assets/beyondsolo/textures/effect/solid"
SIZE = 128
SAVED = []


def save(name, heat, noise, grain, cover=None):
    os.makedirs(OUT, exist_ok=True)
    out = np.zeros((SIZE, SIZE, 4), np.float32)
    out[..., 0] = np.clip(heat, 0, 1)
    out[..., 1] = np.clip(noise, 0.02, 0.98)
    out[..., 2] = np.clip(grain, 0, 1)
    out[..., 3] = 1 if cover is None else np.clip(cover, 0, 1)
    img = Image.fromarray((out * 255 + 0.5).astype(np.uint8), "RGBA")
    img.save(os.path.join(OUT, name + ".png"), optimize=True)
    with open(os.path.join(OUT, name + ".png.mcmeta"), "w") as f:
        json.dump({"texture": {"blur": True, "clamp": False}}, f)
    SAVED.append((name, out))


def grid():
    y, x = np.mgrid[0:SIZE, 0:SIZE] / SIZE
    return x, y


def dissolve(seed, cx=4, cy=4):
    """Burn-away noise: coarse blobs with a ragged fringe, so a body breaks up in pieces instead of thinning evenly."""
    return stretch(0.7 * fbm(SIZE, SIZE, cx, cy, 4, seed) + 0.3 * fbm(SIZE, SIZE, cx * 4, cy * 4, 2, seed + 7))


def edge():
    """Blades, crescents, spears: u runs along the blade, v round its cross-section with the cutting edge at v = 0
    (and 1) and the spine at 0.5. The edge is white-hot, the spine carries a thin line of light, streaks run along."""
    x, y = grid()
    d = np.minimum(y, 1 - y)  # distance round the section from the edge
    hot = np.exp(-(d / 0.06) ** 2) + 0.55 * np.exp(-(d / 0.14) ** 2)
    spine = 0.35 * np.exp(-((y - 0.5) / 0.035) ** 2)
    streaks = fbm(SIZE, SIZE, 2, 16, 3, 11)
    heat = np.clip(hot + spine * (0.6 + 0.4 * streaks) + 0.12 * smooth(0.7, 1.0, streaks), 0, 1)
    grain = 0.78 + 0.22 * fbm(SIZE, SIZE, 1, 32, 2, 12)
    save("edge", heat, dissolve(13, 6, 3), grain)


def crystal():
    """Ice, light, shards and barrier plates: a few thin veins of light frozen inside, a clouded body."""
    veins = ridged(fbm(SIZE, SIZE, 3, 3, 4, 21))
    heat = 0.85 * smooth(0.86, 0.97, veins) + 0.1 * fbm(SIZE, SIZE, 2, 2, 2, 22)
    grain = 0.72 + 0.28 * fbm(SIZE, SIZE, 4, 4, 3, 23)
    save("crystal", heat, dissolve(24), grain, cover=0.62 + 0.2 * fbm(SIZE, SIZE, 3, 3, 2, 25))


def magma():
    """Rock with fire in its cracks: a meteor, a molten chunk. Dark grainy stone, the crack network white-hot."""
    cracks = ridged(fbm(SIZE, SIZE, 4, 4, 4, 31))
    heat = smooth(0.8, 0.97, cracks) + 0.25 * smooth(0.62, 0.8, cracks)
    grain = 0.25 + 0.4 * fbm(SIZE, SIZE, 8, 8, 4, 32) * (1 - smooth(0.6, 0.9, cracks))
    save("magma", np.clip(heat, 0, 1), dissolve(33), grain)


def metal():
    """Chains, hammers, guards and pommels: brushed metal with thin lines of light cut into it."""
    x, y = grid()
    brushed = 0.82 + 0.18 * fbm(SIZE, SIZE, 1, 24, 2, 41)
    lines = np.zeros((SIZE, SIZE))
    r = np.random.default_rng(42)
    for _ in range(5):
        v = r.random()
        lines = np.maximum(lines, np.exp(-((y - v) / 0.012) ** 2) * smooth(0.45, 0.55, pnoise(SIZE, SIZE, 3, 1, int(r.integers(1000)))))
    save("metal", 0.75 * lines, dissolve(43), brushed)


def bark():
    """Thorns and vines: ridged bark running along u, a faint sap of light in its grooves."""
    x, y = grid()
    ridges = fbm(SIZE, SIZE, 2, 10, 3, 51)
    grooves = smooth(0.15, 0.0, np.abs(ridges - 0.5))
    grain = 0.45 + 0.55 * ridges
    save("bark", 0.35 * grooves, dissolve(52), grain)


def water():
    """Water and the light caught in it: caustic lines over a clear body that lets most of what is behind through."""
    caustics = ridged(fbm(SIZE, SIZE, 3, 3, 3, 61))
    heat = 0.7 * smooth(0.82, 0.96, caustics)
    save("water", heat, dissolve(62), 0.9 + 0.1 * caustics, cover=0.5 + 0.25 * caustics)


def hot():
    """All heat: edges and cores that are light through and through."""
    x, y = grid()
    save("hot", 0.9 + 0.1 * fbm(SIZE, SIZE, 2, 2, 2, 71), dissolve(72), np.ones((SIZE, SIZE)))


def cloth():
    """Linen, bandages and straps: u along the strip, v across it. A fine weave of threads going over and under each
    other, a faint warmth in a thread along each hem (v near 0 and 1), no light of its own elsewhere."""
    x, y = grid()
    warp = 0.5 + 0.5 * np.cos(2 * np.pi * x * 16)
    weft = 0.5 + 0.5 * np.cos(2 * np.pi * y * 8)
    over = (np.floor(x * 16) + np.floor(y * 8)) % 2
    weave = np.where(over > 0, warp, weft)
    grain = (0.7 + 0.3 * weave) * (0.88 + 0.12 * fbm(SIZE, SIZE, 4, 4, 3, 81))
    d = np.minimum(y, 1 - y)
    hem = 0.3 * np.exp(-((d - 0.09) / 0.018) ** 2)
    save("cloth", hem, dissolve(82), grain)


def stone():
    """Dressed stone: millstones. Grey granite grain, flecked darker and lighter; no light of its own."""
    speckle = fbm(SIZE, SIZE, 16, 16, 3, 91)
    flecks = smooth(0.68, 0.84, fbm(SIZE, SIZE, 32, 32, 2, 92))
    grain = 0.52 + 0.38 * speckle - 0.22 * flecks
    save("stone", np.zeros((SIZE, SIZE)), dissolve(93), grain)


def preview(path):
    tiles = []
    for name, out in SAVED:
        rgba = out.copy()
        sheet = np.concatenate([np.repeat(rgba[..., i:i + 1], 3, axis=2) for i in range(4)], axis=1)
        tiles.append(sheet)
    img = np.concatenate(tiles, axis=0)
    Image.fromarray((img * 255).astype(np.uint8), "RGB").save(path)


if __name__ == "__main__":
    edge()
    crystal()
    magma()
    metal()
    bark()
    water()
    hot()
    cloth()
    stone()
    if "--preview" in sys.argv:
        preview(sys.argv[sys.argv.index("--preview") + 1])
    print("wrote", ", ".join(n for n, _ in SAVED))
