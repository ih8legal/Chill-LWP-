#!/usr/bin/env python3
"""
Three candidate plume looks (C was picked; SmokeShader.FRAG is frag_c, A and B are kept only here), as numpy ports written to the limits of the device shader
(GLSL ES 1.00 fragment shader on one quad, mediump fallback):

  - hash / vnoise are smoke_preview's (fp16-safe hash, x modulo 16 cells, y periodic in `per`
    cells); time enters every noise call only as "y - rate * t" with rate * 20 = per, so the
    20 s loop is seamless (checked by `selftest`).
  - every intermediate stays bounded (noise in [0, 1], coordinates below ~40 before the mod).
  - cost is counted in vnoise calls (4 hashes each); the budget is <= 6 per fragment.

Coordinates: X = horizontal offset from the chimney, h = height above it, both in plume heights
(on the device: X = (vUv.x - uBase.x) * uBase.w, h = vUv.y). Output is premultiplied (rgb * a, a).

Variants:
  A "current, fixed": SmokeShader.FRAG (v8) with a grey day colour darker than the fog, snow
    making it wider/denser/steadier, and a fog colour to blend the top into.          6 vnoise
  B "billowy": a domain-warped 3-octave fbm, thresholded into puffs that grow and soften with
    height; wider than A.                                                            5 vnoise
  C "wispy trail": thin at the chimney, sheared by the wind, frayed into strands (ridged noise
    stretched along the flow) and eroded near the top; lighter.                     5 vnoise

Run:  python3 -I tools/preview/variants.py OUT_DIR   (writes styles_day/night/motion.png)
"""
import math
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))  # -I drops the script dir

import numpy as np  # noqa: E402
from PIL import Image, ImageDraw, ImageFont  # noqa: E402

from smoke_preview import F, fract, smoothstep, vnoise  # noqa: E402

DAY_SHOT = "/mnt/user-data/uploads/2ec4c690-image.png"
NIGHT_SHOT = "/mnt/user-data/uploads/81c02060-image.png"
CALIB = 1.0  # device / port: build 12 on the device matches the port 1:1 (the old 1.86 was wrong)


def mix(a, b, k):
    return a + (b - a) * k


# ----------------------------------------------------------------------------- inputs
def conditions(daylight, twilight, wind_kph, wind_from, snowing, raining, fog, intensity=100, temp_c=1.0):
    """SmokeModel.params inputs reduced to what the variants use (cold band: base amount 1)."""
    level = intensity / 100.0
    mag = 1.0 - math.exp(-max(0.0, wind_kph) / 16.0)
    lean = max(-1.0, min(1.0, mag * -math.sin(math.radians(wind_from))))
    height = 0.33 * (0.8 + 0.2 * level) * (0.7 if raining else 1.0) * (1.0 - 0.25 * mag)
    turb = 0.2 + 0.6 * min(max(wind_kph / 40.0, 0.0), 1.0)
    if snowing:
        turb *= 0.5
    return dict(level=level, daylight=daylight, twilight=twilight, lean=lean, height=min(0.33, height),
                turb=turb, swirl=0.55 + 0.45 * turb, snow=1.0 if snowing else 0.0,
                rain=1.0 if raining else 0.0, fog=fog)


def smoke_colour(c):
    """Grey by time of day. Day: a cool mid grey (luma ~0.62), darker than bright fog/sky so it
    reads as density, not light. Night: moonlit blue-grey. Twilight: a dusky mauve."""
    day = np.array([0.60, 0.61, 0.64], F)
    night = np.array([0.25, 0.34, 0.48], F)
    twi = np.array([0.62, 0.54, 0.52], F)
    col = mix(night, day, F(min(max(c["daylight"], 0), 1)))
    return mix(col, twi, F(min(max(c["twilight"], 0), 1) * 0.6))


def finish(dens, h, c, fogcol, gain):
    """Common tail: alpha from density, colour by light, top blended into the fog colour.
    In fog the top both takes the fog's colour and thins (it dissolves rather than ends)."""
    k = F(c["fog"]) * smoothstep(0.2, 0.85, h)
    # top taper: the ragged fades leave a few % at h = 1; the quad's top edge must be exactly 0
    top = F(1) - smoothstep(0.92, 1.0, h)
    a = np.clip(F(gain) * dens * (F(1) - F(0.45) * k) * top, 0, 1).astype(F)
    col = mix(smoke_colour(c)[None, None, :], np.asarray(fogcol, F)[None, None, :], k[..., None])
    return col * a[..., None], a


