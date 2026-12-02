#!/usr/bin/env python3
"""Generates data/beyondsolo/structure/association_hall.nbt: the Hunter Association's hall, the heart of a village.

The hall is the village's centre piece (evaluation/VillageInjector puts it in the town centre pools). It holds the
Evaluation Crystal under a glass dome and gives each of the association's people a counter or a room of their own:

    front (north)        plaza: steps, braziers, lamp posts, banners, the village bell
                         portico with four columns and a pediment with the association's mark
    lobby (double high)  RECEPTION counter (contracts, permits) on the west side, benches and the notice wall east
    west front room      the EXCHANGE (the shop) behind its counter
    east front room      DISPATCH (porters and hunters for hire) behind its desk
    rotunda (centre)     the crystal on its dais, glowing lines in the floor, a gallery round it, the glass dome
    west wing            the REGISTRY (rank exam, standing, the national hunters)
    east wing            GUILD RELATIONS (the great guilds' offers)
    back                 the gate BROKER's back room (a door of its own outside), the back hall and the stairs
    upstairs             the gallery, the archive, the records hall, the guild hall of banners, a meeting room

Where each person stands is written into the crystal's block entity ("Stations": desk, offset from the crystal,
facing, all in the template's frame, where the hall's front is north) so the game can man the desks however the hall
was turned (association/HallLayout). The crystal's FACING (north here) turns with the hall and tells which way.

Run from the repo root:   python3 tools/gen_association_hall.py          (writes the structure)
                          python3 tools/gen_association_hall.py --plan   (also prints the floor plans)
Edit the layout below, or build it in game and save it with a structure block instead (keep the crystal's
block entity data then).
"""
import argparse
import gzip
import math
import os
import struct

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
OUT = os.path.join(ROOT, "src", "main", "resources", "data", "beyondsolo", "structure", "association_hall.nbt")

# ---------------------------------------------------------------------------------------------------- NBT writing

TAG_END, TAG_BYTE, TAG_INT, TAG_STRING, TAG_LIST, TAG_COMPOUND = 0, 1, 3, 8, 9, 10


class Byte(int):
    pass


def w_str(s):
    b = s.encode("utf-8")
    return struct.pack(">H", len(b)) + b


def tag_type(v):
    if isinstance(v, dict):
        return TAG_COMPOUND
    if isinstance(v, list):
        return TAG_LIST
    if isinstance(v, str):
        return TAG_STRING
    if isinstance(v, Byte):
        return TAG_BYTE
    if isinstance(v, int):
        return TAG_INT
    raise TypeError(v)


def payload(v):
    t = tag_type(v)
    if t == TAG_COMPOUND:
        out = b""
        for k, x in v.items():
            out += bytes([tag_type(x)]) + w_str(k) + payload(x)
        return out + bytes([TAG_END])
    if t == TAG_LIST:
        et = tag_type(v[0]) if v else TAG_END
        return bytes([et]) + struct.pack(">i", len(v)) + b"".join(payload(x) for x in v)
    if t == TAG_STRING:
        return w_str(v)
    if t == TAG_BYTE:
        return struct.pack(">b", v)
    return struct.pack(">i", v)


# ---------------------------------------------------------------------------------------------------- the grid

W, H, D = 41, 40, 41
CX, CZ = 20, 25          # the rotunda's middle: the crystal's column
FLOOR, UP, ROOF = 2, 8, 14   # floor blocks of the ground floor and the upper floor, and the roof
G0, G1 = 3, 7            # ground floor: where people stand, and the last block of air under the ceiling
U0, U1 = 9, 13           # upper floor
DRUM = 21                # the top course of the rotunda's drum; the dome rises from it

AIR = "minecraft:air"
blocks = {}


def put(x, y, z, name, props=None, nbt=None):
    if 0 <= x < W and 0 <= y < H and 0 <= z < D:
        blocks[(x, y, z)] = (name, dict(props or {}), nbt)


def name_at(x, y, z):
    b = blocks.get((x, y, z))
    return b[0] if b else None


def fill(x0, y0, z0, x1, y1, z1, name, props=None):
    for x in range(min(x0, x1), max(x0, x1) + 1):
        for y in range(min(y0, y1), max(y0, y1) + 1):
            for z in range(min(z0, z1), max(z0, z1) + 1):
                put(x, y, z, name, props)


def air(x0, y0, z0, x1, y1, z1):
    fill(x0, y0, z0, x1, y1, z1, AIR)


for x in range(W):
    for y in range(H):
        for z in range(D):
            put(x, y, z, AIR)

# ---------------------------------------------------------------------------------------------------- materials

M = "minecraft:"
DS_TILES, DS_BRICKS, DS_POLISHED, DS_CHISELED = M + "deepslate_tiles", M + "deepslate_bricks", M + "polished_deepslate", M + "chiseled_deepslate"
Q_BRICKS, Q_SMOOTH, Q_PILLAR, Q_CHISELED = M + "quartz_bricks", M + "smooth_quartz", M + "quartz_pillar", M + "chiseled_quartz_block"
PANE, GLASS = M + "light_blue_stained_glass_pane", M + "light_blue_stained_glass"
OAK_PLANKS = M + "dark_oak_planks"
PAVE, PAVE_EDGE = M + "polished_andesite", M + "stone_bricks"
LIGHT = M + "light"


def stairs(kind, facing, half="bottom"):
    return (M + kind + "_stairs", {"facing": facing, "half": half, "shape": "straight", "waterlogged": "false"})


def slab(kind, typ="bottom"):
    return (M + kind + "_slab", {"type": typ, "waterlogged": "false"})


def putb(x, y, z, block, nbt=None):
    put(x, y, z, block[0], block[1], nbt)


def light(x, y, z, level=15):
    if name_at(x, y, z) == AIR:
        put(x, y, z, LIGHT, {"level": str(level), "waterlogged": "false"})


OPP = {"north": "south", "south": "north", "east": "west", "west": "east"}

# ---------------------------------------------------------------------------------------------------- shapes


def octagon(dx, dz, a, b):
    """A cell of the octagon |dx|,|dz| <= a with its corners cut at |dx|+|dz| <= b."""
    return abs(dx) <= a and abs(dz) <= a and abs(dx) + abs(dz) <= b


def in_rotunda_wall(x, z):
    dx, dz = x - CX, z - CZ
    return octagon(dx, dz, 8, 11) and not octagon(dx, dz, 7, 10)


def in_rotunda(x, z):
    return octagon(x - CX, z - CZ, 7, 10)


# The building's body (walls included) and the portico in front of it.
BX0, BX1, BZ0, BZ1 = 2, 38, 9, 38
PX0, PX1, PZ0 = 12, 28, 6


def in_body(x, z):
    return BX0 <= x <= BX1 and BZ0 <= z <= BZ1


