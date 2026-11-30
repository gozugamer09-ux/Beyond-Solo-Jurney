#!/usr/bin/env python3
"""
Gate bosses built with the creature kit (gen_creatures.py, creature_skins.py): models, animations and a skin per gate
rank (e, d, c, b, a, s), painted on the model like the gate creatures. The older bosses are made by
gen_enemy_assets.py (the brute by gen_gate_assets.py).

- serpent: a great horned serpent rearing out of its coils under a spread hood with false eyes of light (lunge, venom
  spit, tail lash, burrow, call its brood)
- chieftain: a tusked warchief under a banner of skulls, a cleaver as long as a man (chop, whirl, leap, war cry)

Run from the repo root:   python3 tools/gen_gate_bosses.py               (both)
                          python3 tools/gen_gate_bosses.py serpent       (only one)
Look at one without the game:  python3 tools/preview_model.py boss_serpent_d

Conventions as in gen_creatures.py: 16 units are one block (before MODEL_SCALE), the front is -z, +x is the boss's
left; a positive x rotation tilts a bone's top towards the front, a positive z rotation tilts it towards +x. Animated
rotations add to a bone's rest rotation; positions replace and are in design units (write_anims scales them).
"""
import math
import os
import sys

import numpy as np

sys.path.insert(0, os.path.dirname(__file__))
import gen_creatures as GC  # noqa: E402
import gen_enemy_assets as G  # noqa: E402
import creature_skins as CS  # noqa: E402
import solid_skins as S  # noqa: E402
from gen_gate_assets import PALETTES, RANKS, ease_in, ease_in_out, ease_out_back, window  # noqa: E402
from gen_creatures import (anim, biped_walk, curl, eyes, hold, limb, mirror_x, rot, sin01, snap, sockets, wave)  # noqa: E402

# drawn bigger than they are built (the kit's details stay in the creatures' units)
G.MODEL_SCALE["boss_serpent"] = 2.0
G.MODEL_SCALE["boss_chieftain"] = 1.5


class BossBody(GC.Body):
    """A boss's model while it is built: as a creature's, but one skin per gate rank instead of per affinity."""

    def __init__(self, name, seed):
        self.name = name
        self.uvs, self.size = G.save_textures(name, [(r, r) for r in RANKS], lambda rng, r: {"rank": r}, seed)
        self.m = G.Model(self.uvs)


def register(name, palette_fn, density=4.0, ground=0.0):
    """Paints the boss with the creature kit; palette_fn(rank) gives its colours at a rank."""
    S.PAINTERS[name] = dict(painter=CS.painter(GC.features, ground=ground), palette=lambda base: palette_fn(base["rank"]),
                            density=density, levels=CS.LEVELS, prepare=CS.prepare_boxes)


def rank_pal(rank, ramps, extra=None):
    """The boss's colours at a rank: its light (eyes, marks, venom) in the rank's colour. ramps: {name: mid colour or a
    ramp}; '_d' and '_l' companions are made for plain colours as the creatures' are."""
    return GC.pal("plain", PALETTES[rank]["glow"], ramps, tinted=(), extra=extra)


def by_rank(rank, table):
    """A colour picked for each rank: table is six colours, E to S."""
    return tuple(table[RANKS.index(rank)])


def horn(B, base, pts, r="horn", **kw):
    """A horn, spine or tusk as a chain of tapering segments (gen_creatures.limb) shaded from a dark root to a pale tip
    along the whole of it, not segment by segment. pts: [(x, y, z, thickness, {spec})...]."""
    lens, prev = [], base
    for pt in pts:
        lens.append(math.dist(prev, pt[:3]))
        prev = pt[:3]
    total, done, out = sum(lens), 0.0, []
    for pt, ln in zip(pts, lens):
        spec = dict(pt[4]) if len(pt) > 4 else {}
        spec["kr"] = (done / total, (done + ln) / total)
        out.append((*pt[:4], spec))
        done += ln
    return limb(B, base, out, "horn", r=r, **kw)


# ============================================================================================= the serpent

# the coils, from the neck back: (length, width, turn from the one before, raised by). The first five lie in a loop
# on the ground behind the neck, the last three ride up over the start of it and the tail hangs off the side.
COILS = ((7.6, 7.6, -70, 0.0), (7.4, 7.3, 72, 0.0), (7.2, 7.0, 72, 0.0), (6.8, 6.6, 72, 0.0), (6.4, 6.0, 70, 0.0),
         (5.8, 5.2, 58, 3.6), (5.2, 4.2, 52, 4.4), (4.8, 3.2, 40, 4.0))
Z0 = 4.0            # where the coils start: the pile's middle and the neck stand on the entity


def serpent_marks(f, p, s):
    """Broad chevrons across the back pointing to the head, a band colour edged in black, ragged at their edges with
    the scales showing through, fading out down the flanks before the belly."""
    if f.face == "down":
        return
    period = s.get("period", 5.6)
    coord = f.Z - s.get("mz0", 0.0) + 0.75 * np.abs(f.X)
    k = np.floor(coord / period)
    d = np.abs(coord - (k + 0.5) * period)
    half = 0.95 + 0.22 * CS.jag(f.X * 2 + f.Y, 9, 0.6)
    on = d < half
    rim = (d >= half) & (d < half + 0.36)
    if f.wall:
        if not f.side:
            return
        low = f.Y > f.bottom + 0.4 * (f.top - f.bottom)
        on &= low
        rim &= low
    n = CS.fbm3(f.X * 2.2, f.Y * 2.2, f.Z * 2.2, 13, 2)
    p.over("black", 0.12, rim)
    p.over("band", 0.4 + (n - 0.5) * 0.3 + 0.12 * (d < half * 0.45), on)


def hood_width(v):
    """How far out a hood flap reaches (0 at the neck .. 1 at its widest) at v, 0 by the head .. 1 at its foot: round at
    the top, widest a third of the way down, narrowing into the neck."""
    v = np.clip(v, 0, 1)
    up = 0.62 + 0.38 * np.sin(np.pi / 2 * np.clip(v / 0.36, 0, 1))
    down = 1 - 0.9 * np.clip((v - 0.36) / 0.64, 0, 1) ** 1.5
    return np.where(v < 0.36, up, down)


def hood_shape(f, p, s):
    """Cuts a hood flap's broad faces to its outline (its walls are not drawn) and rims it in black."""
    if f.face not in ("up", "down"):
        return
    x0, x1 = s["span_x"]
    z0, z1 = s["span_z"]
    u = (np.abs(f.X) - x0) / (x1 - x0)
    v = (f.Z - z0) / (z1 - z0)
    w = hood_width(v)
    top = np.clip((0.1 - v) / 0.1, 0, 1)
    edge = w * np.sqrt(np.clip(1 - top ** 2, 0, 1))
    p.over("black", 0.16, (u > edge - 0.05) & (u <= edge))
    p.cut(u <= edge)


