#!/usr/bin/env python3
"""
Art for the sixteen relics (equip/Relic.java): named accessories painted like the accessories of their design
(tools/gen_accessory_assets.py, tools/gen_cloaks_gloves.py) in colours of their own. Each relic names the design it is
worn as, the grade whose ornaments it carries ("look": wings for divine, veins for mythic, rays for legendary) and its
metal, gem and glow; its real grade still picks the light sweep of its icon.

    undaunted_torc        blackened iron, an ember at its heart
    ravenous_amulet       gold round a violet orb that drinks the light
    wellspring_hoop       silver, a drop of spring water
    serpent_saint_cuff    old bronze coiled round a jade stone
    headsman_band         plain steel and a red stone
    stormborn_ring        blue silver holding a storm
    shadow_court_signet   black iron, a violet seal
    quicksilver_bangle    bright, liquid silver
    blood_pact_chain      dark links and a blood stone
    duskwalker_cloak      a ragged dusk-grey cloak, hood down; worn model too
    dread_mantle          black and gold with a fur mantle and a sun of dread; worn model too
    cutthroat_gauntlets   blackened gauntlets with claws and a red glow; worn model too
    hawkeye_grips         an archer's brown leather and amber gold; worn model too
    crimson_king_*        the Citadel lord's regalia: black iron, crimson stones, gold glow (pendant, earring, ring)

Writes textures/item/<id>.png (+ .mcmeta), models/item/<id>.json, and for the cloaks and gloves
textures/models/armor/<id>_layer_1.png and models/armor/<id>.json.

Run from the repo root:  python3 tools/gen_relic_assets.py [--preview out.png]     Needs: pillow, numpy.
"""
import os
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, os.path.dirname(__file__))
import armor_preview as ap  # noqa: E402
import armor_worn  # noqa: E402
import gen_accessory_assets as acc  # noqa: E402
import gen_cloaks_gloves as cg  # noqa: E402
import hd_paint as hp  # noqa: E402


def style(metal, mat, gem, glow, accent, accent2=None):
    return dict(metal=hp.hexc(metal), mat=mat, gem=hp.hexc(gem), glow=hp.hexc(glow) if glow else None,
                accent=hp.hexc(accent), accent2=hp.hexc(accent2) if accent2 else None)


CRIMSON = style("3a1c22", "dark_metal", "ff1a3a", "ffb24a", "ff2a4a", "ffd27a")

# id: (design, real grade, look grade, style)
JEWELRY = {
    "undaunted_torc": ("torc", "mythic", "mythic", style("4a3f3a", "dark_metal", "ff7a2a", "ffb060", "ff8a3d", "ffd3a0")),
    "ravenous_amulet": ("amulet", "divine", "divine", style("c9a24a", "gold", "a64cff", "e2b8ff", "c77dff", "ffffff")),
    "wellspring_hoop": ("hoop", "legendary", "rare", style("dfe8f0", "metal", "3fd8ff", "aef4ff", "5ee0ff")),
    "serpent_saint_cuff": ("ear_cuff", "mythic", "legendary", style("a0743a", "gold", "2fc070", "9cffb8", "5fe08a", "e8ffd0")),
    "headsman_band": ("band", "legendary", "rare", style("8d939c", "metal", "c41e1e", "ff7a7a", "ff5a5a")),
    "stormborn_ring": ("ring", "mythic", "legendary", style("b8c8d8", "metal", "6fc8ff", "dff4ff", "8fd8ff", "ffffff")),
    "shadow_court_signet": ("signet", "divine", "epic", style("2c2638", "dark_metal", "8a5cff", "c2a8ff", "9d7bff", "e0d4ff")),
    "quicksilver_bangle": ("bangle", "legendary", "rare", style("eef3f8", "metal", "cfe4ff", "ffffff", "d9e6f2")),
    "blood_pact_chain": ("chain", "mythic", "mythic", style("3a2226", "dark_metal", "c0102a", "ff3a4a", "e0303f", "ff9a9a")),
    "crimson_king_pendant": ("pendant", "divine", "mythic", CRIMSON),
    "crimson_king_earring": ("earring", "divine", "mythic", CRIMSON),
    "crimson_king_ring": ("ring", "divine", "mythic", CRIMSON),
}

