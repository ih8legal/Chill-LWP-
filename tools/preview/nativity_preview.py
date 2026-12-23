#!/usr/bin/env python3
"""
Offline preview of the Christmas star and nativity. It compiles the shaders and draws the artwork
straight out of the Kotlin sources (NativityShaders.kt, NativityArt.kt), so there is no port to keep
in step. Needs: pip install moderngl cairocffi numpy pillow, and any OpenGL driver (Mesa is fine).

  python3 tools/preview/nativity_preview.py SCREENSHOT OUT.png [--x 0..1] [--y 0..1] [--star-y 0..1]
                                            [--size 0..1] [--star 0..1] [--light 0..1]

SCREENSHOT is a night screenshot. --x, --y: where the stable's foot stands, as screen fractions;
--size: the stable's width as a fraction of the screen width. On the device the star is drawn behind
the mountains and the app's own trees; here it is drawn over the picture.
"""
import argparse
import os
import re

import cairocffi as cairo
import moderngl
import numpy as np
from PIL import Image

SRC = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                   "../../app/src/main/kotlin/io/github/ih8legal/chillcabin/gl")
HALF, TOP = 0.54, -0.80


def shaders():
    s = open(os.path.join(SRC, "NativityShaders.kt")).read()
    raw = dict(re.findall(r'const val (\w+) = (?:HEADER \+ )?"""(.*?)"""', s, re.S))
    return {k: raw[k] if k == "VERT" else raw["HEADER"] + raw[k] for k in ("VERT", "STAR", "LIGHT", "SCENE", "PROBE")}


def art(px):
    """The artwork at px x px: r silhouette, g inside, b child (as NativityRenderer.artBitmap)."""
    src = open(os.path.join(SRC, "NativityArt.kt")).read()
    out = np.zeros((px, px, 3), np.uint8)
    block = src[src.index("val SHAPES"):src.index("/** One parsed")]
    for ch, stroke, body in re.findall(r"Shape\(\s*Channel\.(\w+),\s*([.\d]+)f,\s*((?:\"[^\"]*\"[\s+]*)+)", block):
        d = "".join(re.findall(r'"([^"]*)"', body)).split()
        sf = cairo.ImageSurface(cairo.FORMAT_A8, px, px); c = cairo.Context(sf)
        k = px / (2 * HALF); c.scale(k, k); c.translate(HALF, -TOP)
        c.set_line_cap(cairo.LINE_CAP_ROUND); c.set_line_join(cairo.LINE_JOIN_ROUND)
        i = 0
        while i < len(d):
            op = d[i]; n = {"M": 2, "L": 2, "C": 6, "Z": 0, "O": 4}[op]; v = [float(x) for x in d[i + 1:i + 1 + n]]; i += n + 1
            if op == "M": c.move_to(*v)
            elif op == "L": c.line_to(*v)
            elif op == "C": c.curve_to(*v)
            elif op == "Z": c.close_path()
            else:
                c.save(); c.translate(v[0], v[1]); c.scale(v[2], v[3]); c.new_sub_path(); c.arc(0, 0, 1, 0, 6.2832); c.close_path(); c.restore()
        c.set_source_rgba(1, 1, 1, 1)
        if float(stroke) > 0: c.set_line_width(float(stroke)); c.stroke()
        else: c.fill()
        a = np.frombuffer(sf.get_data(), np.uint8).reshape(px, sf.get_stride())[:, :px].astype(int)
        k = ["SILHOUETTE", "INSIDE", "CHILD"].index(ch)
        out[..., k] = np.minimum(255, out[..., k] + a)
    return out


class Preview:
    def __init__(self):
        self.gl = moderngl.create_standalone_context(backend="egl")
        self.src = shaders()
        self.vbo = self.gl.buffer(np.array([0, 0, 1, 0, 0, 1, 1, 1], "f4").tobytes())

    def program(self, name):
        p = self.gl.program(vertex_shader="#version 100\n" + self.src["VERT"], fragment_shader="#version 100\n" + self.src[name])
        return p, self.gl.vertex_array(p, [(self.vbo, "2f", "aPos")])

    def render(self, img, x, y, star_y, size, star, light):
        W, H = img.size
        tex = self.gl.texture((W, H), 4); fbo = self.gl.framebuffer([tex])
        rgba = np.dstack([np.asarray(img.convert("RGB")), np.full((H, W), 255, np.uint8)])
        tex.write(rgba[::-1].tobytes()); fbo.use(); self.gl.viewport = (0, 0, W, H)
        self.gl.enable(moderngl.BLEND)
        w = size * W; px, gy, sy = x * W, y * H, star_y * H

        def quad(x0, y0, x1, y1): return (2 * x0 / W - 1, 1 - 2 * y0 / H, 2 * x1 / W - 1, 1 - 2 * y1 / H)
        if star > 0:
            p, vao = self.program("STAR"); r = (80 + 130 * star) / 1008 * W * 1.75
            p["uQuad"] = quad(px - r, sy - r, px + r, sy + r); p["uK"] = star
            self.gl.blend_func = moderngl.ONE, moderngl.ONE_MINUS_SRC_COLOR; vao.render(moderngl.TRIANGLE_STRIP)
        if light > 0 and w >= 4 and gy > sy:
            p, vao = self.program("LIGHT")
            p["uQuad"] = quad(px - 1.9 * w, sy, px + 1.9 * w, gy + 0.8 * w); p["uB"] = light; p["uSpan"] = (gy - sy) / w
            self.gl.blend_func = moderngl.ONE, moderngl.ONE_MINUS_SRC_COLOR; vao.render(moderngl.TRIANGLE_STRIP)
            n = max(8, round(2 * HALF * w)); a = art(n)
            t = self.gl.texture((n, n), 3, a.tobytes(), alignment=1); t.filter = moderngl.LINEAR, moderngl.LINEAR
            t.repeat_x = t.repeat_y = False; t.use(0)
            p, vao = self.program("SCENE"); x0, y0 = round(px - n / 2), round(gy + TOP * w)
            p["uQuad"] = quad(x0, y0, x0 + n, y0 + n); p["uB"] = light; p["uS"] = min(1.0, 1.6 * light)
            self.gl.blend_func = moderngl.ONE, moderngl.ONE_MINUS_SRC_ALPHA; vao.render(moderngl.TRIANGLE_STRIP)
        out = np.frombuffer(fbo.read(components=3, alignment=1), np.uint8).reshape(H, W, 3)[::-1]
        return Image.fromarray(out.copy())


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("screenshot"); ap.add_argument("out")
    for n, d in (("x", .233), ("y", .596), ("star-y", .292), ("size", .03), ("star", 1), ("light", 1)):
        ap.add_argument("--" + n, type=float, default=d)
    a = ap.parse_args()
    Preview().render(Image.open(a.screenshot), a.x, a.y, a.star_y, a.size, a.star, a.light).save(a.out)


if __name__ == "__main__":
    main()