# Rooms: name -> (x0, x1, z0, z1, y0, y1) of their air (inclusive).
ROOMS = {
    "lobby": (13, 27, 10, 16, G0, U1),
    "exchange": (3, 11, 10, 16, G0, G1),
    "dispatch": (29, 37, 10, 16, G0, G1),
    "registry": (3, 10, 18, 31, G0, G1),
    "guilds": (30, 37, 18, 32, G0, G1),
    "broker": (3, 13, 34, 37, G0, G1),
    "backhall": (16, 37, 34, 37, G0, G1),
    "archive": (3, 11, 10, 16, U0, U1),
    "meeting": (29, 37, 10, 16, U0, U1),
    "records": (3, 10, 18, 32, U0, U1),
    "guildhall": (30, 37, 18, 32, U0, U1),
    "upback": (3, 37, 34, 37, U0, U1),
}
ROOM_FLOOR = {
    "lobby": None,  # its own checker
    "exchange": OAK_PLANKS, "dispatch": OAK_PLANKS, "registry": OAK_PLANKS, "guilds": OAK_PLANKS,
    "broker": M + "spruce_planks", "backhall": DS_TILES,
    "archive": OAK_PLANKS, "meeting": OAK_PLANKS, "records": OAK_PLANKS, "guildhall": OAK_PLANKS, "upback": OAK_PLANKS,
}
room_of = {}

# ---------------------------------------------------------------------------------------------------- 1. ground

# the plaza: andesite paving, a stone brick border and a dark walk from the street to the steps
for x in range(W):
    for z in range(D):
        edge = x in (0, W - 1) or z in (0, D - 1)
        put(x, 0, z, PAVE_EDGE if edge else PAVE)
for x in range(17, 24):
    for z in range(0, 4):
        put(x, 0, z, DS_TILES if x in (17, 23) else DS_POLISHED)
# a ring of tiles round the building's foot
for x in range(BX0 - 1, BX1 + 2):
    for z in (BZ0 - 1, BZ1 + 1):
        if not (PX0 <= x <= PX1 and z == BZ0 - 1):
            put(x, 0, z, DS_TILES)
for z in range(BZ0 - 1, BZ1 + 2):
    for x in (BX0 - 1, BX1 + 1):
        put(x, 0, z, DS_TILES)

# the podium under the building and the portico
fill(BX0, 1, BZ0, BX1, FLOOR, BZ1, DS_TILES)
fill(PX0, 1, PZ0, PX1, FLOOR, BZ0 - 1, DS_TILES)
# steps up to the portico: two rises the whole width of the portico
for x in range(PX0 + 1, PX1):
    putb(x, 1, PZ0 - 2, stairs("polished_deepslate", "north"))
    put(x, 1, PZ0 - 1, DS_POLISHED)
    putb(x, 2, PZ0 - 1, stairs("polished_deepslate", "north"))
for z in (PZ0 - 2, PZ0 - 1):
    put(PX0, 1, z, DS_TILES)
    put(PX1, 1, z, DS_TILES)
    if z == PZ0 - 1:
        put(PX0, 2, z, DS_TILES)
        put(PX1, 2, z, DS_TILES)

# ---------------------------------------------------------------------------------------------------- 2. the body

# solid walls everywhere in the body up to the roof, then the rooms are carved out of it
fill(BX0, G0, BZ0, BX1, ROOF, BZ1, Q_BRICKS)
for name, (x0, x1, z0, z1, y0, y1) in ROOMS.items():
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            for y in range(y0, y1 + 1):
                put(x, y, z, AIR)
                room_of[(x, y, z)] = name
            floor_y = y0 - 1
            mat = ROOM_FLOOR[name]
            if mat:
                put(x, floor_y, z, mat)

# the rotunda: hollow from the floor to the top of its drum
for x in range(W):
    for z in range(D):
        if in_rotunda(x, z):
            for y in range(G0, DRUM + 1):
                put(x, y, z, AIR)
                room_of[(x, y, z)] = "rotunda"
        elif in_rotunda_wall(x, z):
            for y in range(G0, DRUM + 1):
                put(x, y, z, Q_SMOOTH)

# ---------------------------------------------------------------------------------------------------- 3. openings


def opening(x0, y0, z0, x1, y1, z1, room):
    for x in range(min(x0, x1), max(x0, x1) + 1):
        for y in range(min(y0, y1), max(y0, y1) + 1):
            for z in range(min(z0, z1), max(z0, z1) + 1):
                put(x, y, z, AIR)
                room_of[(x, y, z)] = room


# front door, the lobby's arch into the rotunda, the side doors of the lobby
opening(18, G0, BZ0, 22, 7, BZ0, "lobby")
opening(18, G0, 17, 22, 7, 17, "rotunda")
opening(12, G0, 11, 12, 5, 12, "exchange")
opening(28, G0, 11, 28, 5, 12, "dispatch")
# the rotunda's side arches into the registry and guild relations, and the back arch
opening(11, G0, 24, 12, 6, 26, "registry")
opening(28, G0, 24, 29, 6, 26, "guilds")
opening(19, G0, 33, 21, 6, 33, "backhall")
# the broker: a door of their own outside, and a narrow one from the back hall
opening(14, G0, 35, 15, 4, 35, "broker")
opening(11, G0, BZ1, 11, 4, BZ1, "broker")
# the back door onto the plaza behind
opening(19, G0, BZ1, 21, 6, BZ1, "backhall")
# upstairs: the gallery's doors, and doors between the upper rooms
opening(11, U0, 24, 12, 11, 26, "records")
opening(28, U0, 24, 29, 11, 26, "guildhall")
opening(19, U0, 33, 21, 11, 33, "upback")
opening(6, U0, 17, 7, 10, 17, "archive")
opening(33, U0, 17, 34, 10, 17, "meeting")
opening(6, U0, 33, 7, 10, 33, "records")
opening(33, U0, 33, 34, 10, 33, "guildhall")
# the gallery looks out over the lobby through the drum's north face
opening(18, U0, 17, 22, 12, 17, "rotunda")

# ---------------------------------------------------------------------------------------------------- 4. the rotunda

# floor: polished deepslate with a medallion, glowing lines (glass over sea lanterns) and a raised dais
for x in range(W):
    for z in range(D):
        dx, dz = x - CX, z - CZ
        if not in_rotunda(x, z):
            continue
        mat = DS_POLISHED
        ring = octagon(dx, dz, 6, 8) and not octagon(dx, dz, 5, 7)
        if ring:
            mat = M + "chiseled_tuff_bricks"
        radial = (dx == 0 or dz == 0 or abs(dx) == abs(dz)) and not octagon(dx, dz, 3, 4)
        if radial:
            mat = GLASS
            put(x, 1, z, M + "sea_lantern")
        put(x, FLOOR, z, mat)
# the dais: one step up, steps all round, the crystal in the middle
for x in range(CX - 3, CX + 4):
    for z in range(CZ - 3, CZ + 4):
        dx, dz = x - CX, z - CZ
        if not octagon(dx, dz, 3, 4):
            continue
        put(x, FLOOR, z, DS_POLISHED)
        edge = not octagon(dx, dz, 2, 3)
        if edge:
            # a step whose tall side faces the middle
            if abs(dz) >= abs(dx):
                facing = "south" if dz < 0 else "north"
            else:
                facing = "east" if dx < 0 else "west"
            putb(x, G0, z, stairs("polished_deepslate", facing))
        else:
            put(x, G0, z, M + "deepslate_tiles" if (dx + dz) % 2 else DS_POLISHED)
put(CX, G0, CZ, DS_CHISELED)
CRYSTAL = (CX, G0 + 1, CZ)

