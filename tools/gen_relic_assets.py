#!/usr/bin/env python3
"""
Art for the thirty-two relics (equip/Relic.java): named accessories painted like the accessories of their design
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
    hearthfire_shard      an ember-orange shard in blackened copper wire
    huntmaster_fangs      ivory fangs on old bronze, a blood-amber stone
    sealkeeper_talisman   a pale gold tablet cut with a sea-green seal, on a teal cord
    windrider_feather     a white feather fading to sky blue, on silver
    nightwatch_tassel     midnight-blue silver strands on a dark cord
    stargazer_stud        a star-blue stone in white silver, winged
    vipers_coil           a green bronze viper with venom-green eyes
    beastclaw_ring        dark iron claws round an amber stone
    thornwoven_ring       living wood, leaves and a green bud
    pilgrim_beads         wooden prayer beads and sand-gold stones
    ironbreaker_cuff      bare steel spikes round a forge-hot stone
    wanderer_charms       silver charms and a citrine stone
    galewind_scarf        a long, ragged sea-white scarf with a teal stripe and a wind-green glow; worn model too
    bannerbearer_capelet  a banner-blue capelet, white mantle, gold sun; worn model too
    fencer_bracers        polished steel plates on red leather; worn model too
    ironfist_wraps        grey linen wraps, dark iron studs, an ember glow; worn model too

Writes textures/item/<id>.png (+ .mcmeta), models/item/<id>.json, and for the pieces worn on the back or hands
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

# id: (design, real grade, look grade, style[, the look grade's cord, bone or feather colours replaced])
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
    "hearthfire_shard": ("shard_pendant", "legendary", "legendary", style("5a3a2a", "dark_metal", "ff7a2a", "ffc070", "ff8a3d", "ffd8a0")),
    "huntmaster_fangs": ("fang_necklace", "mythic", "mythic", style("7a5a3a", "gold", "c83a1a", "ffb070", "e8d9b0", "fff2d0"),
                         {"BONE": "f0e6cc"}),
    "sealkeeper_talisman": ("talisman", "legendary", "legendary", style("c8b888", "gold", "7fe0c8", "c8fff0", "7fe0c8", "e8fff8"),
                            {"CORD": "1f5a50"}),
    "windrider_feather": ("feather_earring", "legendary", "legendary", style("dfe8f0", "metal", "bfe8ff", "ffffff", "bfe8ff", "ffffff"),
                          {"FEATHER": ("eef6ff", "7fb8e0"), "BONE": "f4f8ff"}),
    "nightwatch_tassel": ("tassel_earring", "legendary", "epic", style("3a4670", "dark_metal", "8fa8ff", "c8d4ff", "8fa8ff", "e0e8ff"),
                          {"CORD": "1a2448"}),
    "stargazer_stud": ("stud", "divine", "divine", style("e8ecf8", "metal", "b8c8ff", "ffffff", "b8c8ff", "ffffff")),
    "vipers_coil": ("serpent_ring", "legendary", "legendary", style("3a5a2a", "dark_metal", "6fe06f", "c8ffb0", "6fe06f", "e0ffd0")),
    "beastclaw_ring": ("claw_ring", "mythic", "mythic", style("4a3a30", "dark_metal", "ff9a5a", "ffc08a", "ff9a5a", "ffe0c0")),
    "thornwoven_ring": ("thorn_ring", "legendary", "legendary", style("4f6a2a", "wood", "9ad35a", "d8ffa0", "9ad35a", "e8ffc8")),
    "pilgrim_beads": ("bead_bracelet", "legendary", "legendary", style("8a6a46", "wood", "e0c890", "fff0c0", "e0c890", "fff8e0"),
                      {"CORD": "6a4630"}),
    "ironbreaker_cuff": ("spiked_cuff", "mythic", "mythic", style("9aa4b0", "metal", "ff6a3a", "ffb080", "c0c8d0", "ffffff")),
    "wanderer_charms": ("charm_bracelet", "legendary", "legendary", style("dfe4ea", "metal", "ffd86a", "fff0b0", "ffd86a", "fff8e0")),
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
    "galewind_scarf": ("scarf", "mythic", "mythic", style("dfe8f0", "metal", "9ff0e0", "9ff0e0", "9ff0e0", "e8fff8"),
                       {"pal": {"cloth": "d8efe8", "stripe": ("4fb8a8", "cloth"), "trim": ("dfe8f0", "metal"), "glow": "9ff0e0"},
                        "chest": {"extras": [("neck_scarf", dict(key="cloth", trim="trim", length=15, stripe="stripe", ragged=True,
                                                                 glow_key="glow"))]}}),
    "bannerbearer_capelet": ("capelet", "divine", "divine", style("e8c060", "gold", "ffe28a", "ffe28a", "ffe28a", "fff6d0"),
                             {"pal": {"cloth": "1f3a7a", "cloth2": "f6f2e8", "lining": "efd79c", "trim": ("e8c060", "gold"),
                                      "glow": "ffe28a", "gem": "ffe28a"},
                              "chest": {"extras": [("capelet", dict(key="cloth", trim="trim", lining="lining", length=11, hem="point",
                                                                    emblem_="sun", glow_key="glow", mantle="cloth2"))]}}),
    "fencer_bracers": ("bracers", "legendary", "legendary", style("dfe4ea", "metal", "ff6a5a", "ffc0a0", "ffc0a0", "fff0e8"),
                       {"pal": {"leather": "6e1e22", "leather2": "4a1418", "metal": ("aab2bc", "metal"), "trim": ("e8c070", "gold"),
                                "gem": "ff6a5a"},
                        "chest": {"extras": [("bracers", dict(key="leather", plate_key="metal", trim="trim", straps="leather2",
                                                              gem_=True))]}}),
    "ironfist_wraps": ("hand_wraps", "mythic", "mythic", style("9aa4b0", "metal", "ff6a4a", "ff6a4a", "ff6a4a", "ffc0a0"),
                       {"pal": {"cloth": ("7a726a", "cloth"), "metal": ("5a6068", "dark"), "trim": ("8d939c", "metal"), "glow": "ff6a4a"},
                        "chest": {"extras": [("hand_wraps", dict(key="cloth", trim="trim", studs="metal", glow=True))]}}),
}


def jewelry_icon(rid, seed):
    """The design's painter with the relic's colours standing in for its look grade's."""
    design, grade, look, st, *more = JEWELRY[rid]
    tables = {name: getattr(acc, name) for name in (more[0] if more else {})}
    saved = acc.STYLE[look], {name: t[look] for name, t in tables.items()}
    acc.STYLE[look] = st
    for name, t in tables.items():
        v = more[0][name]
        t[look] = hp.hexc(v) if isinstance(v, str) else v
    try:
        return acc.dress(acc.DRAW[design](look), look, seed=seed)
    finally:
        acc.STYLE[look] = saved[0]
        for name, t in tables.items():
            t[look] = saved[1][name]