# ----------------------------------------------------------------------------- A: current, fixed
def frag_a(X, h, t, c, fogcol, hb):
    """v8 (SmokeShader.FRAG) in plume-height units, plus: snow widens it 1.35x, softens the
    erosion and lowers the density threshold (thicker); the colour/fog tail above. 6 vnoise."""
    snow = c["snow"]
    sw = F(c["swirl"] * (1 - 0.35 * snow)) * h               # steadier in snow
    wy0 = h * F(1.6) - F(t * 0.1)
    wx = vnoise(X * F(1.6) + F(11.3), wy0, 2.0, 16.0)
    wy = vnoise(X * F(1.6) + F(5.1), wy0 + F(0.5), 2.0, 16.0)
    mv = vnoise(np.full_like(h, F(3.3)), h * F(1.3) - F(t * 0.1), 2.0, 16.0)
    qx = X + (wx - F(0.5)) * F(1.4) * sw
    qy = h + (wy - F(0.5)) * F(0.6) * sw
    n1 = vnoise(qx * F(2.5), qy * F(2.5) - F(t * 0.15), 3.0, 16.0)
    n2 = vnoise((qx * F(0.8) + qy * F(0.6)) * F(8.0) + F(3.7), (qy * F(0.8) - qx * F(0.6)) * F(5.0) - F(t * 0.3), 6.0, 16.0)
    n3 = vnoise((qx * F(0.8) - qy * F(0.6)) * F(16.0) + F(7.1), (qy * F(0.8) + qx * F(0.6)) * F(10.0) - F(t * 0.6), 12.0, 16.0)
    n = n1 * F(0.5) + n2 * F(0.32) + n3 * F(0.18)
    hw = F(hb * (1 + 0.35 * snow)) * (F(1) + F(4) * h)
    centre = F(c["lean"] * 0.45) * h * h + ((wx - F(0.5)) * F(4) * sw + (mv - F(0.5)) * F(4) * h) * hw
    d = np.abs(X - centre + (n2 - F(0.5)) * sw * hw) / hw
    side = F(1) - smoothstep(0.0, 1.0, d)
    lo = F(0.15 - 0.06 * snow) + F(0.25) * h
    soft = F(0.22) - F(0.1) * h
    dens = smoothstep(0.0, 1.0, (n - lo + soft) / (F(2) * soft))
    e = n3 * F(0.6) + n2 * F(0.4)
    dens = dens * (F(1) - smoothstep(0.1, 0.8, h) * F(1 - 0.4 * snow) * (F(1) - smoothstep(0.25, 0.75, e)))
    ht = h + (n1 - F(0.5)) * F(0.6) * h
    fade = smoothstep(0.0, 0.2, h) * (F(1) - smoothstep(0.35, 1.0, ht)) / np.sqrt(F(1) + F(2.8) * h)
    return dens * side * fade, 6


