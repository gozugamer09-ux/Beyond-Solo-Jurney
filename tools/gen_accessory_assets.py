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
KINDS = ["pendant", "earring", "ring", "bracelet", "amulet", "torc", "hoop", "ear_cuff", "signet", "band", "bangle", "chain",
         "fang_necklace", "talisman", "shard_pendant", "stud", "feather_earring", "tassel_earring", "serpent_ring", "claw_ring",
         "thorn_ring", "bead_bracelet", "spiked_cuff", "charm_bracelet"]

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


# ------------------------------------------------------------------------------------------------- third batch

# the cord or silk a design hangs from, by grade (the cloaks' cloths)
CORD = {"common": hp.hexc("6a4630"), "rare": hp.hexc("1f3f7a"), "epic": hp.hexc("3a2a58"), "legendary": hp.hexc("9a1f1f"),
        "mythic": hp.hexc("2a1a20"), "divine": hp.hexc("d8ccb0")}
BONE = {"common": hp.hexc("e6dcc4"), "rare": hp.hexc("e8e2d4"), "epic": hp.hexc("d8d0e2"), "legendary": hp.hexc("f0e2c0"),
        "mythic": hp.hexc("c9bcae"), "divine": hp.hexc("f8f2e2")}


def taper(points, w0, w1):
    """A curved horn shape along points, w0 wide at the first point and w1 at the last."""
    m = np.zeros((S, S), bool)
    n = len(points)
    for i in range(n - 1):
        t0, t1 = i / (n - 1), (i + 1) / (n - 1)
        (x0, y0), (x1, y1) = points[i], points[i + 1]
        a = math.atan2(y1 - y0, x1 - x0) + math.pi / 2
        wa, wb = w0 + (w1 - w0) * t0, w0 + (w1 - w0) * t1
        ca, sa = math.cos(a), math.sin(a)
        m |= hp.poly([(x0 + ca * wa, y0 + sa * wa), (x1 + ca * wb, y1 + sa * wb), (x1 - ca * wb, y1 - sa * wb),
                      (x0 - ca * wa, y0 - sa * wa)], S)
    return m


