#!/usr/bin/env python3
"""
Art for the GEAR page's two armor pieces, a cloak (Curios back) and gloves (Curios hands), one of each in the six
accessory grades (equip/EquipModule.MATERIALS):

    iron (common)         a traveller's wool cloak, hood down; brown leather gloves with an iron knuckle plate
    azure (rare)          deep blue with silver; blue leather gloves, silver plate and a blue stone
    umbral (epic)         violet-black, ragged, violet runes; dark gloves with a glowing line
    sunforged (legendary) crimson and gold with the sun on the back; gold gauntlets
    bloodstone (mythic)   black and blood red, a dark fur mantle; blackened gauntlets with claws
    celestial (divine)    white and gold, a glowing star; white-gold gauntlets with a sky stone

Each is an armor model of its own, painted by tools/armor_worn.py like the armor sets but with extra parts only: a
cape (it swings in game), its collar and clasp, a hood or a mantle; a glove and a flared cuff on each hand. Writes
textures/models/armor/<item>_layer_1.png, models/armor/<item>.json (client/armor/ArmorModels.java loads them, and
client/equip/WornPieces.java draws them on the hunter), and the 64x64 item icons, painted flat in the accessories'
hand (tools/gen_accessory_assets.py: its grades' metals and gems, its finish and light sweep) with their item models.

Run from the repo root:  python3 tools/gen_cloaks_gloves.py [--preview out.png]     Needs: pillow, numpy.
"""
import json
import os
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, os.path.dirname(__file__))
import armor_preview as ap  # noqa: E402
import armor_worn  # noqa: E402
import gen_accessory_assets as acc  # noqa: E402
import hd_paint as hp  # noqa: E402
from gen_armory_assets import ARMOR_OUT, GEO_OUT  # noqa: E402

GRADES = ["common", "rare", "epic", "legendary", "mythic", "divine"]
MATERIAL = {"common": "iron", "rare": "azure", "epic": "umbral", "legendary": "sunforged", "mythic": "bloodstone",
            "divine": "celestial"}
# the icon's aura colour, as the accessories of the grade have it (tools/gen_accessory_assets.py STYLE accent)
ACCENT = {"common": (255, 255, 255), "rare": (127, 200, 255), "epic": (180, 123, 255), "legendary": (255, 180, 58),
          "mythic": (255, 74, 106), "divine": (255, 243, 192)}

CLOAK = {
    "common": {"pal": {"cloth": "6b5a48", "cloth2": "4e4136", "trim": ("8d939c", "metal"), "leather": "5a3e2a",
                       "gem": "7b8794"},
               "chest": {"extras": [("cloak", dict(key="cloth", trim="cloth2", lining="cloth2", length=16, ragged=True,
                                                   clasp="trim", hood=True))]}},
    "rare": {"pal": {"cloth": "1f3f7a", "cloth2": "16284d", "lining": "3f6fb8", "trim": ("cdd6e0", "metal"), "gem": "2f8fff"},
             "chest": {"extras": [("cloak", dict(key="cloth", trim="trim", lining="lining", length=17, clasp="trim", hood=True))]}},
    "epic": {"pal": {"cloth": ("241a36", "cloth"), "cloth2": "3a2a58", "lining": "4a3484", "trim": ("4b4166", "dark"),
                     "glow": "b47bff", "gem": "a855ff"},
             "chest": {"extras": [("cloak", dict(key="cloth", trim="trim", lining="lining", length=18, ragged=True, runes=True,
                                                 clasp="trim", hood=True))]}},
    "legendary": {"pal": {"cloth": "9a1f1f", "cloth2": "6e1414", "lining": "e3a73a", "trim": ("e3a73a", "gold"),
                          "glow": "ffe08a", "gem": "ff7a1a"},
                  "chest": {"extras": [("cloak", dict(key="cloth", trim="trim", lining="cloth2", emblem_="sun", length=19,
                                                      clasp="trim", mantle="cloth2"))]}},
    "mythic": {"pal": {"cloth": ("1c1418", "cloth"), "cloth2": "5e0c18", "lining": "8a1024", "trim": ("3b2b33", "dark"),
                       "fur": "2a2226", "glow": "ff4a5e", "gem": "e01838"},
               "chest": {"extras": [("cloak", dict(key="cloth", trim="trim", lining="lining", length=19, ragged=True, runes=True,
                                                   clasp="trim", mantle="cloth", fur_key="fur"))]}},
    "divine": {"pal": {"cloth": "ece6d8", "cloth2": "d8ccb0", "lining": "3a5a9a", "trim": ("efd79c", "gold"), "glow": "ffc94a",
                       "gem": "86e6ff"},
               "chest": {"extras": [("cloak", dict(key="cloth", trim="trim", lining="lining", emblem_="star", glow_key="glow",
                                                   length=20, clasp="trim", mantle="cloth2"))]}},
}

