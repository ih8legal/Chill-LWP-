package io.github.ih8legal.chillcabin.gl

/**
 * GLSL ES 1.00 sources for the plume, a "wispy trail": thin at the chimney, bent by the wind and
 * frayed into strands near the top. Output is premultiplied alpha. The numpy port is
 * tools/preview/plume_preview.py (frag + finish): change both together.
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

    // uBase: centreU, halfWidthU(base, snow widening included), leanSpanU (signed), aspect (quad width / height)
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
// The app's own light (SceneLight). uHill.w = 0: not available, use uTint and uFog.
uniform sampler2D uSky;
uniform vec4 uHill;
uniform vec4 uSun;
uniform vec3 uAir;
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
float luma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
// Common tail: alpha from density, colour by light, top blended into the haze (in fog the top also
// thins: it dissolves rather than ends). The top taper makes the quad's top edge exactly 0.
vec4 finish(float dens, float h, float gain) {
  vec3 low = uTint;
  vec3 air = uFog;
  float fog = uP.w;
  if (uHill.w > 0.5) {
    // The haze as the app's hills fade into it: sky at the horizon, warmed by the sun.
    vec3 sky = texture2D(uSky, vec2(0.5, 0.96)).rgb * uAir.x;
    air = mix(sky, mix(sky, uSun.rgb, uSun.w), uAir.y);
    air = mix(vec3(luma(air)), air, 0.82);
    // Against bright hills smoke reads as shade: the hills' own colour (near hill towards haze), darker.
    // Against dark ones it reads as light: the haze, brighter.
    // Green is the hills' own colour, not light: over spring to autumn hills the smoke stays grey.
    vec3 shade = mix(uHill.rgb, air, 0.17);
    float green = clamp((shade.g - max(shade.r, shade.b)) * 8.0, 0.0, 1.0);
    shade = mix(vec3(luma(shade)), shade, mix(0.95, 0.25, green)) * 0.9;
    vec3 glow = mix(vec3(luma(air)), air, 0.8) * 1.3 + 0.06;
    float back = mix(luma(uHill.rgb), luma(air), 0.6);
    low = mix(glow, shade, smoothstep(0.3, 0.5, back));
    fog = max(fog, uAir.z);
  }
  float k = fog * smoothstep(0.2, 0.85, h);
  float top = 1.0 - smoothstep(0.92, 1.0, h);
  float a = clamp(gain * uP.x * dens * (1.0 - 0.45 * k) * top, 0.0, 1.0);
  vec3 col = mix(low, air, k);
  return vec4(col * a, a);
}
"""

    /** 5 vnoise per fragment. */
    const val FRAG = HEADER + """
void main() {
  float h = vUv.y;
  float X = (vUv.x - uBase.x) * uBase.w;
  float hb = uBase.y * uBase.w;
  float L = uBase.z * uBase.w;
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
  float strands = mix(1.0, pow(max(r1 * 0.6 + r2 * 0.4, 0.001), 1.8) * 1.9, fray);
  float er = vnoise(vec2(ax + 1.7, ay - uTime * 0.15 + 0.5), 3.0);
  float erode = 1.0 - 0.75 * fray * (1.0 - 0.4 * snow) * (1.0 - smoothstep(0.3, 0.7, er));
  float side = 1.0 - smoothstep(0.0, 1.0, abs(dx) * (1.0 - 0.35 * fray));
  float ht = h + (er - 0.5) * 0.5 * h;
  float fade = smoothstep(0.0, 0.15, h) * (1.0 - smoothstep(0.6, 1.1, ht)) / sqrt(1.0 + 1.2 * h);
  gl_FragColor = finish(side * clamp(strands, 0.0, 1.0) * erode * fade, h, 2.2);
}
"""
}
