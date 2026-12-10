#!/usr/bin/env python3
"""Bakes 16-layer PBR WebP texture atlases (albedo, normal, roughness/AO/metallic)
and squircle Android launcher icons across mdpi..xxxhdpi."""
import math
import os
import sys
import numpy as np
from PIL import Image, ImageFilter

TILE = 256
GRID = 4
ATLAS = TILE * GRID  # 1024x1024


def tile_noise(size, period, seed):
    rng = np.random.default_rng(seed)
    g = rng.random((period, period), dtype=np.float32)
    coords = np.linspace(0, period, size, endpoint=False, dtype=np.float32)
    x0 = np.floor(coords).astype(np.int32)
    y0 = x0
    xf = coords - x0
    ux = xf * xf * xf * (xf * (xf * 6.0 - 15.0) + 10.0)
    uy = ux[:, None]
    ux = ux[None, :]
    x1 = (x0 + 1) % period
    y1 = (y0 + 1) % period
    v00 = g[np.ix_(y0, x0)]
    v10 = g[np.ix_(y0, x1)]
    v01 = g[np.ix_(y1, x0)]
    v11 = g[np.ix_(y1, x1)]
    nx0 = v00 * (1.0 - ux) + v10 * ux
    nx1 = v01 * (1.0 - ux) + v11 * ux
    return nx0 * (1.0 - uy) + nx1 * uy


def tile_fbm(size, base_period, octaves, seed, persistence=0.52):
    acc = np.zeros((size, size), dtype=np.float32)
    amp = 1.0
    norm = 0.0
    p = base_period
    for i in range(octaves):
        acc += amp * tile_noise(size, min(p, size), seed + i * 37)
        norm += amp
        amp *= persistence
        p *= 2
    return acc / norm


def tile_voronoi(size, cells, seed):
    rng = np.random.default_rng(seed)
    pts_y = rng.random((cells, cells), dtype=np.float32)
    pts_x = rng.random((cells, cells), dtype=np.float32)
    y = np.linspace(0, cells, size, endpoint=False, dtype=np.float32)[:, None]
    x = np.linspace(0, cells, size, endpoint=False, dtype=np.float32)[None, :]
    iy = np.floor(y).astype(np.int32)
    ix = np.floor(x).astype(np.int32)
    d1 = np.full((size, size), 1e9, dtype=np.float32)
    d2 = np.full((size, size), 1e9, dtype=np.float32)
    cid = np.zeros((size, size), dtype=np.float32)
    for dy in (-1, 0, 1):
        for dx in (-1, 0, 1):
            ny = (iy + dy) % cells
            nx = (ix + dx) % cells
            py = iy + dy + pts_y[ny, nx]
            px = ix + dx + pts_x[ny, nx]
            dist = np.sqrt((x - px) ** 2 + (y - py) ** 2)
            mask1 = dist < d1
            d2 = np.where(mask1, d1, np.minimum(d2, dist))
            d1 = np.where(mask1, dist, d1)
            hval = np.mod(np.sin(ny * 127.1 + nx * 311.7 + seed * 19.19) * 43758.5453, 1.0)
            cid = np.where(mask1, hval, cid)
    return d1, d2 - d1, cid


def height_to_normal(h, strength=2.5):
    dx = (np.roll(h, -1, axis=1) - np.roll(h, 1, axis=1)) * 0.5
    dy = (np.roll(h, -1, axis=0) - np.roll(h, 1, axis=0)) * 0.5
    dx += (np.roll(np.roll(h, -1, axis=1), -1, axis=0) - np.roll(np.roll(h, 1, axis=1), -1, axis=0)) * 0.25
    dx += (np.roll(np.roll(h, -1, axis=1), 1, axis=0) - np.roll(np.roll(h, 1, axis=1), 1, axis=0)) * 0.25
    dy += (np.roll(np.roll(h, -1, axis=0), -1, axis=1) - np.roll(np.roll(h, 1, axis=0), -1, axis=1)) * 0.25
    dy += (np.roll(np.roll(h, -1, axis=0), 1, axis=1) - np.roll(np.roll(h, 1, axis=0), 1, axis=1)) * 0.25
    nx = -dx * strength
    ny = -dy * strength
    nz = np.ones_like(h)
    inv_len = 1.0 / np.sqrt(nx * nx + ny * ny + nz * nz + 1e-8)
    n = np.stack([nx * inv_len, ny * inv_len, nz * inv_len], axis=-1)
    return np.clip(n * 0.5 + 0.5, 0.0, 1.0)


