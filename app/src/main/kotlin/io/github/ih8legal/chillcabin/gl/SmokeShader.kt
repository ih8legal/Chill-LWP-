package io.github.ih8legal.chillcabin.gl

/** GLSL ES 1.00 sources for the plume. Output is premultiplied alpha. */
internal object SmokeShader {
    const val VERT = """
attribute vec2 aPos;
uniform mat4 uMvp;
uniform vec4 uRect;
varying vec2 vUv;
void main() {
  vUv = aPos;
  gl_Position = uMvp * vec4(uRect.xy + aPos * uRect.zw, 0.0, 1.0);
}
"""

    // uBase: centreU, halfWidthU(base), leanSpanU (signed), unused
    // uP: amount, thickness, turbulence, fogBlend
    const val FRAG = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
uniform vec4 uBase;
uniform vec4 uP;
uniform vec3 uTint;
// uTime in [0, 20): scroll 0.35/s = 7 octave-1 cells (14 octave-2 cells) per period, and noise is periodic in y with those cell counts (7 / 14), so the CPU-side wrap is seamless
uniform float uTime;
// fp16-safe hash: every intermediate stays below ~4 (fract after each step), inputs are lattice
// cells with y already reduced modulo the period. Verified in a float16 emulation (see task-7 report).
float hash(vec2 c) {
  vec2 p = fract(c * vec2(0.7658, 0.2955));
  float s = fract(p.x * 0.75 + p.y * 1.6);
  float t = fract(s * 0.76 + p.x * 0.53 + p.y * 0.87);
  return fract(t * 2.37 + s);
}
// Value noise periodic in y with `per` cells, so the CPU time wrap is seamless.
float vnoise(vec2 p, float per) {
  vec2 i = floor(p); vec2 f = fract(p); f = f * f * (3.0 - 2.0 * f);
  float y0 = mod(i.y, per); float y1 = mod(i.y + 1.0, per);
  return mix(mix(hash(vec2(i.x, y0)), hash(vec2(i.x + 1.0, y0)), f.x),
             mix(hash(vec2(i.x, y1)), hash(vec2(i.x + 1.0, y1)), f.x), f.y);
}
void main() {
  vUv = aPos;
  gl_Position = uMvp * vec4(uRect.xy + aPos * uRect.zw, 0.0, 1.0);
}
"""

    // uBase: centreU, halfWidthU(base), leanSpanU (signed), unused
    // uP: amount, thickness, turbulence, fogBlend
    const val FRAG = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
uniform vec4 uBase;
uniform vec4 uP;
uniform vec3 uTint;
// uTime in [0, 20): scroll 0.35/s = 7 octave-1 cells (14 octave-2 cells) per period, and noise is periodic in y with those cell counts (7 / 14), so the CPU-side wrap is seamless
uniform float uTime;
// fp16-safe hash (no sin, bounded inputs: cell coords stay within about +-30)
float hash(vec2 p) {
  vec3 p3 = fract(vec3(p.xyx) * 0.1031);
  p3 += dot(p3, p3.yzx + 19.19);
  return fract((p3.x + p3.y) * p3.z);
}
float vnoise(vec2 p) {
  vec2 i = floor(p); vec2 f = fract(p); f = f * f * (3.0 - 2.0 * f);
  return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x),
             mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}
void main() {
  float h = vUv.y;
  vec2 q = vec2(vUv.x * 6.0, h * 5.0 - uTime * 0.35);
  float n1 = vnoise(q, 7.0);
  float n2 = vnoise(q * 2.0 + vec2(3.7, 0.0), 14.0);
  float n = n1 * 0.65 + n2 * 0.35;
  float centre = uBase.x + uBase.z * h * h + (n - 0.5) * uP.z * ${Uniforms.WOBBLE * 2f} * h;
  float hw = uBase.y * (1.0 + ${Uniforms.TOP_WIDEN - 1f} * h);
  float d = abs(vUv.x - centre) / max(hw, 0.0001);
  float side = 1.0 - smoothstep(0.35, 1.0, d);
  float fade = smoothstep(0.0, 0.08, h) * (1.0 - smoothstep(0.35, 1.0, h));
  float dens = mix(0.55, 1.0, n) * (0.6 + 0.8 * uP.y);
  float a = clamp(uP.x * fade * side * dens, 0.0, 1.0);
  vec3 col = mix(uTint, vec3(0.78, 0.80, 0.83), uP.w * smoothstep(0.3, 1.0, h));
  gl_FragColor = vec4(col * a, a);
}
"""
}
