#!/usr/bin/env python3
"""
Offline preview of the smoke plume: a numpy port of SmokeShader.FRAG (`frag` + `finish`) and of the
SmokeModel values it needs. Change the port and the Kotlin together.

Coordinates: X = horizontal offset from the chimney, h = height above it, both in plume heights
(on the device: X = (vUv.x - uBase.x) * uBase.w, h = vUv.y). Output is premultiplied (rgb * a, a).

  python3 -I tools/preview/plume_preview.py --selftest
  python3 -I tools/preview/plume_preview.py SCREENSHOT OUT.png [--night | --sunset | --sunrise] [--part 0..1] [--x 0..1] [--y 0..1] [--wind KPH] [--from DEG]
                                            [--snow] [--rain] [--fog 0..1] [--intensity 0..100]

--part is how far into the sunset or sunrise colours it is (1 = the peak).
SCREENSHOT is a phone screenshot of the wallpaper with Chimney Smoke switched off.
"""
import argparse
import math

import numpy as np
from PIL import Image

F = np.float32
GAIN = 2.2  # last argument of finish() in SmokeShader.FRAG


# ----------------------------------------------------------------------------- noise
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


def mix(a, b, k):
    return a + (b - a) * k


# ----------------------------------------------------------------------------- inputs
def conditions(daylight, twilight, wind_kph, wind_from, snowing, raining, fog, intensity=100, evening=True):
    """SmokeModel.params inputs reduced to what the shader uses (cold band: base amount 1)."""
    level = intensity / 100.0
    mag = 1.0 - math.exp(-max(0.0, wind_kph) / 16.0)
    lean = max(-1.0, min(1.0, mag * -math.sin(math.radians(wind_from))))
    height = 0.33 * (0.8 + 0.2 * level) * (0.7 if raining else 1.0) * (1.0 - 0.25 * mag)
    turb = 0.2 + 0.6 * min(max(wind_kph / 40.0, 0.0), 1.0)
    if snowing:
        turb *= 0.5
    return dict(level=level, daylight=daylight, twilight=twilight, evening=evening, lean=lean, height=min(0.33, height),
                turb=turb, swirl=0.55 + 0.45 * turb, snow=1.0 if snowing else 0.0,
                rain=1.0 if raining else 0.0, fog=fog)


def smoke_colour(c):
    """Grey by time of day. Day: a cool mid grey (luma ~0.62), darker than bright fog/sky so it
    reads as density, not light. Night: moonlit blue-grey. Twilight: a dusty mauve."""
    day = np.array([0.60, 0.61, 0.64], F)
    night = np.array([0.25, 0.34, 0.48], F)
    twi = np.array([0.76, 0.61, 0.585] if c["evening"] else [0.81, 0.73, 0.75], F)
    col = mix(night, day, F(min(max(c["daylight"], 0), 1)))
    tw = min(max(c["twilight"], 0), 1)
    return mix(col, twi, F(mix(tw, 1 - (1 - tw) ** 3, min(max(c["daylight"], 0), 1))))  # SmokeModel.duskWeight


def fog_colour(c):
    """SmokeModel.fogColour (uFog): what the plume top blends into in fog."""
    day = np.array([0.75, 0.68, 0.65], F)
    night = np.array([0.15, 0.22, 0.29], F)
    twi = np.array([0.86, 0.70, 0.68] if c["evening"] else [0.92, 0.84, 0.84], F)
    col = mix(night, day, F(min(max(c["daylight"], 0), 1)))
    return mix(col, twi, F(min(max(c["twilight"], 0), 1)))


def finish(dens, h, c, fogcol, gain):
    """Common tail: alpha from density, colour by light, top blended into the fog colour.
    In fog the top both takes the fog's colour and thins (it dissolves rather than ends)."""
    k = F(c["fog"]) * smoothstep(0.2, 0.85, h)
    # top taper: the ragged fades leave a few % at h = 1; the quad's top edge must be exactly 0
    top = F(1) - smoothstep(0.92, 1.0, h)
    a = np.clip(F(gain) * dens * (F(1) - F(0.45) * k) * top, 0, 1).astype(F)
    col = mix(smoke_colour(c)[None, None, :], np.asarray(fogcol, F)[None, None, :], k[..., None])
    return col * a[..., None], a