# ----------------------------------------------------------------------------- B: billowy
def frag_b(X, h, t, c, fogcol, hb):
    """Wood-stove smoke: puffs. The plume frame (centre line bent by lean and a slow meander) is
    sampled in a space whose scale grows with height, so puffs are born small at the chimney and
    swell as they rise (they also slow down: advection is in the scaled space). A low-frequency
    warp (2 vnoise) rolls the fbm (3 octaves), and a soft threshold with contrast that falls with
    height turns it into lumps with soft rims. 5 vnoise."""
    snow = c["snow"]
    sw = F(0.6 + 0.6 * c["swirl"] * (1 - 0.35 * snow))
    grow = F(1) + F(1.2) * h                                  # puff size multiplier
    # slow warp field (also the meander): per 2 at rate 0.1
    wy0 = h * F(1.2) - F(t * 0.1)
    wx = vnoise(X * F(1.2) + F(11.3), wy0, 2.0, 16.0)
    wy = vnoise(X * F(1.2) + F(5.1), wy0 + F(0.5), 2.0, 16.0)
    hw = F(hb * 1.0 * (1 + 0.35 * snow)) * (F(1) + F(7.5) * h)  # wider than A at the top
    centre = F(c["lean"] * 0.45) * h * h + (wx - F(0.5)) * F(2.2) * sw * h * hw
    dx = (X - centre) / hw                                      # across the column, in half-widths
    # puff space: x in half-widths scaled so lumps are ~0.8 half-width; y in plume heights / grow
    dn = np.clip(dx, -3, 3)                                     # noise only: prof = 0 past 1.18
    px = dn * F(1.1) / np.sqrt(grow) + (wx - F(0.5)) * F(1.2) * sw
    py = h * F(7.0) / grow + (wy - F(0.5)) * F(1.2) * sw
    n1 = vnoise(px * F(1.0) + F(2.1), py * F(1.0) - F(t * 0.15), 3.0, 16.0)
    n2 = vnoise((px * F(0.8) + py * F(0.6)) * F(2.1) + F(6.3), (py * F(0.8) - px * F(0.6)) * F(2.1) - F(t * 0.3), 6.0, 16.0)
    n3 = vnoise((px * F(0.8) - py * F(0.6)) * F(4.3) + F(9.7), (py * F(0.8) + px * F(0.6)) * F(4.3) - F(t * 0.6), 12.0, 16.0)
    n = n1 * F(0.55) + n2 * F(0.3) + n3 * F(0.15)
    # profile: round-shouldered core, edges pushed in and out by the lumps (no straight rims)
    prof = F(1) - smoothstep(0.15, 1.0, np.abs(dx) * (F(0.85) + F(0.5) * (F(1) - n1)))
    # threshold: puffs are where fbm + profile clears a level that rises with height; contrast
    # falls with height (sharp-ish lumps low, soft and torn high)
    v = n * F(1.5) + prof * F(0.45)
    lo = F(0.98 - 0.08 * snow) + F(0.10) * h
    wdt = F(0.10) + F(0.20) * h
    dens = smoothstep(0.0, 1.0, (v - lo + wdt) / (F(2) * wdt)) * prof
    # inner shading: the lump's own density varies a little (darker cores), cheap rolling look
    dens = dens * (F(0.6) + F(0.8) * n2)
    ht = h + (n1 - F(0.5)) * F(0.5) * h
    fade = smoothstep(0.0, 0.12, h) * (F(1) - smoothstep(0.45, 1.0, ht)) / np.sqrt(F(1) + F(2.5) * h)
    return dens * fade, 5


# ----------------------------------------------------------------------------- C: wispy trail
def frag_c(X, h, t, c, fogcol, hb):
    """Thin at the chimney, sheared by the wind into a trail, frayed into strands near the top.
    The strands are ridged noise (1 - |2n - 1|) stretched along the flow and pushed around by a
    warp that grows strongly with height; a coarse noise erodes gaps in them. Lighter. 5 vnoise."""
    snow = c["snow"]
    sw = F(c["swirl"] * (1 - 0.35 * snow))
    wy0 = h * F(1.4) - F(t * 0.1)
    wx = vnoise(X * F(1.4) + F(11.3), wy0, 2.0, 16.0)
    wy = vnoise(X * F(1.4) + F(5.1), wy0 + F(0.5), 2.0, 16.0)
    warp = sw * h * h * F(2.2)                                  # strong only near the top
    # shear: the wind bends the trail more as it rises (h^1.6, a bit more than A's h^2 low down)
    centre = F(c["lean"] * 0.5) * np.power(np.maximum(h, F(1e-3)), F(1.6)) + (wx - F(0.5)) * F(0.18) * sw * h
    hw = F(hb * 0.8 * (1 + 0.35 * snow)) * (F(1) + F(5.5) * h)
    dx = (X - centre) / hw
    # flow-aligned coordinates: along = h, across = dx; strands are long in h, narrow across
    dn = np.clip(dx, -3, 3)                                     # noise only: side = 0 past 1.54
    ax = dn * F(0.9) + (wx - F(0.5)) * F(3.0) * warp
    ay = h * F(2.0) + (wy - F(0.5)) * F(1.5) * warp
    s1 = vnoise(ax * F(1.6) + F(4.4), ay * F(1.5) - F(t * 0.15), 3.0, 16.0)
    s2 = vnoise(ax * F(3.4) + F(8.8), ay * F(3.0) - F(t * 0.3), 6.0, 16.0)
    r1 = F(1) - np.abs(F(2) * s1 - F(1))
    r2 = F(1) - np.abs(F(2) * s2 - F(1))
    fray = smoothstep(0.15, 0.75, h)                            # 0 at the chimney, 1 at the top
    strands = mix(F(1), np.maximum(r1 * F(0.6) + r2 * F(0.4), F(1e-3)) ** F(1.8) * F(1.9), fray)
    er = vnoise(ax * F(1.0) + F(1.7), ay * F(1.0) - F(t * 0.15) + F(0.5), 3.0, 16.0)
    erode = F(1) - F(0.75) * fray * F(1 - 0.4 * snow) * (F(1) - smoothstep(0.3, 0.7, er))
    side = F(1) - smoothstep(0.0, 1.0, np.abs(dx) * (F(1) - F(0.35) * fray))
    ht = h + (er - F(0.5)) * F(0.5) * h
    fade = smoothstep(0.0, 0.15, h) * (F(1) - smoothstep(0.6, 1.1, ht)) / np.sqrt(F(1) + F(1.2) * h)
    return side * np.clip(strands, 0, 1) * erode * fade, 5