GLOVES = {
    "common": {"pal": {"leather": "6a4630", "leather2": "4a3122", "metal": "8d939c", "trim": ("8d939c", "metal"), "thread": "d8c49a"},
               "chest": {"extras": [("gloves", dict(key="leather", plate_key="metal", trim="trim", cuff="leather2", cuff_trim="trim",
                                                    studs=True))]}},
    "rare": {"pal": {"leather": "263a5e", "leather2": "1a2842", "metal": "cdd6e0", "trim": ("cdd6e0", "metal"), "gem": "2f8fff"},
             "chest": {"extras": [("gloves", dict(key="leather", plate_key="metal", trim="trim", cuff="metal", cuff_trim="trim",
                                                  gem_=True))]}},
    "epic": {"pal": {"leather": "1e1828", "cloth": "3a2a58", "metal": ("4b4166", "dark"), "trim": ("6a5a8e", "metal"),
                     "glow": "cfa2ff", "gem": "a855ff"},
             "chest": {"extras": [("gloves", dict(key="leather", plate_key="metal", trim="trim", cuff="metal", cuff_trim="trim",
                                                  glow=True, wraps="cloth"))]}},
    "legendary": {"pal": {"leather": "7a1c1c", "metal": ("e3a73a", "gold"), "trim": ("f3d27a", "gold"), "glow": "ffe08a",
                          "gem": "ff7a1a"},
                  "chest": {"extras": [("gloves", dict(key="leather", plate_key="metal", trim="trim", cuff="metal", cuff_trim="trim",
                                                       gem_=True, pattern="inlay"))]}},
    "mythic": {"pal": {"leather": "2a1a20", "metal": ("3b2b33", "dark"), "trim": ("5e0c18", "metal"), "bone": "d8cfc4",
                       "glow": "ff4a5e", "gem": "e01838", "fur": "2a2226"},
               "chest": {"extras": [("gloves", dict(key="leather", plate_key="metal", trim="trim", cuff="metal", cuff_trim="trim",
                                                    glow=True, claws="bone", fur_key="fur"))]}},
    "divine": {"pal": {"leather": "d8ccb0", "metal": ("efd79c", "gold"), "trim": ("fff3c0", "gold"), "glow": "fff6d8",
                       "gem": "86e6ff"},
               "chest": {"extras": [("gloves", dict(key="leather", plate_key="metal", trim="trim", cuff="metal", cuff_trim="trim",
                                                    gem_=True, glow=True, pattern="inlay", flare=1.38))]}},
}

def designs():
    for grade in GRADES:
        yield MATERIAL[grade] + "_cloak", grade, CLOAK[grade], "cloak"
        yield MATERIAL[grade] + "_gloves", grade, GLOVES[grade], "gloves"


# ------------------------------------------------------------------------------------------------- item icons

S = acc.S
YY, XX = acc.YY, acc.XX


def col(design, key):
    v = design["pal"][key]
    return hp.hexc(v[0] if isinstance(v, tuple) else v)