# the gallery: a ring of floor at the upper floor's height round an open well over the dais, a glass rail on the well's
# edge, lanterns hanging under it; and a rail where it looks out over the lobby
WELL = (4, 6)
for x in range(W):
    for z in range(D):
        dx, dz = x - CX, z - CZ
        if in_rotunda(x, z) and not octagon(dx, dz, *WELL):
            room_of[(x, U0, z)] = "rotunda"
            inner = any(octagon(dx + ox, dz + oz, *WELL) for ox, oz in ((1, 0), (-1, 0), (0, 1), (0, -1)))
            put(x, UP, z, DS_POLISHED if inner else Q_SMOOTH)
            if inner:
                put(x, U0, z, PANE)
                if (dx == 0 or dz == 0 or abs(dx) == abs(dz)):
                    put(x, UP - 1, z, M + "soul_lantern", {"hanging": "true", "waterlogged": "false"})
for x in range(18, 23):
    put(x, U0, 17, PANE)
# the drum's walls inside: dark base, white walls, pillars at the corners, a dark band under the gallery
for x in range(W):
    for z in range(D):
        if not in_rotunda_wall(x, z):
            continue
        dx, dz = x - CX, z - CZ
        corner = (abs(dx), abs(dz)) in ((8, 3), (3, 8))
        for y in range(G0, DRUM + 1):
            if name_at(x, y, z) == AIR:
                continue
            if corner:
                put(x, y, z, Q_PILLAR, {"axis": "y"})
            elif y in (G0, 7, DRUM):
                put(x, y, z, DS_POLISHED)
# the drum's windows above the roof, one tall window in each of its eight faces
for x in range(W):
    for z in range(D):
        if not in_rotunda_wall(x, z):
            continue
        dx, dz = x - CX, z - CZ
        mid = (abs(dx) == 8 and abs(dz) <= 1) or (abs(dz) == 8 and abs(dx) <= 1) or (abs(dx), abs(dz)) in ((6, 5), (5, 6))
        if mid:
            for y in range(ROOF + 1, DRUM):
                put(x, y, z, PANE)
# outside, a dark cornice ring round the drum's top
for x in range(W):
    for z in range(D):
        dx, dz = x - CX, z - CZ
        if octagon(dx, dz, 9, 12) and not octagon(dx, dz, 8, 11):
            putb(x, DRUM, z, slab("deepslate_tile", "top"))

# the dome: glass shells between dark ribs, an open eye at the top under a glass lantern and a spire of light


def octn(dx, dz):
    return max(abs(dx), abs(dz), (abs(dx) + abs(dz)) / 1.375)


DOME_R, DOME_RISE = 8.6, 10.0


def dome_solid(x, y, z):
    if y <= DRUM:
        return in_rotunda_wall(x, z) or in_rotunda(x, z)
    return (octn(x - CX, z - CZ) / DOME_R) ** 2 + ((y - DRUM) / DOME_RISE) ** 2 <= 1


for y in range(DRUM + 1, DRUM + int(DOME_RISE) + 1):
    for x in range(CX - 9, CX + 10):
        for z in range(CZ - 9, CZ + 10):
            if not dome_solid(x, y, z):
                continue
            dx, dz = x - CX, z - CZ
            shell = any(not dome_solid(x + ox, y + oy, z + oz) for ox, oy, oz in
                        ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, 0, 1), (0, 0, -1)))
            if octn(dx, dz) <= 2.1 and y >= DRUM + 8:
                shell = False  # the eye
            if not shell:
                put(x, y, z, AIR)
                room_of[(x, y, z)] = "rotunda"
                continue
            rib = dx == 0 or dz == 0 or abs(dx) == abs(dz)
            put(x, y, z, DS_POLISHED if rib else GLASS)
# the lantern over the eye
top = max(y for (x, y, z), b in blocks.items() if b[0] in (GLASS, DS_POLISHED) and abs(x - CX) <= 3 and abs(z - CZ) <= 3)
for x in range(CX - 2, CX + 3):
    for z in range(CZ - 2, CZ + 3):
        dx, dz = x - CX, z - CZ
        if not octagon(dx, dz, 2, 3):
            continue
        ring = not octagon(dx, dz, 1, 1)
        for y in range(top + 1, top + 4):
            if ring:
                corner = abs(dx) == abs(dz) or (abs(dx) == 2 and abs(dz) == 1) or (abs(dz) == 2 and abs(dx) == 1)
                put(x, y, z, DS_POLISHED if corner and y != top + 2 else GLASS)
            else:
                put(x, y, z, AIR)
        putb(x, top + 4, z, slab("deepslate_tile") if ring else (GLASS, {}))
put(CX, top + 4, CZ, Q_CHISELED)
for y in range(top + 5, min(H, top + 7)):
    put(CX, y, CZ, M + "end_rod", {"facing": "up"})

# ---------------------------------------------------------------------------------------------------- 5. outside skin


def exterior(x, y, z):
    """A cell outside the building: not in the body, not a room, or open sky over the roof."""
    if not (0 <= x < W and 0 <= y < H and 0 <= z < D):
        return True
    if (x, y, z) in room_of:
        return False
    return name_at(x, y, z) == AIR and not in_body(x, z) or y > ROOF and name_at(x, y, z) == AIR


for (x, y, z), (nm, props, nbt) in list(blocks.items()):
    if nm != Q_BRICKS or not in_body(x, z) or y > ROOF:
        continue
    out = [exterior(x + ox, y, z + oz) for ox, oz in ((1, 0), (-1, 0), (0, 1), (0, -1))]
    if not any(out):
        continue
    if y == G0 or y == UP or y == ROOF:
        put(x, y, z, DS_POLISHED)

# pilasters on the facades: at the corners and every six blocks, both storeys high; the back door gets a pair of its
# own; tall windows in the middle of each bay where a room is behind (none in the broker's room: it is kept dim)
BACK_DOOR = (19, 21)
DARK_ROOMS = ("broker",)
# the ground floor's walls behind the registrar's and the liaison's desks stay whole: their banners hang there
SOLID_WALLS = {(BX0, z) for z in range(22, 29)} | {(BX1, z) for z in range(22, 29)}
pilasters = set()


def pilaster(x, z):
    pilasters.add((x, z))
    for y in range(G0 + 1, ROOF):
        if y != UP:
            put(x, y, z, Q_PILLAR, {"axis": "y"})


for x in range(BX0, BX1 + 1):
    if (x - BX0) % 6 == 0 or x == BX1:
        if not (PX0 <= x <= PX1):
            pilaster(x, BZ0)
        if not (BACK_DOOR[0] - 1 <= x <= BACK_DOOR[1] + 1):
            pilaster(x, BZ1)
for x in (BACK_DOOR[0] - 1, BACK_DOOR[1] + 1):
    pilaster(x, BZ1)
for z in range(BZ0, BZ1 + 1):
    if (z - BZ0) % 6 == 0 or z == BZ1:
        pilaster(BX0, z)
        pilaster(BX1, z)


def window(x, z, nx, nz):
    """Windows in the outer wall cell (x, z) whose outside is (x+nx, z+nz): one per storey where a room is behind."""
    ix, iz = x - nx, z - nz
    for y0, y1, inside_y in ((4, 6, G0 + 1), (10, 12, U0 + 1)):
        room = room_of.get((ix, inside_y, iz))
        if room is None or room in DARK_ROOMS or name_at(x, y0, z) == AIR or (y0 == 4 and (x, z) in SOLID_WALLS):
            continue
        for y in range(y0, y1 + 1):
            put(x, y, z, PANE)


