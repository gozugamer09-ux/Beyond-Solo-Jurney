#!/usr/bin/env python3
"""
The pack wolf's coat (Call of the Pack, skill/PackWolf): the gate hound's painted skin (gloomfang_plain, made by
gen_enemy_assets.py) turned into a tawny wolf with a cream ruff, its glowing eyes and markings in the wildcaller's
green, so a hunter's own wolves are never taken for the gate's grey hounds. Same model and UVs as the hound.

    python3 tools/gen_pack_wolf.py        # -> textures/entity/pack_wolf.png and pack_wolf_glowmask.png

Needs: pillow, numpy.
"""
import os

import numpy as np
from PIL import Image

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
TEX = os.path.join(ROOT, "src", "main", "resources", "assets", "beyondsolo", "textures", "entity")

# the coat, dark to light: umber under the fur, tawny on it, cream at the tips and on the ruff
COAT = [(0.0, (34, 24, 18)), (0.22, (78, 52, 32)), (0.5, (146, 100, 58)), (0.78, (204, 168, 116)), (1.0, (240, 224, 190))]
# the wildcaller's green (job/Subclass WILDCALLER, 0x9BD06A), brightened for the glow
GREEN = np.array([155, 208, 106], dtype=np.float32)


def coat(lum):
    """The coat colour for each luminance (0..1)."""
    out = np.zeros(lum.shape + (3,), dtype=np.float32)
    for (a, ca), (b, cb) in zip(COAT, COAT[1:]):
        t = np.clip((lum - a) / (b - a), 0, 1)[..., None]
        inside = ((lum >= a) & (lum <= b))[..., None]
        out = np.where(inside, np.array(ca) * (1 - t) + np.array(cb) * t, out)
    return out


def main():
    src = np.asarray(Image.open(os.path.join(TEX, "gloomfang_plain.png")).convert("RGBA")).astype(np.float32)
    glow = np.asarray(Image.open(os.path.join(TEX, "gloomfang_plain_glowmask.png")).convert("RGBA")).astype(np.float32)
    rgb, alpha = src[..., :3], src[..., 3:]
    lum = (0.299 * rgb[..., 0] + 0.587 * rgb[..., 1] + 0.114 * rgb[..., 2]) / 255.0
    # the hound's fur is grey-blue from dark to near white: stretch it a little so the coat has some depth
    lum = np.clip((lum - 0.08) / 0.84, 0, 1) ** 0.95
    out = coat(lum)
    # the mouth stays red
    red = (rgb[..., 0] > rgb[..., 1] + 40) & (rgb[..., 0] > rgb[..., 2] + 40)
    out = np.where(red[..., None], rgb, out)
    # where the hound glowed (eyes, markings, the crystals along its back) the wolf glows green
    glowing = glow[..., 3] > 0
    glum = (0.299 * glow[..., 0] + 0.587 * glow[..., 1] + 0.114 * glow[..., 2]) / 255.0
    green = np.clip(GREEN[None, None, :] * (0.55 + 0.6 * glum[..., None]), 0, 255)
    out = np.where(glowing[..., None], green, out)
    Image.fromarray(np.concatenate([out, alpha], axis=-1).round().astype(np.uint8), "RGBA").save(os.path.join(TEX, "pack_wolf.png"))
    gl = np.concatenate([green, glow[..., 3:]], axis=-1)
    gl[~glowing] = 0
    Image.fromarray(gl.round().astype(np.uint8), "RGBA").save(os.path.join(TEX, "pack_wolf_glowmask.png"))
    print("pack_wolf.png, pack_wolf_glowmask.png")


if __name__ == "__main__":
    main()
