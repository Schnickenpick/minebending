#!/usr/bin/env python3
"""Procedural generator for the Minebending air temple (jigsaw structure templates).

Run from the repository root (standard library only, deterministic output):

    python tools/structures/gen_air_temple.py

Writes gzipped structure-template NBT files to
src/main/resources/data/minebending/structure/air_temple/ and re-reads them to validate.

Pieces (each <= 48 blocks per axis, connected by jigsaw blocks):
  core        47x48x47  start piece: island top, central hall with two-tier roof, 4 corner towers,
                        garden, 4 gates (bridge jigsaws) and the spiral stair going down
  underside   47x48x47  rock underside with the upside-down hanging towers, walkways and the
                        bottom of the spiral stair (attached below the core)
  bridge      15x11x7   suspended bridge (attached to a core gate)
  islet_shrine / islet_tower  25x48x25  small floating islets at the end of a bridge
"""
import gzip
import io
import math
import os
import random
import struct
import sys

DATA_VERSION = 4903  # Minecraft 26.2 (version.json "world_version")
NS = 'minebending'
LOOT = NS + ':chests/air_temple'
OUT_DIR = os.path.join('src', 'main', 'resources', 'data', NS, 'structure', 'air_temple')

# --------------------------------------------------------------------------------------------- NBT I/O


def _tagtype(v):
    if isinstance(v, bool):
        return 1
    if isinstance(v, int):
        return 3
    if isinstance(v, float):
        return 6
    if isinstance(v, str):
        return 8
    if isinstance(v, list):
        return 9
    if isinstance(v, dict):
        return 10
    raise TypeError(type(v))


def _write(out, t, v):
    if t == 1:
        out.write(struct.pack('>b', int(v)))
    elif t == 3:
        out.write(struct.pack('>i', v))
    elif t == 6:
        out.write(struct.pack('>d', v))
    elif t == 8:
        b = v.encode('utf-8')
        out.write(struct.pack('>H', len(b)))
        out.write(b)
    elif t == 9:
        et = _tagtype(v[0]) if v else 0
        out.write(struct.pack('>bi', et, len(v)))
        for e in v:
            assert _tagtype(e) == et, 'mixed list'
            _write(out, et, e)
    elif t == 10:
        for k, e in v.items():
            et = _tagtype(e)
            out.write(struct.pack('>b', et))
            _write(out, 8, k)
            _write(out, et, e)
        out.write(b'\x00')


def nbt_bytes(root):
    buf = io.BytesIO()
    buf.write(b'\x0a')
    _write(buf, 8, '')
    _write(buf, 10, root)
    return gzip.compress(buf.getvalue(), mtime=0)


def _read(f, t):
    if t == 1:
        return struct.unpack('>b', f.read(1))[0]
    if t == 2:
        return struct.unpack('>h', f.read(2))[0]
    if t == 3:
        return struct.unpack('>i', f.read(4))[0]
    if t == 4:
        return struct.unpack('>q', f.read(8))[0]
    if t == 5:
        return struct.unpack('>f', f.read(4))[0]
    if t == 6:
        return struct.unpack('>d', f.read(8))[0]
    if t == 8:
        n = struct.unpack('>H', f.read(2))[0]
        return f.read(n).decode('utf-8')
    if t == 9:
        et = _read(f, 1)
        n = _read(f, 3)
        return [_read(f, et) for _ in range(n)]
    if t == 10:
        d = {}
        while True:
            tt = _read(f, 1)
            if tt == 0:
                return d
            k = _read(f, 8)
            d[k] = _read(f, tt)
    raise ValueError('unsupported tag %d' % t)


def nbt_load(data):
    f = io.BytesIO(gzip.decompress(data))
    t = _read(f, 1)
    _read(f, 8)
    return _read(f, t)

# --------------------------------------------------------------------------------------------- voxel grid


def mc(name):
    return name if ':' in name else 'minecraft:' + name


class Grid:
    def __init__(self):
        self.b = {}

    def set(self, x, y, z, name, nbt=None, **props):
        p = tuple(sorted((k, (str(v).lower() if isinstance(v, bool) else str(v))) for k, v in props.items()))
        self.b[(x, y, z)] = (mc(name), p, nbt)

    def air(self, x, y, z):
        self.set(x, y, z, 'air')

    def name(self, x, y, z):
        v = self.b.get((x, y, z))
        return v[0] if v else None

    def empty(self, x, y, z):
        n = self.name(x, y, z)
        return n is None or n == 'minecraft:air'

    def fill(self, x0, y0, z0, x1, y1, z1, name, **props):
        for x in range(min(x0, x1), max(x0, x1) + 1):
            for y in range(min(y0, y1), max(y0, y1) + 1):
                for z in range(min(z0, z1), max(z0, z1) + 1):
                    self.set(x, y, z, name, **props)


NONFULL = ('stairs', 'slab', 'fence', 'pane', '_wall', 'lantern', 'chain', 'banner', 'carpet', 'torch',
           'rod', 'ladder', 'trapdoor', 'door', 'leaves', 'grass', 'azalea', 'bush', 'flower', 'daisy',
           'bluet', 'cornflower', 'valley', 'petals', 'chest', 'bell', 'dripstone', 'amethyst_cluster',
           'vines', 'blossom', 'roots', 'potted', 'jigsaw', 'air', 'dirt_path')


def is_full(name):
    return name is not None and not any(s in name for s in NONFULL)


def connect_pass(g):
    """Jigsaw pieces are placed with knownShape=true (no shape updates), so fences/panes must
    carry their connection properties in the template."""
    dirs = {'north': (0, -1), 'south': (0, 1), 'west': (-1, 0), 'east': (1, 0)}
    for (x, y, z), (name, props, nbt) in list(g.b.items()):
        fence = name.endswith('_fence')
        pane = name.endswith('_pane') or name == 'minecraft:iron_bars'
        if not (fence or pane):
            continue
        p = dict(props)
        for d, (dx, dz) in dirs.items():
            n = g.name(x + dx, y, z + dz)
            if fence:
                ok = n is not None and (n.endswith('_fence') or is_full(n))
            else:
                ok = n is not None and (n.endswith('_pane') or n == 'minecraft:iron_bars' or is_full(n))
            p[d] = 'true' if ok else 'false'
        g.b[(x, y, z)] = (name, tuple(sorted(p.items())), nbt)

# --------------------------------------------------------------------------------------------- helpers

FACINGS = ['east', 'south', 'west', 'north']
STEP = {'east': (1, 0), 'south': (0, 1), 'west': (-1, 0), 'north': (0, -1)}


def rot_facing(f, k):
    return FACINGS[(FACINGS.index(f) + k) % 4]


def opposite(f):
    return rot_facing(f, 2)


def axis_xz(k, a, b):
    """Axis-local (a = outward along the axis, b = lateral) to (dx, dz). k: 0 east, 1 south, 2 west, 3 north."""
    return [(a, b), (-b, a), (-a, -b), (b, -a)][k]


def toward_center(dx, dz):
    if abs(dx) > abs(dz):
        return 'west' if dx > 0 else 'east'
    if abs(dz) > abs(dx):
        return 'north' if dz > 0 else 'south'
    return None