VARIANTS = {"A": (frag_a, 2.65, "A  current, fixed"), "B": (frag_b, 2.1, "B  billowy"),
            "C": (frag_c, 2.2, "C  wispy trail")}


# ----------------------------------------------------------------------------- scene
def load(p):
    return np.asarray(Image.open(p).convert("RGB")).astype(F) / 255


def remove_device_plume(img, x_at, y0, y1, half=48, shift=-170):
    """Cover the device's plume with the same rows shifted sideways by `shift` px, cross-faded by
    distance from the plume's path x_at(y) (cosmetic: borrowed trees and fog, same height)."""
    out = img.copy()
    H, W = img.shape[:2]
    ys = np.arange(y0, y1)
    xs = np.arange(W)
    d = np.abs(xs[None, :] - np.array([x_at(y) for y in ys], F)[:, None])
    wgt = (1 - smoothstep(half * 0.6, half, d.astype(F)))
    vy = smoothstep(0, 40, (ys - y0).astype(F)) * smoothstep(0, 40, (y1 - ys).astype(F))
    wgt = wgt * vy[:, None]
    src = img[y0:y1, np.clip(xs + shift, 0, W - 1)]
    out[y0:y1] = src * wgt[..., None] + img[y0:y1] * (1 - wgt[..., None])
    return out


def tree_mask(H, W, top=0.765, bottom=0.79):
    ys = (np.arange(H, dtype=F) + 0.5) / H
    return np.repeat((1 - smoothstep(top, bottom, ys))[:, None], W, 1)


def render(variant, bg, c, t, base_x=0.745, base_y=0.80, base_half_px=20.0):
    """Composite one variant onto bg (GL_ONE, GL_ONE_MINUS_SRC_ALPHA) at the module's placement."""
    H, W = bg.shape[:2]
    frag, gain, _ = VARIANTS[variant]
    ph = c["height"] * H                         # sky height = screen height (2 / |m5| = 2244)
    bx, by = base_x * W, base_y * H
    ys, xs = np.mgrid[0:H, 0:W].astype(F) + F(0.5)
    X = (xs - F(bx)) / F(ph)
    h = (F(by) - ys) / F(ph)
    inside = (h >= 0) & (h <= 1) & (X > -0.9) & (X < 1.2)
    hh = np.clip(h, 0, 1)
    # fog colour: the background around where the plume ends (the shader would get it as a uniform)
    top = int(by - 0.8 * ph)
    fogcol = np.median(bg[max(0, top - 120):top + 120, int(bx + 0.15 * ph):min(W, int(bx + 0.55 * ph))].reshape(-1, 3), 0)
    dens, _ = frag(X, hh, F(t % 20.0), c, fogcol, base_half_px / ph)
    amount = min(1.0, c["level"] * mix(0.30, 0.45, c["daylight"]) * CALIB)  # SmokeModel x device calibration
    rgb, a = finish(np.where(inside, dens, 0).astype(F), hh, c, fogcol, gain * amount)
    m = tree_mask(H, W)
    a = a * m
    rgb = rgb * m[..., None]
    return np.clip(rgb + bg * (1 - a[..., None]), 0, 1), a


# ----------------------------------------------------------------------------- output
def font(size):
    try:
        return ImageFont.load_default(size=size)
    except Exception:
        return None


def tile(img, text, sub=""):
    im = Image.fromarray((np.clip(img, 0, 1) * 255 + 0.5).astype(np.uint8))
    d = ImageDraw.Draw(im)
    d.rectangle([0, 0, im.width, 64 if sub else 44], fill=(0, 0, 0))
    d.text((12, 4), text, fill=(255, 255, 255), font=font(32))
    if sub:
        d.text((12, 40), sub, fill=(200, 200, 200), font=font(20))
    return im


def row(tiles, gap=8):
    W = sum(t.width for t in tiles) + gap * (len(tiles) - 1)
    out = Image.new("RGB", (W, max(t.height for t in tiles)), (255, 255, 255))
    x = 0
    for t in tiles:
        out.paste(t, (x, 0)); x += t.width + gap
    return out


CROP = (1100, 1900, 504, 1008)  # y0, y1, x0, x1: lower-right half around the plume