def serpent():
    """A great serpent rearing out of its coils: black-green scales with a row of pale diamonds down its back, a
    belly of broad plates, a spread hood pale in front with two false eyes of light and a fringe of spines, a wedge of
    a head under heavy brows with two eyes a side, swept-back horns like a crown, glands of venom glowing at the
    hinge of its jaws, two long fangs dripping light, a forked tongue, a spined tail."""
    name = "boss_serpent"
    B = BossBody(name, 5100)
    box = B.box
    sc = dict(size=1.1, seed=36, scale_k=0.6, seam_k=0.8, ventral=True)
    marks = dict(fx=serpent_marks)
    B.bone("root", None, [0, 0, 0])
    # --- the coils: a loop on the ground and the tail riding up over it
    prev, z = "root", Z0
    for i, (ln, w, yaw, dy) in enumerate(COILS):
        h = w * 0.84
        cy = dy + h / 2
        cubes = [B.bar(0, cy, z - min(1.4, w * 0.2), z + ln + 0.6, w, h, "scales", zone="back", split=(0.55, 0.32), dir=-1,
                       **sc, **marks)]
        if i < len(COILS) - 1:
            # a spine on the ridge of the back, leaning back
            zm = z + ln * 0.5
            cubes += horn(B, (0, dy + h - 0.2, zm), [(0, dy + h + 1.1 * w / 7, zm + 0.8, 0.9 * w / 7 + 0.3),
                                                    (0, dy + h + 2.0 * w / 7, zm + 1.8, 0.5 * w / 7 + 0.2)], r="spine", skip=("down",))
        else:
            # the tail ends in a spike of bone with a barb to each side
            cubes += horn(B, (0, cy, z + ln + 0.2), [(0, cy + 0.2, z + ln + 2.4, 1.3), (0, cy + 0.3, z + ln + 4.8, 0.7)], r="spine")
            for sx in (-1, 1):
                cubes += horn(B, (sx * 0.4, cy, z + ln + 1.6), [(sx * 1.4, cy + 0.1, z + ln + 2.8, 0.55)], r="spine")
        B.bone(f"coil{i}", prev, [0, cy, z], cubes, rot=[0, yaw, 0])
        prev, z = f"coil{i}", z + ln
    # --- the neck, rearing up from the front of the loop in three lengths, leaning forward then upright
    nz = Z0 + 0.4
    n1, n2, n3 = nz - 8.0, nz - 15.4, nz - 21.8          # where each length ends along the straight chain
    B.bone("neck", "root", [0, 3.2, nz], [
        B.bar(0, 3.2, n1 - 0.6, nz + 1.6, 7.0, 6.2, "scales", zone="back", split=(0.55, 0.32), dir=-1, **sc, **marks, mz0=nz),
        *horn(B, (0, 6.1, nz - 4.0), [(0, 7.5, nz - 3.4, 1.0), (0, 8.6, nz - 2.6, 0.55)], r="spine", skip=("down",)),
    ], rot=[-42, 0, 0])
    B.bone("neck2", "neck", [0, 3.2, n1], [
        B.bar(0, 3.2, n2 - 0.6, n1 + 0.6, 6.4, 5.6, "scales", zone="back", split=(0.55, 0.32), dir=-1, **sc, **marks, mz0=nz),
        *horn(B, (0, 5.8, n1 - 3.8), [(0, 7.1, n1 - 3.2, 0.9), (0, 8.1, n1 - 2.4, 0.5)], r="spine", skip=("down",)),
    ], rot=[-34, 0, 0])
    # the hood: a broad middle on the upper neck and a flap to each side angled forward, pale in front with dark bars
    # across it and a false eye of light on each flap, dark behind with a spectacle of light; spines along its rim
    hz0, hz1 = n3 - 0.6, n3 + 13.0        # its top (by the head) and its foot, along the upright neck
    bars = [dict(pts=[(-12.0, zz), (12.0, zz)], w=0.8, ramp="hood_d", tone=0.3, faces=("down",)) for zz in (hz1 - 2.4, hz1 - 4.6, hz1 - 6.8)]
    ocelli = []
    for sx in (-1, 1):
        cx, cz = sx * 7.4, hz0 + 4.6
        ring = [(cx + 1.6 * math.cos(t * math.pi / 8), cz + 1.25 * math.sin(t * math.pi / 8)) for t in range(17)]
        ocelli.append(dict(pts=ring, w=0.46, halo=0.75, faces=("down",)))
        ocelli.append(dict(pts=[(cx - 0.4, cz + 0.1), (cx + 0.4, cz - 0.1)], w=0.6, halo=0.5, faces=("down",)))
    ring_b = [[(sx * 2.0 + 1.1 * math.cos(t * math.pi / 6), hz0 + 5.0 + 0.9 * math.sin(t * math.pi / 6)) for t in range(13)] for sx in (-1, 1)]
    spectacle = [dict(pts=r_, w=0.38, halo=0.6, faces=("up",)) for r_ in ring_b] + [
        dict(pts=[(-0.9, hz0 + 5.2), (-0.3, hz0 + 4.6), (0.3, hz0 + 4.6), (0.9, hz0 + 5.2)], w=0.34, halo=0.5, faces=("up",))]
    hsc = {**sc, "ventral": False}
    B.bone("neck3", "neck2", [0, 3.2, n2], [
        B.bar(0, 3.2, n3, n2 + 0.6, 5.8, 5.2, "scales", zone="back", split=(0.55, 0.32), dir=-1, **sc, **marks, mz0=nz),
        B.c([-4.6, 5.45, hz0], [9.2, 0.7, hz1 - hz0], "scales", r="hood", zone="back", **hsc, facepaint=bars, lines=spectacle),
    ], rot=[-14, 0, 0])
    for side, sx in (("right", -1), ("left", 1)):
        fo, fs = [4.4, 5.5, hz0 + 0.6], [7.2, 0.55, hz1 - hz0 - 1.6]
        shape = dict(fx=hood_shape, span_x=(fo[0], fo[0] + fs[0]), span_z=(fo[2], fo[2] + fs[2]))
        flap = [B.c(mirror_x(fo, fs, sx), fs, "scales", r="hood", zone="back", **hsc, **shape, facepaint=bars, lines=ocelli,
                    skip=("north", "south", "east", "west"))]
        # spines along its rim, fanning out
        for j, v in enumerate((0.08, 0.22, 0.38, 0.55)):
            zz = fo[2] + v * fs[2]
            xe = fo[0] + fs[0] * float(hood_width(v)) - 0.5
            flap += horn(B, (sx * xe, 5.75, zz), [(sx * (xe + 1.3), 5.9, zz + 0.4 + 0.5 * j, 0.75), (sx * (xe + 2.4), 6.0, zz + 1.0 + 0.9 * j, 0.42)],
                         r="spine")
        B.bone(f"hood_{side}", "neck3", [sx * 4.4, 5.8, hz0 + 5.0], flap, rot=[0, 0, sx * 20])
    # --- the head: a wedge, broad over the hinge of its jaws and narrowing to the snout
    hp = n3 + 0.4                          # the head's pivot along the neck
    mask = [dict(pts=[(hp - 13.6, 4.7), (hp - 8.6, 5.0), (hp - 4.6, 4.3)], w=1.5, ramp="black", tone=0.14, faces=("west", "east"))]
    eye_s = [dict(x=hp - 6.0, y=5.0, r=(1.3, 0.82), face=fc, slant=0.32, pupil="slit") for fc in ("west", "east")]
    eye_s += [dict(x=hp - 3.4, y=5.5, r=(0.62, 0.42), face=fc, slant=0.3, pupil="slit") for fc in ("west", "east")]
    mouth = [dict(faces=("down",), ramp="mouth", tone=0.3)]
    hs = dict(zone="back", split=(0.42, 0.28), **sc)
    head = [
        box(0, 4.0, hp - 3.6, 8.4, 4.6, 7.2, "scales", **hs, facepaint=mask, eyes=eye_s, paint_faces=mouth,
            grooves=[dict(faces=("up",), pts=[(0.0, 0.0), (0.0, 0.62)], w=1.1, k=0.16, lip=0.05),
                     dict(faces=("up",), pts=[(-0.6, 0.32), (0.6, 0.32)], w=1.1, k=0.14, lip=0.05)]),
        box(0, 3.8, hp - 8.6, 6.6, 4.0, 3.0, "scales", **hs, facepaint=mask, paint_faces=mouth,
            grooves=[dict(faces=("up",), pts=[(0.0, 0.0), (0.0, 1.0)], w=1.0, k=0.14, lip=0.05)]),
        box(0, 3.5, hp - 11.5, 4.8, 3.4, 3.0, "scales", **hs, facepaint=mask, paint_faces=mouth,
            holes=[dict(x=1.0, y=4.4, r=(0.36, 0.26)), dict(x=-1.0, y=4.4, r=(0.36, 0.26))]),
        # heavy brows over the eyes, low at the front and inside: a scowl
        *[box(sx * 2.7, 6.45, hp - 5.2, 2.7, 1.0, 5.6, "scales", r="scale_d", **sc, pivot=[sx * 2.7, 6.45, hp - 2.6], rot=[8, 0, sx * -12])
          for sx in (-1, 1)],
        # a crown: two horns swept back from the brow and a short one before each, black at the root, pale at the tip
        *[c_ for sx in (-1, 1) for c_ in horn(B, (sx * 2.8, 6.2, hp - 2.2), [
            (sx * 3.7, 8.4, hp + 0.6, 1.9), (sx * 4.5, 9.7, hp + 3.8, 1.35), (sx * 4.9, 10.1, hp + 6.8, 0.8)], ridged=5)],
        *[c_ for sx in (-1, 1) for c_ in horn(B, (sx * 3.0, 6.6, hp - 5.0), [(sx * 3.6, 8.0, hp - 4.0, 0.9), (sx * 3.9, 8.8, hp - 2.8, 0.5)])],
        # glands of venom at the hinge of the jaws, veins of light over them
        *[box(sx * 4.45, 2.9, hp - 1.6, 1.5, 2.4, 3.4, "skin", r="gland", seed=61, mottle=0.12, blotch=0.2,
              lines=[dict(pts=[(hp - 3.0, 2.2), (hp - 2.2, 3.0), (hp - 1.2, 3.3), (hp - 0.3, 3.9)], w=0.28, halo=0.6, faces=("west", "east")),
                     dict(pts=[(hp - 2.6, 3.9), (hp - 1.6, 3.2)], w=0.22, halo=0.5, faces=("west", "east"))]) for sx in (-1, 1)],
        # two long fangs, bent back, a drop of venom shining at each tip
        *[B.c([sx * 1.4 - 0.42, -0.3, hp - 12.9], [0.84, 3.4, 0.84], "horn", r="fang", tip="-y", pivot=[sx * 1.4, 2.0, hp - 12.5], rot=[8, 0, 0])
          for sx in (-1, 1)],
        *[B.c([sx * 1.4 - 0.27, -0.85, hp - 12.75], [0.54, 0.6, 0.54], "glow", pivot=[sx * 1.4, 2.0, hp - 12.5], rot=[8, 0, 0]) for sx in (-1, 1)],
        # rows of small teeth along the upper jaw, seen when it gapes
        *[B.c([sx * 2.6 - 0.15, 1.1, hp - 10.6], [0.3, 0.8, 7.0], "teeth", n=7, fangs=0, up=True, skip=("up", "down", "north", "south"))
          for sx in (-1, 1)],
    ]
    B.bone("head", "neck3", [0, 3.0, hp], head, rot=[98, 0, 0])
    B.bone("jaw", "head", [0, 1.8, hp - 1.0], [
        box(0, 1.15, hp - 6.25, 6.0, 1.3, 10.3, "scales", r="scale_l", **{**sc, "ventral": False},
            paint_faces=[dict(faces=("up",), ramp="mouth", tone=0.36)]),
        *[B.c([sx * 2.45 - 0.15, 1.75, hp - 10.6], [0.3, 0.6, 6.4], "teeth", n=6, fangs=0, up=False, skip=("up", "down", "north", "south"))
          for sx in (-1, 1)],
        B.c([-0.3, 1.6, hp - 13.6], [0.6, 0.4, 3.2], "skin", r="tongue", marks=0.0, seed=81),
        *[B.c([sx * 0.42 - 0.16, 1.62, hp - 15.0], [0.32, 0.36, 1.5], "skin", r="tongue", marks=0.0, seed=82, pivot=[sx * 0.12, 1.8, hp - 13.6],
              rot=[0, sx * 20, 0]) for sx in (-1, 1)],
    ], rot=[4, 0, 0])

    def palette(rank):
        scale = by_rank(rank, [(60, 66, 50), (40, 64, 36), (34, 62, 76), (58, 44, 78), (80, 60, 34), (78, 26, 32)])
        band = by_rank(rank, [(190, 170, 110), (206, 176, 70), (150, 206, 214), (206, 168, 226), (236, 196, 110), (226, 120, 90)])
        return rank_pal(rank, {
            "scale": scale, "scale_d": CS.mix(scale, (6, 8, 8), 0.62), "scale_l": CS.mix(band, (226, 218, 196), 0.55),
            "hood": CS.mix(scale, (20, 20, 20), 0.15), "hood_d": (12, 14, 12), "hood_l": CS.mix(band, (232, 222, 196), 0.42), "band": band,
            "spine": (34, 30, 28), "horn": (36, 30, 26), "fang": (236, 230, 210), "tongue": (150, 30, 44),
            "gland": CS.mix(PALETTES[rank]["glow"], (120, 110, 60), 0.45),
        })
    register(name, palette, density=4.0)
    B.write(4.8, 2.6, 1.2)

    A = {}
    coils = [f"coil{i}" for i in range(len(COILS))]
    necks = ("neck", "neck2", "neck3")

    def tongue(t, every, start=0.0):
        """The jaw parted a little as the tongue flicks."""
        return 5 * max(0.0, wave(t - start, every / 3)) * (1 if (t - start) % every < every / 3 else 0)

    L = 3.2
    A["idle"] = anim(L, True, {
        "neck": rot(lambda t: [2.5 * wave(t, L), 5 * wave(t, L * 2), 0]),
        "neck2": rot(lambda t: [3 * wave(t, L, 0.2), 7 * wave(t, L * 2, 0.15), 0]),
        "neck3": rot(lambda t: [2 * wave(t, L, 0.3), 6 * wave(t, L * 2, 0.3), 0]),
        "head": rot(lambda t: [-5 * wave(t, L, 0.35), -14 * wave(t, L * 2, 0.35), 0]),
        "jaw": rot(lambda t: [tongue(t, L / 2, 0.4), 0, 0]),
        "hood_right": rot(lambda t: [0, 0, -3 * wave(t, L)]), "hood_left": rot(lambda t: [0, 0, 3 * wave(t, L)]),
        **{c: rot(lambda t, i=i: [0, (1.5 + 0.6 * i) * wave(t, L, i * 0.12), 0]) for i, c in enumerate(coils)},
        "coil7": rot(lambda t: [0, 14 * wave(t, 0.4) * sin01((t % L) / L, 0.55, 0.9), 0]),
    }, 0.05)
    L = 1.4
    A["walk"] = anim(L, True, {
        **{c: rot(lambda t, i=i: [0, 20 * wave(t, L, i * 0.14), 0]) for i, c in enumerate(coils)},
        "neck": rot(lambda t: [6, -9 * wave(t, L, -0.14), 0]),
        "neck2": rot(lambda t: [4, -7 * wave(t, L, -0.28), 0]),
        "neck3": rot(lambda t: [0, -5 * wave(t, L, -0.36), 0]),
        "head": rot(lambda t: [-10, 12 * wave(t, L, -0.45), 0]),
        "root": {"position": lambda t: [0.6 * wave(t, L, 0.25), 0, 0]},
    }, 0.05)
    # intro (3.5 s): it lies low, rises out of its coils, spreads its hood and gapes at 1.1 s, hisses, and settles
    L = 3.5
    rise = lambda t: ease_out_back(window(t, 0.25, 1.05))  # noqa: E731
    low = lambda t: 1 - rise(t)  # noqa: E731
    gape = lambda t: hold(t, 0.85, 1.1, 2.4, 2.9)  # noqa: E731
    A["intro"] = anim(L, False, {
        "neck": rot(lambda t: [44 * low(t) - 8 * gape(t), 0, 0]),
        "neck2": rot(lambda t: [30 * low(t) - 6 * gape(t), 0, 0]),
        "neck3": rot(lambda t: [10 * low(t) - 6 * gape(t), 0, 0]),
        "head": rot(lambda t: [-70 * low(t) - 16 * gape(t) + 3 * math.sin(t * 40) * gape(t), 6 * math.sin(t * 9) * gape(t), 0]),
        "jaw": rot(lambda t: [62 * gape(t), 0, 0]),
        "hood_right": rot(lambda t: [0, 0, 14 * low(t) - 26 * gape(t)]), "hood_left": rot(lambda t: [0, 0, -14 * low(t) + 26 * gape(t)]),
        "coil7": rot(lambda t: [0, 26 * wave(t, 0.12) * hold(t, 1.0, 1.2, 2.4, 2.8), 0]),
        "coil6": rot(lambda t: [0, 8 * wave(t, 0.12, 0.3) * hold(t, 1.0, 1.2, 2.4, 2.8), 0]),
    }, 0.025)
    L = 3.4
    A["death"] = anim(L, "hold", {
        "neck": rot(lambda t: [-10 * sin01(t, 0.0, 0.7) + 66 * ease_in(window(t, 0.6, 1.5)), 0, 18 * window(t, 0.6, 1.5)]),
        "neck2": rot(lambda t: [-8 * sin01(t, 0.0, 0.7) + 36 * window(t, 0.7, 1.6), 0, 0]),
        "neck3": rot(lambda t: [14 * window(t, 0.8, 1.7), 0, 0]),
        "head": rot(lambda t: [-30 * sin01(t, 0.0, 0.8) - 60 * window(t, 0.9, 1.8), 0, 60 * window(t, 1.2, 2.0)]),
        "jaw": rot(lambda t: [50 * sin01(t, 0.0, 0.9) + 26 * window(t, 1.4, 2.0), 0, 0]),
        "hood_right": rot(lambda t: [0, 0, 20 * window(t, 0.9, 1.8)]), "hood_left": rot(lambda t: [0, 0, -20 * window(t, 0.9, 1.8)]),
        **{c: rot(lambda t, i=i: [0, 9 * math.sin(t * 24 + i) * (1 - window(t, 0.3, 2.6)), 0]) for i, c in enumerate(coils)},
    }, 0.025)
    # lunge (1.3 s, a dash in the game): drawn back and up, jaws wide, then the strike at 0.5 s, the bite at 0.72 s
    L = 1.3
    back = lambda t: hold(t, 0.0, 0.42, 0.44, 0.56)  # noqa: E731
    thrust = lambda t: snap(t, 0.44, 0.56, 0.78, 1.2)  # noqa: E731
    A["lunge"] = anim(L, False, {
        "neck": rot(lambda t: [-12 * back(t) + 44 * thrust(t), 0, 0]),
        "neck2": rot(lambda t: [-10 * back(t) + 24 * thrust(t), 0, 0]),
        "neck3": rot(lambda t: [-6 * back(t) + 8 * thrust(t), 0, 0]),
        "head": rot(lambda t: [24 * back(t) - 70 * thrust(t), 0, 0]),
        "jaw": rot(lambda t: [56 * hold(t, 0.2, 0.42, 0.66, 0.74) + 6 * sin01(t, 0.74, 1.1), 0, 0]),
        "hood_right": rot(lambda t: [0, 0, -16 * back(t)]), "hood_left": rot(lambda t: [0, 0, 16 * back(t)]),
        "root": {"position": lambda t: [0, 0, -6 * thrust(t)]},
        **{c: rot(lambda t, i=i: [0, (10 - i) * 1.4 * math.sin(t * 18 + i) * thrust(t), 0]) for i, c in enumerate(coils)},
    }, 0.025)
    # spit (2.0 s): three spits at 0.4, 0.7 and 1.0 s, the head thrown forward and the jaws snapping wide each time
    L = 2.0
    spits = (0.4, 0.7, 1.0)

    def spit(t):
        return max(snap(t, s0 - 0.08, s0, s0 + 0.06, s0 + 0.22) for s0 in spits)

    def drawn(t):
        return hold(t, 0.0, 0.3, 1.1, 1.5)
    A["spit"] = anim(L, False, {
        "neck": rot(lambda t: [-8 * drawn(t) + 10 * spit(t), 0, 0]),
        "neck2": rot(lambda t: [-6 * drawn(t) + 8 * spit(t), 0, 0]),
        "neck3": rot(lambda t: [4 * spit(t), 0, 0]),
        "head": rot(lambda t: [18 * drawn(t) - 30 * spit(t), 0, 0]),
        "jaw": rot(lambda t: [10 * drawn(t) + 48 * spit(t), 0, 0]),
        "hood_right": rot(lambda t: [0, 0, -20 * drawn(t)]), "hood_left": rot(lambda t: [0, 0, 20 * drawn(t)]),
    }, 0.025)
    # lash (1.5 s): the coils draw round to one side, then the tail whips all the way round at 0.7 s
    L = 1.5
    wind = lambda t: hold(t, 0.0, 0.45, 0.5, 0.75)  # noqa: E731
    whip = lambda t: snap(t, 0.5, 0.72, 0.85, 1.4)  # noqa: E731
    A["lash"] = anim(L, False, {
        **{c: rot(lambda t, i=i: [0, -18 * wind(t) * (0.4 + 0.12 * i) + 40 * whip(t) * (0.3 + 0.12 * i), 0]) for i, c in enumerate(coils)},
        "root": {"rotation": lambda t: [0, -20 * wind(t) + 60 * whip(t), 0]},
        "neck": rot(lambda t: [10 * wind(t) - 6 * whip(t), 0, -8 * whip(t)]),
        "head": rot(lambda t: [-10 * wind(t), 0, 0]),
        "jaw": rot(lambda t: [30 * sin01(t, 0.4, 1.0), 0, 0]),
    }, 0.025)
    # burrow (2.6 s): dives head first at 0.2 s and is gone under the floor by 0.7 s; bursts up at 1.5 s, jaws wide
    L = 2.6
    under = lambda t: ease_in(window(t, 0.25, 0.7)) * (1 - ease_out_back(window(t, 1.48, 1.72)))  # noqa: E731
    dive = lambda t: hold(t, 0.05, 0.4, 1.4, 1.5)  # noqa: E731
    burst = lambda t: hold(t, 1.48, 1.62, 1.9, 2.4)  # noqa: E731
    A["burrow"] = anim(L, False, {
        "root": {"position": lambda t: [0, -34 * under(t), -4 * dive(t)]},
        "neck": rot(lambda t: [70 * dive(t) - 14 * burst(t), 0, 0]),
        "neck2": rot(lambda t: [20 * dive(t) - 8 * burst(t), 0, 0]),
        "head": rot(lambda t: [-20 * dive(t) - 24 * burst(t), 0, 0]),
        "jaw": rot(lambda t: [60 * burst(t), 0, 0]),
        "hood_right": rot(lambda t: [0, 0, 16 * dive(t) - 22 * burst(t)]), "hood_left": rot(lambda t: [0, 0, -16 * dive(t) + 22 * burst(t)]),
        **{c: rot(lambda t, i=i: [0, 16 * wave(t, 0.5, i * 0.15) * (dive(t) + burst(t)), 0]) for i, c in enumerate(coils)},
    }, 0.025)
    # call (2.0 s): it rears high, spreads its hood and rattles its tail; the brood comes at 0.8 s
    L = 2.0
    rear = lambda t: hold(t, 0.1, 0.5, 1.5, 1.9)  # noqa: E731
    A["call"] = anim(L, False, {
        "neck": rot(lambda t: [-10 * rear(t), 0, 0]),
        "neck2": rot(lambda t: [-8 * rear(t), 0, 0]),
        "head": rot(lambda t: [-22 * rear(t) + 4 * math.sin(t * 36) * rear(t), 0, 0]),
        "jaw": rot(lambda t: [40 * rear(t), 0, 0]),
        "hood_right": rot(lambda t: [0, 0, -28 * rear(t)]), "hood_left": rot(lambda t: [0, 0, 28 * rear(t)]),
        "coil7": rot(lambda t: [0, 28 * wave(t, 0.1) * rear(t), 0]),
        "coil6": rot(lambda t: [0, 10 * wave(t, 0.1, 0.25) * rear(t), 0]),
    }, 0.025)
    G.write_anims(name, A)


