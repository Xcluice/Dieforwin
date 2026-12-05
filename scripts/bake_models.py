import os
import struct
import sys
import urllib.request
import numpy as np
import trimesh
from PIL import Image

UA = "Mozilla/5.0 (compatible; Google-Agent; +https://developers.google.com/crawling/docs/crawlers-fetchers/google-agent)"

# Real-world high-detail open-source firearm GLBs (zero 3dserver / 3dassets.dev)
REMOTE_WEAPONS = [
    (
        "https://raw.githubusercontent.com/StarKnightt/counter-strike-in-browser/main/public/models/ak47.glb",
        "rifle.dfm",
        1.18,
    ),
    (
        "https://raw.githubusercontent.com/StarKnightt/counter-strike-in-browser/main/public/models/awp.glb",
        "sniper.dfm",
        1.42,
    ),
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


def extract_weapon_glb(glb_path, exclude_prefixes=("Arm", "Hand")):
    scene = trimesh.load(glb_path, force="scene")
    all_verts, all_norms, all_cols, all_idx = [], [], [], []
    v_offset = 0
    for node_name in scene.graph.nodes_geometry:
        if any(node_name.startswith(p) for p in exclude_prefixes):
            continue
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
        # Prefer PBR baseColorFactor for crisp realistic steel/wood/chassis colors
        mat = getattr(m.visual, "material", None)
        if mat is not None:
            bcf = getattr(mat, "baseColorFactor", None)
            if bcf is not None and len(bcf) >= 3:
                c = np.asarray(bcf[:3], dtype=np.float32)
                if c.max() > 1.0:
                    c = c / 255.0
                # Convert linear GLTF baseColorFactor to sRGB so LitShader linearizes accurately
                c = np.power(np.clip(c, 0.0, 1.0), 1.0 / 2.2)
                cols = np.tile(c, (len(verts), 1))

        if cols is None:
            try:
                vc = m.visual.to_color().vertex_colors
                if vc is not None and len(vc) == len(verts):
                    cols = np.asarray(vc[:, :3], dtype=np.float32) / 255.0
            except Exception:
                cols = None

        if cols is None:
            cols = np.tile(np.array([0.22, 0.24, 0.27], dtype=np.float32), (len(verts), 1))

        all_verts.append(verts)
        all_norms.append(norms)
        all_cols.append(cols)
        all_idx.append(faces.reshape(-1) + v_offset)
        v_offset += len(verts)

    return (
        np.vstack(all_verts).astype(np.float32),
        np.vstack(all_norms).astype(np.float32),
        np.vstack(all_cols).astype(np.float32),
        np.concatenate(all_idx).astype(np.int32),
    )


def normalize_real_weapon(V, N, target_len):
    """Orient barrel cleanly toward -Z, upright +Y, true 1:1 anatomical proportions."""
    bmin, bmax = V.min(axis=0), V.max(axis=0)
    center = (bmin + bmax) * 0.5
    V = V - center
    ext = bmax - bmin
    if ext[0] > ext[2]:
        V = np.stack([-V[:, 2], V[:, 1], V[:, 0]], axis=1)
        N = np.stack([-N[:, 2], N[:, 1], N[:, 0]], axis=1)
        ext = V.max(axis=0) - V.min(axis=0)

    # Barrel end is narrower vertically than the buttstock/grip end; ensure barrel points -Z
    zmin, zmax = V[:, 2].min(), V[:, 2].max()
    zspan = max(zmax - zmin, 1e-5)
    neg_end = V[V[:, 2] < zmin + 0.22 * zspan]
    pos_end = V[V[:, 2] > zmax - 0.22 * zspan]
    neg_y = (neg_end[:, 1].max() - neg_end[:, 1].min()) if len(neg_end) else 0.0
    pos_y = (pos_end[:, 1].max() - pos_end[:, 1].min()) if len(pos_end) else 0.0
    if pos_y < neg_y:
        V = np.stack([-V[:, 0], V[:, 1], -V[:, 2]], axis=1)
        N = np.stack([-N[:, 0], N[:, 1], -N[:, 2]], axis=1)

    # Strictly uniform scale to preserve true real-world firearm proportions
    scale = target_len / max(ext[2], 1e-5)
    V *= scale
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


# ---------------------------------------------------------------------------
# High-Detail Parametric CAD Mesh Builder (Smooth Lofts, Bevels, Cylinders)
# ---------------------------------------------------------------------------
class CadBuilder:
    def __init__(self):
        self.verts = []
        self.norms = []
        self.cols = []
        self.idx = []
        self.voff = 0

    def _add_mesh(self, V, N, I, color):
        V = np.asarray(V, dtype=np.float32)
        N = np.asarray(N, dtype=np.float32)
        I = np.asarray(I, dtype=np.int32)
        nlen = np.linalg.norm(N, axis=1, keepdims=True)
        N = N / np.where(nlen < 1e-6, 1.0, nlen)
        C = np.tile(np.asarray(color, dtype=np.float32), (len(V), 1))
        self.verts.append(V)
        self.norms.append(N)
        self.cols.append(C)
        self.idx.append(I + self.voff)
        self.voff += len(V)

    def rounded_profile(self, w, h, r, segs_corner=4):
        """2D rounded-rectangle ring in XY plane (CCW)."""
        hw, hh = w * 0.5, h * 0.5
        r = min(r, hw * 0.92, hh * 0.92)
        pts = []
        corners = [
            (hw - r, hh - r, 0.0, np.pi * 0.5),
            (-hw + r, hh - r, np.pi * 0.5, np.pi),
            (-hw + r, -hh + r, np.pi, np.pi * 1.5),
            (hw - r, -hh + r, np.pi * 1.5, np.pi * 2.0),
        ]
        for cx, cy, a0, a1 in corners:
            for k in range(segs_corner):
                a = a0 + (a1 - a0) * k / segs_corner
                pts.append((cx + r * np.cos(a), cy + r * np.sin(a)))
        return np.asarray(pts, dtype=np.float32)

    def loft_z(self, sections, color, cap_start=True, cap_end=True):
        """
        Loft a sequence of (z, cx, cy, w, h, r) sections along Z.
        Generates smooth side normals and crisp flat end-caps.
        """
        rings = []
        for z, cx, cy, w, h, r in sections:
            p2 = self.rounded_profile(w, h, r, segs_corner=4)
            ring = np.column_stack([p2[:, 0] + cx, p2[:, 1] + cy, np.full(len(p2), z, dtype=np.float32)])
            rings.append(ring)
        n_ring = len(rings[0])
        n_sec = len(rings)

        # Side quads (smooth normals around circumference, crisp per-segment)
        V_list, N_list, I_list = [], [], []
        for s in range(n_sec - 1):
            r0, r1 = rings[s], rings[s + 1]
            c0, c1 = r0.mean(axis=0), r1.mean(axis=0)
            base = len(V_list)
            for i in range(n_ring):
                p0 = r0[i]
                p1 = r1[i]
                # Outward normal
                d0 = p0 - c0
                d0[2] = 0.0
                d1 = p1 - c1
                d1[2] = 0.0
                V_list.extend([p0, p1])
                N_list.extend([d0, d1])
            for i in range(n_ring):
                ni = (i + 1) % n_ring
                a0, a1 = base + 2 * i, base + 2 * i + 1
                b0, b1 = base + 2 * ni, base + 2 * ni + 1
                # Determine winding from z direction
                if sections[s + 1][0] < sections[s][0]:
                    I_list.extend([a0, b0, b1, a0, b1, a1])
                else:
                    I_list.extend([a0, b1, b0, a0, a1, b1])

        if cap_start:
            r0 = rings[0]
            c0 = r0.mean(axis=0)
            nz = 1.0 if sections[1][0] < sections[0][0] else -1.0
            base = len(V_list)
            V_list.append(c0)
            N_list.append(np.array([0.0, 0.0, nz], dtype=np.float32))
            for i in range(n_ring):
                V_list.append(r0[i])
                N_list.append(np.array([0.0, 0.0, nz], dtype=np.float32))
            for i in range(n_ring):
                ni = (i + 1) % n_ring
                if nz > 0:
                    I_list.extend([base, base + 1 + i, base + 1 + ni])
                else:
                    I_list.extend([base, base + 1 + ni, base + 1 + i])

        if cap_end:
            r1 = rings[-1]
            c1 = r1.mean(axis=0)
            nz = -1.0 if sections[-1][0] < sections[-2][0] else 1.0
            base = len(V_list)
            V_list.append(c1)
            N_list.append(np.array([0.0, 0.0, nz], dtype=np.float32))
            for i in range(n_ring):
                V_list.append(r1[i])
                N_list.append(np.array([0.0, 0.0, nz], dtype=np.float32))
            for i in range(n_ring):
                ni = (i + 1) % n_ring
                if nz > 0:
                    I_list.extend([base, base + 1 + i, base + 1 + ni])
                else:
                    I_list.extend([base, base + 1 + ni, base + 1 + i])

        self._add_mesh(V_list, N_list, I_list, color)

    def cyl_z(self, cx, cy, z0, z1, r0, r1, color, segs=20, hollow_end=False):
        """Smooth tapered cylinder along Z (z0 -> z1)."""
        ang = np.linspace(0, 2 * np.pi, segs, endpoint=False)
        V_list, N_list, I_list = [], [], []
        for i in range(segs):
            ca, sa = np.cos(ang[i]), np.sin(ang[i])
            V_list.append([cx + r0 * ca, cy + r0 * sa, z0])
            N_list.append([ca, sa, 0.0])
            V_list.append([cx + r1 * ca, cy + r1 * sa, z1])
            N_list.append([ca, sa, 0.0])
        for i in range(segs):
            ni = (i + 1) % segs
            a0, a1 = 2 * i, 2 * i + 1
            b0, b1 = 2 * ni, 2 * ni + 1
            if z1 < z0:
                I_list.extend([a0, b0, b1, a0, b1, a1])
            else:
                I_list.extend([a0, b1, b0, a0, a1, b1])

        # Caps
        for z_end, rad, nz in [(z0, r0, 1.0 if z1 < z0 else -1.0), (z1, r1, -1.0 if z1 < z0 else 1.0)]:
            if hollow_end and z_end == z1:
                continue
            base = len(V_list)
            V_list.append([cx, cy, z_end])
            N_list.append([0.0, 0.0, nz])
            for i in range(segs):
                ca, sa = np.cos(ang[i]), np.sin(ang[i])
                V_list.append([cx + rad * ca, cy + rad * sa, z_end])
                N_list.append([0.0, 0.0, nz])
            for i in range(segs):
                ni = (i + 1) % segs
                if nz > 0:
                    I_list.extend([base, base + 1 + i, base + 1 + ni])
                else:
                    I_list.extend([base, base + 1 + ni, base + 1 + i])
        self._add_mesh(V_list, N_list, I_list, color)

    def box(self, cx, cy, cz, sx, sy, sz, color, rot_x_deg=0.0):
        hx, hy, hz = sx * 0.5, sy * 0.5, sz * 0.5
        corners = np.array([
            [-hx, -hy, -hz], [hx, -hy, -hz], [hx, hy, -hz], [-hx, hy, -hz],
            [-hx, -hy,  hz], [hx, -hy,  hz], [hx, hy,  hz], [-hx, hy,  hz],
        ], dtype=np.float32)
        if abs(rot_x_deg) > 1e-4:
            rad = np.radians(rot_x_deg)
            c, s = np.cos(rad), np.sin(rad)
            rot = np.array([[1, 0, 0], [0, c, -s], [0, s, c]], dtype=np.float32)
            corners = corners @ rot.T
        else:
            rot = np.eye(3, dtype=np.float32)
        corners += np.array([cx, cy, cz], dtype=np.float32)

        faces = [
            ((4, 5, 6, 7), (0, 0, 1)),
            ((1, 0, 3, 2), (0, 0, -1)),
            ((5, 1, 2, 6), (1, 0, 0)),
            ((0, 4, 7, 3), (-1, 0, 0)),
            ((7, 6, 2, 3), (0, 1, 0)),
            ((0, 1, 5, 4), (0, -1, 0)),
        ]
        V_list, N_list, I_list = [], [], []
        for quad, nrm in faces:
            rn = rot @ np.asarray(nrm, dtype=np.float32)
            base = len(V_list)
            for qi in quad:
                V_list.append(corners[qi])
                N_list.append(rn)
            I_list.extend([base, base + 1, base + 2, base, base + 2, base + 3])
        self._add_mesh(V_list, N_list, I_list, color)

    def export(self, out_path):
        V = np.vstack(self.verts).astype(np.float32)
        N = np.vstack(self.norms).astype(np.float32)
        C = np.vstack(self.cols).astype(np.float32)
        I = np.concatenate(self.idx).astype(np.int32)
        save_dfm(out_path, V, N, C, I)
        print(f"BAKED {os.path.basename(out_path)}: verts={len(V)} tris={len(I)//3} size={os.path.getsize(out_path)/1024:.1f}KB")


# ---------------------------------------------------------------------------
# REAL FIREARM 1: Remington M870 Tactical Pump Shotgun (barrel -> -Z)
# ---------------------------------------------------------------------------
def build_m870_shotgun(out_path):
    b = CadBuilder()
    STEEL_DARK = (0.16, 0.17, 0.19)
    STEEL_MID = (0.24, 0.26, 0.29)
    BOLT_CHROME = (0.68, 0.70, 0.73)
    POLY_BLACK = (0.12, 0.125, 0.135)
    WOOD_WALNUT = (0.42, 0.22, 0.11)
    RUBBER_PAD = (0.09, 0.09, 0.10)
    BRASS_BEAD = (0.88, 0.72, 0.28)
    TRITIUM_GREEN = (0.28, 0.92, 0.42)

    # 1. Machined steel receiver (smooth rounded-top profile)
    b.loft_z([
        (0.14, 0.0, 0.020, 0.044, 0.078, 0.010),
        (0.11, 0.0, 0.025, 0.048, 0.088, 0.011),
        (-0.10, 0.0, 0.025, 0.048, 0.088, 0.011),
        (-0.13, 0.0, 0.024, 0.045, 0.082, 0.010),
    ], STEEL_DARK)

    # Ejection port recess + polished stainless bolt face (right side +X)
    b.box(0.024, 0.036, -0.025, 0.005, 0.026, 0.088, BOLT_CHROME)
    b.box(0.025, 0.036, -0.025, 0.003, 0.010, 0.042, STEEL_MID)

    # Top Picatinny optic rail + ghost-ring rear sight
    b.box(0.0, 0.072, 0.00, 0.022, 0.010, 0.17, STEEL_MID)
    for rz in np.linspace(-0.072, 0.072, 11):
        b.box(0.0, 0.078, rz, 0.024, 0.005, 0.007, STEEL_DARK)
    # Ghost ring rear sight ears
    b.box(-0.011, 0.090, 0.075, 0.004, 0.020, 0.016, STEEL_DARK)
    b.box(0.011, 0.090, 0.075, 0.004, 0.020, 0.016, STEEL_DARK)
    b.box(0.0, 0.098, 0.075, 0.022, 0.004, 0.012, STEEL_DARK)

    # 2. Heavy 18.5" tactical barrel + bore + ventilated heatshield rib
    b.cyl_z(0.0, 0.046, -0.12, -0.62, 0.017, 0.0155, STEEL_MID, segs=22)
    b.cyl_z(0.0, 0.046, -0.62, -0.635, 0.016, 0.016, STEEL_DARK, segs=20)  # muzzle crown
    b.cyl_z(0.0, 0.046, -0.628, -0.638, 0.011, 0.011, (0.03, 0.03, 0.035), segs=16)  # dark bore
    # Ventilated barrel rib + brass bead front sight
    b.box(0.0, 0.067, -0.37, 0.009, 0.005, 0.48, STEEL_DARK)
    for pz in np.linspace(-0.16, -0.58, 12):
        b.box(0.0, 0.062, pz, 0.007, 0.007, 0.012, STEEL_MID)
    b.box(0.0, 0.077, -0.605, 0.008, 0.016, 0.016, STEEL_DARK)
    b.box(0.0, 0.086, -0.605, 0.005, 0.005, 0.005, BRASS_BEAD)

    # 3. Underbarrel tubular magazine + knurled cap + tactical barrel clamp
    b.cyl_z(0.0, 0.008, -0.12, -0.56, 0.0155, 0.0155, STEEL_DARK, segs=20)
    b.cyl_z(0.0, 0.008, -0.56, -0.585, 0.017, 0.0165, STEEL_MID, segs=18)
    # Barrel-to-mag clamp
    b.box(0.0, 0.027, -0.51, 0.036, 0.056, 0.022, STEEL_DARK)

    # 4. Deeply ribbed tactical pump-action forend (walnut/polymer classic M870)
    b.loft_z([
        (-0.20, 0.0, 0.006, 0.046, 0.048, 0.016),
        (-0.22, 0.0, 0.004, 0.052, 0.054, 0.018),
        (-0.42, 0.0, 0.004, 0.052, 0.054, 0.018),
        (-0.44, 0.0, 0.006, 0.046, 0.048, 0.016),
    ], WOOD_WALNUT)
    # 11 machined grip ribs along pump forend
    for gz in np.linspace(-0.23, -0.41, 11):
        b.cyl_z(0.0, 0.004, gz - 0.004, gz + 0.004, 0.0275, 0.0275, (0.32, 0.16, 0.08), segs=16)

    # 5. Contoured hardwood buttstock + pistol-grip wrist + rubber recoil pad
    b.loft_z([
        (0.13, 0.0, 0.016, 0.042, 0.068, 0.012),
        (0.20, 0.0, -0.012, 0.038, 0.062, 0.012),
        (0.32, 0.0, -0.025, 0.042, 0.095, 0.014),
        (0.47, 0.0, -0.036, 0.044, 0.132, 0.014),
    ], WOOD_WALNUT)
    # Rubber recoil buttpad
    b.loft_z([
        (0.47, 0.0, -0.036, 0.045, 0.134, 0.014),
        (0.498, 0.0, -0.038, 0.043, 0.130, 0.014),
    ], RUBBER_PAD)

    # 6. Trigger guard, curved trigger, and loading gate
    b.box(0.0, -0.036, 0.070, 0.016, 0.007, 0.072, STEEL_DARK)
    b.box(0.0, -0.022, 0.036, 0.016, 0.028, 0.008, STEEL_DARK)
    b.box(0.0, -0.022, 0.104, 0.016, 0.028, 0.008, STEEL_DARK)
    b.box(0.0, -0.024, 0.074, 0.006, 0.022, 0.008, STEEL_MID, rot_x_deg=22.0)
    # Shell loading lifter on bottom of receiver
    b.box(0.0, -0.019, -0.042, 0.024, 0.004, 0.075, BOLT_CHROME)
    # Subtle green tritium dot on rear sight
    b.box(-0.009, 0.094, 0.083, 0.003, 0.003, 0.002, TRITIUM_GREEN)
    b.box(0.009, 0.094, 0.083, 0.003, 0.003, 0.002, TRITIUM_GREEN)

    b.export(out_path)


# ---------------------------------------------------------------------------
# REAL FIREARM 2: USP-45 Tactical Sidearm (barrel -> -Z)
# ---------------------------------------------------------------------------
def build_usp45_pistol(out_path):
    b = CadBuilder()
    SLIDE_STEEL = (0.20, 0.22, 0.25)
    SLIDE_BEVEL = (0.28, 0.30, 0.34)
    BARREL_SS = (0.64, 0.66, 0.70)
    POLY_FRAME = (0.13, 0.135, 0.145)
    GRIP_STIPPLE = (0.10, 0.105, 0.115)
    TRITIUM_DOT = (0.30, 0.96, 0.45)

    # 1. CNC-Milled Beveled Steel Slide
    b.loft_z([
        (0.115, 0.0, 0.068, 0.044, 0.044, 0.006),
        (0.108, 0.0, 0.068, 0.048, 0.048, 0.007),
        (-0.185, 0.0, 0.068, 0.048, 0.048, 0.007),
        (-0.195, 0.0, 0.068, 0.043, 0.043, 0.006),
    ], SLIDE_STEEL)

    # Rear & front slide cocking serrations (machined grooves on both sides)
    for sz in np.linspace(0.048, 0.098, 7):
        b.box(0.0245, 0.066, sz, 0.003, 0.032, 0.004, SLIDE_BEVEL, rot_x_deg=-10.0)
        b.box(-0.0245, 0.066, sz, 0.003, 0.032, 0.004, SLIDE_BEVEL, rot_x_deg=-10.0)
    for sz in np.linspace(-0.155, -0.125, 4):
        b.box(0.0245, 0.066, sz, 0.003, 0.028, 0.004, SLIDE_BEVEL, rot_x_deg=-10.0)
        b.box(-0.0245, 0.066, sz, 0.003, 0.028, 0.004, SLIDE_BEVEL, rot_x_deg=-10.0)

    # Exposed stainless steel barrel hood in ejection port + threaded barrel muzzle
    b.box(0.005, 0.084, -0.032, 0.040, 0.018, 0.056, BARREL_SS)
    b.cyl_z(0.0, 0.072, -0.190, -0.222, 0.0125, 0.0125, BARREL_SS, segs=20)
    b.cyl_z(0.0, 0.072, -0.215, -0.224, 0.0085, 0.0085, (0.03, 0.03, 0.035), segs=16)  # bore
    # Recoil spring guide rod below barrel
    b.cyl_z(0.0, 0.046, -0.185, -0.200, 0.008, 0.008, SLIDE_BEVEL, segs=14)

    # 3-Dot Luminous Tritium Iron Sights
    # Rear notched sight
    b.box(-0.013, 0.099, 0.096, 0.011, 0.016, 0.016, SLIDE_STEEL)
    b.box(0.013, 0.099, 0.096, 0.011, 0.016, 0.016, SLIDE_STEEL)
    b.box(-0.013, 0.100, 0.105, 0.004, 0.004, 0.002, TRITIUM_DOT)
    b.box(0.013, 0.100, 0.105, 0.004, 0.004, 0.002, TRITIUM_DOT)
    # Front blade sight
    b.box(0.0, 0.100, -0.175, 0.007, 0.018, 0.018, SLIDE_STEEL)
    b.box(0.0, 0.102, -0.165, 0.004, 0.004, 0.002, TRITIUM_DOT)

    # 2. Polymer Lower Receiver + Dust Cover + Picatinny Under-Rail
    b.loft_z([
        (0.105, 0.0, 0.032, 0.044, 0.030, 0.006),
        (-0.182, 0.0, 0.032, 0.044, 0.030, 0.006),
        (-0.190, 0.0, 0.033, 0.038, 0.025, 0.005),
    ], POLY_FRAME)
    # Under-rail slots
    for rz in np.linspace(-0.168, -0.108, 4):
        b.box(0.0, 0.015, rz, 0.034, 0.006, 0.009, GRIP_STIPPLE)

    # Compact Tactical Weapon Light under dust cover
    b.cyl_z(0.0, 0.002, -0.105, -0.188, 0.015, 0.016, SLIDE_STEEL, segs=16)
    b.cyl_z(0.0, 0.002, -0.186, -0.190, 0.012, 0.012, (0.78, 0.85, 0.92), segs=14)  # reflector lens

    # 3. Ergonomic Angled Polymer Grip (swept backward at ~18 deg)
    b.box(0.0, -0.056, 0.068, 0.043, 0.158, 0.066, POLY_FRAME, rot_x_deg=-18.0)
    # Stippled side grip panels
    b.box(0.0225, -0.056, 0.068, 0.003, 0.125, 0.052, GRIP_STIPPLE, rot_x_deg=-18.0)
    b.box(-0.0225, -0.056, 0.068, 0.003, 0.125, 0.052, GRIP_STIPPLE, rot_x_deg=-18.0)
    # Extended tactical magazine floorplate
    b.box(0.0, -0.136, 0.094, 0.046, 0.022, 0.072, SLIDE_STEEL, rot_x_deg=-18.0)

    # 4. Trigger Guard, Trigger, Exposed Hammer, and Slide-Stop Lever
    b.box(0.0, -0.026, -0.025, 0.022, 0.010, 0.088, POLY_FRAME)
    b.box(0.0, 0.002, -0.066, 0.022, 0.052, 0.011, POLY_FRAME, rot_x_deg=-14.0)
    b.box(0.0, -0.002, -0.006, 0.008, 0.034, 0.010, SLIDE_BEVEL, rot_x_deg=20.0)
    # Exposed skeletal hammer at rear
    b.box(0.0, 0.066, 0.124, 0.012, 0.024, 0.018, SLIDE_BEVEL, rot_x_deg=30.0)
    # Slide stop lever on left side (-X)
    b.box(-0.0255, 0.046, 0.010, 0.005, 0.010, 0.048, SLIDE_BEVEL)

    b.export(out_path)


# ---------------------------------------------------------------------------
# REAL PROP 1: M67 Frag Grenade (zero 3dserver)
# ---------------------------------------------------------------------------
def build_m67_grenade(out_path):
    b = CadBuilder()
    BODY_OD = (0.26, 0.34, 0.22)
    STEEL = (0.48, 0.50, 0.54)
    BRASS = (0.76, 0.64, 0.28)
    # Rounded olive-drab fragmentation body
    b.cyl_z(0.0, 0.0, -0.052, 0.052, 0.048, 0.048, BODY_OD, segs=18)
    b.cyl_z(0.0, 0.0, -0.062, -0.052, 0.032, 0.048, BODY_OD, segs=18)
    b.cyl_z(0.0, 0.0, 0.052, 0.062, 0.048, 0.032, BODY_OD, segs=18)
    # Fuse neck + spoon lever + safety pin ring
    b.box(0.0, 0.062, 0.0, 0.028, 0.026, 0.028, STEEL)
    b.box(0.032, 0.025, 0.0, 0.008, 0.088, 0.018, BODY_OD, rot_x_deg=0.0)
    b.box(-0.026, 0.068, 0.0, 0.022, 0.022, 0.005, BRASS)
    b.export(out_path)


# ---------------------------------------------------------------------------
# REAL PROP 2: Reinforced Military Supply Crate (zero 3dserver)
# ---------------------------------------------------------------------------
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

    os.makedirs("/tmp/dfw_real_guns", exist_ok=True)
    for url, dst_name, target_len in REMOTE_WEAPONS:
        out_p = os.path.join(out_dir, dst_name)
        tmp_glb = os.path.join("/tmp/dfw_real_guns", dst_name.replace(".dfm", ".glb"))
        if not os.path.exists(tmp_glb):
            download(url, tmp_glb)
        V, N, C, I = extract_weapon_glb(tmp_glb)
        V, N = normalize_real_weapon(V, N, target_len)
        save_dfm(out_p, V, N, C, I)
        print(f"BAKED {dst_name}: verts={len(V)} tris={len(I)//3} size={os.path.getsize(out_p)/1024:.1f}KB")

    build_m870_shotgun(os.path.join(out_dir, "shotgun.dfm"))
    build_usp45_pistol(os.path.join(out_dir, "pistol.dfm"))
    build_m67_grenade(os.path.join(out_dir, "grenade.dfm"))
    build_crate(out_dir)


if __name__ == "__main__":
    main()
