#!/usr/bin/env python3
"""
Offline CPU preview of the chimney plume (no device, no GL).

Ports, line for line, the module's pure maths and fragment shader:
  - SmokeModel.params            (model/SmokeModel.kt)
  - Uniforms.quadRect/baseColumn (gl/Uniforms.kt)
  - SmokeShader.FRAG             (gl/SmokeShader.kt): hash, vnoise, column, fades, tint
and composites the premultiplied plume onto a phone screenshot with the app's blend
(GL_ONE, GL_ONE_MINUS_SRC_ALPHA). Two versions are kept side by side: "v6" (the shader as of
version.code 6, the look in the user's screenshot) and "v7" (the current one).

Screen geometry (anchors.md §2d/§3, dk0.b0 bytecode): world units are pixels, orthoM(0, I, J, 0),
every near-layer tile is O[i] = J wide in portrait (the hill bitmap is scaled to the screen height),
and the tile origin is x = -N0 + scroll*parallax wrapped into (-J, 0]; N0 = (J - I)/2 for scenes 0
and 10, 0.3 J for scene 1, 0.1 J for scene 2.

Run:  python3 -I tools/preview/smoke_preview.py SCREENSHOT OUT_DIR
"""
import math
import os
import sys

import numpy as np
from PIL import Image

F = np.float32


# ----------------------------------------------------------------------------- model (SmokeModel.kt)
def smoke_params(version, temp_c=0.5, daylight=0.0, twilight=0.0, wind_kph=5.0, wind_from=270.0,
                 intensity=60, fog=0.0):
    base = 1.0 if temp_c <= 5.0 else None  # the preview only needs the "cold" band
    assert base is not None
    night_floor = 0.45 if version == "v6" else 0.22
    d = min(max(daylight, 0.0), 1.0)
    amount = base * (intensity / 100.0) * (night_floor + (1.0 - night_floor) * d)
    mag = 1.0 - math.exp(-max(0.0, wind_kph) / 16.0)
    lean = mag * (-math.sin(math.radians(wind_from)))
    height = 0.33 * (0.6 + 0.4 * min(amount, 1.0)) * (1.0 - 0.3 * mag)
    turb = 0.2 + 0.6 * min(max(wind_kph / 40.0, 0.0), 1.0)
    night, day, twi = (0.25, 0.28, 0.38), (0.85, 0.85, 0.88), (0.95, 0.70, 0.50)
    tw = min(max(twilight, 0.0), 1.0) * 0.6
    tint = [(night[i] + (day[i] - night[i]) * d) * (1 - tw) + twi[i] * tw for i in range(3)]
    return dict(amount=min(amount, 1.0), height=min(0.33, height), thickness=1.0,
                lean=max(-1.0, min(1.0, lean)), turbulence=turb, fog=min(max(fog, 0.0), 1.0), tint=tint)


# ----------------------------------------------------------------------------- geometry (Uniforms.kt)
CONST = {
    "v6": dict(BASE_HALF=0.03, TOP_WIDEN=2.5, LEAN_REACH=0.45, WOBBLE=0.25, MARGIN=0.1),
    "v7": dict(BASE_HALF=0.0075, TOP_WIDEN=3.2, LEAN_REACH=0.45, SWAY=2.0, MARGIN=0.4),
}


def swirl_v7(turb):
    """Uniforms.swirl: calm air still curls (0.55), a gale makes it ragged (1)."""
    return 0.55 + 0.45 * min(max(turb, 0.0), 1.0)