def banner_nbt(kind):
    designs = {
        'air': [{'color': 'yellow', 'pattern': 'minecraft:flow'}, {'color': 'yellow', 'pattern': 'minecraft:border'}],
        'wind': [{'color': 'orange', 'pattern': 'minecraft:gradient'}, {'color': 'white', 'pattern': 'minecraft:guster'}],
        'sky': [{'color': 'light_blue', 'pattern': 'minecraft:gradient_up'}, {'color': 'orange', 'pattern': 'minecraft:flow'},
                {'color': 'orange', 'pattern': 'minecraft:curly_border'}],
    }
    return {'id': 'minecraft:banner', 'patterns': designs[kind]}


def wall_banner(g, x, y, z, facing, kind='air'):
    color = {'air': 'orange', 'wind': 'yellow', 'sky': 'white'}[kind]
    g.set(x, y, z, color + '_wall_banner', nbt=banner_nbt(kind), facing=facing)


def chest(g, x, y, z, facing):
    g.set(x, y, z, 'chest', nbt={'id': 'minecraft:chest', 'LootTable': LOOT}, facing=facing, type='single', waterlogged=False)


def jigsaw(g, x, y, z, orientation, name, target, pool, final_state, joint='aligned'):
    g.set(x, y, z, 'jigsaw', nbt={'id': 'minecraft:jigsaw', 'name': name, 'target': target, 'pool': pool,
                                  'final_state': final_state, 'joint': joint,
                                  'placement_priority': 0, 'selection_priority': 0},
          orientation=orientation)


def lantern_chain(g, x, y_top, z, length):
    """Chain hanging down from y_top (inclusive) with a hanging lantern below it."""
    for i in range(length):
        g.set(x, y_top - i, z, 'iron_chain', axis='y')
    g.set(x, y_top - length, z, 'lantern', hanging=True)


def ring_cells(cx, cz, rmin, rmax):
    """Cells with rmin < distance <= rmax around (cx, cz)."""
    r = int(math.ceil(rmax))
    for dx in range(-r, r + 1):
        for dz in range(-r, r + 1):
            d = math.hypot(dx, dz)
            if rmin < d <= rmax:
                yield cx + dx, cz + dz, dx, dz


def disc(g, cx, y, cz, r, name, **props):
    for x, z, _, _ in ring_cells(cx, cz, -1, r):
        g.set(x, y, z, name, **props)


def cone(g, cx, cz, y0, r0, dy, block, stairs):
    """Steep round cone. dy=+1: normal roof growing upwards; dy=-1: upside-down roof hanging down.
    Returns the y of the tip block."""
    half = 'bottom' if dy > 0 else 'top'
    y, r = y0, r0
    while r > 1.0:
        for x, z, dx, dz in ring_cells(cx, cz, -1, r):
            if math.hypot(dx, dz) > r - 1:
                f = toward_center(dx, dz)
                if f:
                    g.set(x, y, z, stairs, facing=f, half=half, shape='straight', waterlogged=False)
                else:
                    g.set(x, y, z, block)
            else:
                g.set(x, y, z, block)
        y += dy
        if r - 1 > 1.0:
            disc(g, cx, y, cz, r - 1, block)
            y += dy
        r -= 1
    g.set(cx, y, cz, block)
    return y


def pyramid(g, cx, cz, y0, r0, dy, block, stairs, seal=None, seal_from=0, r_min=0):
    """Square stepped roof (rings of stairs facing the centre). seal: block to close the bottom layer
    between seal_from and r0-1 (so you cannot look into the hollow roof from below)."""
    half = 'bottom' if dy > 0 else 'top'
    y = y0
    for k in range(r0 - r_min + 1):
        r = r0 - k
        for dx in range(-r, r + 1):
            for dz in range(-r, r + 1):
                c = max(abs(dx), abs(dz))
                if c == r:
                    f = toward_center(dx, dz)
                    if f and r > 0:
                        g.set(cx + dx, y, cz + dz, stairs, facing=f, half=half, shape='straight', waterlogged=False)
                    else:
                        g.set(cx + dx, y, cz + dz, block)
                elif k == 0 and seal and c >= seal_from:
                    g.set(cx + dx, y, cz + dz, seal)
        y += dy
    return y - dy


def solid_pyramid(g, cx, cz, y0, r0, dy, block, stairs):
    """Like pyramid() but every layer is filled (used for hanging inverted roofs)."""
    half = 'bottom' if dy > 0 else 'top'
    y = y0
    for k in range(r0 + 1):
        r = r0 - k
        for dx in range(-r, r + 1):
            for dz in range(-r, r + 1):
                c = max(abs(dx), abs(dz))
                f = toward_center(dx, dz)
                if c == r and f and r > 0:
                    g.set(cx + dx, y, cz + dz, stairs, facing=f, half=half, shape='straight', waterlogged=False)
                else:
                    g.set(cx + dx, y, cz + dz, block)
        y += dy
    return y - dy


def angle_noise(rng):
    ph = [rng.uniform(0, 2 * math.pi) for _ in range(4)]
    amp = [0.6, 0.5, 0.35, 0.25]
    return lambda th: sum(a * math.sin((i + 2) * th + p) for i, (a, p) in enumerate(zip(amp, ph)))


