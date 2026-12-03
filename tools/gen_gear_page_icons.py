"""The GEAR page's slot icons: what goes in each empty equipment slot (head, chest, legs, feet, weapon, off hand,
necklace, earring, ring, bracelet, cloak, gloves), as signed distance fields like every other System icon (see gen_ui_assets.py).

Drawn here as filled silhouettes on a 256 x 256 view box, so they read at the 9 to 12 px the page draws them.
Also writes the 16 x 16 icon Curios shows in an empty earring slot (its own screen and others' use it).

Run from the repo root: python3 tools/gen_gear_page_icons.py [--preview out.png]
"""
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(__file__))
import gen_ui_assets as ui  # noqa: E402

HI = ui.SIZE * ui.SS            # 1024: the supersampled canvas
SCALE = ui.CONTENT * ui.SS / 256  # view box unit -> canvas pixels
OFF = (HI - ui.CONTENT * ui.SS) / 2


def P(x, y):
    return (OFF + x * SCALE, OFF + y * SCALE)


class Pen:
    def __init__(self):
        self.img = Image.new("L", (HI, HI), 0)
        self.d = ImageDraw.Draw(self.img)

    def poly(self, pts, fill=255):
        self.d.polygon([P(x, y) for x, y in pts], fill=fill)

    def ellipse(self, cx, cy, rx, ry, fill=255):
        a, b = P(cx - rx, cy - ry), P(cx + rx, cy + ry)
        self.d.ellipse([a, b], fill=fill)

    def ring(self, cx, cy, rx, ry, w, fill=255):
        self.ellipse(cx, cy, rx, ry, fill)
        self.ellipse(cx, cy, rx - w, ry - w, 0 if fill else 255)

    def line(self, pts, w, fill=255):
        self.d.line([P(x, y) for x, y in pts], fill=fill, width=int(w * SCALE), joint="curve")
        for x, y in (pts[0], pts[-1]):
            self.ellipse(x, y, w / 2, w / 2, fill)

    def rect(self, x0, y0, x1, y1, r=0, fill=255):
        self.d.rounded_rectangle([P(x0, y0), P(x1, y1)], radius=r * SCALE, fill=fill)

    def mask(self):
        return np.asarray(self.img) >= 128


def head():
    p = Pen()
    # dome and cheek guards
    p.ellipse(128, 112, 84, 86)
    p.rect(44, 110, 212, 196, 18)
    p.poly([(44, 180), (212, 180), (190, 232), (66, 232)])
    # visor: a T cut through the face plate
    p.rect(66, 116, 190, 136, 8, fill=0)
    p.rect(118, 126, 138, 208, 8, fill=0)
    # crest
    p.rect(120, 14, 136, 40, 6)
    return p.mask()


def chest():
    p = Pen()
    p.poly([(30, 70), (82, 34), (106, 40), (128, 70), (150, 40), (174, 34), (226, 70), (206, 124), (190, 112),
            (194, 230), (62, 230), (66, 112), (50, 124)])
    # a V neck, the breastplate's curved edge and the belt
    p.poly([(100, 38), (156, 38), (128, 86)], fill=0)
    p.line([(76, 128), (104, 150), (128, 156), (152, 150), (180, 128)], 10, fill=0)
    p.rect(66, 186, 190, 196, 4, fill=0)
    return p.mask()


def legs():
    p = Pen()
    p.rect(52, 26, 204, 64, 10)
    p.poly([(52, 70), (204, 70), (210, 232), (146, 232), (130, 118), (126, 118), (110, 232), (46, 232)])
    # belt buckle
    p.rect(112, 32, 144, 58, 6, fill=0)
    p.rect(120, 38, 136, 52, 3)
    return p.mask()


def feet():
    p = Pen()
    p.poly([(64, 24), (150, 24), (152, 140), (226, 176), (232, 222), (40, 222), (42, 150), (60, 132)])
    p.rect(40, 200, 232, 232, 10)
    # cuff and lacing
    p.rect(58, 52, 156, 64, 5, fill=0)
    p.rect(158, 186, 230, 194, 4, fill=0)
    return p.mask()


def weapon():
    p = Pen()
    # a sword across the slot, point up and to the right
    p.poly([(214, 22), (232, 24), (230, 42), (104, 168), (88, 152)])
    p.line([(64, 136), (120, 192)], 22)
    p.line([(84, 172), (40, 216)], 20)
    p.ellipse(32, 224, 18, 18)
    return p.mask()


def offhand():
    p = Pen()
    p.poly([(128, 18), (220, 46), (214, 138), (184, 196), (128, 238), (72, 196), (42, 138), (36, 46)])
    # boss and the cross on it
    p.poly([(128, 52), (190, 70), (186, 134), (164, 174), (128, 202), (92, 174), (70, 134), (66, 70)], fill=0)
    p.rect(118, 66, 138, 190, 6)
    p.rect(82, 104, 174, 124, 6)
    return p.mask()


def necklace():
    p = Pen()
    # the chain: a deep curve, beads along it
    for i in range(13):
        t = i / 12
        a = math.pi * (0.08 + 0.84 * t)
        x = 128 - math.cos(a) * 92
        y = 40 + math.sin(a) * 104
        p.ellipse(x, y, 11, 11)
    # the pendant
    p.poly([(128, 138), (166, 176), (128, 236), (90, 176)])
    p.poly([(128, 156), (148, 178), (128, 212), (108, 178)], fill=0)
    p.ellipse(128, 180, 9, 12)
    return p.mask()


