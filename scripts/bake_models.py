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
    ("https://cdn.3dassets.dev/assets/27446/v1/model.glb", "crate.dfm", "ground_max_xz", 1.35, (0.38, 0.40, 0.30)),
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


class PartBuilder:
    def __init__(self):
        self.groups = {"a": [], "d": []}

    def _emit(self, group, center, tris, color):
        center = np.asarray(center, dtype=np.float32)
        for tri in tris:
            p = np.asarray(tri, dtype=np.float32)
            n = np.cross(p[1] - p[0], p[2] - p[0])
            ln = np.linalg.norm(n)
            if ln < 1e-9:
                continue
            n = n / ln
            if np.dot(n, p.mean(axis=0) - center) < 0:
                p = p[[0, 2, 1]]
                n = -n
            self.groups[group].append((p, n, color))

    def box(self, group, c, size, color):
        cx, cy, cz = c
        hx, hy, hz = size[0] / 2, size[1] / 2, size[2] / 2
        v = [(cx + sx * hx, cy + sy * hy, cz + sz * hz) for sx in (-1, 1) for sy in (-1, 1) for sz in (-1, 1)]
        quads = [(0, 1, 3, 2), (4, 6, 7, 5), (0, 4, 5, 1), (2, 3, 7, 6), (0, 2, 6, 4), (1, 5, 7, 3)]
        tris = []
        for a, b, cc, d in quads:
            tris += [(v[a], v[b], v[cc]), (v[a], v[cc], v[d])]
        self._emit(group, c, tris, color)

    def sphere(self, group, c, radii, color, lat0=-90, lat1=90, segs=10, rings=7):
        cx, cy, cz = c
        rx, ry, rz = radii
        def pt(lat, lon):
            la, lo = np.radians(lat), np.radians(lon)
            return (cx + rx * np.cos(la) * np.sin(lo), cy + ry * np.sin(la), cz + rz * np.cos(la) * np.cos(lo))
        tris = []
        lats = np.linspace(lat0, lat1, rings + 1)
        lons = np.linspace(0, 360, segs + 1)
        for i in range(rings):
            for j in range(segs):
                a, b = pt(lats[i], lons[j]), pt(lats[i], lons[j + 1])
                cc, d = pt(lats[i + 1], lons[j + 1]), pt(lats[i + 1], lons[j])
                tris += [(a, b, cc), (a, cc, d)]
        self._emit(group, c, tris, color)

    def cylinder(self, group, c, r, h, color, segs=8):
        cx, cy, cz = c
        top, bot = cy + h / 2, cy - h / 2
        ang = np.linspace(0, 2 * np.pi, segs + 1)
        tris = []
        for i in range(segs):
            x0, z0 = cx + r * np.cos(ang[i]), cz + r * np.sin(ang[i])
            x1, z1 = cx + r * np.cos(ang[i + 1]), cz + r * np.sin(ang[i + 1])
            tris += [((x0, bot, z0), (x1, bot, z1), (x1, top, z1)), ((x0, bot, z0), (x1, top, z1), (x0, top, z0))]
            tris += [((cx, top, cz), (x0, top, z0), (x1, top, z1)), ((cx, bot, cz), (x1, bot, z1), (x0, bot, z0))]
        self._emit(group, c, tris, color)

    def save(self, out_dir, name):
        for g in ("a", "d"):
            faces = self.groups[g]
            if not faces:
                raise RuntimeError(f"{name}_{g} has no geometry")
            V = np.vstack([f[0] for f in faces]).astype(np.float32)
            N = np.vstack([np.tile(f[1], (3, 1)) for f in faces]).astype(np.float32)
            C = np.vstack([np.tile(np.asarray(f[2], dtype=np.float32), (3, 1)) for f in faces]).astype(np.float32)
            I = np.arange(len(V), dtype=np.int32)
            path = os.path.join(out_dir, f"{name}_{g}.dfm")
            save_dfm(path, V, N, C, I)
            print(f"BAKED {name}_{g}.dfm: tris={len(I)//3} size={os.path.getsize(path)/1024:.1f}KB")


SKIN = (1.00, 0.80, 0.64)
VISOR = (0.09, 0.11, 0.15)
EYE = (0.96, 0.96, 0.92)
BOOT = (0.22, 0.17, 0.13)
GLOVE = (0.16, 0.16, 0.18)
BELT = (0.26, 0.20, 0.13)
PACK = (0.30, 0.34, 0.27)
METAL = (0.55, 0.57, 0.60)
NOZZLE = (0.12, 0.12, 0.13)


def build_chibi(out_dir):
    b = PartBuilder()
    b.box("a", (0, 0.86, 0), (0.52, 0.50, 0.34), (0.92, 0.92, 0.92))
    b.box("a", (0, 0.58, 0), (0.42, 0.14, 0.30), (0.78, 0.78, 0.78))
    b.box("d", (0, 0.65, 0), (0.54, 0.07, 0.36), BELT)
    b.box("d", (0.13, 0.82, 0.19), (0.12, 0.14, 0.05), BELT)
    b.box("d", (-0.13, 0.82, 0.19), (0.12, 0.14, 0.05), BELT)
    b.sphere("d", (0, 1.44, 0), (0.30, 0.30, 0.30), SKIN)
    b.sphere("a", (0, 1.47, -0.01), (0.345, 0.345, 0.345), (1.0, 1.0, 1.0), lat0=10, lat1=90, segs=12, rings=6)
    b.box("d", (0, 1.42, 0.27), (0.46, 0.13, 0.10), VISOR)
    b.box("d", (0.10, 1.425, 0.325), (0.09, 0.07, 0.02), EYE)
    b.box("d", (-0.10, 1.425, 0.325), (0.09, 0.07, 0.02), EYE)
    b.sphere("a", (0.325, 1.40, 0), (0.07, 0.11, 0.11), (0.85, 0.85, 0.85), segs=8, rings=5)
    b.sphere("a", (-0.325, 1.40, 0), (0.07, 0.11, 0.11), (0.85, 0.85, 0.85), segs=8, rings=5)
    b.box("d", (0, 0.88, -0.25), (0.36, 0.42, 0.16), PACK)
    b.cylinder("d", (0.10, 0.60, -0.30), 0.065, 0.24, METAL)
    b.cylinder("d", (-0.10, 0.60, -0.30), 0.065, 0.24, METAL)
    b.cylinder("d", (0.10, 0.46, -0.30), 0.05, 0.05, NOZZLE)
    b.cylinder("d", (-0.10, 0.46, -0.30), 0.05, 0.05, NOZZLE)
    b.save(out_dir, "chibi_body")

    a = PartBuilder()
    a.sphere("a", (0, 0, 0), (0.12, 0.11, 0.12), (0.95, 0.95, 0.95), segs=8, rings=5)
    a.box("a", (0, -0.20, 0), (0.14, 0.34, 0.14), (0.88, 0.88, 0.88))
    a.sphere("d", (0, -0.42, 0), (0.095, 0.095, 0.095), GLOVE, segs=8, rings=5)
    a.save(out_dir, "chibi_arm")

    l = PartBuilder()
    l.box("a", (0, -0.17, 0), (0.17, 0.34, 0.19), (0.80, 0.80, 0.80))
    l.box("d", (0, -0.425, 0.04), (0.21, 0.17, 0.31), BOOT)
    l.save(out_dir, "chibi_leg")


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
    build_chibi(out_dir)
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
