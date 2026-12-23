package io.github.ih8legal.chillcabin.gl

/**
 * GLSL ES 1.00 sources for the Christmas star, its light and the nativity. All three draw one quad
 * placed directly in clip space. tools/preview/nativity_preview.py compiles these very strings.
 *
 * STAR and LIGHT are drawn with a screen blend (ONE, ONE_MINUS_SRC_COLOR) and write alpha 0, which
 * leaves the destination alpha alone. SCENE writes premultiplied colour (ONE, ONE_MINUS_SRC_ALPHA).
 */
internal object NativityShaders {
    /** Half-size of the star's quad, in long rays. */
    const val STAR_EXTENT = 1.75f

    /** Half-width of the light's quad and its depth below the ground line, in stable widths. */
    const val LIGHT_HALF = 1.9f
    const val LIGHT_BELOW = 0.8f

    // uQuad: x of the left edge, y of the TOP edge, x of the right edge, y of the BOTTOM edge (clip space).
    // vUv: (0, 0) is the top left corner.
    const val VERT = """
attribute vec2 aPos;
uniform vec4 uQuad;
varying vec2 vUv;
void main() {
  vUv = aPos;
  gl_Position = vec4(mix(uQuad.x, uQuad.z, aPos.x), mix(uQuad.y, uQuad.w, aPos.y), 0.0, 1.0);
}
"""

    private const val HEADER = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
const vec3 PALE = vec3(1.0, 0.95, 0.82);
const vec3 WARM = vec3(1.0, 0.86, 0.60);
// Half a step of 8-bit noise, so the wide faint glows do not band on a dark sky.
float dither() { return (fract(dot(floor(gl_FragCoord.xy), vec2(0.7549, 0.5698))) - 0.5) / 255.0; }
"""

    /** uK: brightness 0..1. The lower ray is longer than the others. */
    const val STAR = HEADER + """
uniform float uK;
float ray(float along, float across, float len) {
  float s = clamp(1.0 - along / len, 0.0, 1.0);
  float q = min(across / (0.030 * max(s, 0.05)), 5.0);
  return pow(max(s, 0.0001), 1.6) * exp(-q * q);
}
void main() {
  vec2 p = (vUv - 0.5) * 2.0 * 1.75;
  vec2 a = abs(p);
  float r = length(p);
  float v = ray(p.y > 0.0 ? a.y * 0.62 : a.y, a.x, 1.0) + ray(a.x, a.y, 0.72);
  float d1 = abs(p.x + p.y) * 0.7071;
  float d2 = abs(p.x - p.y) * 0.7071;
  v += 0.8 * (ray(d1, d2, 0.36) + ray(d2, d1, 0.36));
  float c = min(r / 0.085, 5.0);
  float body = clamp((v + exp(-c * c)) * uK, 0.0, 1.0);
  float edge = 1.0 - smoothstep(1.0, 1.7, r);
  float glow = clamp((0.55 * exp(-r / 0.22) + 0.22 * exp(-r / 0.6)) * uK * edge, 0.0, 1.0);
  vec3 col = 1.0 - (1.0 - glow * PALE) * (1.0 - body * vec3(1.0, 1.0, 0.97));
  gl_FragColor = vec4(max(col + dither() * edge * step(0.004, glow), 0.0), 0.0);
}
"""

    /** uB: strength 0..1. uSpan: distance from the star to the ground in stable widths. */
    const val LIGHT = HEADER + """
uniform float uB;
uniform float uSpan;
void main() {
  float x = (vUv.x - 0.5) * 2.0 * 1.9;
  float y = mix(-uSpan, 0.8, vUv.y);           // 0 = the ground, down is positive
  float t = clamp(1.0 + y / uSpan, 0.0, 1.0);  // 0 at the star, 1 at the ground
  float q = min(abs(x) / (0.03 + 0.87 * pow(max(t, 0.0001), 1.15)), 5.0);
  float beam = exp(-1.7 * q * q) * smoothstep(0.0, 0.05, t) * (1.0 - smoothstep(-0.02, 0.06, y))
    * (0.34 - 0.20 * t + 0.10 * t * t * t * t);
  vec2 h = vec2(x / 0.85, (y + 0.22) / 0.55);
  float halo = 0.55 * exp(-min(dot(h, h), 20.0));
  vec2 g = vec2(x / 0.95, y / 0.10);
  float pool = 0.45 * exp(-min(dot(g, g), 20.0));
  float edge = (1.0 - smoothstep(1.45, 1.9, abs(x))) * (1.0 - smoothstep(0.45, 0.8, y));
  vec3 col = 1.0 - (1.0 - beam * PALE) * (1.0 - halo * WARM) * (1.0 - pool * PALE);
  col *= uB * edge;
  gl_FragColor = vec4(max(col + dither() * step(0.004, col.r), 0.0), 0.0);
}
"""

    /**
     * Reads a hill texture back (RidgeProbe): the alpha between uSpan.x and uSpan.y of its width. Its
     * quad is drawn upside down, so the first row read is the top. The value goes to every
     * channel because the app has writes to alpha switched off at this point. The bias asks for the full-size mip.
     */
    const val PROBE = HEADER + """
uniform sampler2D uTex;
uniform vec2 uSpan;
void main() {
  gl_FragColor = vec4(texture2D(uTex, vec2(mix(uSpan.x, uSpan.y, vUv.x), vUv.y), -8.0).a);
}
"""

    /** uArt: NativityArt channels (r silhouette, g inside, b child). uB: light, uS: silhouette opacity. */
    const val SCENE = HEADER + """
uniform sampler2D uArt;
uniform float uB;
uniform float uS;
void main() {
  vec3 art = texture2D(uArt, vUv).rgb;
  vec2 p = vec2((vUv.x - 0.5) * 1.08, -0.80 + 1.08 * vUv.y);  // NativityArt units
  float inside = art.g * clamp(1.05 * exp(-length(p - vec2(0.0, -0.13)) / 0.36), 0.0, 1.0) * uB;
  vec3 col = vec3(1.0, 0.80, 0.46) * inside;
  float a = inside;
  float s = art.r * uS;
  col = mix(col, vec3(0.030, 0.035, 0.115), s);
  a = mix(a, 1.0, s);
  float child = art.b * uB;
  col = mix(col, vec3(1.0, 0.96, 0.84), child);
  a = mix(a, 1.0, child);
  float n = min(length(p - vec2(-0.02, -0.125)) / 0.075, 5.0);
  col += PALE * 0.55 * exp(-n * n) * uB;
  gl_FragColor = vec4(min(col, 1.0), a);
}
"""
}