def quad_and_column(version, tile_w, base_y, up, sky_h, pl_x, pl_scale, p):
    c = CONST[version]
    base_half = c["BASE_HALF"] * tile_w * pl_scale * (0.8 + 0.4 * min(max(p["thickness"], 0), 1))
    h = max(min(max(p["height"], 0.0), 1.0 / 3.0) * sky_h, 1e-4)
    reach = abs(p["lean"]) * c["LEAN_REACH"] * h
    hw = base_half * c["TOP_WIDEN"]
    t = min(max(p["turbulence"], 0.0), 1.0)
    cx = pl_x * tile_w
    if version == "v6":
        w0 = 2 * hw * (1 + c["MARGIN"]) + reach
        w = w0 / (1 - 2 * c["WOBBLE"] * t)
        pad = c["WOBBLE"] * t * w + c["MARGIN"] * hw
    else:
        pad = hw * (c["SWAY"] * swirl_v7(t) + c["MARGIN"])
        w = 2 * (hw + pad) + reach
    if p["lean"] > 0:
        x0 = cx - hw - pad; x1 = x0 + w
    else:
        x1 = cx + hw + pad; x0 = x1 - w
    y0 = base_y; y1 = base_y + (-h if up < 0 else h)
    col = [(cx - x0) / w, base_half / w, (reach if p["lean"] >= 0 else -reach) / w, w / abs(y1 - y0)]
    return (x0, y0, x1, y1), col


# ----------------------------------------------------------------------------- shader (SmokeShader.kt)
def fract(x):
    return (x - np.floor(x)).astype(F)


def smoothstep(e0, e1, x):
    t = np.clip((x - F(e0)) / F(e1 - e0), 0, 1).astype(F)
    return (t * t * (F(3) - F(2) * t)).astype(F)


def glmod(x, y):
    return (x - F(y) * np.floor(x / F(y))).astype(F)


def hash_(cx, cy):
    px = fract(cx * F(0.7658)); py = fract(cy * F(0.2955))
    s = fract(px * F(0.75) + py * F(1.6))
    t = fract(s * F(0.76) + px * F(0.53) + py * F(0.87))
    return fract(t * F(2.37) + s)


def vnoise(px, py, per, xper=None):
    ix = np.floor(px).astype(F); iy = np.floor(py).astype(F)
    fx = (px - ix).astype(F); fy = (py - iy).astype(F)
    fx = fx * fx * (F(3) - F(2) * fx); fy = fy * fy * (F(3) - F(2) * fy)
    y0 = glmod(iy, per); y1 = glmod(iy + F(1), per)
    if xper is None:
        x0 = ix; x1 = ix + F(1)
    else:
        x0 = glmod(ix, xper); x1 = glmod(ix + F(1), xper)
    a = hash_(x0, y0) * (1 - fx) + hash_(x1, y0) * fx
    b = hash_(x0, y1) * (1 - fx) + hash_(x1, y1) * fx
    return (a * (1 - fy) + b * fy).astype(F)


def frag_v6(u, h, base, P, tint, t):
    qx = u * F(6); qy = h * F(5) - F(t * 0.35)
    n1 = vnoise(qx, qy, 7.0)
    n2 = vnoise(qx * 2 + F(3.7), qy * 2, 14.0)
    n = n1 * F(0.65) + n2 * F(0.35)
    centre = F(base[0]) + F(base[2]) * h * h + (n - F(0.5)) * F(P[2]) * F(CONST["v6"]["WOBBLE"] * 2) * h
    hw = F(base[1]) * (F(1) + F(CONST["v6"]["TOP_WIDEN"] - 1) * h)
    d = np.abs(u - centre) / np.maximum(hw, F(1e-4))
    side = 1 - smoothstep(0.35, 1.0, d)
    fade = smoothstep(0.0, 0.08, h) * (1 - smoothstep(0.35, 1.0, h))
    dens = (F(0.55) + (F(1) - F(0.55)) * n) * F(0.6 + 0.8 * P[1])
    a = np.clip(F(P[0]) * fade * side * dens, 0, 1).astype(F)
    k = F(P[3]) * smoothstep(0.3, 1.0, h)
    col = [(F(tint[i]) * (1 - k) + F((0.78, 0.80, 0.83)[i]) * k) for i in range(3)]
    return np.stack([c * a for c in col], -1), a


TUNE = dict(warp_f=1.6, warp_x=1.4, warp_y=0.6, side_k=1.0, lo0=0.22, lo1=0.35, soft=0.2,
            fade_in=0.25, fade_lo=0.5, f2x=8.0, f3x=16.0)