def earring():
    p = Pen()
    # the hook
    p.ring(128, 62, 40, 40, 16)
    p.rect(80, 50, 128, 106, 0, fill=0)
    p.ellipse(88, 62, 8, 8)
    # the drop
    p.rect(120, 96, 136, 132, 6)
    p.ellipse(128, 150, 22, 22)
    p.poly([(128, 158), (172, 200), (128, 242), (84, 200)])
    p.poly([(128, 182), (150, 202), (128, 224), (106, 202)], fill=0)
    return p.mask()


def ring():
    p = Pen()
    p.ring(128, 154, 92, 72, 26)
    # the setting and its stone
    p.poly([(96, 92), (160, 92), (178, 64), (128, 20), (78, 64)])
    p.poly([(112, 78), (144, 78), (156, 62), (128, 38), (100, 62)], fill=0)
    p.poly([(118, 70), (138, 70), (144, 61), (128, 48), (112, 61)])
    return p.mask()


def bracelet():
    p = Pen()
    # a bangle seen from above and in front, its far side thinner
    p.ring(128, 132, 106, 74, 22)
    p.ellipse(128, 150, 96, 62)
    p.ellipse(128, 128, 82, 50, fill=0)
    # a stone set in the front
    p.poly([(128, 164), (156, 186), (128, 210), (100, 186)], fill=0)
    p.poly([(128, 172), (146, 186), (128, 202), (110, 186)])
    return p.mask()


def back():
    p = Pen()
    # the hood, down on the shoulders
    p.ellipse(128, 60, 50, 42)
    # the cloak: shoulders, then flaring to a hem of three points
    p.poly([(66, 70), (190, 70), (220, 222), (174, 204), (128, 234), (82, 204), (36, 222)])
    # the hood's opening, two folds and the clasp
    p.ellipse(128, 66, 26, 24, fill=0)
    p.line([(96, 118), (80, 196)], 11, fill=0)
    p.line([(160, 118), (176, 196)], 11, fill=0)
    p.ellipse(128, 104, 15, 15, fill=0)
    p.ellipse(128, 104, 9, 9)
    return p.mask()


def hands():
    p = Pen()
    # a gauntlet, fingers up: the cuff, the back of the hand, four fingers and the thumb
    p.rect(70, 170, 186, 238, 14)
    p.poly([(78, 178), (178, 178), (188, 100), (68, 100)])
    for x, top in ((86, 46), (114, 26), (142, 30), (170, 56)):
        p.rect(x - 13, top, x + 13, 118, 13)
    p.line([(84, 150), (48, 112), (38, 84)], 28)
    # the cuff's rim and the knuckle line
    p.rect(70, 180, 186, 190, 3, fill=0)
    p.line([(74, 104), (182, 104)], 7, fill=0)
    return p.mask()


ICONS = {
    "gear_head": head, "gear_chest": chest, "gear_legs": legs, "gear_feet": feet,
    "gear_weapon": weapon, "gear_offhand": offhand,
    "gear_necklace": necklace, "gear_earring": earring, "gear_ring": ring, "gear_bracelet": bracelet,
    "gear_back": back, "gear_hands": hands,
}


def curios_slot_icon(mask, path):
    """A 16x16 grey silhouette in the style of Curios' and vanilla's empty-slot icons."""
    small = Image.fromarray((mask * 255).astype(np.uint8)).resize((16, 16), Image.LANCZOS)
    a = np.asarray(small).astype(float) / 255
    a = np.where(a > 0.45, 1.0, 0.0)
    out = np.zeros((16, 16, 4), np.uint8)
    out[..., 0:3] = 139
    out[..., 3] = (a * 255).astype(np.uint8)
    # a darker lower edge, like vanilla's armor icons
    lower = np.zeros_like(a, bool)
    lower[1:, :] = (a[1:, :] > 0) & (a[:-1, :] > 0)
    out[lower & (np.roll(a, -1, axis=0) == 0), 0:3] = 100
    Image.fromarray(out).save(path, optimize=True)


def main():
    os.makedirs(ui.ICON_OUT, exist_ok=True)
    masks = {}
    for name, fn in ICONS.items():
        m = fn()
        masks[name] = m
        ui.write_sdf(ui.sdf_from_mask(m), name)
    slot_dir = os.path.join(ui.TEX, "slot")
    os.makedirs(slot_dir, exist_ok=True)
    curios_slot_icon(masks["gear_earring"], os.path.join(slot_dir, "empty_earring_slot.png"))
    print(len(ICONS), "icons")
    if "--preview" in sys.argv:
        out = sys.argv[sys.argv.index("--preview") + 1]
        tiles = []
        for name in ICONS:
            img = Image.open(os.path.join(ui.ICON_OUT, name + ".png")).convert("L")
            a = np.asarray(img).astype(float) / 255
            big = np.clip((a - 0.47) * 12, 0, 1)
            tile = Image.fromarray((big * 255).astype(np.uint8)).resize((96, 96), Image.LANCZOS)
            small = Image.fromarray((np.clip((a - 0.47) * 12, 0, 1) * 255).astype(np.uint8)).resize((16, 16), Image.LANCZOS).resize((48, 48), Image.NEAREST)
            t = Image.new("L", (150, 100), 20)
            t.paste(tile, (2, 2))
            t.paste(small, (100, 26))
            tiles.append(t)
        sheet = Image.new("L", (150 * 6, 100 * 2), 20)
        for i, t in enumerate(tiles):
            sheet.paste(t, ((i % 6) * 150, (i // 6) * 100))
        sheet.save(out)


if __name__ == "__main__":
    main()
