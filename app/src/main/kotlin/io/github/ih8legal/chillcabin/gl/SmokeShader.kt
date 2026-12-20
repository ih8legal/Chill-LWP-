package io.github.ih8legal.chillcabin.gl

/** GLSL ES 1.00 sources for the plume. Output is premultiplied alpha. */
internal object SmokeShader {
    const val VERT = """
attribute vec2 aPos;
uniform mat4 uMvp;
uniform vec4 uRect;
varying vec2 vUv;
void main() {
  float h = vUv.y;
  float sx = vUv.x * uBase.w;        // noise space in plume heights
  float sw = uP.z * h;               // swirl grows with height
  // slow, large warp field: bends the column and turns the wisps
  float wy0 = h * 1.6 - uTime * 0.1;
  float wx = vnoise(vec2(sx * 1.6 + 11.3, wy0), 2.0);
  float wy = vnoise(vec2(sx * 1.6 + 5.1, wy0 + 0.5), 2.0);
  // meander: one slow sideways wave along the whole column, there even in calm air (rate 0.1 -> per 2)
  float mv = vnoise(vec2(3.3, h * 1.3 - uTime * 0.1), 2.0);
  vec2 q = vec2(sx + (wx - 0.5) * 1.4 * sw, h + (wy - 0.5) * 0.6 * sw);
  // octaves 2 and 3 on rotated lattices (no axis-aligned seams), stretched along the rise (wisps)
  float n1 = vnoise(vec2(q.x * 2.5, q.y * 2.5 - uTime * 0.15), 3.0);
  float n2 = vnoise(vec2((q.x * 0.8 + q.y * 0.6) * 8.0 + 3.7, (q.y * 0.8 - q.x * 0.6) * 5.0 - uTime * 0.3), 6.0);
  float n3 = vnoise(vec2((q.x * 0.8 - q.y * 0.6) * 16.0 + 7.1, (q.y * 0.8 + q.x * 0.6) * 10.0 - uTime * 0.6), 12.0);
  float n = n1 * 0.5 + n2 * 0.32 + n3 * 0.18;
  float hw = uBase.y * (1.0 + ${Uniforms.TOP_WIDEN - 1f} * h);
  float centre = uBase.x + uBase.z * h * h
      + ((wx - 0.5) * ${Uniforms.SWAY * 2f} * sw + (mv - 0.5) * ${Uniforms.MEANDER * 2f} * h) * hw;
  float d = abs(vUv.x - centre + (n2 - 0.5) * sw * hw) / max(hw, 0.0001);
  float side = 1.0 - smoothstep(0.0, 1.0, d);
  // density threshold rises with height, so the column thins into curls
  float lo = 0.15 + 0.25 * h;
  float soft = 0.22 - 0.1 * h;
  float dens = smoothstep(0.0, 1.0, (n - lo + soft) / (2.0 * soft));
  // erosion: the fine octaves eat soft holes that grow with height, so the top tears into wisps
  float e = n3 * 0.6 + n2 * 0.4;
  dens *= 1.0 - smoothstep(0.1, 0.8, h) * (1.0 - smoothstep(0.25, 0.75, e));
  // ragged top: the fade-out height is pushed up and down by the coarse octave
  float ht = h + (n1 - 0.5) * 0.6 * h;
  float fade = smoothstep(0.0, 0.2, h) * (1.0 - smoothstep(0.35, 1.0, ht));
  // thins as it spreads: alpha falls as the column widens
  fade /= sqrt(1.0 + ${(Uniforms.TOP_WIDEN - 1f) * 0.7f} * h);
  float a = clamp(uP.x * (0.7 + 0.7 * uP.y) * fade * side * dens, 0.0, 1.0);
  vec3 col = mix(uTint, vec3(0.78, 0.80, 0.83), uP.w * smoothstep(0.3, 1.0, h));
  gl_FragColor = vec4(col * a, a);
}
"""
}
