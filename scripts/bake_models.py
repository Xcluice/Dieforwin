import gzip
import os
import struct
import sys
import urllib.request
import numpy as np
import trimesh
from PIL import Image

UA = "Mozilla/5.0 (compatible; Google-Agent; +https://developers.google.com/crawling/docs/crawlers-fetchers/google-agent)"

REMOTE_MODELS = [
    ("https://cdn.3dassets.dev/assets/36367/v1/model.glb", "soldier.dfm.gz", "ground_y", 1.80, (0.34, 0.39, 0.32)),
    ("https://cdn.3dassets.dev/assets/19437/v1/model.glb", "rifle.dfm.gz", "weapon", 0.92, (0.25, 0.27, 0.29)),
    ("https://cdn.3dassets.dev/assets/19438/v1/model.glb", "sniper.dfm.gz", "weapon", 1.22, (0.22, 0.24, 0.23)),
    ("https://cdn.3dassets.dev/assets/27547/v1/model.glb", "shotgun.dfm.gz", "weapon", 0.88, (0.28, 0.25, 0.23)),
    ("https://polyfork.dev/cdn/pistol-42de05.glb", "pistol.dfm.gz", "weapon", 0.30, (0.26, 0.27, 0.29)),
    ("https://cdn.3dassets.dev/assets/28239/v1/model.glb", "grenade.dfm.gz", "center", 0.16, (0.30, 0.36, 0.27)),
    ("https://cdn.3dassets.dev/assets/27446/v1/model.glb", "crate.dfm.gz", "ground_max_xz", 1.35, (0.38, 0.40, 0.30)),
]

def download(url, dest):
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    with urllib.request.urlopen(req, timeout=30) as resp, open(dest, "wb") as f:
        f.write(resp.read())

def extract_mesh_with_colors(glb_path, default_rgb):
    scene = trimesh.load(glb_path, force="scene")
    all_verts, all_norms, all_cols, all_idx = [], [], [], []
    v_offset = 0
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
        if cols.mean() < 0.04:
            cols = np.clip(cols + np.asarray(default_rgb, dtype=np.float32) * 0.45, 0.0, 1.0)
        all_verts.append(verts)
        all_norms.append(norms)
        all_cols.append(cols)
        all_idx.append(faces.reshape(-1) + v_offset)
        v_offset += len(verts)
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
        V *= target_size / max(ext.max(), 1e-5)
    else:
        V = V - center
        V *= target_size / max(ext.max(), 1e-5)
    nlen = np.linalg.norm(N, axis=1, keepdims=True)
    N = N / np.where(nlen < 1e-6, 1.0, nlen)
    return V.astype(np.float32), N.astype(np.float32)

def save_dfm_gz(out_path, V, N, C, I):
    vcount, icount = len(V), len(I)
    use_u32 = 1 if vcount > 65535 else 0
    interleaved = np.hstack([V, N, C]).astype("<f4")
    with gzip.open(out_path, "wb", compresslevel=9) as f:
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

def main():
    repair_hdpi_round_icon()
    out_dir = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/models"
    os.makedirs(out_dir, exist_ok=True)
    os.makedirs("/tmp/dfw_raw", exist_ok=True)
    for url, dst_name, mode, size, rgb in REMOTE_MODELS:
        out_p = os.path.join(out_dir, dst_name)
        if os.path.exists(out_p):
            print(f"SKIP {dst_name} (already exists)")
            continue
        tmp_glb = os.path.join("/tmp/dfw_raw", dst_name.replace(".dfm.gz", ".glb"))
        download(url, tmp_glb)
        V, N, C, I = extract_mesh_with_colors(tmp_glb, rgb)
        V, N = normalize_mesh(V, N, mode, size)
        save_dfm_gz(out_p, V, N, C, I)
        print(f"BAKED {dst_name}: verts={len(V)} tris={len(I)//3} size={os.path.getsize(out_p)/1024:.1f}KB")

if __name__ == "__main__":
    main()