def frag_v7(u, h, base, P, tint, t):
    T = TUNE
    # Noise space in plume heights (x = u * aspect), scrolling upward. Seamless 20 s wrap: each
    # octave's scroll rate (cells/s) times 20 is its y period: 0.15*20 = 3, 0.3*20 = 6, 0.6*20 = 12,
    # and the warp field 0.1*20 = 2.
    sx = u * F(base[3])
    sw = F(P[2]) * h
    # swirl: a slow, large warp field bends the column and turns the wisps (grows with height)
    wy0 = h * F(T["warp_f"]) - F(t * 0.1)
    wx = vnoise(sx * F(T["warp_f"]) + F(11.3), wy0, 2.0, 16.0)
    wy = vnoise(sx * F(T["warp_f"]) + F(5.1), wy0 + F(0.5), 2.0, 16.0)
    qx = sx + (wx - F(0.5)) * F(T["warp_x"]) * sw
    qy = h + (wy - F(0.5)) * F(T["warp_y"]) * sw
    # octaves 2 and 3 on rotated lattices (no axis-aligned seams) and stretched along the rise
    # (wisps); a rotation keeps the y period as long as time enters only as "- rate * t".
    n1 = vnoise(qx * F(2.5), qy * F(2.5) - F(t * 0.15), 3.0, 16.0)
    n2 = vnoise((qx * F(0.8) + qy * F(0.6)) * F(T["f2x"]) + F(3.7),
                (qy * F(0.8) - qx * F(0.6)) * F(5.0) - F(t * 0.3), 6.0, 16.0)
    n3 = vnoise((qx * F(0.8) - qy * F(0.6)) * F(T["f3x"]) + F(7.1),
                (qy * F(0.8) + qx * F(0.6)) * F(10.0) - F(t * 0.6), 12.0, 16.0)
    n = n1 * F(0.5) + n2 * F(0.32) + n3 * F(0.18)
    topw = F(CONST["v7"]["TOP_WIDEN"] - 1)
    hw = F(base[1]) * (F(1) + topw * h)
    centre = F(base[0]) + F(base[2]) * h * h + (wx - F(0.5)) * F(2.0 * CONST["v7"]["SWAY"]) * sw * hw
    # distance from the bent centre line, in local half-widths, itself warped by the fine noise
    d = np.abs(u - centre + (n2 - F(0.5)) * F(0.6) * sw * hw) / np.maximum(hw, F(1e-4))
    side = F(1) - smoothstep(0.0, 1.0, d * F(T["side_k"]))
    # wisps: the density threshold rises with height so the top breaks into curls
    lo = F(T["lo0"]) + F(T["lo1"]) * h
    dens = smoothstep(0.0, 1.0, (n - lo + F(T["soft"])) / F(2 * T["soft"]))
    fade = smoothstep(0.0, T["fade_in"], h) * (1 - smoothstep(T["fade_lo"], 1.0, h))
    a = np.clip(F(P[0]) * F(0.7 + 0.7 * P[1]) * fade * side * dens, 0, 1).astype(F)
    k = F(P[3]) * smoothstep(0.3, 1.0, h)
    col = [(F(tint[i]) * (1 - k) + F((0.78, 0.80, 0.83)[i]) * k) for i in range(3)]
    return np.stack([c * a for c in col], -1), a


FRAG = {"v6": frag_v6, "v7": frag_v7}