def bezier(p0, p1, p2, n=12):
    return [((1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t * t * p2[0],
             (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t * t * p2[1]) for t in np.linspace(0, 1, n)]


def hang_chain(cv, st, grade, left, right):
    """The cord (iron) or the two chains a necklace hangs from."""
    if grade == "common":
        cv.layer(hp.curve(left, 2.0, S) | hp.curve(right, 2.0, S), CORD["common"], "leather", seed=3)
    else:
        f1, e1 = chain(left, link=3.8, width=1.7)
        f2, e2 = chain(right, link=3.8, width=1.7)
        cv.layer(e1 | e2, st["metal"], st["mat"], seed=3, light_bias=-0.15)
        cv.layer(f1 | f2, st["metal"], st["mat"], seed=4)


def fang_necklace(grade):
    """A cord of beast fangs: five curved fangs between beads along its lowest curve, the middle one capped in metal."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    path = [(6, 2), (10, 16), (19, 28), (32, 33), (45, 28), (54, 16), (58, 2)]
    root = lambda x: 33 - (x - 32) ** 2 * 0.0296
    fangs, caps = np.zeros((S, S), bool), np.zeros((S, S), bool)
    for x, ln, w in ((20, 11, 2.3), (26, 15, 2.6), (32, 20, 3.2), (38, 15, 2.6), (44, 11, 2.3)):
        y = root(x)
        sign = 0 if x == 32 else (1 if x > 32 else -1)
        tip = (x + sign * ln * 0.22, y + ln)
        fangs |= taper(bezier((x, y), (x + sign * ln * 0.05, y + ln * 0.6), tip, 10), w, 0.35)
        caps |= hp.ellipse(x, y + 1.2, w + 0.7, 1.7 if x != 32 else 2.4, S)
    halo_marks(cv, grade, 32, 46, 8, 15, ~fangs & (YY > 34), 6, wings_at=((8, 40), 1.0), n=9)
    if grade == "common":
        cv.layer(hp.curve(path, 2.0, S), CORD["common"], "leather", seed=3)
    else:
        flat, edge = chain(path, link=3.8, width=1.7)
        cv.layer(edge, st["metal"], st["mat"], seed=3, light_bias=-0.15)
        cv.layer(flat, st["metal"], st["mat"], seed=4)
    cv.layer(fangs, BONE[grade], "bone", seed=5, extra=np.where(YY > 46, -0.25, 0.0))
    cv.layer(caps, st["metal"], st["mat"], seed=6, light_bias=0.1)
    beads = np.zeros((S, S), bool)
    for x in (23, 29, 35, 41):
        beads |= hp.ellipse(x, root(x) - 0.2, 1.9, 1.9, S)
    cv.layer(beads, hp.hexc("8a6a46") if grade == "common" else st["metal"], "wood" if grade == "common" else st["mat"],
             seed=7, light_bias=0.15)
    marks(cv, grade, caps | fangs & (YY < 40), 8, every=4)
    if grade != "common":
        hp.gem(cv.a, 32, 34.5, 1.9, st["gem"])
    cv.seams(0.3)
    return cv


def talisman(grade):
    """A carved tablet on a knotted cord: a raised frame round a sunken field cut with a sigil, a tassel below."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cord = CORD[grade]
    cv.layer(hp.curve([(28, 15), (24, 8), (21, 1)], 1.8, S) | hp.curve([(36, 15), (40, 8), (43, 1)], 1.8, S), cord, "cloth", seed=2)
    tablet = hp.poly([(23, 17), (41, 17), (43, 19), (43, 45), (41, 47), (23, 47), (21, 45), (21, 19)], S)
    halo_marks(cv, grade, 32, 32, 13, 20, ~tablet, 3, wings_at=((13, 21), 1.05), n=12)
    tassel = hp.poly([(30, 50), (34, 50), (37, 63), (27, 63)], S)
    cv.layer(tassel, cord, "cloth", seed=4, extra=np.sin(XX * 2.1) * 0.35)
    cv.layer(hp.ellipse(32, 49.5, 2.8, 2.2, S), st["metal"], st["mat"], seed=5)
    cv.layer(tablet, st["metal"], st["mat"], seed=6)
    field = hp.shrink(tablet, 3)
    jade = hp.hexc("9aa49a") if grade == "common" else hp.scale(st["gem"], 0.78)
    cv.layer(field, jade, "stone", seed=7, light_bias=-0.05)
    sigil = (hp.thick_line((32, 22), (32, 42), 1.3, S) | hp.thick_line((26.5, 27), (37.5, 27), 1.2, S)
             | hp.thick_line((27, 37.5), (37, 37.5), 1.2, S)
             | (hp.poly([(32, 28), (36, 32), (32, 36), (28, 32)], S) & ~hp.poly([(32, 30), (34, 32), (32, 34), (30, 32)], S))) & field
    hp.engrave(cv.a, sigil, 0.5)
    if st["glow"] is not None:
        hp.glow_paint(cv.a, sigil, st["glow"], halo=0.3, core=False)
    frame = tablet & ~field
    marks(cv, grade, frame, 8, every=4)
    cv.layer(hp.ellipse(32, 15.5, 3.0, 2.4, S), st["metal"], st["mat"], seed=9, light_bias=0.1)
    if grade in ("rare", "legendary", "divine"):
        hp.gem(cv.a, 32, 18.5, 1.6, st["gem"])
    cv.seams(0.3)
    return cv


def shard_pendant(grade):
    """A long raw crystal bound in wire: a six-sided prism pointed at both ends under a cap, on a chain."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    hang_chain(cv, st, grade, [(8, 2), (14, 10), (24, 15), (31, 16)], [(56, 2), (50, 10), (40, 15), (33, 16)])
    cv.layer(ring_shape(32, 17.5, 2.8, 2.6, 1.4, drop=0.2), st["metal"], st["mat"], seed=5)
    shard = hp.poly([(32, 19), (38.5, 25), (38.5, 49), (32, 62), (25.5, 49), (25.5, 25)], S)
    halo_marks(cv, grade, 32, 40, 9, 16, ~shard, 6, wings_at=((10, 30), 1.0), n=10)
    color = hp.hexc("c9d0d8") if grade == "common" else st["gem"]
    crystal(cv, shard, color, seed=7)
    a = cv.a
    left = shard & (XX < 32)
    a[left, :3] = (a[left, :3] * 0.8).astype(np.uint8)
    ridge = shard & (np.abs(XX - 32) < 0.6) & (YY > 22)
    a[ridge, :3] = np.minimum(255, a[ridge, :3].astype(int) + 40).astype(np.uint8)
    wire = np.zeros((S, S), bool)
    for y in (31, 39):
        wire |= hp.thick_line((24.5, y), (39.5, y + 4), 1.3, S)
    wire &= hp.grow(shard, 1)
    cap = hp.poly([(27.5, 19), (36.5, 19), (39.5, 26), (24.5, 26)], S)
    cv.layer(wire, st["metal"], st["mat"], seed=8, light_bias=0.1)
    cv.layer(cap, st["metal"], st["mat"], seed=9)
    marks(cv, grade, cap, 10, every=3)
    cv.seams(0.3)
    return cv


def stud(grade):
    """A single stud: six metal petals round a cut stone, its post and clasp showing behind."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cx, cy = 30, 29
    post = hp.thick_line((cx, cy), (44, 43), 2.2, S)
    cv.layer(post, hp.scale(st["metal"], 0.85), st["mat"], seed=2)
    clasp = rot_ellipse(44, 43, 4.6, 2.4, math.pi / 4 + math.pi / 2) | rot_ellipse(44, 43, 2.2, 1.6, math.pi / 4)
    cv.layer(clasp, st["metal"], st["mat"], seed=3)
    petals = np.zeros((S, S), bool)
    for k in range(6):
        a = k * math.pi / 3 - math.pi / 2
        petals |= rot_ellipse(cx + math.cos(a) * 10, cy + math.sin(a) * 10, 6.6, 4.2, a)
    halo_marks(cv, grade, cx, cy, 16, 22, ~petals & ~post, 4, wings_at=((18, cy - 6), 1.1), n=12)
    cv.layer(petals, st["metal"], st["mat"], seed=4, extra=-0.25 * hp.ellipse(cx, cy, 13.5, 13.5, S))
    for k in range(6):
        a = k * math.pi / 3 - math.pi / 2
        hp.engrave(cv.a, hp.thick_line((cx + math.cos(a) * 9, cy + math.sin(a) * 9), (cx + math.cos(a) * 14.5, cy + math.sin(a) * 14.5),
                                       0.8, S) & petals, 0.3)
    marks(cv, grade, petals, 5, every=5)
    cv.layer(ring_shape(cx, cy, 9.2, 9.2, 1.8, drop=0), hp.scale(st["metal"], 1.1), st["mat"], seed=6)
    stone(cv, hp.ellipse(cx, cy, 7.4, 7.4, S), grade, 7)
    cv.seams(0.3)
    return cv


FEATHER = {"common": ("8a7a68", "4a3f36"), "rare": ("4f88d8", "1f3f7a"), "epic": ("7a58b8", "2a1a48"),
           "legendary": ("f0a03a", "9a1f1f"), "mythic": ("2e2228", "e01838"), "divine": ("f6f2e8", "86c6ff")}


def feather_earring(grade):
    """A hook, a bead and a long feather hanging from it, its barbs combed down to a darker tip."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cx = 26
    cv.layer(hp.curve([(cx + 1, 14), (cx + 2, 8), (cx - 3, 3.5), (cx - 8, 5), (cx - 9, 11)], 2.4, S), st["metal"], st["mat"], seed=3)
    # the vane: widest a little above its middle, notched on both sides
    x0, y0, x1, y1 = cx + 1.5, 21.0, cx + 15.0, 62.0
    L = math.hypot(x1 - x0, y1 - y0)
    ux, uy = (x1 - x0) / L, (y1 - y0) / L
    u = ((XX - x0) * ux + (YY - y0) * uy) / L
    v = (XX - x0) * -uy + (YY - y0) * ux
    w = 7.6 * np.sin(np.pi * np.clip(u, 0, 1) ** 0.75)
    notch = ((np.abs(v) > w * 0.55) & ((np.floor(u * 15 + (v > 0) * 0.5) % 4) == 0))
    vane = (u > 0.04) & (u < 1.0) & (np.abs(v) < w) & ~notch
    base, tip = (hp.hexc(c) for c in FEATHER[grade])
    halo_marks(cv, grade, cx + 1.5, 17, 4, 10, ~vane, 3, wings_at=((7, 15), 0.85), n=8)
    cv.layer(vane & (u < 0.72), base, "cloth", seed=4, extra=np.sin(u * 90 - np.abs(v) * 1.6) * 0.3 + np.where(v < 0, -0.15, 0.1))
    cv.layer(vane & (u >= 0.72), tip, "cloth", seed=5, extra=np.sin(u * 90 - np.abs(v) * 1.6) * 0.3 + np.where(v < 0, -0.15, 0.1))
    shaft = hp.thick_line((x0, y0), (x0 + (x1 - x0) * 0.98, y0 + (y1 - y0) * 0.98), 1.1, S)
    cv.layer(shaft, BONE[grade], "bone", seed=6, light_bias=0.2)
    if grade == "mythic":
        hp.glow_paint(cv.a, vane & (u > 0.8) & (np.abs(v) > w * 0.6), st["glow"], halo=0.3, core=False)
    bead = hp.ellipse(cx + 1.5, 17.5, 3.0, 3.0, S)
    if grade == "common":
        cv.layer(bead, st["metal"], st["mat"], seed=7, light_bias=0.15)
    else:
        crystal(cv, bead, st["gem"], seed=7)
    cv.layer(ring_shape(cx + 1.5, 21.5, 2.2, 1.6, 1.0, drop=0), st["metal"], st["mat"], seed=8)
    cv.seams(0.3)
    return cv


def tassel_earring(grade):
    """A hook, a bell-shaped cap, and strands of tiny beads falling from it to small drops."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cx = 32
    cv.layer(hp.curve([(cx + 1, 15), (cx + 2, 8), (cx - 3, 3.5), (cx - 8, 5), (cx - 9, 11)], 2.4, S), st["metal"], st["mat"], seed=3)
    cv.layer(ring_shape(cx + 1, 17.5, 2.2, 2.2, 1.2, drop=0.1), st["metal"], st["mat"], seed=4)
    cap = hp.poly([(cx - 3, 20), (cx + 5, 20), (cx + 8.5, 29), (cx - 6.5, 29)], S) | hp.ellipse(cx + 1, 29, 7.8, 2.3, S)
    halo_marks(cv, grade, cx + 1, 25, 9, 14, ~cap & (YY < 30), 5, wings_at=((10, 23), 0.95), n=9)
    strands, beads, drops = np.zeros((S, S), bool), np.zeros((S, S), bool), np.zeros((S, S), bool)
    gems = np.zeros((S, S), bool)
    # five strands fanning out from under the cap, the middle one longest, metal beads with a stone one every third
    for i, (x0, x1, ln) in enumerate(((cx - 4, cx - 9, 18), (cx - 1.5, cx - 4, 24), (cx + 1, cx + 1, 27),
                                      (cx + 3.5, cx + 6, 24), (cx + 6, cx + 11, 18))):
        y0, y1 = 30, 30 + ln
        strands |= hp.thick_line((x0, y0), (x1, y1), 0.55, S)
        for k in range(1, int((ln - 3) / 3.4) + 1):
            t = k * 3.4 / ln
            (gems if (k + i) % 3 == 0 else beads)[:] |= hp.ellipse(x0 + (x1 - x0) * t, y0 + ln * t, 1.25, 1.25, S)
        drops |= teardrop(x1, y1 - 1, y1 + 4.5, 1.9)
    cv.layer(strands, hp.scale(st["metal"], 0.8), st["mat"], seed=6)
    cv.layer(beads, st["metal"], st["mat"], seed=7, light_bias=0.2)
    gem_mat = "stone" if grade == "common" else "crystal"
    cv.layer(gems, st["gem"], gem_mat, seed=11, light_bias=0.2)
    cv.layer(drops, st["gem"], gem_mat, seed=8, light_bias=0.15)
    cv.layer(cap, st["metal"], st["mat"], seed=9, extra=np.where(np.abs(XX - cx - 1) < 1, 0.25, 0.0))
    marks(cv, grade, cap, 10, every=3)
    if grade in ("rare", "legendary", "divine"):
        hp.gem(cv.a, cx + 1, 24.5, 1.8, st["gem"])
    cv.seams(0.3)
    return cv


def serpent_ring(grade):
    """A serpent coiled round the finger: its scaled body is the band, its head rests on top with stone eyes, the tail
    crossing beneath."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cx, cy = 32, 43
    band = ring_shape(cx, cy, 20, 15, 5.4, drop=1.6)
    back = band & (YY < cy - 2)
    scales = (((XX.astype(int) + (YY.astype(int) // 2) * 2) % 4) == 0) & ((YY.astype(int) % 2) == 0)
    head = hp.poly([(10.5, 26), (14, 23.2), (24, 21.2), (33, 20.4), (39.5, 21.6), (43.5, 25.5), (41.5, 30), (32, 31),
                    (21, 30.6), (13.5, 28.8)], S)
    tongue = hp.thick_line((12, 26.4), (6.5, 26.8), 0.55, S) | hp.thick_line((6.5, 26.8), (3, 24.6), 0.55, S) | \
        hp.thick_line((6.5, 26.8), (3.4, 29.2), 0.55, S)
    halo_marks(cv, grade, 29, 24, 10, 16, ~head & ~tongue & (YY < 31), 2, wings_at=((15, 18), 1.0), n=10)
    cv.layer(band, st["metal"], st["mat"], seed=3, extra=np.where(back, -0.42, 0.0) + np.where(scales, -0.35, 0.0))
    tail = taper(bezier((43, 54), (51, 50), (55, 40), 10), 2.6, 0.4)
    cv.layer(tail, st["metal"], st["mat"], seed=4, extra=np.where(scales, -0.3, 0.0), light_bias=0.05)
    marks(cv, grade, band & ~back, 5, every=6)
    cv.layer(tongue, hp.hexc("c41e2e"), "leather", seed=5, light_bias=0.2)
    cv.layer(head, st["metal"], st["mat"], seed=6, light_bias=0.08, extra=np.where(scales & (XX > 27), -0.25, 0.0))
    # its mouth, the ridge over its eyes, and a nostril at the snout
    hp.engrave(cv.a, hp.thick_line((12.5, 27.3), (26, 28.9), 0.8, S) & head, 0.5)
    hp.engrave(cv.a, hp.ellipse(13.6, 25.2, 0.7, 0.6, S) & head, 0.5)
    # a viper's diamonds down the back of its head
    for dx in (29.5, 36):
        hp.engrave(cv.a, hp.poly([(dx - 3, 25.6), (dx, 23.2), (dx + 3, 25.6), (dx, 28)], S) & head, 0.3)
    for ex, ey in ((19.5, 24.2), (24.5, 23.4)):
        if grade == "common":
            cv.layer(hp.ellipse(ex, ey, 1.4, 1.2, S), hp.hexc("2a2a30"), "obsidian", seed=7)
        else:
            hp.gem(cv.a, ex, ey, 1.5, st["gem"])
    cv.seams(0.3)
    return cv


def claw_ring(grade):
    """A ring whose crown is a talon: four curved claws rising from the band grip a round stone."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cx, cy = 32, 45
    band = ring_shape(cx, cy, 19, 14, 5.0, drop=1.6)
    back = band & (YY < cy - 2)
    cv.layer(band, st["metal"], st["mat"], seed=3, extra=np.where(back, -0.4, 0.0))
    marks(cv, grade, band & ~back, 4, every=6)
    oy = 20
    orb = hp.ellipse(cx, oy, 9.2, 9.2, S)
    halo_marks(cv, grade, cx, oy, 11, 17, ~orb, 5, wings_at=((13, oy + 1), 1.05), n=10)
    rear = (taper(bezier((24.5, 32), (16.5, 22), (23, 10.5), 12), 2.6, 0.5)
            | taper(bezier((39.5, 32), (47.5, 22), (41, 10.5), 12), 2.6, 0.5))
    cv.layer(rear, st["metal"], st["mat"], seed=6, light_bias=-0.05)
    stone(cv, orb, grade, 7)
    front = (taper(bezier((28.5, 33), (23.5, 25.5), (27.5, 18.5), 10), 2.3, 0.45)
             | taper(bezier((35.5, 33), (40.5, 25.5), (36.5, 18.5), 10), 2.3, 0.45))
    socket = hp.ellipse(cx, 32.5, 8.5, 3.2, S)
    cv.layer(socket, st["metal"], st["mat"], seed=8)
    cv.layer(front, st["metal"], st["mat"], seed=9, light_bias=0.12)
    marks(cv, grade, socket | rear, 10, every=4)
    cv.seams(0.3)
    return cv


def thorn_ring(grade):
    """A band of twisted briar: thorns all along its outer edge and a closed bud between two leaves on top."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cx, cy, rx, ry = 32, 42, 20, 15
    band = ring_shape(cx, cy, rx, ry, 5.6, drop=1.5)
    back = band & (YY < cy - 2)
    thorns = np.zeros((S, S), bool)
    for k in range(14):
        a = -math.pi / 2 + 0.55 + k * (2 * math.pi - 1.1) / 13
        bx, by = cx + math.cos(a) * (rx - 0.5), cy + math.sin(a) * (ry - 0.5)
        tx, ty = cx + math.cos(a + 0.12) * (rx + 4.6), cy + math.sin(a + 0.12) * (ry + 4.2)
        side = (-math.sin(a), math.cos(a))
        thorns |= hp.poly([(bx + side[0] * 1.6, by + side[1] * 1.6), (tx, ty), (bx - side[0] * 1.6, by - side[1] * 1.6)], S)
    bud = hp.ellipse(cx, 24, 5.2, 6.2, S) | hp.poly([(cx - 3, 28), (cx + 3, 28), (cx, 33)], S)
    leaves = rot_ellipse(cx - 8, 28.5, 5.5, 2.3, 0.5) | rot_ellipse(cx + 8, 28.5, 5.5, 2.3, -0.5)
    halo_marks(cv, grade, cx, 24, 9, 15, ~bud & ~leaves & (YY < 30), 2, wings_at=((13, 22), 1.0), n=10)
    twist = np.sin(XX * 1.1 - YY * 0.9) * 0.45
    cv.layer(thorns & ~band, hp.scale(st["metal"], 0.9), st["mat"], seed=3, light_bias=0.05)
    cv.layer(band, st["metal"], st["mat"], seed=4, extra=twist + np.where(back, -0.4, 0.0))
    marks(cv, grade, band & ~back, 5, every=6)
    cv.layer(leaves, hp.scale(st["metal"], 0.92), st["mat"], seed=6, extra=np.where(np.abs(YY - 28.5) < 0.6, -0.4, 0.0))
    if grade == "common":
        cv.layer(bud, st["metal"], st["mat"], seed=7, light_bias=0.15)
    else:
        crystal(cv, bud, st["gem"], seed=7)
    sepals = hp.poly([(cx - 5, 26), (cx + 5, 26), (cx + 2.5, 32), (cx - 2.5, 32)], S) & ~hp.ellipse(cx, 23, 4.2, 4.6, S)
    cv.layer(sepals, st["metal"], st["mat"], seed=8)
    cv.seams(0.3)
    return cv


def bead_bracelet(grade):
    """A loop of round beads on a cord, large and small in turn, a metal spacer at the front and a tasselled bead."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cx, cy, rx, ry = 32, 31, 25, 17
    big, small = [], []
    for k in range(18):
        a = k * 2 * math.pi / 18 + math.pi / 2
        x, y = cx + math.cos(a) * rx, cy + math.sin(a) * ry
        (big if k % 2 == 0 else small).append((x, y, math.sin(a)))
    def beads(lst, r, front):
        m = np.zeros((S, S), bool)
        for x, y, s in lst:
            if (s > -0.15) == front:
                m |= hp.ellipse(x, y, r * (1 + 0.12 * s), r * (1 + 0.12 * s), S)
        return m
    stonecol = hp.hexc("8a6a46") if grade == "common" else st["gem"]
    stonemat = "wood" if grade == "common" else "stone"
    for front in (False, True):
        bias = 0.0 if front else -0.3
        cv.layer(beads(small, 2.0, front), st["metal"], st["mat"], seed=3 + front, light_bias=bias)
        cv.layer(beads(big, 3.5, front), stonecol, stonemat, seed=5 + front, light_bias=bias + 0.12)
    spacer = hp.ellipse(cx, cy + ry, 3.6, 4.4, S)
    halo_marks(cv, grade, cx, cy + ry + 6, 5, 10, YY > cy + ry + 2, 7, wings_at=((8, cy + ry + 1), 0.9), n=8)
    tassel = hp.poly([(cx - 1.5, cy + ry + 4), (cx + 1.5, cy + ry + 4), (cx + 3.5, 63), (cx - 3.5, 63)], S)
    cv.layer(tassel, CORD[grade] if grade != "common" else hp.hexc("9a2a2a"), "cloth", seed=8, extra=np.sin(XX * 2.3) * 0.35)
    cv.layer(spacer, st["metal"], st["mat"], seed=9, extra=np.where(np.abs(YY - cy - ry) < 0.7, -0.4, 0.0))
    marks(cv, grade, spacer, 10, every=3)
    if grade in ("rare", "legendary", "divine"):
        hp.gem(cv.a, cx, cy + ry, 1.7, st["gem"])
    cv.seams(0.3)
    return cv


def spiked_cuff(grade):
    """A broad open cuff of hammered metal, open at the back, conical spikes and rivets along its front."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cx, cy, rx, ry = 32, 33, 27, 19
    gap = (np.abs(XX - cx) < 7) & (YY < cy - 6)
    band = ring_shape(cx, cy, rx, ry, 9.5, drop=3.6) & ~gap
    back = band & (YY < cy - 3)
    spikes = np.zeros((S, S), bool)
    for k in range(7):
        a = 0.32 + k * (math.pi - 0.64) / 6
        bx, by = cx + math.cos(a) * (rx - 4.5), cy + math.sin(a) * (ry - 3.2)
        nx, ny = math.cos(a) / rx, math.sin(a) / ry
        n = math.hypot(nx, ny)
        nx, ny = nx / n, ny / n
        side = (-ny, nx)
        spikes |= hp.poly([(bx + side[0] * 2.6, by + side[1] * 2.6), (bx + nx * 8.5, by + ny * 8.5), (bx - side[0] * 2.6, by - side[1] * 2.6)], S)
    cv.layer(band, st["metal"], st["mat"], seed=3, extra=np.where(back, -0.42, 0.0))
    front = band & ~back
    hp.engrave(cv.a, (ring_shape(cx, cy + 0.6, rx - 1.6, ry - 1.4, 0.8, drop=0) | ring_shape(cx, cy + 3.0, rx - 0.6, ry + 1.4, 0.8, drop=0)) & front, 0.35)
    marks(cv, grade, front, 4, every=6)
    for k in range(6):
        a = 0.32 + (k + 0.5) * (math.pi - 0.64) / 6
        hp.rivet(cv.a, cx + math.cos(a) * (rx - 4.5) - 1, cy + math.sin(a) * (ry - 3.2) - 1, st["metal"], 2)
    if grade == "divine":
        cv.layer(wing(cx + 8, cy + ry + 2, 1, 0.9) | wing(cx - 8, cy + ry + 2, -1, 0.9), WING, "bone", seed=6)
    cv.layer(spikes, hp.scale(st["metal"], 1.12), st["mat"], seed=7, light_bias=0.1)
    for sx in (-1, 1):
        cv.layer(hp.ellipse(cx + sx * 8.5, cy - 9.5, 3.0, 2.8, S), st["metal"], st["mat"], seed=8, light_bias=-0.1)
    if grade in ("rare", "legendary", "divine"):
        hp.gem(cv.a, cx, cy + ry - 2.5, 2.4, st["gem"])
    cv.seams(0.3)
    return cv


def charm_bracelet(grade):
    """A fine chain round the wrist hung with five charms: a crescent, a star, a stone, a key and a little shield."""
    st = STYLE[grade]
    cv = hp.Canvas(S)
    cx, cy, rx, ry = 32, 27, 25, 15
    pts = [(cx + math.cos(a) * rx, cy + math.sin(a) * ry) for a in np.linspace(math.pi, 3 * math.pi, 26)]
    flat, edge = chain(pts, link=3.4, width=1.5)
    back = YY < cy - 1
    cv.layer((edge | flat) & back, st["metal"], st["mat"], seed=3, light_bias=-0.35)
    cv.layer(edge & ~back, st["metal"], st["mat"], seed=4, light_bias=-0.15)
    cv.layer(flat & ~back, st["metal"], st["mat"], seed=5)
    halo_marks(cv, grade, cx, cy + ry + 9, 6, 11, YY > cy + ry + 2, 6, wings_at=((10, cy + ry + 6), 0.85), n=8)
    for i, a in enumerate((0.55, 1.05, 1.5708, 2.09, 2.59)):
        px, py = cx + math.cos(a) * rx, cy + math.sin(a) * ry
        cv.layer(ring_shape(px, py + 2.2, 1.5, 1.5, 0.9, drop=0), st["metal"], st["mat"], seed=6 + i)
        qy = py + 8
        if i == 0:
            m = hp.ellipse(px, qy, 4.6, 4.6, S) & ~hp.ellipse(px + 2.2, qy - 1.4, 3.9, 3.9, S)
            cv.layer(m, st["metal"], st["mat"], seed=12)
        elif i == 1:
            m = rays(px, qy, 1.9, 4.9, 5, 0.42, phase=-math.pi / 2) | hp.ellipse(px, qy, 2.3, 2.3, S)
            cv.layer(m, hp.scale(st["metal"], 1.1), st["mat"], seed=13, light_bias=0.1)
            if st["glow"] is not None:
                hp.glow_paint(cv.a, hp.ellipse(px, qy, 1.2, 1.2, S), st["glow"], halo=0.4, core=False)
        elif i == 2:
            m = teardrop(px, qy - 4.5, qy + 6.5, 4.0)
            stone(cv, m, grade, 14)
        elif i == 3:
            m = hp.thick_line((px, qy - 3.5), (px, qy + 5), 1.4, S) | ring_shape(px, qy - 4.8, 2.4, 2.2, 1.2, drop=0)
            m |= hp.thick_line((px, qy + 3.5), (px + 2.6, qy + 3.5), 1.2, S) | hp.thick_line((px, qy + 1.2), (px + 2, qy + 1.2), 1.1, S)
            cv.layer(m, st["metal"], st["mat"], seed=15)
        else:
            m = hp.poly([(px - 3.6, qy - 4), (px + 3.6, qy - 4), (px + 3.6, qy + 1), (px, qy + 5), (px - 3.6, qy + 1)], S)
            cv.layer(m, st["metal"], st["mat"], seed=16)
            if grade != "common":
                hp.gem(cv.a, px, qy - 0.5, 1.5, st["gem"])
    marks(cv, grade, (flat | edge) & ~back, 17, every=4)
    cv.seams(0.3)
    return cv


DRAW = {"pendant": pendant, "earring": earring, "ring": ring, "bracelet": bracelet, "amulet": amulet, "torc": torc,
        "hoop": hoop, "ear_cuff": ear_cuff, "signet": signet, "band": band, "bangle": bangle, "chain": chainlet,
        "fang_necklace": fang_necklace, "talisman": talisman, "shard_pendant": shard_pendant, "stud": stud,
        "feather_earring": feather_earring, "tassel_earring": tassel_earring, "serpent_ring": serpent_ring,
        "claw_ring": claw_ring, "thorn_ring": thorn_ring, "bead_bracelet": bead_bracelet, "spiked_cuff": spiked_cuff,
        "charm_bracelet": charm_bracelet}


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
