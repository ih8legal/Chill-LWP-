#!/usr/bin/env python3
"""
Offline CPU preview of the chimney plume (no device, no GL).

Ports, line for line, the module's pure maths and fragment shader:
  - SmokeModel.params            (model/SmokeModel.kt)
  - Uniforms.quadRect/baseColumn (gl/Uniforms.kt)
  - SmokeShader.FRAG             (gl/SmokeShader.kt): hash, vnoise, column, fades, tint
and composites the premultiplied plume onto a phone screenshot with the app's blend
(GL_ONE, GL_ONE_MINUS_SRC_ALPHA). Versions kept: "v6", "v7" (the look in the v7 device screenshot)
and "v8" (the current shader; frag_v8 is SmokeShader.FRAG, change both together).
The port is calibrated against the device (calibrate()): the v7 device screenshot shows ~1.9x the
port's plume (luminance lift; an alpha fit gives ~2.6).

Screen geometry (anchors.md §2d/§3, dk0.b0 bytecode): world units are pixels, orthoM(0, I, J, 0),
every near-layer tile is O[i] = J wide in portrait (the hill bitmap is scaled to the screen height),
and the tile origin is x = -N0 + scroll*parallax wrapped into (-J, 0]; N0 = (J - I)/2 for scenes 0
and 10, 0.3 J for scene 1, 0.1 J for scene 2.

Run:  python3 -I tools/preview/smoke_preview.py SCREENSHOT REF_SCREENSHOT OUT_DIR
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
    night_floor, day_top = {"v6": (0.45, 1.0), "v7": (0.22, 1.0)}.get(version, (NIGHT_V8, DAY_V8))
    d = min(max(daylight, 0.0), 1.0)
    amount = base * (intensity / 100.0) * (night_floor + (day_top - night_floor) * d)
    mag = 1.0 - math.exp(-max(0.0, wind_kph) / 16.0)
    lean = mag * (-math.sin(math.radians(wind_from)))
    if version in ("v6", "v7"):
        height = 0.33 * (0.6 + 0.4 * min(amount, 1.0)) * (1.0 - 0.3 * mag)
    else:  # v8: height follows the stove (intensity * base), not the night dimming
        lvl = min(base * intensity / 100.0, 1.0)
        height = 0.33 * (0.8 + 0.2 * lvl) * (1.0 - 0.25 * mag)
    turb = 0.2 + 0.6 * min(max(wind_kph / 40.0, 0.0), 1.0)
    night = (0.25, 0.28, 0.38) if version in ("v6", "v7") else NIGHT_TINT_V8
    day, twi = (0.85, 0.85, 0.88), (0.95, 0.70, 0.50)
    tw = min(max(twilight, 0.0), 1.0) * 0.6
    tint = [(night[i] + (day[i] - night[i]) * d) * (1 - tw) + twi[i] * tw for i in range(3)]
    return dict(amount=min(amount, 1.0), height=min(0.33, height), thickness=1.0,
                lean=max(-1.0, min(1.0, lean)), turbulence=turb, fog=min(max(fog, 0.0), 1.0), tint=tint)


# v8 SmokeModel night / day amount factors (lerp by daylight)
NIGHT_V8, DAY_V8 = 0.30, 0.45
NIGHT_TINT_V8 = (0.32, 0.36, 0.46)  # moonlit: paler than v7 (0.25, 0.28, 0.38)

# ----------------------------------------------------------------------------- geometry (Uniforms.kt)
CONST = {
    "v6": dict(BASE_HALF=0.03, TOP_WIDEN=2.5, LEAN_REACH=0.45, WOBBLE=0.25, MARGIN=0.1),
    "v7": dict(BASE_HALF=0.0075, TOP_WIDEN=3.2, LEAN_REACH=0.45, SWAY=2.0, MEANDER=0.0, MARGIN=0.4),
    "v8": dict(BASE_HALF=0.0075, TOP_WIDEN=5.0, LEAN_REACH=0.45, SWAY=2.0, MEANDER=2.0, MARGIN=0.6),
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
        pad = hw * (c["SWAY"] * swirl_v7(t) + c["MEANDER"] + c["MARGIN"])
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


T8 = dict(lo0=0.15, lo1=0.25, soft0=0.22, soft1=0.10, erode_h0=0.1, erode_h1=0.8, erode_lo=0.25, erode_hi=0.75,
          spread=0.7, edge=1.0, ragged=0.6, fade_in=0.2, fade_lo=0.35, gain=1.4)


def frag_v8(u, h, base, P, tint, t):
    """v8 (version.code 8): v7 plus a whole-column meander, height-growing erosion, a ragged
    (noise-shifted) top fade and a wider top. Same lattices, rates and periods as v7."""
    T = T8; C = CONST["v8"]
    sx = u * F(base[3])
    sw = F(P[2]) * h
    wy0 = h * F(1.6) - F(t * 0.1)
    wx = vnoise(sx * F(1.6) + F(11.3), wy0, 2.0, 16.0)
    wy = vnoise(sx * F(1.6) + F(5.1), wy0 + F(0.5), 2.0, 16.0)
    # meander: one slow sideways wave along the whole column, there even in calm air (rate 0.1 -> per 2)
    mv = vnoise(np.full_like(h, F(3.3)), h * F(1.3) - F(t * 0.1), 2.0, 16.0)
    qx = sx + (wx - F(0.5)) * F(1.4) * sw
    qy = h + (wy - F(0.5)) * F(0.6) * sw
    n1 = vnoise(qx * F(2.5), qy * F(2.5) - F(t * 0.15), 3.0, 16.0)
    n2 = vnoise((qx * F(0.8) + qy * F(0.6)) * F(8.0) + F(3.7),
                (qy * F(0.8) - qx * F(0.6)) * F(5.0) - F(t * 0.3), 6.0, 16.0)
    n3 = vnoise((qx * F(0.8) - qy * F(0.6)) * F(16.0) + F(7.1),
                (qy * F(0.8) + qx * F(0.6)) * F(10.0) - F(t * 0.6), 12.0, 16.0)
    n = n1 * F(0.5) + n2 * F(0.32) + n3 * F(0.18)
    hw = F(base[1]) * (F(1) + F(C["TOP_WIDEN"] - 1) * h)
    centre = F(base[0]) + F(base[2]) * h * h + ((wx - F(0.5)) * F(2 * C["SWAY"]) * sw
                                                 + (mv - F(0.5)) * F(2 * C["MEANDER"]) * h) * hw
    d = np.abs(u - centre + (n2 - F(0.5)) * F(T["edge"]) * sw * hw) / np.maximum(hw, F(1e-4))
    side = F(1) - smoothstep(0.0, 1.0, d)
    lo = F(T["lo0"]) + F(T["lo1"]) * h
    soft = F(T["soft0"]) - F(T["soft1"]) * h
    dens = smoothstep(0.0, 1.0, (n - lo + soft) / (F(2) * soft))
    # erosion: fine noise eats holes that grow with height, so the top tears into wisps
    e = n3 * F(0.6) + n2 * F(0.4)
    eh = smoothstep(T["erode_h0"], T["erode_h1"], h)
    dens = dens * (F(1) - eh * (F(1) - smoothstep(T["erode_lo"], T["erode_hi"], e)))
    # ragged top: the fade-out height is pushed up and down by the coarse noise
    ht = h + (n1 - F(0.5)) * F(T["ragged"]) * h
    fade = smoothstep(0.0, T["fade_in"], h) * (F(1) - smoothstep(T["fade_lo"], 1.0, ht))
    # thins as it spreads: alpha falls as the column widens
    fade = fade / np.sqrt(F(1) + F(C["TOP_WIDEN"] - 1) * h * F(T["spread"]))
    a = np.clip(F(P[0]) * F(T["gain"] * (0.5 + 0.5 * P[1])) * fade * side * dens, 0, 1).astype(F)
    k = F(P[3]) * smoothstep(0.3, 1.0, h)
    col = [(F(tint[i]) * (1 - k) + F((0.78, 0.80, 0.83)[i]) * k) for i in range(3)]
    return np.stack([c * a for c in col], -1), a


FRAG = {"v6": frag_v6, "v7": frag_v7, "v8": frag_v8}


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


def measure_alpha(shot, ref, tint):
    """Per-pixel plume alpha on the device: least-squares fit of shot = tint*a + ref*(1-a), where
    `ref` is an earlier screenshot of the same scene without a plume in that region."""
    den = np.asarray(tint, F)[None, None, :] - ref
    a = ((shot - ref) * den).sum(-1) / np.maximum((den * den).sum(-1), F(1e-4))
    a[np.abs(den).sum(-1) < 0.05] = 0
    return np.clip(a, 0, 1)


def calibrate(shot, ref, W, H, origin, pl_x, pl_y, wf, box=(450, 1008, 1000, 1800)):
    """Device-over-model factor for the v7 port: the plume's summed luminance lift in `box`
    (x0, x1, y0, y1) on the device (v7 build, night, intensity 100) over the port's, averaged over
    the 20 s loop, solved for the amount multiplier by bisection (the lift is ~linear below clamp).
    `measure_alpha` gives a noisier alpha-based fit (~2.6 for the v7 screenshot)."""
    x0, x1, y0, y1 = box
    lw = np.array([0.3, 0.59, 0.11], F)
    clean = shot.copy(); clean[1250:1800, 560:900] = ref[1250:1800, 560:900]
    target = float(((shot - clean) @ lw)[y0:y1, x0:x1].sum())
    mask = tree_mask(H, W)
    p0 = smoke_params("v7", wind_from=wf, intensity=100)

    def lift(k):
        p = dict(p0, amount=min(1.0, p0["amount"] * k))
        return np.mean([float(((composite(clean, *render("v7", W, H, origin, pl_x, pl_y, p, t)[:2], mask) - clean)
                               @ lw)[y0:y1, x0:x1].sum()) for t in np.arange(0.0, 20.0, 4.0)])
    lo, hi = 0.5, 4.0
    for _ in range(14):
        mid = 0.5 * (lo + hi)
        lo, hi = (mid, hi) if lift(mid) < target else (lo, mid)
    return 0.5 * (lo + hi)


def synthetic_day(img):
    """Recolour the night screenshot into a daylight palette by luminance (white text kept): only
    a stand-in to judge the day plume against bright sky and dark-green trees."""
    L = img @ np.array([0.3, 0.59, 0.11], F)
    t = np.clip((L - 0.08) / 0.22, 0, 1)[..., None]
    dark, sky = np.array([0.20, 0.33, 0.28], F), np.array([0.66, 0.80, 0.93], F)
    out = dark + (sky - dark) * t
    out[L > 0.6] = img[L > 0.6]
    return out


def main():
    """python3 -I smoke_preview.py SHOT REF OUT_DIR
    SHOT: device screenshot of the v7 build (night, cold, intensity 100) with the plume on the right;
    REF: an earlier screenshot of the same scene whose right side has no plume (background + calibration)."""
    shot_p, ref_p, out = sys.argv[1], sys.argv[2], sys.argv[3]
    os.makedirs(out, exist_ok=True)
    shot = np.asarray(Image.open(shot_p).convert("RGB")).astype(F) / 255
    ref = np.asarray(Image.open(ref_p).convert("RGB")).astype(F) / 255
    H, W = shot.shape[:2]
    origin = float(os.environ.get("ORIGIN_W", "-0.625")) * W
    pl_x, pl_y = float(os.environ.get("PL_X", "0.61")), float(os.environ.get("PL_Y", "0.80"))
    wf = float(os.environ.get("WIND_FROM", "90"))
    k = float(os.environ.get("CALIB", "0")) or calibrate(shot, ref, W, H, origin, pl_x, pl_y, wf)
    print(f"calibration (device / port, v7, luminance lift) = {k:.2f}; alpha-fit cross-check "
          f"{measure_alpha(shot, ref, (0.25, 0.28, 0.38))[1420:1700, 560:900].sum():.0f} px-alpha on device")
    clean = shot.copy(); clean[1250:1800, 560:900] = ref[1250:1800, 560:900]
    mask = tree_mask(H, W)

    def frame(ver, t, bg, day=0.0, inten=100):
        p = smoke_params(ver, wind_from=wf, intensity=inten, daylight=day)
        p = dict(p, amount=min(1.0, p["amount"] * k))
        rgb, a, r, c = render(ver, W, H, origin, pl_x, pl_y, p, t)
        return composite(bg, rgb, a, mask), a * mask, r

    def lum_sum(im, bg):  # plume visibility: summed luminance lift over the plume region
        return float(((im - bg) @ np.array([0.3, 0.59, 0.11], F))[1000:1800, 450:1008].sum())

    vis = {v: np.mean([lum_sum(frame(v, t, clean)[0], clean) for t in np.arange(0, 20, 2.5)]) for v in ("v7", "v8")}
    dev = lum_sum(shot, clean)
    print(f"night visibility (luminance lift): device v7 {dev:.0f}, port v7 {vis['v7']:.0f}, v8 {vis['v8']:.0f} "
          f"(x{vis['v8'] / vis['v7']:.2f})")
    for v in ("v7", "v8"):
        im, a, r = frame(v, 4.0, clean)
        ys = np.nonzero((a[:, 450:].max(1)) > 0.05)[0]
        print(f"{v}: quad px {tuple(round(x) for x in r)}, visible y {ys.min()}..{ys.max()} "
              f"({(ys.max() - ys.min()) / H:.2f} of screen), peak alpha {a.max():.2f}")
    gap = np.ones((H, 12, 3), F)
    v7 = frame("v7", 4.0, clean)[0]; v8 = frame("v8", 4.0, clean)[0]
    save(np.concatenate([label(shot, "device (v7)"), gap, label(v7, "v7 port"), gap, label(v8, "v8")], 1),
         os.path.join(out, "v8_side_by_side.png"))
    y0, y1, x0, x1 = 1000, 1800, 480, 1000
    g = np.ones((y1 - y0, 6, 3), F)
    tiles = [label(shot[y0:y1, x0:x1], "device v7"), g, label(v7[y0:y1, x0:x1], "v7 port t=4")]
    for t in (0.0, 10.0):
        tiles += [g, label(frame("v8", t, clean)[0][y0:y1, x0:x1], f"v8 t={t:g}")]
    save(np.concatenate(tiles, 1), os.path.join(out, "v8_closeups.png"))
    day = synthetic_day(clean)
    tiles = []
    for v in ("v7", "v8"):
        for t in (0.0, 10.0):
            tiles += [label(frame(v, t, day, day=1.0)[0][y0:y1, x0:x1], f"day {v} t={t:g}"), g]
    tiles += [label(frame("v8", 4.0, day, day=1.0, inten=60)[0][y0:y1, x0:x1], "day v8 int 60")]
    save(np.concatenate(tiles, 1), os.path.join(out, "v8_day.png"))


if __name__ == "__main__":
    main()