def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0 + 1e-8), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def make_tile(idx):
    S = TILE
    u = np.linspace(0, 1, S, endpoint=False, dtype=np.float32)[None, :]
    v = np.linspace(0, 1, S, endpoint=False, dtype=np.float32)[:, None]

    if idx == 0:  # CONCRETE_SLAB
        f1 = tile_fbm(S, 4, 5, 101)
        f2 = tile_fbm(S, 16, 4, 102)
        pores = smoothstep(0.66, 0.84, tile_noise(S, 64, 103))
        su = np.minimum(np.abs(u - 0.5), np.minimum(u, 1.0 - u))
        sv = np.minimum(np.abs(v - 0.5), np.minimum(v, 1.0 - v))
        seam = 1.0 - smoothstep(0.004, 0.015, np.minimum(su, sv))
        slab_var = 0.93 + 0.14 * ((u > 0.5).astype(np.float32) * 0.6 + (v > 0.5).astype(np.float32) * 0.4)
        stain = smoothstep(0.58, 0.85, tile_fbm(S, 3, 4, 104))
        base = (0.76 + (f1 - 0.5) * 0.24 + (f2 - 0.5) * 0.14) * slab_var
        base = base * (1.0 - stain * 0.22) * (1.0 - seam * 0.48) - pores * 0.10
        alb = np.stack([base * 1.02, base * 1.00, base * 0.95], axis=-1)
        h = 0.65 + (f2 - 0.5) * 0.30 - pores * 0.22 - seam * 0.55
        rough = np.clip(0.82 + (f1 - 0.5) * 0.20 - stain * 0.20 + seam * 0.15, 0.45, 0.98)
        ao = np.clip(1.0 - seam * 0.55 - pores * 0.20 - stain * 0.10, 0.35, 1.0)
        return alb, h, rough, ao, np.zeros((S, S), dtype=np.float32), 4.0

    elif idx == 1:  # DIRT
        f1 = tile_fbm(S, 4, 5, 201)
        f2 = tile_fbm(S, 16, 4, 202)
        d1, edge, cid = tile_voronoi(S, 24, 203)
        peb = smoothstep(0.28, 0.06, d1)
        peb_mask = (cid > 0.62).astype(np.float32) * peb
        crack = 1.0 - smoothstep(0.02, 0.08, edge)
        crack *= smoothstep(0.45, 0.72, tile_fbm(S, 5, 3, 204))
        r = 0.78 + (f1 - 0.5) * 0.26 + (f2 - 0.5) * 0.18 + peb_mask * 0.16 - crack * 0.25
        g = 0.71 + (f1 - 0.5) * 0.22 + (f2 - 0.5) * 0.16 + peb_mask * 0.14 - crack * 0.24
        b = 0.60 + (f1 - 0.5) * 0.18 + (f2 - 0.5) * 0.14 + peb_mask * 0.12 - crack * 0.20
        alb = np.stack([r, g, b], axis=-1)
        h = 0.50 + (f1 - 0.5) * 0.28 + (f2 - 0.5) * 0.25 + peb_mask * 0.35 - crack * 0.35
        rough = np.clip(0.92 + (f2 - 0.5) * 0.14 - peb_mask * 0.12, 0.70, 0.99)
        ao = np.clip(0.96 - crack * 0.45 - (1.0 - f2) * 0.16, 0.40, 1.0)
        return alb, h, rough, ao, np.zeros((S, S), dtype=np.float32), 5.5

    elif idx == 2:  # CONCRETE_WALL
        f1 = tile_fbm(S, 4, 5, 301)
        f2 = tile_fbm(S, 16, 4, 302)
        streak = tile_noise(S, 32, 303)
        streak = np.mean(np.stack([np.roll(streak, k, axis=0) for k in range(0, 24, 3)], axis=0), axis=0)
        su = np.minimum(np.abs(u - 0.5), np.minimum(u, 1.0 - u))
        sv = np.minimum(np.abs(v - 0.5), np.minimum(v, 1.0 - v))
        seam = 1.0 - smoothstep(0.004, 0.014, np.minimum(su, sv))
        holes = np.zeros((S, S), dtype=np.float32)
        for hy in (0.15, 0.35, 0.65, 0.85):
            for hx in (0.12, 0.38, 0.62, 0.88):
                dist = np.sqrt((u - hx) ** 2 + (v - hy) ** 2)
                holes = np.maximum(holes, 1.0 - smoothstep(0.008, 0.016, dist))
        base = 0.78 + (f1 - 0.5) * 0.26 + (f2 - 0.5) * 0.14 - streak * 0.18 - seam * 0.36 - holes * 0.42
        alb = np.stack([base * 1.01, base * 1.00, base * 0.96], axis=-1)
        h = 0.65 + (f1 - 0.5) * 0.18 + (f2 - 0.5) * 0.24 - seam * 0.48 - holes * 0.55
        rough = np.clip(0.84 + (f2 - 0.5) * 0.18 + streak * 0.08, 0.55, 0.98)
        ao = np.clip(1.0 - seam * 0.50 - holes * 0.65 - streak * 0.12, 0.30, 1.0)
        return alb, h, rough, ao, np.zeros((S, S), dtype=np.float32), 4.5

    elif idx == 3:  # CONTAINER
        rib = 0.5 + 0.5 * np.sin(u * 2.0 * math.pi * 10.0)
        rib_sharp = smoothstep(0.18, 0.82, rib)
        f1 = tile_fbm(S, 5, 5, 401)
        f2 = tile_fbm(S, 16, 4, 402)
        rust = smoothstep(0.55, 0.76, f1 * 0.75 + f2 * 0.25)
        paint = (0.86 + (f2 - 0.5) * 0.16) * (0.88 + 0.22 * rib_sharp)
        rr, rg, rb = 0.42 + f2 * 0.18, 0.22 + f2 * 0.10, 0.12 + f2 * 0.06
        alb = np.stack([
            paint * (1.0 - rust) + rr * rust,
            paint * (1.0 - rust) + rg * rust,
            paint * (1.0 - rust) + rb * rust
        ], axis=-1)
        h = 0.25 + rib_sharp * 0.60 + (f2 - 0.5) * 0.14 - rust * 0.08
        rough = np.clip(0.46 + rust * 0.44 + (f2 - 0.5) * 0.14, 0.28, 0.96)
        ao = np.clip(0.76 + rib_sharp * 0.24 - rust * 0.10, 0.45, 1.0)
        metal = np.clip(0.42 * (1.0 - rust * 0.85), 0.0, 0.6)
        return alb, h, rough, ao, metal, 6.0

    elif idx == 4:  # WOOD
        planks = 8
        pv = v * planks
        pid = np.floor(pv)
        pf = pv - pid
        gap = 1.0 - smoothstep(0.02, 0.07, np.minimum(pf, 1.0 - pf))
        rng = np.random.default_rng(501)
        ptone = rng.uniform(0.78, 1.12, planks).astype(np.float32)[pid.astype(np.int32) % planks]
        grain_n = tile_fbm(S, 8, 4, 502)
        grain_h = tile_noise(S, 32, 503)
        grain_h = np.mean(np.stack([np.roll(grain_h, k, axis=1) for k in range(0, 16, 2)], axis=0), axis=0)
        rings = 0.5 + 0.5 * np.sin((v * 58.0 + grain_n * 7.5) * math.pi)
        base = ptone * (0.76 + rings * 0.18 + (grain_h - 0.5) * 0.20) * (1.0 - gap * 0.65)
        alb = np.stack([base * 1.06, base * 0.96, base * 0.84], axis=-1)
        h = 0.65 + rings * 0.12 + (grain_h - 0.5) * 0.14 - gap * 0.60
        rough = np.clip(0.76 + (1.0 - rings) * 0.14 + gap * 0.20, 0.50, 0.98)
        ao = np.clip(1.0 - gap * 0.65 - (1.0 - rings) * 0.10, 0.28, 1.0)
        return alb, h, rough, ao, np.zeros((S, S), dtype=np.float32), 4.5

    elif idx == 5:  # STONE
        rows, cols = 6, 3
        rv = v * rows
        rid = np.floor(rv).astype(np.int32)
        ru = (u * cols + (rid % 2) * 0.5) % cols
        cid = np.floor(ru).astype(np.int32)
        rf = rv - np.floor(rv)
        cf = ru - np.floor(ru)
        mu = np.minimum(cf, 1.0 - cf)
        mv = np.minimum(rf, 1.0 - rf)
        mortar = 1.0 - smoothstep(0.025, 0.075, np.minimum(mu * 1.4, mv))
        rng = np.random.default_rng(601)
        btone = rng.uniform(0.74, 1.14, (rows, cols)).astype(np.float32)[rid % rows, cid % cols]
        f1 = tile_fbm(S, 8, 5, 602)
        stone = btone * (0.80 + (f1 - 0.5) * 0.34)
        base = stone * (1.0 - mortar) + 0.54 * mortar
        alb = np.stack([base * 1.02, base * 1.00, base * 0.94], axis=-1)
        h = (0.72 + (f1 - 0.5) * 0.28) * (1.0 - mortar) + 0.20 * mortar
        rough = np.clip(0.84 + mortar * 0.14 + (f1 - 0.5) * 0.12, 0.60, 0.98)
        ao = np.clip(1.0 - mortar * 0.52, 0.35, 1.0)
        return alb, h, rough, ao, np.zeros((S, S), dtype=np.float32), 5.5

    elif idx == 6:  # STEEL_DECK
        f1 = tile_fbm(S, 6, 4, 701)
        f2 = tile_fbm(S, 24, 3, 702)
        gu = (u * 12.0) % 1.0 - 0.5
        gv = (v * 12.0) % 1.0 - 0.5
        stud = 1.0 - smoothstep(0.14, 0.26, np.abs(gu) + np.abs(gv))
        su = np.minimum(u, 1.0 - u)
        sv = np.minimum(v, 1.0 - v)
        seam = 1.0 - smoothstep(0.005, 0.015, np.minimum(su, sv))
        scuff = smoothstep(0.50, 0.80, f1)
        base = (0.72 + (f2 - 0.5) * 0.18 + scuff * 0.16 + stud * 0.14) * (1.0 - seam * 0.45)
        alb = np.stack([base * 0.98, base * 1.00, base * 1.03], axis=-1)
        h = 0.45 + stud * 0.40 + (f2 - 0.5) * 0.12 - seam * 0.35
        rough = np.clip(0.52 - scuff * 0.24 - stud * 0.10 + (f2 - 0.5) * 0.14, 0.20, 0.85)
        ao = np.clip(0.92 + stud * 0.08 - seam * 0.48, 0.40, 1.0)
        metal = np.clip(0.55 + scuff * 0.30, 0.25, 0.90)
        return alb, h, rough, ao, metal, 4.5

    elif idx == 7:  # SANDBAG
        f1 = tile_fbm(S, 5, 4, 801)
        weave_u = 0.5 + 0.5 * np.sin(u * 2.0 * math.pi * 42.0)
        weave_v = 0.5 + 0.5 * np.sin(v * 2.0 * math.pi * 42.0)
        weave = weave_u * 0.5 + weave_v * 0.5
        base = 0.78 + (f1 - 0.5) * 0.26 + (weave - 0.5) * 0.16
        alb = np.stack([base * 1.04, base * 0.99, base * 0.86], axis=-1)
        h = 0.50 + (f1 - 0.5) * 0.32 + (weave - 0.5) * 0.22
        rough = np.clip(0.92 + (f1 - 0.5) * 0.10, 0.78, 0.99)
        ao = np.clip(0.86 + weave * 0.14 - (1.0 - f1) * 0.16, 0.50, 1.0)
        return alb, h, rough, ao, np.zeros((S, S), dtype=np.float32), 4.0

    elif idx == 8:  # GRASS
        f1 = tile_fbm(S, 4, 5, 901)
        f2 = tile_fbm(S, 16, 4, 902)
        blades = tile_noise(S, 96, 903) * 0.55 + tile_noise(S, 48, 904) * 0.45
        straw = smoothstep(0.45, 0.76, f1)
        soil = smoothstep(0.68, 0.85, tile_fbm(S, 6, 4, 905))
        r = (0.72 + straw * 0.30 + (blades - 0.5) * 0.24) * (1.0 - soil * 0.30) + soil * 0.32
        g = (0.80 + straw * 0.18 + (blades - 0.5) * 0.24) * (1.0 - soil * 0.35) + soil * 0.26
        b = (0.62 + straw * 0.10 + (blades - 0.5) * 0.18) * (1.0 - soil * 0.28) + soil * 0.20
        alb = np.stack([r, g, b], axis=-1)
        h = 0.45 + blades * 0.42 + (f2 - 0.5) * 0.18 - soil * 0.28
        rough = np.clip(0.91 + (1.0 - blades) * 0.08, 0.78, 0.99)
        ao = np.clip(0.75 + blades * 0.25 - soil * 0.10, 0.45, 1.0)
        return alb, h, rough, ao, np.zeros((S, S), dtype=np.float32), 5.0

    elif idx == 9:  # ASPHALT
        f1 = tile_fbm(S, 4, 5, 1001)
        agg = tile_noise(S, 96, 1002) * 0.55 + tile_noise(S, 48, 1003) * 0.45
        _, edge, _ = tile_voronoi(S, 7, 1004)
        crack = (1.0 - smoothstep(0.008, 0.028, edge)) * smoothstep(0.40, 0.68, f1)
        speck = smoothstep(0.74, 0.92, tile_noise(S, 128, 1005))
        base = (0.72 + (f1 - 0.5) * 0.22 + (agg - 0.5) * 0.24 + speck * 0.16) * (1.0 - crack * 0.55)
        alb = np.stack([base * 1.00, base * 1.00, base * 1.02], axis=-1)
        h = 0.55 + (agg - 0.5) * 0.38 + speck * 0.18 - crack * 0.45
        rough = np.clip(0.86 + (1.0 - agg) * 0.12 - speck * 0.15 - crack * 0.20, 0.52, 0.98)
        ao = np.clip(0.92 + (agg - 0.5) * 0.12 - crack * 0.55, 0.32, 1.0)
        return alb, h, rough, ao, np.zeros((S, S), dtype=np.float32), 5.5

    elif idx == 10:  # SIDING
        boards = 10
        bv = v * boards
        bid = np.floor(bv).astype(np.int32)
        bf = bv - np.floor(bv)
        lap_ao = smoothstep(0.0, 0.18, bf)
        bevel = 0.86 + 0.18 * bf
        rng = np.random.default_rng(1101)
        btone = rng.uniform(0.93, 1.06, boards).astype(np.float32)[bid % boards]
        f1 = tile_fbm(S, 6, 4, 1102)
        grain = tile_noise(S, 48, 1103)
        grain = np.mean(np.stack([np.roll(grain, k, axis=1) for k in range(0, 12, 2)], axis=0), axis=0)
        peel = smoothstep(0.72, 0.86, tile_fbm(S, 10, 4, 1104))
        base = btone * bevel * (0.80 + 0.20 * lap_ao) * (0.92 + (f1 - 0.5) * 0.16 + (grain - 0.5) * 0.10)
        base = base * (1.0 - peel * 0.22)
        alb = np.stack([base, base * 0.99, base * 0.96], axis=-1)
        h = 0.25 + bf * 0.65 + (grain - 0.5) * 0.08 - peel * 0.16
        rough = np.clip(0.62 + (f1 - 0.5) * 0.20 + peel * 0.28, 0.38, 0.95)
        ao = np.clip(0.62 + 0.38 * lap_ao - peel * 0.12, 0.42, 1.0)
        return alb, h, rough, ao, np.zeros((S, S), dtype=np.float32), 5.0

    elif idx == 11:  # BRICK
        rows, cols = 12, 5
        rv = v * rows
        rid = np.floor(rv).astype(np.int32)
        ru = (u * cols + (rid % 2) * 0.5) % cols
        cid = np.floor(ru).astype(np.int32)
        rf = rv - np.floor(rv)
        cf = ru - np.floor(ru)
        mu = np.minimum(cf, 1.0 - cf)
        mv = np.minimum(rf, 1.0 - rf)
        mortar = 1.0 - smoothstep(0.03, 0.09, np.minimum(mu * 2.1, mv))
        rng = np.random.default_rng(1201)
        btone = rng.uniform(0.72, 1.18, (rows, cols)).astype(np.float32)[rid % rows, cid % cols]
        f1 = tile_fbm(S, 8, 5, 1202)
        f2 = tile_fbm(S, 24, 3, 1203)
        brick = btone * (0.84 + (f1 - 0.5) * 0.26 + (f2 - 0.5) * 0.16)
        alb = np.stack([
            brick * (1.0 - mortar) + (0.76 + (f2 - 0.5) * 0.10) * mortar,
            brick * (1.0 - mortar) + (0.78 + (f2 - 0.5) * 0.10) * mortar,
            brick * (1.0 - mortar) + (0.78 + (f2 - 0.5) * 0.10) * mortar,
        ], axis=-1)
        alb = np.clip(alb, 0.0, 1.0)
        h = (0.76 + (f2 - 0.5) * 0.22) * (1.0 - mortar) + 0.18 * mortar
        rough = np.clip(0.82 + mortar * 0.16 + (f2 - 0.5) * 0.14, 0.60, 0.99)
        ao = np.clip(1.0 - mortar * 0.55 - (1.0 - f1) * 0.10, 0.32, 1.0)
        return alb, h, rough, ao, np.zeros((S, S), dtype=np.float32), 6.0

    elif idx == 12:  # ROOF_SHINGLE
        rows, cols = 10, 5
        rv = v * rows
        rid = np.floor(rv).astype(np.int32)
        ru = (u * cols + (rid % 2) * 0.5) % cols
        cid = np.floor(ru).astype(np.int32)
        rf = rv - np.floor(rv)
        cf = ru - np.floor(ru)
        tab_gap = 1.0 - smoothstep(0.015, 0.045, np.minimum(cf, 1.0 - cf))
        row_lip = smoothstep(0.0, 0.16, rf)
        rng = np.random.default_rng(1301)
        stone = rng.uniform(0.80, 1.15, (rows, cols)).astype(np.float32)[rid % rows, cid % cols]
        gran = tile_noise(S, 96, 1302) * 0.6 + tile_noise(S, 32, 1303) * 0.4
        base = stone * (0.78 + 0.22 * row_lip) * (0.86 + (gran - 0.5) * 0.26) * (1.0 - tab_gap * 0.45)
        alb = np.stack([base, base, base * 1.01], axis=-1)
        h = 0.28 + rf * 0.52 + (gran - 0.5) * 0.20 - tab_gap * 0.35
        rough = np.clip(0.88 + (1.0 - gran) * 0.10, 0.72, 0.99)
        ao = np.clip(0.68 + 0.32 * row_lip - tab_gap * 0.40, 0.35, 1.0)
        return alb, h, rough, ao, np.zeros((S, S), dtype=np.float32), 5.0

    elif idx == 13:  # VEHICLE_PAINT
        f1 = tile_fbm(S, 4, 4, 1401)
        flake = tile_noise(S, 96, 1402)
        dust = smoothstep(0.60, 0.85, tile_fbm(S, 6, 4, 1403))
        base = 0.92 + (f1 - 0.5) * 0.10 + (flake - 0.5) * 0.05 - dust * 0.14
        alb = np.stack([base, base, base * 0.98], axis=-1)
        h = 0.50 + (f1 - 0.5) * 0.08 + (flake - 0.5) * 0.06
        rough = np.clip(0.26 + dust * 0.38 + (f1 - 0.5) * 0.10, 0.16, 0.78)
        ao = np.clip(0.95 - dust * 0.10, 0.75, 1.0)
        metal = np.clip(0.45 * (1.0 - dust * 0.7), 0.10, 0.55)
        return alb, h, rough, ao, metal, 1.5

    elif idx == 14:  # GLASS
        f1 = tile_fbm(S, 4, 4, 1501)
        streak = tile_noise(S, 24, 1502)
        streak = np.mean(np.stack([np.roll(streak, k, axis=0) for k in range(0, 14, 2)], axis=0), axis=0)
        base = 0.86 + (f1 - 0.5) * 0.14 + (streak - 0.5) * 0.10
        alb = np.stack([base * 0.95, base * 1.00, base * 1.04], axis=-1)
        h = 0.50 + (f1 - 0.5) * 0.06
        rough = np.clip(0.10 + f1 * 0.18 + streak * 0.10, 0.06, 0.42)
        ao = np.full((S, S), 0.95, dtype=np.float32)
        metal = np.full((S, S), 0.20, dtype=np.float32)
        return alb, h, rough, ao, metal, 1.0

    else:  # 15: FOLIAGE
        f1 = tile_fbm(S, 6, 5, 1603)
        f2 = tile_fbm(S, 18, 4, 1604)
        twig = tile_noise(S, 64, 1605)
        clump = smoothstep(0.32, 0.72, f1 * 0.55 + f2 * 0.45)
        shade = 0.34 + clump * 0.52 + (twig - 0.5) * 0.24
        alb = np.stack([shade * 0.94, shade * 1.04, shade * 0.82], axis=-1)
        h = 0.20 + clump * 0.55 + twig * 0.25
        rough = np.clip(0.80 + (1.0 - clump) * 0.16, 0.62, 0.98)
        ao = np.clip(0.36 + clump * 0.54 + twig * 0.10, 0.28, 1.0)
        return alb, h, rough, ao, np.zeros((S, S), dtype=np.float32), 5.5


