#!/usr/bin/env python3
"""
Accessory item art (64x64, the same hand as tools/gen_hd_gear.py): three designs for each of the four jewelry places
(a pendant, an amulet and a torc; an earring, a hoop and an ear cuff; a ring, a signet and a band; a bracelet, bangles
and a chain bracelet, equip/AccessoryKind) in each of the six grades, one material a grade (equip/EquipModule.MATERIALS):

    iron (common)        plain polished iron, a dull grey stone
    azure (rare)         bright silver, a blue gem
    umbral (epic)        dark violet steel, a violet gem, glowing etched glyphs
    sunforged (legendary) gold, a sun-amber gem, rays; a light sweep runs across it
    bloodstone (mythic)  blackened steel with crimson veins, a blood-red gem; light sweep
    celestial (divine)   white gold with small wings, a pale sky gem; white-gold radiance and light sweep

Writes textures/item/<material>_<kind>.png (+ .mcmeta for the animated ones) and the matching item models.
Never name a texture X_s.png or X_n.png next to X.png: shader packs read those as X's specular and normal maps.

Run from the repo root:  python3 tools/gen_accessory_assets.py [kind ...] [--preview out.png]     Needs: pillow, numpy.
"""
import json
import math
import os
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, os.path.dirname(__file__))
import hd_paint as hp  # noqa: E402

ROOT = os.path.join(os.path.dirname(__file__), "..")
ASSETS = os.path.join(ROOT, "src/main/resources/assets/beyondsolo")
ITEM_OUT = os.path.join(ASSETS, "textures/item")
MODEL_OUT = os.path.join(ASSETS, "models/item")

S = 64
GRADES = ["common", "rare", "epic", "legendary", "mythic", "divine"]
MATERIAL = {"common": "iron", "rare": "azure", "epic": "umbral", "legendary": "sunforged", "mythic": "bloodstone",
            "divine": "celestial"}
KINDS = ["pendant", "earring", "ring", "bracelet", "amulet", "torc", "hoop", "ear_cuff", "signet", "band", "bangle", "chain"]

STYLE = {
    # metal colour, metal material, gem colour, glow (etched marks / veins), aura accent, second accent
    "common": dict(metal=hp.hexc("9aa2ab"), mat="metal", gem=hp.hexc("7b8794"), glow=None,
                   accent=hp.hexc("ffffff"), accent2=None),
    "rare": dict(metal=hp.hexc("cdd6e0"), mat="metal", gem=hp.hexc("2f8fff"), glow=None,
                 accent=hp.hexc("7fc8ff"), accent2=None),
    "epic": dict(metal=hp.hexc("4b4166"), mat="dark_metal", gem=hp.hexc("a855ff"), glow=hp.hexc("cfa2ff"),
                 accent=hp.hexc("b47bff"), accent2=None),
    "legendary": dict(metal=hp.hexc("e3a73a"), mat="gold", gem=hp.hexc("ff7a1a"), glow=hp.hexc("ffe08a"),
                      accent=hp.hexc("ffb43a"), accent2=None),
    "mythic": dict(metal=hp.hexc("3b2b33"), mat="dark_metal", gem=hp.hexc("e01838"), glow=hp.hexc("ff4a5e"),
                   accent=hp.hexc("ff4a6a"), accent2=hp.hexc("ffb070")),
    "divine": dict(metal=hp.hexc("efd79c"), mat="gold", gem=hp.hexc("86e6ff"), glow=hp.hexc("fff6d8"),
                   accent=hp.hexc("fff3c0"), accent2=hp.hexc("ffffff")),
}

WING = hp.hexc("f6fbff")
YY, XX = np.mgrid[0:S, 0:S] + 0.5


# ------------------------------------------------------------------------------------------------- shapes

def rot_ellipse(cx, cy, a, b, ang):
    c, s = math.cos(ang), math.sin(ang)
    u = (XX - cx) * c + (YY - cy) * s
    v = -(XX - cx) * s + (YY - cy) * c
    return (u / a) ** 2 + (v / b) ** 2 <= 1


def ring_shape(cx, cy, rx, ry, t, drop=1.0):
    """An elliptical band seen from above and in front: thicker at the front (bottom) than at the back."""
    outer = hp.ellipse(cx, cy, rx, ry, S)
    inner = hp.ellipse(cx, cy - drop, rx - t, ry - t * 0.75, S)
    return outer & ~inner


def teardrop(cx, top, bottom, half):
    """A drop: pointed at the top, round below."""
    r = half
    cy = bottom - r
    body = hp.ellipse(cx, cy, r, r * 1.05, S)
    tip = hp.poly([(cx, top), (cx + r * 0.93, cy - r * 0.15), (cx - r * 0.93, cy - r * 0.15)], S)
    return body | tip