def crop(img):
    y0, y1, x0, x1 = CROP
    return img[y0:y1, x0:x1]


def selftest(c, bg):
    """Seamless loop: frames at t = 0 and t = 20 must be identical for every variant (the shader
    gets t wrapped to [0, 20), so t = 20 is what follows t = 19.99...). Also checks the top row
    (h = 1) has zero alpha in every style."""
    # unwrapped t straight into the fragment functions (render() wraps t, which would hide a seam)
    Y, X = np.mgrid[0:1:300j, -1.0:1.0:400j].astype(F)
    for v, (frag, _, _) in VARIANTS.items():
        d0 = frag(X, Y, F(0.0), c, (0, 0, 0), 0.03)[0]
        d20 = frag(X, Y, F(20.0), c, (0, 0, 0), 0.03)[0]
        d10 = frag(X, Y, F(10.0), c, (0, 0, 0), 0.03)[0]
        print(f"loop check {v}: max |d(0) - d(20)| = {np.abs(d0 - d20).max():.6f} "
              f"(vs |d(0) - d(10)| = {np.abs(d0 - d10).max():.3f}, i.e. it does move)")
    X = np.linspace(-1.5, 1.5, 801).astype(F)[None, :]
    for v, (frag, gain, _) in VARIANTS.items():
        top = 0.0
        for t in np.arange(0.0, 20.0, 0.5):
            h = np.ones_like(X)
            d, _ = frag(X, h, F(t), c, (0, 0, 0), 0.03)
            top = max(top, float(finish(d, h, c, (0, 0, 0), gain)[1].max()))
        print(f"edge check {v}: max alpha at h = 1: {top:.6f}")


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/home/claude/preview-out"
    os.makedirs(out, exist_ok=True)
    day = load(DAY_SHOT); night = load(NIGHT_SHOT)
    # device plume paths, read off the screenshots (luminance-lift ridge)
    day_clean = remove_device_plume(day, lambda y: 760 + (1690 - y) * 0.40, 1380, 1760, shift=-170)
    night_clean = remove_device_plume(night, lambda y: 740 - max(0, 1540 - y) * 0.25, 1340, 1760, half=60, shift=160)
    # day: live wind 22.7 kph from 45 deg -> model 16.05 kph from 270 (lean +0.63), snowing, fog
    # (fog strength not in the log yet; 0.8 judged from the haze), daylight 1, intensity 100, 1 C
    cd = conditions(1.0, 0.0, 16.05, 270.0, True, False, 0.8)
    # night (v7 shot, 33 F, cloudy): calm-ish, no snow, no fog
    cn = conditions(0.0, 0.0, 5.0, 270.0, False, False, 0.0)
    print(f"day lean {cd['lean']:.2f} height {cd['height']:.3f}; night lean {cn['lean']:.2f} height {cn['height']:.3f}")
    if os.environ.get("SELFTEST"):
        selftest(cd, day_clean)
    for name, shot, clean, c, dev in (("day", day, day_clean, cd, "device v10 (day, snow)"),
                                      ("night", night, night_clean, cn, "device v7 (night)")):
        tiles = [tile(crop(shot), dev, "screenshot")]
        for v in "ABC":
            img, a = render(v, clean, c, 4.0)
            tiles.append(tile(crop(img), VARIANTS[v][2], f"{VARIANTS[v][0](np.zeros((1, 1), F), np.zeros((1, 1), F), 0.0, c, (0, 0, 0), 0.03)[1]} noise/px  peak a {a.max():.2f}"))
        row(tiles).save(os.path.join(out, f"styles_{name}.png"))
        Image.fromarray((np.clip(clean, 0, 1) * 255 + 0.5).astype(np.uint8)).crop(
            (CROP[2], CROP[0], CROP[3], CROP[1])).save(os.path.join(out, f"_bg_{name}.png"))
    best = os.environ.get("BEST", "B")
    tiles = []
    for name, clean, c in (("day", day_clean, cd), ("night", night_clean, cn)):
        for t in (0.0, 5.0, 10.0):
            tiles.append(tile(crop(render(best, clean, c, t)[0]), f"{best} {name} t={t:g}s"))
    top, bot = row(tiles[:3]), row(tiles[3:])
    m = Image.new("RGB", (top.width, top.height + bot.height + 8), (255, 255, 255))
    m.paste(top, (0, 0)); m.paste(bot, (0, top.height + 8))
    m.save(os.path.join(out, "styles_motion.png"))


if __name__ == "__main__":
    main()
