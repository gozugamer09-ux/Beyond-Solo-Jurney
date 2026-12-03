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

# a short cape over a mantle: leather and sheepskin, blue to a point, torn umbral, an ivory herald's, blood red over black
# fur, a pale sky one with a glowing star
CAPELET = {
    "common": {"pal": {"cloth": ("6e5238", "leather"), "cloth2": "4e3a28", "trim": ("8d939c", "metal"), "fur": "cbbd9e", "gem": "7b8794"},
               "chest": {"extras": [("capelet", dict(key="cloth", trim="trim", lining="cloth2", length=9, hem="round",
                                                     mantle="cloth2", fur_key="fur"))]}},
    "rare": {"pal": {"cloth": "2a4f8f", "cloth2": "1a2f58", "lining": "cdd6e0", "trim": ("cdd6e0", "metal"), "gem": "2f8fff"},
             "chest": {"extras": [("capelet", dict(key="cloth", trim="trim", lining="lining", length=10, hem="point",
                                                   mantle="cloth2"))]}},
    "epic": {"pal": {"cloth": ("2a1e3e", "cloth"), "cloth2": "3a2a58", "lining": "4a3484", "trim": ("4b4166", "dark"),
                     "glow": "b47bff", "gem": "a855ff"},
             "chest": {"extras": [("capelet", dict(key="cloth", trim="trim", lining="lining", length=10, hem="round", ragged=True,
                                                   runes=True, mantle="cloth2"))]}},
    "legendary": {"pal": {"cloth": "e8dcc0", "cloth2": "9a1f1f", "lining": "9a1f1f", "trim": ("e3a73a", "gold"), "glow": "ffe08a",
                          "gem": "ff7a1a"},
                  "chest": {"extras": [("capelet", dict(key="cloth", trim="trim", lining="lining", length=10, hem="round",
                                                        emblem_="sun", mantle="cloth2"))]}},
    "mythic": {"pal": {"cloth": "5e0c18", "cloth2": "1c1418", "lining": "1c1418", "trim": ("3b2b33", "dark"), "fur": "1e1a1c",
                       "glow": "ff4a5e", "gem": "e01838"},
               "chest": {"extras": [("capelet", dict(key="cloth", trim="trim", lining="lining", length=11, hem="point", ragged=True,
                                                     runes=True, mantle="cloth2", fur_key="fur"))]}},
    "divine": {"pal": {"cloth": "dfe8f5", "cloth2": "f6f2e8", "lining": "efd79c", "trim": ("efd79c", "gold"), "glow": "86e6ff",
                       "gem": "86e6ff"},
               "chest": {"extras": [("capelet", dict(key="cloth", trim="trim", lining="lining", length=11, hem="point",
                                                     emblem_="star", glow_key="glow", mantle="cloth2"))]}},
}

# wound round the neck, its two ends trailing: wool, blue with white stripes, violet with a glowing seam, crimson and
# gold, black with a blood-red seam, white and gold with a sky stripe
SCARF = {
    "common": {"pal": {"cloth": "7a6a58", "stripe": ("4e4136", "cloth")},
               "chest": {"extras": [("neck_scarf", dict(key="cloth", length=10, stripe="stripe"))]}},
    "rare": {"pal": {"cloth": "2f5fa8", "stripe": ("dfe8f0", "cloth"), "trim": ("cdd6e0", "metal")},
             "chest": {"extras": [("neck_scarf", dict(key="cloth", trim="trim", length=11, stripe="stripe"))]}},
    "epic": {"pal": {"cloth": ("2e2246", "cloth"), "stripe": ("4a3484", "cloth"), "glow": "b47bff"},
             "chest": {"extras": [("neck_scarf", dict(key="cloth", length=12, stripe="stripe", ragged=True, glow_key="glow"))]}},
    "legendary": {"pal": {"cloth": "b02020", "stripe": ("e3a73a", "gold"), "trim": ("e3a73a", "gold")},
                  "chest": {"extras": [("neck_scarf", dict(key="cloth", trim="trim", length=13, stripe="stripe"))]}},
    "mythic": {"pal": {"cloth": ("1c1418", "cloth"), "stripe": ("5e0c18", "cloth"), "glow": "ff4a5e"},
               "chest": {"extras": [("neck_scarf", dict(key="cloth", length=14, stripe="stripe", ragged=True, glow_key="glow"))]}},
    "divine": {"pal": {"cloth": "f6f2e8", "stripe": ("86e6ff", "cloth"), "trim": ("efd79c", "gold"), "glow": "ffc94a"},
               "chest": {"extras": [("neck_scarf", dict(key="cloth", trim="trim", length=14, stripe="stripe", glow_key="glow",
                                                        knot="trim"))]}},
}