def chain(points, link=4.2, width=1.9):
    """A chain of links along a smooth curve: flat oval links alternate with links seen edge on."""
    pts = [points[0]] + list(points) + [points[-1]]
    path = []
    for i in range(1, len(pts) - 2):
        p0, p1, p2, p3 = pts[i - 1], pts[i], pts[i + 1], pts[i + 2]
        for s in range(60):
            t = s / 60
            t2, t3 = t * t, t * t * t
            x = 0.5 * ((2 * p1[0]) + (-p0[0] + p2[0]) * t + (2 * p0[0] - 5 * p1[0] + 4 * p2[0] - p3[0]) * t2
                       + (-p0[0] + 3 * p1[0] - 3 * p2[0] + p3[0]) * t3)
            y = 0.5 * ((2 * p1[1]) + (-p0[1] + p2[1]) * t + (2 * p0[1] - 5 * p1[1] + 4 * p2[1] - p3[1]) * t2
                       + (-p0[1] + 3 * p1[1] - 3 * p2[1] + p3[1]) * t3)
            path.append((x, y))
    path.append(points[-1])
    flat = np.zeros((S, S), bool)
    edge = np.zeros((S, S), bool)
    acc, k = 0.0, 0
    for i in range(1, len(path)):
        (x0, y0), (x1, y1) = path[i - 1], path[i]
        acc += math.hypot(x1 - x0, y1 - y0)
        if acc >= link:
            acc = 0.0
            ang = math.atan2(y1 - y0, x1 - x0)
            if k % 2 == 0:
                o = rot_ellipse(x1, y1, link * 0.62, width * 1.15, ang)
                hole = rot_ellipse(x1, y1, link * 0.3, width * 0.38, ang)
                flat |= o & ~hole
            else:
                dx, dy = math.cos(ang) * link * 0.55, math.sin(ang) * link * 0.55
                edge |= hp.thick_line((x1 - dx, y1 - dy), (x1 + dx, y1 + dy), width * 0.9, S)
            k += 1
    return flat, edge


def wing(cx, cy, flip, size=1.0):
    """A small three-feather wing (the celestial grade's mark)."""
    m = np.zeros((S, S), bool)
    for i, (dx, dy, ln) in enumerate(((7, -5, 9), (8, -1, 8), (7, 3, 6))):
        x0, y0 = cx, cy + i * 1.6 * size
        x1 = cx + flip * dx * size
        y1 = cy + dy * size
        ang = math.atan2(y1 - y0, x1 - x0)
        m |= rot_ellipse((x0 + x1) / 2, (y0 + y1) / 2, ln * 0.55 * size, 1.7 * size, ang)
    return m


def rays(cx, cy, r0, r1, n, width, phase=0.0):
    m = np.zeros((S, S), bool)
    for i in range(n):
        a = phase + i * 2 * math.pi / n
        tip = (cx + math.cos(a) * r1, cy + math.sin(a) * r1)
        l = (cx + math.cos(a - width) * r0, cy + math.sin(a - width) * r0)
        r = (cx + math.cos(a + width) * r0, cy + math.sin(a + width) * r0)
        m |= hp.poly([tip, l, r], S)
    return m


GLYPHS = [
    [(0, 0), (1, 0), (1, 1), (1, 2)], [(0, 0), (0, 1), (1, 1), (0, 2)], [(0, 0), (1, 1), (0, 2)],
    [(1, 0), (0, 1), (1, 2)], [(0, 0), (0, 1), (0, 2), (1, 1)], [(0, 1), (1, 0), (1, 2)],
]