# ----------------------------------------------------------------------------- rendering
def render(version, W, H, origin_px, pl_x, pl_y, p, t, tile_w=None):
    """Premultiplied RGBA layer (float32, 0..1) for the plume in screen pixels."""
    tile_w = float(H) if tile_w is None else tile_w  # O[i] = J in portrait
    base_y = pl_y * H                                  # local y = world y - tileY; only the screen matters
    (x0, y0, x1, y1), col = quad_and_column(version, tile_w, base_y, -1.0, float(H), pl_x, 1.0, p)
    sx0, sx1 = origin_px + x0, origin_px + x1
    rgb = np.zeros((H, W, 3), F); a = np.zeros((H, W), F)
    bx0, bx1 = max(0, int(math.floor(sx0))), min(W, int(math.ceil(sx1)))
    by0, by1 = max(0, int(math.floor(min(y0, y1)))), min(H, int(math.ceil(max(y0, y1))))
    if bx1 > bx0 and by1 > by0:  # shade only the quad's pixels
        ys, xs = np.mgrid[by0:by1, bx0:bx1].astype(F) + F(0.5)
        u = (xs - F(sx0)) / F(sx1 - sx0)
        h = (ys - F(y0)) / F(y1 - y0)
        inside = (u >= 0) & (u <= 1) & (h >= 0) & (h <= 1)
        swirl = p["turbulence"] if version == "v6" else swirl_v7(p["turbulence"])
        P = (p["amount"], p["thickness"], min(max(swirl, 0), 1), p["fog"])
        c, aa = FRAG[version](np.clip(u, 0, 1), np.clip(h, 0, 1), col, P, p["tint"], t % 20.0)
        c[~inside] = 0
        rgb[by0:by1, bx0:bx1] = c; a[by0:by1, bx0:bx1] = np.where(inside, aa, 0)
    return rgb, a, (sx0, y0, sx1, y1), origin_px + pl_x * tile_w


def tree_mask(H, W, top=0.765, bottom=0.79):
    """The nearest trees are drawn over the plume base: fade it out below `top` of the height."""
    ys = (np.arange(H, dtype=F) + 0.5) / H
    m = 1 - smoothstep(top, bottom, ys)
    return np.repeat(m[:, None], W, 1)


def composite(bg, rgb, a, mask):
    return np.clip(rgb * mask[..., None] + bg * (1 - (a * mask)[..., None]), 0, 1)