# ============================================================================================= the chieftain

def war_sign(cx, cy, k, faces, w=0.5):
    """The warband's sign as lines of light, centred on (cx, cy), k units to a step: two tusks flaring up out of a jaw
    on either side of a cleaver held point up."""
    def at(pts):
        return [(cx + a * k, cy + b * k) for a, b in pts]
    tusk = [(-0.8, -2.5), (-1.6, -1.6), (-2.0, -0.3), (-2.3, 1.1), (-3.0, 2.3)]
    glow = dict(halo=0.7, faces=faces)
    return [dict(pts=at(tusk), w=w, **glow), dict(pts=at([(-a, b) for a, b in tusk]), w=w, **glow),
            dict(pts=at([(0.0, -3.0), (0.0, 2.2)]), w=w, **glow),
            dict(pts=at([(-0.55, 2.0), (0.0, 2.9), (0.55, 2.0)]), w=w * 0.8, **glow),
            dict(pts=at([(-0.9, -1.6), (0.9, -1.6)]), w=w * 0.8, **glow),
            dict(pts=at([(-1.3, -2.55), (1.3, -2.55)]), w=w * 0.8, **glow)]


def cleaver(B, x, y, z, rx):
    """The warchief's cleaver in a fist at (x, y, z), its blade out in front, tilted down by rx: a grip bound in
    leather, an iron cap and a small skull at its end, a heavy iron guard, a short thick base to the blade and then the
    blade itself, as long as a man, broad and squared at its tip with a hole through it, notched and bloody along its
    edge, a saw of teeth along its back and a line of light down its spine."""
    at = dict(pivot=[x, y, z], rot=[rx, 0, 0])
    spine = y + 1.0
    return [
        B.bar(x, y, z + 4.8, z - 4.4, 1.3, 1.3, "wood", seed=124, long="z", **at),
        *[B.bar(x, y, z + zz + 0.5, z + zz, 1.5, 1.5, "leather", stitch=False, **at) for zz in (3.2, -3.4)],
        B.bar(x, y, z + 5.6, z + 4.8, 1.7, 1.7, "trim", **at),
        B.box(x, y, z + 6.5, 1.5, 1.6, 1.4, "bone", seed=142, cracks=False, holes=[dict(face="south", x=x + sx * 0.36, y=y + 0.2, r=(0.3, 0.26))
                                                                                   for sx in (-1, 1)], **at),
        B.box(x, y - 0.5, z - 4.9, 1.9, 4.4, 1.1, "plate", r="iron_plate", rivets=False, dents=False, **at),
        # the base of the blade, thicker and unsharpened, then the blade
        B.c([x - 0.5, spine - 4.6, z - 9.6], [1.0, 4.6, 4.2], "metal", r="blade", long="z", fuller=False, rust=0.5, scratches=2, **at),
        B.c([x - 0.42, spine - 7.2, z - 26.4], [0.84, 7.2, 16.8], "metal", r="blade", long="z", edge="down", fuller=False, nicks=True,
            rust=0.35, blood=0.7, scratches=5, seed=171,
            holes=[dict(face=fc, x=z - 23.6, y=spine - 1.6, r=(0.75, 0.75)) for fc in ("west", "east")],
            lines=[dict(pts=[(z - 21.6, spine - 1.0), (z - 10.4, spine - 1.0)], w=0.26, halo=0.45, faces=("west", "east"))], **at),
        # a saw of teeth along its back
        B.c([x - 0.25, spine, z - 21.8], [0.5, 1.1, 10.4], "teeth", r="blade_t", n=8, fangs=0, up=False, small=0.8,
            skip=("up", "down", "north", "south"), **at),
    ]


