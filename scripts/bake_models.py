import os
import struct
import sys
import urllib.request
import numpy as np
import trimesh
from PIL import Image

UA = "Mozilla/5.0 (compatible; Google-Agent; +https://developers.google.com/crawling/docs/crawlers-fetchers/google-agent)"

REMOTE_MODELS = [
    ("https://cdn.3dassets.dev/assets/19437/v1/model.glb", "rifle.dfm", "weapon", 1.24, (0.42, 0.45, 0.49)),
    ("https://cdn.3dassets.dev/assets/19438/v1/model.glb", "sniper.dfm", "weapon", 1.48, (0.38, 0.42, 0.40)),
    ("https://cdn.3dassets.dev/assets/27547/v1/model.glb", "shotgun.dfm", "weapon", 1.16, (0.46, 0.40, 0.36)),
    ("https://polyfork.dev/cdn/pistol-42de05.glb", "pistol.dfm", "weapon", 0.46, (0.44, 0.47, 0.52)),
    ("https://cdn.3dassets.dev/assets/28239/v1/model.glb", "grenade.dfm", "center", 0.16, (0.34, 0.40, 0.30)),
]

REMOTE_SFX = [
    ("https://raw.githubusercontent.com/assaultcube/AC/master/packages/audio/weapon/auto.ogg", "sfx_rifle.ogg"),
    ("https://raw.githubusercontent.com/assaultcube/AC/master/packages/audio/weapon/shotgun.ogg", "sfx_shotgun.ogg"),
    ("https://raw.githubusercontent.com/assaultcube/AC/master/packages/audio/weapon/sniper.ogg", "sfx_sniper.ogg"),
    ("https://raw.githubusercontent.com/assaultcube/AC/master/packages/audio/weapon/usp.ogg", "sfx_pistol.ogg"),
    ("https://raw.githubusercontent.com/assaultcube/AC/master/packages/audio/weapon/grenade_exp.ogg", "sfx_explosion.ogg"),
    ("https://raw.githubusercontent.com/assaultcube/AC/master/packages/audio/weapon/knife.ogg", "sfx_knife.ogg"),
    ("https://raw.githubusercontent.com/assaultcube/AC/master/packages/audio/weapon/auto_reload.ogg", "sfx_reload_rifle.ogg"),
    ("https://raw.githubusercontent.com/assaultcube/AC/master/packages/audio/weapon/shotgun_reload.ogg", "sfx_reload_shotgun.ogg"),
    ("https://raw.githubusercontent.com/assaultcube/AC/master/packages/audio/weapon/sniper_reload.ogg", "sfx_reload_sniper.ogg"),
    ("https://raw.githubusercontent.com/assaultcube/AC/master/packages/audio/weapon/pistol_reload.ogg", "sfx_reload_pistol.ogg"),
    ("https://raw.githubusercontent.com/assaultcube/AC/master/packages/audio/misc/change_gun.ogg", "sfx_swap.ogg"),
    ("https://raw.githubusercontent.com/assaultcube/AC/master/packages/audio/misc/impact_h.ogg", "sfx_hit.ogg"),
    ("https://raw.githubusercontent.com/assaultcube/AC/master/packages/audio/misc/pickup_ammo_clip.ogg", "sfx_pickup.ogg"),
]

def download(url, dest):
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    with urllib.request.urlopen(req, timeout=30) as resp, open(dest, "wb") as f:
        f.write(resp.read())

def download_real_sfx():
    raw_dir = "app/src/main/res/raw"
    os.makedirs(raw_dir, exist_ok=True)
    for url, fname in REMOTE_SFX:
        dst = os.path.join(raw_dir, fname)
        if not os.path.exists(dst) or os.path.getsize(dst) < 512:
            download(url, dst)
            print(f"FETCHED SFX {fname}: {os.path.getsize(dst)/1024:.1f}KB")