# forearm guards, the hand bare: strapped leather, a silver plate, a glowing dark one, gold inlay, spiked black with
# fur, white gold
BRACERS = {
    "common": {"pal": {"leather": "6a4630", "leather2": "4a3122", "trim": ("8d939c", "metal")},
               "chest": {"extras": [("bracers", dict(key="leather", trim="trim", straps="leather2", studs=True))]}},
    "rare": {"pal": {"leather": "263a5e", "leather2": "1a2842", "metal": ("cdd6e0", "metal"), "trim": ("cdd6e0", "metal"), "gem": "2f8fff"},
             "chest": {"extras": [("bracers", dict(key="leather", plate_key="metal", trim="trim", straps="leather2", gem_=True))]}},
    "epic": {"pal": {"leather": "1e1828", "leather2": "3a2a58", "metal": ("4b4166", "dark"), "trim": ("6a5a8e", "metal"),
                     "glow": "cfa2ff", "gem": "a855ff"},
             "chest": {"extras": [("bracers", dict(key="leather", plate_key="metal", trim="trim", straps="leather2", glow=True))]}},
    "legendary": {"pal": {"leather": "7a1c1c", "metal": ("e3a73a", "gold"), "trim": ("f3d27a", "gold"), "gem": "ff7a1a"},
                  "chest": {"extras": [("bracers", dict(key="metal", plate_key="metal", trim="trim", gem_=True, pattern="inlay"))]}},
    "mythic": {"pal": {"leather": "2a1a20", "metal": ("3b2b33", "dark"), "trim": ("5e0c18", "metal"), "bone": "d8cfc4",
                       "glow": "ff4a5e", "gem": "e01838", "fur": "2a2226"},
               "chest": {"extras": [("bracers", dict(key="leather", plate_key="metal", trim="trim", glow=True, fur_key="fur",
                                                     spikes="bone"))]}},
    "divine": {"pal": {"leather": "d8ccb0", "metal": ("efd79c", "gold"), "trim": ("fff3c0", "gold"), "glow": "fff6d8",
                       "gem": "86e6ff"},
               "chest": {"extras": [("bracers", dict(key="metal", plate_key="metal", trim="trim", gem_=True, glow=True,
                                                     pattern="inlay", flare=1.2))]}},
}

# cloth wound over the knuckles, a loose end at the wrist: linen, slate blue with a stone bead, black with a violet
# glow, crimson with gold studs, black with red studs and glow, white with gold studs and a sky stone
HAND_WRAPS = {
    "common": {"pal": {"cloth": "d8ccb0"},
               "chest": {"extras": [("hand_wraps", dict(key="cloth"))]}},
    "rare": {"pal": {"cloth": "8aa4c8", "trim": ("cdd6e0", "metal"), "gem": ("2f8fff", "crystal")},
             "chest": {"extras": [("hand_wraps", dict(key="cloth", trim="trim", charm="gem"))]}},
    "epic": {"pal": {"cloth": ("241a36", "cloth"), "glow": "b47bff"},
             "chest": {"extras": [("hand_wraps", dict(key="cloth", glow=True))]}},
    "legendary": {"pal": {"cloth": "9a1f1f", "metal": ("e3a73a", "gold"), "trim": ("e3a73a", "gold")},
                  "chest": {"extras": [("hand_wraps", dict(key="cloth", trim="trim", studs="metal", charm="metal"))]}},
    "mythic": {"pal": {"cloth": ("2a1a20", "cloth"), "metal": ("3b2b33", "dark"), "glow": "ff4a5e"},
               "chest": {"extras": [("hand_wraps", dict(key="cloth", studs="metal", glow=True))]}},
    "divine": {"pal": {"cloth": "f6f2e8", "metal": ("efd79c", "gold"), "trim": ("efd79c", "gold"), "glow": "fff6d8",
                       "gem": ("86e6ff", "crystal")},
               "chest": {"extras": [("hand_wraps", dict(key="cloth", trim="trim", studs="metal", glow=True, charm="gem"))]}},
}