def glyph_marks(region, seed, every=7):
    """Small etched glyphs spread over a region (the umbral grade's runes)."""
    marks = np.zeros((S, S), bool)
    core = hp.shrink(region, 1)
    ys, xs = np.nonzero(core)
    if len(ys) == 0:
        return marks
    order = np.argsort(np.arctan2(ys - ys.mean(), xs - xs.mean()))
    rng = np.random.default_rng(seed)
    for k in range(every // 2, len(order), every * 3):
        y, x = ys[order[k]], xs[order[k]]
        for gx, gy in GLYPHS[rng.integers(len(GLYPHS))]:
            yy, xx = y - 1 + gy, x - 1 + gx
            if 0 <= yy < S and 0 <= xx < S and region[yy, xx]:
                marks[yy, xx] = True
    return marks


# ------------------------------------------------------------------------------------------------- painting

def crystal(cv, mask, color, seed):
    """A cut gem: faceted, with a bright table and a dark rim."""
    cv.layer(mask, color, "crystal", seed=seed, light_bias=0.12)
    a = cv.a
    rim = mask & ~hp.shrink(mask, 1)
    a[rim, :3] = (a[rim, :3] * 0.62).astype(np.uint8)
    ys, xs = np.nonzero(mask)
    if len(ys):
        sy = int(ys.min() + (ys.max() - ys.min()) * 0.28)
        sx = int(xs.min() + (xs.max() - xs.min()) * 0.32)
        for dy, dx, c in ((0, 0, 255), (0, 1, 210), (1, 0, 210)):
            if mask[sy + dy, sx + dx]:
                a[sy + dy, sx + dx, :3] = c


def mark_glow(cv, marks, st):
    if st["glow"] is not None and marks.any():
        hp.glow_paint(cv.a, marks, st["glow"], halo=0.35, core=False)


def veins(cv, region, st, seed):
    """Crimson veins running through the blackened metal (the bloodstone grade)."""
    v = hp.cracks(region, seed, n=5, length=9)
    hp.glow_paint(cv.a, v, st["glow"], halo=0.25, core=False)


def pendant(grade):
    st = STYLE[grade]
    cv = hp.Canvas(S)
    flat, edge = chain([(5, 3), (12, 17), (24, 27), (32, 29), (40, 27), (52, 17), (59, 3)])
    cv.layer(edge, st["metal"], st["mat"], seed=3, light_bias=-0.15)
    cv.layer(flat, st["metal"], st["mat"], seed=4)
    # the bail
    bail = ring_shape(32, 31.5, 3.3, 3.0, 1.6, drop=0.2)
    cv.layer(bail, st["metal"], st["mat"], seed=5)
    cx, top, bottom = 32, 33, 61
    body = hp.poly([(cx, top), (cx + 12, top + 8), (cx + 10.5, top + 19), (cx, bottom), (cx - 10.5, top + 19),
                    (cx - 12, top + 8)], S)
    if grade == "legendary":
        cv.layer(rays(cx, top + 13, 10, 17, 10, 0.17, phase=-math.pi / 2) & ~body, st["metal"], st["mat"], seed=8)
    if grade == "mythic":
        thorns = rays(cx, top + 13, 10, 16, 6, 0.12, phase=math.pi / 6) & ~body
        cv.layer(thorns, hp.hexc("2a1e24"), "obsidian", seed=8)
    if grade == "divine":
        cv.layer(wing(cx + 9, top + 7, 1, 1.15) | wing(cx - 9, top + 7, -1, 1.15), WING, "bone", seed=8)
    cv.layer(body, st["metal"], st["mat"], seed=6)
    inset = 2 if grade in ("common", "rare") else 3
    stone = hp.shrink(body, inset)
    if grade == "common":
        cv.layer(stone, st["gem"], "stone", seed=9, light_bias=0.15)
    else:
        crystal(cv, stone, st["gem"], seed=9)
    frame = body & ~stone
    if grade == "epic":
        mark_glow(cv, glyph_marks(frame, 11, every=5), st)
    if grade == "mythic":
        veins(cv, frame | edge, st, 12)
    cv.seams(0.3)
    return cv


def earring(grade):
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cx = 32
    hook = hp.curve([(cx + 1, 15), (cx + 2, 8), (cx - 3, 3.5), (cx - 8, 5), (cx - 9, 11)], 2.4, S)
    cv.layer(hook, st["metal"], st["mat"], seed=3)
    stud = hp.ellipse(cx + 1, 16.5, 3.2, 3.2, S)
    cv.layer(stud, st["metal"], st["mat"], seed=4, light_bias=0.1)
    link = ring_shape(cx + 1, 21.2, 2.4, 2.4, 1.3, drop=0.1)
    cv.layer(link, st["metal"], st["mat"], seed=5)
    drop = teardrop(cx + 1, 23, 60, 10.5)
    if grade == "divine":
        cv.layer(wing(cx + 6, 27, 1, 0.95) | wing(cx - 4, 27, -1, 0.95), WING, "bone", seed=7)
    if grade == "legendary":
        cv.layer(rays(cx + 1, 46, 9, 14.5, 8, 0.2, phase=math.pi / 8) & ~drop, st["metal"], st["mat"], seed=7)
    if grade == "mythic":
        cv.layer(rays(cx + 1, 46, 9, 14, 4, 0.14, phase=math.pi / 4) & ~drop, hp.hexc("2a1e24"), "obsidian", seed=7)
    cv.layer(drop, st["metal"], st["mat"], seed=6)
    cap = drop & (YY < 31)
    stone = hp.shrink(drop, 2) & ~hp.grow(cap, 1)
    if grade == "common":
        cv.layer(stone, st["gem"], "stone", seed=9, light_bias=0.15)
    else:
        crystal(cv, stone, st["gem"], seed=9)
    frame = drop & ~stone
    if grade == "epic":
        mark_glow(cv, glyph_marks(cap | frame, 13, every=4), st)
    if grade == "mythic":
        veins(cv, cap, st, 14)
    if grade in ("rare", "legendary", "divine"):
        hp.gem(cv.a, cx + 1, 28, 1.9, st["gem"])
    cv.seams(0.3)
    return cv


def r_of(grade):
    return 6.5 if grade == "common" else 8.5 if grade == "rare" else 9.2


def ring(grade):
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cx, cy = 32, 43
    band = ring_shape(cx, cy, 20, 15, 5.2, drop=1.6)
    back = band & (YY < cy - 2)
    extra = np.where(back, -0.4, 0.0)
    cv.layer(band, st["metal"], st["mat"], seed=3, extra=extra)
    if grade == "epic":
        mark_glow(cv, glyph_marks(band & ~back, 21, every=6), st)
    if grade == "mythic":
        veins(cv, band & ~back, st, 22)
    gy = 19
    if grade == "divine":
        cv.layer(wing(cx + 9, gy + 2, 1, 1.05) | wing(cx - 9, gy + 2, -1, 1.05), WING, "bone", seed=6)
    if grade == "legendary":
        cv.layer(rays(cx, gy, 9, 15, 10, 0.18, phase=-math.pi / 2) & (YY < gy + 9), st["metal"], st["mat"], seed=6)
    if grade == "mythic":
        cv.layer(rays(cx, gy, 9, 14.5, 6, 0.13, phase=-math.pi / 2) & (YY < gy + 7), hp.hexc("2a1e24"), "obsidian",
                 seed=6)
    bezel = hp.poly([(cx - 9, gy + 3), (cx + 9, gy + 3), (cx + 5.5, gy + 12.5), (cx - 5.5, gy + 12.5)], S)
    bezel |= hp.ellipse(cx, gy + 1, r_of(grade) + 1.6, r_of(grade) * 0.92 + 1.6, S)
    cv.layer(bezel, st["metal"], st["mat"], seed=4)
    r = r_of(grade)
    stone = hp.ellipse(cx, gy, r, r * 0.92, S)
    if grade == "common":
        cv.layer(stone, st["gem"], "stone", seed=9, light_bias=0.2)
    else:
        crystal(cv, stone, st["gem"], seed=9)
    # four prongs over the stone's rim
    for ang in (-2.4, -0.74, 0.74, 2.4):
        px, py = cx + math.cos(ang) * r * 0.95, gy + math.sin(ang) * r * 0.88
        hp.rivet(cv.a, px - 1, py - 1, st["metal"], 2)
    if grade in ("legendary", "divine"):
        for sx in (-14, 14):
            hp.gem(cv.a, cx + sx, cy + 1, 2.2, st["gem"])
    cv.seams(0.3)
    return cv


def bracelet(grade):
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cx, cy = 32, 35
    band = ring_shape(cx, cy, 28, 20, 7.5, drop=3.2)
    back = band & (YY < cy - 3)
    extra = np.where(back, -0.42, 0.0)
    cv.layer(band, st["metal"], st["mat"], seed=3, extra=extra)
    front = band & ~back
    # two engraved lines along the front face
    line1 = ring_shape(cx, cy + 0.2, 25.2, 17.4, 0.9, drop=0) & front
    line2 = ring_shape(cx, cy + 2.4, 26.6, 19.3, 0.9, drop=0) & front
    hp.engrave(cv.a, line1 | line2, 0.38)
    if grade == "epic":
        mark_glow(cv, glyph_marks(front, 31, every=5), st)
    if grade == "mythic":
        veins(cv, front, st, 32)
    # studs along the front
    for ang in (0.35, 0.75, 1.2, 1.94, 2.39, 2.79):
        px, py = cx + math.cos(ang) * 24.6, cy + math.sin(ang) * 17.4 + 0.6
        hp.rivet(cv.a, px - 1, py - 1, st["metal"], 2)
    # the front plate and its stone
    py = cy + 17
    if grade == "divine":
        cv.layer(wing(cx + 7, py - 3, 1, 1.15) | wing(cx - 7, py - 3, -1, 1.15), WING, "bone", seed=6)
    if grade == "legendary":
        cv.layer(rays(cx, py, 7, 12, 8, 0.22, phase=-math.pi / 2), st["metal"], st["mat"], seed=6)
    plate = hp.poly([(cx, py - 9), (cx + 9, py), (cx, py + 9), (cx - 9, py)], S)
    cv.layer(plate, st["metal"], st["mat"], seed=5, light_bias=0.1)
    stone = hp.shrink(plate, 2 if grade in ("common", "rare") else 3)
    if grade == "common":
        cv.layer(stone, st["gem"], "stone", seed=9, light_bias=0.2)
    else:
        crystal(cv, stone, st["gem"], seed=9)
    cv.seams(0.3)
    return cv


def stone(cv, mask, grade, seed):
    """The grade's stone in a setting: a plain stone for common, a cut gem above."""
    st = STYLE[grade]
    if grade == "common":
        cv.layer(mask, st["gem"], "stone", seed=seed, light_bias=0.15)
    else:
        crystal(cv, mask, st["gem"], seed=seed)


def marks(cv, grade, region, seed, every=5):
    """The grade's marks on the metal: glowing glyphs (epic), crimson veins (mythic)."""
    st = STYLE[grade]
    if grade == "epic":
        mark_glow(cv, glyph_marks(region, seed, every=every), st)
    if grade == "mythic":
        veins(cv, region, st, seed)


def halo_marks(cv, grade, cx, cy, r0, r1, keep, seed, wings_at=None, n=10):
    """Behind a centrepiece: sun rays (legendary), black thorns (mythic), small wings (divine)."""
    st = STYLE[grade]
    if grade == "legendary":
        cv.layer(rays(cx, cy, r0, r1, n, 0.17, phase=-math.pi / 2) & keep, st["metal"], st["mat"], seed=seed)
    if grade == "mythic":
        cv.layer(rays(cx, cy, r0, r1 - 1, max(4, n // 2 + 1), 0.12, phase=math.pi / 6) & keep, hp.hexc("2a1e24"), "obsidian", seed=seed)
    if grade == "divine" and wings_at is not None:
        (wx, wy), size = wings_at
        cv.layer(wing(cx + wx, wy, 1, size) | wing(cx - wx, wy, -1, size), WING, "bone", seed=seed)


def amulet(grade):
    """A medallion on a cord (iron) or a chain: a raised rim, an engraved field, a stone in the middle."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    if grade == "common":
        cord = hp.curve([(8, 2), (14, 16), (24, 27), (31, 30)], 2.2, S) | hp.curve([(56, 2), (50, 16), (40, 27), (33, 30)], 2.2, S)
        cv.layer(cord, hp.hexc("6a4630"), "leather", seed=3)
    else:
        flat, edge = chain([(7, 2), (12, 15), (22, 25), (31, 29)], link=3.8, width=1.7)
        flat2, edge2 = chain([(57, 2), (52, 15), (42, 25), (33, 29)], link=3.8, width=1.7)
        cv.layer(edge | edge2, st["metal"], st["mat"], seed=3, light_bias=-0.15)
        cv.layer(flat | flat2, st["metal"], st["mat"], seed=4)
    cv.layer(ring_shape(32, 31, 3.2, 2.8, 1.5, drop=0.2), st["metal"], st["mat"], seed=5)
    cx, cy, r = 32, 46, 13.5
    disc = hp.ellipse(cx, cy, r, r, S)
    halo_marks(cv, grade, cx, cy, r - 2, r + 6, ~disc, 6, wings_at=((r + 2, cy - 7), 1.05))
    cv.layer(disc, st["metal"], st["mat"], seed=7)
    field = hp.ellipse(cx, cy, r - 3, r - 3, S)
    cv.layer(field, hp.scale(st["metal"], 0.82), st["mat"], seed=8, light_bias=-0.1)
    hp.engrave(cv.a, ring_shape(cx, cy, r - 5.2, r - 5.2, 0.9, drop=0), 0.4)
    hp.engrave(cv.a, rays(cx, cy, 5.5, r - 3.5, 8, 0.07) & field, 0.3)
    stone(cv, hp.ellipse(cx, cy, 4.6, 4.6, S), grade, 9)
    marks(cv, grade, disc & ~field, 11, every=5)
    cv.seams(0.3)
    return cv


def torc(grade):
    """An open neck ring, twisted like rope, its two ends capped with knobs (stones from rare up)."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cx, cy = 32, 36
    gap = (np.abs(XX - cx) < 8.5) & (YY < cy - 8)
    band = ring_shape(cx, cy, 27, 21, 6.4, drop=2.2) & ~gap
    back = band & (YY < cy - 4)
    twist = np.sin((XX * 0.9 + YY * 1.25)) * 0.42
    cv.layer(band, st["metal"], st["mat"], seed=3, extra=twist + np.where(back, -0.4, 0.0))
    marks(cv, grade, band & ~back, 12, every=6)
    for sx in (-1, 1):
        kx, ky = cx + sx * 11.5, cy - 18.5
        halo_marks(cv, grade, kx, ky, 3.5, 8.5, ~hp.ellipse(kx, ky, 4.6, 4.6, S) & ~band, 6 + sx, n=8)
        knob = hp.ellipse(kx, ky, 4.8, 4.6, S)
        cv.layer(knob, st["metal"], st["mat"], seed=7 + sx)
        if grade != "common":
            stone(cv, hp.ellipse(kx, ky, 2.6, 2.5, S), grade, 9 + sx)
    if grade == "divine":
        cv.layer(wing(cx + 17, cy - 15, 1, 0.95) | wing(cx - 17, cy - 15, -1, 0.95), WING, "bone", seed=14)
    if grade in ("rare", "legendary", "divine"):
        hp.gem(cv.a, cx, cy + 19, 2.4, st["gem"])
    cv.seams(0.3)
    return cv


def hoop(grade):
    """A great hoop on a hook, beads round its lower curve and a stone at the bottom."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cx, cy, r = 32, 37, 17.5
    hook = hp.curve([(cx + 1, 21), (cx + 2, 13), (cx - 3, 7), (cx - 8, 8.5), (cx - 9, 14)], 2.4, S)
    cv.layer(hook, st["metal"], st["mat"], seed=3)
    hoop_ = ring_shape(cx, cy, r, r, 3.6, drop=0.0)
    halo_marks(cv, grade, cx, cy + r - 1, 4, 10.5, ~hp.ellipse(cx, cy, r, r, S) & (YY > cy + 6), 5, n=8,
               wings_at=((r - 1, cy - 4), 0.95))
    cv.layer(hoop_, st["metal"], st["mat"], seed=4, extra=np.where(YY < cy - 6, -0.3, 0.0))
    marks(cv, grade, hoop_, 13, every=4)
    for ang in (0.62, 1.05, 2.09, 2.52):
        bx, by = cx + math.cos(ang) * (r - 1.8), cy + math.sin(ang) * (r - 1.8)
        cv.layer(hp.ellipse(bx, by, 2.4, 2.4, S), st["metal"], st["mat"], seed=6, light_bias=0.2)
    stone(cv, hp.ellipse(cx, cy + r - 1.5, 4.4, 4.0, S), grade, 9)
    if grade in ("rare", "legendary", "divine"):
        hp.gem(cv.a, cx + 1, 22, 1.9, st["gem"])
    cv.seams(0.3)
    return cv


def ear_cuff(grade):
    """A cuff that climbs the ear's rim: a thick crescent set with small stones, a short chain and a drop below."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cx, cy = 37, 28
    cuff = ring_shape(cx, cy, 16, 22, 6.2, drop=0.0) & (XX < cx + 2)
    if grade == "divine":
        cv.layer(wing(cx - 18, cy - 15, -1, 0.95) | wing(cx - 18, cy + 11, -1, 0.85), WING, "bone", seed=5)
    cv.layer(cuff, st["metal"], st["mat"], seed=3, extra=np.where(XX > cx - 6, -0.25, 0.0))
    marks(cv, grade, cuff, 14, every=4)
    for ang in (2.3, 2.9, 3.5, 4.1):
        gx, gy = cx + math.cos(ang) * 13, cy + math.sin(ang) * 19
        if grade == "common":
            hp.rivet(cv.a, gx - 1, gy - 1, st["metal"], 2)
        else:
            hp.gem(cv.a, gx, gy, 1.8, st["gem"])
    flat, edge = chain([(cx - 4, cy + 20.5), (cx - 2, cy + 25), (cx, cy + 29)], link=3.2, width=1.5)
    cv.layer(edge | flat, st["metal"], st["mat"], seed=6)
    drop = teardrop(cx + 0.5, cy + 28, 63, 4.6)
    cv.layer(drop, st["metal"], st["mat"], seed=7)
    stone(cv, hp.shrink(drop, 1) & (YY > cy + 31), grade, 9)
    cv.seams(0.3)
    return cv


def signet(grade):
    """A seal ring: a broad flat face engraved with a crest (a small stone at its heart from rare up)."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cx, cy = 32, 44
    band_ = ring_shape(cx, cy, 20, 15, 5.4, drop=1.6)
    back = band_ & (YY < cy - 2)
    cv.layer(band_, st["metal"], st["mat"], seed=3, extra=np.where(back, -0.4, 0.0))
    marks(cv, grade, band_ & ~back, 21, every=6)
    fy = 21
    face = hp.poly([(cx - 9, fy - 9), (cx + 9, fy - 9), (cx + 12.5, fy - 4), (cx + 12.5, fy + 4), (cx + 9, fy + 9.5),
                    (cx - 9, fy + 9.5), (cx - 12.5, fy + 4), (cx - 12.5, fy - 4)], S)
    halo_marks(cv, grade, cx, fy, 9, 16, ~face & (YY < fy + 8), 5, n=12, wings_at=((12, fy + 1), 1.05))
    cv.layer(face, st["metal"], st["mat"], seed=4, light_bias=0.06)
    field = hp.shrink(face, 2)
    cv.layer(field, hp.scale(st["metal"], 0.86), st["mat"], seed=5, light_bias=-0.08)
    crest = hp.poly([(cx - 6, fy - 5), (cx + 6, fy - 5), (cx + 6, fy + 1), (cx, fy + 6.5), (cx - 6, fy + 1)], S)
    hp.engrave(cv.a, crest & ~hp.shrink(crest, 1), 0.45)
    hp.engrave(cv.a, (np.abs(XX - cx) < 0.6) & (YY > fy - 4) & (YY < fy + 5) | (np.abs(YY - (fy - 1.5)) < 0.6) & (np.abs(XX - cx) < 4.5), 0.35)
    if grade != "common":
        hp.gem(cv.a, cx, fy - 1.5, 2.2, st["gem"])
    marks(cv, grade, face & ~field, 22, every=5)
    cv.seams(0.3)
    return cv


def band(grade):
    """A broad band: two engraved lines round it and three small stones set across its front."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cx, cy = 32, 38
    band_ = ring_shape(cx, cy, 24, 19, 9.6, drop=3.4)
    back = band_ & (YY < cy - 4)
    cv.layer(band_, st["metal"], st["mat"], seed=3, extra=np.where(back, -0.45, 0.0))
    front = band_ & ~back
    hp.engrave(cv.a, ring_shape(cx, cy + 1.8, 21.6, 16.6, 0.9, drop=0) & front, 0.38)
    hp.engrave(cv.a, ring_shape(cx, cy + 4.4, 23.0, 18.4, 0.9, drop=0) & front, 0.38)
    marks(cv, grade, front, 31, every=5)
    halo_marks(cv, grade, cx, cy + 17, 5, 10, ~band_ & (YY > cy + 10), 5, n=8, wings_at=((14, cy + 13), 0.9))
    for dx in (-9, 0, 9):
        gx, gy = cx + dx, cy + 15.5 - abs(dx) * 0.22
        if grade == "common":
            hp.rivet(cv.a, gx - 1, gy - 1, st["metal"], 2)
        else:
            hp.gem(cv.a, gx, gy, 2.3 if dx == 0 else 1.8, st["gem"])
    cv.seams(0.3)
    return cv


def bangle(grade):
    """Two slim bangles worn together, small charms hanging from the front one."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    for i, (cx, cy) in enumerate(((29, 30), (35, 36))):
        b = ring_shape(cx, cy, 25, 18, 3.6, drop=1.5)
        back = b & (YY < cy - 3)
        cv.layer(b, st["metal"] if i == 1 else hp.scale(st["metal"], 0.9), st["mat"], seed=3 + i,
                 extra=np.where(back, -0.45, 0.0))
        marks(cv, grade, b & ~back, 41 + i, every=6)
    for k, ang in enumerate((1.15, 1.57, 1.99)):
        hx, hy = 35 + math.cos(ang) * 23.6, 36 + math.sin(ang) * 16.6
        cv.layer(ring_shape(hx, hy + 2.4, 1.6, 1.6, 0.9, drop=0), st["metal"], st["mat"], seed=6)
        charm = teardrop(hx, hy + 3.2, hy + 11 + (k == 1) * 2, 3.0 + (k == 1) * 0.6)
        if k == 1:
            halo_marks(cv, grade, hx, hy + 9, 3.5, 8, ~charm & (YY > hy + 5), 7, n=8, wings_at=((6.5, hy + 7), 0.8))
        cv.layer(charm, st["metal"], st["mat"], seed=8 + k)
        stone(cv, hp.shrink(charm, 1) & (YY > hy + 5), grade, 9 + k)
    cv.seams(0.3)
    return cv


def chainlet(grade):
    """A bracelet of heavy links round the wrist, its clasp at the back and a stamped tag hanging at the front."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cx, cy, rx, ry = 32, 30, 24, 15
    pts = [(cx + math.cos(t) * rx, cy + math.sin(t) * ry) for t in np.linspace(-math.pi / 2, 3 * math.pi / 2, 19)]
    flat, edge = chain(pts, link=4.6, width=2.3)
    back = YY < cy - 2
    cv.layer(edge & back, st["metal"], st["mat"], seed=3, light_bias=-0.3)
    cv.layer(flat & back, st["metal"], st["mat"], seed=4, light_bias=-0.25)
    cv.layer(edge & ~back, st["metal"], st["mat"], seed=5)
    cv.layer(flat & ~back, st["metal"], st["mat"], seed=6)
    marks(cv, grade, (flat | edge) & ~back, 51, every=4)
    ty = cy + ry + 2
    cv.layer(ring_shape(cx, ty, 2.0, 2.0, 1.0, drop=0), st["metal"], st["mat"], seed=7)
    tag = hp.poly([(cx - 6.5, ty + 2), (cx + 6.5, ty + 2), (cx + 6.5, ty + 10), (cx, ty + 14), (cx - 6.5, ty + 10)], S)
    halo_marks(cv, grade, cx, ty + 7, 6, 11, ~tag & (YY > ty), 8, n=8, wings_at=((9, ty + 4), 0.85))
    cv.layer(tag, st["metal"], st["mat"], seed=9, light_bias=0.08)
    hp.engrave(cv.a, hp.shrink(tag, 1) & ~hp.shrink(tag, 2), 0.35)
    if grade == "common":
        hp.engrave(cv.a, (np.abs(XX - cx) < 0.6) & (YY > ty + 4) & (YY < ty + 10), 0.4)
    else:
        hp.gem(cv.a, cx, ty + 6.5, 2.3, st["gem"])
    cv.seams(0.3)
    return cv


DRAW = {"pendant": pendant, "earring": earring, "ring": ring, "bracelet": bracelet, "amulet": amulet, "torc": torc,
        "hoop": hoop, "ear_cuff": ear_cuff, "signet": signet, "band": band, "bangle": bangle, "chain": chainlet}


# ------------------------------------------------------------------------------------------------- finishing

def dress(cv, grade, seed):
    a = cv.a.copy()
    st = STYLE[grade]
    if grade == "divine":
        solid = a[..., 3] >= 200
        up = np.zeros_like(solid); up[1:, :] = solid[:-1, :]
        left = np.zeros_like(solid); left[:, 1:] = solid[:, :-1]
        edge = solid & (~up | ~left)
        a[edge, :3] = (a[edge, :3] * 0.45 + np.array([255, 246, 214]) * 0.55).astype(np.uint8)
    return hp.finish(a, grade, st["accent"], st["accent2"], seed=seed)


def shimmer(img, grade):
    """A light sweep across the piece, then a rest: 16 frames stacked vertically."""
    a = np.array(img).astype(float)
    solid = a[:, :, 3] >= 255
    accent = np.array({"legendary": (255, 236, 170), "mythic": (255, 176, 150), "divine": (255, 255, 255)}[grade], float)
    d = XX * 0.8 + YY * 0.6
    frames = []
    for f in range(16):
        out = a.copy()
        if f < 10:
            pos = -6 + f * 9.5
            k = np.clip(1 - np.abs(d - pos) / 5.5, 0, 1) * solid
            out[..., :3] = out[..., :3] * (1 - 0.6 * k[..., None]) + accent * 0.6 * k[..., None]
        frames.append(out.astype(np.uint8))
    return Image.fromarray(np.vstack(frames))


def write(name, img, grade):
    tex = os.path.join(ITEM_OUT, name + ".png")
    meta = tex + ".mcmeta"
    if grade in ("legendary", "mythic", "divine"):
        shimmer(img, grade).save(tex)
        with open(meta, "w") as f:
            json.dump({"animation": {"frametime": 3 if grade == "legendary" else 2, "interpolate": False}}, f, indent=2)
            f.write("\n")
    else:
        img.save(tex)
        if os.path.exists(meta):
            os.remove(meta)
    with open(os.path.join(MODEL_OUT, name + ".json"), "w") as f:
        json.dump({"parent": "minecraft:item/generated", "textures": {"layer0": "beyondsolo:item/" + name}}, f, indent=2)
        f.write("\n")


def main():
    preview = None
    if "--preview" in sys.argv:
        preview = sys.argv[sys.argv.index("--preview") + 1]
    only = [k for k in KINDS if k in sys.argv[1:]] or KINDS
    sheet = Image.new("RGBA", (len(GRADES) * (S + 8) + 8, len(only) * (S + 8) + 8), (24, 26, 38, 255))
    for gi, grade in enumerate(GRADES):
        for ki, kind in enumerate(only):
            img = dress(DRAW[kind](grade), grade, seed=7 + gi * 5 + KINDS.index(kind))
            name = MATERIAL[grade] + "_" + kind
            if preview is None:
                write(name, img, grade)
            sheet.alpha_composite(img, (8 + gi * (S + 8), 8 + ki * (S + 8)))
    if preview:
        sheet.resize((sheet.width * 3, sheet.height * 3), Image.NEAREST).save(preview)
        print("preview", preview)
    else:
        print("wrote", len(GRADES) * len(only), "accessories")


if __name__ == "__main__":
    main()