def extract_mesh_with_colors(glb_path, default_rgb, is_weapon=False):
    scene = trimesh.load(glb_path, force="scene")
    all_verts, all_norms, all_cols, all_idx = [], [], [], []
    v_offset = 0
    part_idx = 0
    for node_name in scene.graph.nodes_geometry:
        transform, geom_name = scene.graph[node_name]
        geom = scene.geometry[geom_name]
        if not isinstance(geom, trimesh.Trimesh) or len(geom.faces) == 0:
            continue
        m = geom.copy()
        m.apply_transform(transform)
        verts = np.asarray(m.vertices, dtype=np.float32)
        faces = np.asarray(m.faces, dtype=np.int32)
        norms = np.asarray(m.vertex_normals, dtype=np.float32)
        if norms.shape != verts.shape or not np.all(np.isfinite(norms)):
            norms = np.zeros_like(verts)
            norms[:, 1] = 1.0
        cols = None
        try:
            vc = m.visual.to_color().vertex_colors
            if vc is not None and len(vc) == len(verts):
                cols = np.asarray(vc[:, :3], dtype=np.float32) / 255.0
        except Exception:
            cols = None
        if cols is None:
            rgb = list(default_rgb)
            try:
                mat = getattr(m.visual, "material", None)
                if mat is not None:
                    bcf = getattr(mat, "baseColorFactor", None)
                    if bcf is not None and len(bcf) >= 3:
                        c = np.asarray(bcf[:3], dtype=np.float32)
                        if c.max() > 1.0:
                            c = c / 255.0
                        rgb = c.tolist()
            except Exception:
                pass
            cols = np.tile(np.asarray(rgb, dtype=np.float32), (len(verts), 1))

        if is_weapon:
            mean_lum = float(cols.mean())
            if mean_lum < 0.22:
                shade = 0.28 + (part_idx % 3) * 0.08
                cols = np.clip(cols * 1.4 + np.array([shade, shade + 0.02, shade + 0.05], dtype=np.float32), 0.0, 0.92)
            else:
                cols = np.clip(cols * 1.18 + 0.06, 0.0, 0.95)
        elif cols.mean() < 0.04:
            cols = np.clip(cols + np.asarray(default_rgb, dtype=np.float32) * 0.45, 0.0, 1.0)

        all_verts.append(verts)
        all_norms.append(norms)
        all_cols.append(cols)
        all_idx.append(faces.reshape(-1) + v_offset)
        v_offset += len(verts)
        part_idx += 1
    return np.vstack(all_verts), np.vstack(all_norms), np.vstack(all_cols), np.concatenate(all_idx)

def normalize_mesh(V, N, mode, target_size):
    bmin, bmax = V.min(axis=0), V.max(axis=0)
    ext = bmax - bmin
    center = (bmin + bmax) * 0.5
    if mode == "ground_y":
        V = V - np.array([center[0], bmin[1], center[2]], dtype=np.float32)
        V *= target_size / max(ext[1], 1e-5)
    elif mode == "ground_max_xz":
        V = V - np.array([center[0], bmin[1], center[2]], dtype=np.float32)
        V *= target_size / max(ext[0], ext[2], 1e-5)
    elif mode == "weapon":
        V = V - center
        if ext[0] > ext[2]:
            V = np.stack([-V[:, 2], V[:, 1], V[:, 0]], axis=1)
            N = np.stack([-N[:, 2], N[:, 1], N[:, 0]], axis=1)
            ext = V.max(axis=0) - V.min(axis=0)
        zmin, zmax = V[:, 2].min(), V[:, 2].max()
        zspan = max(zmax - zmin, 1e-5)
        neg_end = V[V[:, 2] < zmin + 0.22 * zspan]
        pos_end = V[V[:, 2] > zmax - 0.22 * zspan]
        neg_y = (neg_end[:, 1].max() - neg_end[:, 1].min()) if len(neg_end) else 0.0
        pos_y = (pos_end[:, 1].max() - pos_end[:, 1].min()) if len(pos_end) else 0.0
        if pos_y < neg_y:
            V = np.stack([-V[:, 0], V[:, 1], -V[:, 2]], axis=1)
            N = np.stack([-N[:, 0], N[:, 1], -N[:, 2]], axis=1)
        scale = target_size / max(ext.max(), 1e-5)
        V *= scale
        V[:, 0] *= 1.38
        V[:, 1] *= 1.18
    else:
        V = V - center
        V *= target_size / max(ext.max(), 1e-5)
    nlen = np.linalg.norm(N, axis=1, keepdims=True)
    N = N / np.where(nlen < 1e-6, 1.0, nlen)
    return V.astype(np.float32), N.astype(np.float32)

def save_dfm(out_path, V, N, C, I):
    vcount, icount = len(V), len(I)
    use_u32 = 1 if vcount > 65535 else 0
    interleaved = np.hstack([V, N, C]).astype("<f4")
    with open(out_path, "wb") as f:
        f.write(struct.pack("<4sIII", b"DFM1", vcount, icount, use_u32))
        f.write(interleaved.tobytes())
        f.write(I.astype("<u4" if use_u32 else "<u2").tobytes())