def bake_pbr(out_tex_dir):
    os.makedirs(out_tex_dir, exist_ok=True)
    alb_atlas = np.zeros((ATLAS, ATLAS, 3), dtype=np.uint8)
    nrm_atlas = np.zeros((ATLAS, ATLAS, 3), dtype=np.uint8)
    rma_atlas = np.zeros((ATLAS, ATLAS, 3), dtype=np.uint8)

    for i in range(16):
        r_idx = i // GRID
        c_idx = i % GRID
        y0, y1 = r_idx * TILE, (r_idx + 1) * TILE
        x0, x1 = c_idx * TILE, (c_idx + 1) * TILE
        alb, h, rough, ao, metal, nstr = make_tile(i)
        nrm = height_to_normal(h, strength=nstr)
        rma = np.stack([rough, ao, metal], axis=-1)
        alb_atlas[y0:y1, x0:x1] = np.clip(alb * 255.0, 0, 255).astype(np.uint8)
        nrm_atlas[y0:y1, x0:x1] = np.clip(nrm * 255.0, 0, 255).astype(np.uint8)
        rma_atlas[y0:y1, x0:x1] = np.clip(rma * 255.0, 0, 255).astype(np.uint8)

    Image.fromarray(alb_atlas, "RGB").save(os.path.join(out_tex_dir, "pbr_albedo.webp"), "WEBP", quality=82, method=6)
    Image.fromarray(nrm_atlas, "RGB").save(os.path.join(out_tex_dir, "pbr_normal.webp"), "WEBP", quality=84, method=6)
    Image.fromarray(rma_atlas, "RGB").save(os.path.join(out_tex_dir, "pbr_rma.webp"), "WEBP", quality=78, method=6)
    for fn in ("pbr_albedo.webp", "pbr_normal.webp", "pbr_rma.webp"):
        sz = os.path.getsize(os.path.join(out_tex_dir, fn))
        print(f"Baked {fn}: {sz / 1024:.1f} KB")


