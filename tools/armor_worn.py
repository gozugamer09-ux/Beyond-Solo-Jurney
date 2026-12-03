"""
Worn armor for the armory's sets: the two 128x128 layers and the extra parts (pauldrons, crests, horns, wings,
capes, tassets, toe caps...) described by a set's design in tools/gen_armory_assets.py.

Everything is painted "on the model": a box's four sides are one continuous strip (right side, front, left side,
back), so belts, straps and hems run round the body, and a breastplate can wrap onto the sides. Positions use
`ax`, the distance round the box from the middle of the front (negative towards the player's right, or the outside
of an arm or leg), and `y`, rows from the top of the box. Pixels are tone steps on colour ramps (tools/armor_kit.py),
so the shading, edge light and contact shadows of every piece come out of the same rules.
"""
import math
import os
import sys

import numpy as np

sys.path.insert(0, os.path.dirname(__file__))
import armor_kit as ak  # noqa: E402
import armor_rig as rig  # noqa: E402

FACES = ("right", "front", "left", "back")
METALS = ("metal", "gold", "dark", "crystal")

# edge tones (top, left, bottom, right) by material
EDGE = {
    "metal": (1.1, 0.5, -1.3, -0.7), "gold": (1.0, 0.5, -1.2, -0.6), "dark": (1.0, 0.5, -1.1, -0.6),
    "crystal": (1.8, 0.8, -1.2, -0.6), "leather": (0.8, 0.4, -1.1, -0.5), "cloth": (0.6, 0.3, -1.0, -0.4),
    "fur": (0.7, 0.3, -0.9, -0.4), "bone": (1.2, 0.6, -1.2, -0.6), "stone": (1.0, 0.5, -1.3, -0.6),
    "scale": (1.2, 0.5, -1.2, -0.6), "glow": (0.5, 0.3, -0.5, -0.3),
}


class BP:
    """Helpers for painting one box: masks and tone arrays in strip space (H x SW) and on the top/bottom faces
    (D x W), turned into full-texture arrays for the canvas."""

    def __init__(self, cv, box):
        self.cv, self.b = cv, box
        self.H, self.SW, self.W, self.D = box.H, box.SW, box.W, box.D
        ys, xs = np.mgrid[0:self.H, 0:self.SW]
        self.y = ys.astype(float)
        self.sx = xs
        half = self.SW / 2.0
        ax = (xs + 0.5) - (self.D + self.W / 2.0)
        self.ax = (ax + half) % self.SW - half          # 0 = middle of the front; negative = right/outer side
        self.fid = np.zeros((self.H, self.SW), int)
        self.lx = np.zeros((self.H, self.SW), int)
        for i, f in enumerate(FACES):
            x0, x1 = box.face_x(f)
            self.fid[:, x0:x1] = i
            self.lx[:, x0:x1] = np.arange(x1 - x0)[None, :]
        self.fw = np.where((self.fid == 1) | (self.fid == 3), self.W, self.D)
        self.front = self.fid == 1
        self.back = self.fid == 3
        self.sides = (self.fid == 0) | (self.fid == 2)
        self.outer = self.fid == 0
        self.inner = self.fid == 2
        # back-relative coordinate: 0 = middle of the back
        self.bx = (self.ax + self.SW) % self.SW - half
        self.bx = np.where(self.bx < -half, self.bx + self.SW, self.bx)
        ty, tx = np.mgrid[0:max(1, self.D), 0:max(1, self.W)]
        self.ty, self.tx = ty.astype(float), tx.astype(float)

    # ---- masks
    def S(self, fill=False, dtype=bool):
        return np.full((self.H, self.SW), fill, dtype)

    def T(self, fill=False, dtype=bool):
        return np.full((max(1, self.D), max(1, self.W)), fill, dtype)

    def rows(self, y0, y1):
        return (self.y >= y0) & (self.y < y1)

    def around(self, half_width):
        """Columns within half_width of the middle of the front."""
        return np.abs(self.ax) < half_width

    def around_back(self, half_width):
        return np.abs(self.bx) < half_width

    def face(self, *names):
        m = self.S()
        for n in names:
            m |= self.fid == FACES.index(n)
        return m

    def face_poly(self, face, pts):
        """A polygon in one face's own coordinates (x across the face from its strip-left edge, y down)."""
        x0, x1 = self.b.face_x(face)
        m = ak.poly(pts, x1 - x0, self.H)
        out = self.S()
        out[:, x0:x1] = m
        return out

    def front_poly(self, pts):
        """A polygon in front-centred coordinates (x = ax, may run onto the sides), y down."""
        shifted = [(x + self.SW / 2.0, y) for x, y in pts]
        m = ak.poly(shifted, self.SW, self.H)
        # m is indexed by ax + SW/2; map back to strip columns
        out = self.S()
        col = (np.floor(self.ax[0] + self.SW / 2.0)).astype(int) % self.SW
        out[:, :] = m[:, col]
        return out

    def back_poly(self, pts):
        shifted = [(x + self.SW / 2.0, y) for x, y in pts]
        m = ak.poly(shifted, self.SW, self.H)
        out = self.S()
        col = (np.floor(self.bx[0] + self.SW / 2.0)).astype(int) % self.SW
        out[:, :] = m[:, col]
        return out

    def top_circle(self, cx, cy, r):
        return ((self.tx + 0.5 - cx) ** 2 + (self.ty + 0.5 - cy) ** 2) <= r * r

    # ---- to the canvas
    def full(self, strip=None, top=None, bottom=None, dtype=bool, fill=False):
        out = np.full((self.cv.h, self.cv.w), fill, dtype)
        self.b.place(out, strip, top, bottom)
        return out

    def paint(self, strip, color, kind, tone=None, top=None, bottom=None, top_tone=None, bottom_tone=None,
              edge=None, ao=1.0, glow=0.0):
        m = self.full(strip, top, bottom)
        if not m.any():
            return -1
        t = np.zeros((self.cv.h, self.cv.w), np.float32)
        if tone is not None:
            self.b.place(t, strip=np.broadcast_to(tone, (self.H, self.SW)) if strip is not None else None)
        if top_tone is not None and top is not None:
            self.b.place(t, top=np.broadcast_to(top_tone, top.shape))
        if bottom_tone is not None and bottom is not None:
            self.b.place(t, bottom=np.broadcast_to(bottom_tone, bottom.shape))
        return self.cv.piece(m, color, kind if kind != "glow" else "glow", t, edge or EDGE.get(kind, EDGE["metal"]), ao, glow)

    def shade(self, strip, steps, top=None, top_steps=0):
        m = self.full(strip, top)
        t = np.zeros((self.cv.h, self.cv.w), np.float32)
        if strip is not None:
            self.b.place(t, strip=np.broadcast_to(steps, (self.H, self.SW)).astype(np.float32))
        if top is not None:
            self.b.place(t, top=np.broadcast_to(top_steps, top.shape).astype(np.float32))
        self.cv.shade(m, t)

    def erase(self, strip=None, top=None, bottom=None):
        self.cv.erase(self.full(strip, top, bottom))

    def pix(self, strip_mask, tone_value):
        """Fixed tone on pixels that are already painted (details after finish())."""
        m = self.full(strip_mask)
        self.cv.tone[m & (self.cv.rid >= 0)] = tone_value


# ------------------------------------------------------------------------------------------------- tone helpers

def vband(bp, mask, kind, flip=False):
    """Polished-metal banding over the rows the mask covers (per column run)."""
    t = np.zeros(mask.shape, np.float32)
    cols = np.nonzero(mask.any(axis=0))[0]
    for c in cols:
        ys = np.nonzero(mask[:, c])[0]
        if len(ys) == 0:
            continue
        # split into runs
        runs = np.split(ys, np.nonzero(np.diff(ys) > 1)[0] + 1)
        for r in runs:
            prof = ak.band_profile(len(r), kind)
            if flip:
                prof = prof[::-1]
            t[r, c] = prof
    return t


def convex(bp, mask, ridge=True, strength=1.0):
    """Horizontal shading for a plate curving round the body: lit on the player's-right half of each face (the light
    is top left), a bright ridge line down the middle of the front."""
    t = np.zeros(mask.shape, np.float32)
    rel = (bp.lx + 0.5) / bp.fw
    t += np.where(rel < 0.42, 0.35, np.where(rel > 0.72, -0.45, 0.0)) * strength
    if ridge:
        mid = bp.W // 2
        t += np.where(bp.front & (bp.lx == mid - 1), 0.9, 0) + np.where(bp.front & (bp.lx == mid), -0.5, 0)
        t += np.where(bp.back & (bp.lx == mid - 1), 0.6, 0) + np.where(bp.back & (bp.lx == mid), -0.4, 0)
    return t * mask


def run_pos(mask):
    """For every pixel of a mask: where it sits in its column's run, 0 at the run's top to 1 at its bottom, and the
    run's length."""
    pos = np.zeros(mask.shape, np.float32)
    ln = np.zeros(mask.shape, np.float32)
    H = mask.shape[0]
    for c in np.nonzero(mask.any(axis=0))[0]:
        col = mask[:, c]
        y = 0
        while y < H:
            if not col[y]:
                y += 1
                continue
            y1 = y
            while y1 < H and col[y1]:
                y1 += 1
            n = y1 - y
            pos[y:y1, c] = (np.arange(n) + 0.5) / n
            ln[y:y1, c] = n
            y = y1
    return pos, ln


LIGHT = -0.6     # the light's direction round the body (radians from the front, negative = the player's right)


def form(bp, mask, kind="metal", amp=1.0, vert=1.0, spec=1.0, light=LIGHT, roll=None):
    """Shading for a plate that curves round the body: a lit side facing the light (front, player's right), a core
    shadow turning away from it, a top light and bottom shadow along each column run, a bounce light on the lowest
    row, and for polished materials a specular streak. Smooth values: the ramp steps make the contour bands."""
    theta = 2 * np.pi * bp.ax / bp.SW
    hd = np.cos(theta - light)
    hd = np.where(hd > 0, hd, hd * 0.45)            # the back only a little darker: the game lights it too
    v, ln = run_pos(mask)
    prof = np.interp(v, [0.0, 0.12, 0.4, 0.75, 0.93, 1.0], [0.6, 0.4, 0.05, -0.45, -0.65, -0.3])
    prof = prof * np.clip(ln / 10.0, 0.35, 1.0)        # short plates: a gentler top-to-bottom change
    if roll is not None:
        prof = prof * roll
    t = (1.2 * hd - 0.3) * amp + prof * vert
    if spec and kind in METALS:
        sx = np.abs(theta - light * 0.75)
        streak = (sx < (1.6 * np.pi / bp.SW)) & (v < 0.62) & (ln >= 7)
        t = t + np.where(streak, 1.15 * spec, 0) + np.where((sx < (3.2 * np.pi / bp.SW)) & ~streak & (v < 0.5) & (ln >= 7), 0.3 * spec, 0)
    return (t * mask).astype(np.float32)


def top_form(bp, kind="metal", amp=1.0, cx=0.38, cy=0.7, spec=1.0):
    """Shading for a top face seen from above: a highlight towards the front and the player's right."""
    u = (bp.tx + 0.5) / bp.W
    w = (bp.ty + 0.5) / bp.D
    d = np.hypot((u - cx) * 1.1, (w - cy) * 1.0)
    t = (1.25 - 2.0 * d) * amp
    if spec and kind in METALS:
        t = t + np.where(d < 0.12, 1.0 * spec, 0)
    return t


def ridge_tone(bp, mask, back=True):
    """A raised ridge down the middle of the front (and back): a lit line with its shadow beside it."""
    t = np.where(bp.front & (np.abs(bp.ax + 0.5) < 0.5), 1.1, 0) + np.where(bp.front & (np.abs(bp.ax - 0.5) < 0.5), -0.7, 0)
    if back:
        t = t + np.where(bp.back & (np.abs(bp.bx + 0.5) < 0.5), 0.8, 0) + np.where(bp.back & (np.abs(bp.bx - 0.5) < 0.5), -0.5, 0)
    return t * mask


def lames(bp, mask, height, kind="metal", y0=None, curve=0.0):
    """Overlapping horizontal plates (faulds, pauldron lames): each strip lit at its top, dark at its lower lip.
    curve: the plates bow down at the middle of the front (positive) or up (negative), in rows."""
    t = np.zeros(mask.shape, np.float32)
    ys = np.nonzero(mask.any(axis=1))[0]
    if len(ys) == 0:
        return t
    start = ys.min() if y0 is None else y0
    bow = curve * np.cos(2 * np.pi * bp.ax / bp.SW) if curve else 0.0
    k = np.floor(bp.y - start - bow + 1000 * height).astype(int) % int(height)
    t = np.where(k == 0, 1.3, np.where(k == 1, 0.5, np.where(k == height - 1, -1.4, np.where(k == height - 2, -0.5, 0.0))))
    return t * mask


# ------------------------------------------------------------------------------------------------- stamps

GLYPHS = {
    # small emblems, '#' = mark, '+' = highlight, '-' = shadow (drawn over whatever is there)
    "anvil": ["#######", " ##### ", "  ###  ", " ##### "],
    "sword": ["   +   ", "   #   ", "   #   ", "   #   ", " ##### ", "   #   ", "   -   "],
    "shield": [" ##### ", "#+++++#", "#+###+#", "#+###+#", " #+++# ", "  #+#  ", "   #   "],
    "sun": ["#  #  #", " # # # ", "  ###  ", "### ###", "  ###  ", " # # # ", "#  #  #"],
    "star": ["   #   ", "   #   ", "  ###  ", "#######", "  ###  ", " ## ## ", "#     #"],
    "eye": ["  ###  ", " #+++# ", "#+#-#+#", " #+++# ", "  ###  "],
    "fang": ["#     #", "##   ##", " #   # ", " #   # ", "  # #  "],
    "leaf": ["   #   ", "  ###  ", " ##### ", " ##+## ", "  ###  ", "   #   ", "   #   "],
    "crescent": ["  ###  ", " #     ", "#      ", "#      ", " #     ", "  ###  "],
    "flame": ["   #   ", "  ##   ", "  ###  ", " ##### ", " ##+## ", "  ###  "],
    "snow": ["#  #  #", " # # # ", "  ###  ", "#######", "  ###  ", " # # # ", "#  #  #"],
    "skull": [" ##### ", "#######", "#-##-##", "#######", " # # # "],
    "crown": ["#  #  #", "## # ##", "#######", "#+#+#+#", "#######"],
    "wing": ["#      ", "##     ", "###    ", "####   ", " ####  ", "  #### "],
    "spider": ["#  #  #", " # # # ", "  ###  ", "#######", "  ###  ", " # # # ", "#  #  #"],
    "tower": ["# # # #", "#######", " ##### ", " ##-## ", " ##-## ", " ##### "],
    "arrow": ["   #   ", "  ###  ", " # # # ", "   #   ", "   #   ", "  # #  ", " #   # "],
    "chalice": ["#######", " ##### ", "  ###  ", "   #   ", "   #   ", " ##### "],
    "moon": ["  ###  ", " ##    ", "##     ", "##     ", " ##    ", "  ###  "],
    "rune": ["#  #", "## #", "# ##", "#  #"],
}


def stamp(bp, name, cx, y, color, kind="gold", tone=0.5, glow=0.0, scale=1, face="front"):
    """Paint a glyph centred on ax=cx (front) or bx=cx (back) at row y."""
    g = GLYPHS[name]
    h, w = len(g), max(len(r) for r in g)
    m = bp.S()
    hi = bp.S()
    lo = bp.S()
    coord = bp.ax if face == "front" else bp.bx
    colix = np.floor(coord - (cx - (w * scale) / 2.0)).astype(int)
    for r, row in enumerate(g):
        for c, ch in enumerate(row):
            if ch == " ":
                continue
            for sy in range(scale):
                for sxx in range(scale):
                    yy = int(y) + r * scale + sy
                    sel = (colix == c * scale + sxx) & (bp.y == yy)
                    if ch == "#":
                        m |= sel
                    elif ch == "+":
                        m |= sel
                        hi |= sel
                    elif ch == "-":
                        m |= sel
                        lo |= sel
    t = np.where(hi, tone + 1.2, np.where(lo, tone - 1.2, tone))
    return bp.paint(m, color, kind, t, edge=(0.9, 0.4, -0.9, -0.4), ao=0.8, glow=glow)


def rivets(w, bp, mask_pts, color, kind="metal", coord="front"):
    """Rivet heads: a bright pixel with a dark one below it, on top of what is there. coord "back" measures x from
    the middle of the back."""
    c = bp.ax if coord == "front" else bp.bx
    m = bp.S()
    for (cx, y) in mask_pts:
        m |= (np.floor(c) == np.floor(cx)) & (bp.y == y)
    return bp.paint(m, color, kind, 1.8, edge=(0.6, 0.3, -1.6, -1.0), ao=1.6)


def gem(w, bp, cx, y, color, size=2, glow=0.6, coord="front"):
    """A cut gem: a dark setting, a saturated body, a white glint."""
    c = bp.ax if coord == "front" else bp.bx
    m = (np.abs(c - cx) < size / 2.0) & (bp.y >= y) & (bp.y < y + size)
    t = np.where((bp.y == y) & (c < cx), 2.6, np.where(bp.y == y + size - 1, -0.6, 0.6))
    return bp.paint(m, color, "crystal", t, edge=(0.6, 0.5, -0.8, -0.5), ao=1.2, glow=glow)


def stitches(bp, path, color, kind="cloth", every=2, tone=1.4):
    m = path & (((bp.sx + bp.y.astype(int)) % every) == 0)
    return bp.paint(m, color, kind, tone, edge=(0, 0, 0, 0), ao=0.5)


# ================================================================================================= the set builder

class Worn:
    """Paints one set: design = {"pal": {...}, "head": {...}, "chest": {...}, "legs": {...}, "feet": {...}}."""

    def __init__(self, design):
        self.d = design
        self.pal = design["pal"]
        self.extras = {1: [], 2: []}
        self.base = rig.base_boxes()
        self.rng = np.random.default_rng(design.get("seed", 7))

    # ---- palette: (colour, ramp kind)
    def c(self, key, kind=None):
        k0 = key
        while key not in self.pal or self.pal[key] is None:
            key = FALLBACK.get(key)
            if key is None:
                raise KeyError("palette has no %s" % k0)
            if key.startswith("#"):
                return key[1:], (kind or DEFAULT_KIND.get(k0, "metal"))
        v = self.pal[key]
        if key != k0 and kind is None:
            kind = DEFAULT_KIND.get(k0) if k0 in ("mail",) else None
        if isinstance(v, tuple):
            return v[0], (kind or v[1])
        return v, (kind or DEFAULT_KIND.get(key, "metal"))

    def has(self, key):
        return self.pal.get(key) is not None

    def gem_color(self):
        for k in ("gem", "glow", "crystal"):
            if self.has(k):
                return self.c(k)[0]
        return "e03a3a"

    def box(self, layer, name):
        return next(b for b in self.base[layer] if b.name == name)

    def add(self, b, painter, **opts):
        b.painter = painter
        b.opts = opts
        self.extras[b.layer].append(b)
        return b

    # ---- build
    def build(self):
        d = self.d
        # extra parts first (their shapes decide some of the painting)
        for slot in ("head", "chest", "legs", "feet"):
            for name, opts in d.get(slot, {}).get("extras", []):
                EXTRAS[name](self, **opts)
        # every boot gets the toe of a foot (steel caps on plate, a rounded leather toe on soft boots) unless the design
        # has its own or says toes=False: a boot reads as a boot, not as the bottom of a box
        feet = d.get("feet")
        if feet and "kind" in feet and feet.get("toes", True) and not any(n == "toes" for n, _ in feet.get("extras", [])):
            k = feet["kind"]
            ex_toes(self, key=feet.get("metal", "metal") if k == "plate" else feet.get("leather", "leather"), long=1.25)
        self.uv_h = {}
        for layer in (1, 2):
            self.uv_h[layer] = rig.pack(self.extras[layer])
        self.cv = {}
        for layer in (1, 2):
            boxes = [b for b in self.base[layer] if b.name != "hat" or layer == 1] + self.extras[layer]
            th = self.uv_h[layer] * rig.K
            self.cv[layer] = ak.Canvas(rig.TEX, th, rig.topology(boxes, rig.TEX, th))
        head = d.get("head")
        if head and "kind" in head:
            HEADS[head["kind"]](self, BP(self.cv[1], self.box(1, "head")), head)
            hat = BP(self.cv[1], self.box(1, "hat"))
            for fn in head.get("hat", []):
                HAT[fn[0]](self, hat, **fn[1])
        chest = d.get("chest")
        if chest and "kind" in chest:
            BODIES[chest["kind"]](self, BP(self.cv[1], self.box(1, "body")), chest)
            ARMS[chest.get("arms", chest["kind"])](self, BP(self.cv[1], self.box(1, "arm")), chest)
        legs = d.get("legs")
        if legs and "kind" in legs:
            WAISTS[legs.get("waist", legs["kind"])](self, BP(self.cv[2], self.box(2, "body")), legs)
            LEGS[legs["kind"]](self, BP(self.cv[2], self.box(2, "leg")), legs)
        feet = d.get("feet")
        if feet and "kind" in feet:
            BOOTS[feet["kind"]](self, BP(self.cv[1], self.box(1, "leg")), feet)
        for layer in (1, 2):
            for b in self.extras[layer]:
                if getattr(b, "twin_of", None) is None:
                    b.painter(self, BP(self.cv[layer], b), **b.opts)
        out = {}
        for layer in (1, 2):
            self.cv[layer].finish()
            for fn in self.d.get("post", []):
                pass
            out[layer] = self.cv[layer].render()
            out["glow%d" % layer] = self.cv[layer].glow_mask()
        out["parts"] = [dict(b.to_json(), slot=b.slot, layer=b.layer) for layer in (1, 2) for b in self.extras[layer]]
        out["uv_height"] = {1: self.uv_h[1], 2: self.uv_h[2]}
        return out


# a missing palette key borrows another's colour ("#rrggbb": a fixed colour)
FALLBACK = {"mail": "metal", "metal": "trim", "trim": "metal", "scale": "leather", "cloth2": "cloth", "leather2": "leather",
            "leather": "cloth", "cloth": "leather", "lining": "cloth2", "fur": "leather", "bone": "trim", "crystal": "glow",
            "glow": "trim", "stone": "metal", "dark": "#141018", "thread": "#d8c49a", "gem": "glow"}

DEFAULT_KIND = {"metal": "metal", "metal2": "metal", "trim": "gold", "cloth": "cloth", "cloth2": "cloth", "lining": "cloth",
                "leather": "leather", "leather2": "leather", "mail": "metal", "fur": "fur", "bone": "bone", "gem": "crystal",
                "glow": "glow", "dark": "dark", "scale": "scale", "stone": "stone", "crystal": "crystal"}


# ------------------------------------------------------------------------------------------------- shared garment bits