def repair_hdpi_round_icon():
    src = "app/src/main/res/mipmap-xhdpi/ic_launcher_round.png"
    dst = "app/src/main/res/mipmap-hdpi/ic_launcher_round.png"
    if os.path.exists(src):
        im = Image.open(src).convert("RGBA").resize((72, 72), Image.Resampling.LANCZOS)
        im.save(dst, optimize=True)
        print("Repaired mipmap-hdpi/ic_launcher_round.png (72x72)")


# Material ids understood by the lit shader; packed into the red channel as r + 2 * material.
MAT_PLAIN, MAT_WOOD, MAT_CAMO = 0, 5, 8


def mat(rgb, m=MAT_PLAIN):
    return (rgb[0] + 2.0 * m, rgb[1], rgb[2])


class PartBuilder:
    """Builds smooth-shaded low-poly parts. Group "a" is tinted per soldier, group "d" keeps its own colour."""

    def __init__(self):
        self.groups = {"a": [], "d": []}

    def _grid(self, group, P, color):
        """P is a (rows, cols, 3) surface whose columns wrap around; normals are averaged per vertex."""
        rows, cols = P.shape[:2]
        centre = P.reshape(-1, 3).mean(axis=0)
        N = np.zeros_like(P)
        quads = []
        for i in range(rows - 1):
            for j in range(cols):
                k = (j + 1) % cols
                idx = [(i, j), (i, k), (i + 1, k), (i + 1, j)]
                for tri in ((idx[0], idx[1], idx[2]), (idx[0], idx[2], idx[3])):
                    v = np.array([P[t] for t in tri])
                    n = np.cross(v[1] - v[0], v[2] - v[0])
                    if np.linalg.norm(n) < 1e-12:
                        continue
                    if np.dot(n, v.mean(axis=0) - centre) < 0:
                        tri = (tri[0], tri[2], tri[1])
                        n = -n
                    for t in tri:
                        N[t] += n
                    quads.append(tri)
        N /= np.maximum(np.linalg.norm(N, axis=2, keepdims=True), 1e-12)
        for tri in quads:
            self.groups[group].append((np.array([P[t] for t in tri]), np.array([N[t] for t in tri]), color))

    def tube(self, group, rings, color, segs=12, z_off=0.0):
        """Limb or trunk: rings of (y, radius_x, radius_z[, centre_z]) from bottom to top, capped."""
        rows = []
        first, last = rings[0], rings[-1]
        full = [(first[0], 0.0, 0.0) + tuple(first[3:])] + list(rings) + [(last[0], 0.0, 0.0) + tuple(last[3:])]
        for ring in full:
            y, rx, rz = ring[:3]
            cz = (ring[3] if len(ring) > 3 else 0.0) + z_off
            ang = np.linspace(0, 2 * np.pi, segs, endpoint=False)
            rows.append(np.stack([rx * np.cos(ang), np.full(segs, y), cz + rz * np.sin(ang)], axis=1))
        self._grid(group, np.array(rows), color)

    def soft(self, group, c, size, color, power=0.45, segs=14, rings=8):
        """Superellipsoid: power 1 is an ellipsoid, power near 0 a box with rounded edges."""
        def sp(v, e):
            return np.sign(v) * np.abs(v) ** e
        lat = np.linspace(-np.pi / 2, np.pi / 2, rings)
        lon = np.linspace(-np.pi, np.pi, segs, endpoint=False) + np.pi / segs
        h = np.asarray(size, dtype=np.float64) / 2
        P = np.array([[(c[0] + h[0] * sp(np.cos(a), power) * sp(np.cos(o), power),
                        c[1] + h[1] * sp(np.sin(a), power),
                        c[2] + h[2] * sp(np.cos(a), power) * sp(np.sin(o), power)) for o in lon] for a in lat])
        self._grid(group, P, color)

    def box(self, group, c, size, color, rot_z=0.0):
        h = np.asarray(size, dtype=np.float64) / 2
        ca, sa = np.cos(np.radians(rot_z)), np.sin(np.radians(rot_z))
        R = np.array([[ca, -sa, 0], [sa, ca, 0], [0, 0, 1]])
        for axis in range(3):
            for sign in (-1, 1):
                u, v = [i for i in range(3) if i != axis]
                corners = []
                for du, dv in ((-1, -1), (1, -1), (1, 1), (-1, 1)):
                    q = np.zeros(3)
                    q[axis], q[u], q[v] = sign * h[axis], du * h[u], dv * h[v]
                    corners.append(R @ q + np.asarray(c))
                n = np.zeros(3)
                n[axis] = sign
                n = R @ n
                for tri in ((0, 1, 2), (0, 2, 3)):
                    p = np.array([corners[i] for i in tri])
                    if np.dot(np.cross(p[1] - p[0], p[2] - p[0]), n) < 0:
                        p = p[[0, 2, 1]]
                    self.groups[group].append((p, np.tile(n, (3, 1)), color))

    def arrays(self, group):
        faces = self.groups[group]
        V = np.vstack([f[0] for f in faces]).astype(np.float32)
        N = np.vstack([f[1] for f in faces]).astype(np.float32)
        C = np.vstack([np.tile(np.asarray(f[2], dtype=np.float32), (3, 1)) for f in faces]).astype(np.float32)
        return V, N, C, np.arange(len(V), dtype=np.int32)

    def save(self, out_dir, name, group, file_name):
        V, N, C, I = self.arrays(group)
        path = os.path.join(out_dir, file_name)
        save_dfm(path, V, N, C, I)
        print(f"BAKED {file_name}: tris={len(I)//3} size={os.path.getsize(path)/1024:.1f}KB")