def inpaint_old_plume(img, x1=300, y0=1120, y1=1770, ramp=50):
    """The screenshot already shows the v6 plume (left edge, x < ~280 px). Cover it with a mirrored
    patch of the plume-free right edge of the same rows, cross-faded over `ramp` px, so the "after"
    plume is drawn over a clean scene. Cosmetic: the tree line there is borrowed, not real."""
    H, W = img.shape[:2]
    out = img.copy()
    src = img[y0:y1, W - x1 - ramp:W][:, ::-1]           # mirrored right edge, x1 + ramp wide
    w = np.clip((np.arange(x1 + ramp) - (x1 - ramp)) / (2.0 * ramp), 0, 1).astype(F)[None, :, None]
    vy = np.ones(y1 - y0, F); vy[:ramp] = np.linspace(0, 1, ramp); vy[-ramp // 2:] = np.linspace(1, 0, ramp // 2)
    blend = (1 - w) * vy[:, None, None]
    out[y0:y1, :x1 + ramp] = src * blend + img[y0:y1, :x1 + ramp] * (1 - blend)
    return out


def save(arr, path):
    Image.fromarray((np.clip(arr, 0, 1) * 255 + 0.5).astype(np.uint8)).save(path)


def label(img, text):
    from PIL import ImageDraw
    im = Image.fromarray((np.clip(img, 0, 1) * 255 + 0.5).astype(np.uint8))
    d = ImageDraw.Draw(im)
    d.rectangle([0, 0, im.width, 54], fill=(0, 0, 0))
    try:
        from PIL import ImageFont
        font = ImageFont.load_default(size=40)
    except Exception:
        font = None
    d.text((16, 6), text, fill=(255, 255, 255), font=font)
    return np.asarray(im).astype(F) / 255


def main():
    shot, out = sys.argv[1], sys.argv[2]
    os.makedirs(out, exist_ok=True)
    img = np.asarray(Image.open(shot).convert("RGB")).astype(F) / 255
    H, W = img.shape[:2]
    J, I = float(H), float(W)
    wf = float(os.environ.get("WIND_FROM", "90"))  # the screenshot's plume drifts left
    p6 = smoke_params("v6", wind_from=wf); p7 = smoke_params("v7", wind_from=wf)
    print("params v6", p6); print("params v7", p7)

    # Scene 0 tile origin at default scroll: -N0 = -(J - I)/2 = -0.613 W. The v6 plume in the
    # screenshot is centred at x ~ 0.155 W, i.e. origin ~ -0.625 W (0.155 - 0.35 * J/I).
    origin = float(os.environ.get("ORIGIN_W", "-0.625")) * I
    # Calibration: the lower column in the screenshot has alpha ~0.54 against the night tint, the v6
    # port gives ~0.30 for the stated inputs (night, intensity 60), so the device draws ~1.8x the
    # model. Applied to both versions so the comparison is like for like.
    k = float(os.environ.get("CALIB", "1.8"))
    p6 = dict(p6, amount=min(1.0, p6["amount"] * k)); p7 = dict(p7, amount=min(1.0, p7["amount"] * k))
    clean = inpaint_old_plume(img)
    save(clean, os.path.join(out, "background_cleaned.png"))
    print(f"tile width J = {J / I:.4f} W; origin {origin / I:+.4f} W; v6 chimney screen x = {(origin + 0.35 * J) / I:.3f}")

    pl_x7 = float(os.environ.get("PL_X", "0.61")); pl_y7 = float(os.environ.get("PL_Y", "0.80"))
    mask6 = tree_mask(H, W, 0.76, 0.775); mask7 = tree_mask(H, W)
    rgb6, a6, r6, c6 = render("v6", W, H, origin, 0.35, 0.78, p6, 4.0)
    before = composite(clean, rgb6, a6, mask6)
    frames = {}
    for t in (0.0, 4.0, 10.0):
        rgb7, a7, r7, c7 = render("v7", W, H, origin, pl_x7, pl_y7, p7, t)
        frames[t] = composite(clean, rgb7, a7, mask7)
    print(f"v7 chimney screen x = {c7 / I:.3f} (pl.x={pl_x7}); quad px {tuple(round(v) for v in r7)}; "
          f"peak alpha {a7.max():.3f} (v6 {a6.max():.3f})")
    save(before, os.path.join(out, "a_before.png"))
    save(frames[4.0], os.path.join(out, "b_after.png"))
    side = np.concatenate([label(img, "device (v6)"), np.ones((H, 12, 3), F),
                           label(before, "before (v6 port)"), np.ones((H, 12, 3), F),
                           label(frames[4.0], "after (v7)")], 1)
    save(side, os.path.join(out, "ab_side_by_side.png"))
    motion = np.concatenate([label(frames[0.0], "after t=0 s"), np.ones((H, 12, 3), F),
                             label(frames[10.0], "after t=10 s")], 1)
    save(motion, os.path.join(out, "c_after_t0_t10.png"))
    # close-ups of the plume region (2x) for judging the look
    x_lo, x_hi = int(max(0, c7 - 260)), int(min(W, c7 + 260)); y_lo, y_hi = int(0.45 * H), int(0.82 * H)
    crops = [label(frames[t][y_lo:y_hi, x_lo:x_hi], f"t={t:g}") for t in (0.0, 4.0, 10.0)]
    crop = np.concatenate(sum([[c, np.ones((y_hi - y_lo, 6, 3), F)] for c in crops], [])[:-1], 1)
    crop = np.asarray(Image.fromarray((crop * 255).astype(np.uint8)).resize(
        (crop.shape[1] * 2 // 2, crop.shape[0] * 2 // 2)), F) / 255
    save(crop, os.path.join(out, "d_after_closeups.png"))
    # boosted crop: same frames with the plume alpha x3, to see the shape that the faint look hides
    rgb7, a7, _, _ = render("v7", W, H, origin, pl_x7, pl_y7, dict(p7, amount=min(1, p7["amount"] * 3)), 4.0)
    save(composite(clean, rgb7, a7, mask7)[y_lo:y_hi, x_lo:x_hi], os.path.join(out, "e_after_shape_x3.png"))


if __name__ == "__main__":
    main()