PIECES = {"cloak": CLOAK, "gloves": GLOVES, "capelet": CAPELET, "scarf": SCARF, "bracers": BRACERS, "hand_wraps": HAND_WRAPS}
BACK = ("cloak", "capelet", "scarf")


def designs(pieces=None):
    for piece in pieces or PIECES:
        for grade in GRADES:
            yield MATERIAL[grade] + "_" + piece, grade, PIECES[piece][grade], piece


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


def capelet_icon(grade, d=None, st=None):
    """The capelet from behind: the mantle over the shoulders, the short cape falling from it to a round or pointed
    hem, the clasp at the neck."""
    d = d or CAPELET[grade]
    o = d["chest"]["extras"][0][1]
    st = st or acc.STYLE[grade]
    cv = hp.Canvas(S)
    cloth, lining = col(d, "cloth"), col(d, o.get("lining") or "cloth2")
    kind = d["pal"]["cloth"][1] if isinstance(d["pal"]["cloth"], tuple) else "cloth"
    top, hem = 15, 50
    # a bell from the shoulders, flaring to the hem
    body = hp.poly([(21, top + 4), (43, top + 4), (58, hem - 9), (6, hem - 9)], S)
    if o.get("hem") == "point":
        body |= hp.poly([(6, hem - 10), (58, hem - 10), (32, hem + 5)], S)
    else:
        body |= hp.ellipse(32, hem - 10, 26, 10, S) & (YY > hem - 11)
    if o.get("ragged"):
        teeth = np.ones((S, S), bool)
        for x in range(8, 57, 4):
            teeth &= ~hp.poly([(x - 1.6, hem + 6), (x + 1.6, hem + 6), (x, hem - 5 + (x // 4) % 2 * 3)], S)
        body &= teeth
    turn = body & (XX > 46 + (YY - top) * 0.32) & (YY > top + 8)
    folds = np.sin(XX * 0.8 + np.sin(YY * 0.15) * 1.6) * 0.3 + np.where(XX < 22, 0.12, 0)
    cv.layer(body & ~turn, cloth, kind, seed=3, extra=folds)
    cv.layer(turn, lining, "cloth", seed=4, light_bias=-0.1)
    trim = st["metal"] if o.get("trim", "trim") == "trim" else col(d, o["trim"])
    if not o.get("ragged"):
        rim = body & ~hp.shrink(body, 2) & (YY > top + 12)
        cv.layer(rim, trim, st["mat"], seed=5)
    if o.get("emblem_") == "sun":
        cv.layer(acc.rays(32, 34, 2.8, 7, 8, 0.25) | hp.ellipse(32, 34, 3.4, 3.4, S), st["metal"], st["mat"], seed=6)
    if o.get("emblem_") == "star":
        star = acc.rays(32, 34, 2.4, 8, 4, 0.32, phase=-np.pi / 2) | acc.rays(32, 34, 1.8, 5, 4, 0.4, phase=-np.pi / 4)
        hp.glow_paint(cv.a, star, col(d, o.get("glow_key") or "glow"), halo=0.5, core=True)
    if o.get("runes"):
        edge = body & ~turn & ~hp.shrink(body, 3) & hp.shrink(body, 1) & (YY > top + 10) & ((YY.astype(int) % 3) != 0)
        hp.glow_paint(cv.a, edge, col(d, "glow"), halo=0.35, core=False)
    # the mantle: sloping from the neck over the shoulders, scalloped where it ends
    mantle = hp.poly([(25, top - 3), (39, top - 3), (52, top + 6), (55, top + 11), (9, top + 11), (12, top + 6)], S)
    for x in (14, 23, 32, 41, 50):
        mantle |= hp.ellipse(x, top + 11, 5.2, 3.2, S)
    mantle |= hp.ellipse(32, top - 2, 9, 3.5, S)
    if o.get("fur_key"):
        cv.layer(mantle, col(d, o["fur_key"]), "fur", seed=7)
    else:
        cv.layer(mantle, col(d, o["mantle"]), "cloth", seed=7, light_bias=0.05)
        cv.layer(mantle & ~hp.shrink(mantle, 1) & (YY > top + 9), trim, st["mat"], seed=8)
    cv.layer(hp.ellipse(32, top - 3, 3.6, 3.2, S), st["metal"], st["mat"], seed=9)
    hp.gem(cv.a, 31.5, top - 3.5, 1.7, st["gem"])
    if grade == "divine":
        cv.layer(acc.wing(44, top + 3, 1, 0.9) | acc.wing(20, top + 3, -1, 0.9), acc.WING, "bone", seed=10)
    if grade == "mythic":
        acc.veins(cv, body & ~turn & (YY > hem - 18), st, 12)
    cv.seams(0.3)
    return cv


def scarf_icon(grade, d=None, st=None):
    """A scarf: its loop wound round, the knot, its two ends hanging with their stripes and fringe."""
    d = d or SCARF[grade]
    o = d["chest"]["extras"][0][1]
    st = st or acc.STYLE[grade]
    cv = hp.Canvas(S)
    cloth = col(d, "cloth")
    stripe = col(d, o["stripe"]) if o.get("stripe") else None
    loop = acc.ring_shape(32, 21, 19, 11, 6.2, drop=1.4)
    back = loop & (YY < 19)
    turns = (((XX + YY * 1.6).astype(int) % 7) == 0)
    cv.layer(loop, cloth, "cloth", seed=3, extra=np.where(back, -0.45, 0.0) + np.where(turns, -0.55, 0.0))
    tails = []
    for k, pts in enumerate(([(24, 28), (22, 42), (17, 58)], [(28, 28), (31, 40), (33, 54)])):
        tail = hp.curve(pts, 7.4 - k * 0.6, S)
        end = pts[-1][1]
        cut = YY < end - 1
        if o.get("ragged"):
            teeth = np.zeros((S, S), bool)
            for x in range(0, S, 3):
                teeth |= hp.poly([(x - 1.2, end - 3), (x + 1.2, end - 3), (x, end + 2 - (x // 3) % 2 * 2)], S)
            cut |= teeth
        tails.append(tail & cut)
    for k, tail in enumerate(tails):
        cv.layer(tail, cloth if k == 0 else hp.scale(cloth, 0.86), "cloth", seed=4 + k,
                 extra=np.sin(XX * 1.1 + YY * 0.2) * 0.25)
    if stripe is not None:
        for k, (tail, end) in enumerate(zip(tails, (58, 54))):
            for y in (end - 7, end - 4):
                kind = d["pal"][o["stripe"]][1] if isinstance(d["pal"][o["stripe"]], tuple) else "cloth"
                cv.layer(tail & (YY >= y) & (YY < y + 1.6), stripe, kind, seed=6 + k)
    if not o.get("ragged"):
        fringe = np.zeros((S, S), bool)
        for k, ((ex, ey), w_) in enumerate((((17, 58), 3.4), ((33, 54), 3.0))):
            for x in np.arange(ex - w_, ex + w_ + 0.1, 1.5):
                fringe |= hp.thick_line((x, ey - 1.5), (x - 0.6, ey + 2.6), 0.5, S)
        cv.layer(fringe, cloth, "cloth", seed=8, light_bias=-0.1)
    knot = hp.ellipse(26, 28, 6, 4.6, S)
    cv.layer(knot, hp.scale(cloth, 1.06) if o.get("knot") is None else col(d, o["knot"]), "cloth", seed=9, light_bias=0.1,
             extra=np.where(np.abs(XX - YY * 0.4 - 15) < 0.8, -0.6, 0))
    if o.get("trim"):
        for tail, end in zip(tails, (58, 54)):
            cv.layer(tail & (YY >= end - 2.2), col(d, o["trim"]), st["mat"], seed=10)
    if o.get("glow_key"):
        seam = (hp.curve([(24, 30), (22, 42), (17.5, 54)], 0.9, S) | hp.curve([(28.5, 30), (31, 40), (32.6, 50)], 0.9, S))
        hp.glow_paint(cv.a, seam & (tails[0] | tails[1]), col(d, o["glow_key"]), halo=0.4, core=False)
        hp.glow_paint(cv.a, loop & turns & (YY > 19), col(d, o["glow_key"]), halo=0.3, core=False)
    if grade == "divine":
        cv.layer(acc.wing(48, 17, 1, 0.9) | acc.wing(16, 17, -1, 0.9), acc.WING, "bone", seed=11)
    if grade == "mythic":
        acc.veins(cv, loop & (YY > 19), st, 12)
    cv.seams(0.3)
    return cv


def _bracer(cx, y0, y1, r0, r1, ry=3.0):
    """A bracer's shape seen a little from above: a tapered tube, its elbow opening on top."""
    side = hp.poly([(cx - r0, y0), (cx + r0, y0), (cx + r1, y1), (cx - r1, y1)], S)
    return side | hp.ellipse(cx, y1, r1, ry * r1 / r0, S) | hp.ellipse(cx, y0, r0, ry, S), hp.ellipse(cx, y0, r0 - 1.6, ry - 1.1, S)


def bracers_icon(grade, d=None, st=None):
    """A pair of bracers, one behind the other: leather or steel, a plate with a ridge down the front, straps or rims,
    spikes, a stone."""
    d = d or BRACERS[grade]
    o = d["chest"]["extras"][0][1]
    st = st or acc.STYLE[grade]
    cv = hp.Canvas(S)
    base = col(d, o.get("key", "leather"))
    base_mat = "leather" if o.get("key", "leather") == "leather" else st["mat"]
    trim = col(d, o["trim"]) if o.get("trim") else st["metal"]
    for k, (cx, y0, y1, r0, r1) in enumerate(((41, 9, 44, 10.5, 7.5), (24, 19, 56, 11.5, 8.0))):
        shape, hole = _bracer(cx, y0, y1, r0, r1)
        dim = 0.78 if k == 0 else 1.0
        cv.layer(shape, hp.scale(base, dim), base_mat, seed=3 + k,
                 extra=np.where(XX < cx - r1 * 0.4, 0.15, 0) + np.where(XX > cx + r1 * 0.5, -0.25, 0))
        cv.layer(hole, hp.scale(base, 0.35), "leather", seed=5 + k)
        # the rims at the elbow and the wrist
        rim0 = hp.ellipse(cx, y0, r0, 3.0, S) & ~hole & ~hp.ellipse(cx, y0 - 1.2, r0 - 0.6, 2.2, S)
        rim1 = shape & ~hp.ellipse(cx, y1 - 1.6, r1, 3.0 * r1 / r0, S) & (YY > y1 - 2)
        cv.layer(rim0 | rim1, hp.scale(trim, dim), st["mat"], seed=7 + k)
        if o.get("straps"):
            for t in (0.32, 0.7):
                y = y0 + (y1 - y0) * t
                r = r0 + (r1 - r0) * t
                strap = shape & (np.abs(YY - (y + 2.2 * np.sqrt(np.clip(1 - ((XX - cx) / r) ** 2, 0, 1)))) < 1.3)
                cv.layer(strap, hp.scale(col(d, o["straps"]), dim), "leather", seed=9 + k)
                if k == 1:
                    cv.layer(hp.poly([(cx - r * 0.75, y + 0.2), (cx - r * 0.35, y + 0.6), (cx - r * 0.35, y + 3.6),
                                      (cx - r * 0.75, y + 3.2)], S), trim, st["mat"], seed=11)
        if o.get("plate_key"):
            pl = shape & ~hp.grow(hole, 1) & (np.abs(XX - cx - (YY - y0) * 0.0) < (r0 + (r1 - r0) * np.clip((YY - y0) / (y1 - y0), 0, 1)) * 0.48) \
                & (YY > y0 + 2.5) & (YY < y1 - 1.5)
            ridge = np.abs(XX - cx) < 0.8
            cv.layer(pl, hp.scale(col(d, o["plate_key"]), dim), st["mat"], seed=12 + k,
                     extra=np.where(ridge, 0.9, np.where(XX > cx, -0.3, 0.15)))
            if o.get("pattern") == "inlay" and k == 1:
                hp.engrave(cv.a, pl & ~hp.shrink(pl, 1), 0.35)
        if o.get("studs") and k == 1:
            for t in (0.2, 0.5, 0.8):
                y = y0 + (y1 - y0) * t + 1.5
                hp.rivet(cv.a, cx - (r0 + (r1 - r0) * t) * 0.55, y, trim, 2)
                hp.rivet(cv.a, cx + (r0 + (r1 - r0) * t) * 0.45, y, trim, 2)
        if o.get("glow") and k == 1:
            hp.glow_paint(cv.a, shape & (np.abs(XX - cx) < 0.9) & (YY > y0 + 4) & (YY < y1 - 3), col(d, "glow"), halo=0.4, core=False)
        if o.get("gem_") and k == 1:
            hp.gem(cv.a, cx, (y0 + y1) / 2 + 1, 2.6, st["gem"])
        if o.get("spikes") and k == 1:
            for t in (0.3, 0.62):
                y = y0 + (y1 - y0) * t
                r = r0 + (r1 - r0) * t
                cv.layer(hp.poly([(cx - r + 0.5, y - 2), (cx - r + 0.5, y + 2.2), (cx - r - 6, y - 0.6)], S), col(d, o["spikes"]), "bone", seed=14)
        if o.get("fur_key"):
            fur = hp.ellipse(cx, y0 + 0.5, r0 + 1.6, 3.6, S) & ~hp.ellipse(cx, y0 - 0.8, r0 - 1.2, 2.2, S) & \
                (((XX * 3 + YY).astype(int) % 4) < 3)
            cv.layer(fur, hp.scale(col(d, o["fur_key"]), dim), "fur", seed=15 + k)
    if grade == "epic":
        acc.mark_glow(cv, acc.glyph_marks(_bracer(24, 19, 56, 11.5, 8.0)[0] & (YY > 46), 41, every=7), st)
    if grade == "mythic":
        acc.veins(cv, _bracer(24, 19, 56, 11.5, 8.0)[0] & (YY > 36), st, 42)
    if grade == "divine":
        cv.layer(acc.wing(52, 30, 1, 0.85) | acc.wing(11, 30, -1, 0.85), acc.WING, "bone", seed=16)
    cv.seams(0.3)
    return cv


def wraps_icon(grade, d=None, st=None):
    """A fist wound in cloth from the wrist to the knuckles, the loose end trailing, studs on the knuckles."""
    d = d or HAND_WRAPS[grade]
    o = d["chest"]["extras"][0][1]
    st = st or acc.STYLE[grade]
    cv = hp.Canvas(S)
    cloth = col(d, o.get("key", "cloth"))
    skin = hp.hexc("c4946e")
    knuckles = np.zeros((S, S), bool)
    for x in (21, 28, 35, 42):
        knuckles |= hp.ellipse(x, 15, 4.2, 4.6, S)
    hand = hp.poly([(17, 15), (46, 15), (47, 34), (43, 41), (20, 41), (16, 33)], S) | knuckles
    wrist = hp.poly([(21, 39), (43, 39), (42, 58), (22, 58)], S)
    thumb = hp.curve([(15, 37), (23, 35), (33, 32)], 7.0, S)
    fist = hand | wrist
    turn = ((XX * 0.55 + YY).astype(int) % 5)
    gap = (turn == 4) & (((YY.astype(int) // 5) % 2) == 0)
    cv.layer(fist & gap, skin, "leather", seed=2)
    cv.layer(fist & ~gap, cloth, "cloth", seed=3, extra=np.where(turn == 0, 0.5, np.where(turn == 3, -0.45, 0))
             + np.where(XX > 40, -0.2, 0))
    # the fingers' lines between the knuckles, the thumb folded over them
    for x in (24.5, 31.5, 38.5):
        hp.engrave(cv.a, hp.thick_line((x, 13), (x, 24), 0.7, S) & hand, 0.4)
    cv.layer(thumb, cloth, "cloth", seed=4, light_bias=0.12, extra=np.where(((XX + YY).astype(int) % 4) == 0, -0.4, 0))
    tail = hp.curve([(41, 50), (50, 54), (56, 61)], 3.2, S) & ~wrist
    cv.layer(tail, hp.scale(cloth, 0.9), "cloth", seed=5)
    if o.get("trim"):
        cv.layer(wrist & (YY > 55), col(d, o["trim"]), st["mat"], seed=6)
    if o.get("studs"):
        for x in (21, 28, 35, 42):
            hp.rivet(cv.a, x, 13, col(d, o["studs"]), 3)
    if o.get("charm"):
        hp.gem(cv.a, 56.5, 60, 2.4, col(d, o["charm"]))
    if o.get("glow"):
        hp.glow_paint(cv.a, fist & (turn == 0) & (YY > 22), col(d, "glow"), halo=0.35, core=False)
    if grade == "divine":
        cv.layer(acc.wing(51, 24, 1, 0.85) | acc.wing(12, 24, -1, 0.85), acc.WING, "bone", seed=7)
    if grade == "mythic":
        acc.veins(cv, wrist, st, 8)
    cv.seams(0.3)
    return cv


ICON = {"cloak": cloak_icon, "gloves": gloves_icon, "capelet": capelet_icon, "scarf": scarf_icon, "bracers": bracers_icon,
        "hand_wraps": wraps_icon}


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
    only = [a for a in sys.argv[1:] if a in PIECES]
    pieces = only or list(PIECES)
    rows = {p: [] for p in pieces}
    worn = {p: [] for p in pieces}
    for k, (name, grade, design, piece) in enumerate(designs(pieces)):
        res = armor_worn.Worn(design).build()
        img = acc.dress(ICON[piece](grade), grade, seed=41 + k)
        rows[piece].append(np.asarray(img))
        if preview is None:
            write(name, res)
            acc.write(name, img, grade)
        else:
            views = ("bl", "back", "fl") if piece in BACK else ("fl", "front", "fr")
            worn[piece].append(np.concatenate(ap.render_views(name, views, (220, 330), tex=(res[1], res[2]), parts=res["parts"],
                                                              target=(0, 15, 0)), axis=1))
    if preview:
        icons = np.concatenate([np.concatenate(rows[p], axis=1) for p in pieces], axis=0)
        bg = Image.new("RGBA", (icons.shape[1], icons.shape[0]), (24, 26, 38, 255))
        bg.alpha_composite(Image.fromarray(icons))
        bg.resize((bg.width * 3, bg.height * 3), Image.NEAREST).save(preview)
        for p in pieces:
            Image.fromarray(np.concatenate(worn[p], axis=0)).save(preview.replace(".png", "_%s.png" % p))
        print("preview", preview)
    else:
        print("wrote", len(GRADES) * len(pieces), "back and hands pieces")


if __name__ == "__main__":
    main()