# ----------------------------------------------------------------------------- plume
def frag(X, h, t, c, hb):
    """Thin at the chimney, sheared by the wind into a trail, frayed into strands near the top.
    The strands are ridged noise (1 - |2n - 1|) stretched along the flow and pushed around by a
    warp that grows strongly with height; a coarse noise erodes gaps in them. 5 vnoise."""
    snow = c["snow"]
    sw = F(c["swirl"] * (1 - 0.35 * snow))
    wy0 = h * F(1.4) - F(t * 0.1)
    wx = vnoise(X * F(1.4) + F(11.3), wy0, 2.0, 16.0)
    wy = vnoise(X * F(1.4) + F(5.1), wy0 + F(0.5), 2.0, 16.0)
    warp = sw * h * h * F(2.2)                                  # strong only near the top
    # shear: the wind bends the trail more as it rises (h^1.6)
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
    return side * np.clip(strands, 0, 1) * erode * fade


# ----------------------------------------------------------------------------- scene
def tree_mask(H, W, top=0.765, bottom=0.79):
    """Rough stand-in for the near trees that hide the plume's foot on the device."""
    ys = (np.arange(H, dtype=F) + 0.5) / H
    return np.repeat((1 - smoothstep(top, bottom, ys))[:, None], W, 1)


def render(bg, c, t, base_x=0.745, base_y=0.80, base_half=20.0 / 2244):
    """Composite the plume onto bg (GL_ONE, GL_ONE_MINUS_SRC_ALPHA) at the Fuji Forest placement."""
    H, W = bg.shape[:2]
    ph = c["height"] * H
    bx, by = base_x * W, base_y * H
    ys, xs = np.mgrid[0:H, 0:W].astype(F) + F(0.5)
    X = (xs - F(bx)) / F(ph)
    h = (F(by) - ys) / F(ph)
    inside = (h >= 0) & (h <= 1)
    h = np.clip(h, 0, 1)
    dens = np.where(inside, frag(X, h, F(t % 20.0), c, base_half * H / ph), 0).astype(F)
    amount = min(1.0, c["level"] * mix(0.30, 0.45, c["daylight"]))  # SmokeModel NIGHT/DAY_FACTOR
    rgb, a = finish(dens, h, c, fog_colour(c), GAIN * amount)
    m = tree_mask(H, W)
    return np.clip(rgb * m[..., None] + bg * (1 - (a * m)[..., None]), 0, 1)


def selftest():
    """The 20 s loop is seamless, the plume does move, and the quad's top edge (h = 1) is empty."""
    c = conditions(1.0, 0.0, 16.0, 270.0, True, False, 0.8)
    Y, X = np.mgrid[0:1:300j, -1.0:1.0:400j].astype(F)
    d0, d10, d20 = (frag(X, Y, F(t), c, 0.03) for t in (0.0, 10.0, 20.0))
    seam, motion = np.abs(d0 - d20).max(), np.abs(d0 - d10).max()
    X = np.linspace(-1.5, 1.5, 801).astype(F)[None, :]
    h = np.ones_like(X)
    edge = max(float(finish(frag(X, h, F(t), c, 0.03), h, c, (0, 0, 0), GAIN)[1].max())
               for t in np.arange(0.0, 20.0, 0.5))
    print(f"seam {seam:.6f}  motion {motion:.3f}  top edge alpha {edge:.6f}")
    if seam > 1e-3 or motion < 0.05 or edge > 0:
        raise SystemExit("selftest failed")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("screenshot", nargs="?"); ap.add_argument("out", nargs="?")
    ap.add_argument("--selftest", action="store_true"); ap.add_argument("--night", action="store_true")
    ap.add_argument("--sunset", action="store_true"); ap.add_argument("--sunrise", action="store_true")
    ap.add_argument("--part", type=float, default=1.0)
    ap.add_argument("--x", type=float, default=0.745); ap.add_argument("--y", type=float, default=0.80)
    ap.add_argument("--snow", action="store_true"); ap.add_argument("--rain", action="store_true")
    ap.add_argument("--wind", type=float, default=8.0); ap.add_argument("--from", type=float, default=270.0, dest="wind_from")
    ap.add_argument("--fog", type=float, default=0.0); ap.add_argument("--intensity", type=float, default=100.0)
    a = ap.parse_args()
    if a.selftest:
        return selftest()
    if not a.screenshot or not a.out:
        ap.error("give SCREENSHOT and OUT.png, or --selftest")
    bg = np.asarray(Image.open(a.screenshot).convert("RGB")).astype(F) / 255
    c = conditions(0.0 if a.night else 1.0, a.part if a.sunset or a.sunrise else 0.0, a.wind, a.wind_from, a.snow, a.rain, a.fog, a.intensity,
                   evening=not a.sunrise)
    frames = [render(bg, c, t, a.x, a.y) for t in (0.0, 5.0, 10.0)]
    Image.fromarray((np.concatenate(frames, 1) * 255 + 0.5).astype(np.uint8)).save(a.out)


if __name__ == "__main__":
    main()