def chieftain():
    """A tusked warchief, a head taller than any of its kin: a scarred hide under black and red war paint, a small
    head sunk between its shoulders under a helm of bone with a heavy brow, a nose guard and a great beast's horns, its
    eyes burning out from under the brow, a heavy jaw with two great tusks ringed in iron, a mantle of black fur, a
    pauldron of iron lames on one shoulder and a beast's shoulder blade on the other, a harness crossed on its chest
    with a skull where the straps meet, a belt with a skull for its buckle and a tabard of its colours, a banner on a
    pole across its back with its sign in light and skulls hung from the crossbar, a cleaver as long as a man in its
    right fist and spiked knuckles of bone on its left."""
    name = "boss_chieftain"
    B = BossBody(name, 5200)
    box, col = B.box, B.col
    sk = dict(seed=13, mottle=0.12, fat=0.08, blotch=0.22)
    dirt = dict(ramp="mud", height=4.5)
    B.bone("root", None, [0, 0, 0])
    B.bone("hips", "root", [0, 13, 0], [
        box(0, 13.6, 0, 11.0, 4.0, 7.2, "skin", zone="back", **sk),
        box(0, 10.6, 0, 12.0, 5.0, 8.0, "fur", r="fur", zone="back", seed=24),
        box(0, 13.4, 0, 12.4, 1.6, 8.6, "leather", stitch=True, studs=True, stud_step=1.2, stud_r=0.26),
        # a beast's skull for a buckle, cold light deep in its sockets
        box(0, 13.4, -4.75, 3.0, 2.8, 1.1, "bone", seed=101, cracks=False,
            sockets=sockets(0.66, 13.8, (0.46, 0.36), slant=0.25, core=0.35),
            holes=[dict(x=0.0, y=13.0, r=(0.18, 0.24))],
            cuts=[dict(pts=[(-0.8, 12.3), (0.8, 12.3)], w=0.2, faces=("north",)),
                  *[dict(pts=[(x_, 12.1), (x_, 12.6)], w=0.14, faces=("north",)) for x_ in (-0.5, -0.17, 0.17, 0.5)]]),
        # the tabard, front and back, in the warband's colours with its sign
        B.c([-2.5, 4.4, -4.6], [5.0, 8.4, 0.3], "cloth", r="banner", seed=83, hem=1.6, skip=("up", "down"),
            lines=war_sign(0.0, 8.6, 0.52, ("north",), w=0.34)),
        B.c([-2.7, 4.8, 4.3], [5.4, 8.0, 0.3], "cloth", r="banner", seed=84, hem=1.6, skip=("up", "down"), tears=1),
    ])
    harness = dict(stitch=False, studs=True, stud_step=1.1, stud_r=0.22)
    B.bone("chest", "hips", [0, 15, 0], [
        box(0, 22.0, -0.4, 14.8, 13.0, 9.2, "skin", zone="front", bib_w=0.28, **sk, scars=3,
            anat=dict(part="chest", kind="muscle", k=1.5),
            claws=[dict(ramp="paint", start=(-5.6, 27.0), end=(2.2, 17.4), n=3, gap=1.3, width=0.66, seed=6)],
            tiger=dict(faces=("south",), ramp="warpaint", period=3.4, width=0.3, lean=0.75, broken=0.75, wobble=0.7, tone=0.35)),
        box(0, 28.6, 0.6, 16.2, 3.4, 7.8, "skin", zone="back", **sk, scars=2),
        *[box(sx * 3.6, 25.1, -5.2, 6.8, 4.4, 0.5, "skin", zone="front", bib_w=0.4, bib_cx=sx * 3.6, **sk, anat=dict(part="slab", k=1.4))
          for sx in (-1, 1)],
        # the harness that carries the banner: two straps crossed on the chest, a skull where they meet
        *[box(0, 21.4, -5.6, 17.6, 1.4, 0.3, "leather", pivot=[0, 21.4, -5.55], rot=[0, 0, sx * 38], **harness) for sx in (-1, 1)],
        *[box(0, 23.4, 4.45, 17.0, 1.4, 0.3, "leather", pivot=[0, 23.4, 4.45], rot=[0, 0, sx * 36], **harness) for sx in (-1, 1)],
        box(0, 21.4, -6.1, 2.4, 2.5, 1.0, "bone", seed=102, cracks=True,
            holes=[dict(x=sx * 0.5, y=21.7, r=(0.36, 0.3)) for sx in (-1, 1)] + [dict(x=0.0, y=21.0, r=(0.12, 0.18))]),
        box(0, 20.0, -6.0, 1.7, 0.7, 0.8, "bone", seed=103, cracks=False,
            cuts=[dict(pts=[(x_, 19.7), (x_, 20.3)], w=0.12, faces=("north",)) for x_ in (-0.45, 0.0, 0.45)]),
        box(0, 24.0, 6.0, 2.6, 4.8, 1.2, "leather", stitch=True),
        # a mantle of black fur over the shoulders and down the back
        box(0, 30.1, 1.4, 18.0, 2.8, 9.6, "fur", r="mantle", zone="back", seed=26, sheen=0.1, lock_k=0.6, len=3.0, width=1.8),
        box(0, 24.2, 5.4, 16.6, 10.2, 1.4, "mane", r="mantle", seed=33, len=3.2, width=1.5, lock_k=0.7, ragged=1.4, skip=("up",)),
        *[box(sx * 8.3, 28.2, 1.0, 1.6, 4.6, 8.0, "mane", r="mantle", seed=34 + (sx > 0), len=2.4, width=1.3, lock_k=0.7, ragged=1.0,
              skip=("up",)) for sx in (-1, 1)],
        # its left shoulder: three lames of iron lapped like tiles, spikes along the top one
        box(9.1, 26.4, 0.4, 5.2, 2.4, 9.4, "plate", r="plate", pivot=[6.6, 28.4, 0], rot=[0, 0, 30], engrave="trim", seed=51),
        box(8.6, 28.0, 0.4, 5.8, 2.6, 9.8, "plate", r="plate", pivot=[6.6, 28.4, 0], rot=[0, 0, 22], engrave="trim", seed=52),
        box(7.9, 29.9, 0.4, 6.4, 2.4, 10.2, "plate", r="plate", pivot=[6.6, 28.4, 0], rot=[0, 0, 14], engrave="trim", seed=53),
        *[c_ for z_, h_ in ((-3.2, 3.2), (0.4, 4.2), (3.8, 3.0)) for c_ in horn(B, (7.8, 30.7, z_), [
            (8.1, 30.7 + h_ * 0.45, z_ + 0.25, 1.4), (8.5, 30.7 + h_ * 0.8, z_ + 0.55, 0.85), (8.8, 30.7 + h_, z_ + 0.8, 0.4)],
            r="iron_spike", skip=("down",))],
        # its right shoulder: the blade bone of some great beast, two of its horns lashed on, curving out
        box(-9.0, 27.0, 0.4, 5.6, 2.2, 9.8, "bone", seed=143, pivot=[-6.6, 28.4, 0], rot=[0, 0, -26], cracks=True),
        box(-8.0, 29.4, 0.4, 6.2, 2.0, 10.4, "bone", seed=144, pivot=[-6.6, 28.4, 0], rot=[0, 0, -12], cracks=True),
        *[c_ for z_ in (-2.4, 2.2) for c_ in horn(B, (-8.2, 30.4, z_), [(-9.1, 32.6, z_ + 0.3, 1.3), (-9.9, 34.2, z_ + 0.6, 0.85),
                                                                       (-10.3, 35.2, z_ + 0.8, 0.4)], r="tusk", skip=("down",))],
    ], rot=[14, 0, 0])
    # the face: a band of black across the eyes, red stripes down the brow and the cheeks
    paint = [dict(pts=[(-3.7, 31.1), (-0.5, 30.85)], w=2.0), dict(pts=[(0.5, 30.85), (3.7, 31.1)], w=2.0),
             dict(pts=[(-0.3, 32.8), (0.0, 29.6)], w=0.55, ramp="paint", tone=0.45),
             *[dict(pts=[(sx * 2.2, 30.0), (sx * 2.5, 28.4)], w=0.45, ramp="paint", tone=0.45) for sx in (-1, 1)]]
    helm = [
        # the skull of a great horned beast worn as a helm: its crown over the head, a heavy brow of bone over the
        # eyes and a guard down the nose
        box(0, 34.3, -4.8, 8.0, 2.6, 7.6, "bone", seed=140, cracks=True),
        box(0, 33.05, -8.85, 8.0, 1.5, 1.5, "bone", seed=141, cracks=True,
            cuts=[dict(pts=[(-3.8, 32.45), (3.8, 32.45)], w=0.18, faces=("north",))]),
        box(0, 31.5, -9.4, 1.2, 2.4, 0.7, "bone", seed=145, cracks=False),
        # its horns, out to the sides and up like a bull's, black at the root and pale at the tips
        *[c_ for sx in (-1, 1) for c_ in curl(B, [sx * 3.6, 34.6, -5.4], sx, [(84, 3.2, 2.1), (64, 3.0, 1.8), (38, 2.8, 1.45),
                                                                            (12, 2.4, 1.05), (-12, 2.0, 0.7)],
                                               "horn", r="horn", z_step=-0.45, overlap=0.35, ridged=4)],
        # the beast's pelt falling from the skull down the back of the head
        box(0, 31.6, -1.3, 7.8, 5.2, 1.0, "mane", r="mantle", seed=36, len=2.0, width=1.0, lock_k=0.7, ragged=1.0, skip=("up",)),
    ]
    head = [
        box(0, 30.5, -5.05, 7.2, 5.0, 6.6, "skin", zone="back", split=(0.7, -1.0), **sk, facepaint=paint,
            eyes=eyes(1.7, 30.9, (0.86, 0.5), slant=0.42, pupil="none"),
            wrinkles=dict(eyes=[(1.7, 30.9), (-1.7, 30.9)], eye_r=(0.86, 0.5), nose=(0, 29.9), mouth=(-2.9, 2.9, 28.4), k=2.4,
                          frown=(0.5, 31.6, 32.6), cheeks=True),
            shadow_top=(30.4, 31.8, 0.2)),
        *[B.c(mirror_x([0.0, 31.6, -9.3], [3.9, 1.35, 2.0], sx), [3.9, 1.35, 2.0], "skin", r="skin_d", pivot=[sx * 0.2, 32.0, -8.3],
              rot=[0, 0, -sx * 12], seed=14, mottle=0.1, blotch=0.2, anat=dict(part="slab", k=1.0), skip=("south",)) for sx in (-1, 1)],
        box(0, 30.1, -8.85, 2.5, 1.8, 1.6, "skin", seed=15, mottle=0.1, blotch=0.2, flush=dict(low=0.7, weight=0.3),
            holes=[dict(x=0.55, y=29.65, r=(0.3, 0.26)), dict(x=-0.55, y=29.65, r=(0.3, 0.26))]),
        box(0, 29.0, -9.75, 1.2, 1.0, 0.3, "trim", seed=16),
        *helm,
    ]
    for sx in (-1, 1):
        ear = [sx * 3.6, 31, -4.0]
        head += [B.c(mirror_x([3.4, 30.2, -4.4], [2.2, 1.8, 0.8], sx), [2.2, 1.8, 0.8], "skin", pivot=ear, rot=[0, sx * -30, sx * 18], zone="limb",
                     ear=dict(weight=0.45), **sk),
                 B.c(mirror_x([5.5, 30.6, -4.3], [1.4, 1.0, 0.6], sx), [1.4, 1.0, 0.6], "skin", pivot=ear, rot=[0, sx * -30, sx * 18], zone="limb", **sk),
                 *[B.c([sx * x_ - 0.175, 29.6, -4.3], [0.35, 0.8, 0.35], "trim", pivot=ear, rot=[0, sx * -30, sx * 18]) for x_ in (4.3, 5.1)]]
    B.bone("head", "chest", [0, 28.0, -3.0], head, rot=[-10, 0, 0])
    # the jaw, slung forward of the skull, its teeth over the lip, two great tusks from its corners ringed in iron
    tusks = []
    for sx in (-1, 1):
        tusks += horn(B, (sx * 2.9, 27.9, -8.8), [(sx * 3.3, 30.1, -9.4, 1.8), (sx * 4.2, 31.7, -9.3, 1.25), (sx * 4.7, 32.7, -8.9, 0.6)],
                      r="tusk", skip=("down",))
        tusks += [box(sx * 2.9, 29.0, -8.8, 2.1, 0.7, 2.1, "trim", seed=17, pivot=[sx * 2.9, 27.9, -8.8], rot=[15, 0, sx * 10])]
    B.bone("jaw", "head", [0, 28.6, -3.0], [
        box(0, 27.25, -5.9, 7.8, 2.7, 6.6, "skin", zone="back", split=(0.85, 0.25), **sk,
            cuts=[dict(pts=[(-0.25, 28.5), (0.0, 26.0)], w=0.55, faces=("north",), ramp="paint", tone=0.45)]),
        *[box(sx * 3.85, 27.3, -6.0, 1.4, 2.2, 3.6, "skin", zone="limb", **sk) for sx in (-1, 1)],
        box(0, 28.75, -9.1, 5.0, 0.8, 0.4, "teeth", n=5, fangs=0, up=False, skip=("up", "down", "south")),
        *tusks,
    ], rot=[4, 0, 0])
    for side, sx in (("right", -1), ("left", 1)):
        B.bone(f"{side}_arm", "chest", [sx * 8.8, 27.5, 0], [
            box(sx * 10.0, 27.2, 0, 6.1, 3.4, 6.3, "skin", zone="limb", **sk, anat=dict(part="slab", k=1.3)),
            col(sx * 10.0, 0, 18.4, 28.4, 5.4, 5.6, "skin", zone="limb", **sk, anat=dict(part="upper", k=1.6),
                rings=dict(ramp="paint", ys=[(22.6, 23.5), (24.2, 24.7)]) if sx < 0 else dict(ramp="warpaint", ys=[(22.8, 24.2)])),
        ], rot=[-6, 0, sx * -6])
        hand = [
            col(sx * 10.2, 0, 10.6, 19.4, 5.8, 6.0, "skin", zone="limb", **sk, veins=True, anat=dict(part="fore", k=1.6)),
            col(sx * 10.2, 0, 12.0, 17.4, 6.4, 6.6, "leather", stitch=True, studs=True, stud_step=1.7, stud_r=0.45),
            box(sx * 10.2, 9.0, -0.2, 6.0, 4.0, 6.2, "skin", **sk, anat=dict(part="fist", k=1.5), flush=dict(faces=("north", "down"), weight=0.25)),
        ]
        if sx < 0:
            hand += cleaver(B, -10.2, 9.0, -0.4, -2)
        else:
            # knuckles of bone over its left fist, three spikes standing out of them
            hand += [box(10.2, 9.5, -3.65, 5.6, 2.4, 0.9, "bone", seed=146, cracks=False),
                     *[c_ for dx in (-1.8, 0.0, 1.8) for c_ in horn(B, (10.2 + dx, 9.6, -4.0), [(10.2 + dx * 1.1, 9.8, -5.4, 0.9),
                                                                                              (10.2 + dx * 1.15, 9.9, -6.5, 0.45)], r="tusk")]]
        B.bone(f"{side}_hand", f"{side}_arm", [sx * 10.1, 19.0, 0], hand)
        B.bone(f"{side}_leg", "hips", [sx * 3.5, 12.0, 0], [
            col(sx * 3.7, 0, 6.4, 12.6, 5.2, 5.6, "skin", zone="limb", **sk, anat=dict(part="thigh", k=1.5))], rot=[0, 0, sx * -3])
        B.bone(f"{side}_shin", f"{side}_leg", [sx * 3.7, 6.6, 0], [
            col(sx * 3.8, 0, 1.4, 6.8, 4.6, 4.8, "skin", zone="limb", **sk, anat=dict(part="shin", k=1.4), grime=dirt),
            col(sx * 3.8, 0, 2.0, 5.4, 5.2, 5.4, "fur", r="fur", seed=25, grime=dirt),
            box(sx * 3.8, 0.8, -0.9, 5.2, 1.6, 6.8, "skin", seed=16, mottle=0.1, blotch=0.2, grime=dirt, anat=dict(part="fist", fingers=4, k=1.2)),
            # an iron guard over the knee, a spike standing out of it
            box(sx * 3.8, 6.2, -2.95, 3.6, 2.8, 0.8, "plate", r="plate", rivets=False, seed=55),
            *horn(B, (sx * 3.8, 6.4, -3.35), [(sx * 3.8, 6.9, -4.7, 0.7)], r="iron_spike"),
        ], rot=[0, 0, sx * 3])
    # the banner on its back: a pole crowned with an iron spike between two horns, a crossbar, and the flag of its
    # warband hanging from it with skulls at its ends
    B.bone("banner", "chest", [0, 26.0, 7.3], [
        col(0, 7.3, 14.0, 47.4, 1.3, 1.3, "wood", seed=125),
        *[col(0, 7.3, y0, y0 + 0.9, 1.7, 1.7, "trim", seed=18) for y0 in (14.0, 25.4, 43.2)],
        B.c([-6.6, 44.15, 5.95], [13.2, 0.9, 0.9], "wood", seed=126, long="x"),
        *[box(sx * 6.75, 44.6, 6.4, 0.7, 1.3, 1.3, "trim", seed=19) for sx in (-1, 1)],
        *horn(B, (0, 47.2, 7.3), [(0, 48.8, 7.3, 1.0), (0, 50.4, 7.3, 0.55)], r="iron_spike"),
        *[c_ for sx in (-1, 1) for c_ in curl(B, [sx * 0.6, 46.4, 7.3], sx, [(70, 1.6, 0.9), (38, 1.5, 0.72), (8, 1.3, 0.55), (-18, 1.0, 0.38)],
                                               "horn", r="horn", overlap=0.25)],
    ], rot=[-17, 0, 0])
    sign = war_sign(0.0, 37.8, 0.9, ("north", "south"), w=0.55)
    B.bone("flag", "banner", [0, 44.15, 6.4], [
        B.c([-5.6, 31.4, 6.25], [11.2, 12.7, 0.3], "cloth", r="banner", seed=82, hem=2.4, tears=2, skip=("up", "down"),
            band=(41.6, 42.8), band_r="trim", lines=sign),
        *[c_ for sx in (-1, 1) for c_ in (
            col(sx * 6.3, 6.4, 41.6, 44.2, 0.25, 0.25, "leather", r="rope", stitch=False),
            box(sx * 6.3, 40.7, 6.4, 1.9, 1.8, 1.7, "bone", seed=147 + (sx > 0), cracks=True,
                holes=[dict(x=sx * 6.3 + d, y=40.9, r=(0.34, 0.3)) for d in (-0.45, 0.45)] + [dict(x=sx * 6.3, y=40.3, r=(0.12, 0.16))]),
            box(sx * 6.3, 39.45, 6.25, 1.4, 0.7, 1.3, "bone", seed=149, cracks=False,
                cuts=[dict(pts=[(sx * 6.3 + d, 39.2), (sx * 6.3 + d, 39.7)], w=0.12, faces=("north",)) for d in (-0.35, 0.0, 0.35)]))],
    ])

    def palette(rank):
        skin = by_rank(rank, [(92, 104, 78), (78, 102, 62), (80, 96, 102), (96, 86, 104), (112, 100, 72), (106, 70, 62)])
        return rank_pal(rank, {
            "skin": skin, "skin_d": CS.mix(skin, (24, 28, 34), 0.62), "skin_l": CS.mix(skin, (210, 200, 170), 0.45),
            "flush": (138, 80, 66), "mud": (58, 46, 36), "warpaint": [(4, 4, 6), (12, 11, 14), (26, 23, 28), (46, 42, 48), (74, 70, 78)],
            "fur": (82, 64, 50), "mantle": (40, 36, 36), "hair": (30, 26, 24), "tusk": (214, 200, 166), "paint": (172, 26, 24),
            "plate": (64, 64, 72), "iron_plate": (56, 56, 64), "trim": (128, 104, 72), "iron_spike": (96, 96, 104), "bone": (206, 192, 162),
            "horn": (58, 48, 40), "banner": (96, 22, 26), "banner_d": (34, 8, 12), "banner_l": (150, 52, 46),
            "blade": [(12, 10, 10), (40, 38, 38), (88, 86, 88), (150, 148, 146), (214, 212, 206)], "blade_t": [(12, 10, 10), (40, 38, 38), (88, 86, 88), (150, 148, 146), (214, 212, 206)],
        })
    register(name, palette, density=4.5)
    B.write(3.2, 3.6, 1.4)

    A = {}
    L = 3.0
    A["idle"] = anim(L, True, {
        "chest": rot(lambda t: [2.5 * wave(t, L), 0, 0]),
        "head": rot(lambda t: [-2 * wave(t, L), 8 * wave(t, L * 2), 0]),
        "jaw": rot(lambda t: [3 + 3 * wave(t, L), 0, 0]),
        "right_arm": rot(lambda t: [2 * wave(t, L), 0, 0]), "left_arm": rot(lambda t: [-2 * wave(t, L), 0, 2 * wave(t, L)]),
        "right_hand": rot(lambda t: [-2 * wave(t, L), 0, 0]),
        "banner": rot(lambda t: [1.2 * wave(t, L, 0.3), 0, 1.0 * wave(t, L * 2)]),
        "flag": rot(lambda t: [4 * wave(t, L, 0.4), 0, 2 * wave(t, L * 2 / 3)]),
    }, 0.1)
    L = 1.3
    A["walk"] = anim(L, True, {
        **biped_walk(L, shins=("right_shin", "left_shin"), arms=None, swing=24, knee=22, bob=1.0, body="hips"),
        # the cleaver arm swings less and the wrist keeps the blade off the ground
        "right_arm": rot(lambda t: [-10 * wave(t, L, 0.5), 0, 0]), "right_hand": rot(lambda t: [10 * wave(t, L, 0.5) - 4, 0, 0]),
        "left_arm": rot(lambda t: [-16 * wave(t, L), 0, 0]),
        "chest": rot(lambda t: [4, 6 * wave(t, L), 3 * wave(t, L)]),
        "head": rot(lambda t: [0, -5 * wave(t, L), 0]),
        "banner": rot(lambda t: [3 * wave(t, L / 2, 0.1), 0, 2 * wave(t, L)]),
        "flag": rot(lambda t: [6 * wave(t, L / 2, 0.25), 0, 3 * wave(t, L)]),
    }, 0.05)
    # intro (3.5 s): hunched over its cleaver, it straightens, lifts the cleaver high and roars at 1.1 s, arms wide,
    # the banner shaking, then brings the blade down to the ground before it at 2.7 s
    L = 3.5
    up = lambda t: ease_out_back(window(t, 0.55, 1.05)) * (1 - ease_in_out(window(t, 2.45, 2.75)))  # noqa: E731
    roar = lambda t: hold(t, 0.95, 1.15, 2.3, 2.6)  # noqa: E731
    shake = lambda t: math.sin(t * 46) * roar(t)  # noqa: E731
    low = lambda t: 1 - ease_in_out(window(t, 0.4, 0.9))  # noqa: E731
    A["intro"] = anim(L, False, {
        "chest": rot(lambda t: [12 * low(t) - 14 * up(t) + 1.5 * shake(t), 0, 0]),
        "head": rot(lambda t: [24 * low(t) - 30 * roar(t) + 3 * shake(t), 0, 0]),
        "jaw": rot(lambda t: [44 * roar(t), 0, 0]),
        "right_arm": rot(lambda t: [-150 * up(t), 0, 14 * up(t)]), "right_hand": rot(lambda t: [-24 * up(t), 0, 0]),
        "left_arm": rot(lambda t: [-40 * up(t), 0, -46 * roar(t)]), "left_hand": rot(lambda t: [-30 * roar(t), 0, 0]),
        "hips": {"position": lambda t: [0, -1.4 * low(t) - 1.8 * snap(t, 2.5, 2.7, 2.9, 3.4), 0]},
        "banner": rot(lambda t: [3 * shake(t), 0, 4 * math.sin(t * 31) * roar(t)]),
        "flag": rot(lambda t: [10 * math.sin(t * 23) * roar(t), 0, 6 * math.sin(t * 17) * roar(t)]),
    }, 0.025)
    # death (3.5 s): thrown back, then its knees buckle and it kneels with its head hung, the cleaver falls, and it
    # pitches onto its face at 2.2 s
    L = 3.5
    kneel = lambda t: ease_in(window(t, 0.55, 1.25))  # noqa: E731
    fall = lambda t: ease_in(window(t, 1.9, 2.55))  # noqa: E731
    A["death"] = anim(L, "hold", {
        "root": {"rotation": lambda t: [60 * fall(t), 0, 0], "position": lambda t: [0, 1.5 * fall(t), -2 * fall(t)]},
        "hips": {"position": lambda t: [0, -4.4 * kneel(t), 0]},
        "right_leg": rot(lambda t: [-6 * kneel(t) + 36 * fall(t), 0, 0]), "left_leg": rot(lambda t: [-6 * kneel(t) + 36 * fall(t), 0, 0]),
        "right_shin": rot(lambda t: [92 * kneel(t) - 92 * fall(t), 0, 0]), "left_shin": rot(lambda t: [92 * kneel(t) - 92 * fall(t), 0, 0]),
        "chest": rot(lambda t: [-18 * sin01(t, 0.0, 0.7) + 22 * window(t, 1.1, 1.8) - 6 * fall(t), 0, -6 * window(t, 1.1, 1.8)]),
        "head": rot(lambda t: [-28 * sin01(t, 0.0, 0.7) + 34 * window(t, 1.2, 1.9) - 60 * fall(t), 80 * fall(t), 10 * window(t, 1.2, 1.9)]),
        "jaw": rot(lambda t: [30 * window(t, 0.0, 0.3), 0, 0]),
        "right_arm": rot(lambda t: [24 * sin01(t, 0.0, 0.7) + 20 * window(t, 1.1, 1.8) - 60 * fall(t), 0, 20 * fall(t)]),
        "right_hand": rot(lambda t: [50 * window(t, 1.0, 1.5) + 70 * fall(t), 0, 0]),
        "left_arm": rot(lambda t: [24 * sin01(t, 0.0, 0.7) - 10 * fall(t), 0, -10 * window(t, 1.1, 1.8) - 20 * fall(t)]),
        "banner": rot(lambda t: [10 * sin01(t, 0.0, 0.8), 0, 14 * window(t, 1.2, 2.0) + 30 * fall(t)]),
        "flag": rot(lambda t: [12 * math.sin(t * 9) * (1 - window(t, 0.5, 3.0)) + 20 * fall(t), 0, 0]),
    }, 0.025)
    # chop (1.2 s): the cleaver up behind its head, down into the ground in front of it at 0.55 s
    L = 1.2
    cock = lambda t: hold(t, 0.0, 0.4, 0.42, 0.55)  # noqa: E731
    hew = lambda t: snap(t, 0.42, 0.55, 0.78, 1.15)  # noqa: E731
    A["chop"] = anim(L, False, {
        "right_arm": rot(lambda t: [-165 * cock(t) - 45 * hew(t), 0, 8 * cock(t)]),
        "right_hand": rot(lambda t: [-30 * cock(t) + 22 * hew(t), 0, 0]),
        "left_arm": rot(lambda t: [-30 * cock(t) + 20 * hew(t), 0, -20 * cock(t)]),
        "chest": rot(lambda t: [-12 * cock(t) + 24 * hew(t), -16 * cock(t) + 6 * hew(t), 0]),
        "head": rot(lambda t: [-10 * cock(t) - 14 * hew(t), 0, 0]),
        "jaw": rot(lambda t: [26 * sin01(t, 0.3, 0.85), 0, 0]),
        "hips": {"position": lambda t: [0, -1.6 * hew(t), 0]},
        "right_leg": rot(lambda t: [-14 * hew(t), 0, 0]), "right_shin": rot(lambda t: [16 * hew(t), 0, 0]),
        "banner": rot(lambda t: [6 * hew(t) - 4 * cock(t), 0, 0]),
        "flag": rot(lambda t: [-10 * hew(t) + 6 * cock(t), 0, 0]),
    }, 0.025)
    # whirl (2.2 s): it winds round to one side, then spins three times on the spot from 0.45 to 1.95 s with the
    # cleaver held straight out, the banner streaming, and staggers out of it
    L = 2.2
    wind = lambda t: hold(t, 0.0, 0.4, 0.45, 0.7)  # noqa: E731
    spin = lambda t: hold(t, 0.35, 0.55, 1.85, 2.1)  # noqa: E731
    A["whirl"] = anim(L, False, {
        "root": {"rotation": lambda t: [0, -1080 * ease_in_out(window(t, 0.45, 1.95)), 0]},
        "chest": rot(lambda t: [-6 * spin(t), 50 * wind(t), 0]),
        "right_arm": rot(lambda t: [-20 * wind(t) - 6 * spin(t), 0, 76 * spin(t)]),
        "right_hand": rot(lambda t: [86 * spin(t), 0, 0]),
        "left_arm": rot(lambda t: [-30 * wind(t), 0, -60 * spin(t)]),
        "head": rot(lambda t: [-6 * spin(t), -30 * wind(t), 0]),
        "jaw": rot(lambda t: [24 * spin(t), 0, 0]),
        "hips": {"position": lambda t: [0, -1.4 * wind(t) - 0.8 * spin(t), 0]},
        "banner": rot(lambda t: [0, 0, 10 * spin(t)]),
        "flag": rot(lambda t: [-30 * spin(t), 0, 22 * spin(t)]),
    }, 0.025)
    # leap (1.6 s): a crouch, off the ground at 0.4 s with the cleaver up, down on its target at 1.05 s
    L = 1.6
    crouch = lambda t: hold(t, 0.0, 0.32, 0.36, 0.44)  # noqa: E731
    air = lambda t: hold(t, 0.38, 0.55, 0.95, 1.05)  # noqa: E731
    land = lambda t: snap(t, 0.95, 1.05, 1.2, 1.55)  # noqa: E731
    A["leap"] = anim(L, False, {
        "hips": {"position": lambda t: [0, -3.0 * crouch(t) - 3.2 * land(t), 0]},
        "right_leg": rot(lambda t: [-32 * crouch(t) - 50 * air(t) - 30 * land(t), 0, 0]),
        "left_leg": rot(lambda t: [-32 * crouch(t) - 30 * air(t) - 30 * land(t), 0, 0]),
        "right_shin": rot(lambda t: [54 * crouch(t) + 70 * air(t) + 50 * land(t), 0, 0]),
        "left_shin": rot(lambda t: [54 * crouch(t) + 50 * air(t) + 50 * land(t), 0, 0]),
        "chest": rot(lambda t: [20 * crouch(t) - 16 * air(t) + 30 * land(t), 0, 0]),
        "head": rot(lambda t: [-16 * crouch(t) - 6 * air(t) - 24 * land(t), 0, 0]),
        "jaw": rot(lambda t: [34 * air(t) + 20 * land(t), 0, 0]),
        "right_arm": rot(lambda t: [30 * crouch(t) - 170 * air(t) - 50 * land(t), 0, 6 * air(t)]),
        "right_hand": rot(lambda t: [-30 * air(t) + 24 * land(t), 0, 0]),
        "left_arm": rot(lambda t: [30 * crouch(t) - 50 * air(t) - 20 * land(t), 0, -30 * air(t)]),
        "banner": rot(lambda t: [-6 * air(t) + 10 * land(t), 0, 0]),
        "flag": rot(lambda t: [20 * air(t) - 16 * land(t), 0, 0]),
    }, 0.025)
    # war cry (2.0 s): two blows of its fist on its chest, then it throws its head back and roars at 0.6 s, arms
    # wide, the cleaver high
    L = 2.0
    beat = lambda t: max(snap(t, b0 - 0.08, b0, b0 + 0.04, b0 + 0.14) for b0 in (0.16, 0.38))  # noqa: E731
    fist = lambda t: hold(t, 0.0, 0.1, 0.42, 0.55)  # noqa: E731
    cry = lambda t: hold(t, 0.45, 0.62, 1.45, 1.85)  # noqa: E731
    quake = lambda t: math.sin(t * 50) * cry(t)  # noqa: E731
    A["warcry"] = anim(L, False, {
        "left_arm": rot(lambda t: [-62 * fist(t) - 40 * cry(t), 0, 26 * fist(t) - 52 * cry(t)]),
        "left_hand": rot(lambda t: [-70 * fist(t) + 10 * beat(t) - 24 * cry(t), 0, 0]),
        "right_arm": rot(lambda t: [-46 * cry(t), 0, 50 * cry(t)]),
        "right_hand": rot(lambda t: [-20 * cry(t), 0, 0]),
        "chest": rot(lambda t: [6 * fist(t) + 4 * beat(t) - 18 * cry(t) + 1.5 * quake(t), 0, 0]),
        "head": rot(lambda t: [14 * fist(t) - 38 * cry(t) + 3 * quake(t), 0, 0]),
        "jaw": rot(lambda t: [10 * beat(t) + 48 * cry(t), 0, 0]),
        "hips": {"position": lambda t: [0, -1.0 * cry(t), 0]},
        "banner": rot(lambda t: [4 * quake(t), 0, 5 * math.sin(t * 37) * cry(t)]),
        "flag": rot(lambda t: [12 * math.sin(t * 23) * cry(t), 0, 8 * math.sin(t * 19) * cry(t)]),
    }, 0.025)
    G.write_anims(name, A)


BOSSES = [serpent, chieftain]


def main():
    only = sys.argv[1:]
    for make in BOSSES:
        if not only or make.__name__ in only:
            make()
    print("gate bosses written")


if __name__ == "__main__":
    main()