SKIN = (0.74, 0.54, 0.40)
BALACLAVA = (0.13, 0.13, 0.12)
LENS = (0.16, 0.20, 0.22)
FRAME = (0.07, 0.07, 0.07)
BOOT = (0.17, 0.13, 0.09)
SOLE = (0.06, 0.05, 0.04)
GLOVE = (0.11, 0.11, 0.10)
WEBBING = (0.20, 0.20, 0.15)
VEST = (0.27, 0.27, 0.20)
POUCH = (0.23, 0.23, 0.17)
PACK = (0.24, 0.25, 0.18)
HELMET = (0.25, 0.27, 0.19)
METAL = (0.30, 0.31, 0.32)


def build_soldier(out_dir):
    """Realistically proportioned operator. Front is +Z. Limbs hang along -Y from their joint (see SoldierRig.kt)."""
    cloth = mat((0.92, 0.92, 0.92), MAT_CAMO)
    trouser = mat((0.76, 0.76, 0.76), MAT_CAMO)

    # Torso: origin at the hips, 0.54 up to the neck.
    t = PartBuilder()
    t.tube("a", [(-0.08, 0.135, 0.100), (0.02, 0.160, 0.115), (0.14, 0.135, 0.100), (0.30, 0.175, 0.118),
                 (0.42, 0.205, 0.115), (0.49, 0.175, 0.095), (0.535, 0.070, 0.065)], cloth, segs=14)
    t.soft("d", (0, 0.02, 0), (0.345, 0.075, 0.255), WEBBING, power=0.35)           # belt
    t.box("d", (0, 0.02, 0.130), (0.062, 0.048, 0.012), METAL)                       # buckle
    t.soft("d", (0, 0.31, 0.080), (0.300, 0.300, 0.105), VEST, power=0.28)           # front plate
    t.soft("d", (0, 0.32, -0.080), (0.300, 0.320, 0.095), VEST, power=0.28)          # back plate
    for x in (-0.095, 0.0, 0.095):                                                    # magazine pouches
        t.soft("d", (x, 0.215, 0.145), (0.082, 0.130, 0.058), POUCH, power=0.25)
        t.box("d", (x, 0.262, 0.176), (0.070, 0.014, 0.008), WEBBING)
    t.soft("d", (0.075, 0.385, 0.134), (0.095, 0.062, 0.034), POUCH, power=0.3)      # admin pouch
    for x in (-0.115, 0.115):                                                         # shoulder straps
        t.soft("d", (x, 0.460, 0.0), (0.062, 0.050, 0.235), WEBBING, power=0.3)
    for x in (-0.168, 0.168):                                                         # hip pouches
        t.soft("d", (x, -0.015, 0.02), (0.060, 0.115, 0.105), POUCH, power=0.3)
    t.soft("d", (0, 0.29, -0.175), (0.245, 0.300, 0.120), PACK, power=0.38)          # assault pack
    t.soft("d", (0, 0.215, -0.235), (0.170, 0.115, 0.050), POUCH, power=0.3)
    t.box("d", (0.085, 0.50, -0.165), (0.012, 0.190, 0.012), FRAME)                  # radio antenna
    t.save(out_dir, "soldier", "a", "soldier_torso_a.dfm")
    t.save(out_dir, "soldier", "d", "soldier_torso_d.dfm")

    # Head: origin at the neck, head centre 0.12 above it.
    h = PartBuilder()
    h.tube("d", [(-0.02, 0.058, 0.058), (0.06, 0.056, 0.056)], BALACLAVA, segs=10)
    h.soft("d", (0, 0.118, 0.004), (0.176, 0.222, 0.196), BALACLAVA, power=0.92, segs=16, rings=10)
    h.soft("d", (0, 0.140, 0.082), (0.130, 0.056, 0.040), SKIN, power=0.6)           # eye opening
    h.soft("d", (0, 0.143, 0.101), (0.166, 0.054, 0.032), FRAME, power=0.35)         # goggles
    for x in (-0.039, 0.039):
        h.soft("d", (x, 0.143, 0.117), (0.064, 0.038, 0.010), LENS, power=0.4)
    h.soft("d", (0, 0.062, 0.092), (0.082, 0.066, 0.036), POUCH, power=0.6)          # face guard
    h.tube("d", [(0.160, 0.122, 0.132), (0.200, 0.119, 0.129), (0.238, 0.100, 0.110),
                 (0.268, 0.066, 0.074), (0.282, 0.022, 0.026)], mat(HELMET, MAT_CAMO), segs=16)
    h.soft("d", (0, 0.166, 0), (0.256, 0.030, 0.278), HELMET, power=0.8, segs=16)    # helmet rim
    h.box("d", (0, 0.214, 0.126), (0.040, 0.042, 0.018), FRAME)                      # night-vision mount
    for x in (-0.119, 0.119):
        h.soft("d", (x, 0.118, 0), (0.044, 0.096, 0.082), FRAME, power=0.55)         # comms headset
        h.box("d", (x * 0.82, 0.058, 0.040), (0.010, 0.120, 0.012), WEBBING)         # chin strap
    h.save(out_dir, "soldier", "d", "soldier_head.dfm")

    # Upper arm: 0.31 long.
    u = PartBuilder()
    u.tube("a", [(-0.315, 0.053, 0.055), (-0.20, 0.066, 0.068), (-0.07, 0.078, 0.078),
                 (0.0, 0.080, 0.078), (0.045, 0.052, 0.052)], cloth)
    u.soft("d", (0, -0.075, 0), (0.158, 0.095, 0.150), VEST, power=0.7)              # shoulder guard
    u.save(out_dir, "soldier", "a", "soldier_uparm_a.dfm")
    u.save(out_dir, "soldier", "d", "soldier_uparm_d.dfm")

    # Forearm with gloved hand: wrist at 0.30.
    f = PartBuilder()
    f.tube("a", [(-0.215, 0.042, 0.042), (-0.09, 0.060, 0.060), (0.015, 0.056, 0.058)], cloth)
    f.soft("d", (0, -0.012, -0.012), (0.108, 0.100, 0.112), VEST, power=0.6)         # elbow pad
    f.tube("d", [(-0.255, 0.034, 0.032), (-0.205, 0.043, 0.042)], WEBBING, segs=10)  # cuff
    f.soft("d", (0, -0.300, 0.004), (0.074, 0.104, 0.086), GLOVE, power=0.55)        # hand
    f.soft("d", (0, -0.345, 0.030), (0.064, 0.038, 0.060), GLOVE, power=0.5)         # curled fingers
    f.soft("d", (0.032, -0.285, 0.036), (0.030, 0.056, 0.032), GLOVE, power=0.6)     # thumb
    f.save(out_dir, "soldier", "a", "soldier_forearm_a.dfm")
    f.save(out_dir, "soldier", "d", "soldier_forearm_d.dfm")

    # Thigh: 0.45 long.
    th = PartBuilder()
    th.tube("a", [(-0.465, 0.074, 0.078), (-0.30, 0.094, 0.099), (-0.10, 0.108, 0.112), (0.03, 0.096, 0.100)], trouser)
    th.soft("d", (0, -0.235, 0.050), (0.110, 0.130, 0.090), POUCH, power=0.3)        # cargo pocket
    th.soft("d", (0, -0.110, 0), (0.200, 0.030, 0.210), WEBBING, power=0.6)          # leg strap
    th.save(out_dir, "soldier", "a", "soldier_thigh_a.dfm")
    th.save(out_dir, "soldier", "d", "soldier_thigh_d.dfm")

    # Shin with boot: ankle at 0.45, sole 0.08 below it.
    sh = PartBuilder()
    sh.tube("a", [(-0.340, 0.074, 0.078), (-0.20, 0.076, 0.087, -0.008), (-0.05, 0.080, 0.086), (0.02, 0.072, 0.076)], trouser)
    sh.soft("d", (0, -0.020, 0.052), (0.108, 0.120, 0.060), VEST, power=0.5)         # knee pad
    sh.tube("d", [(-0.480, 0.062, 0.072), (-0.40, 0.058, 0.066), (-0.315, 0.066, 0.070)], BOOT, segs=12)
    sh.soft("d", (0, -0.487, 0.046), (0.126, 0.074, 0.240), BOOT, power=0.5)         # toe box
    sh.soft("d", (0, -0.520, 0.046), (0.136, 0.026, 0.254), SOLE, power=0.25)
    sh.save(out_dir, "soldier", "a", "soldier_shin_a.dfm")
    sh.save(out_dir, "soldier", "d", "soldier_shin_d.dfm")