def bay_middle(x, z):
    """A wall cell at least two blocks from every pilaster along its face."""
    return all(abs(px - x) + abs(pz - z) >= 2 for (px, pz) in pilasters if px == x or pz == z)


for x in range(BX0 + 1, BX1):
    if bay_middle(x, BZ0) and not (PX0 - 2 <= x <= PX1 + 2):
        window(x, BZ0, 0, -1)
    if bay_middle(x, BZ1):
        window(x, BZ1, 0, 1)
for z in range(BZ0 + 1, BZ1):
    if bay_middle(BX0, z):
        window(BX0, z, -1, 0)
    if bay_middle(BX1, z):
        window(BX1, z, 1, 0)
# a keystone of chiseled quartz over the middle of each run of windows
def keystones():
    faces = [[(x, BZ0) for x in range(BX0, BX1 + 1)], [(x, BZ1) for x in range(BX0, BX1 + 1)],
             [(BX0, z) for z in range(BZ0, BZ1 + 1)], [(BX1, z) for z in range(BZ0, BZ1 + 1)]]
    for top in (6, 12):
        for cells in faces:
            run = []
            for c in cells + [None]:
                if c is not None and name_at(c[0], top, c[1]) == PANE:
                    run.append(c)
                    continue
                if run:
                    mx, mz = run[len(run) // 2]
                    if name_at(mx, top + 1, mz) == Q_BRICKS:
                        put(mx, top + 1, mz, Q_CHISELED)
                run = []


keystones()
# behind the portico: windows either side of the door, and the lobby's tall windows over it
for x in (14, 15, 25, 26):
    for y in range(4, 7):
        put(x, y, BZ0, PANE)
for x in range(14, 27):
    if x % 2 == 0 and not (17 <= x <= 23):
        for y in range(10, 13):
            put(x, y, BZ0, PANE)
for x in range(17, 24):
    for y in range(9, 13):
        put(x, y, BZ0, PANE)
fill(17, 8, BZ0, 23, 8, BZ0, DS_POLISHED)
# the back door's lintel, and the broker's door of their own
fill(BACK_DOOR[0] - 1, 7, BZ1, BACK_DOOR[1] + 1, 7, BZ1, DS_POLISHED)
BROKER_DOOR = 11
put(BROKER_DOOR, G0, BZ1, M + "dark_oak_door", {"facing": "north", "half": "lower", "hinge": "left", "open": "false", "powered": "false"})
put(BROKER_DOOR, G0 + 1, BZ1, M + "dark_oak_door", {"facing": "north", "half": "upper", "hinge": "left", "open": "false", "powered": "false"})
for x in range(BROKER_DOOR - 1, BROKER_DOOR + 2):
    putb(x, G0 + 2, BZ1 + 1, slab("dark_oak", "top"))

# the roof, a parapet with a dark coping, and the drum standing through it
for x in range(BX0, BX1 + 1):
    for z in range(BZ0, BZ1 + 1):
        if in_rotunda(x, z) or in_rotunda_wall(x, z):
            continue
        put(x, ROOF, z, DS_TILES)
        edge = x in (BX0, BX1) or z in (BZ0, BZ1)
        if edge:
            put(x, ROOF + 1, z, Q_BRICKS)
            putb(x, ROOF + 2, z, slab("deepslate_tile"))
for x in range(W):
    for z in range(D):
        if in_rotunda_wall(x, z):
            for y in range(ROOF, DRUM + 1):
                if name_at(x, y, z) == Q_SMOOTH:
                    put(x, y, z, Q_BRICKS)
        if in_rotunda_wall(x, z) and (abs(x - CX), abs(z - CZ)) in ((8, 3), (3, 8)):
            for y in range(ROOF, DRUM):
                put(x, y, z, DS_POLISHED)

# corner towers over the roof: a lit room with a tall window in each face, under a dark pyramid and a rod
def pyramid_stair(x, y, z, x0, x1, z0, z1):
    """A step of a pyramid's ring x0..x1 / z0..z1: tall side towards the middle, full blocks at the corners."""
    if x in (x0, x1) and z in (z0, z1):
        put(x, y, z, DS_TILES)
    elif x == x0:
        putb(x, y, z, stairs("deepslate_tile", "east"))
    elif x == x1:
        putb(x, y, z, stairs("deepslate_tile", "west"))
    elif z == z0:
        putb(x, y, z, stairs("deepslate_tile", "south"))
    else:
        putb(x, y, z, stairs("deepslate_tile", "north"))


TOWERS = ((BX0, BZ0), (BX1 - 4, BZ0), (BX0, BZ1 - 4), (BX1 - 4, BZ1 - 4))
for (tx, tz) in TOWERS:
    for x in range(tx, tx + 5):
        for z in range(tz, tz + 5):
            edge = x in (tx, tx + 4) or z in (tz, tz + 4)
            corner = x in (tx, tx + 4) and z in (tz, tz + 4)
            mid = edge and not corner and (x == tx + 2 or z == tz + 2)
            for y in range(ROOF + 1, ROOF + 6):
                if corner:
                    put(x, y, z, Q_PILLAR, {"axis": "y"})
                elif edge:
                    put(x, y, z, DS_POLISHED if y == ROOF + 5 else PANE if mid and y <= ROOF + 4 and y >= ROOF + 2 else Q_BRICKS)
                else:
                    put(x, y, z, AIR if y < ROOF + 5 else DS_POLISHED)
            ring = max(abs(x - tx - 2), abs(z - tz - 2))
            if ring == 2:
                pyramid_stair(x, ROOF + 6, z, tx, tx + 4, tz, tz + 4)
            else:
                put(x, ROOF + 6, z, DS_TILES)
                if ring == 1:
                    pyramid_stair(x, ROOF + 7, z, tx + 1, tx + 3, tz + 1, tz + 3)
                else:
                    put(x, ROOF + 7, z, DS_TILES)
    put(tx + 2, ROOF + 8, tz + 2, M + "polished_deepslate_wall",
        {"up": "true", "north": "none", "south": "none", "east": "none", "west": "none", "waterlogged": "false"})
    put(tx + 2, ROOF + 9, tz + 2, M + "lightning_rod", {"facing": "up", "powered": "false", "waterlogged": "false"})
    put(tx + 2, ROOF + 1, tz + 2, M + "sea_lantern")
    light(tx + 2, ROOF + 2, tz + 2)

# a cornice of dark corbels round the roof's edge, under the parapet
for x in range(BX0 - 1, BX1 + 2):
    for (z, facing) in ((BZ0 - 1, "south"), (BZ1 + 1, "north")):
        if z == BZ0 - 1 and PX0 <= x <= PX1:
            continue
        if x in (BX0 - 1, BX1 + 1):
            put(x, ROOF, z, DS_POLISHED)
        else:
            putb(x, ROOF, z, stairs("polished_deepslate", facing, "top"))
for z in range(BZ0, BZ1 + 1):
    for (x, facing) in ((BX0 - 1, "east"), (BX1 + 1, "west")):
        putb(x, ROOF, z, stairs("polished_deepslate", facing, "top"))

# ---------------------------------------------------------------------------------------------------- 6. the portico

COLUMNS = (13, 16, 24, 27)
for x in COLUMNS:
    put(x, G0, PZ0, DS_POLISHED)
    for y in range(G0 + 1, ROOF - 1):
        put(x, y, PZ0, Q_PILLAR, {"axis": "y"})
    put(x, ROOF - 1, PZ0, Q_CHISELED)
# its floor, a dark runner, its ceiling
for x in range(PX0, PX1 + 1):
    for z in range(PZ0, BZ0):
        put(x, FLOOR, z, DS_POLISHED if 18 <= x <= 22 else Q_SMOOTH)
        put(x, ROOF, z, DS_TILES)
for x in range(PX0, PX1 + 1):
    put(x, ROOF, PZ0, DS_POLISHED)
for z in range(PZ0, BZ0):
    put(PX0, ROOF, z, DS_POLISHED)
    put(PX1, ROOF, z, DS_POLISHED)
# the pediment: a low gable (one up for two across) of dark tiles, the association's mark in its face
for r in range(0, 5):
    y = ROOF + 1 + r
    x0, x1 = PX0 + 2 * r, PX1 - 2 * r
    for z in range(PZ0, BZ0 + 1):
        if x0 == x1:
            putb(x0, y, z, slab("deepslate_tile"))
            continue
        putb(x0, y, z, slab("deepslate_tile"))
        putb(x1, y, z, slab("deepslate_tile"))
        putb(x0 + 1, y, z, stairs("deepslate_tile", "east"))
        putb(x1 - 1, y, z, stairs("deepslate_tile", "west"))
        for x in range(x0 + 2, x1 - 1):
            put(x, y, z, Q_BRICKS if z == PZ0 else DS_TILES)
# the mark: a light in a cross of chiseled quartz, lit from behind
MARK = (CX, ROOF + 2)
for (x, y) in ((MARK[0] - 1, MARK[1]), (MARK[0] + 1, MARK[1]), (MARK[0], MARK[1] - 1), (MARK[0], MARK[1] + 1)):
    put(x, y, PZ0, Q_CHISELED)
for (x, y) in ((MARK[0] - 2, MARK[1]), (MARK[0] + 2, MARK[1])):
    put(x, y, PZ0, GLASS)
    put(x, y, PZ0 + 1, M + "sea_lantern")
put(MARK[0], MARK[1], PZ0, M + "sea_lantern")
# soul lanterns hanging under the portico's ceiling
for x in (15, 20, 25):
    put(x, ROOF - 1, PZ0 + 1, M + "chain", {"axis": "y", "waterlogged": "false"})
    put(x, ROOF - 2, PZ0 + 1, M + "soul_lantern", {"hanging": "true", "waterlogged": "false"})

# ---------------------------------------------------------------------------------------------------- 7. banners

ASSOCIATION = [  # navy, a white gate diamond with a light blue heart
    {"color": "white", "pattern": "minecraft:rhombus"},
    {"color": "blue", "pattern": "minecraft:circle"},
    {"color": "light_blue", "pattern": "minecraft:flower"},
    {"color": "blue", "pattern": "minecraft:border"},
]
GUILDS = {  # the four great guilds of the national rankings, in their colours
    "red_lantern": ("red", [{"color": "orange", "pattern": "minecraft:circle"}, {"color": "black", "pattern": "minecraft:stripe_bottom"},
                            {"color": "yellow", "pattern": "minecraft:triangle_top"}]),
    "iron_bastion": ("gray", [{"color": "light_gray", "pattern": "minecraft:half_horizontal"}, {"color": "black", "pattern": "minecraft:cross"},
                              {"color": "gray", "pattern": "minecraft:border"}]),
    "sunfall": ("orange", [{"color": "yellow", "pattern": "minecraft:triangles_bottom"}, {"color": "white", "pattern": "minecraft:circle"},
                           {"color": "orange", "pattern": "minecraft:gradient"}]),
    "azure_tide": ("cyan", [{"color": "light_blue", "pattern": "minecraft:triangles_top"}, {"color": "white", "pattern": "minecraft:flow"},
                            {"color": "blue", "pattern": "minecraft:gradient_up"}]),
}


def wall_banner(x, y, z, facing, color="blue", patterns=None):
    put(x, y, z, M + color + "_wall_banner", {"facing": facing},
        {"id": "minecraft:banner", "patterns": list(patterns if patterns is not None else ASSOCIATION)})


def standing_banner(x, y, z, rotation, color="blue", patterns=None):
    put(x, y, z, M + color + "_banner", {"rotation": str(rotation)},
        {"id": "minecraft:banner", "patterns": list(patterns if patterns is not None else ASSOCIATION)})


# on the facade either side of the door, and on the portico's outer columns' sides
for x in (17, 23):
    wall_banner(x, 6, BZ0 - 1, "north")
for x in (BX0 + 6, BX1 - 6):
    wall_banner(x, 12, BZ0 - 1, "north")

# ---------------------------------------------------------------------------------------------------- 8. rooms

STATIONS = []
station_cells = []


def station(desk, x, z, facing, y=G0):
    """Where the person at {@code desk} stands, and which way they face (the template's frame: the front is north)."""
    STATIONS.append({"Desk": desk, "X": x - CRYSTAL[0], "Y": y - CRYSTAL[1], "Z": z - CRYSTAL[2], "Facing": facing})
    station_cells.append((x, y, z))


def counter(x0, z0, x1, z1, mat=DS_POLISHED):
    fill(x0, G0, z0, x1, G0, z1, mat)


def seat(x, z, back, y=G0):
    """A bench seat: a stair whose tall side (the backrest) is toward {@code back}."""
    putb(x, y, z, stairs("dark_oak", back))


def carpet(x0, z0, x1, z1, color, y=G0):
    fill(x0, y, z0, x1, y, z1, M + color + "_carpet")


def shelf(x, y, z, facing):
    put(x, y, z, M + "chiseled_bookshelf",
        {"facing": facing, **{f"slot_{i}_occupied": ("true" if (x * 7 + y * 3 + z + i) % 3 else "false") for i in range(6)}})


def pot(x, y, z, plant="azalea_bush"):
    put(x, y, z, M + "potted_" + plant)


def candle(x, y, z, n=3, color="white"):
    put(x, y, z, M + color + "_candle", {"candles": str(n), "lit": "true", "waterlogged": "false"})


def lantern(x, y, z, soul=False):
    put(x, y, z, M + ("soul_lantern" if soul else "lantern"), {"hanging": "false", "waterlogged": "false"})


def hanging_lantern(x, y, z, soul=True, chain=0):
    for i in range(chain):
        put(x, y + 1 + i, z, M + "chain", {"axis": "y", "waterlogged": "false"})
    put(x, y, z, M + ("soul_lantern" if soul else "lantern"), {"hanging": "true", "waterlogged": "false"})


def table(x, z, y=G0, wood="dark_oak"):
    putb(x, y, z, slab(wood, "top"))


def jar(x, y, z, cracked=False):
    put(x, y, z, M + "decorated_pot", {"facing": "south", "cracked": "true" if cracked else "false", "waterlogged": "false"})


def chest(x, y, z, facing):
    put(x, y, z, M + "chest", {"facing": facing, "type": "single", "waterlogged": "false"})


# paper notices pinned to the walls: white banners with lines of dark writing
NOTICES = [
    [{"color": "gray", "pattern": "minecraft:stripe_top"}, {"color": "light_gray", "pattern": "minecraft:stripe_middle"},
     {"color": "gray", "pattern": "minecraft:stripe_bottom"}, {"color": "white", "pattern": "minecraft:border"}],
    [{"color": "black", "pattern": "minecraft:stripe_top"}, {"color": "light_gray", "pattern": "minecraft:small_stripes"},
     {"color": "white", "pattern": "minecraft:border"}, {"color": "red", "pattern": "minecraft:square_top_right"}],
    [{"color": "blue", "pattern": "minecraft:stripe_top"}, {"color": "gray", "pattern": "minecraft:stripe_middle"},
     {"color": "light_gray", "pattern": "minecraft:stripe_bottom"}, {"color": "white", "pattern": "minecraft:border"}],
]


def notice(x, y, z, facing, i):
    wall_banner(x, y, z, facing, "white", NOTICES[i % len(NOTICES)])


# the lobby: a checkered floor, a navy runner from the door to the rotunda, RECEPTION's counter on the west side, benches
# under the notice board on the east, chandeliers from the high ceiling
for x in range(13, 28):
    for z in range(10, 17):
        put(x, FLOOR, z, DS_POLISHED if (x + z) % 2 else Q_SMOOTH)
for x in range(18, 23):
    put(x, FLOOR, BZ0, DS_POLISHED)
carpet(19, 10, 21, 16, "blue")
counter(15, 13, 15, 16)
counter(14, 13, 14, 13)
candle(15, G0 + 1, 14, 2)
pot(15, G0 + 1, 16, "fern")
station("reception", 14, 15, "east")
for z in (13, 14, 16):
    shelf(13, G0, z, "east")
put(13, G0, 15, DS_POLISHED)
wall_banner(13, 5, 15, "east")
for x in (23, 24, 25, 26):
    seat(x, 16, "south")
seat(27, 13, "east")
seat(27, 14, "east")
pot(27, G0, 12, "blue_orchid")
pot(27, G0, 15, "cornflower")
for i, z in enumerate((13, 14)):
    notice(27, 6, z, "west", i)
for (x, z) in ((14, 10), (26, 10)):
    put(x, G0, z, Q_CHISELED)
    pot(x, G0 + 1, z, "azalea_bush")
for x in (16, 24):
    hanging_lantern(x, 10, 13, chain=3)

# the EXCHANGE (the shop): a long counter, wares on the shelves behind it, jars and a rug for the customers
counter(3, 14, 9, 14, OAK_PLANKS)
station("exchange", 6, 15, "north")
for x in range(3, 10):
    if x % 2:
        shelf(x, G0, 16, "north")
    else:
        chest(x, G0, 16, "north")
    shelf(x, G0 + 1, 16, "north")
lantern(3, G0 + 1, 14)
lantern(9, G0 + 1, 14)
jar(7, G0 + 1, 14)
for (x, z) in ((3, 10), (4, 10), (3, 11)):
    jar(x, G0, z, cracked=(x, z) == (4, 10))
carpet(5, 11, 8, 12, "light_gray")

# DISPATCH (porters and hunters for hire): the dispatcher's desk, the board of jobs behind it, benches where hands wait
counter(31, 14, 37, 14, OAK_PLANKS)
station("dispatch", 34, 15, "north")
for x in range(31, 38):
    if x % 3:
        shelf(x, G0, 16, "north")
    else:
        put(x, G0, 16, OAK_PLANKS)
for i, x in enumerate((32, 33, 35, 36)):
    notice(x, 6, 16, "north", i)
lantern(31, G0 + 1, 14)
lantern(37, G0 + 1, 14)
candle(33, G0 + 1, 14, 3)
for x in range(30, 37):
    seat(x, 10, "north")
seat(37, 11, "east")
seat(37, 12, "east")
carpet(31, 12, 35, 12, "gray")

# the REGISTRY (rank exams, standing, the national hunters): the registrar's long desk, record shelves along the walls
counter(6, 23, 6, 27)
station("registry", 5, 25, "east")
candle(6, G0 + 1, 23, 2)
candle(6, G0 + 1, 27, 2)
for z in range(18, 32):
    if not (22 <= z <= 28):
        shelf(3, G0, z, "east")
        shelf(3, G0 + 1, z, "east")
for x in range(4, 11):
    shelf(x, G0, 18, "south")
    shelf(x, G0, 31, "north")
for z in (23, 27):
    put(3, G0, z, DS_POLISHED)
    pot(3, G0 + 1, z, "fern")
wall_banner(3, 5, 25, "east")
carpet(7, 23, 10, 27, "blue")

# GUILD RELATIONS: the liaison's desk, the four great guilds' banners, a table where terms are signed
counter(34, 23, 34, 27)
station("guilds", 35, 25, "west")
candle(34, G0 + 1, 23, 2)
candle(34, G0 + 1, 27, 2)
for z in range(18, 33):
    if not (22 <= z <= 28):
        shelf(37, G0, z, "west")
for z in (23, 27):
    put(37, G0, z, DS_POLISHED)
    pot(37, G0 + 1, z, "fern")
wall_banner(37, 5, 25, "west")
for i, (gid, (color, pats)) in enumerate(GUILDS.items()):
    x = 30 + i * 2
    wall_banner(x, 6, 18, "south", color, pats)
    wall_banner(x + 1, 6, 32, "north", color, pats)
for x in range(31, 35):
    table(x, 20)
    seat(x, 19, "north")
    seat(x, 21, "south")
candle(32, G0 + 1, 20, 1)
for x in (30, 33):
    jar(x, G0, 31)
chest(31, G0, 31, "north")
carpet(30, 23, 33, 27, "cyan")

# the gate BROKER's back room, a corner of dark wood with a door of its own to the alley behind: the broker's desk
# at the far end under a map of gates and their notices, chairs for whoever is buying, strongboxes, one warm lantern
station("broker", 4, 35, "east")
for z in (34, 35, 36):
    table(5, z)
candle(5, G0 + 1, 34, 2)
lantern(5, G0 + 1, 36)
seat(7, 35, "east")
seat(7, 36, "east")
carpet(8, 35, 12, 37, "gray")
chest(3, G0, 37, "east")
jar(3, G0, 34, cracked=True)
for x in (9, 10):
    chest(x, G0, 34, "south")
jar(12, G0, 34)
jar(13, G0, 34)
GATE_MAP = [{"color": "blue", "pattern": "minecraft:globe"}, {"color": "cyan", "pattern": "minecraft:circle"},
            {"color": "black", "pattern": "minecraft:border"}]
wall_banner(3, 6, 35, "east", "light_blue", GATE_MAP)
notice(3, 6, 36, "east", 1)
for i, x in enumerate((7, 8, 12)):
    notice(x, 6, 34, "south", i)
hanging_lantern(8, G1, 36, soul=False)

# the back hall: the stairs up, a runner from the rotunda to the back door, benches
for i in range(6):
    x = 29 + i
    for z in (36, 37):
        putb(x, G0 + i, z, stairs("polished_deepslate", "east"))
        for y in range(G0, G0 + i):
            put(x, y, z, DS_POLISHED)
        if i < 5:
            put(x, UP, z, AIR)
            room_of[(x, UP, z)] = "backhall"
for x in range(29, 35):
    put(x, U0, 35, PANE)
for z in (36, 37):
    put(28, U0, z, PANE)
carpet(19, 34, 21, 37, "blue")
for x in (17, 23, 25, 27):
    seat(x, 34, "north")
for (x, z) in ((16, 37), (37, 37), (16, 34)):
    pot(x, G0, z, "azalea_bush")

# upstairs: the archive, a meeting room, the records hall, the guild hall of banners, the back corridor
for x in range(3, 12):
    shelf(x, U0, 10, "south")
    shelf(x, U0 + 1, 10, "south")
for z in range(11, 17):
    shelf(3, U0, z, "east")
    shelf(3, U0 + 1, z, "east")
for x in range(6, 9):
    table(x, 13, U0)
    seat(x, 12, "north", y=U0)
    seat(x, 14, "south", y=U0)
candle(7, U0 + 1, 13, 2)
for x in range(31, 36):
    table(x, 13, U0)
    seat(x, 12, "north", y=U0)
    seat(x, 14, "south", y=U0)
candle(33, U0 + 1, 13, 3)
wall_banner(37, 11, 15, "west")
for z in range(19, 32, 2):
    for x in (5, 8):
        put(x, U0, z, M + "bookshelf")
        put(x, U0 + 1, z, M + "bookshelf")
for z in range(18, 33):
    shelf(3, U0, z, "east")
for (gid, (color, pats)), z in zip(GUILDS.items(), (20, 22, 28, 30)):
    wall_banner(30, 12, z, "east", color, pats)
for z in range(21, 30):
    table(33, z, U0)
    if z % 2:
        seat(32, z, "west", y=U0)
        seat(34, z, "east", y=U0)
carpet(4, 35, 27, 35, "blue", U0)
for x in (4, 12, 28, 36):
    pot(x, U0, 37, "azalea_bush")

# the inner walls: a dark base under smooth white walls (the outer walls keep their quartz brick inside); the broker's
# corner is dark wood inside and out
for (x, y, z), (nm, props, nbt) in list(blocks.items()):
    if nm != Q_BRICKS or not in_body(x, z) or y > ROOF:
        continue
    near = [(x + ox, y, z + oz) for ox, oz in ((1, 0), (-1, 0), (0, 1), (0, -1))]
    rooms_near = {room_of.get(c) for c in near} - {None}
    outer = any(exterior(*c) for c in near)
    if "broker" in rooms_near and G0 <= y <= G1 and (x, z) not in pilasters and not (outer and y == G0):
        put(x, y, z, OAK_PLANKS)
        continue
    if not rooms_near or outer:
        continue
    put(x, y, z, DS_POLISHED if y in (G0, U0) else Q_SMOOTH)

# ---------------------------------------------------------------------------------------------------- 9. plaza

# braziers of blue fire either side of the steps
for x in (PX0 - 1, PX1 + 1):
    put(x, 1, PZ0 - 2, DS_POLISHED)
    put(x, 2, PZ0 - 2, M + "soul_campfire", {"facing": "south", "lit": "true", "signal_fire": "false", "waterlogged": "false"})
# lamp posts at the plaza's front corners and along the sides
for (x, z) in ((3, 3), (37, 3), (9, 3), (31, 3)):
    put(x, 1, z, DS_POLISHED)
    for y in (2, 3):
        put(x, y, z, M + "polished_deepslate_wall", {"up": "true", "north": "none", "south": "none", "east": "none", "west": "none", "waterlogged": "false"})
    put(x, 4, z, M + "lantern", {"hanging": "false", "waterlogged": "false"})
# banner poles in front of the portico
for x in (14, 26):
    put(x, 1, 1, DS_POLISHED)
    for y in (2, 3, 4):
        put(x, y, 1, M + "polished_deepslate_wall", {"up": "true", "north": "none", "south": "none", "east": "none", "west": "none", "waterlogged": "false"})
    standing_banner(x, 5, 1, 8)
# planters with azaleas and benches along the plaza's front
for (x0, x1) in ((4, 8), (32, 36)):
    for x in range(x0, x1 + 1):
        put(x, 1, 5, DS_POLISHED)
        put(x, 1, 6, M + "moss_block" if x0 < x < x1 else DS_POLISHED)
        seat(x, 4, "south", y=1)
    for x in range(x0 + 1, x1):
        put(x, 1, 6, M + "moss_block")
        put(x, 2, 6, M + "azalea" if x % 2 else M + "flowering_azalea")
# the village bell, on a little frame of dark wood
for x in (34, 36):
    for y in (1, 2, 3):
        put(x, y, 1, M + "dark_oak_fence", {"north": "false", "south": "false", "east": "false", "west": "false", "waterlogged": "false"})
for x in range(34, 37):
    put(x, 4, 1, OAK_PLANKS)
put(35, 3, 1, M + "bell", {"attachment": "ceiling", "facing": "north", "powered": "false"}, {"id": "minecraft:bell"})


def jigsaw(x, y, z, orientation, pool, final_state, name="minecraft:bottom", target="minecraft:bottom", joint="rollable"):
    put(x, y, z, M + "jigsaw", {"orientation": orientation}, {
        "id": "minecraft:jigsaw", "name": name, "target": target, "pool": pool, "final_state": final_state,
        "joint": joint, "placement_priority": 0, "selection_priority": 0})


# streets out of the plaza's front and sides and from the back door, villagers, a golem and a cat on the plaza (the
# pools are the plains village's: the game swaps in the right village's own, association/HallPoolElement)
STREETS = ((20, 0, "north_up"), (20, D - 1, "south_up"), (0, 2, "west_up"), (W - 1, 2, "east_up"))
for (x, z, o) in STREETS:
    jigsaw(x, 1, z, o, "minecraft:village/plains/streets", "minecraft:air", "minecraft:street", "minecraft:street", "aligned")
for (x, z, pool) in ((11, 2, "minecraft:village/plains/villagers"), (29, 2, "minecraft:village/plains/villagers"),
                     (6, 2, "minecraft:village/plains/villagers"), (20, 2, "minecraft:village/common/iron_golem"),
                     (34, 3, "minecraft:village/common/cats")):
    jigsaw(x, 0, z, "up_north", pool, name_at(x, 0, z) if name_at(x, 0, z) != M + "jigsaw" else PAVE)

# ---------------------------------------------------------------------------------------------------- 10. light

# hidden lights (minecraft:light) keep every room bright and nothing spawning inside; the broker's stays dim
for name, (x0, x1, z0, z1, y0, y1) in ROOMS.items():
    level = 7 if name == "broker" else 15
    ly = min(y1, y0 + 3)
    for x in range(x0 + 1, x1, 5):
        for z in range(z0 + 1, z1, 5):
            light(x, ly, z, level)
for (dx, dz) in ((0, -5), (0, 5), (-5, 0), (5, 0), (-4, -4), (4, 4), (-4, 4), (4, -4)):
    light(CX + dx, 6, CZ + dz)
    light(CX + dx, 12, CZ + dz)
for (dx, dz) in ((0, 0), (-3, -3), (3, 3), (-3, 3), (3, -3)):
    light(CX + dx, 17, CZ + dz)
for x in range(2, W - 2, 8):
    for z in range(2, BZ0 - 1, 4):
        light(x, 1, z)
for z in range(BZ0, D, 6):
    light(0, 1, z)
    light(W - 1, 1, z)
for x in range(4, W - 2, 8):
    light(x, 1, D - 1)
for x in range(BX0 + 4, BX1 - 2, 7):
    for z in range(BZ0 + 4, BZ1 - 2, 7):
        light(x, ROOF + 1, z)
for x in range(PX0, PX1 + 1, 4):
    light(x, 9, PZ0 + 1)

# ---------------------------------------------------------------------------------------------------- 11. the crystal

put(*CRYSTAL, "beyondsolo:evaluation_crystal", {"facing": "north"}, {
    "id": "beyondsolo:evaluation_crystal",
    "Hall": "beyondsolo:association_hall",
    "Stations": STATIONS,
})

# ---------------------------------------------------------------------------------------------------- 12. shapes

# panes, walls and fences keep the shape they are saved with (pool pieces place with a "known shape"), so their
# connections are worked out here the way the game would
SOLIDISH = (M + "quartz", M + "deepslate", M + "polished_deepslate", M + "stone", M + "dark_oak_planks", M + "spruce", M + "chiseled",
            M + "smooth", M + "light_blue_stained_glass", M + "tuff", M + "andesite", M + "moss", M + "sea_lantern", M + "bookshelf")


def solid_face(nm):
    if nm is None or nm == AIR or nm == LIGHT:
        return False
    if any(s in nm for s in ("_slab", "_stairs", "_carpet", "_banner", "lantern", "chain", "candle", "potted", "_door", "jigsaw",
                             "campfire", "_fence", "end_rod", "lightning_rod", "bell", "azalea", "decorated_pot", "chest", "_wall")):
        return False
    return True


PANES = (PANE,)
for (x, y, z), (nm, props, nbt) in list(blocks.items()):
    if nm in PANES:
        p = {}
        for d, (ox, oz) in (("north", (0, -1)), ("south", (0, 1)), ("east", (1, 0)), ("west", (-1, 0))):
            other = name_at(x + ox, y, z + oz)
            p[d] = "true" if other in PANES or solid_face(other) else "false"
        p["waterlogged"] = "false"
        put(x, y, z, nm, p)
    elif nm.endswith("_fence"):
        p = {}
        for d, (ox, oz) in (("north", (0, -1)), ("south", (0, 1)), ("east", (1, 0)), ("west", (-1, 0))):
            other = name_at(x + ox, y, z + oz)
            p[d] = "true" if (other or "").endswith("_fence") or solid_face(other) else "false"
        p["waterlogged"] = "false"
        put(x, y, z, nm, p)

# ---------------------------------------------------------------------------------------------------- checks

DIRS = {"north": (0, 0, -1), "south": (0, 0, 1), "east": (1, 0, 0), "west": (-1, 0, 0), "up": (0, 1, 0), "down": (0, -1, 0)}


def full(x, y, z):
    """A block whose faces are all whole: what a candle, a carpet or a banner can rest on."""
    nm = name_at(x, y, z)
    return solid_face(nm) and nm not in PANES


def top_face(x, y, z):
    b = blocks.get((x, y, z))
    if not b:
        return False
    nm, props, _ = b
    if nm.endswith("_slab"):
        return props.get("type") in ("top", "double")
    if nm.endswith("_stairs"):
        return props.get("half") == "top"
    return full(x, y, z) or nm.endswith("_fence") or nm.endswith("_wall")


def check():
    problems = []
    for (x, y, z), (nm, props, nbt) in blocks.items():
        short = nm.replace(M, "")
        if short.endswith("candle") or short.endswith("_carpet") or (short.endswith("_banner") and "wall" not in short):
            if not top_face(x, y - 1, z) and not (short.endswith("_carpet") and name_at(x, y - 1, z) not in (AIR, LIGHT, None)):
                problems.append(f"{short} at {(x, y, z)} has nothing under it ({name_at(x, y - 1, z)})")
        elif short.endswith("_wall_banner"):
            dx, _, dz = DIRS[props["facing"]]
            if not full(x - dx, y, z - dz):
                problems.append(f"{short} at {(x, y, z)} hangs on {name_at(x - dx, y, z - dz)}")
        elif short.endswith("lantern"):
            if props.get("hanging") == "true":
                above = name_at(x, y + 1, z) or ""
                if not (full(x, y + 1, z) or above.endswith("chain") or above.endswith("_slab")):
                    problems.append(f"{short} at {(x, y, z)} hangs from {above}")
            elif not top_face(x, y - 1, z):
                problems.append(f"{short} at {(x, y, z)} stands on {name_at(x, y - 1, z)}")
        elif short.endswith("_door") and props.get("half") == "lower":
            if not top_face(x, y - 1, z):
                problems.append(f"{short} at {(x, y, z)} stands on {name_at(x, y - 1, z)}")
        elif short == "bell":
            if not full(x, y + 1, z):
                problems.append(f"bell at {(x, y, z)} hangs from {name_at(x, y + 1, z)}")
    for (x, y, z) in station_cells:
        for yy in (y, y + 1):
            nm = name_at(x, yy, z)
            if nm not in (AIR, LIGHT) and not nm.endswith("_carpet"):
                problems.append(f"station {(x, y, z)} blocked at y={yy} by {nm}")
        if not top_face(x, y - 1, z):
            problems.append(f"station {(x, y, z)} has no floor ({name_at(x, y - 1, z)})")
    return problems


# ---------------------------------------------------------------------------------------------------- write


def plan(y):
    sym = {AIR: " ", LIGHT: " ", Q_BRICKS: "#", Q_SMOOTH: "=", DS_POLISHED: "%", DS_TILES: "%", PANE: "|", GLASS: "o",
           Q_PILLAR: "I", OAK_PLANKS: "w", M + "chiseled_bookshelf": "b", M + "bookshelf": "b"}
    rows = []
    for z in range(D):
        row = ""
        for x in range(W):
            nm = name_at(x, y, z)
            if (x, y, z) == CRYSTAL:
                row += "*"
            elif any(s["X"] + CRYSTAL[0] == x and s["Z"] + CRYSTAL[2] == z and s["Y"] + CRYSTAL[1] == y for s in STATIONS):
                row += "@"
            else:
                row += sym.get(nm, "s" if nm and "stairs" in nm else "c" if nm and "carpet" in nm else "+")
        rows.append(row)
    return "\n".join(rows)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--plan", action="store_true", help="print the floor plans")
    args = ap.parse_args()
    palette, index, block_list = [], {}, []
    for pos, (nm, props, nbt) in sorted(blocks.items(), key=lambda kv: (kv[0][1], kv[0][2], kv[0][0])):
        key = (nm, tuple(sorted(props.items())))
        if key not in index:
            index[key] = len(palette)
            entry = {"Name": nm}
            if props:
                entry["Properties"] = dict(props)
            palette.append(entry)
        b = {"pos": [pos[0], pos[1], pos[2]], "state": index[key]}
        if nbt:
            b["nbt"] = nbt
        block_list.append(b)
    problems = check()
    for pr in problems:
        print("PROBLEM:", pr)
    if problems:
        raise SystemExit(f"{len(problems)} problems; nothing written")
    root = {"DataVersion": 3955, "size": [W, H, D], "palette": palette, "blocks": block_list, "entities": []}
    data = bytes([TAG_COMPOUND]) + w_str("") + payload(root)
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with gzip.open(OUT, "wb") as f:
        f.write(data)
    print("wrote", os.path.relpath(OUT, ROOT), len(block_list), "blocks,", len(palette), "palette entries")
    print("crystal at", CRYSTAL, "stations:")
    for s in STATIONS:
        print("  ", s)
    if args.plan:
        for y in (0, FLOOR, G0, 5, UP, U0, ROOF, 17, 20, 24):
            print(f"--- y={y}")
            print(plan(y))


if __name__ == "__main__":
    main()