def bake_squircle_icons(res_dir):
    src_path = os.path.join(res_dir, "mipmap-xhdpi", "ic_launcher.png")
    if not os.path.exists(src_path):
        print(f"Warning: {src_path} not found, skipping icon bake")
        return
    src_icon = Image.open(src_path).convert("RGBA")
    S = 512
    up = src_icon.resize((S, S), Image.Resampling.LANCZOS)
    up = up.filter(ImageFilter.UnsharpMask(radius=1.4, percent=135, threshold=3))

    yy, xx = np.mgrid[0:S, 0:S].astype(np.float32)
    cx = (S - 1) * 0.5
    cy = (S - 1) * 0.5
    rad = S * 0.455
    nx = np.abs((xx - cx) / rad)
    ny = np.abs((yy - cy) / rad)
    p = 4.4
    dist = (nx ** p + ny ** p) ** (1.0 / p)

    px_aa = 1.6 / rad
    alpha = np.clip((1.0 - dist) / px_aa + 0.5, 0.0, 1.0)
    rim_outer = smoothstep(1.0 - 0.036, 1.0 - 0.012, dist) * (1.0 - smoothstep(1.0 - 0.004, 1.004, dist))
    top_glow = np.clip(1.0 - (yy / (S * 0.55)), 0.0, 1.0) * 0.55 + 0.25

    arr = np.array(up, dtype=np.float32)
    rim_col = np.array([155.0, 168.0, 178.0], dtype=np.float32)
    for c in range(3):
        arr[:, :, c] = arr[:, :, c] * (1.0 - rim_outer * 0.35) + rim_col[c] * rim_outer * top_glow * 0.55
    arr[:, :, 3] = alpha * 255.0
    master = Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), "RGBA")

    densities = {
        "mipmap-mdpi": 48,
        "mipmap-hdpi": 72,
        "mipmap-xhdpi": 96,
        "mipmap-xxhdpi": 144,
        "mipmap-xxxhdpi": 192,
    }
    total = 0
    for folder, px in densities.items():
        dpath = os.path.join(res_dir, folder)
        os.makedirs(dpath, exist_ok=True)
        im = master.resize((px, px), Image.Resampling.LANCZOS)
        for name in ("ic_launcher.png", "ic_launcher_round.png"):
            outp = os.path.join(dpath, name)
            im.save(outp, "PNG", optimize=True)
            total += os.path.getsize(outp)
    print(f"Baked 10 squircle icons: {total / 1024:.1f} KB")


if __name__ == "__main__":
    tex_dir = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/textures"
    res_dir = sys.argv[2] if len(sys.argv) > 2 else "app/src/main/res"
    bake_pbr(tex_dir)
    bake_squircle_icons(res_dir)