def rock_block(rng, y, layer_shift=0):
    band = ((y + layer_shift) // 3) % 5
    r = rng.random()
    if r < 0.05:
        return 'calcite'
    if r < 0.12:
        return 'cobblestone'
    return ['stone', 'andesite', 'stone', 'tuff', 'stone'][band]


def hang_decor(g, rng, columns, bottom, exclude, chance=1.0):
    """Dripstone, glow-berry vines, roots and spore blossoms below the rock."""
    for (x, z) in columns:
        if (x, z) in exclude or rng.random() > chance:
            continue
        yb = bottom[(x, z)]
        if not g.name(x, yb, z) or not is_full(g.name(x, yb, z)):
            continue
        r = rng.random()
        if r < 0.10:
            n = rng.randint(1, 4)
            if all(g.empty(x, yb - i, z) for i in range(1, n + 2)):
                th = {1: ['tip'], 2: ['frustum', 'tip'], 3: ['base', 'frustum', 'tip']}.get(n, ['base'] + ['middle'] * (n - 3) + ['frustum', 'tip'])
                for i, t in enumerate(th):
                    g.set(x, yb - 1 - i, z, 'pointed_dripstone', thickness=t, vertical_direction='down', waterlogged=False)
        elif r < 0.14:
            n = rng.randint(2, 6)
            if all(g.empty(x, yb - i, z) for i in range(1, n + 2)):
                for i in range(n - 1):
                    g.set(x, yb - 1 - i, z, 'cave_vines_plant', berries=rng.random() < 0.4)
                g.set(x, yb - n, z, 'cave_vines', age=25, berries=rng.random() < 0.5)
        elif r < 0.17:
            if g.empty(x, yb - 1, z):
                g.set(x, yb - 1, z, 'hanging_roots', waterlogged=False)
        elif r < 0.185:
            if g.empty(x, yb - 1, z):
                g.set(x, yb - 1, z, 'spore_blossom')


def garden(g, rng, cells, y_ground):
    """Grass decoration on top of grass blocks at y_ground (plants at y_ground+1)."""
    flowers = ['oxeye_daisy', 'cornflower', 'azure_bluet', 'lily_of_the_valley']
    for (x, z) in cells:
        if g.name(x, y_ground, z) != 'minecraft:grass_block' or not g.empty(x, y_ground + 1, z):
            continue
        r = rng.random()
        if r < 0.28:
            g.set(x, y_ground + 1, z, 'short_grass')
        elif r < 0.33:
            g.set(x, y_ground + 1, z, rng.choice(flowers))
        elif r < 0.37:
            g.set(x, y_ground + 1, z, 'pink_petals', facing=rng.choice(FACINGS), flower_amount=rng.randint(1, 4))
        elif r < 0.40:
            g.set(x, y_ground + 1, z, 'moss_carpet')
        elif r < 0.42:
            g.set(x, y_ground + 1, z, rng.choice(['azalea', 'flowering_azalea']))


def cherry_tree(g, rng, x, y, z):
    """Small cherry tree standing on (x, y-1, z)."""
    h = rng.randint(3, 4)
    for i in range(h):
        g.set(x, y + i, z, 'cherry_log', axis='y')
    top = y + h
    for dx in range(-2, 3):
        for dz in range(-2, 3):
            for dy in range(-1, 2):
                d = abs(dx) + abs(dz) + abs(dy) * 1.5
                if d <= 3 and rng.random() > 0.12 and g.empty(x + dx, top + dy, z + dz):
                    g.set(x + dx, top + dy, z + dz, 'cherry_leaves', persistent=True, distance=1, waterlogged=False)
    g.set(x, top, z, 'cherry_leaves', persistent=True, distance=1, waterlogged=False)


def lamp_post(g, x, y, z, height=2):
    for i in range(height):
        g.set(x, y + i, z, 'acacia_fence')
    g.set(x, y + height, z, 'lantern', hanging=False)

# --------------------------------------------------------------------------------------------- main island
# Global coordinates for the core+underside column: x, z in 0..46, Y in -48..47.
# core = Y 0..47, underside = Y -48..-1.

C = 23
TOP = 9          # grass surface of the island
PLAZA = 10       # platform floor block (walk at 11)
POOL = NS + ':air_temple/'
RING = [(0, -1), (1, -1), (1, 0), (1, 1), (0, 1), (-1, 1), (-1, 0), (-1, -1)]   # spiral stair cells, clockwise
SPIRAL_TOP, SPIRAL_BOTTOM = PLAZA, -33
SMALL_TOWERS = [(C + 15, C, 0), (C, C + 15, 1), (C - 15, C, 2), (C, C - 15, 3)]   # (x, z, axis k)


def build_main():
    g = Grid()
    rng = random.Random(7051)
    noise = angle_noise(rng)
    bottom = {}

    # ---- rock (top part, Y 0..TOP) and underside
    bumps = []
    for i in range(9):
        ang = rng.uniform(0, 2 * math.pi)
        k = i % 4
        ang = math.pi / 4 + k * math.pi / 2 + rng.uniform(-0.35, 0.35)   # keep the axes free for walkways
        dist = rng.uniform(6, 16)
        bumps.append((C + dist * math.cos(ang), C + dist * math.sin(ang), rng.uniform(4, 10), rng.uniform(1.4, 2.6)))
    for x in range(47):
        for z in range(47):
            dx, dz = x - C, z - C
            d = math.hypot(dx, dz)
            th = math.atan2(dz, dx)
            n = noise(th)
            for y in range(0, TOP + 1):
                R = min(22.9, 19.8 + 0.33 * y + 1.2 * n)
                if d <= R:
                    if y == TOP:
                        g.set(x, y, z, 'grass_block', snowy=False)
                    elif y >= TOP - 2:
                        g.set(x, y, z, 'dirt' if rng.random() > 0.15 else 'coarse_dirt')
                    else:
                        g.set(x, y, z, rock_block(rng, y))
            Rb = 19.4 + 1.2 * n
            if d <= Rb:
                t = d / Rb
                depth = 20 * (1 - t ** 1.6)
                for (bx, bz, a, s) in bumps:
                    depth += a * math.exp(-((x - bx) ** 2 + (z - bz) ** 2) / (2 * s * s))
                depth += rng.uniform(-0.6, 0.6)
                yb = max(-40, int(round(-1 - depth)))
                for y in range(yb, 0):
                    g.set(x, y, z, rock_block(rng, y, int(2 * n)))
                bottom[(x, z)] = yb

    def rock_bottom(x, z):
        return bottom.get((x, z), 0)

    # ---- plaza
    for dx in range(-15, 16):
        for dz in range(-15, 16):
            c = max(abs(dx), abs(dz))
            x, z = C + dx, C + dz
            if c == 15:
                m = 'quartz_bricks'
            elif c == 11:
                m = 'orange_terracotta'
            elif min(abs(dx), abs(dz)) <= 1:
                m = 'smooth_quartz'
            else:
                m = 'calcite' if ((dx // 2 + dz // 2) % 2 == 0) else 'smooth_quartz'
            g.set(x, PLAZA, z, m)
            g.set(x, TOP, z, 'quartz_bricks' if c >= 14 else 'stone')
            for y in range(PLAZA + 1, PLAZA + 4):
                g.air(x, y, z)
            if c == 15 and min(abs(dx), abs(dz)) > 2:
                g.set(x, PLAZA + 1, z, 'acacia_fence')
    # stairs from the grass up to the plaza + paths + gates on the 4 axes
    for k in range(4):
        for b in range(-2, 3):
            dx, dz = axis_xz(k, 16, b)
            g.set(C + dx, PLAZA, C + dz, 'quartz_stairs', facing=rot_facing('west', k), half='bottom', shape='straight', waterlogged=False)
            for y in range(PLAZA + 1, PLAZA + 4):
                g.air(C + dx, y, C + dz)
        for a in range(17, 24):
            for b in range(-2, 3):
                dx, dz = axis_xz(k, a, b)
                x, z = C + dx, C + dz
                if a <= 19 and abs(b) <= 1:
                    if g.name(x, TOP, z):
                        g.set(x, TOP, z, 'dirt_path')
                elif a >= 20:
                    g.set(x, TOP, z, 'quartz_bricks' if abs(b) < 2 else 'orange_terracotta')
                    for y in range(TOP - 3, TOP):
                        if g.empty(x, y, z):
                            g.set(x, y, z, 'stone_bricks')
                    for y in range(TOP + 1, TOP + 5):
                        g.air(x, y, z)
        # gate
        for b in (-2, 2):
            dx, dz = axis_xz(k, 20, b)
            for y in range(TOP + 1, TOP + 5):
                g.set(C + dx, y, C + dz, 'quartz_pillar', axis='y')
            ox, oz = axis_xz(k, 21, b)
            wall_banner(g, C + ox, TOP + 4, C + oz, rot_facing('east', k), 'air')
            ix, iz = axis_xz(k, 19, b)
            wall_banner(g, C + ix, TOP + 4, C + iz, rot_facing('west', k), 'wind')
        for b in range(-2, 3):
            dx, dz = axis_xz(k, 20, b)
            g.set(C + dx, TOP + 5, C + dz, 'orange_terracotta')
        for b in range(-3, 4):
            dx, dz = axis_xz(k, 20, b)
            g.set(C + dx, TOP + 6, C + dz, 'prismarine_brick_slab', type='bottom', waterlogged=False)
        for a in (19, 21):
            for b in range(-3, 4):
                dx, dz = axis_xz(k, a, b)
                g.set(C + dx, TOP + 6 if abs(b) == 3 else TOP + 5, C + dz, 'prismarine_brick_stairs',
                      facing=rot_facing('east' if a == 19 else 'west', k), half='bottom', shape='straight', waterlogged=False)
        for a in (21, 22, 23):
            for b in (-2, 2):
                dx, dz = axis_xz(k, a, b)
                g.set(C + dx, TOP + 1, C + dz, 'acacia_fence')
        for a in (18,):
            for b in (-3, 3):
                dx, dz = axis_xz(k, a, b)
                lamp_post(g, C + dx, TOP + 1, C + dz)
        # bridge jigsaw at the outer edge of the gate deck
        dx, dz = axis_xz(k, 23, 0)
        jigsaw(g, C + dx, TOP, C + dz, rot_facing('east', k) + '_up', NS + ':temple_gate', NS + ':bridge_in',
               POOL + 'bridges', 'minecraft:quartz_bricks')

    # ---- central hall (walls cheb 7, Y 11..19)
    W = 7
    for dx in range(-W, W + 1):
        for dz in range(-W, W + 1):
            c = max(abs(dx), abs(dz))
            x, z = C + dx, C + dz
            if c == W:
                off = dz if abs(dx) == W else dx
                for y in range(PLAZA + 1, PLAZA + 10):
                    if abs(off) in (3, 7):
                        m, pr = 'quartz_pillar', {'axis': 'y'}
                    elif y == PLAZA + 9:
                        m, pr = 'orange_terracotta', {}
                    elif y == PLAZA + 1:
                        m, pr = 'quartz_bricks', {}
                    else:
                        m, pr = 'smooth_quartz', {}
                    if abs(off) <= 1 and y <= PLAZA + 3:
                        m, pr = 'air', {}
                    elif abs(off) <= 2 and y == PLAZA + 4:
                        m, pr = 'orange_terracotta', {}
                    elif abs(off) == 5 and PLAZA + 4 <= y <= PLAZA + 6:
                        m, pr = 'light_blue_stained_glass_pane', {}
                    g.set(x, y, z, m, **pr)
            elif c < W:
                for y in range(PLAZA + 1, PLAZA + 10):
                    g.air(x, y, z)
    # ceiling, tier-1 roof, drum, tier-2 roof
    for dx in range(-8, 9):
        for dz in range(-8, 9):
            c = max(abs(dx), abs(dz))
            if c >= 4:
                g.set(C + dx, PLAZA + 10, C + dz, 'smooth_quartz' if c != 8 else 'orange_terracotta')
            else:
                for y in range(PLAZA + 10, PLAZA + 20):
                    g.air(C + dx, y, C + dz)
    pyramid(g, C, C, PLAZA + 10, 9, 1, 'prismarine_bricks', 'prismarine_brick_stairs', r_min=5)
    for dx in range(-4, 5):
        for dz in range(-4, 5):
            if max(abs(dx), abs(dz)) != 4:
                continue
            off = dz if abs(dx) == 4 else dx
            for y in range(PLAZA + 11, PLAZA + 20):
                if abs(off) == 4:
                    g.set(C + dx, y, C + dz, 'quartz_pillar', axis='y')
                elif y in (PLAZA + 15, PLAZA + 19):
                    g.set(C + dx, y, C + dz, 'orange_terracotta')
                elif abs(off) <= 1 and PLAZA + 16 <= y <= PLAZA + 18:
                    g.set(C + dx, y, C + dz, 'light_blue_stained_glass_pane')
                else:
                    g.set(C + dx, y, C + dz, 'calcite')
    apex = pyramid(g, C, C, PLAZA + 20, 6, 1, 'prismarine_bricks', 'prismarine_brick_stairs', seal='smooth_quartz', seal_from=4)
    g.set(C, apex + 1, C, 'waxed_copper_block')
    for y in range(apex + 2, apex + 5):
        g.set(C, y, C, 'end_rod', facing='up')
    # big wind chime in the middle and four smaller ones
    lantern_chain(g, C, apex - 1, C, apex - 1 - (PLAZA + 4))
    for sx in (-2, 2):
        for sz in (-2, 2):
            ytop = PLAZA + 20 + (6 - 2) - 1
            lantern_chain(g, C + sx, ytop, C + sz, ytop - (PLAZA + 13))
    for k in range(4):
        dx, dz = axis_xz(k, 5, 0)
        g.set(C + dx, PLAZA + 9, C + dz, 'amethyst_cluster', facing='down', waterlogged=False)
        for b in (-5, 5):
            dx, dz = axis_xz(k, 5, b)
            lantern_chain(g, C + dx, PLAZA + 9, C + dz, 1)
        # banners on the inner walls
        for b in (-3, 3):
            dx, dz = axis_xz(k, 6, b)
            wall_banner(g, C + dx, PLAZA + 7, C + dz, rot_facing('west', k), 'air' if b < 0 else 'sky')
        # carpets
        for b in range(-4, 5):
            for a in (3, 4):
                if abs(b) <= a:
                    dx, dz = axis_xz(k, a, b)
                    if max(abs(dx), abs(dz)) == a:
                        g.set(C + dx, PLAZA + 1, C + dz, 'yellow_carpet' if a == 3 else 'orange_carpet')
    chest(g, C + 6, PLAZA + 1, C - 3, 'west')
    chest(g, C - 6, PLAZA + 1, C + 3, 'east')
    for (px, pz) in ((C + 6, C + 6), (C - 6, C - 6), (C + 6, C - 6), (C - 6, C + 6)):
        g.set(px, PLAZA + 1, pz, 'potted_azalea_bush')

    # ---- four corner towers on the plaza
    for (sx, sz) in ((1, 1), (1, -1), (-1, 1), (-1, -1)):
        tx, tz = C + 12 * sx, C + 12 * sz
        for x, z, dx, dz in ring_cells(tx, tz, -1, 3.6):
            d = math.hypot(dx, dz)
            for y in range(PLAZA + 1, PLAZA + 17):
                if d > 2.5:
                    if y in (PLAZA + 9, PLAZA + 16):
                        g.set(x, y, z, 'orange_terracotta')
                    elif y == PLAZA + 1:
                        g.set(x, y, z, 'quartz_bricks')
                    else:
                        g.set(x, y, z, 'calcite')
                else:
                    g.air(x, y, z)
            if d <= 2.5:
                g.set(x, PLAZA + 9, z, 'smooth_quartz')
                g.set(x, PLAZA + 16, z, 'smooth_quartz')
        # door towards the hall (along x), windows on the other sides
        door = (tx - 3 * sx, tz)
        g.air(door[0], PLAZA + 1, door[1])
        g.air(door[0], PLAZA + 2, door[1])
        for (wx, wz) in ((tx, tz + 3), (tx, tz - 3)):
            g.set(wx, PLAZA + 4, wz, 'light_blue_stained_glass_pane')
            g.set(wx, PLAZA + 12, wz, 'light_blue_stained_glass_pane')
            g.set(wx, PLAZA + 13, wz, 'light_blue_stained_glass_pane')
        g.set(door[0] - sx, PLAZA + 4, door[1], 'orange_wall_banner', nbt=banner_nbt('air'), facing='west' if sx > 0 else 'east')
        # ladder on the far wall up to the upper room
        lx = tx + 2 * sx
        for y in range(PLAZA + 1, PLAZA + 10):
            g.set(lx, y, tz, 'ladder', facing='west' if sx > 0 else 'east', waterlogged=False)
        g.set(tx, PLAZA + 15, tz, 'lantern', hanging=True)
        g.set(tx, PLAZA + 8, tz, 'lantern', hanging=True)
        if sz > 0:
            chest(g, tx, PLAZA + 10, tz + 2, 'north')
        else:
            g.set(tx, PLAZA + 10, tz - 2, 'orange_carpet')
            g.set(tx - 1, PLAZA + 10, tz - 2, 'yellow_carpet')
            g.set(tx + 1, PLAZA + 10, tz - 2, 'potted_azalea_bush')
        tip = cone(g, tx, tz, PLAZA + 17, 4.6, 1, 'prismarine_bricks', 'prismarine_brick_stairs')
        for y in range(tip + 1, tip + 3):
            g.set(tx, y, tz, 'end_rod', facing='up')

    # ---- garden on the grass ring
    grass_cells = [(x, z) for x in range(47) for z in range(47)]
    trees = []
    for k in range(4):
        for b in (-7, 7):
            dx, dz = axis_xz(k, 18 + rng.randint(0, 1), b + rng.randint(-1, 1))
            trees.append((C + dx, C + dz))
    for (x, z) in trees:
        if g.name(x, TOP, z) == 'minecraft:grass_block':
            cherry_tree(g, rng, x, TOP + 1, z)
    garden(g, rng, grass_cells, TOP)

    # ---- central hanging tower (upside-down pagoda under the island)
    for dx in range(-5, 6):
        for dz in range(-5, 6):
            c = max(abs(dx), abs(dz))
            x, z = C + dx, C + dz
            for y in range(-24, -17):
                if c == 5:
                    off = dz if abs(dx) == 5 else dx
                    if y == -18:
                        m = 'orange_terracotta'
                    elif abs(off) == 5:
                        m = 'quartz_pillar'
                    elif y == -24:
                        m = 'quartz_bricks'
                    elif abs(off) == 3 and -22 <= y <= -20:
                        m = 'light_blue_stained_glass_pane'
                    elif off == 0 and y in (-23, -22):
                        m = 'air'
                    else:
                        m = 'calcite'
                    g.set(x, y, z, m, **({'axis': 'y'} if m == 'quartz_pillar' else {}))
                else:
                    if y == -24:
                        g.set(x, y, z, 'smooth_quartz' if (dx + dz) % 2 else 'calcite')
                    elif y == -18:
                        g.set(x, y, z, 'smooth_quartz')
                    else:
                        g.air(x, y, z)
    solid_pyramid(g, C, C, -25, 7, -1, 'prismarine_bricks', 'prismarine_brick_stairs')   # fills -25..-32
    for dx in range(-4, 5):
        for dz in range(-4, 5):
            c = max(abs(dx), abs(dz))
            x, z = C + dx, C + dz
            for y in range(-33, -27):
                if c == 4:
                    off = dz if abs(dx) == 4 else dx
                    if abs(off) == 4:
                        g.set(x, y, z, 'quartz_pillar', axis='y')
                    elif y == -33:
                        g.set(x, y, z, 'quartz_bricks')
                    elif abs(off) == 2 and y in (-31, -30):
                        g.set(x, y, z, 'light_blue_stained_glass_pane')
                    else:
                        g.set(x, y, z, 'calcite')
                elif y == -33:
                    g.set(x, y, z, 'smooth_quartz' if (dx + dz) % 2 else 'orange_terracotta')
                else:
                    g.air(x, y, z)
            if c <= 4:
                g.set(x, -27, z, 'smooth_quartz' if c < 4 else 'orange_terracotta')
    tip = solid_pyramid(g, C, C, -34, 6, -1, 'prismarine_bricks', 'prismarine_brick_stairs')
    g.set(C, tip - 1, C, 'bell', attachment='ceiling', facing='north', powered=False)
    for sx in (-6, 6):
        for sz in (-6, 6):
            g.set(C + sx, -35, C + sz, 'amethyst_cluster', facing='down', waterlogged=False)
    for sx in (-7, 7):
        for sz in (-7, 7):
            lantern_chain(g, C + sx, -26, C + sz, 2)
    wall_banner(g, C, -20, C + 4, 'north', 'air')
    wall_banner(g, C, -20, C - 4, 'south', 'sky')
    chest(g, C + 3, -32, C + 2, 'west')
    wall_banner(g, C - 3, -29, C, 'east', 'wind')
    g.set(C - 3, -32, C - 3, 'potted_azalea_bush')
    for (px, pz) in ((C + 3, C + 3), (C - 3, C + 3)):
        g.set(px, -28, pz, 'lantern', hanging=True)
    for (px, pz) in ((C + 4, C + 4), (C - 4, C - 4), (C + 4, C - 4), (C - 4, C + 4)):
        g.set(px, -19, pz, 'lantern', hanging=True)

    # ---- four small hanging towers with walkways
    for (tx, tz, k) in SMALL_TOWERS:
        door_dir = rot_facing('west', k)          # facing the centre
        for x, z, dx, dz in ring_cells(tx, tz, -1, 3.6):
            d = math.hypot(dx, dz)
            top = rock_bottom(x, z)
            for y in range(-24, top):
                if d > 2.5:
                    if y in (-24, -16, -10):
                        m = 'orange_terracotta'
                    elif y == -9:
                        m = 'quartz_bricks'
                    else:
                        m = 'calcite'
                    g.set(x, y, z, m)
                elif y == -24:
                    g.set(x, y, z, 'smooth_quartz')
                elif y == -16:
                    g.set(x, y, z, 'calcite')
                elif y < -16:
                    g.air(x, y, z)
        for f in FACINGS:
            sx, sz = STEP[f]
            wx, wz = tx + 3 * sx, tz + 3 * sz
            if f == door_dir:
                g.air(wx, -23, wz)
                g.air(wx, -22, wz)
            else:
                g.set(wx, -21, wz, 'light_blue_stained_glass_pane')
                g.set(wx, -20, wz, 'light_blue_stained_glass_pane')
        tip = cone(g, tx, tz, -25, 4.6, -1, 'waxed_oxidized_cut_copper', 'waxed_oxidized_cut_copper_stairs')
        g.set(tx, tip - 1, tz, 'end_rod', facing='down')
        lantern_chain(g, tx, tip - 2, tz, 2)
        g.set(tx, -17, tz, 'lantern', hanging=True)
        far = opposite(door_dir)
        fx, fz = STEP[far]
        wall_banner(g, tx + 2 * fx, -19, tz + 2 * fz, door_dir, 'air' if k % 2 else 'wind')
        if k % 2 == 0:
            chest(g, tx + 2 * fx, -23, tz + 2 * fz, door_dir)
        else:
            lx, lz = STEP[rot_facing(far, 1)]
            g.set(tx + 2 * fx, -23, tz + 2 * fz, 'orange_carpet')
            g.set(tx + 2 * fx + lx, -23, tz + 2 * fz + lz, 'yellow_carpet')
            g.set(tx + 2 * fx - lx, -23, tz + 2 * fz - lz, 'potted_azalea_bush')
        # walkway from the central tower door (a = 5) to the small tower door (a = 12)
        for a in range(6, 12):
            for b in range(-2, 3):
                dx, dz = axis_xz(k, a, b)
                x, z = C + dx, C + dz
                if abs(b) == 2:
                    g.set(x, -24, z, 'stripped_acacia_log', axis='x' if k % 2 == 0 else 'z')
                    g.set(x, -23, z, 'acacia_fence')
                    if a in (7, 10):
                        for y in range(-22, rock_bottom(x, z)):
                            g.set(x, y, z, 'iron_chain', axis='y')
                else:
                    g.set(x, -24, z, 'acacia_planks')
                for y in (-23, -22, -21):
                    if abs(b) < 2:
                        g.air(x, y, z)

    # ---- spiral stair from the hall floor down to the lower room of the central tower
    for (rx, rz) in RING:
        for y in range(SPIRAL_BOTTOM, SPIRAL_TOP + 1):
            g.air(C + rx, y, C + rz)
    for y in range(SPIRAL_BOTTOM, SPIRAL_TOP + 1):
        g.set(C, y, C, 'quartz_pillar', axis='y')
    n = SPIRAL_TOP - SPIRAL_BOTTOM
    for i in range(n + 1):
        y = SPIRAL_TOP - i
        rx, rz = RING[i % 8]
        if i == 0 or i == n or y == -24:
            g.set(C + rx, y, C + rz, 'smooth_quartz')
        else:
            px, pz = RING[(i - 1) % 8]
            f = {(1, 0): 'east', (-1, 0): 'west', (0, 1): 'south', (0, -1): 'north'}[(px - rx, pz - rz)]
            g.set(C + rx, y, C + rz, 'quartz_stairs', facing=f, half='bottom', shape='straight', waterlogged=False)
    # shaft walls through the rock
    for dx in range(-2, 3):
        for dz in range(-2, 3):
            if max(abs(dx), abs(dz)) != 2:
                continue
            for y in range(-18, TOP + 1):
                lit = (y % 6 == 0) and (dx == 0 or dz == 0)
                g.set(C + dx, y, C + dz, 'shroomlight' if lit else 'stone_bricks')
            if (dx, dz) != (0, -2):
                g.set(C + dx, PLAZA + 1, C + dz, 'acacia_fence')
    g.set(C, PLAZA, C - 2, 'smooth_quartz')
    # vertical jigsaw pair in the centre pillar: core bottom -> underside top
    jigsaw(g, C, 0, C, 'down_south', NS + ':core_bottom', NS + ':underside_in', POOL + 'undersides', 'minecraft:quartz_pillar')
    jigsaw(g, C, -1, C, 'up_south', NS + ':underside_in', 'minecraft:empty', 'minecraft:empty', 'minecraft:quartz_pillar')

    # ---- hanging decoration below the rock (not over walkways/towers)
    exclude = set()
    for (tx, tz, k) in SMALL_TOWERS:
        for x, z, _, _ in ring_cells(tx, tz, -1, 5.5):
            exclude.add((x, z))
        for a in range(4, 14):
            for b in range(-3, 4):
                dx, dz = axis_xz(k, a, b)
                exclude.add((C + dx, C + dz))
    for dx in range(-8, 9):
        for dz in range(-8, 9):
            exclude.add((C + dx, C + dz))
    hang_decor(g, rng, sorted(bottom), bottom, exclude)
    connect_pass(g)
    return g

# --------------------------------------------------------------------------------------------- bridge


def build_bridge():
    g = Grid()
    L, D = 15, 5          # length (x), deck height
    for x in range(L):
        for z in range(1, 6):
            if z in (1, 5):
                g.set(x, D, z, 'quartz_bricks')
                g.set(x, D - 1, z, 'orange_terracotta')
                if x not in (0, L - 1):
                    g.set(x, D + 1, z, 'acacia_fence')
            else:
                g.set(x, D, z, 'smooth_quartz' if z == 3 else 'calcite')
                g.set(x, D - 1, z, 'smooth_quartz_slab', type='top', waterlogged=False)
        keel = int(round(3 * (1 - ((x - 7) / 7.5) ** 2)))
        for y in range(D - 1 - keel, D):
            g.set(x, y, 3, 'stone_bricks')
        for y in range(D + 1, D + 4):
            for z in range(2, 5):
                g.air(x, y, z)
    for x in (1, L - 2):
        for z in (1, 5):
            for y in range(D + 1, D + 4):
                g.set(x, y, z, 'quartz_pillar', axis='y')
            g.set(x, D + 4, z, 'lantern', hanging=False)
    for x in (4, 10):
        g.set(x, D - 2, 1, 'lantern', hanging=True)
        g.set(x, D - 2, 5, 'lantern', hanging=True)
    wall_banner(g, 7, D - 1, 0, 'north', 'air')
    wall_banner(g, 7, D - 1, 6, 'south', 'wind')
    jigsaw(g, 0, D, 3, 'west_up', NS + ':bridge_in', 'minecraft:empty', 'minecraft:empty', 'minecraft:smooth_quartz')
    jigsaw(g, L - 1, D, 3, 'east_up', NS + ':bridge_out', NS + ':islet_in', POOL + 'islets', 'minecraft:smooth_quartz')
    connect_pass(g)
    return g

# --------------------------------------------------------------------------------------------- islets
# 25x48x25, centre (12, *, 12), grass deck at y = IDECK, bridge jigsaw at (0, IDECK, 12) facing west.

IC = 12
IDECK = 26
ISIZE = (25, 48, 25)


def islet_base(g, rng, layer_shift):
    noise = angle_noise(rng)
    bottom = {}
    for x in range(25):
        for z in range(25):
            dx, dz = x - IC, z - IC
            d = math.hypot(dx, dz)
            n = noise(math.atan2(dz, dx))
            for y in range(IDECK - 5, IDECK + 1):
                R = min(11.9, 8.6 + 0.35 * (y - (IDECK - 5)) + 1.0 * n)
                if d <= R:
                    if y == IDECK:
                        g.set(x, y, z, 'grass_block', snowy=False)
                    elif y >= IDECK - 2:
                        g.set(x, y, z, 'dirt')
                    else:
                        g.set(x, y, z, rock_block(rng, y, layer_shift))
                    bottom[(x, z)] = min(bottom.get((x, z), y), y)
            Rb = 8.4 + 1.0 * n
            if d <= Rb:
                depth = 6 * (1 - (d / Rb) ** 1.5) + rng.uniform(-0.5, 0.5)
                yb = int(round(IDECK - 6 - depth))
                for y in range(yb, IDECK - 5):
                    g.set(x, y, z, rock_block(rng, y, layer_shift))
                bottom[(x, z)] = yb
    # deck from the jigsaw (x = 0) onto the rock
    for x in range(0, 6):
        for z in range(IC - 2, IC + 3):
            edge = abs(z - IC) == 2
            if x <= 3 or g.empty(x, IDECK, z):
                g.set(x, IDECK, z, 'orange_terracotta' if edge else 'quartz_bricks')
                for y in range(IDECK - 2, IDECK):
                    if g.empty(x, y, z):
                        g.set(x, y, z, 'stone_bricks')
            elif not edge:
                g.set(x, IDECK, z, 'dirt_path')
            for y in range(IDECK + 1, IDECK + 4):
                g.air(x, y, z)
            if edge and 0 < x <= 3:
                g.set(x, IDECK + 1, z, 'acacia_fence')
    for x in range(6, IC - 3):
        for z in range(IC - 1, IC + 2):
            if g.name(x, IDECK, z) == 'minecraft:grass_block':
                g.set(x, IDECK, z, 'dirt_path')
    lamp_post(g, 4, IDECK + 1, IC - 3)
    lamp_post(g, 4, IDECK + 1, IC + 3)
    jigsaw(g, 0, IDECK, IC, 'west_up', NS + ':islet_in', 'minecraft:empty', 'minecraft:empty', 'minecraft:quartz_bricks')
    return bottom


def islet_finish(g, rng, bottom, trees, keep_free):
    for (x, z) in trees:
        if g.name(x, IDECK, z) == 'minecraft:grass_block':
            cherry_tree(g, rng, x, IDECK + 1, z)
    garden(g, rng, [(x, z) for x in range(25) for z in range(25)], IDECK)
    exclude = {(x, z) for x, z, _, _ in ring_cells(IC, IC, -1, keep_free)}
    hang_decor(g, rng, sorted(bottom), bottom, exclude)
    connect_pass(g)


def build_islet_shrine():
    """Open meditation pavilion with a bell on top, a hanging room with an upside-down roof below."""
    g = Grid()
    rng = random.Random(9133)
    bottom = islet_base(g, rng, 1)
    top = IDECK
    for dx in range(-5, 6):
        for dz in range(-5, 6):
            c = max(abs(dx), abs(dz))
            g.set(IC + dx, top, IC + dz, 'quartz_bricks' if c == 5 else ('orange_terracotta' if c == 3 else 'smooth_quartz'))
            for y in range(top + 1, top + 6):
                g.air(IC + dx, y, IC + dz)
    for sx in (-4, 4):
        for sz in (-4, 4):
            for y in range(top + 1, top + 6):
                g.set(IC + sx, y, IC + sz, 'quartz_pillar', axis='y')
    for dx in range(-4, 5):
        for dz in range(-4, 5):
            c = max(abs(dx), abs(dz))
            g.set(IC + dx, top + 6, IC + dz, 'orange_terracotta' if c == 4 else 'smooth_quartz')
    apex = pyramid(g, IC, IC, top + 7, 6, 1, 'prismarine_bricks', 'prismarine_brick_stairs', seal='smooth_quartz', seal_from=4)
    for y in range(apex + 1, apex + 4):
        g.set(IC, y, IC, 'end_rod', facing='up')
    for sx in (-3, 3):
        for sz in (-3, 3):
            lantern_chain(g, IC + sx, top + 5, IC + sz, 1)
    for k in range(4):
        dx, dz = axis_xz(k, 2, 0)
        g.set(IC + dx, top + 5, IC + dz, 'amethyst_cluster', facing='down', waterlogged=False)
        for b in range(-2, 3):
            dx, dz = axis_xz(k, 2, b)
            g.set(IC + dx, top + 1, IC + dz, 'orange_carpet' if b % 2 else 'yellow_carpet')
        dx, dz = axis_xz(k, 5, 0)
        wall_banner(g, IC + dx, top + 6, IC + dz, rot_facing('east', k), 'air' if k % 2 else 'sky')
    g.set(IC, top + 5, IC, 'bell', attachment='ceiling', facing='north', powered=False)
    # trapdoor + ladder down to the hanging room
    fl = IDECK - 16                                    # hanging room floor
    g.set(IC, top, IC, 'acacia_trapdoor', facing='south', half='top', open=False, powered=False, waterlogged=False)
    for y in range(fl + 1, top):
        g.set(IC, y, IC - 1, 'calcite')
        g.set(IC, y, IC, 'ladder', facing='south', waterlogged=False)
    for x, z, dx, dz in ring_cells(IC, IC, -1, 3.6):
        d = math.hypot(dx, dz)
        for y in range(fl, bottom.get((x, z), fl + 5)):
            if d > 2.5:
                g.set(x, y, z, 'orange_terracotta' if y in (fl, fl + 4) else 'calcite')
            elif y == fl:
                g.set(x, y, z, 'smooth_quartz')
            elif y == fl + 4:
                if (x, z) != (IC, IC):
                    g.set(x, y, z, 'calcite')
            elif y < fl + 4 and (x, z) not in ((IC, IC), (IC, IC - 1)):
                g.air(x, y, z)
    for f in ('north', 'south', 'east', 'west'):
        sx, sz = STEP[f]
        g.set(IC + 3 * sx, fl + 2, IC + 3 * sz, 'light_blue_stained_glass_pane')
    chest(g, IC + 2, fl + 1, IC, 'west')
    wall_banner(g, IC, fl + 3, IC + 2, 'north', 'sky')
    g.set(IC - 2, fl + 1, IC + 1, 'lantern', hanging=False)
    tip = cone(g, IC, IC, fl - 1, 4.6, -1, 'waxed_oxidized_cut_copper', 'waxed_oxidized_cut_copper_stairs')
    lantern_chain(g, IC, tip - 1, IC, 1)
    islet_finish(g, rng, bottom, ((IC + 7, IC + 5), (IC + 6, IC - 6), (IC - 5, IC + 7)), 5.5)
    return g


def build_islet_tower():
    """Slender lookout tower on top, an upside-down mini pagoda with a bell hanging below."""
    g = Grid()
    rng = random.Random(4421)
    bottom = islet_base(g, rng, 2)
    base = IDECK
    for x, z, dx, dz in ring_cells(IC, IC, -1, 3.6):
        d = math.hypot(dx, dz)
        g.set(x, base, z, 'quartz_bricks' if d > 2.5 else 'smooth_quartz')
        for y in range(base + 1, base + 13):
            if d > 2.5:
                g.set(x, y, z, 'orange_terracotta' if y in (base + 1, base + 6, base + 12) else 'calcite')
            elif y == base + 6:
                g.set(x, y, z, 'smooth_quartz')
            else:
                g.air(x, y, z)
    g.air(IC - 3, base + 1, IC)                         # door towards the bridge (west)
    g.air(IC - 3, base + 2, IC)
    for f in ('north', 'south', 'east', 'west'):
        sx, sz = STEP[f]
        if f != 'west':
            g.set(IC + 3 * sx, base + 3, IC + 3 * sz, 'light_blue_stained_glass_pane')
        if f != 'east':
            for y in (base + 8, base + 9, base + 10):
                g.set(IC + 3 * sx, y, IC + 3 * sz, 'light_blue_stained_glass_pane')
    for y in range(base + 1, base + 7):
        g.set(IC + 2, y, IC, 'ladder', facing='west', waterlogged=False)
    chest(g, IC, base + 1, IC + 2, 'north')
    wall_banner(g, IC, base + 4, IC - 2, 'south', 'wind')
    wall_banner(g, IC - 4, base + 4, IC + 1, 'west', 'air')
    g.set(IC, base + 11, IC, 'lantern', hanging=True)
    g.set(IC, base + 5, IC, 'lantern', hanging=True)
    tip = cone(g, IC, IC, base + 13, 4.6, 1, 'prismarine_bricks', 'prismarine_brick_stairs')
    assert tip <= 47, tip
    # upside-down mini pagoda below the rock
    body = IDECK - 13
    for dx in range(-3, 4):
        for dz in range(-3, 4):
            x, z = IC + dx, IC + dz
            for y in range(body, bottom.get((x, z), body + 3)):
                c = max(abs(dx), abs(dz))
                if c == 3 and (dx == 0 or dz == 0) and y == body + 1:
                    g.set(x, y, z, 'light_blue_stained_glass_pane')
                elif c == 3 and abs(dx) == abs(dz):
                    g.set(x, y, z, 'quartz_pillar', axis='y')
                else:
                    g.set(x, y, z, 'orange_terracotta' if y == body else 'calcite')
    y = solid_pyramid(g, IC, IC, body - 1, 5, -1, 'prismarine_bricks', 'prismarine_brick_stairs')
    g.set(IC, y - 1, IC, 'bell', attachment='ceiling', facing='north', powered=False)
    for sx in (-5, 5):
        for sz in (-5, 5):
            lantern_chain(g, IC + sx, body - 2, IC + sz, 1)
    islet_finish(g, rng, bottom, ((IC + 6, IC + 6), (IC - 5, IC + 7), (IC + 7, IC - 5)), 6.5)
    return g

# --------------------------------------------------------------------------------------------- export


def template(g, origin, size):
    ox, oy, oz = origin
    sx, sy, sz = size
    palette, index = [], {}
    full, other, ents = [], [], []
    for (x, y, z), (name, props, nbt) in g.b.items():
        lx, ly, lz = x - ox, y - oy, z - oz
        if not (0 <= lx < sx and 0 <= ly < sy and 0 <= lz < sz):
            continue
        key = (name, props)
        if key not in index:
            index[key] = len(palette)
            entry = {'Name': name}
            if props:
                entry['Properties'] = dict(props)
            palette.append(entry)
        blk = {'pos': [lx, ly, lz], 'state': index[key]}
        if nbt is not None:
            blk['nbt'] = nbt
            ents.append(blk)
        elif is_full(name):
            full.append(blk)
        else:
            other.append(blk)
    order = lambda b: (b['pos'][1], b['pos'][0], b['pos'][2])
    blocks = sorted(full, key=order) + sorted(other, key=order) + sorted(ents, key=order)
    return {'size': [sx, sy, sz], 'entities': [], 'blocks': blocks, 'palette': palette, 'DataVersion': DATA_VERSION}


def covered(g, pieces):
    for (x, y, z) in g.b:
        if not any(0 <= x - o[0] < s[0] and 0 <= y - o[1] < s[1] and 0 <= z - o[2] < s[2] for o, s in pieces):
            raise SystemExit('block outside all pieces: %r %r' % ((x, y, z), g.b[(x, y, z)]))


def validate(path, expect_size):
    d = nbt_load(open(path, 'rb').read())
    assert d['DataVersion'] == DATA_VERSION
    assert d['size'] == list(expect_size), d['size']
    assert all(0 < s <= 48 for s in d['size'])
    pal = d['palette']
    counts = {}
    for b in d['blocks']:
        assert 0 <= b['state'] < len(pal)
        assert all(0 <= p < s for p, s in zip(b['pos'], d['size'])), b
        n = pal[b['state']]['Name']
        counts[n] = counts.get(n, 0) + 1
    seen = set(tuple(b['pos']) for b in d['blocks'])
    assert len(seen) == len(d['blocks']), 'duplicate positions'
    jig = [b['nbt'] for b in d['blocks'] if pal[b['state']]['Name'] == 'minecraft:jigsaw']
    return d, counts, jig


POOLS = {   # pool name -> [(template or None for an empty element, weight)]
    'core': [('core', 1)],
    'undersides': [('underside', 1)],
    'bridges': [('bridge', 3), (None, 1)],      # sometimes a gate just opens into the sky
    'islets': [('islet_shrine', 1), ('islet_tower', 1)],
}


def write_pools(root):
    import json
    out = os.path.join(root, 'src', 'main', 'resources', 'data', NS, 'worldgen', 'template_pool', 'air_temple')
    os.makedirs(out, exist_ok=True)
    for pool, elements in POOLS.items():
        els = []
        for loc, w in elements:
            if loc is None:
                els.append({'element': {'element_type': 'minecraft:empty_pool_element'}, 'weight': w})
            else:
                els.append({'element': {'element_type': 'minecraft:single_pool_element',
                                        'location': POOL + loc,
                                        'processors': NS + ':air_temple_weathering',
                                        'projection': 'rigid'}, 'weight': w})
        with open(os.path.join(out, pool + '.json'), 'w', newline='\n') as f:
            json.dump({'elements': els, 'fallback': 'minecraft:empty'}, f, indent=2)
            f.write('\n')


def main():
    root = os.getcwd()
    if not os.path.isdir(os.path.join(root, 'src', 'main', 'resources')):
        raise SystemExit('run from the repository root')
    out = os.path.join(root, OUT_DIR)
    os.makedirs(out, exist_ok=True)
    write_pools(root)
    main_g = build_main()
    core = ((0, 0, 0), (47, 48, 47))
    under = ((0, -48, 0), (47, 48, 47))
    covered(main_g, [core, under])
    bridge = build_bridge()
    covered(bridge, [((0, 0, 0), (15, 11, 7))])
    shrine = build_islet_shrine()
    covered(shrine, [((0, 0, 0), ISIZE)])
    tower = build_islet_tower()
    covered(tower, [((0, 0, 0), ISIZE)])
    jobs = [('core', main_g, core), ('underside', main_g, under), ('bridge', bridge, ((0, 0, 0), (15, 11, 7))),
            ('islet_shrine', shrine, ((0, 0, 0), ISIZE)), ('islet_tower', tower, ((0, 0, 0), ISIZE))]
    for name, g, (o, s) in jobs:
        path = os.path.join(out, name + '.nbt')
        with open(path, 'wb') as f:
            f.write(nbt_bytes(template(g, o, s)))
        d, counts, jig = validate(path, s)
        print('%-13s size=%s palette=%d blocks=%d chests=%d banners=%d jigsaws=%s' % (
            name, d['size'], len(d['palette']), len(d['blocks']), counts.get('minecraft:chest', 0),
            sum(v for k, v in counts.items() if k.endswith('_banner')),
            [(j['name'], j['pool']) for j in jig]))


if __name__ == '__main__':
    main()