def worn_icon(rid, seed):
    piece, grade, look, st, design = WORN[rid]
    saved = acc.STYLE[look]
    acc.STYLE[look] = st
    try:
        cv = cg.ICON[piece](look, d=design, st=st)
        return acc.dress(cv, look, seed=seed)
    finally:
        acc.STYLE[look] = saved


# the first round's sixteen (12 jewelry, 4 worn) come first so they keep the seeds they were painted with
ORDER = list(JEWELRY)[:12] + list(WORN)[:4] + list(JEWELRY)[12:] + list(WORN)[4:]


def main():
    preview = sys.argv[sys.argv.index("--preview") + 1] if "--preview" in sys.argv else None
    icons, worn = [], []
    for k, rid in enumerate(ORDER):
        if rid in JEWELRY:
            img, grade = jewelry_icon(rid, 61 + k), JEWELRY[rid][1]
        else:
            img, grade = worn_icon(rid, 61 + k), WORN[rid][1]
            piece, _, _, _, design = WORN[rid]
            res = armor_worn.Worn(design).build()
            if preview is None:
                cg.write(rid, res)
            else:
                views = ("bl", "back", "fl") if piece in cg.BACK else ("fl", "front", "fr")
                worn.append(np.concatenate(ap.render_views(rid, views, (220, 330), tex=(res[1], res[2]), parts=res["parts"],
                                                           target=(0, 15, 0)), axis=1))
        icons.append(np.asarray(img))
        if preview is None:
            acc.write(rid, img, grade)
    if preview:
        S = acc.S
        rows = (len(icons) + 7) // 8
        sheet = Image.new("RGBA", (8 * (S + 8) + 8, rows * (S + 8) + 8), (24, 26, 38, 255))
        for i, a in enumerate(icons):
            sheet.alpha_composite(Image.fromarray(a), (8 + (i % 8) * (S + 8), 8 + (i // 8) * (S + 8)))
        sheet.resize((sheet.width * 3, sheet.height * 3), Image.NEAREST).save(preview)
        Image.fromarray(np.concatenate(worn, axis=0)).save(preview.replace(".png", "_worn.png"))
        print("preview", preview)
    else:
        print("wrote", len(icons), "relics")


if __name__ == "__main__":
    main()