def build_crate(out_dir):
    """Military supply crate, 1.40 x 0.84 x 1.40, base at y=0 (matches the collider in OutpostMap)."""
    wood = mat((0.50, 0.37, 0.21), MAT_WOOD)
    frame = mat((0.36, 0.26, 0.14), MAT_WOOD)
    iron = (0.19, 0.19, 0.18)
    stencil = (0.82, 0.78, 0.62)
    c = PartBuilder()
    c.box("d", (0, 0.42, 0), (1.30, 0.78, 1.30), wood)
    for y in (0.045, 0.795):                       # top and bottom frames
        for z in (-0.655, 0.655):
            c.box("d", (0, y, z), (1.40, 0.09, 0.09), frame)
        for x in (-0.655, 0.655):
            c.box("d", (x, y, 0), (0.09, 0.09, 1.22), frame)
    for x in (-0.655, 0.655):                      # corner posts with iron caps
        for z in (-0.655, 0.655):
            c.box("d", (x, 0.42, z), (0.09, 0.66, 0.09), frame)
            for y in (0.05, 0.79):
                c.box("d", (x, y, z), (0.10, 0.102, 0.10), iron)
    for z, d in ((0.662, 1), (-0.662, -1)):        # diagonal braces and stencil plates
        c.box("d", (0, 0.42, z), (1.36, 0.085, 0.028), frame, rot_z=28 * d)
        c.box("d", (-0.30 * d, 0.57, z + 0.018 * d), (0.30, 0.075, 0.006), stencil)
        c.box("d", (-0.30 * d, 0.47, z + 0.018 * d), (0.18, 0.040, 0.006), stencil)
    for x in (-0.662, 0.662):
        c.box("d", (x, 0.42, 0), (0.028, 0.085, 1.24), iron)
    for x in (-0.32, 0.32):                        # lid straps
        c.box("d", (x, 0.835, 0), (0.09, 0.014, 1.40), iron)
    c.save(out_dir, "crate", "d", "crate.dfm")