def cloak_icon(grade, d=None, st=None):
    """The cloak from behind: hood or mantle over the shoulders, the cape flaring to its hem. A relic passes its own
    design and style (tools/gen_relic_assets.py); the grade picks the ornaments."""
    d = d or CLOAK[grade]
    o = d["chest"]["extras"][0][1]
    st = st or acc.STYLE[grade]
    cv = hp.Canvas(S)
    cloth, lining = col(d, "cloth"), col(d, o.get("lining") or "cloth2")
    top, hem = 13, 59
    body = hp.poly([(21, top), (43, top), (55, hem - 4), (47, hem), (32, hem - 2), (17, hem), (9, hem - 4)], S)
    if o.get("ragged"):
        teeth = np.zeros((S, S), bool)
        for x in range(8, 57, 4):
            teeth |= hp.poly([(x - 2, hem - 6), (x + 2, hem - 6), (x, hem - 1 + (x // 4) % 2 * 2)], S)
        body = (body & (YY < hem - 6)) | (body & teeth)
    # the lining shows where the right edge turns over
    turn = body & (XX > 44 + (YY - top) * 0.22) & (YY > top + 10)
    folds = np.sin(XX * 0.9 + np.sin(YY * 0.12) * 2.0) * 0.32 + np.where(XX < 24, 0.12, 0)
    cv.layer(body & ~turn, cloth, "cloth", seed=3, extra=folds)
    cv.layer(turn, lining, "cloth", seed=4, light_bias=-0.1)
    trim = st["metal"] if o.get("trim", "trim") == "trim" else col(d, o["trim"])
    hemband = body & (YY >= hem - 8) & ~hp.grow(~body, 0) & (YY < hem - 5) if not o.get("ragged") else np.zeros((S, S), bool)
    if hemband.any():
        cv.layer(hemband, trim, st["mat"], seed=5)
    if o.get("emblem_") == "sun":
        cv.layer(acc.rays(32, 33, 3.2, 8, 8, 0.25) | hp.ellipse(32, 33, 3.8, 3.8, S), st["metal"], st["mat"], seed=6)
    if o.get("emblem_") == "star":
        star = acc.rays(32, 33, 2.6, 9, 4, 0.32, phase=-np.pi / 2) | acc.rays(32, 33, 2.0, 5.5, 4, 0.4, phase=-np.pi / 4)
        hp.glow_paint(cv.a, star, col(d, "glow"), halo=0.5, core=True)
    if o.get("runes"):
        runes = (body & ~turn) & (np.abs(XX - (16 + (YY - top) * -0.15 + 6)) < 0.8) & ((YY.astype(int) % 4) != 0) & (YY > top + 8) & (YY < hem - 8)
        runes |= (body & ~turn) & (np.abs(XX - (42 + (YY - top) * 0.15)) < 0.8) & ((YY.astype(int) % 4) != 0) & (YY > top + 8) & (YY < hem - 8)
        hp.glow_paint(cv.a, runes, col(d, "glow"), halo=0.35, core=False)
    # over the shoulders: a fur or cloth mantle, or the hood pushed back
    if o.get("mantle") is not None:
        mantle = hp.poly([(16, top + 1), (48, top + 1), (54, top + 9), (46, top + 13), (32, top + 11), (18, top + 13), (10, top + 9)], S)
        mantle |= hp.ellipse(32, top + 1, 15, 5, S)
        if o.get("fur_key"):
            cv.layer(mantle, col(d, o["fur_key"]), "fur", seed=7)
        else:
            cv.layer(mantle, col(d, o["mantle"]), "cloth", seed=7, light_bias=0.05)
            cv.layer(mantle & ~hp.shrink(mantle, 1) & (YY > top + 6), trim, st["mat"], seed=8)
    elif o.get("hood"):
        # from behind: a soft lump of cloth with a fold down its middle
        hood = hp.ellipse(32, top + 1, 10, 7, S) | hp.poly([(22, top + 1), (42, top + 1), (39, top + 11), (25, top + 11)], S)
        cv.layer(hood, col(d, o.get("lining") or "cloth"), "cloth", seed=7, light_bias=0.12,
                 extra=np.where(np.abs(XX - 32) < 0.8, -0.6, 0))
    else:
        # the clasp, a brooch where the mantle meets
        cv.layer(hp.ellipse(32, top + 1, 3.4, 3.0, S), st["metal"], st["mat"], seed=9)
        hp.gem(cv.a, 31.5, top + 0.5, 1.6, st["gem"])
    if grade == "divine":
        cv.layer(acc.wing(42, top + 3, 1, 0.9) | acc.wing(22, top + 3, -1, 0.9), acc.WING, "bone", seed=10)
    if grade == "mythic":
        acc.veins(cv, body & ~turn & (YY > hem - 16), st, 12)
    cv.seams(0.3)
    return cv


def gloves_icon(grade, d=None, st=None):
    """One gauntlet, fingers up: the cuff below, a plate over the back of the hand, knuckle plates, the thumb out."""
    d = d or GLOVES[grade]
    o = d["chest"]["extras"][0][1]
    st = st or acc.STYLE[grade]
    cv = hp.Canvas(S)
    leather = col(d, o.get("key", "leather"))
    metal = st["metal"]
    cuff_col = leather if o.get("cuff") == "leather2" else metal
    cuff_mat = "leather" if o.get("cuff") == "leather2" else st["mat"]
    # fingers, then the thumb, the hand, the cuff
    fingers = np.zeros((S, S), bool)
    for x, tip in ((23, 12), (29.5, 8), (36, 9), (42, 14)):
        fingers |= hp.poly([(x - 2.8, tip + 2), (x + 2.8, tip + 2), (x + 2.8, 31), (x - 2.8, 31)], S) | hp.ellipse(x, tip + 2, 2.8, 2.6, S)
    thumb = hp.curve([(22, 40), (15, 33), (12, 26)], 6.5, S)
    hand = hp.poly([(19, 27), (46, 27), (45, 46), (21, 46)], S)
    cv.layer(thumb, leather, "leather", seed=3, light_bias=0.1)
    cv.layer(fingers, leather, "leather", seed=4, extra=np.where((XX.astype(int) % 7) == 0, -0.3, 0))
    cv.layer(hand, leather, "leather", seed=5)
    if o.get("wraps"):
        wr = hp.poly([(20, 40), (46, 40), (46, 47), (20, 47)], S) & (((XX + YY).astype(int) % 5) < 3)
        cv.layer(wr, col(d, o["wraps"]), "cloth", seed=6)
    if o.get("plate_key"):
        plate = hp.poly([(21, 31), (44, 31), (43, 42), (22, 42)], S)
        cv.layer(plate, metal, st["mat"], seed=7, extra=np.where((YY.astype(int) - 31) % 4 == 0, -0.5, 0))
        for x in (23, 29.5, 36, 42):
            cv.layer(hp.ellipse(x, 27.5, 3.0, 2.4, S), metal, st["mat"], seed=8, light_bias=0.15)
    if o.get("claws"):
        for x, tip in ((23, 4), (29.5, 1), (36, 2), (42, 6)):
            cv.layer(hp.poly([(x - 1.6, tip + 8), (x + 1.6, tip + 8), (x + 0.4, tip)], S), col(d, o["claws"]), "bone", seed=9)
    cuff = hp.poly([(16, 46), (50, 46), (47, 61), (19, 61)], S)
    if grade == "divine":
        cv.layer(acc.wing(49, 50, 1, 0.85) | acc.wing(17, 50, -1, 0.85), acc.WING, "bone", seed=10)
    cv.layer(cuff, cuff_col, cuff_mat, seed=11)
    if o.get("fur_key"):
        cv.layer(hp.poly([(15, 44), (51, 44), (50, 49), (16, 49)], S) & (((XX * 3 + YY).astype(int) % 4) < 3), col(d, o["fur_key"]), "fur", seed=12)
    else:
        cv.layer(cuff & (YY < 49), st["metal"] if cuff_mat == "leather" else hp.scale(metal, 1.12), st["mat"], seed=12)
    if o.get("studs"):
        for x in (21, 27, 33, 39, 45):
            hp.rivet(cv.a, x, 54, st["metal"], 2)
    if o.get("gem_"):
        hp.gem(cv.a, 33, 54, 2.6, st["gem"])
    if o.get("glow"):
        line = hp.thick_line((33, 33), (33, 41), 1.4, S)
        hp.glow_paint(cv.a, line, col(d, "glow"), halo=0.4, core=False)
    if grade == "epic":
        acc.mark_glow(cv, acc.glyph_marks(cuff & (YY > 50), 41, every=7), st)
    if grade == "mythic":
        acc.veins(cv, cuff, st, 42)
    cv.seams(0.3)
    return cv


ICON = {"cloak": cloak_icon, "gloves": gloves_icon}


def write(name, res):
    for d in (ARMOR_OUT, GEO_OUT):
        os.makedirs(d, exist_ok=True)
    Image.fromarray(res[1], "RGBA").save(os.path.join(ARMOR_OUT, name + "_layer_1.png"), optimize=True)
    geo = {"texture_height": {"1": res["uv_height"][1], "2": res["uv_height"][2]}, "parts": res["parts"]}
    with open(os.path.join(GEO_OUT, name + ".json"), "w") as f:
        json.dump(geo, f, indent=1)
        f.write("\n")


def main():
    preview = sys.argv[sys.argv.index("--preview") + 1] if "--preview" in sys.argv else None
    rows = {"cloak": [], "gloves": []}
    worn = []
    for k, (name, grade, design, piece) in enumerate(designs()):
        res = armor_worn.Worn(design).build()
        img = acc.dress(ICON[piece](grade), grade, seed=41 + k)
        rows[piece].append(np.asarray(img))
        if preview is None:
            write(name, res)
            acc.write(name, img, grade)
        else:
            views = ("bl", "back", "fl") if piece == "cloak" else ("fl", "front", "fr")
            worn.append(ap.render_views(name, views, (220, 330), tex=(res[1], res[2]), parts=res["parts"], target=(0, 15, 0)))
    if preview:
        icons = np.concatenate([np.concatenate(rows[p], axis=1) for p in ("cloak", "gloves")], axis=0)
        bg = Image.new("RGBA", (icons.shape[1], icons.shape[0]), (24, 26, 38, 255))
        bg.alpha_composite(Image.fromarray(icons))
        bg.resize((bg.width * 3, bg.height * 3), Image.NEAREST).save(preview)
        tiles = [np.concatenate(t, axis=1) for t in worn]
        Image.fromarray(np.concatenate(tiles[0::2], axis=0)).save(preview.replace(".png", "_cloaks.png"))
        Image.fromarray(np.concatenate(tiles[1::2], axis=0)).save(preview.replace(".png", "_gloves.png"))
        print("preview", preview)
    else:
        print("wrote", len(GRADES) * 2, "cloaks and gloves")


if __name__ == "__main__":
    main()
