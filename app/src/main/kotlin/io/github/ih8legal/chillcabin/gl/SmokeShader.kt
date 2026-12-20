package io.github.ih8legal.chillcabin.gl

/**
 * GLSL ES 1.00 sources for the plume. Output is premultiplied alpha.
 *
 * TEMPORARY style picker: three fragment programs (A "current", B "billowy", C "wispy trail") share
 * one vertex shader and one header; the user picks one on the device, then the other two go.
 * Ports kept in tools/preview/variants.py (frag_a / frag_b / frag_c + finish): change both together.
 */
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

    /** Lean reach of style C relative to the A/B reach carried in uBase.z. */
    private const val C_LEAN = Uniforms.LEAN_REACH_C / Uniforms.LEAN_REACH

    // uBase: centreU, halfWidthU(base, snow widening included), leanSpanU (signed, A/B reach), aspect (quad width / height)
    // uP: amount, snow (0..1), swirl (Uniforms.swirl), fog (0..1)
    // uTint: smoke colour by light; uFog: fog/sky colour near the plume top (SmokeModel.fogColour)
    private const val HEADER = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
uniform vec4 uBase;
uniform vec4 uP;
uniform vec3 uTint;
uniform vec3 uFog;
// uTime in [0, 20). Seamless wrap: time enters every noise call only as "y - rate * uTime" and that
// noise is periodic in y with per = 20 * rate cells: rate 0.1 -> per 2, 0.15 -> 3, 0.3 -> 6,
// 0.6 -> 12. Keep rate * 20 an integer and pass it as `per` if you change a rate. Any x or rotation
// mixed into the y argument is fine as long as uTime only appears as that term (a constant offset
// added after it is fine too).
uniform float uTime;
// fp16-safe hash: every intermediate stays below ~13 (fract after each step), inputs are lattice
// cells reduced modulo the periods (x modulo 16, y modulo per <= 12). Verified in a float16
// emulation (see task-7 report) for inputs below 16.
float hash(vec2 c) {
  vec2 p = fract(c * vec2(0.7658, 0.2955));
  float s = fract(p.x * 0.75 + p.y * 1.6);
  float t = fract(s * 0.76 + p.x * 0.53 + p.y * 0.87);
  return fract(t * 2.37 + s);
}
// Value noise periodic in y with `per` cells (time wrap) and in x with 16 cells (keeps hash inputs small).
float vnoise(vec2 p, float per) {
  vec2 i = floor(p); vec2 f = fract(p); f = f * f * (3.0 - 2.0 * f);
  float x0 = mod(i.x, 16.0); float x1 = mod(i.x + 1.0, 16.0);
  float y0 = mod(i.y, per); float y1 = mod(i.y + 1.0, per);
  return mix(mix(hash(vec2(x0, y0)), hash(vec2(x1, y0)), f.x),
             mix(hash(vec2(x0, y1)), hash(vec2(x1, y1)), f.x), f.y);
}
// Common tail: alpha from density, colour by light, top blended into the fog colour (in fog the
// top also thins: it dissolves rather than ends). The top taper makes the quad's top edge exactly 0.
vec4 finish(float dens, float h, float gain) {
  float k = uP.w * smoothstep(0.2, 0.85, h);
  float top = 1.0 - smoothstep(0.92, 1.0, h);
  float a = clamp(gain * uP.x * dens * (1.0 - 0.45 * k) * top, 0.0, 1.0);
  vec3 col = mix(uTint, uFog, k);
  return vec4(col * a, a);
}
"""

    /** A "current, fixed": v8 with snow steadier/denser (width comes from uBase.y). 6 vnoise. */
    val FRAG_A = HEADER + """