def material_tone(w, bp, mask, kind):
    """What a plate is made of, on top of its shape: rough chipped stone, faceted ice and crystal, layered scales."""
    if not mask.any():
        return 0.0
    if kind == "stone":
        blocks = ak.hash01((bp.sx + (bp.y.astype(int) // 3) % 2 * 2) // 4, bp.y.astype(int) // 3, int(w.rng.integers(1000)))
        t = np.where(blocks > 0.7, 0.5, np.where(blocks < 0.25, -0.5, 0.0))
        grit = ak.hash01(bp.sx, bp.y.astype(int), 17) > 0.9
        return (t - np.where(grit, 0.6, 0)) * mask
    if kind == "crystal":
        return ak.facet_tone(mask, int(w.rng.integers(1000))) * 0.55 * mask
    if kind == "scale":
        return ak.scale_tone(bp.H, bp.SW, 4) * 0.7 * mask
    return 0.0


def plate_finish(w, bp, o, mask, seed=1):
    """The optional finishing passes every plate painter shares: glowing or dark cracks, an etched border, wear."""
    if not mask.any():
        return
    c = o.get("cracks")
    if c:
        cr = ak.cracks(mask, seed + 3, n=o.get("crack_n", 5), length=o.get("crack_len", 9))
        if c == "glow" and w.has("glow"):
            glow_line(w, bp, cr, "glow", 1.0)
            halo = ak.grow(cr, 1) & mask & ~cr
            bp.shade(halo, 0.6)
        else:
            bp.shade(cr, -1.8)
            bp.shade(np.roll(cr, 1, axis=0) & mask & ~cr, 0.8)
    if o.get("etch"):
        etch(w, bp, mask, o.get("etch_inset", 2), o.get("etch_key"), glow=o.get("etch_glow", 0.0))
    if o.get("wear"):
        wear(w, bp, mask, 6, seed)


def plate(w, bp, mask, key="metal", ridge=False, curve=1.0, extra=None, edge=None, ao=1.0, flip=False, glow=0.0, spec=1.0):
    col, kind = w.c(key)
    t = form(bp, mask, kind, amp=curve, spec=spec if kind in METALS else 0.0)
    if ridge:
        t = t + ridge_tone(bp, mask)
    t = t + material_tone(w, bp, mask, kind)
    if extra is not None:
        t = t + extra
    return bp.paint(mask, col, kind, t, edge=edge, ao=ao, glow=glow)


def cloth(w, bp, mask, key="cloth", seed=1, period=5.0, strength=0.9, extra=None, edge=None, ao=1.0, slant=0.0):
    col, kind = w.c(key, "cloth")
    t = ak.cloth_folds(bp.H, bp.SW, seed, period, strength, slant) * 0.85
    t = t + form(bp, mask, "cloth", amp=0.6, vert=0.7, spec=0)
    if extra is not None:
        t = t + extra
    return bp.paint(mask, col, kind, t * 1.0, edge=edge, ao=ao)


def leather(w, bp, mask, key="leather", seed=3, extra=None, edge=None, ao=1.0):
    col, kind = w.c(key, "leather")
    t = ak.leather_tone(bp.H, bp.SW, seed) + form(bp, mask, "leather", amp=0.7, vert=0.8, spec=0)
    if extra is not None:
        t = t + extra
    return bp.paint(mask, col, kind, t, edge=edge, ao=ao)


def mail(w, bp, mask, key="mail"):
    col, kind = w.c(key, "metal")
    t = ak.mail_tone(bp.H, bp.SW) + form(bp, mask, "metal", amp=0.6, vert=0.5, spec=0) - 0.3
    return bp.paint(mask, col, kind, t, edge=(0.6, 0.2, -1.0, -0.3), ao=1.0)


def quilt(w, bp, mask, key="cloth2"):
    col, kind = w.c(key, "cloth")
    t = ak.quilt_tone(bp.H, bp.SW, 4) * 0.8 + convex(bp, mask, False, 0.5)
    return bp.paint(mask, col, kind, t, edge=(0.5, 0.2, -1.0, -0.3), ao=1.0)


def fur(w, bp, mask, key="fur", seed=5, jag=True):
    col, kind = w.c(key, "fur")
    t = ak.fur_tone(bp.H, bp.SW, seed) + vband(bp, mask, "leather") * 0.8
    return bp.paint(mask, col, kind, t, edge=(0.9, 0.3, -1.0, -0.4), ao=1.0)


def scales(w, bp, mask, key="scale", size=4):
    col, kind = w.c(key, "scale")
    t = ak.scale_tone(bp.H, bp.SW, size) + convex(bp, mask, False, 0.5)
    return bp.paint(mask, col, kind, t, edge=(1.0, 0.4, -1.2, -0.5), ao=1.0)


def band(w, bp, y0, y1, key="trim", where=None, tone=0.0, pattern=None, glow=0.0):
    """A band round the box (belt, brow band, hem, rim)."""
    col, kind = w.c(key)
    m = bp.rows(y0, y1) if where is None else (bp.rows(y0, y1) & where)
    h = y1 - y0
    t = np.where(bp.y == y0, 1.0, np.where(bp.y == y1 - 1, -0.9 if h > 1 else 0.2, 0.0)) + tone
    if pattern == "rope":
        t = t + np.where(((bp.sx + bp.y.astype(int)) % 3) == 0, 0.8, np.where(((bp.sx + bp.y.astype(int)) % 3) == 2, -0.6, 0))
    elif pattern == "studs":
        t = t + np.where((bp.sx % 4 == 1) & (bp.y == y0 + h // 2), 1.6, 0)
    elif pattern == "zig":
        t = t + np.where(((bp.sx + (bp.y - y0).astype(int) * 2) % 4) == 0, 0.9, 0)
    elif pattern == "inlay":
        t = t + np.where((bp.sx % 6 == 2) & (bp.y == y0 + h // 2), 1.8, 0) + np.where((bp.sx % 6 == 3) & (bp.y == y0 + h // 2), 1.2, 0)
    return bp.paint(m, col, kind, t, edge=EDGE.get(kind), ao=1.0, glow=glow)


def buckle(w, bp, cx, y, h=3, key="trim"):
    col, kind = w.c(key)
    outer = (np.abs(bp.ax - cx) < 2.0) & bp.rows(y, y + h)
    hole = (np.abs(bp.ax - cx) < 0.6) & bp.rows(y + 1, y + h - 1)
    t = np.where(bp.y == y, 1.4, np.where(bp.y == y + h - 1, -0.8, 0.3)) + np.where(bp.ax < cx - 0.5, 0.4, 0)
    bp.paint(outer & ~hole, col, kind, t, edge=(0.8, 0.4, -1.0, -0.6), ao=1.4)


def emblem(w, bp, name, y, key="trim", cx=0.0, face="front", glow=0.0, scale=1):
    col, kind = w.c(key)
    return stamp(bp, name, cx, y, col, kind, 0.6, glow, scale, face)


def glow_line(w, bp, mask, key="glow", strength=1.0):
    col, kind = w.c(key, "glow")
    t = np.full(mask.shape, 1.0)
    return bp.paint(mask, col, "glow", t, edge=(0.6, 0.3, -0.6, -0.3), ao=0.3, glow=strength)


def wear(w, bp, mask, n=6, seed=1):
    """Scratches and nicks on worn steel: a few light pixels with a dark one beside."""
    rng = np.random.default_rng(seed)
    ys, xs = np.nonzero(mask)
    if len(ys) == 0:
        return
    s = bp.S()
    d = bp.S()
    for _ in range(n):
        i = rng.integers(len(ys))
        y, x = ys[i], xs[i]
        L = rng.integers(1, 3)
        for k in range(L):
            if y + k < bp.H and x + k < bp.SW and mask[y + k, x + k]:
                s[y + k, x + k] = True
        if y + 1 < bp.H and mask[y + 1, x]:
            d[y + 1, x] = True
    bp.shade(s & mask, 1.4)
    bp.shade(d & mask & ~s, -1.0)


# ------------------------------------------------------------------------------------------------- helmets

def dome(bp, cr=10.0, cc=5.5, k=0.2, base=1.2):
    """Tone for a top face seen from above: brightest towards the front and the player's right (the light)."""
    d = np.hypot(bp.ty + 0.5 - cr, bp.tx + 0.5 - cc)
    return base - k * d


def head_rim_bottom(w, bp, key="metal", width=2):
    col, kind = w.c(key)
    ring = ~((bp.tx >= width) & (bp.tx < bp.W - width) & (bp.ty >= width) & (bp.ty < bp.D - width))
    bp.paint(None, col, kind, bottom=ring, bottom_tone=-1.6, edge=(0, 0, 0, 0))


FACE_OF_STYLE = {"sallet": "slit", "greathelm": "cross", "tower": "cross", "bascinet": "snout", "kettle": "open", "barbute": "y",
                 "nasal": "nasal", "open": "open", "bars": "bars", "cheek": "cheek", "mask": "eyes", "cap": "open", "horned": "cheek"}


def face_hole(bp, face):
    """The transparent opening of a helmet's face (the wearer's face shows through), or None for a closed helm."""
    if face == "y":
        return bp.front_poly([(-6, 6.5), (6, 6.5), (6, 9.5), (2.5, 10.5), (2.5, 16), (-2.5, 16), (-2.5, 10.5), (-6, 9.5)])
    if face == "cheek":
        return bp.front_poly([(-6, 6), (6, 6), (6, 9.5), (3.5, 12), (3.5, 16), (-3.5, 16), (-3.5, 12), (-6, 9.5)])
    if face == "open":
        return bp.front_poly([(-5, 5.5), (5, 5.5), (6, 6.5), (6, 16), (-6, 16), (-6, 6.5)])
    if face == "nasal":
        return bp.front_poly([(-5, 6), (5, 6), (6, 7), (6, 16), (-6, 16), (-6, 7)]) & ~(bp.around(1.01) & bp.rows(0, 12))
    if face == "bars":
        o = bp.front_poly([(-6, 6), (6, 6), (6, 14), (-6, 14)])
        bars = (np.mod(bp.ax + 6.0, 3.0) < 1.0) | bp.rows(9, 10)
        return o & ~bars
    return None


def etch(w, bp, mask, inset=2, key=None, glow=0.0):
    """An engraved line following a plate's outline a few pixels in: a dark groove with a lit lower lip."""
    inner = ak.shrink(mask, inset) & ~ak.shrink(mask, inset + 1)
    if key:
        col, kind = w.c(key)
        bp.paint(inner, col, kind, 0.4, edge=(0.6, 0.3, -0.8, -0.3), ao=0.5, glow=glow)
    else:
        bp.shade(inner, -1.1)
        lip = np.roll(inner, 1, axis=0) & mask & ~inner
        bp.shade(lip, 0.5)


def head_helm(w, bp, o):
    """A metal helm. style picks the shape and the default face: sallet (eye slit), greathelm / tower (cross slit),
    bascinet (snouted visor), barbute (Y opening), cheek (arched opening with cheek guards), nasal, open, bars (a grille
    over the face), mask (closed, two eye holes), cap (a skull cap over an open face), kettle (open, wear with a brim)."""
    style = o.get("style", "sallet")
    face = o.get("face", FACE_OF_STYLE.get(style, "slit"))
    key = o.get("metal", "metal")
    trim = o.get("trim", "trim")
    col, kind = w.c(key)
    hole = face_hole(bp, face)
    if hole is None:
        hole = bp.S()
    shell = ~hole
    if style == "cap":
        shell &= bp.rows(0, 6) | bp.back | (bp.sides & bp.rows(0, 12 if o.get("cheeks", True) else 7))
    if style == "horned":
        pass
    t = form(bp, shell, kind)
    if o.get("fluted"):
        fl = shell & bp.rows(0, 7) & ~bp.back
        t = t + np.where(fl & (np.mod(bp.ax, 3.0) < 1.0), 0.9, 0) + np.where(fl & (np.mod(bp.ax - 1.0, 3.0) < 1.0), -0.6, 0)
    bp.paint(shell, col, kind, t, top=bp.T(True), top_tone=top_form(bp, kind, cy=0.75))
    head_rim_bottom(w, bp, key)
    # the rim round the face opening: a rolled edge, lit along the brow
    if hole.any():
        rim = ak.grow(hole, 1) & ~hole & shell
        above = np.roll(hole, -1, axis=0) & rim
        bp.shade(above, 1.3)
        bp.shade(rim & ~above & (bp.ax < 0), 0.5)
        bp.shade(rim & ~above & (bp.ax >= 0), -0.7)
    # raised comb / ridge over the crown
    if o.get("ridge", style in ("sallet", "bascinet", "kettle", "nasal", "barbute", "cheek", "cap")):
        ridge = (bp.around(1.01) | bp.around_back(1.01)) & bp.rows(0, o.get("ridge_rows", 5)) & shell
        rtop = np.abs(bp.tx + 0.5 - bp.W / 2) < 1.01
        tr, tk = w.c(o.get("ridge_key", key))
        bp.paint(ridge, tr, tk, np.where(bp.ax < 0, 1.2, -0.3) + np.where(bp.back, -0.4, 0), top=rtop,
                 top_tone=np.where(bp.tx < bp.W / 2, 1.8, 0.4), edge=(1.2, 0.8, -1.2, -0.9))
    # brow band
    if o.get("band", True):
        y0 = o.get("band_y", 3 if style in ("greathelm", "tower") else 4)
        band(w, bp, y0, y0 + 2, trim, where=shell & ~ak.grow(hole, 1), pattern=o.get("band_pattern"))
    void = w.c("dark")[0] if w.has("dark") else "100e16"
    slit = bp.S()
    if face == "slit":
        slit = bp.front_poly([(-6.5, 7.5), (6.5, 7.5), (6.5, 9.4), (-6.5, 9.4)])
    elif face == "cross":
        slit = (bp.around(6.5) & bp.rows(7, 9) & ~bp.around(0.99)) | (bp.around(1.01) & bp.rows(10, 14))
    elif face == "snout":
        slit = bp.front_poly([(-6, 7), (-1, 8.5), (1, 8.5), (6, 7), (6, 8.6), (1, 10), (-1, 10), (-6, 8.6)])
    elif face == "eyes":
        slit = bp.front_poly([(-5, 7), (-1.5, 8), (-1.5, 9.5), (-4.5, 9.5)]) | bp.front_poly([(5, 7), (1.5, 8), (1.5, 9.5), (4.5, 9.5)])
    if slit.any():
        bp.paint(slit, void, "dark", -2.2, edge=(-0.6, 0, 0.4, 0), ao=0)
        lip = np.roll(slit, 1, axis=0) & ~slit
        bp.shade(lip, 1.5)
        brow = np.roll(slit, -1, axis=0) & ~slit
        bp.shade(brow, -0.8)
        if o.get("eyes"):
            gcol = w.pal.get("glow") or "ffffff"
            em = slit & (bp.y == bp.y[slit].max()) & ((np.abs(np.abs(bp.ax) - 3.0) < 1.01))
            bp.paint(em, gcol, "glow", 1.6, edge=(0, 0, 0, 0), ao=0, glow=1.0)
        if face in ("slit", "cross", "snout"):
            holes = bp.S()
            for x, y in [(x, y) for y in (11, 13) for x in (-4.5, -2.5, 2.5, 4.5)]:
                holes |= (np.abs(bp.ax - x) < 0.5) & (bp.y == y)
            bp.paint(holes, void, "dark", -2.0, edge=(0, 0, 0, 0), ao=0)
            bp.shade(np.roll(holes, 1, axis=0) & ~holes, 1.2)
    if face == "cross":
        cross = (bp.around(1.01) & bp.rows(2, 16)) & ~bp.rows(7, 9) & ~slit
        plate(w, bp, cross, o.get("ridge_key", trim), extra=np.where(bp.ax < 0, 0.6, -0.3), edge=(1.2, 0.8, -1.2, -0.8))
    if face == "bars":
        bars = bp.front_poly([(-6, 6), (6, 6), (6, 14), (-6, 14)]) & ~hole
        bp.shade(bars & (np.mod(bp.ax + 6.0, 3.0) < 0.5), 0.8)
    # hinge plates / cheek seam on the sides
    seam = bp.sides & (np.abs(np.abs(bp.ax) - 13.5) < 0.5) & bp.rows(6, 15) & shell
    bp.shade(seam, -1.0)
    bp.shade(np.roll(seam, 1, axis=1) & bp.sides & shell & bp.rows(6, 15), 0.7)
    if o.get("etch"):
        etch(w, bp, shell & bp.rows(0, 16) & ~bp.back, 2, o.get("etch_key"), glow=o.get("etch_glow", 0.0))
    if o.get("rivets", True):
        y0 = o.get("band_y", 3 if style in ("greathelm", "tower") else 4)
        pts = [(x, y0) for x in (-6.5, 6.5, -13, 13, 20, -20, 26, -26)]
        rivets(w, bp, pts, w.c(trim)[0], w.c(trim)[1])
    if o.get("cheek_rivets") and hole.any():
        rivets(w, bp, [(-7.0, 12), (7.0, 12), (-7.0, 14), (7.0, 14)], w.c(trim)[0], w.c(trim)[1])
    if o.get("aventail"):
        av = bp.rows(12, 16) & ~bp.front
        mail(w, bp, av, o.get("aventail_key", "mail"))
    if o.get("gem"):
        gem(w, bp, 0, o.get("gem_y", 2), w.gem_color(), 2)
    if o.get("emblem"):
        emblem(w, bp, o["emblem"], o.get("emblem_y", 0), o.get("emblem_key", trim), glow=o.get("emblem_glow", 0.0))
    helm_back(w, bp, o, shell, key, trim)
    plate_finish(w, bp, {k: v for k, v in o.items() if k != "etch"}, shell & ~bp.rows(3, 7), 3)


def helm_back(w, bp, o, shell, key, trim):
    """The back of a helm, so it is never a bare slab: a raised spine down the middle, a nape guard of overlapping
    lames that wraps round onto the sides, rivets on the lames and a small crest plate under the band."""
    col, kind = w.c(key)
    if not (shell & bp.back).any():
        return
    y_n = o.get("nape_y", 10)
    wrap = np.abs(bp.bx) < o.get("nape_wrap", 13)
    nape = shell & bp.rows(y_n, 16) & wrap & ~bp.front
    if nape.any():
        h = o.get("nape_lame", 3)
        t = 0.55 * form(bp, nape, kind, spec=0) + lames(bp, nape, h, kind, y0=y_n)
        # the lames flare out: their outer ends a step darker as they turn away
        t = t + np.where(np.abs(bp.bx) > 9, -0.4, 0)
        bp.paint(nape, col, kind, t, edge=(0.9, 0.4, -1.2, -0.6), ao=1.2)
        # the plate above casts a shadow onto the first lame
        bp.shade(shell & (bp.y == y_n - 1) & wrap & ~bp.front, -0.9)
        rows_ = [y for y in range(y_n + 1, 16, h)]
        pts = [(x, y) for y in rows_ for x in (-5.5, 5.5)]
        tc, tk = w.c(trim)
        rivets(w, bp, pts, tc, tk, coord="back")
    # the spine: a raised comb from the crown down to the nape guard
    spine = shell & bp.back & (np.abs(bp.bx) < 1.01) & bp.rows(0, y_n)
    if spine.any():
        sc, sk = w.c(o.get("ridge_key", key))
        bp.paint(spine, sc, sk, np.where(bp.bx < 0, 1.3, -0.5) + np.where(bp.y < 3, 0.4, 0),
                 edge=(1.0, 0.6, -1.0, -0.8), ao=1.0)
        bp.shade(shell & bp.back & (np.abs(bp.bx - 1.5) < 0.5) & bp.rows(0, y_n), -0.6)
    # a keystone plate on the back of the brow band
    y0 = o.get("band_y", 4)
    if o.get("band", True):
        tc, tk = w.c(trim)
        plate_ = shell & bp.back & bp.back_poly([(-2.5, y0 + 2), (2.5, y0 + 2), (2.5, y0 + 4), (0.5, y0 + 5.5), (-0.5, y0 + 5.5), (-2.5, y0 + 4)])
        bp.paint(plate_, tc, tk, np.where(bp.y == y0 + 2, 1.0, 0.2) + np.where(bp.bx < 0, 0.4, -0.2), edge=(0.9, 0.5, -1.1, -0.6), ao=1.3)


def head_hood(w, bp, o):
    """A cloth or leather hood. style: hood (face open), cowl (a mask over the mouth), reaper (the face lost in
    shadow, eyes glowing), veil (a long cloth hood)."""
    style = o.get("style", "hood")
    key = o.get("cloth", "cloth")
    col, kind = w.c(key, "cloth")
    opening = bp.front_poly([(-6, 16), (-6, 8), (-5, 5.5), (-3, 4.2), (3, 4.2), (5, 5.5), (6, 8), (6, 16)])
    shell = ~opening
    t = ak.cloth_folds(bp.H, bp.SW, 11, 6.0, 0.8) + np.where(bp.rows(0, 3), 0.5, 0) + convex(bp, shell, False, 0.6)
    seam = bp.around_back(0.99) | (np.abs(bp.ax) > 30)
    top_seam = np.abs(bp.tx + 0.5 - bp.W / 2) < 1.0
    tt = dome(bp, 10, 6, 0.16, 0.9) + np.where(top_seam, -1.2, 0)
    bp.paint(shell, col, kind, t + np.where(seam & bp.back, -0.8, 0), top=bp.T(True), top_tone=tt)
    # bottom of the hood: open, a hem ring
    ring = ~((bp.tx >= 2) & (bp.tx < bp.W - 2) & (bp.ty >= 2) & (bp.ty < bp.D - 2))
    bp.paint(None, col, kind, bottom=ring, bottom_tone=-1.2, edge=(0, 0, 0, 0))
    # rolled rim round the face
    rim = ak.grow(opening, 2) & ~opening & bp.front
    lcol, lk = w.c(o.get("rim", "lining" if w.has("lining") else key), "cloth")
    rt = np.where(ak.grow(opening, 1) & rim, -0.6, 0.9)
    bp.paint(rim, lcol, lk, rt, edge=(0.8, 0.4, -0.6, -0.3), ao=0.8)
    if style == "cowl":
        mcol, mk = w.c(o.get("mask", "cloth2"), "cloth")
        mask_ = opening & bp.rows(10, 16)
        mask_ |= opening & bp.rows(9, 10) & ~bp.around(1.5)
        mt = np.where(bp.y < 11, 0.6, 0) + ak.cloth_folds(bp.H, bp.SW, 4, 3.0, 0.6, 0.3)
        bp.paint(mask_, mcol, mk, mt, edge=(1.0, 0.3, -0.8, -0.3), ao=1.0)
        if o.get("mask_trim"):
            band(w, bp, 10, 11, o["mask_trim"], where=opening)
    elif style == "reaper":
        void, vk = ("0b0910", "dark")
        bp.paint(opening, void, "dark", np.where(bp.rows(0, 7), -2.6, -2.0), edge=(0, 0, 0, 0), ao=0)
        gcol = w.pal.get("glow") or "ffffff"
        eyes = opening & (bp.y == 9) & (np.abs(np.abs(bp.ax) - 2.5) < 1.01)
        bp.paint(eyes, gcol, "glow", 1.8, edge=(0, 0, 0, 0), ao=0, glow=1.0)
        under = np.roll(eyes, 1, axis=0)
        bp.paint(under & opening, gcol, "glow", -1.0, edge=(0, 0, 0, 0), ao=0, glow=0.5)
    if o.get("circlet"):
        band(w, bp, 3, 5, o["circlet"], where=~opening, pattern="inlay")
        if w.has("gem"):
            gem(w, bp, 0, 2, w.gem_color(), 2)
    if o.get("trim"):
        band(w, bp, 14, 16, o["trim"], where=~bp.front)
    hood_back(w, bp, o, shell, col, kind)
    if o.get("stitch", True):
        st_col = w.pal.get("thread") or "d8c49a"
        path = (bp.around_back(1.5) & ~bp.around_back(0.5)) & bp.rows(1, 15)
        stitches(bp, path, st_col, "cloth", 3)


def hood_back(w, bp, o, shell, col, kind):
    """The back of a hood: the cloth hangs from the peak in folds that fan out and deepen towards the hem, a darker
    gather at the nape, and an embroidered mark when the design has one."""
    back = shell & ~bp.front & (np.abs(bp.bx) < 15)
    if not back.any():
        return
    ang = np.arctan2(bp.bx, bp.y + 7.0)
    ph = ang * o.get("back_folds", 9.0)
    deep = np.clip((bp.y - 2) / 13.0, 0, 1)
    t = (0.9 * np.sin(ph) + 0.3 * np.sin(2 * ph + 1.0)) * (0.35 + 0.65 * deep)
    # the folds' creases: a dark line with a lit ridge beside it, growing from below the crown towards the hem
    m2 = np.mod(ph, 2 * np.pi) - np.pi
    grown = bp.y >= 3 + 2.0 * (1.0 - np.cos(ph * 0.37) ** 2)
    t = t + np.where(grown & (np.abs(m2) < 0.32), -1.5 * (0.5 + 0.5 * deep), 0)
    t = t + np.where(grown & (m2 >= -1.0) & (m2 < -0.32), 0.7, 0)
    t = t + np.where(bp.rows(0, 3), 0.6, 0) - 1.0 * deep * deep
    # rounded: the middle of the back catches the light, the sides turn away
    t = t + 0.7 * np.cos(np.clip(bp.bx / 12.0, -1, 1) * np.pi / 2) - 0.35 + np.where(bp.bx < 0, 0.25, 0)
    bp.paint(back, col, kind, t + np.where(bp.around_back(0.99), -0.7, 0), edge=(0.6, 0.2, -0.9, -0.3), ao=0.9)
    if o.get("back_emblem"):
        ec, ek = w.c(o.get("back_emblem_key", "trim"))
        stamp(bp, o["back_emblem"], 0, o.get("back_emblem_y", 5), ec, ek, 0.4, o.get("back_emblem_glow", 0.0), 1, "back")
    if o.get("trim") is None:
        hem = shell & ~bp.front & bp.rows(14, 16)
        bp.shade(hem & (bp.y == 14), 0.6)
        bp.shade(hem & (bp.y == 15), -0.8)


def head_bone_mask(w, bp, o):
    """A hood (or helm) with a bone mask: skull (the whole face: hollow eyes, cheek ridges, teeth), jaw (only the lower
    face: a fanged jaw over the mouth, eyes free), visage (a smooth mask with narrow eyes). eyes=6 gives a spider's
    six glowing eyes."""
    under = o.get("under", "hood")
    if under == "helm":
        head_helm(w, bp, dict(o, style=o.get("helm_style", "cap"), face="open"))
    else:
        head_hood(w, bp, dict(o, style="hood"))
    bcol, bk = w.c(o.get("bone", "bone"), "bone")
    kind = o.get("mask", "skull")
    void = w.c("dark")[0] if w.has("dark") else "0b0910"
    if kind == "jaw":
        face = bp.front_poly([(-6, 10), (6, 10), (6, 12.5), (3.5, 15.5), (-3.5, 15.5), (-6, 12.5)])
        t = form(bp, face, "bone", amp=0.6, spec=0) + np.where(bp.y == 10, 0.8, 0)
        bp.paint(face, bcol, bk, t, edge=(1.2, 0.6, -1.3, -0.6), ao=1.4)
        fangs = bp.front_poly([(-4.5, 9), (-3.5, 9), (-4, 7.5)]) | bp.front_poly([(3.5, 9), (4.5, 9), (4, 7.5)])
        fangs |= (bp.front & (bp.y == 10) & (np.mod(bp.ax, 2.0) < 1.0) & bp.around(3.0))
        bp.paint(fangs, bcol, bk, 1.6, edge=(0.6, 0.3, -0.8, -0.3), ao=1.0)
        bp.shade(face & bp.rows(12, 13) & bp.around(4.0), -1.2)
        bp.shade(face & bp.rows(12, 13) & bp.around(4.0) & (np.mod(bp.ax, 2.0) < 1.0), 0.8)
    elif kind == "wail":
        # a gaunt grey face sunk in the hood, frozen in a wail: a heavy brow over deep sockets with a point of cold
        # light in each, hollow cheeks, the jaw hanging long and open, cracks down the cheeks
        face = bp.front_poly([(-5.5, 3.5), (5.5, 3.5), (5.5, 9.5), (4.0, 13), (2.5, 16), (-2.5, 16), (-4.0, 13), (-5.5, 9.5)])
        hollow = bp.front_poly([(-6, 16), (-6, 8), (-5, 5.5), (-3, 4.2), (3, 4.2), (5, 5.5), (6, 8), (6, 16)]) & ~face
        bp.paint(hollow, void, "dark", -2.2, edge=(0, 0, 0, 0), ao=0)
        t = form(bp, face, "bone", amp=0.6, spec=0) + np.where(bp.ax < 0, 0.3, -0.2)
        bp.paint(face, bcol, bk, t, edge=(1.2, 0.6, -1.3, -0.6), ao=1.4)
        bp.shade(face & bp.rows(4, 6), 0.7)
        bp.shade(face & bp.rows(10, 14) & (np.abs(bp.ax) > 2.5), -1.0)
        bp.shade(face & bp.rows(9, 10) & (np.abs(bp.ax) > 1.5), 0.5)
        eye = bp.front_poly([(-4.5, 6), (-1.0, 6.5), (-1.5, 9.5), (-4.0, 9.5)]) | bp.front_poly([(4.5, 6), (1.0, 6.5), (1.5, 9.5), (4.0, 9.5)])
        mouth = bp.front_poly([(-1.25, 11), (1.25, 11), (1.75, 13.5), (1.25, 16), (-1.25, 16), (-1.75, 13.5)])
        bp.paint(eye | mouth, void, "dark", -2.4, edge=(0, 0, 0, 0), ao=0)
        if w.pal.get("glow"):
            g = eye & bp.rows(7, 9) & (np.abs(np.abs(bp.ax) - 2.5) < 0.6)
            bp.paint(g, w.pal["glow"], "glow", 1.8, edge=(0, 0, 0, 0), ao=0, glow=1.0)
        crack = face & ~eye & ~mouth & (((np.abs(bp.ax + 3.0 + 0.3 * (bp.y - 10)) < 0.5) & bp.rows(10, 14)) |
                                        ((np.abs(bp.ax - 3.5 + 0.2 * (bp.y - 4)) < 0.5) & bp.rows(3, 6)))
        bp.shade(crack, -1.5)
    else:
        if kind == "visage":
            face = bp.front_poly([(-6, 4.5), (6, 4.5), (6, 12), (2.5, 15.5), (-2.5, 15.5), (-6, 12)])
        else:
            face = bp.front_poly([(-5.5, 5), (5.5, 5), (5.5, 11), (3.5, 14.5), (-3.5, 14.5), (-5.5, 11)])
        t = form(bp, face, "bone", amp=0.6, spec=0) + np.where(bp.ax < 0, 0.3, -0.2)
        bp.paint(face, bcol, bk, t, edge=(1.2, 0.6, -1.3, -0.6), ao=1.4)
        if kind == "visage":
            eye = bp.front_poly([(-5, 7.5), (-1.5, 8.5), (-1.5, 9.5), (-5, 9)]) | bp.front_poly([(5, 7.5), (1.5, 8.5), (1.5, 9.5), (5, 9)])
        else:
            eye = bp.front_poly([(-4.5, 7), (-1.5, 7.5), (-1.5, 9.5), (-4, 9.5)]) | bp.front_poly([(4.5, 7), (1.5, 7.5), (1.5, 9.5), (4, 9.5)])
        if o.get("eyes") == 6:
            eye = bp.S()
            for ex_, ey in ((-3.5, 7), (3.5, 7), (-1.5, 9), (1.5, 9), (-4.5, 10), (4.5, 10)):
                eye |= (np.floor(bp.ax) == np.floor(ex_)) & bp.rows(ey, ey + 2) | (np.floor(bp.ax) == np.floor(ex_ + 1)) & bp.rows(ey, ey + 2)
            eye &= face
        bp.paint(eye, void, "dark", -2.4, edge=(0, 0, 0, 0), ao=0)
        if w.pal.get("glow"):
            if o.get("eyes") == 6:
                g = eye & np.roll(eye, -1, axis=0)
            else:
                g = eye & (bp.y == 8) & (np.abs(np.abs(bp.ax) - 2.5) < 0.6)
            bp.paint(g, w.pal["glow"], "glow", 1.8, edge=(0, 0, 0, 0), ao=0, glow=1.0)
            if o.get("tears"):
                tear = face & bp.rows(10, 14) & (np.abs(np.abs(bp.ax) - 2.5 - 0.25 * (bp.y - 10)) < 0.6)
                bp.paint(tear, w.pal["glow"], "glow", 1.0 - 0.2 * (bp.y - 10), edge=(0, 0, 0, 0), ao=0, glow=0.8)
        if kind == "skull":
            teeth = bp.front_poly([(-3, 12), (3, 12), (3, 13.5), (-3, 13.5)])
            bp.shade(teeth & (np.mod(bp.ax, 2.0) < 1.0), -1.6)
            bp.shade(face & bp.around(0.99) & bp.rows(9, 11), -1.4)
        else:
            bp.shade(face & bp.around(0.99) & bp.rows(5, 12), 0.7)
            stripe = face & bp.rows(12, 15) & (np.abs(np.abs(bp.ax) - 2.5) < 0.6)
            if w.has("cloth2"):
                c2, k2 = w.c("cloth2", "cloth")
                bp.paint(stripe, c2, k2, 0.4, edge=(0, 0, 0, 0), ao=0.4)
    if o.get("crown"):
        tips = bp.rows(0, 4) & (np.abs(np.mod(bp.ax + 2.0, 4.0) - 2.0) < (2.0 - (4 - bp.y) * 0.0)) & bp.rows(0, 4)
        band(w, bp, 3, 5, o.get("bone", "bone"))


def head_bare(w, bp, o):
    """No helmet over the face: only what sits on the head (a hat's crown, a circlet, a headband), the face and hair
    show."""
    key = o.get("cloth", "cloth")
    col, kind = w.c(key)
    rows = o.get("rows", 4)
    m = bp.rows(0, rows)
    if kind in METALS:
        plate(w, bp, m, key)
    else:
        cloth(w, bp, m, key, seed=5, period=4.0, strength=0.7)
    bp.paint(None, col, kind, top=bp.T(True), top_tone=top_form(bp, kind, cy=0.75, amp=0.7))
    if o.get("band"):
        band(w, bp, rows - 2, rows, o["band"], pattern=o.get("band_pattern"))
    if o.get("gem"):
        gem(w, bp, 0, rows - 2, w.gem_color(), 2, glow=o.get("gem_glow", 0.6))


HEADS = {"helm": head_helm, "hood": head_hood, "bone_mask": head_bone_mask, "bare": head_bare}


# hat layer (half a pixel out from the helmet): raised trims
def hat_crown(w, bp, key="trim", points=5, glow=0.0):
    """A crown ring round the top of the head with points standing up."""
    col, kind = w.c(key)
    m = bp.rows(3, 6)
    pts = bp.rows(0, 3) & ((np.abs(((bp.sx + 2) % 8) - 3.5) < 1.6 - bp.y * 0.45))
    t = np.where(bp.y < 3, 1.0, np.where(bp.y == 5, -0.8, 0.3))
    bp.paint(m | pts, col, kind, t, edge=(1.4, 0.6, -1.4, -0.7), ao=1.0)
    if w.has("gem"):
        for cx in (0, -16, 16, 32):
            gem(w, bp, cx, 3, w.gem_color(), 2, glow=glow)


def hat_brim(w, bp, key="metal", y=10):
    col, kind = w.c(key)
    m = bp.rows(y, y + 2)
    bp.paint(m, col, kind, np.where(bp.y == y, 1.2, -0.6), edge=(1.3, 0.5, -1.4, -0.6))


HAT = {"crown": hat_crown, "brim": hat_brim}


# ------------------------------------------------------------------------------------------------- chest: body

def under_layer(w, bp, kind, key=None, rows=None):
    """The layer under the armor that shows between plates: mail, quilted padding, cloth or leather."""
    m = bp.S(True) if rows is None else bp.rows(*rows)
    if kind == "mail":
        mail(w, bp, m, key or "mail")
    elif kind == "gambeson":
        quilt(w, bp, m, key or "cloth2")
    elif kind == "leather":
        leather(w, bp, m, key or "leather", seed=21)
    elif kind == "scale":
        scales(w, bp, m, key or "scale")
    elif kind == "fur":
        fur(w, bp, m, key or "fur")
    else:
        cloth(w, bp, m, key or "cloth", seed=17)
    return m


def body_top(w, bp, key, kind_tone=0.6):
    col, kind = w.c(key)
    bp.paint(None, col, kind, top=bp.T(True), top_tone=dome(bp, 6, 4, 0.2, kind_tone))


def body_plate(w, bp, o):
    """Breastplate and backplate over an under layer, with gorget, belt and faulds or a skirt."""
    under_layer(w, bp, o.get("under", "mail"), o.get("under_key"))
    key = o.get("metal", "metal")
    trim = o.get("trim", "trim")
    shape = o.get("shape", "cuirass")
    low = o.get("plate_bottom", 15)
    wrap = o.get("wrap", 12.5)
    if shape == "pointed":
        bp_front = bp.front_poly([(-wrap, 1), (wrap, 1), (wrap, low - 3), (8, low - 2), (0, low + 1.5), (-8, low - 2), (-wrap, low - 3)])
    elif shape == "round":
        bp_front = bp.front_poly([(-wrap, 1), (wrap, 1), (wrap, low - 3), (8, low - 2), (5, low), (-5, low), (-8, low - 2), (-wrap, low - 3)])
    else:
        bp_front = bp.front_poly([(-wrap, 1), (wrap, 1), (wrap, low), (-wrap, low)])
    bwrap = 24 - wrap
    bp_back = bp.back_poly([(-bwrap, 1), (bwrap, 1), (bwrap, low), (-bwrap, low)])
    plate(w, bp, bp_front, key, ridge=o.get("ridge", True))
    plate(w, bp, bp_back, key, ridge=True)
    body_top(w, bp, key)
    if shape == "plackart":
        lower = bp.front_poly([(-8, 9), (8, 9), (8, low), (-8, low)]) & bp_front
        plate(w, bp, lower & bp.front_poly([(-8, 8), (0, 6), (8, 8), (8, low + 1), (-8, low + 1)]), key, ridge=True)
    # gorget: two lames round the neck
    if o.get("gorget", True):
        g = bp.rows(0, 3)
        t = np.where(bp.y == 0, 1.4, np.where(bp.y == 1, 0.3, -1.0))
        col, kind = w.c(o.get("gorget_key", key))
        bp.paint(g, col, kind, t, edge=EDGE.get(kind))
    if o.get("trim_edge", True):
        # a rolled trim along the breastplate's neckline
        edge_ = bp_front & bp.rows(1, 3) | bp_back & bp.rows(1, 3)
        col, kind = w.c(trim)
        bp.paint(edge_, col, kind, np.where(bp.y == 1, 1.2, -0.5), edge=(1.2, 0.5, -1.2, -0.6))
    # side straps holding the plates
    seam = bp.sides & (np.abs(np.abs(bp.ax) - wrap) < 0.5) & bp.rows(1, low)
    bp.shade(seam, -1.6)
    for yy in (4, 9):
        st = bp.sides & bp.rows(yy, yy + 2) & (np.abs(np.abs(bp.ax) - wrap) < 2.6)
        leather(w, bp, st, o.get("strap_key", "leather"), edge=(0.8, 0.4, -1.2, -0.6))
        buckle(w, bp, wrap, yy, 2, trim)
        buckle(w, bp, -wrap, yy, 2, trim)
    # belt
    by = o.get("belt_y", low)
    if o.get("belt", True):
        band(w, bp, by, by + 3, o.get("belt_key", "leather"), pattern=o.get("belt_pattern"))
        buckle(w, bp, 0, by, 3, trim)
    # below the belt
    skirt = o.get("skirt", "lames")
    below = bp.rows(by + 3, 24)
    if skirt == "lames":
        col, kind = w.c(key)
        bp.paint(below, col, kind, lames(bp, below, 3) + convex(bp, below, False, 0.5), edge=EDGE.get(kind))
    elif skirt == "mail":
        mail(w, bp, below, "mail")
    elif skirt == "scale":
        scales(w, bp, below, "scale" if w.has("scale") else key)
    elif skirt == "cloth":
        cloth(w, bp, below, o.get("skirt_key", "cloth"), seed=8, period=4.0)
    if o.get("tabard"):
        tk = o.get("tabard_key", "cloth")
        tab = bp.front_poly([(-4.5, by + 2.5), (4.5, by + 2.5), (4.5, 24), (-4.5, 24)])
        if o["tabard"] == "long":
            tab = bp.front_poly([(-4.5, 3), (4.5, 3), (4.5, 24), (-4.5, 24)]) & ~bp.rows(by, by + 3)
            tab |= bp.back_poly([(-4.5, 3), (4.5, 3), (4.5, 24), (-4.5, 24)]) & ~bp.rows(by, by + 3)
        if o["tabard"] == "full":
            tab = bp.front_poly([(-5, 0), (-2, 3), (2, 3), (5, 0), (5, 24), (-5, 24)]) & ~bp.rows(by, by + 3)
            tab |= bp.back_poly([(-5, 0), (5, 0), (5, 24), (-5, 24)]) & ~bp.rows(by, by + 3)
        cloth(w, bp, tab, tk, seed=31, period=4.0, strength=0.7, edge=(0.9, 0.4, -1.1, -0.4), ao=1.2)
        if o.get("tabard_trim"):
            edge_ = tab & ~ak.shrink(tab, 1) & ~bp.rows(0, 1)
            col, kind = w.c(o["tabard_trim"])
            bp.paint(edge_ & ~(bp.y == bp.y[tab].min()), col, kind, 0.6, edge=(0.6, 0.3, -0.6, -0.3), ao=0.4)
    if o.get("baldric"):
        bal = bp.S()
        # from the right shoulder (front) down to the left hip, and up the back
        for k in range(24):
            bal |= (np.abs(bp.ax - (-9 + k * 0.75)) < 1.6) & (bp.y == k) & ~bp.back
            bal |= (np.abs(bp.bx - (9 - k * 0.75)) < 1.6) & (bp.y == k) & bp.back
        leather(w, bp, bal & bp.rows(0, by), o.get("baldric_key", "leather"), edge=(0.9, 0.5, -1.2, -0.6))
        stitches(bp, bal & bp.rows(0, by) & ~ak.shrink(bal, 1), w.pal.get("thread") or "d8c49a", "cloth", 2)
    em = o.get("emblem")
    if em:
        ey = o.get("emblem_y", 5)
        emblem(w, bp, em, ey, o.get("emblem_key", trim), glow=o.get("emblem_glow", 0.0))
    if o.get("gem"):
        gem(w, bp, 0, o.get("gem_y", 4), w.gem_color(), 2)
    if o.get("runes"):
        rr = bp.S()
        for k in range(o.get("runes", 3)):
            rr |= (np.abs(bp.ax - (-5 + k * 5)) < 0.5) & bp.rows(6, 11)
            rr |= (np.abs(bp.ax - (-5 + k * 5) - 0.5 * ((bp.y.astype(int) % 2) * 2 - 1)) < 0.5) & bp.rows(8, 9)
        glow_line(w, bp, rr & bp_front, "glow")
    plate_finish(w, bp, o, bp_front | bp_back, 5)


def body_robe(w, bp, o):
    """A long robe: open front with trims, a high collar, a mantle over the shoulders, a sash."""
    key = o.get("cloth", "cloth")
    cloth(w, bp, bp.S(True), key, seed=13, period=5.0, strength=0.9)
    body_top(w, bp, o.get("mantle_key", key))
    trim = o.get("trim", "trim")
    # front opening with trim bands
    opening = bp.around(0.99) & bp.rows(4, 24)
    col, kind = w.c(o.get("inner", "cloth2" if w.has("cloth2") else key), "cloth")
    bp.paint(opening, col, kind, -1.4, edge=(0, 0, 0, 0), ao=0)
    edges = (bp.around(3.01) & ~bp.around(0.99)) & bp.rows(3, 24)
    tc, tk = w.c(trim)
    tt = np.where(np.abs(bp.ax) < 2, 0.8, -0.4) + np.where((bp.y.astype(int) % 4) == 0, 1.0, 0)
    bp.paint(edges, tc, tk, tt, edge=(1.0, 0.5, -1.0, -0.5), ao=1.2)
    # mantle / capelet
    mk = o.get("mantle_key", "cloth2" if w.has("cloth2") else key)
    mrow = o.get("mantle_rows", 8)
    mant = bp.rows(0, mrow) | (bp.rows(mrow, mrow + 2) & ((np.abs(bp.ax) % 4) < 2))
    mc, mkk = w.c(mk, "cloth")
    bp.paint(mant, mc, mkk, ak.cloth_folds(bp.H, bp.SW, 41, 3.0, 0.6) + vband(bp, mant, "cloth") * 0.8,
             edge=(0.8, 0.4, -1.2, -0.5), ao=1.3)
    hem = mant & ~ak.shrink(mant, 1) & (bp.y >= 4)
    bp.paint(hem & (bp.y >= mrow - 1), tc, tk, 0.6, edge=(0.6, 0.3, -0.8, -0.3), ao=0.6)
    # high collar
    if o.get("collar", True):
        coll = bp.rows(0, 3) & ~bp.around(2.0)
        bp.paint(coll, tc, tk, np.where(bp.y == 0, 1.3, -0.3), edge=(1.2, 0.5, -1.2, -0.6))
    # sash
    sy = o.get("sash_y", 14)
    sk = o.get("sash_key", "cloth2" if w.has("cloth2") else trim)
    sc, skk = w.c(sk, "cloth")
    sash = bp.rows(sy, sy + 3)
    bp.paint(sash, sc, skk, np.where(bp.y == sy, 0.8, np.where(bp.y == sy + 2, -0.8, 0)) + ak.cloth_folds(bp.H, bp.SW, 3, 3, 0.4, 0.6),
             edge=(0.9, 0.4, -1.1, -0.5), ao=1.2)
    knot = bp.front_poly([(-6, sy - 0.5), (-3, sy - 0.5), (-3.5, sy + 8), (-4.5, sy + 9), (-6, sy + 8)])
    bp.paint(knot, sc, skk, np.where(bp.y > sy + 3, -0.4, 0.6) + np.where(bp.ax < -4.5, 0.5, -0.2), edge=(0.9, 0.5, -1.1, -0.6), ao=1.3)
    if o.get("gem"):
        gem(w, bp, 0, sy, w.gem_color(), 3)
    em = o.get("emblem")
    if em:
        emblem(w, bp, em, o.get("emblem_y", 9), trim, cx=o.get("emblem_x", 5.0), glow=o.get("emblem_glow", 0.0))
        emblem(w, bp, em, o.get("emblem_y", 9) + 1, trim, cx=0.0, face="back", glow=o.get("emblem_glow", 0.0))
    if o.get("runes"):
        rr = bp.S()
        for k in range(6):
            rr |= (np.abs(bp.ax - (-6.5 + k * 2.6)) < 0.5) & (bp.y == 21 + (k % 2))
        glow_line(w, bp, rr, "glow")
    if o.get("hem", True):
        band(w, bp, 22, 24, trim, pattern="zig" if o.get("ornate") else None)
    if o.get("cracks"):
        plate_finish(w, bp, o, bp.S(True) & ~opening & ~mant, seed=13)


def body_leather(w, bp, o):
    """A leather jerkin: wrap-over front, stitched edges, straps and buckles, a scarf or collar, a belt."""
    under_layer(w, bp, o.get("under", "cloth"), o.get("under_key"))
    key = o.get("leather", "leather")
    vest = bp.S(True) & ~(bp.sides & bp.rows(0, 6) & (np.abs(np.abs(bp.ax) - 12) < 2.5))
    leather(w, bp, vest, key, seed=29)
    body_top(w, bp, key, 0.4)
    # the front flap: diagonal overlap from the right shoulder to the left side
    flap = bp.front_poly([(-8, 0), (-3, 0), (6, 13), (8, 13), (8, 24), (-8, 24)])
    lc, lk = w.c(o.get("flap_key", key), "leather")
    bp.paint(flap & bp.front, lc, lk, ak.leather_tone(bp.H, bp.SW, 4) + 0.3 + convex(bp, flap, False, 0.6), edge=(0.9, 0.5, -1.2, -0.6), ao=1.4)
    edge_ = flap & ~ak.shrink(flap, 1) & bp.front & ~bp.rows(23, 24)
    stitches(bp, ak.shrink(flap, 1) & ~ak.shrink(flap, 2) & bp.front, w.pal.get("thread") or "d8c49a", "cloth", 2)
    # straps across
    for (x0, y0, x1, y1) in o.get("straps", [(-8, 4, 8, 9)]):
        st = bp.S()
        n = 24
        for k in range(n + 1):
            xx = x0 + (x1 - x0) * k / n
            yy = y0 + (y1 - y0) * k / n
            st |= (np.abs(bp.ax - xx) < 0.6) & (np.abs(bp.y + 0.5 - yy) < 1.1) & bp.front
        sc, sk = w.c(o.get("strap_key", "leather2" if w.has("leather2") else key), "leather")
        bp.paint(st, sc, sk, 0.0, edge=(0.9, 0.4, -1.2, -0.5), ao=1.4)
    # belt and buckle, pouches
    by = o.get("belt_y", 15)
    band(w, bp, by, by + 3, o.get("belt_key", "leather2" if w.has("leather2") else key), pattern="studs" if o.get("studs") else None)
    buckle(w, bp, 0, by, 3, o.get("trim", "trim"))
    for cx in (-11.5, 13.0):
        pouch = (np.abs(bp.ax - cx) < 2.2) & bp.rows(by + 1, by + 6) & bp.sides
        leather(w, bp, pouch, o.get("pouch_key", key), seed=7, edge=(1.0, 0.5, -1.2, -0.6))
        bp.shade(pouch & (bp.y == by + 2), -1.0)
    # collar or scarf
    if o.get("scarf"):
        sc, sk = w.c(o["scarf"], "cloth")
        scarf = bp.rows(0, 4) | bp.front_poly([(1, 3), (4, 3), (3.5, 10), (2, 11), (1.5, 9)])
        bp.paint(scarf, sc, sk, ak.cloth_folds(bp.H, bp.SW, 9, 3, 0.7, 0.5) + np.where(bp.y == 0, 0.8, 0), edge=(0.9, 0.4, -1.2, -0.5), ao=1.4)
    # sheath on the chest strap
    if o.get("knife"):
        kn = bp.front_poly([(-6.5, 3), (-4.5, 3), (-4, 10), (-5.5, 11), (-7, 10)])
        dc, dk = w.c("dark") if w.has("dark") else ("1c1820", "dark")
        bp.paint(kn, dc, dk, np.where(bp.ax < -5.5, 0.6, -0.4), edge=(1.0, 0.5, -1.0, -0.5), ao=1.4)
        pom = bp.front_poly([(-6.3, 1), (-4.7, 1), (-4.7, 3), (-6.3, 3)])
        tc, tk = w.c(o.get("trim", "trim"))
        bp.paint(pom, tc, tk, 1.0, edge=(1.0, 0.5, -1.0, -0.5), ao=1.0)
    # lacing on the sides
    lace = bp.sides & (np.abs(np.abs(bp.ax) - 12) < 0.6) & bp.rows(1, 14) & ((bp.y.astype(int) % 3) != 2)
    bp.paint(lace, w.pal.get("thread") or "d8c49a", "cloth", 0.8, edge=(0, 0, 0, 0), ao=0.6)
    em = o.get("emblem")
    if em:
        emblem(w, bp, em, o.get("emblem_y", 2), o.get("emblem_key", "trim"), cx=0.0, face="back", glow=o.get("emblem_glow", 0.0))
    if o.get("glow_seams"):
        gs = edge_ & bp.rows(2, 13)
        glow_line(w, bp, gs, "glow", 0.9)


def body_vestment(w, bp, o):
    """A healer's vestment: layered robe, a stole down both sides of the front, a rope belt, gold trims."""
    key = o.get("cloth", "cloth")
    cloth(w, bp, bp.S(True), key, seed=19, period=6.0, strength=0.7)
    body_top(w, bp, key, 0.7)
    trim = o.get("trim", "trim")
    tc, tk = w.c(trim)
    # tabard panel front and back
    pk = o.get("panel_key", "cloth2" if w.has("cloth2") else key)
    pc, pkk = w.c(pk, "cloth")
    panel = bp.front_poly([(-4.5, 3), (4.5, 3), (4.5, 24), (-4.5, 24)]) | bp.back_poly([(-4.5, 1), (4.5, 1), (4.5, 24), (-4.5, 24)])
    bp.paint(panel, pc, pkk, ak.cloth_folds(bp.H, bp.SW, 23, 4, 0.5) + convex(bp, panel, False, 0.5), edge=(0.9, 0.4, -1.1, -0.5), ao=1.3)
    pe = panel & ~ak.shrink(panel, 1) & ~bp.rows(0, 4)
    bp.paint(pe, tc, tk, 0.5, edge=(0.6, 0.3, -0.6, -0.3), ao=0.5)
    # stole: two bands from the shoulders down the front
    sk = o.get("stole_key", "cloth2" if w.has("cloth2") else trim)
    sc, skk = w.c(sk, "cloth")
    stole = (np.abs(np.abs(bp.ax) - 6.5) < 1.6) & bp.rows(0, 24) & bp.front
    stole |= (np.abs(np.abs(bp.bx) - 6.5) < 1.6) & bp.rows(0, 8) & bp.back
    bp.paint(stole, sc, skk, np.where(np.abs(bp.ax) < 6.5, 0.5, -0.3) + np.where(bp.y > 21, -0.6, 0), edge=(0.9, 0.5, -1.1, -0.6), ao=1.3)
    marks = stole & bp.front & (bp.y.astype(int) % 6 == 3) & (np.abs(np.abs(bp.ax) - 6.5) < 0.6)
    bp.paint(marks, tc, tk, 1.2, edge=(0, 0, 0, 0), ao=0.5)
    # neckline and rope belt
    neck = bp.rows(0, 2)
    bp.paint(neck, tc, tk, np.where(bp.y == 0, 1.3, -0.4), edge=(1.2, 0.5, -1.2, -0.6))
    by = o.get("belt_y", 14)
    rope = bp.rows(by, by + 2)
    bp.paint(rope, tc, tk, np.where(((bp.sx + bp.y.astype(int)) % 3) == 0, 1.2, np.where(((bp.sx + bp.y.astype(int)) % 3) == 2, -0.8, 0.2)),
             edge=(0.9, 0.4, -1.1, -0.5), ao=1.2)
    tassel = bp.front_poly([(-7.5, by + 1), (-6, by + 1), (-6, by + 6), (-7.5, by + 6)]) | bp.front_poly([(6, by + 1), (7.5, by + 1), (7.5, by + 5), (6, by + 5)])
    bp.paint(tassel, tc, tk, np.where(bp.y > by + 3, -0.6, 0.6), edge=(0.8, 0.4, -1.0, -0.5), ao=1.0)
    em = o.get("emblem", "sun")
    if em:
        emblem(w, bp, em, o.get("emblem_y", 5), trim, glow=o.get("emblem_glow", 0.0))
    if o.get("gem"):
        gem(w, bp, 0, o.get("gem_y", 8), w.gem_color(), 2)
    band(w, bp, 22, 24, trim, pattern="inlay" if o.get("ornate") else None)


BODIES = {"plate": body_plate, "robe": body_robe, "leather": body_leather, "vestment": body_vestment}


# ------------------------------------------------------------------------------------------------- chest: arms

def arm_top(w, bp, key, base=0.8):
    col, kind = w.c(key)
    bp.paint(None, col, kind, top=bp.T(True), top_tone=dome(bp, 4.5, 3.0, 0.25, base))


def arm_plate(w, bp, o):
    """Plate arm: a pauldron of lames on the box itself (pauldron_rows; 0 when an extra pauldron sits on top, then a
    rerebrace covers the upper arm), a couter at the elbow, a vambrace and a cuff. The under layer shows on the inner
    side and between the plates."""
    under_layer(w, bp, o.get("sleeve", o.get("under", "mail")), o.get("sleeve_key", o.get("under_key")))
    key = o.get("metal", "metal")
    trim = o.get("trim", "trim")
    col, kind = w.c(key)
    tc, tk = w.c(trim)
    pr = o.get("pauldron_rows", 9) or 0
    if pr:
        pa = bp.rows(0, pr) & ~(bp.inner & bp.rows(4, 24))
        pa &= ~(bp.outer & (bp.y >= pr - 1) & (np.abs(bp.ax + 8) > 2.5))
        bp.paint(pa, col, kind, lames(bp, pa, 3, curve=-1.0) * 0.9 + form(bp, pa, kind, amp=0.7, vert=0.3), edge=EDGE.get(kind))
        rim = pa & ~ak.shrink(pa, 1) & (bp.y >= 2) & ~bp.inner
        bp.paint(rim & (bp.y >= pr - 2), tc, tk, 0.4, edge=(0.6, 0.3, -1.0, -0.4), ao=0.8)
    else:
        pa = bp.rows(1, 11) & ~(bp.inner & bp.rows(3, 24))
        plate(w, bp, pa, key, edge=EDGE.get(kind))
        bp.shade(pa & (bp.y == 6), -1.4)
        bp.shade(pa & (bp.y == 7), 0.8)
    arm_top(w, bp, key)
    # couter: a rounded elbow plate with a fan on the outside
    el = (bp.around_back(5.0) | (bp.outer & (np.abs(bp.bx) < 9.5))) & bp.rows(11, 15)
    el |= bp.outer & bp.rows(10, 16) & (np.abs(bp.ax + 8) < 2.6)
    plate(w, bp, el, key, extra=np.where(bp.y == 11, 0.5, 0), edge=EDGE.get(kind), ao=1.4)
    rivets(w, bp, [(-8.0, 13)], tc, tk)
    # vambrace
    vb = bp.rows(15, 22) & ~bp.inner
    plate(w, bp, vb, key, edge=EDGE.get(kind), ao=1.4)
    straps = bp.inner & (bp.rows(16, 17) | bp.rows(19, 20))
    leather(w, bp, straps, o.get("strap_key", "leather"), edge=(0.6, 0.3, -1.0, -0.4))
    band(w, bp, 21, 24, o.get("cuff_key", trim), where=bp.S(True))
    if o.get("arm_glow"):
        gl = bp.front & (np.abs(bp.ax) < 0.6) & bp.rows(16, 20)
        glow_line(w, bp, gl, "glow")
    plate_finish(w, bp, dict(o, etch=False), vb | pa | el, 9)


def arm_robe(w, bp, o):
    key = o.get("cloth", "cloth")
    cloth(w, bp, bp.S(True), key, seed=37, period=4.0, strength=0.8)
    trim = o.get("trim", "trim")
    tc, tk = w.c(trim)
    mk = o.get("mantle_key", "cloth2" if w.has("cloth2") else key)
    mc, mkk = w.c(mk, "cloth")
    mrow = o.get("mantle_rows", 8) - 1
    mant = bp.rows(0, mrow) & ~(bp.inner & bp.rows(3, 24))
    mant |= bp.rows(mrow, mrow + 2) & ((np.abs(bp.ax) % 4) < 2) & ~bp.inner
    bp.paint(mant, mc, mkk, ak.cloth_folds(bp.H, bp.SW, 43, 3.0, 0.6) + vband(bp, mant, "cloth") * 0.8, edge=(0.8, 0.4, -1.2, -0.5), ao=1.3)
    arm_top(w, bp, mk, 0.5)
    hem = mant & ~ak.shrink(mant, 1) & (bp.y >= mrow - 1)
    bp.paint(hem, tc, tk, 0.6, edge=(0.6, 0.3, -0.8, -0.3), ao=0.6)
    # wide cuff
    ck = o.get("cuff_key", "cloth2" if w.has("cloth2") else key)
    cc, ckk = w.c(ck, "cloth")
    cuff = bp.rows(17, 24)
    bp.paint(cuff, cc, ckk, ak.cloth_folds(bp.H, bp.SW, 47, 3.0, 0.5) + np.where(bp.y == 17, 0.8, 0), edge=(1.0, 0.4, -1.1, -0.5), ao=1.4)
    band(w, bp, 17, 18, trim)
    band(w, bp, 22, 24, trim, pattern="zig" if o.get("ornate") else None)
    if o.get("runes"):
        rr = bp.front & (bp.y == 20) & ((bp.sx % 3) == 0)
        glow_line(w, bp, rr, "glow")


def arm_leather(w, bp, o):
    sl = o.get("sleeve", "cloth")
    under_layer(w, bp, sl, o.get("sleeve_key"))
    key = o.get("leather", "leather")
    guard = bp.rows(0, 7) & ~(bp.inner & bp.rows(2, 24))
    guard &= ~(bp.outer & (bp.y == 6) & (np.abs(bp.ax + 8) > 2))
    leather(w, bp, guard, key, seed=51, extra=lames(bp, guard, 4) * 0.5)
    arm_top(w, bp, key, 0.5)
    st = guard & ~ak.shrink(guard, 1) & (bp.y >= 1)
    stitches(bp, ak.shrink(guard, 1) & ~ak.shrink(guard, 2), w.pal.get("thread") or "d8c49a", "cloth", 2)
    if o.get("wraps"):
        wc, wk = w.c(o["wraps"], "cloth")
        wr = bp.rows(9, 14) & (((bp.sx + bp.y.astype(int)) % 4) < 3)
        bp.paint(wr, wc, wk, np.where(((bp.sx + bp.y.astype(int)) % 4) == 0, 0.8, 0), edge=(0.6, 0.3, -1.0, -0.4), ao=1.0)
    br = bp.rows(14, 22)
    bk = o.get("bracer_key", "leather2" if w.has("leather2") else key)
    leather(w, bp, br, bk, seed=53, extra=np.where(bp.y == 14, 0.6, 0))
    for yy in (16, 19):
        s = bp.rows(yy, yy + 1)
        bc, bkk = w.c(o.get("strap_key", "leather"), "leather")
        bp.paint(s, bc, bkk, -0.4, edge=(0.4, 0.2, -1.0, -0.4), ao=1.2)
        buckle(w, bp, -8.0, yy - 1, 3, o.get("trim", "trim"))
    if o.get("studs"):
        rivets(w, bp, [(x, 21) for x in (-10, -6, -2, 2, 14)], w.c(o.get("trim", "trim"))[0], w.c(o.get("trim", "trim"))[1])
    band(w, bp, 22, 24, o.get("cuff_key", key))
    if o.get("arm_glow"):
        gl = bp.outer & (np.abs(bp.ax + 8) < 0.6) & bp.rows(15, 21)
        glow_line(w, bp, gl, "glow")


def arm_vestment(w, bp, o):
    key = o.get("cloth", "cloth")
    cloth(w, bp, bp.S(True), key, seed=59, period=4.0, strength=0.7)
    arm_top(w, bp, key, 0.6)
    trim = o.get("trim", "trim")
    band(w, bp, 0, 2, trim)
    ck = o.get("cuff_key", "cloth2" if w.has("cloth2") else key)
    cc, ckk = w.c(ck, "cloth")
    cuff = bp.rows(16, 24)
    bp.paint(cuff, cc, ckk, ak.cloth_folds(bp.H, bp.SW, 61, 3.0, 0.5), edge=(1.0, 0.4, -1.1, -0.5), ao=1.4)
    band(w, bp, 16, 17, trim)
    band(w, bp, 22, 24, trim, pattern="inlay" if o.get("ornate") else None)
    if o.get("bracer"):
        plate(w, bp, bp.rows(18, 22) & ~bp.inner, o["bracer"])


ARMS = {"plate": arm_plate, "robe": arm_robe, "leather": arm_leather, "vestment": arm_vestment}


# ------------------------------------------------------------------------------------------------- leggings

def waist_plate(w, bp, o):
    """The leggings' hips on the inner model's body box: a belt and hip plates (the chestplate covers the rest)."""
    key = o.get("metal", "metal")
    under_layer(w, bp, o.get("under", "mail"), o.get("under_key"), rows=(15, 24))
    band(w, bp, 15, 18, o.get("belt_key", "leather"))
    buckle(w, bp, 0, 15, 3, o.get("trim", "trim"))
    hip = bp.rows(18, 24) & ~bp.around(3.0)
    col, kind = w.c(key)
    bp.paint(hip, col, kind, lames(bp, hip, 3) + convex(bp, hip, False, 0.5), edge=EDGE.get(kind))
    bc, bk = w.c(o.get("under_key") or ("leather" if o.get("under") == "leather" else "mail"))
    bp.paint(None, bc, bk, bottom=bp.T(True), bottom_tone=-1.5, edge=(0, 0, 0, 0))


def waist_cloth(w, bp, o):
    key = o.get("cloth", "cloth")
    cloth(w, bp, bp.rows(15, 24), key, seed=71, period=4.0)
    band(w, bp, 15, 18, o.get("belt_key", "cloth2" if w.has("cloth2") else "leather"))
    if o.get("buckle", True):
        buckle(w, bp, 0, 15, 3, o.get("trim", "trim"))
    col, kind = w.c(key, "cloth")
    bp.paint(None, col, kind, bottom=bp.T(True), bottom_tone=-1.5, edge=(0, 0, 0, 0))


def waist_leather(w, bp, o):
    key = o.get("leather", "leather")
    leather(w, bp, bp.rows(15, 24), key, seed=73)
    band(w, bp, 15, 18, o.get("belt_key", "leather2" if w.has("leather2") else key), pattern="studs" if o.get("studs") else None)
    buckle(w, bp, 0, 15, 3, o.get("trim", "trim"))
    col, kind = w.c(key, "leather")
    bp.paint(None, col, kind, bottom=bp.T(True), bottom_tone=-1.5, edge=(0, 0, 0, 0))


WAISTS = {"plate": waist_plate, "cloth": waist_cloth, "leather": waist_leather, "robe": waist_cloth, "vestment": waist_cloth}


def leg_plate(w, bp, o):
    under_layer(w, bp, o.get("under", "mail"), o.get("under_key"))
    key = o.get("metal", "metal")
    col, kind = w.c(key)
    cuisse = bp.rows(0, 10) & (bp.around(9.0) | bp.outer)
    bp.paint(cuisse, col, kind, lames(bp, cuisse, 5) * 0.7 + convex(bp, cuisse, False, 0.7) + vband(bp, cuisse, kind) * 0.5,
             edge=EDGE.get(kind))
    knee = bp.rows(10, 14) & bp.around(5.5)
    plate(w, bp, knee, o.get("knee_key", key), extra=np.where(bp.y == 10, 0.6, 0), edge=EDGE.get(kind), ao=1.6)
    rivets(w, bp, [(0, 12)], w.c(o.get("trim", "trim"))[0], w.c(o.get("trim", "trim"))[1])
    greave = bp.rows(14, 24) & ~bp.inner
    plate(w, bp, greave, key, edge=EDGE.get(kind))
    st = (bp.back | bp.inner) & (bp.rows(3, 4) | bp.rows(7, 8))
    leather(w, bp, st, o.get("strap_key", "leather"), edge=(0.5, 0.2, -1.0, -0.4))
    plate_finish(w, bp, dict(o, etch=False), (cuisse | greave) & ~st, 11)


def leg_leather(w, bp, o):
    key = o.get("leather", "leather")
    leather(w, bp, bp.S(True), key, seed=81)
    k2 = o.get("pad_key", "leather2" if w.has("leather2") else key)
    pad = bp.rows(9, 15) & bp.around(4.5)
    leather(w, bp, pad, k2, seed=83, extra=np.where(bp.y == 9, 0.6, 0), edge=(1.0, 0.5, -1.3, -0.6))
    stitches(bp, pad & ~ak.shrink(pad, 1), w.pal.get("thread") or "d8c49a", "cloth", 2)
    seam = bp.outer & (np.abs(bp.ax + 8) < 0.6)
    bp.shade(seam, -1.0)
    lace = bp.outer & (np.abs(bp.ax + 8) < 1.6) & bp.rows(1, 9) & ((bp.y.astype(int) % 3) == 0)
    bp.paint(lace, w.pal.get("thread") or "d8c49a", "cloth", 0.6, edge=(0, 0, 0, 0), ao=0.6)
    for yy in o.get("straps_y", (3,)):
        s = bp.rows(yy, yy + 2) & ~bp.inner
        sc, sk = w.c(o.get("strap_key", "leather2" if w.has("leather2") else key), "leather")
        bp.paint(s, sc, sk, np.where(bp.y == yy, 0.4, -0.6), edge=(0.6, 0.3, -1.1, -0.5), ao=1.3)
    if o.get("wraps"):
        wc, wk = w.c(o["wraps"], "cloth")
        wr = bp.rows(15, 24) & (((bp.sx + bp.y.astype(int)) % 4) < 3)
        bp.paint(wr, wc, wk, np.where(((bp.sx + bp.y.astype(int)) % 4) == 0, 0.8, 0), edge=(0.6, 0.3, -1.0, -0.4), ao=1.0)


def leg_cloth(w, bp, o):
    key = o.get("cloth", "cloth")
    cloth(w, bp, bp.S(True), key, seed=89, period=3.5, strength=0.8)
    if o.get("panel"):
        pc, pk = w.c(o["panel"], "cloth")
        pnl = bp.around(3.5) & bp.rows(0, 24)
        bp.paint(pnl, pc, pk, ak.cloth_folds(bp.H, bp.SW, 91, 3, 0.4), edge=(0.8, 0.4, -1.0, -0.5), ao=1.2)
        tc, tk = w.c(o.get("trim", "trim"))
        bp.paint(pnl & ~ak.shrink(pnl, 1) & (bp.y > 0), tc, tk, 0.5, edge=(0.5, 0.2, -0.5, -0.2), ao=0.5)
    if o.get("knee_key"):
        plate(w, bp, bp.rows(10, 14) & bp.around(3.5), o["knee_key"])


LEGS = {"plate": leg_plate, "leather": leg_leather, "cloth": leg_cloth}


# ------------------------------------------------------------------------------------------------- boots

def boot_sole(w, bp, key="leather", top=12):
    col, kind = w.c(key, "leather")
    sole = bp.rows(22, 24)
    bp.paint(sole, col, kind, np.where(bp.y == 22, 0.3, -1.6), edge=(0.5, 0.2, -1.0, -0.3), ao=1.4)
    bp.paint(None, col, kind, bottom=bp.T(True), bottom_tone=-1.4 + np.where(bp.ty < 3, -0.6, 0), edge=(0, 0, 0, 0))


def boot_plate(w, bp, o):
    top = o.get("top", 11)
    key = o.get("metal", "metal")
    col, kind = w.c(key)
    under_layer(w, bp, o.get("under", "leather"), o.get("under_key", "leather"), rows=(top, 24))
    greave = bp.rows(top, 20) & ~bp.inner
    plate(w, bp, greave, key, ridge=True)
    foot = bp.rows(19, 22) & (bp.front | bp.sides)
    bp.paint(foot, col, kind, lames(bp, foot, 1.5 if False else 2) * 0.8 + 0.3, edge=EDGE.get(kind))
    band(w, bp, top, top + 2, o.get("cuff_key", o.get("trim", "trim")))
    st = bp.inner & (bp.rows(14, 15) | bp.rows(17, 18))
    leather(w, bp, st, "leather", edge=(0.5, 0.2, -1.0, -0.4))
    boot_sole(w, bp, o.get("sole", "leather"))
    plate_finish(w, bp, dict(o, etch=False), greave, 13)
    if o.get("glow_line"):
        glow_line(w, bp, bp.front & (np.abs(bp.ax) < 0.6) & bp.rows(top + 3, 19), "glow")


def boot_leather(w, bp, o):
    top = o.get("top", 12)
    key = o.get("leather", "leather")
    leather(w, bp, bp.rows(top, 24), key, seed=97, extra=np.where(bp.rows(20, 22), 0.4, 0))
    ck = o.get("cuff_key", "leather2" if w.has("leather2") else key)
    if o.get("fold", True):
        fold = bp.rows(top, top + 3) | (bp.rows(top + 3, top + 4) & ((bp.sx % 4) < 2))
        cc, cki = w.c(ck, "fur" if ck == "fur" else "leather")
        if ck == "fur":
            fur(w, bp, fold, ck)
        else:
            bp.paint(fold, cc, cki, np.where(bp.y == top, 1.0, 0.0) + ak.leather_tone(bp.H, bp.SW, 5), edge=(0.9, 0.4, -1.2, -0.5), ao=1.4)
    if o.get("laces", True):
        lc = w.pal.get("thread") or "d8c49a"
        lm = bp.front & bp.rows(top + 4, 21) & (((np.abs(bp.ax) - 0.5) + (bp.y % 2)) < 1.5) & (np.abs(bp.ax) < 2)
        bp.paint(lm, lc, "cloth", 0.8, edge=(0.3, 0.1, -0.6, -0.2), ao=0.8)
    for yy in o.get("straps_y", (16,)):
        s = bp.rows(yy, yy + 2) & ~bp.front
        sc, sk = w.c(o.get("strap_key", "leather2" if w.has("leather2") else key), "leather")
        bp.paint(s, sc, sk, np.where(bp.y == yy, 0.4, -0.6), edge=(0.6, 0.3, -1.1, -0.5), ao=1.3)
        buckle(w, bp, -8.0, yy - 0.5, 3, o.get("trim", "trim"))
    if o.get("shin"):
        plate(w, bp, bp.rows(top + 3, 20) & bp.around(3.0), o["shin"], ridge=True)
    boot_sole(w, bp, o.get("sole", "leather2" if w.has("leather2") else key))


def boot_wraps(w, bp, o):
    top = o.get("top", 10)
    key = o.get("cloth", "cloth")
    wc, wk = w.c(key, "cloth")
    wr = bp.rows(top, 21)
    t = np.where(((bp.sx + bp.y.astype(int)) % 5) == 0, -1.2, np.where(((bp.sx + bp.y.astype(int)) % 5) == 1, 0.8, 0.0))
    bp.paint(wr, wc, wk, t + vband(bp, wr, "cloth") * 0.5, edge=(0.7, 0.3, -1.0, -0.4))
    if o.get("shin"):
        plate(w, bp, bp.rows(top + 1, 19) & bp.around(3.0), o["shin"], ridge=True)
    lk = o.get("leather", "leather")
    shoe = bp.rows(20, 22)
    leather(w, bp, shoe, lk, seed=101)
    band(w, bp, top, top + 1, o.get("trim", "trim"))
    boot_sole(w, bp, lk)


def boot_fur(w, bp, o):
    boot_leather(w, bp, dict(o, fold=False, laces=False, straps_y=o.get("straps_y", (17,))))
    top = o.get("top", 11)
    fm = bp.rows(top, top + 4) | (bp.rows(top + 4, top + 5) & (ak.hash01(bp.sx, 0, 3) > 0.45))
    fur(w, bp, fm, o.get("fur_key", "fur"))


BOOTS = {"plate": boot_plate, "leather": boot_leather, "wraps": boot_wraps, "fur": boot_fur}


# ------------------------------------------------------------------------------------------------- extra parts

def X(w, name, part, origin, size, pivot=None, rotation=(0, 0, 0), painter=None, twin=False, slot=None, inflate=0.0, single=False,
      **opts):
    """Add an extra part. twin: also add its mirror image on the other side of a central part (head, body). single: an
    arm or leg part that stays on the right side only (no mirrored twin on the left)."""
    b = rig.extra(name, part, origin, size, inflate, pivot, rotation, slot=slot, single=single)
    w.add(b, painter, **opts)
    if twin:
        t = rig.extra(name + "_l", part, (-origin[0] - size[0], origin[1], origin[2]), size, inflate,
                      None if pivot is None else (-pivot[0], pivot[1], pivot[2]), (rotation[0], -rotation[1], -rotation[2]), slot=slot)
        t.mirror = True
        t.twin_of = b
        w.add(t, None)
    return b


def paint_box_metal(w, bp, key="metal", lame=0, trim=None, rim_rows=0, under=-2.2, top_tone=None, ridge=False, glow=0.0):
    col, kind = w.c(key)
    m = bp.S(True)
    t = form(bp, m, kind, amp=0.9, spec=1.0 if bp.H >= 5 else 0.0)
    if ridge:
        t = t + ridge_tone(bp, m)
    if lame:
        t = t * 0.6 + lames(bp, m, lame, curve=1.0)
    bp.paint(m, col, kind, t, top=bp.T(True), top_tone=top_tone if top_tone is not None else top_form(bp, kind),
             bottom=bp.T(True), bottom_tone=under, edge=EDGE.get(kind), glow=glow)
    if trim and rim_rows:
        band(w, bp, bp.H - rim_rows, bp.H, trim)


def p_pauldron(w, bp, key="metal", trim="trim", lame=4, rivet=True, gem_=False, spikes=False, fur_key=None, glow=False):
    paint_box_metal(w, bp, key, lame=lame)
    if trim:
        band(w, bp, bp.H - 2, bp.H, trim, pattern="inlay" if gem_ else None)
        col, kind = w.c(trim)
        # a raised rim round the top face's edge
        rim = ~((bp.tx >= 1) & (bp.tx < bp.W - 1) & (bp.ty >= 1) & (bp.ty < bp.D - 1))
        bp.paint(None, col, kind, top=rim, top_tone=np.where(bp.tx < bp.W / 2, 1.2, 0.2), edge=(0.8, 0.4, -0.8, -0.4))
    if rivet:
        rv = (bp.y == bp.H - 4) & ((bp.sx % 5) == 2) & ~bp.inner
        tc, tk = w.c(trim or key)
        bp.paint(rv, tc, tk, 1.8, edge=(0.4, 0.2, -1.4, -0.8), ao=1.4)
    if gem_ and w.has("gem"):
        gem(w, bp, -bp.W / 2 - bp.D / 2, 2, w.gem_color(), 2)
    if glow and w.has("glow"):
        gl = bp.outer & (bp.y == bp.H - 4) & (np.abs(bp.ax + bp.W / 2 + bp.D / 2) < 3)
        glow_line(w, bp, gl, "glow")
    if fur_key:
        fm = bp.rows(bp.H - 3, bp.H) & ~bp.inner
        fur(w, bp, fm | (bp.rows(bp.H - 4, bp.H - 3) & (ak.hash01(bp.sx, 1, 9) > 0.5)), fur_key)


def p_cloth_box(w, bp, key="cloth", trim=None, inside=None, emblem_=None, fold=4.0, hem=True, glow_key=None):
    col, kind = w.c(key, "cloth")
    m = bp.S(True)
    v = (bp.y + 0.5) / max(1, bp.H)
    t = ak.cloth_folds(bp.H, bp.SW, 7, fold * 1.4, 0.75, 0.15) + np.interp(v, [0, 0.15, 0.6, 1], [0.7, 0.3, -0.1, -0.7])
    bp.paint(m, col, kind, t, top=bp.T(True), top_tone=0.4, bottom=bp.T(True), bottom_tone=-1.0, edge=(0.6, 0.3, -1.0, -0.4))
    if inside:
        ic, ik = w.c(inside, "cloth")
        bp.paint(bp.front, ic, ik, ak.cloth_folds(bp.H, bp.SW, 9, fold, 0.6) - 0.6, edge=(0.4, 0.2, -0.8, -0.3), ao=0.5)
    if trim and hem:
        band(w, bp, bp.H - 2, bp.H, trim)
    if emblem_:
        emblem(w, bp, emblem_, max(1, bp.H // 3), trim or key, cx=0.0, face="back", glow=0.8 if glow_key else 0.0)


def p_cape(w, bp, key="cloth", trim="trim", lining=None, emblem_=None, ragged=False):
    p_cloth_box(w, bp, key, trim, lining or key, None, 3.5)
    if emblem_:
        emblem(w, bp, emblem_, 6, trim, cx=0.0, face="back", glow=0.0)
    if ragged:
        cut = bp.rows(bp.H - 3, bp.H) & (ak.hash01(bp.sx // 2, 0, 5) > 0.5)
        cut |= bp.rows(bp.H - 1, bp.H) & (ak.hash01(bp.sx, 2, 7) > 0.4)
        bp.erase(cut)


def p_plume(w, bp, key="cloth", base_key=None, fur_=True):
    col, kind = w.c(key, "fur")
    m = bp.S(True)
    t = ak.fur_tone(bp.H, bp.SW, 13) * 0.8 + np.where(bp.y < 2, 0.8, np.where(bp.y > bp.H - 3, -0.8, 0))
    bp.paint(m, col, kind, t, top=bp.T(True), top_tone=ak.hash01(bp.tx.astype(int), bp.ty.astype(int), 3) * 1.6 - 0.2,
             bottom=bp.T(True), bottom_tone=-1.5, edge=(0.9, 0.4, -0.9, -0.4))
    notch = (bp.y == 0) & (ak.hash01(bp.sx, 0, 17) > 0.55)
    bp.erase(notch)
    if base_key:
        band(w, bp, bp.H - 1, bp.H, base_key)


def p_horn(w, bp, key="bone", tip=False, rings=True):
    col, kind = w.c(key, "bone")
    m = bp.S(True)
    # base end (the inner, -x side once placed) darker, tip lighter
    t = vband(bp, m, "bone") * 0.7 + (0.5 if tip else -0.2)
    if rings:
        t = t + np.where((bp.sx % 4) == 0, -0.8, 0) if False else t
    bp.paint(m, col, kind, t, top=bp.T(True), top_tone=1.0 if tip else 0.5, bottom=bp.T(True), bottom_tone=-1.6, edge=(1.3, 0.6, -1.3, -0.6))
    if rings and not tip:
        ring = bp.S()
        ring[:, :] = (bp.lx % 3 == 0) & (bp.front | bp.back)
        bp.shade(ring, -0.9)


def p_feathers(w, bp, key="trim", key2=None, membrane=False):
    """A wing on a thin box: its two big side faces carry the wing, cut to a wing's outline (the root at the box's
    front edge, the tip at its back). membrane: a drake's leathery wing between finger bones with a scalloped
    trailing edge; otherwise a bird's wing, small covert feathers along the top and long flight feathers below."""
    col, kind = w.c(key)
    D, H = max(1, bp.D), bp.H
    side = bp.outer | bp.inner
    lxf = (bp.lx + 0.5) / D
    r = np.where(bp.outer, 1.0 - lxf, lxf)              # 0 at the root, 1 at the tip
    v = (bp.y + 0.5) / H
    k2c, k2k = w.c(key2 or "trim")
    if membrane:
        third = np.mod(r * 3.0, 1.0)
        edge = 1.0 - 0.78 * r - 0.16 * np.sin(np.pi * third)
        cut = side & (v > edge)
        m = bp.S(True) & ~cut
        # veins fan out from the wrist (at the top, a third of the way out)
        wx, wy = 0.34 * D, 0.5
        px, py = r * D, v * H
        ang = np.arctan2(py - wy, px - wx)
        fingers = np.zeros(bp.H * bp.SW, bool).reshape(bp.H, bp.SW)
        for a in (1.95, 1.35, 0.85, 0.42):
            d = np.abs(np.sin(ang - a)) * np.hypot(px - wx, py - wy)
            fingers |= (d < 0.7) & (np.cos(ang - a) > 0)
        arm = v * H < 1.6
        bone = side & (fingers | arm) & m
        t = -0.4 + 0.9 * (1 - v) - 0.6 * r + np.where(ak.grow(bone, 1) & ~bone, 0.5, 0)
        bp.paint(m, col, "leather", t, top=bp.T(True), top_tone=0.4, bottom=bp.T(True), bottom_tone=-1.0, edge=(0.8, 0.4, -1.0, -0.4))
        bp.paint(bone | (m & ~side), k2c, k2k, np.where(arm, 1.0, 0.4) + np.where(bp.y == 0, 0.6, 0), edge=(0.8, 0.4, -1.0, -0.5), ao=1.2)
        bp.erase(cut | (bp.back & (v > 0.24)), bottom=bp.T(True))
        return
    # bird wing: outline with a toothed trailing edge
    teeth = np.mod(bp.lx, 3) / 3.0
    edge = 1.0 - 0.42 * r - 0.07 * teeth
    cut = side & (v > edge)
    m = bp.S(True) & ~cut
    coverts = side & (v < 0.38 - 0.1 * r)
    # flight feathers: long strips 3px wide, lit on one edge, a dark shaft
    k = np.mod(bp.lx, 3)
    t = np.where(k == 0, 0.9, np.where(k == 1, 0.2, -0.9)) - 0.5 * v
    bp.paint(m, col, kind, t, top=bp.T(True), top_tone=0.9, bottom=bp.T(True), bottom_tone=-0.6, edge=(1.0, 0.4, -1.0, -0.4))
    ct = ak.scale_tone(bp.H, bp.SW, 3) * 0.8 + 0.6
    ckey = key2 or key
    cc, ck = w.c(ckey)
    bp.paint(coverts & m, cc, ck, ct, edge=(0.8, 0.4, -1.0, -0.4), ao=1.2)
    bp.erase(cut | (bp.back & (v > 0.6)), bottom=bp.T(True))


def p_fur_box(w, bp, key="fur", jag=True):
    col, kind = w.c(key, "fur")
    m = bp.S(True)
    t = ak.fur_tone(bp.H, bp.SW, 23) + vband(bp, m, "leather") * 0.7
    bp.paint(m, col, kind, t, top=bp.T(True), top_tone=ak.fur_tone(max(1, bp.D), max(1, bp.W), 3) * 0.7 + 0.6,
             bottom=bp.T(True), bottom_tone=-1.5, edge=(0.9, 0.3, -0.9, -0.3))
    if jag:
        bp.erase(bp.rows(bp.H - 1, bp.H) & (ak.hash01(bp.sx, 3, 29) > 0.5))


def p_halo(w, bp, key="glow"):
    col, kind = w.c(key, "glow")
    cx, cy = bp.W / 2.0, bp.H / 2.0
    lx = bp.lx + 0.5
    r = np.hypot(lx - cx, (bp.y + 0.5 - cy))
    ring = (bp.front | bp.back) & (r <= bp.W / 2.0) & (r >= bp.W / 2.0 - 2.2)
    t = np.where(r > bp.W / 2.0 - 1.0, 0.4, 1.6)
    bp.paint(ring, col, "glow", t, edge=(0, 0, 0, 0), ao=0, glow=1.0)


def p_snout(w, bp, fur_key="fur", tooth="bone"):
    p_fur_box(w, bp, fur_key, jag=False)
    col, kind = w.c(fur_key, "fur")
    nose = bp.front & bp.rows(0, 3) & bp.around(1.6)
    bp.paint(nose, "1a1418", "dark", np.where(bp.y == 0, 1.0, -0.5), edge=(0.4, 0.2, -0.4, -0.2), ao=0.8)
    eye_ = bp.sides & (bp.y == 1) & (bp.lx > bp.D - 4) & (bp.lx < bp.D - 1) if False else None
    tc, tk = w.c(tooth, "bone")
    teeth = (bp.front | bp.sides) & (bp.y == bp.H - 1) & ((bp.sx % 2) == 0)
    teeth &= (bp.front | (bp.sides & (bp.lx < 4)) | (bp.sides & (bp.lx >= bp.D - 4)))
    bp.paint(teeth, tc, tk, 1.2, edge=(0.4, 0.2, -0.8, -0.2), ao=0.6)
    fang = bp.front & bp.rows(bp.H - 2, bp.H) & (np.abs(np.abs(bp.ax) - bp.W / 2 + 1.5) < 0.6)
    bp.paint(fang, tc, tk, 1.6, edge=(0.4, 0.2, -0.8, -0.2), ao=0.6)


def p_ear(w, bp, fur_key="fur", inner="leather", point=False):
    p_fur_box(w, bp, fur_key, jag=False)
    ic, ik = w.c(inner, "leather")
    bp.paint(bp.front & bp.rows(2, bp.H) & bp.around(bp.W / 2 - 0.9), ic, ik, -0.6, edge=(0.3, 0.1, -0.6, -0.2), ao=1.0)
    if point:
        # cut to a point at the top (a bat's ear): narrower the higher up
        half = (bp.W / 2.0) * np.clip((bp.y + 1.0) / (bp.H * 0.55), 0, 1) ** 0.7
        bp.erase(((bp.front & (np.abs(bp.ax) > half)) | (bp.back & (np.abs(bp.bx) > half)) | (bp.sides & (bp.y < bp.H * 0.35))) & (bp.y < bp.H * 0.55),
                 top=bp.T(True))
    else:
        bp.erase(bp.rows(0, 1) & ~bp.around(1.0) & ~bp.around_back(1.0))


def p_crystal(w, bp, key="crystal", glow=0.5):
    col, kind = w.c(key, "crystal")
    m = bp.S(True)
    t = ak.facet_tone(m, 31)[:, :] * 0.8 + np.where(bp.y < 2, 0.8, 0)
    bp.paint(m, col, "crystal", t, top=bp.T(True), top_tone=1.8, bottom=bp.T(True), bottom_tone=-0.5, edge=(1.4, 0.6, -0.8, -0.4), glow=glow)


def p_quiver(w, bp, key="leather", feather="cloth2"):
    leather(w, bp, bp.S(True), key, seed=5)
    col, kind = w.c(key, "leather")
    bp.paint(None, col, kind, bottom=bp.T(True), bottom_tone=-1.0, edge=(0, 0, 0, 0))
    band(w, bp, 2, 4, "trim")
    band(w, bp, bp.H - 3, bp.H - 1, "trim")
    fc, fk = w.c(feather, "cloth")
    fl = bp.rows(0, 2) & ((bp.sx % 3) != 2)
    bp.paint(fl, fc, fk, np.where(bp.y == 0, 1.2, 0.0), edge=(0.6, 0.3, -0.6, -0.3), ao=0.6)
    bp.paint(None, fc, fk, top=(bp.tx.astype(int) + bp.ty.astype(int)) % 2 == 0, top_tone=0.8, edge=(0, 0, 0, 0))


def p_spike(w, bp, key="metal"):
    col, kind = w.c(key)
    m = bp.S(True)
    t = np.where(bp.ax < 0, 0.8, -0.6) + np.where(bp.y < 1, 1.0, 0)
    bp.paint(m, col, kind, t, top=bp.T(True), top_tone=2.0, bottom=bp.T(True), bottom_tone=-2.0, edge=(1.2, 0.6, -1.2, -0.6))


def p_toe(w, bp, key="metal", trim=None, sole=None):
    """A toe cap (also used for knee cops): steel with a ridge, or for soft boots the rounded leather toe of a shoe;
    with a sole, its lowest unit is the boot's sole."""
    col, kind = w.c(key)
    if kind in ("leather", "cloth", "fur"):
        m = bp.S(True)
        leather(w, bp, m, key, seed=5, extra=np.where(bp.y == 0, 0.8, 0) + np.where(bp.front, 0.3, 0))
        bp.paint(None, col, kind, top=bp.T(True), top_tone=dome(bp, bp.D * 0.3, bp.W * 0.35, 0.3, 0.9), edge=(0, 0, 0, 0))
    else:
        paint_box_metal(w, bp, key, ridge=True, top_tone=dome(bp, bp.D * 0.3, bp.W * 0.35, 0.35, 1.2))
    if trim:
        band(w, bp, 0, 1, trim)
    if sole:
        sk_ = ("leather2" if w.has("leather2") else "leather") if sole == "auto" else sole
        sc, sk = w.c(sk_, "leather")
        rows_ = bp.rows(bp.H - 2, bp.H)
        bp.paint(rows_, sc, sk, np.where(bp.y == bp.H - 2, 0.2, -1.6), edge=(0.4, 0.2, -1.0, -0.3), ao=1.2)
        bp.paint(None, sc, sk, bottom=bp.T(True), bottom_tone=-1.8, edge=(0, 0, 0, 0))


def p_tasset(w, bp, key="metal", trim="trim", lame=3, kind_=None):
    if kind_ == "scale":
        scales(w, bp, bp.S(True), "scale" if w.has("scale") else key)
    elif kind_ == "cloth":
        p_cloth_box(w, bp, key, trim)
        return
    elif kind_ == "leather":
        leather(w, bp, bp.S(True), key, extra=lames(bp, bp.S(True), lame) * 0.6)
    else:
        paint_box_metal(w, bp, key, lame=lame)
    col, kind = w.c(key)
    bp.paint(None, col, kind, bottom=bp.T(True), bottom_tone=-2.4, edge=(0, 0, 0, 0))
    bp.erase(None, top=bp.T(True))
    if trim:
        band(w, bp, bp.H - 1, bp.H, trim)


def p_skirt(w, bp, key="cloth", trim="trim", panel=None, ragged=False):
    col, kind = w.c(key, "cloth")
    m = bp.S(True)
    t = ak.cloth_folds(bp.H, bp.SW, 15, 3.0, 0.9) + vband(bp, m, "cloth") * 0.6
    bp.paint(m, col, kind, t, bottom=bp.T(True), bottom_tone=-2.2, edge=(0.6, 0.3, -1.0, -0.4))
    if panel:
        pc, pk = w.c(panel, "cloth")
        pn = bp.around(2.5) & bp.rows(0, bp.H)
        bp.paint(pn, pc, pk, ak.cloth_folds(bp.H, bp.SW, 17, 3.0, 0.4), edge=(0.7, 0.3, -1.0, -0.4), ao=1.2)
    if trim:
        band(w, bp, bp.H - 2, bp.H, trim)
    if ragged:
        cut = bp.rows(bp.H - 4, bp.H) & (np.abs(np.mod(bp.sx + 0.5, 5.0) - 2.5) < (bp.y - (bp.H - 4)) * 0.7)
        bp.erase(cut, bottom=bp.T(True))


def p_collar(w, bp, key="trim", inner=None, fur_=False):
    if fur_:
        p_fur_box(w, bp, key)
        return
    paint_box_metal(w, bp, key, lame=0)
    bp.erase(None, top=bp.T(True))


def p_brim(w, bp, key="metal", trim=None):
    """A hat's or kettle helm's brim: a wide flat ring seen mostly from above and below (its middle is cut away where
    the head is)."""
    col, kind = w.c(key)
    u = (bp.tx + 0.5) / bp.W - 0.5
    v = (bp.ty + 0.5) / bp.D - 0.5
    r = np.maximum(np.abs(u), np.abs(v))
    inner = r < 0.30
    tt = np.where(r > 0.45, -0.2, 0.6) + np.where((u < 0) & (v > 0), 0.5, 0) + np.where((u > 0) & (v < 0), -0.6, 0)
    tt = tt + np.where((r > 0.30) & (r < 0.34), -1.0, 0)
    bp.paint(bp.S(True), col, kind, np.where(bp.ax < 0, 0.5, -0.3), top=~inner, top_tone=tt, bottom=~inner,
             bottom_tone=-1.6 + np.where(r > 0.44, 0.6, 0), edge=(0.8, 0.4, -0.8, -0.4))
    if trim:
        tc, tk = w.c(trim)
        ring = (r > 0.45) & (r < 0.5)
        bp.paint(None, tc, tk, top=ring, top_tone=np.where(u + v < 0, 1.0, -0.2), edge=(0, 0, 0, 0))


def p_leg_seg(w, bp, key="scale"):
    col, kind = w.c(key)
    m = bp.S(True)
    t = np.where(bp.ax < 0, 0.6, -0.4) + np.where(np.mod(bp.y, 6) < 1, -1.2, 0) + np.where(np.mod(bp.y, 6) == 1, 0.8, 0)
    bp.paint(m, col, kind, t, top=bp.T(True), top_tone=1.2, bottom=bp.T(True), bottom_tone=-1.0, edge=(0.8, 0.4, -0.8, -0.4))


PAINTERS = dict(leg_seg=p_leg_seg, brim=p_brim, pauldron=p_pauldron, cloth=p_cloth_box, cape=p_cape, plume=p_plume, horn=p_horn, feathers=p_feathers,
                fur=p_fur_box, halo=p_halo, snout=p_snout, ear=p_ear, crystal=p_crystal, quiver=p_quiver, spike=p_spike,
                toe=p_toe, tasset=p_tasset, skirt=p_skirt, collar=p_collar, metal=paint_box_metal)


def _ex(painter_name):
    return lambda w, bp, **o: PAINTERS[painter_name](w, bp, **o)


# --- the catalogue of extra parts: each adds boxes with a painter

def ex_pauldrons(w, style="round", key="metal", trim="trim", size=1.0, tilt=-10, gem_=False, spikes=0, fur_key=None, lame=4,
                 glow=False, layers=1):
    s = size
    sz = (round(6.5 * s * 2) / 2, round(5.5 * s * 2) / 2, round(7.5 * s * 2) / 2)
    ox = 1.75 - sz[0]
    X(w, "pauldron", "right_arm", (ox, -3.75 - (sz[1] - 5.5) * 0.5, -sz[2] / 2), sz, (0, -2, 0), (0, 0, tilt),
      _ex("pauldron"), key=key, trim=trim, lame=lame, gem_=gem_, fur_key=fur_key, glow=glow)
    if layers >= 2:
        sz2 = (sz[0] - 0.5, 2.5, sz[2] - 0.5)
        X(w, "pauldron2", "right_arm", (ox - 0.25, 1.25, -sz2[2] / 2), sz2, (0, -2, 0), (0, 0, tilt - 10),
          _ex("pauldron"), key=key, trim=None, lame=0, rivet=False)
    for k in range(spikes):
        zz = (-1.5 + 3 * k / max(1, spikes - 1)) if spikes > 1 else 0
        X(w, "pspike%d" % k, "right_arm", (-1, -4, -0.75), (1.5, 4, 1.5), (ox + 1.5, -3.5, zz), (0, 0, 30 + tilt), _ex("spike"),
          key=trim if trim else key)


def ex_fur_mantle(w, key="fur"):
    X(w, "mantle", "body", (-6, -1.75, -3.75), (12, 4, 7.5), painter=_ex("fur"), key=key)


def ex_collar(w, key="trim", high=3.5):
    X(w, "collar", "body", (-5, -high, -3.5), (10, high, 7), painter=_ex("collar"), key=key)


def ex_cape(w, key="cloth", trim="trim", lining=None, emblem_=None, length=17, ragged=False):
    X(w, "cape", "body", (-4.5, 0, 0), (9, length, 0.5), (0, 0, 3.0), (5, 0, 0), _ex("cape"), key=key, trim=trim,
      lining=lining, emblem_=emblem_, ragged=ragged)


def ex_tabard(w, key="cloth", trim="trim", emblem_=None, length=7, back=True):
    X(w, "tabard", "body", (-3, 0, -0.5), (6, length, 0.5), (0, 11.5, -3.0), (-4, 0, 0), _ex("cloth"), key=key, trim=trim,
      emblem_=None, fold=3.0)
    if back:
        X(w, "tabard_b", "body", (-3, 0, 0), (6, length, 0.5), (0, 11.5, 3.0), (4, 0, 0), _ex("cloth"), key=key, trim=trim, fold=3.0)


def ex_plume(w, key="cloth", base=None, tall=3.0):
    X(w, "plume", "head", (-0.75, -tall, -4.5), (1.5, tall, 9), (0, -9, 0), (6, 0, 0), _ex("plume"), key=key, base_key=base)


def ex_brim(w, key="metal", trim=None, width=2.5, y=-5.0):
    """A wide brim round the head at brow height (kettle helms, hats)."""
    side = 8 + 2 * width
    X(w, "brim", "head", (-side / 2, y, -side / 2), (side, 0.5, side), painter=_ex("brim"), key=key, trim=trim)


def ex_wizard_hat(w, key="cloth", trim="trim", band=None, droop=1.0, brim=2.5):
    """A tall pointed hat: a brim, then a cone of shrinking boxes that droops back."""
    ex_brim(w, key=key, trim=None, width=brim, y=-7.25)
    X(w, "hat1", "head", (-4.25, -11.5, -4.25), (8.5, 4.5, 8.5), painter=_ex("cloth"), key=key, trim=band or trim, hem=bool(band or trim),
      fold=4.0)
    a2, a3, a4 = -14 * droop, -34 * droop, -58 * droop
    p2 = (0.0, -11.5, 0.0)
    X(w, "hat2", "head", (-3.0, -4.0, -3.0), (6, 4, 6), p2, (a2, 0, 0), _ex("cloth"), key=key, hem=False, fold=3.0)
    r2 = math.radians(a2)
    p3 = (0.0, p2[1] - 4 * math.cos(r2), p2[2] + 4 * math.sin(-r2))
    X(w, "hat3", "head", (-2.0, -3.5, -2.0), (4, 3.5, 4), p3, (a3, 0, 0), _ex("cloth"), key=key, hem=False, fold=3.0)
    r3 = math.radians(a3)
    p4 = (0.0, p3[1] - 3.5 * math.cos(r3), p3[2] + 3.5 * math.sin(-r3))
    X(w, "hat4", "head", (-1.0, -3.0, -1.0), (2, 3, 2), p4, (a4, 0, 0), _ex("cloth"), key=key, hem=False, fold=3.0)


def ex_scarf(w, key="cloth", length=9, trim=None):
    """Two scarf tails hanging down the back from the neck."""
    X(w, "scarf1", "body", (-1.0, 0, 0), (2, length, 0.5), (-1.25, 1.0, 2.6), (8, 0, 6), _ex("cloth"), key=key, trim=trim, hem=bool(trim),
      fold=3.0)
    X(w, "scarf2", "body", (-1.0, 0, 0), (2, length - 2.5, 0.5), (1.0, 1.0, 2.7), (12, 0, -10), _ex("cloth"), key=key, trim=trim,
      hem=bool(trim), fold=3.0)


def ex_spider_legs(w, key="scale", n=2, length=9.0):
    """Long jointed legs rising from the back like a spider's."""
    for k in range(n):
        y = 2.5 + k * 3.0
        X(w, "sleg%d" % k, "body", (-0.5, -length, -0.5), (1, length, 1), (-2.0, y, 2.6), (-35 + k * 12, -20, -50 + k * 22),
          _ex("leg_seg"), twin=True, key=key)


def ex_crest(w, key="metal"):
    X(w, "crest", "head", (-0.5, -2.5, -5), (1, 2.5, 10), (0, -9, 0), (0, 0, 0), _ex("metal"), key=key)


def ex_horns(w, key="bone", style="bull", size=1.0):
    s = size
    if style == "bull":
        X(w, "horn1", "head", (-3.5 * s, -1.25, -1.25), (3.5 * s, 2.5, 2.5), (-5, -6.5, -0.5), (0, 10, 18), _ex("horn"), twin=True, key=key)
        X(w, "horn2", "head", (-3, -1, -1), (3, 2, 2), (-8.0 * s, -8.0, -1.0), (0, 18, 55), _ex("horn"), twin=True, key=key)
        X(w, "horn3", "head", (-2, -0.75, -0.75), (2, 1.5, 1.5), (-9.5 * s, -10.5, -1.5), (0, 20, 80), _ex("horn"), twin=True, key=key, tip=True)
    elif style == "ram":
        X(w, "horn1", "head", (-2, -1.5, -1.5), (2, 3, 3), (-5, -6.5, 0.5), (0, 0, 0), _ex("horn"), twin=True, key=key)
        X(w, "horn2", "head", (-1.5, -1, -3.5), (2, 3, 3), (-6.5, -5.5, 0.5), (0, 0, 0), _ex("horn"), twin=True, key=key)
        X(w, "horn3", "head", (-1.5, 0, -4.5), (1.5, 2.5, 2.0), (-6.5, -4.0, -0.5), (0, 0, 0), _ex("horn"), twin=True, key=key, tip=True)
    elif style == "up":
        X(w, "horn1", "head", (-1.25, -3, -1.25), (2.5, 3, 2.5), (-3.5, -9, -1), (-10, 0, -12), _ex("horn"), twin=True, key=key)
        X(w, "horn2", "head", (-1, -3, -1), (2, 3, 2), (-4.2, -11.8, -0.4), (-22, 0, -18), _ex("horn"), twin=True, key=key)
        X(w, "horn3", "head", (-0.75, -2.5, -0.75), (1.5, 2.5, 1.5), (-5.0, -14.2, 0.6), (-35, 0, -22), _ex("horn"), twin=True, key=key, tip=True)
    elif style == "forward":
        # a charging bull's: thick out from the temples, then sweeping forward past the face, the tips turning up
        X(w, "horn1", "head", (-2.5 * s, -1.5, -1.5), (2.5 * s, 3, 3), (-4.75, -6.0, -1.0), (0, -35, 0), _ex("horn"), twin=True, key=key)
        X(w, "horn2", "head", (-1.25, -1.25, -4.5 * s), (2.5, 2.5, 4.5 * s), (-6.6 * s, -6.0, -2.4), (0, -10, 0), _ex("horn"), twin=True,
          key=key)
        X(w, "horn3", "head", (-0.75, -0.75, -3.0), (1.5, 1.5, 3.0), (-5.85 * s, -6.0, -2.4 - 4.4 * s), (-50, -15, 0), _ex("horn"), twin=True,
          key=key, tip=True)
    elif style == "imp":
        # small horns from the brow, curling up and back
        X(w, "horn1", "head", (-0.75, -2, -0.75), (1.5, 2, 1.5), (-2.5 * s, -8.75, -2.75), (-28, 0, -12), _ex("horn"), twin=True, key=key)
        X(w, "horn2", "head", (-0.5, -2, -0.5), (1, 2, 1), (-2.9 * s, -10.5, -1.85), (-70, 0, -14), _ex("horn"), twin=True, key=key, tip=True)


def ex_wings(w, key="trim", key2=None, membrane=False, size=1.0):
    s = size
    X(w, "wing", "head", (-0.5, -7 * s, 0), (0.5, round(8 * s * 2) / 2, round(6 * s * 2) / 2), (-5, -4.5, -1.5), (0, -28, -16),
      _ex("feathers"), twin=True, key=key, key2=key2, membrane=membrane)


def ex_back_wings(w, key="trim", key2=None, membrane=False, size=1.2, spread=68, lift=24):
    """Wings spreading out sideways from the upper back (seen face on from behind), clear of the pauldrons."""
    h, l = round(12 * size * 2) / 2, round(9 * size * 2) / 2
    X(w, "bwing", "body", (-0.25, -h * 0.6, 0), (0.5, h, l), (-1.0, 3.0, 5.0), (0, -spread, lift), _ex("feathers"), twin=True, key=key,
      key2=key2, membrane=membrane)


def ex_wolf(w, fur_key="fur", tooth="bone", inner="leather"):
    X(w, "snout", "head", (-2.5, 0, -4.5), (5, 3, 4.5), (0, -10, -4.0), (8, 0, 0), _ex("snout"), fur_key=fur_key, tooth=tooth)
    X(w, "ear", "head", (-1.25, -3.5, -0.75), (2.5, 3.5, 1.5), (-3.25, -9, 0.5), (-8, 0, -12), _ex("ear"), twin=True,
      fur_key=fur_key, inner=inner)


def ex_ears(w, fur_key="fur", inner="leather", size=1.0, point=False, spread=-12):
    """Two ears on top of the head (size 1.6 with point: a bat's great pointed ears)."""
    ww, hh = round(2.5 * size * 2) / 2, round(3.5 * size * 2) / 2
    X(w, "ear", "head", (-ww / 2, -hh, -0.5 if size > 1.2 else -0.75), (ww, hh, 1 if size > 1.2 else 1.5), (-3.25, -8.75 if size > 1.2 else -9, 0.5),
      (-8, 0, spread), _ex("ear"), twin=True, fur_key=fur_key, inner=inner, point=point)


def ex_halo(w, key="glow"):
    X(w, "halo", "head", (-5, -10, 0), (10, 10, 0.5), (0, -6.5, 6.0), (-12, 0, 0), _ex("halo"), key=key)


def ex_hood_tip(w, key="cloth"):
    X(w, "hoodtip", "head", (-2.5, -1, 0), (5, 3, 4), (0, -9, 1), (-30, 0, 0), _ex("cloth"), key=key, hem=False)


def ex_crystals(w, key="crystal", n=3, where="head"):
    if where == "head":
        spots = [(-3, -9.5, -1.5, 0, 0, -15), (0, -10.5, 0, 0, 0, 0), (3, -9.5, -1.5, 0, 0, 15)][:n]
        for k, (x, y, z, rx, ry, rz) in enumerate(spots):
            X(w, "cry%d" % k, "head", (-1, -3.5 if k == 1 else -2.5, -1), (2, 3.5 if k == 1 else 2.5, 2), (x, y, z), (rx, ry, rz),
              _ex("crystal"), key=key)
    elif where == "back":
        # shards along the spine and shoulder blades, leaning up and back
        spots = [(0, 1.0, 0, 3.5), (-2.5, 3.0, -25, 3.0), (2.5, 3.0, 25, 3.0), (0, 5.5, 0, 2.5), (-1.5, 8.0, -20, 2.0)][:n]
        for k, (x, y, rz, h) in enumerate(spots):
            X(w, "bcry%d" % k, "body", (-1, -h, -1), (2, h, 2), (x, y, 3.4), (-40, 0, rz), _ex("crystal"), key=key)
    elif where == "shoulders":
        X(w, "pcry", "right_arm", (-1, -3.5, -1), (2, 3.5, 2), (-2.5, -3.0, 0), (0, 0, 22), _ex("crystal"), key=key)
        X(w, "pcry2", "right_arm", (-0.75, -2.5, -0.75), (1.5, 2.5, 1.5), (-2.0, -3.0, -1.6), (-18, 0, 30), _ex("crystal"), key=key)
    else:
        X(w, "pcry", "right_arm", (-1, -3.5, -1), (2, 3.5, 2), (-2.5, -3.5, 0), (0, 0, 20), _ex("crystal"), key=key)


def ex_quiver(w, key="leather", feather="cloth2"):
    X(w, "quiver", "body", (-1.25, -5, 0), (2.5, 11, 2.5), (1.5, 5, 3.0), (0, 0, 28), _ex("quiver"), key=key, feather=feather)


def ex_spine(w, key="bone", n=3):
    for k in range(n):
        X(w, "spine%d" % k, "body", (-0.75, -2.5, 0), (1.5, 2.5, 2), (0, 2.5 + k * 3.5, 3.0), (-35, 0, 0), _ex("spike"), key=key)


def ex_tassets(w, key="metal", trim="trim", length=5, kind_=None):
    X(w, "tasset", "right_leg", (-2.75, -0.5, -2.75), (5.5, length, 5.5), slot="legs", painter=_ex("tasset"), key=key, trim=trim,
      kind_=kind_)


def ex_skirt(w, key="cloth", trim="trim", length=9, panel=None, ragged=False):
    X(w, "skirt", "right_leg", (-2.75, -0.5, -2.75), (5.5, length, 5.5), slot="legs", painter=_ex("skirt"), key=key, trim=trim,
      panel=panel, ragged=ragged)


def ex_knee(w, key="metal"):
    X(w, "knee", "right_leg", (-1.75, 4.75, -3.25), (3.5, 3, 1), slot="legs", painter=_ex("toe"), key=key)


def ex_toes(w, key="metal", trim=None, long=1.5, sole="auto"):
    X(w, "toe", "right_leg", (-2.25, 10.5, -2.9 - long), (4.5, 2.5, long), slot="feet", painter=_ex("toe"), key=key, trim=trim,
      sole=sole)


def ex_boot_cuff(w, key="trim", y=5.5, fur_=False):
    X(w, "bcuff", "right_leg", (-3.25, y, -3.25), (6.5, 2, 6.5), slot="feet", painter=_ex("collar" if not fur_ else "fur"),
      key=key, **({"fur_": True} if False else {}))


def ex_boot_spikes(w, key="metal"):
    X(w, "bspike", "right_leg", (-1, -0.75, -0.75), (2.5, 1.5, 1.5), (-2.9, 8.5, 0), (0, 0, -20), _ex("spike"), slot="feet", key=key)


def ex_heel_wings(w, key="trim", key2=None):
    X(w, "hwing", "right_leg", (-0.25, -3, 0), (0.5, 3.5, 3.5), (-2.9, 9.5, 0.5), (0, -30, -20), _ex("feathers"), slot="feet",
      key=key, key2=key2)


# --- cloaks and gloves (the GEAR page's back and hands places): extra parts only, worn over whatever armor is on

def p_cloak(w, bp, key="cloth", trim="trim", lining=None, emblem_=None, ragged=False, glow_key=None, runes=False, hem=None,
            emblem_y=8):
    """A cloak's cape: a cape with a lining, the hem's trim, an emblem on the back (glowing if glow_key), glowing runes
    down its edges (runes), the hem cut to a point or a curve (hem "point" | "round")."""
    p_cape(w, bp, key, trim, lining, None, ragged)
    if emblem_:
        emblem(w, bp, emblem_, emblem_y, glow_key or trim, cx=0.0, face="back", glow=0.9 if glow_key else 0.0)
    if runes and w.has("glow"):
        rr = bp.back & (np.abs(np.abs(bp.bx) - (bp.W / 2.0 - 1.5)) < 0.6) & bp.rows(4, bp.H - 4) & ((bp.y.astype(int) % 3) != 0)
        glow_line(w, bp, rr, "glow", 0.8)
    if hem:
        # the outer columns of the lowest rows go, on the back face and the lining alike
        d = min(bp.H - 1, max(3, bp.H // 2))
        k = np.clip((bp.y + 0.5 - (bp.H - d)) / d, 0, 1)
        dist = np.minimum(np.abs(bp.ax), np.abs(bp.bx)) / (bp.W / 2.0)
        keep = dist < (1 - k if hem == "point" else np.sqrt(np.clip(1 - k * k, 0, 1)))
        bp.erase(bp.rows(bp.H - d, bp.H) & ~keep)


def p_cloak_collar(w, bp, key="cloth", trim="trim", clasp="trim", gem_=True, fur_key=None):
    """The neckline the cape hangs from: cloth (or fur) round the neck, a trim edge, a clasp on the front."""
    if fur_key:
        p_fur_box(w, bp, fur_key, jag=False)
    else:
        col, kind = w.c(key, "cloth")
        t = ak.cloth_folds(bp.H, bp.SW, 31, 2.5, 0.6) + np.where(bp.y == 0, 0.7, 0)
        bp.paint(bp.S(True), col, kind, t, top=bp.T(True), top_tone=0.5, bottom=bp.T(True), bottom_tone=-1.2, edge=(0.6, 0.3, -1.0, -0.4))
        if trim:
            band(w, bp, bp.H - 1, bp.H, trim)
    # the neck's hole
    inner = (bp.tx >= 1.5) & (bp.tx < bp.W - 1.5) & (bp.ty >= 1.5) & (bp.ty < bp.D - 1.5)
    bp.erase(top=inner, bottom=inner)
    cc, ck = w.c(clasp)
    plate_ = bp.front & bp.around(2.1) & bp.rows(0, bp.H)
    bp.paint(plate_, cc, ck, np.where(bp.y == 0, 1.2, 0.2) + np.where(bp.ax < 0, 0.4, -0.2), edge=(0.8, 0.4, -1.0, -0.5), ao=1.3)
    if gem_ and bp.H >= 2:
        gem(w, bp, 0.0, max(0, bp.H // 2 - 1), w.gem_color(), 2)


def p_hood_down(w, bp, key="cloth", trim=None):
    """A hood pushed back: a soft roll of cloth behind the neck, darker inside."""
    col, kind = w.c(key, "cloth")
    t = ak.cloth_folds(bp.H, bp.SW, 41, 2.0, 0.8) + np.interp((bp.y + 0.5) / max(1, bp.H), [0, 0.5, 1], [0.6, 0.1, -0.6])
    bp.paint(bp.S(True), col, kind, t, top=bp.T(True), top_tone=-1.6, bottom=bp.T(True), bottom_tone=-1.0, edge=(0.6, 0.3, -1.0, -0.4))
    if trim:
        tc, tk = w.c(trim)
        rim = (bp.tx < 1) | (bp.tx >= bp.W - 1) | (bp.ty < 1) | (bp.ty >= bp.D - 1)
        bp.paint(None, tc, tk, top=rim, top_tone=0.4, edge=(0.4, 0.2, -0.6, -0.3))


def ex_cloak(w, key="cloth", trim="trim", lining=None, emblem_=None, length=18, ragged=False, glow_key=None, runes=False,
             collar=True, clasp="trim", hood=False, mantle=None, fur_key=None, hem=None, emblem_y=8):
    """A cloak: a wide cape (named cape, so it swings), the collar it hangs from with a clasp at the throat, a hood
    pushed back or a mantle over the shoulders (cloth key, or fur_key)."""
    X(w, "cape", "body", (-5, 0, 0), (10, length, 0.6), (0, -0.5, 3.3), (6, 0, 0), _ex("cloak"), key=key, trim=trim,
      lining=lining, emblem_=emblem_, ragged=ragged, glow_key=glow_key, runes=runes, hem=hem, emblem_y=emblem_y)
    if collar:
        X(w, "collar", "body", (-4.75, -0.25, -3.45), (9.5, 1.75, 6.9), painter=_ex("cloak_collar"), key=key, trim=trim, clasp=clasp,
          fur_key=fur_key if mantle is None else None)
    if hood:
        X(w, "hood", "body", (-3.75, -2.5, 0), (7.5, 2.5, 2.25), (0, -0.25, 3.2), (28, 0, 0), _ex("hood_down"), key=lining or key, trim=None)
    if mantle is not None:
        if fur_key:
            X(w, "mantle", "body", (-6.25, -1.9, -3.9), (12.5, 4, 7.8), painter=_ex("fur"), key=fur_key)
        else:
            X(w, "mantle", "body", (-6.25, -1.9, -3.9), (12.5, 3.5, 7.8), painter=_ex("cloth"), key=mantle, trim=trim, fold=3.0)


def p_glove(w, bp, key="leather", plate_key=None, trim="trim", studs=False, gem_=False, glow=False, wraps=None):
    """A glove over the hand: leather (or cloth) under, a plate over the back of the hand (the outer face) with a row
    of knuckle lames, fingers marked down the inner and outer faces and on the bottom, the thumb on the front."""
    H = bp.H
    col, kind = w.c(key, "leather")
    m = bp.S(True)
    fingers_y = H - 4
    split = (bp.y >= fingers_y) & ((bp.lx % 2) == 1) & (bp.outer | bp.inner | bp.back)
    if kind == "cloth":
        cloth(w, bp, m, key, seed=73, period=3.0, strength=0.6, extra=np.where(split, -0.7, 0))
    else:
        leather(w, bp, m, key, seed=73, extra=np.where(split, -0.7, 0) + np.where(bp.y == H - 1, -0.4, 0))
    tips = (bp.tx.astype(int) % 2) == 1
    bp.paint(None, col, kind, bottom=bp.T(True), bottom_tone=np.where(tips, -0.9, -0.3), edge=(0.4, 0.2, -0.6, -0.2))
    thumb = bp.front & bp.rows(2, H - 2) & bp.around(1.6)
    bp.shade(thumb, 0.9)
    bp.shade(bp.front & bp.rows(H - 2, H - 1) & bp.around(1.6), -1.2)
    if wraps:
        wc, wk = w.c(wraps, "cloth")
        wr = bp.rows(0, 3) & (((bp.sx + bp.y.astype(int)) % 4) < 3)
        bp.paint(wr, wc, wk, np.where(((bp.sx + bp.y.astype(int)) % 4) == 0, 0.8, 0), edge=(0.6, 0.3, -1.0, -0.4), ao=1.0)
    if plate_key:
        back_ = (bp.outer | (bp.front & (bp.ax < -1.0)) | (bp.back & (bp.bx > 1.0))) & bp.rows(1, fingers_y)
        plate(w, bp, back_, plate_key, extra=lames(bp, back_, 2, curve=-1.0) * 0.8, edge=EDGE.get(w.c(plate_key)[1]), ao=1.3)
        kn = bp.outer & bp.rows(fingers_y, fingers_y + 2)
        plate(w, bp, kn, plate_key, extra=np.where(bp.y == fingers_y, 1.0, -0.4) + np.where((bp.lx % 2) == 0, 0.5, -0.3),
              edge=EDGE.get(w.c(plate_key)[1]), ao=1.4)
    if studs:
        tc, tk = w.c(trim)
        rivets(w, bp, [(x, fingers_y) for x in (-9, -7, -5)], tc, tk)
    if gem_:
        gem(w, bp, -bp.W / 2.0 - bp.D / 2.0, 2, w.gem_color(), 2)
    if glow and w.has("glow"):
        gl = bp.outer & (bp.lx == bp.D // 2) & bp.rows(1, fingers_y)
        glow_line(w, bp, gl, "glow")


def p_glove_cuff(w, bp, key="trim", trim=None, fur_key=None, pattern=None, glow=False):
    """The glove's flared cuff round the wrist: metal or leather, a rim at both edges, fur at the top if fur_key."""
    col, kind = w.c(key)
    if kind in ("leather", "cloth"):
        leather(w, bp, bp.S(True), key, seed=77, extra=np.where(bp.y == 0, 0.8, np.where(bp.y == bp.H - 1, -0.8, 0)))
    else:
        plate(w, bp, bp.S(True), key, extra=np.where(bp.y == 0, 0.8, np.where(bp.y == bp.H - 1, -0.8, 0)))
    bp.paint(None, col, kind, top=bp.T(True), top_tone=0.9, bottom=bp.T(True), bottom_tone=-1.6, edge=(0.8, 0.4, -1.0, -0.5))
    inner = (bp.tx >= 1.5) & (bp.tx < bp.W - 1.5) & (bp.ty >= 1.5) & (bp.ty < bp.D - 1.5)
    bp.erase(top=inner, bottom=inner)
    if trim:
        band(w, bp, bp.H - 1, bp.H, trim, pattern=pattern, glow=0.6 if glow else 0.0)
    if fur_key:
        fur(w, bp, bp.rows(0, 2) & (bp.y < 1 + (ak.hash01(bp.sx, 1, 19) > 0.5)), fur_key)


def ex_gloves(w, key="leather", plate_key=None, trim="trim", cuff="trim", cuff_trim=None, studs=False, gem_=False, glow=False,
              wraps=None, fur_key=None, claws=None, flare=1.28, pattern=None):
    """Gloves (right hand; the left one is its mirror): the glove over the hand, a flared cuff at the wrist, claws on
    the knuckles (claws key)."""
    X(w, "glove", "right_arm", (-3, 6.5, -2), (4, 3.5, 4), painter=_ex("glove"), inflate=1.15, key=key, plate_key=plate_key, trim=trim,
      studs=studs, gem_=gem_, glow=glow, wraps=wraps)
    X(w, "cuff", "right_arm", (-3, 5.25, -2), (4, 1.5, 4), painter=_ex("glove_cuff"), inflate=flare, key=cuff, trim=cuff_trim,
      fur_key=fur_key, pattern=pattern, glow=glow)
    if claws:
        for i, z in enumerate((-1.5, -0.1, 1.3)):
            X(w, "claw%d" % i, "right_arm", (-0.25, 0, -0.25), (0.5, 2.2, 0.5), (-4.25, 9.3, z), (0, 0, 14), _ex("spike"), key=claws)


# --- the back and hands places' other designs: a capelet, a scarf, bracers, hand wraps

def ex_capelet(w, key="cloth", trim="trim", lining=None, length=9, mantle="cloth", fur_key=None, hem="round", ragged=False,
               emblem_=None, glow_key=None, runes=False, clasp="trim"):
    """A capelet: a short cape over the shoulders (named cape, so it swings), its hem cut round or to a point, the
    mantle it falls from (cloth key, or fur_key) and the collar with its clasp."""
    ex_cloak(w, key, trim, lining, emblem_, length, ragged, glow_key, runes, True, clasp, False, mantle, fur_key, hem,
             max(2, length // 2 - 2))


def p_scarf_wrap(w, bp, key="cloth", trim=None, glow_key=None):
    """A scarf wound round the neck: a thick roll of cloth, the turns slanting round it, darker where they overlap."""
    col, kind = w.c(key, "cloth")
    turn = ((bp.sx + bp.y.astype(int) * 2) % 6) == 0
    t = ak.cloth_folds(bp.H, bp.SW, 53, 2.0, 0.7) + np.where(turn, -0.9, 0) + np.interp((bp.y + 0.5) / max(1, bp.H), [0, 1], [0.6, -0.7])
    bp.paint(bp.S(True), col, kind, t, top=bp.T(True), top_tone=0.4, bottom=bp.T(True), bottom_tone=-1.3, edge=(0.6, 0.3, -1.0, -0.4))
    inner = (bp.tx >= 1.5) & (bp.tx < bp.W - 1.5) & (bp.ty >= 1.5) & (bp.ty < bp.D - 1.5)
    bp.erase(top=inner, bottom=inner)
    if trim:
        band(w, bp, bp.H - 1, bp.H, trim)
    if glow_key and w.has(glow_key):
        glow_line(w, bp, turn & bp.rows(0, bp.H - 1), glow_key, 0.5)


def p_scarf_tail(w, bp, key="cloth", trim=None, stripe=None, ragged=False, glow_key=None):
    """A scarf's end: cloth falling in soft folds, a stripe or two near its end, fringed or torn there (ragged)."""
    p_cloth_box(w, bp, key, trim, None, None, 2.5, hem=bool(trim))
    if stripe:
        for y in (bp.H - 4, bp.H - 6):
            if y > 1:
                band(w, bp, y, y + 1, stripe)
    if glow_key and w.has(glow_key):
        glow_line(w, bp, (bp.back | bp.front) & bp.around_back(0.6) & bp.rows(1, bp.H - 2), glow_key, 0.6)
    if ragged:
        bp.erase(bp.rows(bp.H - 1, bp.H) & ((bp.sx % 2) == 0))


def ex_neck_scarf(w, key="cloth", trim=None, length=11, stripe=None, ragged=False, glow_key=None, knot=None):
    """A scarf: wound round the neck and knotted at the back, its two ends trailing down it (named scarf1/scarf2,
    so they swing)."""
    X(w, "scarf_wrap", "body", (-4.75, -0.75, -3.45), (9.5, 2.5, 6.9), painter=_ex("scarf_wrap"), key=key, trim=None,
      glow_key=glow_key)
    X(w, "scarf_knot", "body", (-1.5, 0.25, 3.2), (3, 2, 1.2), painter=_ex("cloth"), key=knot or key, trim=None, hem=False, fold=2.0)
    X(w, "scarf1", "body", (-1.25, 0, 0), (2.5, length, 0.5), (-1.0, 1.25, 3.6), (8, 0, 7), _ex("scarf_tail"), key=key,
      trim=trim, stripe=stripe, ragged=ragged, glow_key=glow_key)
    X(w, "scarf2", "body", (-1.25, 0, 0), (2.5, length - 3, 0.5), (1.1, 1.25, 3.7), (12, 0, -11), _ex("scarf_tail"), key=key,
      trim=trim, stripe=stripe, ragged=ragged, glow_key=glow_key)


def p_bracer(w, bp, key="leather", plate_key=None, trim="trim", straps=None, studs=False, gem_=False, glow=False,
             fur_key=None, pattern=None):
    """A bracer round the forearm: leather (or steel), a plate down its outer face with a ridge, straps round the
    rest, rims at both ends, fur at the elbow end (fur_key)."""
    H = bp.H
    col, kind = w.c(key, "leather")
    m = bp.S(True)
    rim = np.where(bp.y == 0, 0.7, np.where(bp.y == H - 1, -0.7, 0))
    if kind in ("leather", "cloth"):
        leather(w, bp, m, key, seed=81, extra=rim)
    else:
        plate(w, bp, m, key, extra=rim)
    bp.paint(None, col, kind, top=bp.T(True), top_tone=0.9, bottom=bp.T(True), bottom_tone=-1.6, edge=(0.8, 0.4, -1.0, -0.5))
    inner = (bp.tx >= 1.5) & (bp.tx < bp.W - 1.5) & (bp.ty >= 1.5) & (bp.ty < bp.D - 1.5)
    bp.erase(top=inner, bottom=inner)
    pl = (bp.outer | (bp.front & (bp.ax < -1.0)) | (bp.back & (bp.bx > 1.0))) & bp.rows(1, H - 1)
    if straps:
        for y in (1, H - 2):
            band(w, bp, y, y + 1, straps, where=~pl)
    if plate_key:
        ridge_ = bp.outer & (np.abs(bp.lx + 0.5 - bp.D / 2.0) < 0.6)
        plate(w, bp, pl, plate_key, extra=np.where(ridge_, 1.3, 0) + np.where(bp.y == 1, 0.6, 0), edge=EDGE.get(w.c(plate_key)[1]), ao=1.3)
    if trim:
        band(w, bp, 0, 1, trim, pattern=pattern)
        band(w, bp, H - 1, H, trim, pattern=pattern)
    if studs:
        tc, tk = w.c(trim)
        rivets(w, bp, [(x, y) for x in (-bp.W / 2.0 - 1.0, -bp.W / 2.0 - bp.D + 1.0) for y in (2, H - 3)], tc, tk)
    if gem_:
        gem(w, bp, -bp.W / 2.0 - bp.D / 2.0, max(1, H // 2 - 1), w.gem_color(), 2)
    if glow and w.has("glow"):
        glow_line(w, bp, bp.outer & (np.abs(bp.lx + 0.5 - bp.D / 2.0) < 0.6) & bp.rows(1, H - 1), "glow")
    if fur_key:
        fur(w, bp, bp.rows(0, 2) & (bp.y < 1 + (ak.hash01(bp.sx, 1, 23) > 0.5)), fur_key)


def ex_bracers(w, key="leather", plate_key=None, trim="trim", straps=None, studs=False, gem_=False, glow=False, fur_key=None,
               pattern=None, spikes=None, flare=1.12):
    """Bracers (right arm; the left one is its mirror): a guard round the forearm from the elbow to the wrist, the
    hand left bare, spikes down its outer face (spikes key)."""
    X(w, "bracer", "right_arm", (-3, 4.0, -2), (4, 4.5, 4), painter=_ex("bracer"), inflate=flare, key=key, plate_key=plate_key,
      trim=trim, straps=straps, studs=studs, gem_=gem_, glow=glow, fur_key=fur_key, pattern=pattern)
    if spikes:
        for i, y in enumerate((4.9, 7.1)):
            X(w, "bspike%d" % i, "right_arm", (-0.3, 0, -0.3), (0.6, 1.7, 0.6), (-4.1, y, 0), (0, 0, 90), _ex("spike"), key=spikes)


def p_wraps(w, bp, key="cloth", trim=None, studs=None, glow=False):
    """Cloth wound round the hand and wrist: turns two rows deep, each lit along its upper edge and shaded below,
    spiralling (a row lower on the back than on the front), the fingertips bare, knuckle studs (studs key)."""
    H = bp.H
    col, kind = w.c(key, "cloth")
    spiral = np.where(bp.front | bp.outer, 0, 1)
    row = (bp.y.astype(int) + spiral) % 2
    tips = bp.rows(H - 1, H) & ((bp.sx % 2) == 0) & (bp.outer | bp.inner | bp.back)
    t = np.where(row == 0, 0.55, -0.45) + np.where(((bp.sx + bp.y.astype(int)) % 3) == 0, -0.25, 0)
    bp.paint(~tips, col, kind, t, edge=(0.6, 0.3, -1.0, -0.4), ao=1.1)
    inner = (bp.tx >= 1.5) & (bp.tx < bp.W - 1.5) & (bp.ty >= 1.5) & (bp.ty < bp.D - 1.5)
    bp.erase(top=inner)
    if trim:
        band(w, bp, 0, 1, trim)
    if studs:
        tc, tk = w.c(studs)
        kn = bp.outer & bp.rows(H - 2, H - 1) & ((bp.lx % 2) == 0)
        bp.paint(kn, tc, tk, 1.6, edge=(0.6, 0.3, -1.6, -1.0), ao=1.6)
    if glow and w.has("glow"):
        glow_line(w, bp, (row == 0) & bp.rows(1, H - 2) & bp.outer & ((bp.lx % 2) == 1), "glow", 0.6)


def ex_hand_wraps(w, key="cloth", trim=None, studs=None, glow=False, tail=True, charm=None):
    """Hand wraps (right hand; the left one is its mirror): cloth wound from the wrist over the knuckles, a loose end
    hanging from the wrist, a charm tied to it (charm key)."""
    X(w, "wraps", "right_arm", (-3, 5.75, -2), (4, 4.25, 4), painter=_ex("wraps"), inflate=1.12, key=key, trim=trim, studs=studs,
      glow=glow)
    if tail:
        X(w, "wrap_tail", "right_arm", (-0.5, 0, -0.25), (1, 4, 0.5), (-3.9, 6.25, 1.6), (14, 0, 10), _ex("cloth"), key=key,
          trim=None, hem=False, fold=2.0)
    if charm:
        X(w, "wrap_charm", "right_arm", (-0.5, 0, -0.5), (1, 1, 1), (-4.5, 9.9, 2.6), (0, 45, 0), _ex("spike"), key=charm)


PAINTERS.update(cloak=p_cloak, cloak_collar=p_cloak_collar, hood_down=p_hood_down, glove=p_glove, glove_cuff=p_glove_cuff,
                scarf_wrap=p_scarf_wrap, scarf_tail=p_scarf_tail, bracer=p_bracer, wraps=p_wraps)

EXTRAS = dict(spider_legs=ex_spider_legs, wizard_hat=ex_wizard_hat, scarf=ex_scarf, brim=ex_brim, pauldrons=ex_pauldrons, fur_mantle=ex_fur_mantle, collar=ex_collar, cape=ex_cape, tabard=ex_tabard, plume=ex_plume,
              crest=ex_crest, horns=ex_horns, wings=ex_wings, back_wings=ex_back_wings, wolf=ex_wolf, ears=ex_ears, halo=ex_halo,
              hood_tip=ex_hood_tip, crystals=ex_crystals, quiver=ex_quiver, spine=ex_spine, tassets=ex_tassets, skirt=ex_skirt,
              knee=ex_knee, toes=ex_toes, boot_cuff=ex_boot_cuff, boot_spikes=ex_boot_spikes, heel_wings=ex_heel_wings,
              cloak=ex_cloak, gloves=ex_gloves, capelet=ex_capelet, neck_scarf=ex_neck_scarf, bracers=ex_bracers,
              hand_wraps=ex_hand_wraps)


# ================================================================================================= creature sets
# The sets made from the gate creatures and bosses: each has a shape of its own (a boar's head, a mantis's scythes, a
# crab's claw, a war banner...), so no two read as the same armor in another colour.

def body_hide(w, bp, o):
    """A brute's harness of hide: rough leather patched with a second hide, fur over the shoulders (fur_key), a strap
    across the chest from the right shoulder, iron or bone plates on top (plates: "pair" on the breast, "boss" one round
    plate in the middle, None), a broad studded belt with a skull buckle, hide flaps below it, a fang necklace
    (necklace: its key)."""
    key = o.get("leather", "leather")
    leather(w, bp, bp.S(True), key, seed=33, extra=convex(bp, bp.S(True), False, 0.4))
    fk = o.get("fur_key")
    body_top(w, bp, fk or key, 0.4)
    k2 = o.get("patch_key", "leather2" if w.has("leather2") else key)
    th = w.pal.get("thread") or "d8c49a"
    for pts, back in (([(-7, 15), (-2.5, 14.5), (-3, 19), (-7.5, 19.5)], False), ([(3, 6), (7, 6.5), (6.5, 10.5), (2.5, 10)], True),
                      ([(-14.5, 8), (-10, 8.5), (-10, 12.5), (-14.5, 12)], False)):
        pm = bp.back_poly(pts) if back else bp.front_poly(pts)
        leather(w, bp, pm, k2, seed=35, edge=(0.8, 0.4, -1.1, -0.5), ao=1.3)
        stitches(bp, pm & ~ak.shrink(pm, 1), th, "cloth", 2)
    sk = o.get("strap_key", "leather2" if w.has("leather2") else key)
    bal = bp.S()
    for k in range(24):
        bal |= (np.abs(bp.ax - (-7.5 + k * 0.62)) < 1.5) & (bp.y == k) & ~bp.back
        bal |= (np.abs(bp.bx - (7.5 - k * 0.62)) < 1.5) & (bp.y == k) & bp.back
    by = o.get("belt_y", 15)
    leather(w, bp, bal & bp.rows(0, by), sk, seed=39, edge=(0.9, 0.5, -1.2, -0.6))
    tc, tk = w.c(o.get("trim", "trim"))
    plates = o.get("plates", "pair")
    mk = o.get("plate_key", "metal")
    if plates == "pair":
        for sx in (-1, 1):
            pm = bp.front_poly([(sx * 1.0, 3.5), (sx * 7.5, 2.5), (sx * 7.5, 9.5), (sx * 1.0, 10.5)])
            plate(w, bp, pm, mk, extra=np.where(bp.y == 3, 0.5, 0), edge=EDGE.get(w.c(mk)[1]), ao=1.4)
            rivets(w, bp, [(sx * 2.0, 4.5), (sx * 6.5, 3.5), (sx * 2.0, 9), (sx * 6.5, 8.5)], tc, tk)
    elif plates == "boss":
        pm = bp.front & ((bp.ax ** 2 + (bp.y + 0.5 - 8.0) ** 2) <= 22)
        d = np.hypot(bp.ax + 1.0, bp.y + 0.5 - 6.5)
        plate(w, bp, pm, mk, extra=np.clip(1.2 - 0.35 * d, -0.6, 1.2), edge=EDGE.get(w.c(mk)[1]), ao=1.6)
        bp.shade(pm & (np.abs(bp.ax) < 1.01) & (np.abs(bp.y + 0.5 - 8.0) < 1.01), 1.6)
        rivets(w, bp, [(-3.5, 6), (3.5, 6), (-3.5, 10), (3.5, 10), (0, 4), (0, 12)], tc, tk)
    # fur over the shoulders, its lower edge ragged
    if fk:
        depth = 3 + np.floor(ak.hash01(bp.sx, 0, 41) * 3.0)
        fur(w, bp, bp.y < depth, fk)
    band(w, bp, by, by + 3, o.get("belt_key", sk), pattern="studs")
    bc, bk = w.c(o.get("buckle_key", "bone" if w.has("bone") else "trim"))
    stamp(bp, "skull", 0, by - 1, bc, bk, 0.5)
    below = bp.rows(by + 3, 24)
    flap = below & ((np.floor((bp.ax + 24) / 4.0).astype(int) % 2) == 0)
    leather(w, bp, flap, k2, seed=37, extra=np.where(bp.y == by + 3, 0.6, 0), edge=(0.9, 0.4, -1.2, -0.5), ao=1.3)
    bp.shade(below & ~flap, -0.9)
    if o.get("necklace"):
        nc, nk = w.c(o["necklace"])
        cord = bp.S()
        fangs = bp.S()
        for xx in np.arange(-6.0, 6.01, 0.5):
            yy = 2.0 + 2.6 * (1 - (xx / 6.0) ** 2)
            cord |= (np.abs(bp.ax - xx) < 0.5) & (np.abs(bp.y + 0.5 - yy) < 0.6) & bp.front
        for xx in (-4.5, -1.5, 1.5, 4.5):
            yy = 2.0 + 2.6 * (1 - (xx / 6.0) ** 2)
            fangs |= (np.abs(bp.ax - xx) < 0.5) & bp.rows(int(yy) + 1, int(yy) + (4 if abs(xx) < 2 else 3)) & bp.front
        bp.paint(cord, th, "cloth", -0.2, edge=(0, 0, 0, 0), ao=0.8)
        bp.paint(fangs, nc, nk, np.where(bp.ax < 0, 1.2, 0.4), edge=(0.6, 0.3, -0.9, -0.4), ao=1.2)
    if o.get("emblem"):
        emblem(w, bp, o["emblem"], o.get("emblem_y", 4), o.get("emblem_key", "trim"), face="back", glow=o.get("emblem_glow", 0.0))
    plate_finish(w, bp, {k: v for k, v in o.items() if k != "etch"}, bp.S(True) & ~bp.rows(by, by + 3), 7)


def arm_hide(w, bp, o):
    """A brute's arm: a fur (or hide) cap on the shoulder, the upper arm left bare (bare) or wrapped in hide, an iron
    ring above the elbow, a thick leather bracer banded with iron (plate_key) from the elbow to the wrist."""
    key = o.get("leather", "leather")
    fk = o.get("fur_key")
    if not o.get("bare", True):
        leather(w, bp, bp.rows(0, 14), key, seed=55)
    cap = bp.rows(0, 5) & ~(bp.inner & bp.rows(2, 24))
    if fk:
        fur(w, bp, cap & (bp.y < 3 + np.floor(ak.hash01(bp.sx, 2, 43) * 3.0)), fk)
    else:
        leather(w, bp, cap, key, seed=57, extra=lames(bp, cap, 3) * 0.5)
    arm_top(w, bp, fk or key, 0.5)
    band(w, bp, 8, 10, o.get("ring_key", o.get("plate_key", "trim")))
    bk = o.get("bracer_key", "leather2" if w.has("leather2") else key)
    br = bp.rows(12, 22)
    leather(w, bp, br, bk, seed=59, extra=np.where(bp.y == 12, 0.6, 0))
    mk = o.get("plate_key")
    if mk:
        for yy in (13, 19):
            band(w, bp, yy, yy + 2, mk, pattern="studs")
        pl = bp.outer & bp.rows(15, 19)
        plate(w, bp, pl, mk, ridge=False, extra=np.where(bp.y == 15, 0.6, 0), edge=EDGE.get(w.c(mk)[1]), ao=1.3)
    band(w, bp, 22, 24, o.get("cuff_key", key))


def segs(bp, mask, height, y0=0, curve=1.0):
    """Overlapping plates like lames, but every plate bows down at the middle of both the front and the back."""
    t = np.zeros(mask.shape, np.float32)
    cf = np.cos(2 * np.pi * bp.ax / bp.SW)
    cb = np.cos(2 * np.pi * bp.bx / bp.SW)
    bow = curve * np.maximum(cf, cb)
    k = np.floor(bp.y - y0 - bow + 1000 * height).astype(int) % int(height)
    t = np.where(k == 0, 1.2, np.where(k == 1, 0.45, np.where(k == height - 1, -1.4, np.where(k == height - 2, -0.45, 0.0))))
    idx = np.floor((bp.y - y0 - bow) / height).astype(int)
    return t * mask, idx


def shell_paint(w, bp, mask, key, height=4, y0=0, curve=1.0, stripe=None, glow=0.0):
    """Paint a shell of plates (insect, crab, scales of ice); stripe: every other plate in that key's colour."""
    col, kind = w.c(key)
    st, idx = segs(bp, mask, height, y0, curve)
    gloss = "metal" if kind in ("scale", "bone", "dark") else kind
    t = form(bp, mask, gloss, amp=0.8, vert=0.3, spec=0.7) * 0.7 + st
    if kind in ("stone", "crystal"):
        t = t + material_tone(w, bp, mask, kind)
    if stripe:
        odd = mask & (idx % 2 == 1)
        bp.paint(mask & ~odd, col, kind, t, edge=EDGE.get(kind), glow=glow)
        sc, sk = w.c(stripe)
        bp.paint(odd, sc, sk, t, edge=EDGE.get(sk), glow=glow)
    else:
        bp.paint(mask, col, kind, t, edge=EDGE.get(kind), glow=glow)


def body_chitin(w, bp, o):
    """An insect's or a crab's shell over the chest: plates of seg rows that bow down at the middle, a keel down the
    front, the soft under layer showing in a seam down each side and at the waist (waist: rows), stripes (a wasp's
    bands, in the stripe key's colour), glowing seams (glow_seams)."""
    under_layer(w, bp, o.get("under", "leather"), o.get("under_key"))
    key = o.get("shell", "scale")
    wrap = o.get("wrap", 11.5)
    seg = o.get("seg", 4)
    bw = o.get("back_wrap", wrap)
    shell = bp.front_poly([(-wrap, 0), (wrap, 0), (wrap, 24), (-wrap, 24)]) | bp.back_poly([(-bw, 0), (bw, 0), (bw, 24), (-bw, 24)])
    wy = o.get("waist")
    if wy:
        shell &= ~bp.rows(*wy)
    shell_paint(w, bp, shell, key, seg, o.get("seg_y", 1), o.get("curve", 1.2), o.get("stripe"))
    body_top(w, bp, key, 0.6)
    if o.get("keel", True):
        bp.shade(shell & bp.front & (np.abs(bp.ax + 0.5) < 0.5), 1.0)
        bp.shade(shell & bp.front & (np.abs(bp.ax - 0.5) < 0.5), -0.6)
    col, kind = w.c(o.get("collar_key", key))
    bp.paint(bp.rows(0, 2), col, kind, np.where(bp.y == 0, 1.2, -0.6), edge=EDGE.get(kind))
    if o.get("glow_seams") and w.has("glow"):
        st, idx = segs(bp, shell, seg, o.get("seg_y", 1), o.get("curve", 1.2))
        seam = shell & (st < -1.0) & bp.front & bp.around(5.0)
        glow_line(w, bp, seam, "glow", 0.8)
    if o.get("emblem"):
        emblem(w, bp, o["emblem"], o.get("emblem_y", 5), o.get("emblem_key", "trim"), glow=o.get("emblem_glow", 0.0))
    if o.get("belt"):
        band(w, bp, o.get("belt_y", 15), o.get("belt_y", 15) + 2, o["belt"])
    plate_finish(w, bp, {k: v for k, v in o.items() if k != "etch"}, shell, 9)


def arm_chitin(w, bp, o):
    """A shelled arm: plates over the shoulder and down the outside and front, the under layer on the inner side and at
    the elbow joint, a forearm shell of plates to the wrist."""
    under_layer(w, bp, o.get("under", "leather"), o.get("under_key"))
    key = o.get("shell", "scale")
    up = bp.rows(0, 11) & ~(bp.inner & bp.rows(3, 24))
    shell_paint(w, bp, up, key, o.get("seg", 4), 0, -0.8, o.get("stripe"))
    arm_top(w, bp, key, 0.7)
    fore = bp.rows(12, 22) & ~bp.inner
    shell_paint(w, bp, fore, key, 5, 12, -0.6)
    bp.shade(bp.rows(11, 12), -1.0)
    band(w, bp, 22, 24, o.get("cuff_key", key))


def leg_chitin(w, bp, o):
    """A shelled leg: thigh plates on the front and outside, a knee joint, shin plates; the under layer behind."""
    under_layer(w, bp, o.get("under", "leather"), o.get("under_key"))
    key = o.get("shell", "scale")
    thigh = bp.rows(0, 10) & ~bp.inner
    shell_paint(w, bp, thigh, key, 5, 0, 0.6, o.get("stripe"))
    knee = bp.rows(10, 13) & bp.around(4.5)
    plate(w, bp, knee, key, extra=np.where(bp.y == 10, 0.7, 0), edge=EDGE.get(w.c(key)[1]), ao=1.5)
    shin = bp.rows(13, 24) & (bp.front | bp.outer)
    shell_paint(w, bp, shin, key, 4, 13, 0.4)


BODIES.update(hide=body_hide, chitin=body_chitin)
ARMS.update(hide=arm_hide, chitin=arm_chitin)
LEGS.update(chitin=leg_chitin)
WAISTS.update(chitin=waist_leather, hide=waist_leather)


# --- the creature sets' extra parts

def p_pole(w, bp, key="leather", band_key="trim"):
    """A wooden pole: grain along it, iron bands every so often."""
    col, kind = w.c(key, "leather")
    m = bp.S(True)
    t = np.where(bp.ax < 0, 0.6, -0.5) + np.where(ak.hash01(bp.sx, (bp.y // 3).astype(int), 61) > 0.8, -0.6, 0)
    bp.paint(m, col, kind, t, top=bp.T(True), top_tone=0.6, bottom=bp.T(True), bottom_tone=-1.2, edge=(0.6, 0.3, -0.8, -0.4))
    if band_key:
        for y in range(4, bp.H - 2, 12):
            band(w, bp, y, y + 1, band_key)


def p_flag(w, bp, key="cloth", trim="trim", emblem_=None, emblem_key=None, glow=0.0):
    """A war banner's flag: cloth hanging in folds, a trim at the top where it is sewn round the crossbar, an emblem on
    both faces, the bottom torn into tails."""
    p_cloth_box(w, bp, key, None, None, None, 3.0, hem=False)
    if trim:
        band(w, bp, 0, 2, trim)
        band(w, bp, 2, bp.H - 3, trim, where=(bp.front | bp.back) & ((bp.lx == 0) | (bp.lx == bp.W - 1)))
    if emblem_:
        ec, ek = w.c(emblem_key or trim or key)
        stamp(bp, emblem_, 0, 4, ec, ek, 0.6, glow, 1, "front")
        stamp(bp, emblem_, 0, 4, ec, ek, 0.6, glow, 1, "back")
    cut = bp.rows(bp.H - 4, bp.H) & (np.abs(np.mod(bp.lx + 0.5, 4.0) - 2.0) < (bp.y - (bp.H - 4)) * 0.55)
    bp.erase(cut, bottom=bp.T(True))


def ex_banner(w, key="cloth", trim="trim", pole="leather", emblem_=None, emblem_key=None, glow=0.0, height=26):
    """A war banner on a pole strapped to the back (on the left shoulder blade), rising well above the head, its flag
    hanging from a crossbar towards the right."""
    X(w, "pole", "body", (-0.5, -height, -0.5), (1, height, 1), (2.75, 10.5, 3.9), painter=_ex("pole"), key=pole)
    X(w, "poletip", "body", (-0.5, -2.5, -0.5), (1, 2.5, 1), (2.75, 10.5 - height, 3.9), painter=_ex("spike"), key=trim)
    X(w, "crossbar", "body", (-6.5, -0.5, -0.5), (7, 1, 1), (2.75, 12.0 - height, 3.9), painter=_ex("pole"), key=pole, band_key=None)
    X(w, "flag", "body", (-6, 0, -0.25), (6, 9, 0.5), (2.5, 12.5 - height, 3.9), painter=_ex("flag"), key=key, trim=trim,
      emblem_=emblem_, emblem_key=emblem_key, glow=glow)


def p_strips(w, bp, key="leather", trim="trim", studs=None, kind_="leather"):
    """A skirt of hanging strips (pteruges, a grass skirt): strips three pixels wide with gaps between them below the
    waist band, a stud or a bead near each strip's end."""
    m = bp.S(True)
    if kind_ == "cloth":
        cloth(w, bp, m, key, seed=63, period=3.0)
    elif kind_ == "fur":
        fur(w, bp, m, key, seed=65)
    else:
        leather(w, bp, m, key, seed=67, extra=np.where(np.mod(bp.sx, 4) == 0, 0.5, 0))
    gap = (np.mod(bp.sx, 4) == 3) & bp.rows(2, bp.H)
    jag = bp.rows(bp.H - 1, bp.H) & (ak.hash01(bp.sx // 4, 0, 71) > 0.5)
    bp.erase(gap | jag, top=bp.T(True), bottom=bp.T(True))
    if trim:
        band(w, bp, 0, 2, trim)
    if studs:
        sc, sk = w.c(studs)
        st = (np.mod(bp.sx, 4) == 1) & (bp.y == bp.H - 3)
        bp.paint(st, sc, sk, 1.4, edge=(0.6, 0.3, -1.4, -0.8), ao=1.4)


def ex_kilt(w, key="leather", trim="trim", length=6, studs=None, kind_="leather"):
    X(w, "kilt", "right_leg", (-2.75, -0.5, -2.75), (5.5, length, 5.5), slot="legs", painter=_ex("strips"), key=key, trim=trim,
      studs=studs, kind_=kind_)


def p_boar_snout(w, bp, fur_key="fur", tooth="bone", nose="leather2"):
    """A boar's snout: bristly hide, a flat round nose with two nostrils at the front, a dark mouth line below."""
    p_fur_box(w, bp, fur_key, jag=False)
    nc, nk = w.c(nose, "leather")
    disc = bp.front & ((bp.ax ** 2) / max(1.0, (bp.W / 2.0 - 0.5) ** 2) + ((bp.y + 0.5 - bp.H * 0.45) ** 2) / max(1.0, (bp.H * 0.42) ** 2) <= 1)
    bp.paint(disc, nc, nk, np.where(bp.y < bp.H * 0.3, 0.9, 0.0) + np.where(bp.ax < 0, 0.3, -0.2), edge=(0.8, 0.4, -1.0, -0.5), ao=1.2)
    nostrils = disc & (np.abs(np.abs(bp.ax) - 1.5) < 0.6) & (np.abs(bp.y + 0.5 - bp.H * 0.5) < 1.0)
    bp.paint(nostrils, "1a1214", "dark", -1.6, edge=(0, 0, 0, 0), ao=0)
    bp.shade((bp.sides | bp.front) & (bp.y == bp.H - 1) & ~disc, -1.4)
    bp.erase(bp.front & bp.rows(0, 1) & ~bp.around(bp.W / 2.0 - 1.5))


def ex_boar(w, fur_key="fur", tooth="bone", nose="leather2"):
    """A boar's head worn over the brow: the snout jutting forward, tusks curling up from its sides, short ears and a
    bristling crest of fur along the crown."""
    X(w, "snout", "head", (-3.0, 0, -5.0), (6, 4.0, 5.0), (0, -9.5, -4.0), (14, 0, 0), _ex("boar_snout"), fur_key=fur_key,
      tooth=tooth, nose=nose)
    X(w, "tusk", "head", (-0.75, -3.5, -0.75), (1.5, 3.5, 1.5), (-2.9, -4.6, -7.4), (-24, 0, 26), _ex("horn"), twin=True, key=tooth, tip=True)
    X(w, "ear", "head", (-2.5, -1.0, -0.5), (2.5, 2.0, 1), (-4.25, -8.25, -1.5), (0, 10, 28), _ex("ear"), twin=True, fur_key=fur_key,
      inner=nose)
    X(w, "bristle", "head", (-0.75, -2.0, -4.0), (1.5, 2.0, 9.5), (0, -8.75, -0.5), (4, 0, 0), _ex("plume"), key=fur_key)


def p_hoof(w, bp, key="dark", sole=None):
    """A cloven hoof over the front of the foot: dark horn, lit along its top, split down the middle."""
    col, kind = w.c(key)
    m = bp.S(True)
    t = form(bp, m, kind, amp=0.8, spec=0.6) + np.where(bp.y == 0, 0.9, 0) + np.where(np.mod(bp.y, 2) == 1, -0.25, 0)
    bp.paint(m, col, kind, t, top=bp.T(True), top_tone=dome(bp, bp.D * 0.3, bp.W * 0.35, 0.3, 1.0),
             bottom=bp.T(True), bottom_tone=-1.8, edge=EDGE.get(kind, EDGE["metal"]))
    split = bp.front & (np.abs(bp.ax) < 0.6) & bp.rows(1, bp.H)
    bp.paint(split, "120c0e", "dark", -1.8, edge=(0, 0, 0, 0), ao=0)
    bp.erase(bp.front & (np.abs(bp.ax) < 0.6) & bp.rows(bp.H - 1, bp.H))


def ex_hooves(w, key="dark", long=2.0):
    X(w, "toe", "right_leg", (-2.25, 9.75, -2.9 - long), (4.5, 3.25, long), slot="feet", painter=_ex("hoof"), key=key)


def p_blade(w, bp, key="scale", edge_key=None, glow=False):
    """A scythe blade on a thin box (its big faces are the box's sides): broad at its root (the bottom), narrowing to a
    point that hooks back at the top, the cutting edge along the front toothed, a ridge along the spine."""
    col, kind = w.c(key)
    D, H = max(1, bp.D), bp.H
    side = bp.outer | bp.inner
    r = np.where(bp.outer, 1.0 - (bp.lx + 0.5) / D, (bp.lx + 0.5) / D)     # 0 at the front edge, 1 at the back
    v = (bp.y + 0.5) / H                                                    # 0 at the tip, 1 at the root
    width = 0.14 + 0.86 * v ** 1.25
    cut = side & (r < 1.0 - width)
    teeth = side & ~cut & (r < 1.0 - width + 0.16) & (np.mod(bp.y, 4) == 0) & (v > 0.3)
    m = bp.S(True) & ~cut
    t = np.where(side, 0.8 - 1.2 * r, 0.0) + np.where(bp.outer, 0.3, -0.2) + 0.5 * (1 - v)
    bp.paint(m, col, kind, t, top=bp.T(True), top_tone=1.2, bottom=bp.T(True), bottom_tone=-1.2, edge=EDGE.get(kind, EDGE["metal"]))
    ek = edge_key or key
    ec, ekk = w.c(ek)
    edge_ = side & ~cut & (r < 1.0 - width + 0.2)
    bp.paint(edge_, ec, ekk, 1.5, edge=(0.8, 0.4, -0.8, -0.4), ao=0.5, glow=0.7 if glow else 0.0)
    bp.erase(teeth | cut | (bp.front & (width < 0.92)))


def ex_arm_blades(w, key="scale", edge_key=None, glow=False, length=13.0, width=3.5, lean=-14):
    """A mantis's scythe beside each forearm, its flat to the front: broad at the wrist, its toothed edge outwards,
    narrowing up past the elbow to a point that leans out from the shoulder."""
    X(w, "scythe", "right_arm", (-0.25, -length, -width / 2), (0.5, length, width), (-4.15 - width / 2, 9.5, 0), (0, 90, lean),
      _ex("blade"), key=key, edge_key=edge_key, glow=glow)


def p_eye(w, bp, key="gem", glow=0.8):
    """A compound eye: a glossy dome of tiny facets, a white glint at its top front."""
    col, kind = w.c(key)
    m = bp.S(True)
    fac = (np.mod(bp.sx + (bp.y.astype(int) % 2) * 2, 4) == 0) & (np.mod(bp.y, 2) == 0)
    t = np.where(fac, 0.6, -0.2) + np.where(bp.y < bp.H / 2, 0.3, -0.6) + np.where(bp.front & (bp.ax < 0), 0.3, 0)
    bp.paint(m, col, "crystal", t, top=bp.T(True), top_tone=1.0, bottom=bp.T(True), bottom_tone=-1.0, edge=(0.8, 0.4, -0.8, -0.4), glow=glow)
    gl = bp.front & (bp.y == 1) & (np.abs(bp.ax + bp.W / 4.0) < 0.6)
    bp.paint(gl, "ffffff", "glow", 2.4, edge=(0, 0, 0, 0), ao=0, glow=1.0)
    corner = (bp.front | bp.back) & ((bp.y == 0) | (bp.y == bp.H - 1)) & ((bp.lx == 0) | (bp.lx == bp.W - 1))
    corner |= bp.sides & ((bp.y == 0) | (bp.y == bp.H - 1)) & ((bp.lx == 0) | (bp.lx == bp.D - 1))
    bp.erase(corner)


def ex_compound_eyes(w, key="gem", glow=0.8, size=3.0):
    """Two great compound eyes bulging from the helm's upper front corners."""
    s = size
    X(w, "ceye", "head", (-s / 2, -s / 2, -1.0), (s, s, 2.0), (-3.75, -6.25, -4.5), (0, 24, 0), _ex("eye"), twin=True, key=key, glow=glow)


def ex_antennae(w, key="scale", length=5.0):
    """Two feelers from the brow: up and out, then sweeping back."""
    X(w, "ant1", "head", (-0.25, -length, -0.25), (0.5, length, 0.5), (-1.25, -8.75, -4.25), (-10, 0, -18), _ex("leg_seg"), twin=True, key=key)
    a = math.radians(18)
    tip = (-1.25 - length * math.sin(a), -8.75 - length * math.cos(a) * math.cos(math.radians(10)), -4.25 + length * math.sin(math.radians(10)))
    X(w, "ant2", "head", (-0.25, -length, -0.25), (0.5, length, 0.5), tip, (-62, 0, -26), _ex("leg_seg"), twin=True, key=key)


def p_wingcase(w, bp, key="scale", vein=None):
    """A folded wing case lying on the back: a long glossy leaf, a rib along its middle and a few veins off it, its
    tip rounded."""
    col, kind = w.c(key)
    m = bp.S(True)
    u = (bp.lx + 0.5) / max(1, bp.W)
    v = (bp.y + 0.5) / bp.H
    round_ = (bp.front | bp.back) & (v > 0.78) & ((u - 0.5) ** 2 * 4 + ((v - 0.78) / 0.22) ** 2 > 1.0)
    t = 0.7 * (1 - v) - 0.3 + np.where(bp.back & (u < 0.4), 0.4, 0) + np.where(bp.back & (u > 0.75), -0.4, 0)
    bp.paint(m & ~round_, col, kind, t, top=bp.T(True), top_tone=0.8, bottom=bp.T(True), bottom_tone=-1.0, edge=EDGE.get(kind, EDGE["metal"]))
    vc, vk = w.c(vein or "trim")
    rib = (bp.back | bp.front) & (np.abs(u - 0.45 - 0.1 * v) < 0.07) & (v < 0.9)
    veins = (bp.back | bp.front) & (np.abs(np.mod(bp.y + bp.lx * 0.8, 6.0) - 3.0) < 0.5) & (u > 0.5) & (v > 0.1) & (v < 0.85)
    bp.paint(rib | veins, vc, vk, 0.6, edge=(0.4, 0.2, -0.4, -0.2), ao=0.4)
    bp.erase(round_, bottom=bp.T(True))


def ex_wing_covers(w, key="scale", vein=None, length=15):
    """Two folded wing cases lying side by side down the back, from the shoulders to below the waist."""
    X(w, "wcase", "body", (-4.0, 0, 0), (4.0, length, 0.5), (0, 0.25, 3.15), (5, 0, 3), _ex("wingcase"), twin=True, key=key, vein=vein)


def ex_single_pauldron(w, **o):
    """One great pauldron on the right shoulder only, the left left bare (single parts are not mirrored)."""
    before = len(w.extras[1])
    ex_pauldrons(w, **o)
    for b in w.extras[1][before:]:
        b.single = True


PAINTERS.update(pole=p_pole, flag=p_flag, strips=p_strips, boar_snout=p_boar_snout, hoof=p_hoof, blade=p_blade, eye=p_eye,
                wingcase=p_wingcase)
EXTRAS.update(banner=ex_banner, kilt=ex_kilt, boar=ex_boar, hooves=ex_hooves, arm_blades=ex_arm_blades,
              compound_eyes=ex_compound_eyes, antennae=ex_antennae, wing_covers=ex_wing_covers, single_pauldron=ex_single_pauldron)


def head_carapace(w, bp, o):
    """An insect's head: a smooth closed shell (its eyes are extra parts), plates over the back of the head, a ridge
    down the crown, the face narrowing in a V of a second colour (face_key) to the mouthparts at the chin: two hooked
    jaws (mandibles) round a dark mouth; stripes: bands of the stripe key across the back (a wasp's)."""
    key = o.get("shell", "scale")
    col, kind = w.c(key)
    m = bp.S(True)
    back = m & ~bp.front & bp.rows(5, 16)
    st, idx = segs(bp, back, 4, 5, 0.6)
    t = form(bp, m, "metal", amp=0.8, spec=0.8) * 0.8 + st * 0.8
    bp.paint(m, col, kind, t, top=bp.T(True), top_tone=top_form(bp, "metal", cy=0.75))
    head_rim_bottom(w, bp, key)
    if o.get("stripe"):
        sc, sk = w.c(o["stripe"])
        bp.paint(back & (idx % 2 == 1), sc, sk, t, edge=EDGE.get(sk))
    face = bp.front_poly([(-8, 3), (8, 3), (8, 6), (3, 15.5), (-3, 15.5), (-8, 6)])
    fc, fk = w.c(o.get("face_key", key))
    bp.paint(face, fc, fk, form(bp, face, "metal", amp=0.6, spec=0.6) + np.where(bp.y == 3, 0.8, 0), edge=EDGE.get(fk), ao=1.3)
    bp.shade(face & bp.around(0.6) & bp.rows(4, 12), 0.9)
    void = w.c("dark")[0] if w.has("dark") else "100e16"
    mouth = bp.front_poly([(-1.5, 12.5), (1.5, 12.5), (1, 16), (-1, 16)])
    bp.paint(mouth, void, "dark", -2.0, edge=(0, 0, 0, 0), ao=0)
    if o.get("mandibles", True):
        mk, mkk = w.c(o.get("jaw_key", "trim"))
        jaw = bp.front_poly([(-4.5, 11), (-2.5, 11.5), (-1.0, 14.5), (-0.5, 16), (-2.5, 15), (-4, 13)])
        jaw |= bp.front_poly([(4.5, 11), (2.5, 11.5), (1.0, 14.5), (0.5, 16), (2.5, 15), (4, 13)])
        bp.paint(jaw, mk, mkk, np.where(bp.y < 13, 0.8, -0.2) + np.where(bp.ax < 0, 0.3, -0.2), edge=(0.9, 0.4, -1.1, -0.5), ao=1.4)
    ridge = (bp.around(1.01) | bp.around_back(1.01)) & bp.rows(0, 4)
    rc, rk = w.c(o.get("ridge_key", key))
    bp.paint(ridge, rc, rk, np.where(bp.ax < 0, 1.1, -0.3), top=np.abs(bp.tx + 0.5 - bp.W / 2) < 1.01,
             top_tone=np.where(bp.tx < bp.W / 2, 1.6, 0.3), edge=(1.0, 0.6, -1.0, -0.8))


def boot_chitin(w, bp, o):
    """A shelled shin and foot: plates down the front and outside, the under layer behind, a sole."""
    top = o.get("top", 11)
    key = o.get("shell", "scale")
    under_layer(w, bp, o.get("under", "leather"), o.get("under_key", "leather"), rows=(top, 24))
    shin = bp.rows(top, 22) & ~bp.inner
    shell_paint(w, bp, shin, key, 4, top, 0.4, o.get("stripe"))
    band(w, bp, top, top + 1, o.get("trim", key))
    boot_sole(w, bp, o.get("sole", "leather2" if w.has("leather2") else "leather"))


HEADS.update(carapace=head_carapace)
BOOTS.update(chitin=boot_chitin)


def head_cap(w, bp, o):
    """A cap over the crown, its flaps down over the ears (flaps), the face open: leather (or cloth), stitched, with a
    band round it where goggles' strap sits (band key)."""
    key = o.get("cloth", "leather")
    col, kind = w.c(key)
    rows = o.get("rows", 6)
    cap = bp.rows(0, rows)
    if o.get("flaps", True):
        cap |= bp.sides & bp.rows(rows, 13) & (np.abs(np.abs(bp.ax) - 16.0) < 4.5)
        cap |= bp.back & bp.rows(rows, 10)
    if kind in ("leather", "fur"):
        leather(w, bp, cap, key, seed=69, extra=np.where(bp.y == 0, 0.4, 0))
    else:
        cloth(w, bp, cap, key, seed=69, period=4.0)
    bp.paint(None, col, kind, top=bp.T(True), top_tone=top_form(bp, kind, cy=0.75, amp=0.7))
    th = w.pal.get("thread") or "d8c49a"
    stitches(bp, (bp.around(0.6) | bp.around_back(0.6)) & bp.rows(0, rows), th, "cloth", 2)
    stitches(bp, cap & ~ak.shrink(cap, 1) & (bp.y > 1), th, "cloth", 3)
    if o.get("band"):
        band(w, bp, rows - 2, rows, o["band"], where=bp.S(True))
    if o.get("fur_rim"):
        fur(w, bp, bp.rows(rows - 1, rows + 1) & bp.front, o["fur_rim"])


def p_lens(w, bp, key="glow", rim="trim"):
    """A goggle's eyepiece: a metal rim round a round glass lens with a glint."""
    rc, rk = w.c(rim)
    paint_box_metal(w, bp, rim)
    gc, gk = w.c(key)
    lens = bp.front & ~((bp.y == 0) | (bp.y == bp.H - 1) | (bp.lx == 0) | (bp.lx == bp.W - 1))
    bp.paint(lens, gc, "crystal", np.where((bp.y == 1) & (bp.lx == 1), 2.4, np.where(bp.y < bp.H / 2, 0.6, -0.4)),
             edge=(0, 0, 0, 0), ao=0.6, glow=0.5)
    corner = (bp.front | bp.back) & ((bp.y == 0) | (bp.y == bp.H - 1)) & ((bp.lx == 0) | (bp.lx == bp.W - 1))
    bp.erase(corner)


def ex_goggles(w, key="glow", rim="trim", y=-6.5):
    """Goggles pushed up on the brow: two round eyepieces (their strap is the cap's band)."""
    X(w, "goggle", "head", (-1.25, -1.25, -0.75), (2.5, 2.5, 1.5), (-2.0, y, -5.1), painter=_ex("lens"), twin=True, key=key, rim=rim)


def p_lid(w, bp, key="metal", trim=None):
    """A round metal lid (a pot lid for a shoulder guard): a disc seen from above, beaten and dented, a raised ring."""
    col, kind = w.c(key)
    r = np.hypot(bp.tx + 0.5 - bp.W / 2.0, bp.ty + 0.5 - bp.D / 2.0) / (bp.W / 2.0)
    disc = r <= 1.0
    dents = ak.hash01((bp.tx // 2).astype(int), (bp.ty // 2).astype(int), 73) > 0.8
    tt = 0.9 - 0.9 * r + np.where((bp.tx < bp.W / 2) & (bp.ty > bp.D / 2), 0.5, 0) + np.where(np.abs(r - 0.62) < 0.08, -1.0, 0)
    tt = tt + np.where(np.abs(r - 0.55) < 0.07, 0.9, 0) + np.where(dents, -0.6, 0)
    side = (np.abs(bp.lx + 0.5 - bp.fw / 2.0) < bp.fw * 0.36)
    bp.paint(side, col, kind, np.where(bp.ax < 0, 0.4, -0.6), top=disc, top_tone=tt, bottom=disc, bottom_tone=-1.6,
             edge=EDGE.get(kind, EDGE["metal"]))
    if trim:
        tc, tk = w.c(trim)
        bp.paint(None, tc, tk, top=disc & (r > 0.86), top_tone=np.where(bp.tx < bp.W / 2, 1.0, -0.2), edge=(0, 0, 0, 0))


def ex_pot_lid(w, key="metal", trim=None, knob="trim"):
    """A pot lid tied on as a guard for the right shoulder only, its knob still on."""
    X(w, "potlid", "right_arm", (-3.0, -0.5, -3.0), (6, 1, 6), (-4.6, 0.5, -0.3), (35, 0, -88), _ex("lid"), single=True, key=key, trim=trim)
    X(w, "lidknob", "right_arm", (-0.75, -1.5, -0.75), (1.5, 1, 1.5), (-4.6, 0.5, -0.3), (35, 0, -88), _ex("metal"), single=True, key=knob)


def ex_arm_membrane(w, key="leather", bone="bone", length=11, width=4.5):
    """A bat's wing skin hanging from the back of each arm, from the shoulder to the wrist, its trailing edge
    scalloped."""
    X(w, "membrane", "right_arm", (-0.25, 0, 0), (0.5, length, width), (-3.9, -2.0, 2.6), (0, -62, 0), _ex("feathers"), key=key,
      key2=bone, membrane=True)


def p_snake_head(w, bp, key="scale", belly="bone", eye="glow", pattern=None, snout=True):
    """A great snake's head worn over the brow: scales over the top with a chain of dark diamonds (pattern key) down
    it, pale belly scales along the jaw and underneath, slit eyes glowing at its sides, nostrils at the front, the
    mouth line along the jaw."""
    col, kind = w.c(key)
    bc, bk = w.c(belly)
    m = bp.S(True)
    jaw = bp.rows(int(bp.H * 0.6), bp.H) & ~bp.back
    t = ak.scale_tone(bp.H, bp.SW, 3) * 0.8 + np.where(bp.ax < 0, 0.4, -0.3) + np.where(bp.y == 0, 0.6, 0)
    tt = ak.scale_tone(bp.D, bp.W, 3) * 0.7 + np.where(bp.tx < bp.W / 2, 0.5, -0.1) + np.where(bp.ty > bp.D * 0.75, 0.3, 0)
    bp.paint(m & ~jaw, col, kind, t, top=bp.T(True), top_tone=tt, edge=EDGE.get(kind, EDGE["scale"]))
    bp.paint(jaw, bc, bk, np.where(np.mod(bp.sx, 2) == 0, 0.4, -0.2) - 0.2, edge=(0.6, 0.3, -1.0, -0.4), ao=1.2)
    bp.paint(None, bc, bk, bottom=bp.T(True), bottom_tone=np.where(np.mod(bp.ty, 2) == 0, 0.3, -0.5) - 0.6, edge=(0, 0, 0, 0))
    bp.shade(jaw & (bp.y == int(bp.H * 0.6)), -1.6)
    if pattern:
        pc, pk = w.c(pattern)
        dia = (np.abs(bp.tx + 0.5 - bp.W / 2.0) + np.abs(np.mod(bp.ty, 6.0) - 3.0)) < 2.6
        bp.paint(None, pc, pk, top=dia & (bp.ty < bp.D - 3), top_tone=-0.2, edge=(0, 0, 0, 0))
    if snout:
        nos = bp.front & (bp.y == 1) & (np.abs(np.abs(bp.ax) - 1.5) < 0.6)
        bp.paint(nos, "0c0a08", "dark", -1.6, edge=(0, 0, 0, 0), ao=0)


def ex_snake_head(w, key="scale", belly="bone", eye="glow", fang="bone", pattern=None):
    """A snake's head over the brow like a hood's peak, the wearer's face in its jaws: the broad skull over the crown,
    the snout lower and narrower over the brow, glowing eyes bulging at the sides, two long fangs hanging in front."""
    X(w, "snakeskull", "head", (-4.0, 0, -4.5), (8, 3.0, 7.0), (0, -11.25, 1.5), (6, 0, 0), _ex("snake_head"), key=key, belly=belly,
      eye=eye, pattern=pattern, snout=False)
    X(w, "snakesnout", "head", (-2.75, 0, -5.5), (5.5, 2.5, 5.5), (0, -10.6, -2.6), (14, 0, 0), _ex("snake_head"), key=key, belly=belly,
      eye=eye, pattern=pattern)
    X(w, "snakeeye", "head", (-0.75, -0.75, -0.75), (1.5, 1.5, 1.5), (-4.0, -10.4, -2.2), painter=_ex("eye"), twin=True, key=eye, glow=1.0)
    X(w, "fang", "head", (-0.25, 0, -0.25), (0.5, 2.5, 0.5), (-1.6, -8.3, -7.4), (-8, 0, 0), _ex("horn"), twin=True, key=fang, tip=True)


def body_scalecoat(w, bp, o):
    """A coat of small scales (a snake's skin): scales all round, a belly of broad pale plates down the front, a
    dark diamond pattern down the back (diamonds key), a sash at the waist."""
    under_layer(w, bp, o.get("under", "cloth"), o.get("under_key"))
    key = o.get("scale_key", "scale")
    scales(w, bp, bp.S(True), key, size=o.get("size", 3))
    body_top(w, bp, key, 0.5)
    if o.get("diamonds"):
        dc, dk = w.c(o["diamonds"])
        dm = (bp.back & ((np.abs(bp.bx) + np.abs(np.mod(bp.y + 2, 8.0) - 4.0)) < 3.6)) | \
             (bp.sides & ((np.abs(np.abs(bp.ax) - 12.0) + np.abs(np.mod(bp.y + 6, 8.0) - 4.0)) < 2.6))
        bp.paint(dm, dc, dk, ak.scale_tone(bp.H, bp.SW, 3) * 0.6, edge=(0, 0, 0, 0), ao=0.4)
    belly = bp.front & bp.around(o.get("belly_w", 4.5)) & bp.rows(1, 24)
    shell_paint(w, bp, belly, o.get("belly_key", "bone"), 2, 1, 0.5)
    sy = o.get("sash_y", 15)
    sk = o.get("sash_key", "cloth2" if w.has("cloth2") else "leather")
    sc, skk = w.c(sk, "cloth")
    bp.paint(bp.rows(sy, sy + 3), sc, skk, np.where(bp.y == sy, 0.8, np.where(bp.y == sy + 2, -0.8, 0)) +
             ak.cloth_folds(bp.H, bp.SW, 5, 3, 0.4, 0.6), edge=(0.9, 0.4, -1.1, -0.5), ao=1.2)
    knot = bp.front_poly([(4, sy - 0.5), (7, sy - 0.5), (6.5, sy + 7), (5.5, sy + 8), (4.5, sy + 7)])
    bp.paint(knot, sc, skk, np.where(bp.y > sy + 3, -0.4, 0.6), edge=(0.9, 0.5, -1.1, -0.6), ao=1.3)
    col, kind = w.c(o.get("collar_key", key))
    bp.paint(bp.rows(0, 2), col, kind, np.where(bp.y == 0, 1.2, -0.6), edge=EDGE.get(kind))


def arm_scalecoat(w, bp, o):
    """A scaled sleeve to the elbow, the forearm bound in wraps (wraps key) or a scale bracer."""
    key = o.get("scale_key", "scale")
    under_layer(w, bp, o.get("under", "cloth"), o.get("under_key"))
    scales(w, bp, bp.rows(0, 13), key, size=o.get("size", 3))
    arm_top(w, bp, key, 0.6)
    if o.get("wraps"):
        wc, wk = w.c(o["wraps"], "cloth")
        wr = bp.rows(13, 22)
        bp.paint(wr, wc, wk, np.where(((bp.sx + bp.y.astype(int)) % 4) == 0, 0.8, np.where(((bp.sx + bp.y.astype(int)) % 4) == 3, -0.8, 0)),
                 edge=(0.6, 0.3, -1.0, -0.4), ao=1.0)
    else:
        shell_paint(w, bp, bp.rows(13, 22) & ~bp.inner, key, 3, 13, -0.5)
    band(w, bp, 22, 24, o.get("cuff_key", key))


def ex_ice_claws(w, key="crystal", length=4.0):
    """Three long ice blades from each hand's knuckles."""
    for i, x in enumerate((-2.4, -1.1, 0.2)):
        X(w, "iclaw%d" % i, "right_arm", (-0.3, 0, -0.3), (0.6, length, 0.6), (x, 9.6, -1.6), (-22, 0, 0), _ex("crystal"), key=key)


BODIES.update(scalecoat=body_scalecoat)
ARMS.update(scalecoat=arm_scalecoat)
WAISTS.update(scalecoat=waist_leather)
HEADS.update(cap=head_cap)
PAINTERS.update(lens=p_lens, lid=p_lid, snake_head=p_snake_head)
EXTRAS.update(goggles=ex_goggles, pot_lid=ex_pot_lid, arm_membrane=ex_arm_membrane, snake_head=ex_snake_head, ice_claws=ex_ice_claws)


def chain(w, name, part, start, links, painter, yaw=0.0, **opts):
    """A chain of boxes, each standing up (-y) from the end of the one before and leaning back by its own angle
    (degrees about x), the whole chain turned yaw degrees about y: a drooping hood's tail, a tail, a lure's stalk.
    links: [(width, length, angle)]."""
    p = start
    sy, cy = math.sin(math.radians(yaw)), math.cos(math.radians(yaw))
    for k, (wd, ln, ang) in enumerate(links):
        X(w, "%s%d" % (name, k + 1), part, (-wd / 2.0, -ln, -wd / 2.0), (wd, ln, wd), p, (ang, yaw, 0), painter, **opts)
        r = math.radians(ang)
        p = (p[0] - ln * math.sin(r) * sy, p[1] - ln * math.cos(r), p[2] - ln * math.sin(r) * cy)
    return p


def ex_tail(w, key="leather", tip="trim", yaw=0.0):
    """An imp's tail from the small of the back: out and down, then curling up (yaw: swung off to one side), ending
    in a spade."""
    end = chain(w, "tail", "body", (0, 11.0, 2.6), [(2.0, 4.0, -125), (1.5, 4.0, -80), (1.25, 3.5, -40), (1.0, 2.5, -10)], _ex("leg_seg"),
                yaw=yaw, key=key)
    X(w, "tailtip", "body", (-2.0, -3.5, -0.25), (4, 3.5, 0.5), end, (10, yaw, 0), _ex("spade"), key=tip)


def p_spade(w, bp, key="trim"):
    """A spade-shaped barb (a tail's tip): a pointed heart cut from a flat box."""
    col, kind = w.c(key)
    u = (bp.lx + 0.5) / max(1, bp.W) - 0.5
    v = (bp.y + 0.5) / bp.H
    keep = (bp.front | bp.back) & (np.abs(u) * 2 <= np.clip(1.0 - v, 0, 1) * 1.6) & ~((v > 0.75) & (np.abs(u) > 0.12))
    m = bp.S(True)
    bp.paint(m, col, kind, np.where(u < 0, 0.7, -0.3) + 0.6 * (1 - v), edge=EDGE.get(kind, EDGE["metal"]))
    bp.erase(((bp.front | bp.back) & ~keep) | (bp.sides & (bp.y < bp.H * 0.4)), top=bp.T(True))


def p_bell(w, bp, key="crystal", glow_key="glow", hem=True):
    """A jellyfish's bell: dark glass lit from inside, glowing canals running down it and out from the crown over the
    top, four glowing horseshoes seen through the crown, a row of lights round its frilled rim; hollow underneath."""
    col, kind = w.c(key)
    gc, gk = w.c(glow_key)
    m = bp.S(True)
    v = (bp.y + 0.5) / bp.H
    t = 0.5 - 0.9 * v + np.where(bp.ax < 0, 0.3, -0.1) + np.where(np.mod(bp.sx, 2) == 0, 0.15, -0.15)
    u = (bp.tx + 0.5) / bp.W - 0.5
    ww = (bp.ty + 0.5) / bp.D - 0.5
    rr = np.hypot(u, ww)
    tt = 0.9 - 1.4 * rr + np.where((u < 0) & (ww > 0), 0.3, 0)
    bp.paint(m, col, kind, t, top=bp.T(True), top_tone=tt, edge=(1.2, 0.6, -0.8, -0.4), glow=0.2)
    canals = (np.mod(bp.sx, 4) == 1) & bp.rows(0, bp.H - 1)
    bp.paint(canals, gc, "glow", 0.6 - 0.6 * v, edge=(0, 0, 0, 0), ao=0, glow=0.7)
    ang = np.arctan2(ww, u)
    spokes = (np.abs(np.mod(ang * 8 / np.pi, 2.0) - 1) < 0.2) & (rr > 0.3)
    shoes = (np.abs(rr - 0.2) < 0.05) & (np.mod(ang * 2 / np.pi + 0.25, 1.0) < 0.75)
    bp.paint(None, gc, "glow", top=spokes | shoes, top_tone=np.where(shoes, 1.4, 0.8), edge=(0, 0, 0, 0), glow=0.9)
    if hem:
        lights = bp.rows(bp.H - 2, bp.H - 1) & (np.mod(bp.sx, 3) == 0)
        bp.paint(lights, gc, "glow", 1.6, edge=(0, 0, 0, 0), ao=0, glow=1.0)
        bp.erase(bp.rows(bp.H - 1, bp.H) & (np.mod(bp.sx, 2) == 0))
    inner = (bp.tx >= 1) & (bp.tx < bp.W - 1) & (bp.ty >= 1) & (bp.ty < bp.D - 1)
    bp.erase(bottom=inner)


def ex_bell(w, key="crystal", glow_key="glow"):
    """A great glowing bell over the head like a jellyfish's, its rim at the brow, a smaller dome on its crown, beaded
    stinging threads hanging from its rim down the sides and back of the head."""
    X(w, "bell", "head", (-5.75, -4.5, -5.75), (11.5, 4.5, 11.5), (0, -8.25, 0), painter=_ex("bell"), key=key, glow_key=glow_key)
    X(w, "bellcap", "head", (-4.0, -2.0, -4.0), (8, 2, 8), (0, -12.75, 0), painter=_ex("bell"), key=key, glow_key=glow_key, hem=False)
    for k, (x, z, ln, rx, rz) in enumerate(((-5.25, -3.0, 6, 0, 6), (-5.25, 0.5, 9, 6, 8), (-5.25, 3.5, 7, 10, 4), (-2.5, 5.25, 10, 12, 0),
                                            (0.5, 5.25, 8, 14, 0))):
        X(w, "bellthread%d" % k, "head", (-0.25, 0, -0.25), (0.5, ln, 0.5), (x, -8.5, z), (rx, 0, rz), _ex("thread"), twin=x != 0.5,
          key=glow_key)


def p_thread(w, bp, key="glow"):
    """A glowing thread: light beads along it."""
    col, kind = w.c(key)
    t = np.where(np.mod(bp.y, 4) == 0, 1.4, 0.2)
    bp.paint(bp.S(True), col, "glow", t, top=bp.T(True), top_tone=0.8, bottom=bp.T(True), bottom_tone=0.8, edge=(0, 0, 0, 0), ao=0, glow=1.0)


def ex_tendrils(w, key="glow"):
    """Stinging threads trailing from the shoulders and down the back, to the knees."""
    for k, (x, z, ln, rx, rz) in enumerate(((-4.6, 2.0, 15, 6, 4), (-2.4, 3.3, 18, 9, 2), (0.2, 3.4, 20, 7, 0), (2.6, 3.3, 17, 10, -3),
                                            (4.6, 2.2, 14, 5, -5))):
        X(w, "tendril%d" % k, "body", (-0.25, 0, -0.25), (0.5, ln, 0.5), (x, -0.5, z), (rx, 0, rz), _ex("thread"), key=key)


def ex_liripipe(w, key="cloth", length=1.0):
    """A hood's long tail: from the crown it droops back over the head and falls down the back."""
    L = length
    chain(w, "liri", "head", (0, -8.75, 1.5), [(5.5, 3.0 * L, -40), (4.0, 3.5 * L, -95), (3.0, 4.5 * L, -150), (2.0, 4.0 * L, -172)],
          _ex("cloth"), key=key, hem=False, fold=3.0)


def p_tatters(w, bp, key="cloth", glow_key=None):
    """A long torn sleeve or shroud: cloth falling in folds, ripped into long ragged tails at its end, a few holes."""
    p_cloth_box(w, bp, key, None, None, None, 3.0, hem=False)
    deep = bp.H * 0.55
    cut = (bp.y > bp.H - deep) & (np.abs(np.mod(bp.sx + 0.5, 4.0) - 2.0) < (bp.y - (bp.H - deep)) / deep * 2.2)
    holes = (ak.hash01(bp.sx // 2, (bp.y // 2).astype(int), 91) > 0.93) & bp.rows(2, bp.H - 3)
    bp.erase(cut | holes, bottom=bp.T(True))
    if glow_key and w.has(glow_key):
        glow_line(w, bp, (bp.y == bp.H - deep) & (np.mod(bp.sx, 3) == 0), glow_key, 0.5)


def ex_tatters(w, key="cloth", glow_key=None, length=9):
    """Long torn sleeves hanging from the forearms past the hands."""
    X(w, "tatter", "right_arm", (-2.5, 0, -0.25), (5, length, 0.5), (-1.0, 3.5, 2.7), (10, 0, 0), _ex("tatters"), key=key, glow_key=glow_key)


def p_fin(w, bp, key="scale", spine="bone", glow=False):
    """A fish's fin on a thin box (its big faces are the box's sides): a webbed membrane between bony rays, the free
    edge scalloped between the rays' tips."""
    col, kind = w.c(key)
    D, H = max(1, bp.D), bp.H
    side = bp.outer | bp.inner
    r = np.where(bp.outer, 1.0 - (bp.lx + 0.5) / D, (bp.lx + 0.5) / D)
    v = (bp.y + 0.5) / H
    ray = np.mod(r * D, 3.0) < 1.0
    edge = 0.12 + 0.3 * np.abs(np.mod(r * D, 3.0) - 1.5) / 1.5
    cut = side & (v < edge) & ~ray
    m = bp.S(True) & ~cut
    t = 0.5 * v - 0.2 + np.where(ray, 0.6, -0.3)
    bp.paint(m, col, kind, t, top=bp.T(True), top_tone=0.6, bottom=bp.T(True), bottom_tone=-1.0, edge=(0.8, 0.4, -0.8, -0.4),
             glow=0.3 if glow else 0.0)
    sc, sk = w.c(spine)
    bp.paint(side & ray & ~cut, sc, sk, 0.8 - 0.6 * v, edge=(0.4, 0.2, -0.4, -0.2), ao=0.4)
    bp.erase(cut, top=bp.T(True))


def ex_fin_crest(w, key="scale", spine="bone", tall=4.0):
    """A fish's fin standing along the crown of the helm, from the brow to the nape."""
    X(w, "fincrest", "head", (-0.25, -tall, -5.0), (0.5, tall, 10), (0, -8.75, 0), (6, 0, 0), _ex("fin"), key=key, spine=spine)


def ex_arm_fins(w, key="scale", spine="bone"):
    """A fin along the outside of each forearm, sweeping back."""
    X(w, "armfin", "right_arm", (-0.25, -4.0, 0), (0.5, 4.0, 4.0), (-4.2, 8.5, -0.5), (35, 0, 0), _ex("fin"), key=key, spine=spine)


def ex_calf_fins(w, key="scale", spine="bone"):
    X(w, "calffin", "right_leg", (-0.25, -3.5, 0), (0.5, 3.5, 3.5), (-3.0, 7.5, 0.0), (35, 0, 0), _ex("fin"), slot="feet", key=key, spine=spine)


def ex_lure(w, key="leather", bulb="glow"):
    """An angler's lure: a stalk rising from the crown and arching forward, a glowing bulb hanging before the brow."""
    end = chain(w, "lure", "head", (0, -8.75, -2.0), [(0.5, 2.5, 25), (0.5, 3.0, 78), (0.5, 2.5, 150)], _ex("leg_seg"), key=key)
    X(w, "lurebulb", "head", (-1.0, -0.5, -1.0), (2.0, 2.0, 2.0), end, painter=_ex("eye"), key=bulb, glow=1.0)


def top_cut_columns(bp, keep_top):
    """The columns of the side strip whose top edge meets a cut-away pixel of the top face, so a box whose top is cut
    to an outline (a rounded shell) can drop the side faces under the cut too."""
    D, W = max(1, bp.D), max(1, bp.W)
    lx = bp.lx
    tx = np.select([bp.front, bp.back, bp.outer], [lx, W - 1 - lx, np.zeros_like(lx)], W - 1)
    ty = np.select([bp.front, bp.back, bp.outer], [np.full_like(lx, D - 1), np.zeros_like(lx), lx], D - 1 - lx)
    return ~keep_top[np.clip(ty, 0, D - 1), np.clip(tx, 0, W - 1)]


def p_shell(w, bp, key="bone", rib=None):
    """A scallop shell (a pauldron): ribs fanning out from its hinge by the neck across the top and down its sides,
    growth lines across them, the outer corners rounded off and the rim scalloped where the ribs end."""
    col, kind = w.c(key)
    W, D = max(1, bp.W), max(1, bp.D)
    # top face: tx grows towards +x (the hinge, by the neck), ty from the back (0) to the front (D - 1)
    hx = (W - 0.5 - bp.tx) / W
    hz = ((bp.ty + 0.5) / D - 0.5) * D / W
    ang = np.arctan2(hz, hx + 0.08)
    rr = np.hypot(hx, hz)
    ray = np.mod(ang * 8 / np.pi + 0.5, 1.0)
    keep_top = rr <= 0.98 + 0.07 * np.cos(ray * 2 * np.pi)
    tt = np.where(ray < 0.5, 0.9, -0.4) + 0.5 * (1 - rr) + np.where(np.mod(rr * W, 3.0) < 0.8, -0.35, 0)
    ribs = np.mod(bp.sx, 3)
    t = np.where(ribs == 0, 0.9, np.where(ribs == 1, 0.2, -0.6)) + np.interp((bp.y + 0.5) / bp.H, [0, 1], [0.4, -0.5])
    bp.paint(bp.S(True), col, kind, t, top=bp.T(True), top_tone=tt, bottom=bp.T(True), bottom_tone=-1.6, edge=EDGE.get(kind, EDGE["bone"]))
    if rib:
        rc, rk = w.c(rib)
        bp.paint(bp.rows(0, bp.H - 1) & (ribs == 0) & ~bp.inner, rc, rk, 0.7, top=keep_top & (ray < 0.28), top_tone=0.9,
                 edge=(0, 0, 0, 0), ao=0.3)
    cut = top_cut_columns(bp, keep_top) | (bp.rows(bp.H - 1, bp.H) & (ribs == 2))
    bp.erase(cut, top=~keep_top, bottom=~keep_top)


def ex_shell_pauldrons(w, key="bone", rib=None, size=1.0, tilt=-22):
    """A great scallop shell on each shoulder, its hinge by the neck, sloping down over the arm."""
    s = size
    sz = (round(7.0 * s * 2) / 2, round(2.5 * s * 2) / 2, round(8.0 * s * 2) / 2)
    X(w, "pauldron", "right_arm", (1.75 - sz[0], -sz[1] - 1.0, -sz[2] / 2), sz, (0, -2, 0), (0, 0, tilt), _ex("shell"), key=key, rib=rib)


def p_rock_shell(w, bp, key="stone", spike=None, hollow=False, rim=False):
    """A crab's rocky shell: knobbly stone, domed on top, a dark rim, a row of spines along its front edge (rim: the
    shell's lower rim is the edge that shows, so the spines hang from the bottom of its front instead)."""
    col, kind = w.c(key)
    m = bp.S(True)
    knobs = ak.hash01(bp.sx // 2, (bp.y // 2).astype(int), 97)
    t = form(bp, m, kind, amp=0.6, spec=0) + np.where(knobs > 0.75, 0.6, np.where(knobs < 0.2, -0.5, 0)) + np.where(bp.y == bp.H - 1, -0.9, 0)
    tk = ak.hash01((bp.tx // 2).astype(int), (bp.ty // 2).astype(int), 99)
    tt = top_form(bp, kind, amp=0.9, cy=0.6) + np.where(tk > 0.75, 0.5, np.where(tk < 0.2, -0.5, 0))
    bp.paint(m, col, kind, t, top=bp.T(True), top_tone=tt, bottom=bp.T(True), bottom_tone=-2.0, edge=EDGE.get(kind, EDGE["stone"]))
    if spike:
        sc, sk = w.c(spike)
        if rim:
            sp = (bp.front | bp.sides) & (bp.y >= bp.H - 2)
            bp.paint(sp, sc, sk, np.where(bp.y == bp.H - 2, 1.0, 0.2), edge=(0.6, 0.3, -0.8, -0.4), ao=1.0)
            bp.erase(sp & (bp.y == bp.H - 1) & (np.mod(bp.lx, 3) != 1))
        else:
            sp = bp.front & (bp.y < 2) & (np.mod(bp.lx, 3) == 1)
            bp.paint(sp, sc, sk, 1.2, edge=(0.6, 0.3, -0.8, -0.4), ao=1.0)
            bp.paint(None, sc, sk, top=(bp.ty > bp.D - 2) & (np.mod(bp.tx, 3) == 1), top_tone=1.4, edge=(0, 0, 0, 0))
    if hollow:
        inner = (bp.tx >= 1) & (bp.tx < bp.W - 1) & (bp.ty >= 1) & (bp.ty < bp.D - 1)
        bp.erase(bottom=inner)


def ex_crab_shell(w, key="stone", spike="trim", crystal=None):
    """A crab's shell worn as a domed helm: it swallows the top of the head down to the brow and overhangs the sides,
    spines along its rim, a smaller dome on its crown and (crystal) shards of crystal growing out of it."""
    X(w, "crabshell", "head", (-6.5, -4.0, -6.75), (13, 4.0, 12.5), (0, -6.0, 0.25), (4, 0, 0), _ex("rock_shell"), key=key, spike=spike,
      hollow=True, rim=True)
    X(w, "crabdome", "head", (-5.0, -1.5, -5.0), (10, 1.5, 9.5), (0, -10.0, 0.5), (4, 0, 0), _ex("rock_shell"), key=key)
    if crystal:
        X(w, "crabcry", "head", (-1.0, -3.5, -1.0), (2.0, 3.5, 2.0), (-2.5, -11.25, 2.0), (-14, 0, -16), _ex("crystal"), key=crystal)
        X(w, "crabcry2", "head", (-0.75, -2.5, -0.75), (1.5, 2.5, 1.5), (2.75, -11.0, 2.75), (-20, 0, 22), _ex("crystal"), key=crystal)


def ex_eye_stalks(w, key="stone", eye="glow"):
    """A crab's eyes on stalks rising from the front of the shell."""
    X(w, "stalk", "head", (-0.5, -3.0, -0.5), (1.0, 3.0, 1.0), (-2.5, -9.5, -5.75), (-14, 0, -10), _ex("leg_seg"), twin=True, key=key)
    X(w, "stalkeye", "head", (-1.0, -1.8, -1.0), (2.0, 2.0, 2.0), (-3.0, -12.2, -6.5), painter=_ex("eye"), twin=True, key=eye, glow=0.8)


def p_claw(w, bp, key="stone", tooth="bone", tip="dark", teeth_on="back", palm=False):
    """A crab's claw, glossy shell knobbed along the top: the palm (palm True: a bulging box, hollow underneath where
    the arm goes in) or a finger (teeth along its inner edge, teeth_on: the face looking at the other finger, its tip
    dark)."""
    col, kind = w.c(key)
    m = bp.S(True)
    v = (bp.y + 0.5) / bp.H
    knobs = ak.hash01(bp.sx // 2, (bp.y // 2).astype(int), 113) > 0.8
    t = form(bp, m, "scale", amp=0.7, spec=0.45) + np.where(knobs, 0.5, 0) + np.where(bp.ax < 0, 0.3, -0.2)
    bp.paint(m, col, kind, t, top=bp.T(True), top_tone=top_form(bp, "scale", amp=0.8), bottom=bp.T(True), bottom_tone=-1.6,
             edge=(1.2, 0.5, -1.2, -0.6))
    if palm:
        inner = (bp.tx >= 1) & (bp.tx < bp.W - 1) & (bp.ty >= 1) & (bp.ty < bp.D - 1)
        bp.erase(bottom=inner, top=inner)
        return
    tc, tk = w.c(tooth)
    face = bp.back if teeth_on == "back" else bp.front
    teeth = face & (np.mod(bp.y, 3) == 1) & (v > 0.15) & (v < 0.85) & (np.mod(bp.lx, 2) == 0)
    bp.paint(teeth, tc, tk, 1.0, edge=(0.4, 0.2, -0.6, -0.3), ao=0.8)
    dc, dk = w.c(tip)
    bp.paint(bp.rows(int(bp.H * 0.8), bp.H), dc, dk, np.where(bp.ax < 0, 0.4, -0.3), bottom=bp.T(True), bottom_tone=0.2, edge=(0.6, 0.3, -0.8, -0.4))


def ex_claw(w, key="stone", tooth="bone", tip="dark", spike="trim"):
    """One giant crab claw over the right forearm and hand (the left arm stays free): a bulging palm swallowing the
    forearm, a thick fixed finger reaching down and forward past the knee and a hinged one behind it, open."""
    X(w, "clawpalm", "right_arm", (-5.0, 3.0, -4.0), (8.0, 8.0, 8.0), painter=_ex("claw"), single=True, key=key, tooth=tooth, tip=tip,
      palm=True)
    X(w, "clawfix", "right_arm", (-1.75, 0, -1.75), (3.5, 9.0, 3.5), (-1.0, 10.0, -1.75), (-24, 0, 4), _ex("claw"), single=True, key=key,
      tooth=tooth, tip=tip, teeth_on="back")
    X(w, "clawmov", "right_arm", (-1.25, 0, -1.25), (2.5, 7.5, 2.5), (-1.0, 9.5, 2.25), (30, 0, 4), _ex("claw"), single=True, key=key,
      tooth=tooth, tip=tip, teeth_on="front")
    for k, z in enumerate((-2.5, 0.0, 2.5)):
        X(w, "clawknob%d" % k, "right_arm", (-0.5, -1.25, -0.5), (1.0, 1.25, 1.0), (-5.0, 4.0 + k * 0.6, z), (0, 0, 70), _ex("spike"),
          single=True, key=spike)


def ex_back_shell(w, key="stone", spike="trim"):
    """A great rock shell on the back, spined along its top."""
    X(w, "backshell", "body", (-5.25, 0, 0), (10.5, 11.5, 2.5), (0, 0.0, 3.0), (5, 0, 0), _ex("rock_shell"), key=key, spike=spike)


def ex_bear(w, fur_key="fur", tooth="bone", inner="leather"):
    """A great bear's head worn as a helm: a broad snout over the brow, small round ears."""
    X(w, "snout", "head", (-3.0, 0, -4.5), (6, 3.5, 4.5), (0, -9.5, -4.25), (10, 0, 0), _ex("snout"), fur_key=fur_key, tooth=tooth)
    X(w, "ear", "head", (-1.5, -2.5, -0.75), (3, 2.5, 1.5), (-3.75, -8.75, 0.5), (-5, 0, -15), _ex("ear"), twin=True, fur_key=fur_key,
      inner=inner)


def p_slab(w, bp, key="stone", glow_key="glow", rune="rune"):
    """A standing slab of rune-cut stone: rough blocks, a glowing rune carved on its outer face, cracks."""
    col, kind = w.c(key)
    m = bp.S(True)
    t = form(bp, m, kind, amp=0.6, spec=0) + material_tone(w, bp, m, kind)
    bp.paint(m, col, kind, t, top=bp.T(True), top_tone=0.9, bottom=bp.T(True), bottom_tone=-1.6, edge=EDGE.get(kind, EDGE["stone"]))
    if glow_key and w.has(glow_key):
        gc, gk = w.c(glow_key)
        stamp(bp, rune, -bp.W / 2.0 - bp.D / 2.0, bp.H // 3, gc, "glow", 1.0, 1.0, 2, "front")
        cr = ak.cracks(m & bp.outer, 7, n=2, length=6)
        glow_line(w, bp, cr, glow_key, 0.8)


def ex_slabs(w, key="stone", glow_key="glow"):
    """Two monoliths of rune-cut stone standing beside the head, rising above it."""
    X(w, "slab", "head", (-1.25, -12.0, -2.5), (2.5, 12.0, 5), (-5.75, -0.5, 0.5), (0, 0, -6), _ex("slab"), twin=True, key=key,
      glow_key=glow_key)


def p_hat_crown(w, bp, key="cloth", trim="trim", buckle_key="metal"):
    """A tall hat's crown: felt, a band round its foot with a square buckle at the front."""
    p_cloth_box(w, bp, key, None, None, None, 3.0, hem=False)
    band(w, bp, bp.H - 3, bp.H - 1, trim)
    bc, bk = w.c(buckle_key)
    outer = bp.front & bp.around(2.0) & bp.rows(bp.H - 4, bp.H)
    hole = bp.front & bp.around(0.9) & bp.rows(bp.H - 3, bp.H - 1)
    bp.paint(outer & ~hole, bc, bk, np.where(bp.y == bp.H - 4, 1.2, 0.2), edge=(0.8, 0.4, -1.0, -0.6), ao=1.3)


def ex_pilgrim_hat(w, key="cloth", trim="trim", buckle="metal", width=3.0):
    """A wide-brimmed pilgrim's hat with a tall crown and a buckled band."""
    ex_brim(w, key=key, trim=None, width=width, y=-8.25)
    X(w, "hatcrown", "head", (-4.0, -4.5, -4.0), (8, 4.5, 8), (0, -8.25, 0), painter=_ex("hat_crown"), key=key, trim=trim, buckle_key=buckle)


def p_lantern(w, bp, key="metal", glow_key="glow"):
    """A lantern: an iron frame round glowing panes, a cap and a ring on top."""
    col, kind = w.c(key)
    gc, gk = w.c(glow_key)
    m = bp.S(True)
    frame = (bp.lx == 0) | (bp.lx == bp.fw - 1) | (bp.y < 2) | (bp.y >= bp.H - 2)
    bp.paint(m & frame, col, kind, np.where(bp.y < 2, 0.8, -0.2), top=bp.T(True), top_tone=0.6, bottom=bp.T(True), bottom_tone=-1.2,
             edge=EDGE.get(kind, EDGE["metal"]))
    pane = m & ~frame
    bp.paint(pane, gc, "glow", np.where(np.mod(bp.y, 3) == 0, 1.4, 0.8), edge=(0, 0, 0, 0), ao=0, glow=1.0)


def ex_lantern(w, key="metal", glow_key="glow"):
    """A lantern hanging from the belt at the right hip."""
    X(w, "lantern", "body", (-1.25, 0, -1.25), (2.5, 3.5, 2.5), (-3.6, 10.25, -3.6), (0, 20, 0), _ex("lantern"), key=key, glow_key=glow_key)
    X(w, "lanternring", "body", (-0.5, -1.0, -0.25), (1.0, 1.0, 0.5), (-3.6, 10.25, -3.6), (0, 20, 0), _ex("metal"), key=key)


def p_petal(w, bp, key="cloth", tip=None, vein=None):
    """A flower's petal on a flat box (its big faces front and back): pointed at its tip (the top), its base deep in
    colour, a vein up its middle."""
    col, kind = w.c(key)
    u = (bp.lx + 0.5) / max(1, bp.W) - 0.5
    v = (bp.y + 0.5) / bp.H
    width = 0.5 * np.sin(np.pi * np.clip(v, 0, 1) ** 0.8) + 0.08
    keep = np.abs(u) <= width
    m = bp.S(True)
    t = 0.8 - 1.4 * v + np.where(u < 0, 0.3, -0.1)
    bp.paint(m, col, kind, t, edge=(0.6, 0.3, -0.8, -0.4))
    if tip:
        tc, tk = w.c(tip)
        bp.paint((bp.front | bp.back) & (v < 0.35) & keep, tc, tk, 0.6 - v, edge=(0, 0, 0, 0), ao=0.3)
    if vein:
        vc, vk = w.c(vein)
        bp.paint((bp.front | bp.back) & (np.abs(u) < 0.08) & (v > 0.2), vc, vk, 0.2, edge=(0, 0, 0, 0), ao=0.3)
    bp.erase(((bp.front | bp.back) & ~keep) | (bp.sides & (v < 0.3)), top=bp.T(True))


def ex_bloom(w, key="cloth", tip=None, heart="glow", n=7, size=1.0):
    """A great flower opening behind the head: petals in a ring round a glowing heart."""
    s = size
    c = (0, -4.5, 5.6)
    for k in range(n):
        a = k * 360.0 / n
        X(w, "petal%d" % k, "head", (-1.5 * s, -6.5 * s, -0.25), (3 * s, 5 * s, 0.5), c, (0, 0, a), _ex("petal"), key=key, tip=tip,
          vein=heart)
    X(w, "bloomheart", "head", (-1.5, -1.5, -0.5), (3, 3, 1), c, painter=_ex("eye"), key=heart, glow=0.8)


def p_leaf(w, bp, key="cloth", vein=None):
    """A broad leaf lying over the shoulder: its top face cut to a leaf, a midrib and veins."""
    col, kind = w.c(key)
    u = (bp.tx + 0.5) / bp.W
    ww = (bp.ty + 0.5) / bp.D - 0.5
    leafm = np.abs(ww) * 2 <= np.sin(np.pi * np.clip(u, 0, 1)) ** 0.7
    vc, vk = w.c(vein or key)
    rib = np.abs(ww) < 0.06
    vn = (np.abs(np.mod(u * 10 + np.abs(ww) * 6, 2.0) - 1.0) < 0.2) & (np.abs(ww) < 0.4)
    tt = 0.5 - 0.5 * u + np.where(ww > 0, 0.3, -0.2)
    m = bp.S(True)
    bp.paint(m & (np.abs(bp.lx + 0.5 - bp.fw / 2.0) < bp.fw * 0.3), col, kind, -0.4, top=leafm, top_tone=tt, bottom=leafm, bottom_tone=-1.4,
             edge=(0.6, 0.3, -0.8, -0.4))
    bp.paint(None, vc, vk, top=leafm & (rib | vn), top_tone=0.6, edge=(0, 0, 0, 0))


def ex_leaf_pauldrons(w, key="cloth", vein=None):
    """Two broad leaves overlapping on each shoulder."""
    X(w, "leaf", "right_arm", (-5.0, -0.25, -3.5), (7, 0.5, 7), (0.5, -3.0, 0), (0, 0, -22), _ex("leaf"), key=key, vein=vein)
    X(w, "leaf2", "right_arm", (-4.0, -0.25, -2.5), (5, 0.5, 5), (0.0, -1.5, 1.0), (0, 30, -40), _ex("leaf"), key=key, vein=vein)


def ex_thorns(w, key="bone"):
    """Thorns along the outside of each forearm."""
    for k, (y, z) in enumerate(((5.0, -1.0), (6.8, 0.6), (8.4, -0.6))):
        X(w, "thorn%d" % k, "right_arm", (-0.3, -1.4, -0.3), (0.6, 1.4, 0.6), (-4.1, y, z), (0, 0, 68), _ex("spike"), key=key)


def ex_tusks(w, key="bone"):
    """Two tusks rising from a mask's jaw."""
    X(w, "mtusk", "head", (-0.5, -3.0, -0.5), (1, 3.0, 1), (-2.4, -1.25, -5.6), (-18, 0, 16), _ex("horn"), twin=True, key=key, tip=True)


def p_mane(w, bp, key="fur", dark=None):
    """A shaggy mane of straw (or hair) all round a mask: long strands hanging to ragged ends, darker bound tufts in
    rows, the front left open for the face; nothing underneath."""
    col, kind = w.c(key, "fur")
    m = bp.S(True)
    strand = ak.hash01(bp.sx, 1, 41)
    t = (strand - 0.5) * 1.4 + np.where(np.mod(bp.sx, 3) == 0, -0.5, 0.2) + np.interp((bp.y + 0.5) / bp.H, [0, 0.3, 1], [0.6, 0.2, -0.4])
    bp.paint(m, col, kind, t, top=bp.T(True), top_tone=ak.fur_tone(max(1, bp.D), max(1, bp.W), 3) * 0.8 + 0.5,
             edge=(0.6, 0.3, -0.6, -0.3))
    if dark:
        dc, dk = w.c(dark)
        bp.paint(bp.rows(3, 5) & (np.mod(bp.sx, 6) < 3), dc, dk, 0.0, edge=(0.4, 0.2, -0.4, -0.2), ao=0.6)
    window = bp.front & bp.around(8.0) & bp.rows(2, bp.H)
    ragged = bp.y > bp.H - 1 - np.floor(strand * 7)
    bp.erase(window | ragged, bottom=bp.T(True))


def ex_mane(w, key="fur", dark=None):
    """A shaggy mane all round a mask, from above the crown down over the nape and the tops of the shoulders, the
    face looking out of it."""
    X(w, "mane", "head", (-6.25, -10.0, -6.0), (12.5, 13.5, 12.25), painter=_ex("mane"), key=key, dark=dark)


def ex_antlers(w, key="bone"):
    """Antlers from the temples of a skull: a beam rising and leaning out, a tine forward from its middle and one out
    near its top."""
    X(w, "antler", "head", (-0.5, -6.0, -0.5), (1, 6.0, 1), (-3.0, -8.75, -0.5), (-10, 0, -28), _ex("horn"), twin=True, key=key)
    X(w, "tine1", "head", (-0.4, -2.5, -0.4), (0.8, 2.5, 0.8), (-4.4, -11.4, 0.0), (28, 0, -6), _ex("horn"), twin=True, key=key, tip=True)
    X(w, "tine2", "head", (-0.4, -2.5, -0.4), (0.8, 2.5, 0.8), (-5.5, -13.5, 0.45), (0, 0, -62), _ex("horn"), twin=True, key=key, tip=True)


def body_ribcage(w, bp, o):
    """A dark jerkin with a ribcage of bone over it: a breastbone down the front, ribs curving round from it."""
    body_leather(w, bp, o)
    bc, bk = w.c(o.get("bone", "bone"))
    st = bp.front & bp.around(0.99) & bp.rows(2, 13)
    ribs = bp.S()
    for y0 in (3, 6, 9, 12):
        ribs |= (np.abs(bp.y + 0.5 - (y0 + 0.08 * np.abs(bp.ax) ** 1.3)) < 0.75) & bp.around(9.5) & ~bp.around(0.99)
        ribs |= bp.back & (np.abs(bp.y + 0.5 - (y0 + 1 + 0.05 * np.abs(bp.bx) ** 1.3)) < 0.75) & ~bp.around_back(1.5)
    bp.paint(st | ribs, bc, bk, np.where(bp.ax < 0, 0.8, 0.0) + np.where(st, 0.4, 0), edge=(0.9, 0.4, -1.2, -0.6), ao=1.5)
    spine = bp.back & bp.around_back(1.01) & bp.rows(1, 15) & (np.mod(bp.y, 3) != 2)
    bp.paint(spine, bc, bk, 0.6, edge=(0.8, 0.4, -1.1, -0.5), ao=1.4)


def p_insect_wing(w, bp, key="glow", vein="dark"):
    """An insect's wing on a thin box (its big faces are the sides): a long rounded glassy blade, a strong vein along
    its leading edge and a net of veins across it."""
    col, kind = w.c(key)
    D, H = max(1, bp.D), bp.H
    side = bp.outer | bp.inner
    r = np.where(bp.outer, 1.0 - (bp.lx + 0.5) / D, (bp.lx + 0.5) / D)
    v = (bp.y + 0.5) / H
    hw = 0.5 * np.sqrt(np.clip(1.0 - ((r - 0.55) / 0.55) ** 2, 0, 1))
    keep = np.abs(v - 0.5) <= hw
    m = bp.S(True)
    bp.paint(m, col, "crystal", 0.8 - 0.6 * v + np.where(np.mod(bp.lx + bp.y, 3) == 0, 0.3, 0), top=bp.T(True), top_tone=0.6,
             bottom=bp.T(True), bottom_tone=0.0, edge=(0.6, 0.3, -0.4, -0.2), glow=0.25)
    vc, vk = w.c(vein)
    veins = side & keep & ((np.abs(v - (0.5 - hw + 0.08)) < 0.07) | (np.mod(r * D, 3.0) < 0.6) | (np.abs(v - 0.55) < 0.05))
    bp.paint(veins, vc, vk, -0.2, edge=(0, 0, 0, 0), ao=0.2)
    bp.erase((side & ~keep) | ((bp.front | bp.back) & (bp.y != H // 2)), top=bp.T(True), bottom=bp.T(True))


def ex_insect_wings(w, key="glow", vein="dark", size=1.0):
    """Two pairs of glassy wings from the upper back, spread out to the sides."""
    s = size
    X(w, "iwing", "body", (-0.25, -2.5 * s, 0), (0.5, 5.0 * s, 10.0 * s), (-1.25, 3.0, 3.4), (0, -62, 26), _ex("iwing"), twin=True, key=key,
      vein=vein)
    X(w, "iwing2", "body", (-0.25, -2.0 * s, 0), (0.5, 4.0 * s, 7.0 * s), (-1.25, 5.5, 3.4), (0, -55, -12), _ex("iwing"), twin=True, key=key,
      vein=vein)


def ex_stinger(w, key="dark"):
    X(w, "stinger", "body", (-0.6, -0.6, 0), (1.2, 1.2, 3.5), (0, 11.5, 2.8), (35, 0, 0), _ex("spike"), key=key)


def p_cobra_hood(w, bp, key="scale", belly="bone", spot="trim", band_key=None, flap=False):
    """A cobra's hood. The panel behind the head (flap False) carries the hood's mark on its back, a pale ring; the
    side flaps (flap True) flare out and forward round the head, rounded and narrowing to the neck. Dark scales outside,
    the pale throat banded dark inside (the faces seen from the front)."""
    col, kind = w.c(key)
    v = (bp.y + 0.5) / bp.H
    u = (bp.lx + 0.5) / max(1, bp.W) - 0.5
    if flap:
        # r: 0 at the hinge (the box's +x side: the back face starts there, the front face ends there) to 1 at the free edge
        r = np.where(bp.back, (bp.lx + 0.5) / bp.W, 1.0 - (bp.lx + 0.5) / bp.W)
        prof = np.sqrt(np.clip(1.0 - ((v - 0.45) / 0.62) ** 2, 0, 1))
        keep = r <= prof
        rim = r > prof - 0.2
    else:
        keep = ~((v < 0.14) & (np.abs(u) > 0.36 + v))
        rim = v < 0.1
    m = bp.S(True)
    t = ak.scale_tone(bp.H, bp.SW, 3) * 0.7 + np.where(rim, -0.5, 0.2)
    bp.paint(m, col, kind, t, edge=EDGE.get(kind, EDGE["scale"]))
    bc, bk = w.c(belly)
    fr = bp.front & keep
    bp.paint(fr, bc, bk, np.where(np.mod(bp.y, 2) == 0, 0.4, -0.2) + np.where(rim, -0.8, 0), edge=(0.6, 0.3, -0.8, -0.4))
    if band_key:
        dc, dk = w.c(band_key)
        bp.paint(fr & (((v > 0.52) & (v < 0.6)) | ((v > 0.7) & (v < 0.76))) & ~rim, dc, dk, 0.0, edge=(0, 0, 0, 0))
    if not flap:
        sc, sk = w.c(spot)
        d = np.hypot(u * bp.W, (v - 0.42) * bp.H)
        bp.paint(bp.back & (np.abs(d - 3.2) < 1.0), sc, sk, 0.8, edge=(0, 0, 0, 0), ao=0.4)
        bp.shade(bp.back & (d < 2.2), -0.9)
    cut = ((bp.front | bp.back) & ~keep) | (bp.sides & ((v < 0.06) | (v > 0.96)))
    if flap:
        cut |= bp.sides
    bp.erase(cut, top=bp.T(True), bottom=bp.T(True))


def ex_cobra_hood(w, key="scale", belly="bone", spot="trim", band_key=None):
    """A cobra's hood round the head: a panel behind it from the nape to above the crown, and a flap on each side
    flaring out and forward, so the face looks out of the hood's pale throat."""
    o = dict(key=key, belly=belly, spot=spot, band_key=band_key)
    X(w, "cobra", "head", (-5.0, -12.5, -0.25), (10, 12.5, 0.5), (0, 1.0, 5.4), (-4, 0, 0), _ex("cobra"), **o)
    X(w, "cobraflap", "head", (-5.5, -11.0, -0.25), (5.5, 11.0, 0.5), (-4.9, 1.0, 5.3), (-4, -42, 0), _ex("cobra"), twin=True, flap=True,
      **o)


def p_cowl(w, bp, key="cloth", face="bottom"):
    """A deep cowl's edge (a peak over the brow or a side of the hood reaching forward): cloth outside, deep shadow on
    the face turned to the head (face: bottom for the peak, inner for a side)."""
    p_cloth_box(w, bp, key, None, None, None, 3.0, hem=False)
    if face == "bottom":
        bp.paint(None, "06060a", "dark", bottom=bp.T(True), bottom_tone=-1.0, edge=(0, 0, 0, 0))
    else:
        bp.shade(bp.inner, -2.2)
    bp.shade(bp.front & bp.rows(bp.H - 1, bp.H), -0.6)


def ex_cowl(w, key="cloth"):
    """A deep cowl: its peak juts out over the brow and its sides reach forward past the cheeks, so the face sits sunk
    in shadow."""
    X(w, "cowlpeak", "head", (-6.0, -2.5, -3.5), (12, 2.5, 3.5), (0, -7.0, -4.75), (-8, 0, 0), _ex("cowl"), key=key, face="bottom")
    X(w, "cowlside", "head", (-1.25, -9.0, -3.5), (1.25, 9.0, 3.5), (-4.75, 1.0, -4.75), (0, 6, 0), _ex("cowl"), twin=True, key=key,
      face="inner")


def p_chain(w, bp, key="metal", rust=None):
    """A chain on a flat bar of a box: links seen face on (a ring round a hole) and edge on (a short bar) in turn,
    rust in the joints."""
    col, kind = w.c(key)
    ph = np.mod(bp.lx, 6)
    mid = bp.y == bp.H // 2
    ring = (ph < 4) & (bp.front | bp.back)
    hole = ring & (ph >= 1) & (ph <= 2) & mid
    bar = (bp.front | bp.back) & (ph >= 4) & mid
    keep = (ring & ~hole) | bar
    t = np.where(bp.y < bp.H // 2, 0.8, -0.4) + np.where(ph == 0, 0.4, 0)
    tph = np.mod(bp.tx, 6) < 4
    bp.paint(bp.S(True), col, kind, t, top=bp.T(True), top_tone=0.9, bottom=bp.T(True), bottom_tone=-1.2, edge=(0.4, 0.2, -0.6, -0.3))
    if rust:
        rc, rk = w.c(rust)
        bp.paint(keep & (ak.hash01(bp.sx, (bp.y).astype(int), 61) > 0.7), rc, rk, 0.0, edge=(0, 0, 0, 0), ao=0)
    bp.erase(~keep, top=~tph, bottom=~tph)


def p_padlock(w, bp, key="metal", rust=None):
    """A heavy padlock: a squat iron body with a keyhole, its shackle an arch over the top."""
    col, kind = w.c(key)
    t = form(bp, bp.S(True), kind, amp=0.8, spec=1.0)
    bp.paint(bp.S(True), col, kind, t, top=bp.T(True), top_tone=0.8, bottom=bp.T(True), bottom_tone=-1.2, edge=(1.0, 0.5, -1.0, -0.5))
    shackle = bp.rows(0, 2)
    arch = shackle & ((np.abs(bp.ax) > bp.W / 2.0 - 1.5) & (np.abs(bp.ax) < bp.W / 2.0 - 0.5) | (bp.y == 0) & bp.around(bp.W / 2.0 - 0.5))
    bp.erase(shackle & ~arch & (bp.front | bp.back))
    bp.erase(bp.sides & shackle & ~bp.rows(0, 1), top=~((bp.tx < 1) | (bp.tx >= bp.W - 1)))
    hole = bp.front & bp.around(0.6) & bp.rows(3, 5)
    bp.paint(hole, "06060a", "dark", -1.0, edge=(0, 0, 0, 0), ao=0)
    if rust:
        rc, rk = w.c(rust)
        bp.paint(bp.front & bp.rows(bp.H - 2, bp.H) & (ak.hash01(bp.sx, 1, 63) > 0.5), rc, rk, 0.0, edge=(0, 0, 0, 0), ao=0)


def ex_chains(w, key="metal", lock="metal", rust=None):
    """Chains wound round the body, crossing on the chest and on the back, a padlock hanging where they cross in
    front."""
    for z, name in ((-3.4, "chainf"), (3.4, "chainb")):
        X(w, name, "body", (-8.0, -0.75, -0.25), (16, 1.5, 0.5), (0, 5.5, z), (0, 0, 46), _ex("chain"), twin=True, key=key, rust=rust)
    X(w, "padlock", "body", (-1.5, 0, -0.5), (3, 3.5, 1.0), (0, 5.25, -3.95), painter=_ex("padlock"), key=lock, rust=rust)


BODIES.update(ribcage=body_ribcage)
ARMS.update(ribcage=arm_leather)
PAINTERS.update(mane=p_mane, cowl=p_cowl, chain=p_chain, padlock=p_padlock, spade=p_spade, bell=p_bell, thread=p_thread, tatters=p_tatters, fin=p_fin, shell=p_shell, rock_shell=p_rock_shell,
                claw=p_claw, slab=p_slab, hat_crown=p_hat_crown, lantern=p_lantern, petal=p_petal, leaf=p_leaf, iwing=p_insect_wing,
                cobra=p_cobra_hood)
EXTRAS.update(cowl=ex_cowl, chains=ex_chains, tail=ex_tail, bell=ex_bell, tendrils=ex_tendrils, liripipe=ex_liripipe, tatters=ex_tatters, fin_crest=ex_fin_crest,
              arm_fins=ex_arm_fins, calf_fins=ex_calf_fins, lure=ex_lure, shell_pauldrons=ex_shell_pauldrons, crab_shell=ex_crab_shell,
              eye_stalks=ex_eye_stalks, claw=ex_claw, back_shell=ex_back_shell, bear=ex_bear, slabs=ex_slabs,
              pilgrim_hat=ex_pilgrim_hat, lantern=ex_lantern, bloom=ex_bloom, leaf_pauldrons=ex_leaf_pauldrons, thorns=ex_thorns,
              tusks=ex_tusks, mane=ex_mane, antlers=ex_antlers, insect_wings=ex_insect_wings, stinger=ex_stinger,
              cobra_hood=ex_cobra_hood)