def download_custom_font():
    font_dir = "app/src/main/assets/fonts"
    os.makedirs(font_dir, exist_ok=True)
    dst = os.path.join(font_dir, "dieforwin_bold.ttf")
    if os.path.exists(dst) and os.path.getsize(dst) > 10000:
        return
    url = "https://raw.githubusercontent.com/google/fonts/main/ofl/chakrapetch/ChakraPetch-Bold.ttf"
    download(url, dst)
    print(f"FONT: dieforwin_bold.ttf ({os.path.getsize(dst)/1024:.1f}KB)")


def main():
    repair_hdpi_round_icon()
    download_real_sfx()
    download_custom_font()
    out_dir = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/models"
    os.makedirs(out_dir, exist_ok=True)
    build_soldier(out_dir)
    build_crate(out_dir)
    os.makedirs("/tmp/dfw_raw", exist_ok=True)
    for url, dst_name, mode, size, rgb in REMOTE_MODELS:
        out_p = os.path.join(out_dir, dst_name)
        tmp_glb = os.path.join("/tmp/dfw_raw", dst_name.replace(".dfm", ".glb"))
        if not os.path.exists(tmp_glb):
            download(url, tmp_glb)
        V, N, C, I = extract_mesh_with_colors(tmp_glb, rgb, is_weapon=(mode == "weapon"))
        V, N = normalize_mesh(V, N, mode, size)
        save_dfm(out_p, V, N, C, I)
        print(f"BAKED {dst_name}: verts={len(V)} tris={len(I)//3} size={os.path.getsize(out_p)/1024:.1f}KB")

if __name__ == "__main__":
    main()