void main() {
  float h = vUv.y;
  float X = (vUv.x - uBase.x) * uBase.w;   // offset from the chimney, in plume heights
  float hb = uBase.y * uBase.w;            // base half-width, in plume heights
  float L = uBase.z * uBase.w;             // lean reach at the top, in plume heights (signed)
  float snow = uP.y;
  float sw = uP.z * (1.0 - 0.35 * snow) * h;   // swirl grows with height; steadier in snow
  float wy0 = h * 1.6 - uTime * 0.1;
  float wx = vnoise(vec2(X * 1.6 + 11.3, wy0), 2.0);
  float wy = vnoise(vec2(X * 1.6 + 5.1, wy0 + 0.5), 2.0);
  float mv = vnoise(vec2(3.3, h * 1.3 - uTime * 0.1), 2.0);
  vec2 q = vec2(X + (wx - 0.5) * 1.4 * sw, h + (wy - 0.5) * 0.6 * sw);
  float n1 = vnoise(vec2(q.x * 2.5, q.y * 2.5 - uTime * 0.15), 3.0);
  float n2 = vnoise(vec2((q.x * 0.8 + q.y * 0.6) * 8.0 + 3.7, (q.y * 0.8 - q.x * 0.6) * 5.0 - uTime * 0.3), 6.0);
  float n3 = vnoise(vec2((q.x * 0.8 - q.y * 0.6) * 16.0 + 7.1, (q.y * 0.8 + q.x * 0.6) * 10.0 - uTime * 0.6), 12.0);
  float n = n1 * 0.5 + n2 * 0.32 + n3 * 0.18;
  float hw = max(hb * (1.0 + 4.0 * h), 0.0001);
  float centre = L * h * h + ((wx - 0.5) * 4.0 * sw + (mv - 0.5) * 4.0 * h) * hw;
  float d = abs(X - centre + (n2 - 0.5) * sw * hw) / hw;
  float side = 1.0 - smoothstep(0.0, 1.0, d);
  float lo = 0.15 - 0.06 * snow + 0.25 * h;
  float soft = 0.22 - 0.1 * h;
  float dens = smoothstep(0.0, 1.0, (n - lo + soft) / (2.0 * soft));
  float e = n3 * 0.6 + n2 * 0.4;
  dens *= 1.0 - smoothstep(0.1, 0.8, h) * (1.0 - 0.4 * snow) * (1.0 - smoothstep(0.25, 0.75, e));
  float ht = h + (n1 - 0.5) * 0.6 * h;
  float fade = smoothstep(0.0, 0.2, h) * (1.0 - smoothstep(0.35, 1.0, ht)) / sqrt(1.0 + 2.8 * h);
  gl_FragColor = finish(dens * side * fade, h, 0.95);
}
"""

    /** B "billowy": domain-warped 3-octave fbm thresholded into puffs that swell with height. 5 vnoise. */
    val FRAG_B = HEADER + """
void main() {
  float h = vUv.y;
  float X = (vUv.x - uBase.x) * uBase.w;
  float hb = uBase.y * uBase.w;
  float L = uBase.z * uBase.w;
  float snow = uP.y;
  float sw = 0.6 + 0.6 * uP.z * (1.0 - 0.35 * snow);
  float grow = 1.0 + 1.2 * h;                  // puff size multiplier
  float wy0 = h * 1.2 - uTime * 0.1;
  float wx = vnoise(vec2(X * 1.2 + 11.3, wy0), 2.0);
  float wy = vnoise(vec2(X * 1.2 + 5.1, wy0 + 0.5), 2.0);
  float hw = max(hb * (1.0 + 7.5 * h), 0.0001);  // wider than A at the top
  float centre = L * h * h + (wx - 0.5) * 2.2 * sw * h * hw;
  float dx = (X - centre) / hw;                // across the column, in half-widths
  float dn = clamp(dx, -3.0, 3.0);             // noise only: prof = 0 past 1.18 (keeps fp16 inputs small)
  float px = dn * 1.1 / sqrt(grow) + (wx - 0.5) * 1.2 * sw;
  float py = h * 7.0 / grow + (wy - 0.5) * 1.2 * sw;
  float n1 = vnoise(vec2(px + 2.1, py - uTime * 0.15), 3.0);
  float n2 = vnoise(vec2((px * 0.8 + py * 0.6) * 2.1 + 6.3, (py * 0.8 - px * 0.6) * 2.1 - uTime * 0.3), 6.0);
  float n3 = vnoise(vec2((px * 0.8 - py * 0.6) * 4.3 + 9.7, (py * 0.8 + px * 0.6) * 4.3 - uTime * 0.6), 12.0);
  float n = n1 * 0.55 + n2 * 0.3 + n3 * 0.15;
  float prof = 1.0 - smoothstep(0.15, 1.0, abs(dx) * (0.85 + 0.5 * (1.0 - n1)));
  float v = n * 1.5 + prof * 0.45;
  float lo = 0.98 - 0.08 * snow + 0.10 * h;
  float wdt = 0.10 + 0.20 * h;
  float dens = smoothstep(0.0, 1.0, (v - lo + wdt) / (2.0 * wdt)) * prof;
  dens *= 0.6 + 0.8 * n2;                      // darker cores: cheap rolling look
  float ht = h + (n1 - 0.5) * 0.5 * h;
  float fade = smoothstep(0.0, 0.12, h) * (1.0 - smoothstep(0.45, 1.0, ht)) / sqrt(1.0 + 2.5 * h);
  gl_FragColor = finish(dens * fade, h, 0.75);
}
"""

    /** C "wispy trail": thin, sheared by the wind, frayed into ridged strands near the top. 5 vnoise. */
    val FRAG_C = HEADER + """