# id: (piece, real grade, look grade, style, design) - designs as in tools/gen_cloaks_gloves.py
WORN = {
    "duskwalker_cloak": ("cloak", "legendary", "rare", style("8a9bb8", "metal", "9fb4d8", "c8d6f0", "8a9bb8"),
                         {"pal": {"cloth": "3a4458", "cloth2": "2a3242", "lining": "56647e", "trim": ("8a9bb8", "metal"), "gem": "9fb4d8"},
                          "chest": {"extras": [("cloak", dict(key="cloth", trim="trim", lining="lining", length=19, ragged=True,
                                                              clasp="trim", hood=True))]}}),
    "dread_mantle": ("cloak", "divine", "divine", style("d8a940", "gold", "ffb020", "ffcf4a", "ffcf4a", "ffe9a0"),
                     {"pal": {"cloth": ("151216", "cloth"), "cloth2": "2a2024", "lining": "5a1a12", "trim": ("d8a940", "gold"),
                              "fur": "3a302a", "glow": "ffcf4a", "gem": "ffb020"},
                      "chest": {"extras": [("cloak", dict(key="cloth", trim="trim", lining="lining", emblem_="sun", length=20,
                                                          clasp="trim", mantle="cloth", fur_key="fur"))]}}),
    "cutthroat_gauntlets": ("gloves", "mythic", "mythic", style("3a3034", "dark_metal", "ff2040", "ff4060", "ff4060", "ffa0b0"),
                         {"pal": {"leather": "2a1418", "metal": ("3a3034", "dark"), "trim": ("7a1424", "dark"), "bone": "e0d6c8",
                                  "glow": "ff4060", "gem": "ff2040"},
                          "chest": {"extras": [("gloves", dict(key="leather", plate_key="metal", trim="trim", cuff="metal",
                                                               cuff_trim="trim", glow=True, claws="bone"))]}}),
    "hawkeye_grips": ("gloves", "legendary", "legendary", style("c8a050", "gold", "ffb030", "ffe08a", "ffd27a"),
                      {"pal": {"leather": "7a5a34", "leather2": "5a4026", "metal": ("c8a050", "gold"), "trim": ("e8c070", "gold"),
                               "cloth": "4a5a3a", "gem": "ffb030"},
                       "chest": {"extras": [("gloves", dict(key="leather", plate_key="metal", trim="trim", cuff="leather2",
                                                            cuff_trim="trim", studs=True, wraps="cloth", gem_=True))]}}),
}


def jewelry_icon(rid, seed):
    """The design's painter with the relic's colours standing in for its look grade's."""
    design, grade, look, st = JEWELRY[rid]
    saved = acc.STYLE[look]
    acc.STYLE[look] = st
    try:
        return acc.dress(acc.DRAW[design](look), look, seed=seed)
    finally:
        acc.STYLE[look] = saved


def worn_icon(rid, seed):
    piece, grade, look, st, design = WORN[rid]
    saved = acc.STYLE[look]
    acc.STYLE[look] = st
    try:
        cv = cg.ICON[piece](look, d=design, st=st)
        return acc.dress(cv, look, seed=seed)
    finally:
        acc.STYLE[look] = saved


def main():
    preview = sys.argv[sys.argv.index("--preview") + 1] if "--preview" in sys.argv else None
    icons, worn = [], []
    for k, rid in enumerate(list(JEWELRY) + list(WORN)):
        if rid in JEWELRY:
            img, grade = jewelry_icon(rid, 61 + k), JEWELRY[rid][1]
        else:
            img, grade = worn_icon(rid, 61 + k), WORN[rid][1]
            piece, _, _, _, design = WORN[rid]
            res = armor_worn.Worn(design).build()
            if preview is None:
                cg.write(rid, res)
            else:
                views = ("bl", "back", "fl") if piece == "cloak" else ("fl", "front", "fr")
                worn.append(np.concatenate(ap.render_views(rid, views, (220, 330), tex=(res[1], res[2]), parts=res["parts"],
                                                           target=(0, 15, 0)), axis=1))
        icons.append(np.asarray(img))
        if preview is None:
            acc.write(rid, img, grade)
    if preview:
        S = acc.S
        sheet = Image.new("RGBA", (8 * (S + 8) + 8, 2 * (S + 8) + 8), (24, 26, 38, 255))
        for i, a in enumerate(icons):
            sheet.alpha_composite(Image.fromarray(a), (8 + (i % 8) * (S + 8), 8 + (i // 8) * (S + 8)))
        sheet.resize((sheet.width * 3, sheet.height * 3), Image.NEAREST).save(preview)
        Image.fromarray(np.concatenate(worn, axis=0)).save(preview.replace(".png", "_worn.png"))
        print("preview", preview)
    else:
        print("wrote", len(icons), "relics")


if __name__ == "__main__":
    main()