void main() {
  float h = vUv.y;
  float X = (vUv.x - uBase.x) * uBase.w;
  float hb = uBase.y * uBase.w;
  float L = uBase.z * uBase.w * $C_LEAN;
  float snow = uP.y;
  float sw = uP.z * (1.0 - 0.35 * snow);
  float wy0 = h * 1.4 - uTime * 0.1;
  float wx = vnoise(vec2(X * 1.4 + 11.3, wy0), 2.0);
  float wy = vnoise(vec2(X * 1.4 + 5.1, wy0 + 0.5), 2.0);
  float warp = sw * h * h * 2.2;               // strong only near the top
  float centre = L * pow(max(h, 0.001), 1.6) + (wx - 0.5) * 0.18 * sw * h;
  float hw = max(hb * 0.8 * (1.0 + 5.5 * h), 0.0001);
  float dx = (X - centre) / hw;
  float dn = clamp(dx, -3.0, 3.0);             // noise only: side = 0 past 1.54
  float ax = dn * 0.9 + (wx - 0.5) * 3.0 * warp;
  float ay = h * 2.0 + (wy - 0.5) * 1.5 * warp;
  float s1 = vnoise(vec2(ax * 1.6 + 4.4, ay * 1.5 - uTime * 0.15), 3.0);
  float s2 = vnoise(vec2(ax * 3.4 + 8.8, ay * 3.0 - uTime * 0.3), 6.0);
  float r1 = 1.0 - abs(2.0 * s1 - 1.0);
  float r2 = 1.0 - abs(2.0 * s2 - 1.0);
  float fray = smoothstep(0.15, 0.75, h);      // 0 at the chimney, 1 at the top
  float strands = mix(1.0, pow(max(r1 * 0.6 + r2 * 0.4, 0.001), 2.2) * 1.6, fray);
  float er = vnoise(vec2(ax + 1.7, ay - uTime * 0.15 + 0.5), 3.0);
  float erode = 1.0 - fray * (1.0 - 0.4 * snow) * (1.0 - smoothstep(0.3, 0.7, er));
  float side = 1.0 - smoothstep(0.0, 1.0, abs(dx) * (1.0 - 0.35 * fray));
  float ht = h + (er - 0.5) * 0.5 * h;
  float fade = smoothstep(0.0, 0.15, h) * (1.0 - smoothstep(0.4, 1.0, ht)) / sqrt(1.0 + 2.5 * h);
  gl_FragColor = finish(side * clamp(strands, 0.0, 1.0) * erode * fade, h, 0.85);
}
"""

    /** Fragment sources by style index (0 = A, 1 = B, 2 = C). TEMPORARY style picker. */
    val FRAGS = arrayOf(FRAG_A, FRAG_B, FRAG_C)
}
