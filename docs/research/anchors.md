# Anchors for Chill Live Wallpaper 1.2.7.6 (versionCode 10200710)

Research for the Chill Cabin module (Task 2). Every statement here is **read
from code**: disassembly of `base.apk` `classes.dex` via androguard
`get_instructions()`, plus `resources.arsc` and the binary layouts. Nothing has
been observed running on a device. Where code alone cannot settle a point, it
says so and gives a fallback.

Obfuscated names (`vb0`, `dk0`, ...) appear only so a reviewer can find the
code again in 1.2.7.6. **Module code must never use them.** It resolves every
target with the DexKit queries below and reads resource ids by name with
`Resources.getIdentifier` (resource names are not obfuscated).

## How to reproduce

All tools live in `tools/research/` and run with `python3 -I`, paths as
arguments, never from inside the extracted APK directory.

```sh
python3 -I tools/research/index_apk.py build <base.apk> /tmp/ix.pkl     # ~5 s
python3 -I tools/research/res_ids.py <resources.arsc> /tmp/res.tsv
python3 -I tools/research/verify_anchors.py /tmp/ix.pkl /tmp/res.tsv     # uniqueness proof, exit 0 = all unique
python3 -I tools/research/index_apk.py masm /tmp/ix.pkl /tmp/res.tsv 'Lvb0;' X   # annotated disassembly
python3 -I tools/research/prefs_keys.py /tmp/ix.pkl /tmp/res.tsv '.*' 'cloud|wind'  # pref reads/writes with keys
python3 -I tools/research/axml_dump.py /tmp/res.tsv <res/layout/effects_layout.xml>
python3 -I tools/research/style_dump.py <resources.arsc> /tmp/res.tsv Widget.Chill.Slider
python3 -I tools/research/jumps_to.py /tmp/ix.pkl 'Lvb0;' X 57b         # who branches to an offset
```

`verify_anchors.py` mirrors each DexKit query below over the whole APK. It
looks resource ids up by name, just as the module will. String matching is
checked both as Equals and as Contains. Number matching counts only
`const*` literals, not `fill-array-data` payloads. Result for 1.2.7.6:
**25 queries, all unique** (`RESULT: ALL REQUIRED QUERIES UNIQUE`).

## Corrections to the leads in the design spec

| Lead | What the bytecode says |
|---|---|
| The landscape class references `R.drawable.tree_christmas` (0x7f0806a4 region) | `tree_christmas` is `0x7f080364`. It is referenced only by the **renderer** (`vb0.Y()`, the tree sprite atlas), and only inside a `fill-array-data` payload, which DexKit `usingNumbers` cannot see. The landscape class (`dk0`) has the December `Calendar.get(MONTH)==11` check and the `nextInt(7)` sprite pick in its setup method, but it references no tree drawable. |
| The landscape class "draws layers" | It does not draw the loop. The per-layer loop is **inlined into a renderer method** (`vb0.X()`). The landscape class exposes two small hookable methods: `layerBind(i, …)`, called once per layer, and `layerDraw(x, y, mvpLoc)`, which draws one tile. Trees are drawn inline in the same loop, with no method boundary of their own. |
| Pref keys are plain strings in the dex | Most are **string resources** read with `getString(R.string.x)`. Their values (the actual key names) are in `res/values/strings`. Only a few keys are literals (`isDay`, `night`, `cloudLow`, `hourly_temp_<n>`, …). |
| `temp_c` vs `temperature_Key` | `temp_c` is a JSON field of the weatherapi.com response, not a pref. `temperature_Key` is a float colour-tuning value (default 30.0, read next to `tint_key` and `moon_glow_key`), **not** outdoor temperature. Outdoor temperature is `temperatureKeyText`, a String holding °C. |
| `isRaining` | It is written as `!isSnowing`: whether precipitation is rain-type rather than snow. It does **not** mean "it is raining now". Use the weather code or the precipitation amount instead. |
| Scene ids 0/10 Fuji | 0 = Mount Fuji **Forest**, 10 = Mount Fuji **Lake**, 3 = Monoliths, 6 = Sky, 9 = Aurora Shallows. Id 7 has no title in 1.2.7.6. |

---

## Changes in 2.1.2 (versionCode 20100201)

Checked with the same tools, and by running the app's own renderer on a desktop with the module hooked
in (its dex converted to a jar, small stand-ins for the Android classes, Mesa for GLES). All queries
below are still unique in both versions; the sections that follow describe 1.2.7.6 unless they say
otherwise. Names: renderer `rc0`, landscape `il0`, scene state `ta1`.

- **Layer loop.** The body moved from the renderer into the landscape (`il0.n`), called once per layer.
  Tiles are drawn by a new method `layerTiles(float x, float y, float width, int mvpLoc)` (`il0.p`), which
  calls `layerDraw` only for tiles that are on screen. There is no 4th `layerDraw` any more: an upright
  phone sees one or two, and the number changes while swiping. Hook `layerTiles` instead. It is also the
  safer hook: `layerDraw` is 32 code units long, short enough for ART to inline into it.
- **The matrix read back afterwards** is that of the last *visible* tile. Its x is not known from the
  calls, but any copy will do, since the hill repeats every `width`.
- **Position.** Tile widths, `N0` and the near hill's height are computed as before, so the placements
  hold. Ridges of the farther hills moved by about 1 % of the height.
- **Light.** The mountain and tree shaders fade into a haze (`u_FogDensity`: about 0.1 clear, 0.13
  overcast, more in fog, scaled by the new haze slider `haze_intensity_key`) whose colour is the sky
  gradient at v = 0.96, warmed by `u_SunColor` and `u_SunHazeWeight`. Sunrise and sunset have selectable
  palettes (`sunrise_palette_key`, `sunset_palette_key`). Fixed smoke colours cannot follow that, so the
  plume reads those uniforms and samples the gradient (bound to unit 1) at the draw point: `SceneLight`.
- **Wind** (`ta1.E`). `windStrengthKey` is now a Float 0..1 (an Int from an older version counts as
  |n|/65), with a direction in degrees in `windDirectionKey` (Int, default 0). Live mode:
  min(`wind_kph`, 50)/50 and `wind_degree`. The horizontal part is **sin**(degrees), it was cos; measured
  on the running renderer, 90 moves clouds and rain to the right, 270 to the left. The module keeps the
  old rules (section 5) for versions without `layerTiles`.
- **Unchanged:** all preference keys the module reads, the twilight windows, the Contrails row and the
  slider that the Effects rows are made of.

---

## 1. `renderer` (REQUIRED)

**What:** the only class implementing `android.opengl.GLSurfaceView$Renderer`
(1.2.7.6: `vb0`). It extends an R8-merged utility base class (`pg0`) that is
irrelevant to us.

**Anchor:** implements `GLSurfaceView$Renderer` **and** uses the string
`"uPumpkinTex"` (a `glGetUniformLocation` name in `onSurfaceChanged`).
Secondary anchor: it also uses `"shaders/north_star/north_star.vert"`.

```kotlin
val renderer = bridge.findClass {
    matcher {
        interfaces { add("android.opengl.GLSurfaceView\$Renderer") }
        usingStrings("uPumpkinTex")
    }
}.single()
// Callbacks are framework interface methods; their names are not obfuscated:
// onSurfaceCreated(GL10, EGLConfig), onSurfaceChanged(GL10, int, int), onDrawFrame(GL10)
```

**Uniqueness:** exactly one class implements `Renderer`, and exactly one class
uses `"uPumpkinTex"` under both Equals and Contains. Both are `vb0`. Each of
the three callbacks resolves to exactly one method.

**Notes:**
- **Do not use the `GL10` argument.** The wallpaper engine's own GL thread
  (`j5.run`) calls the callbacks directly, passing a local that is not a real
  `GL10`, probably `null`. Use `GLES20` statics.
- `onSurfaceCreated` runs for every new EGL context. Create the smoke
  program there, per renderer instance.
- **Several renderers at once (read from code):**
  - Each scene-state object (`u71`) constructs its own renderer in its
    constructor.
  - Scene-state objects are built by:
    - `MainActivity.onCreate` / `onResume`: the in-app preview. It runs a
      `GLSurfaceView` with its own GL thread and context (`MainActivity.u()`
      calls `setRenderer`).
    - The wallpaper `Engine` (`ht0`), in `onCreate` and again
      **conditionally in `onSurfaceChanged`**. That conditional rebuild
      replaces the renderer instance during the engine's life.
  - `MyWallpaperService.onCreateEngine` returns a new engine each time. The
    engine runs its own EGL context on its own thread (`ht0.e0` Thread,
    `b0`/`c0`/`d0` EGL objects).
  - So: the home screen, a separate lock-screen engine (if the system
    creates one), the system preview, and the in-app preview each get their
    own renderer, GL thread and EGL context.
  - Whether Android creates a separate lock-screen engine is up to the OS.
    Code cannot tell. The fallback is to key all smoke state by renderer
    instance (`WeakHashMap<Any, State>`) and never share GL objects.
- The service has no `android:process`, so all renderers share one process.
- **Frame structure (read from code):** `onDrawFrame`
  1. binds an off-screen FBO (`vb0.T`, type `fh`);
  2. calls the scene method (`vb0.c0`), which near its end calls the
     landscape loop (`vb0.X`);
  3. then runs post passes to the screen.

  The smoke is therefore drawn into the off-screen FBO, the same target as
  the mountains. Do not bind a framebuffer or change the viewport.
- `X()` returns at once when `renderer.g0 == 6` (Sky scene) or while the scene
  manager's transition flag (`u71.f2`) is set.

## 2. `landscapeDraw`: the layer loop and where to insert the plume (REQUIRED)

### 2a. Landscape class and its setup method

**What:** the class that owns the mountain layers (1.2.7.6: `dk0`).
`setup(int sceneId, long seed)` (`dk0.b0(IJ)V`) does the following:
- deletes and rebuilds per-layer textures and VBOs;
- sets the layer count;
- builds the tree meshes, including the December `tree_christmas` swap.

It runs on the GL thread. Callers: `vb0.onSurfaceChanged`, `u71.w()` (scene
change, run from the frame) and `u71.y()`.

**Anchor (primary):** a `(int, long) → void` method using the literals of
`R.drawable.fuji_spring` and `R.drawable.celestial_haven0` (direct `const`
instructions in `b0`).

```kotlin
val fujiSpring = res.getIdentifier("fuji_spring", "drawable", PKG)
val haven0     = res.getIdentifier("celestial_haven0", "drawable", PKG)
val setup = bridge.findMethod {
    matcher {
        returnType = "void"
        paramTypes("int", "long")
        usingNumbers(fujiSpring, haven0)
    }
}.single()
val landscapeClass = setup.declaredClassName
```

**Anchor (resource-free alternative, also unique):** `(int, long) → void`
that invokes `java.util.Calendar.getInstance()`,
`GLES20.glGenBuffers(int,int[],int)` and
`GLES20.glDeleteBuffers(int,int[],int)`. Use it if `Resources` are not
available when DexKit runs.

**Uniqueness:** each of the following matches exactly one method, `dk0.b0`:
- the primary query;
- the primary query without the param filter;
- the resource-free alternative.

### 2b. `layerBind`: one call per layer, carrying the layer index (REQUIRED)

**Signature:** `layerBind(int layer, int posAttr, int texAttr, int idxAttr)`
→ void (1.2.7.6: `dk0.W(IIII)V`). It does the following, in order:
1. `glBindBuffer(GL_ARRAY_BUFFER, vbo[layer])`;
2. three `glVertexAttribPointer(..., int offset)` calls plus
   `glEnableVertexAttribArray`;
3. `glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo[layer])`.

```kotlin
val layerBind = bridge.findMethod {
    searchInClass(listOf(landscapeClassData))
    matcher {
        returnType = "void"
        paramTypes("int", "int", "int", "int")
        invokes {
            add { declaredClass = "android.opengl.GLES20"; name = "glBindBuffer" }
            add { declaredClass = "android.opengl.GLES20"; name = "glVertexAttribPointer"
                  paramTypes("int", "int", "int", "boolean", "int", "int") }
        }
    }
}.single()
```

**Uniqueness:** unique within the class, and also unique across the whole
APK. Its only caller is the renderer's layer loop (`vb0.X`), checked by the
verifier.

### 2c. `layerDraw`: one tile of a layer (REQUIRED)

**Signature:** `layerDraw(float x, float y, int mvpLocation)` → void
(1.2.7.6: `dk0.Z(FFI)V`). It does the following:
1. `T = identity; translateM(T, x, y, 0)`;
2. `U = S × T`, where `S` is the landscape projection matrix;
3. `glUniformMatrix4fv(mvpLocation, 1, false, U, 0)`;
4. `glDrawElements(GL_TRIANGLES, 6, GL_UNSIGNED_SHORT, 0)`.

```kotlin
val layerDraw = bridge.findMethod {
    searchInClass(listOf(landscapeClassData))
    matcher {
        returnType = "void"
        paramTypes("float", "float", "int")
        invokes {
            add { declaredClass = "android.opengl.GLES20"; name = "glDrawElements"
                  paramTypes("int", "int", "int", "int") }
            add { declaredClass = "android.opengl.Matrix"; name = "translateM" }
        }
    }
}.single()
```

**Uniqueness:** unique within the class and across the APK. Its only caller is
`vb0.X`.

### 2d. The loop, read from `vb0.X()` bytecode

```
for (i = 0; i < landscape.H /*layer count*/; i++) {           // 0 = farthest, H-1 = nearest
    if (i == yi1.X) yi1.W();                                    // another element drawn "before layer X" (app's own precedent)
    s = sceneState.l1 * (renderer.k0 ? 2f : 1f);                // horizontal scroll, see §3
    if (landscape.G /*Fuji Lake*/ && i > 1) { …skip… }
    glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA);   // premultiplied
    glDisable(GL_DEPTH_TEST); glDepthMask(false);
    if (landscape.F /*tree scenes 0,1,2,10*/) {
        glUseProgram(landscape.<int field W>);                  // mountain program
        …uniforms; textures on units 1,2,3 (season crossfade)…; active unit = GL_TEXTURE3
        x = O0[i] + s * (i == 0 ? 0.15f : 0.25f + 0.1f * i) - N0;   // parallax
        y = (1 - Q[i]) * J;
        layerBind(i, l0, m0, n0);
        if (i > 0) {
            x = x mod O[i]; if (x > 0) x -= O[i];               // O[i] = tile width
            glActiveTexture(GL_TEXTURE0); glBindTexture(L[i]); glUniform1i(p0, 0);
            layerDraw(x - w, y, loc); layerDraw(x, y, loc); layerDraw(x + w, y, loc); layerDraw(x + 2w, y, loc);
            if (trees != null) for (j = -1..2) if (treeIndexCount[i] != 0) {   // TREES OF LAYER i, inlined
                glUseProgram(trees.program); …textures on units 4,5…; glDrawElements(…);
                disable tree attribs; glBindBuffer(ARRAY,0); glBindBuffer(ELEMENT,0);
            }
        } else layerDraw(x, y, loc);                            // layer 0: one tile
    } else {                                                     // Dunes 4, Celestial Haven 5, Chill Hills 8
        glUseProgram(landscape.<int field V>); …
        layerBind(i, X, Y, Z); layerDraw ×4 (or ×1 for Haven layer 2); …
    }
    cleanup: glBindBuffer(…,0), disable the three layer attribs, glDepthMask(true)
    clouds.drawBetween(i, i + 1);                                // dm.Y(F,F): cloud/fog slice between layers
}
```

**Which layers carry trees (from `dk0.b0`):**
- Trees exist only when `F` is true, that is for scene ∈ {0, 1, 2, 10}.
- Trees are never on layer 0.
- Jagged (2) skips layer 1.
- Per-row count is `(5-i)*20 + 3i`, doubled for scene 10.

| Scene id | Name | Layers `H` | Tree layers | **Nearest tree layer** |
|---|---|---|---|---|
| 0 | Mount Fuji (Forest) | 5 | 1,2,3,4 | **4** |
| 1 | High Peaks | 5 | 1,2,3,4 | **4** |
| 2 | Jagged Mountains | 5 | 2,3,4 | **4** |
| 10 | Mount Fuji (Lake) | 2 | 1 | **1** |
| 3 | Monoliths | 0 (not via `dk0`) | none | — |
| 4 | Dunes | 6 | none | — |
| 5 | Celestial Haven | 5 | none | — |
| 6 | Sky | (X returns early) | none | — |
| 8 | Chill Hills | 9 | none from code; painted art unknown | — |
| 9 | Aurora Shallows | 0 | none | — |

So the nearest tree layer is always `H - 1` for tree scenes. Trees cannot be
switched off: the tree-amount slider runs from 20 to 100. Chill Hills'
`chill_hill0..8` bitmaps might have painted trees, but code cannot tell.

**Recommended insertion point (Task 8):** draw the plume **after the 4th
`layerDraw` of layer `H-1`, before that layer's trees**. That is the
after-hook of the 4th `layerDraw` call that follows `layerBind(H-1, …)` while
the scene is a tree scene. The smoke is then:
- in front of the nearest hill silhouette and every farther layer, including
  their trees;
- behind the nearest trees, which hide the plume's base.

Implementation:
- **Before-hook `onDrawFrame`:** reset the per-renderer counters.
- **Before-hook `setup`:** remember `args[0]` as the scene id for this
  landscape instance (see §4).
- **Before-hook `layerBind`:** if `args[0] == H-1` and the scene is a tree
  scene, arm `drawsLeft = 4`. `H` comes from the table, or from the highest
  `args[0]` seen in the previous frame.
- **After-hook `layerDraw`:** while armed, decrement. When it reaches 0, draw
  the plume. Use the 1st call's `args[0]` (= x − w) and the 2nd call's
  `args[0]` (= x) to get the tile origin and width `w`.
- **To get the MVP without resolving the projection field:** in the
  after-hook of the 1st `layerDraw`, call
  `glGetUniformfv(glGetIntegerv(GL_CURRENT_PROGRAM), args[2], m, 0)`.
  `args[2]` is the location just uploaded. The result is `S × T(x − w, y)`.
  Map layer-local positions with it, adding `k·w` for the other tiles.
- *Simpler alternative:* the **before-hook of `layerBind(H-1)`**. The plume
  is then behind the nearest hill silhouette as well as its trees. It uses
  the tiles from the previous frame, a one-frame lag. Use this alternative
  also for non-tree scenes if Task 5 wants a plume there.

**GL state at the recommended point (read from code, F path, layer ≥ 1):**

| State | Value |
|---|---|
| Framebuffer, viewport | Renderer's off-screen FBO. Leave both alone. |
| Colour mask | `glColorMask(true, true, true, false)` from the start of `onDrawFrame` (011a) to its end: nothing drawn or read back during a frame has a usable alpha. |
| Program | Mountain program (a landscape int field). Save it with `glGetIntegerv(GL_CURRENT_PROGRAM)` and restore it. |
| Blend | `GL_BLEND` on, `glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)` (premultiplied). Output premultiplied colour, or set your own func and restore this one. |
| Depth | `GL_DEPTH_TEST` off, depth mask false. |
| `GL_ARRAY_BUFFER` | Layer VBO. `GL_ELEMENT_ARRAY_BUFFER` = layer IBO. Bind 0 to use client arrays, then restore both. |
| Vertex attribs | The mountain program's three locations are enabled with VBO-offset pointers. **Use a different attribute index:** `glBindAttribLocation` to `GL_MAX_VERTEX_ATTRIBS - 1`, and disable it afterwards. Java cannot restore a VBO-offset pointer, so never touch the app's indices. |
| Textures | Active unit `GL_TEXTURE0` with the layer texture. Units 1–3 hold season textures, units 4–5 are used by the tree pass next. **Use no texture** (procedural noise), or restore unit and binding. |

The tree pass right after re-specifies its own program, attributes, buffers
and textures. It inherits blend and depth state from the top of the loop.

**Required/optional:**
- `layerBind` and `layerDraw` are REQUIRED for smoke.
- If either is missing, disable the plume and log it.

## 3. `scrollField`: horizontal scroll and parallax (OPTIONAL; not needed with §2's method)

- **Scroll value:** a float on the scene-state class (1.2.7.6: `u71.l1`).
  - It sits in world units and accumulates touch drags:
    `l1 += (x - lastX) * sensitivity * 0.1` in `u71.r(MotionEvent)`.
  - `u71.o()` adds fling velocity, wraps the value at about
    ±1.4·worldWidth, and re-centres it (`center_haven_key`).
  - It is **not** `onOffsetsChanged`: the engine has no such override. The
    app scrolls by its own swipe handling.
  - `gyroParallaxKey` adds a separate offset that this research did not trace.
- **Multiplier:** a boolean on the renderer (`vb0.k0`) doubles the scroll.
  It is set from `u71.y2`, which is true for scene ∈ {0, 1, 2, 10}.
- **Per-layer depth factor:**
  - `f(0) = 0.15`;
  - `f(i) = 0.25 + 0.10·i` for i ≥ 1, so the nearest tree layer has
    **0.65** for scenes 0/1/2 (i = 4) and **0.35** for scene 10 (i = 1).
  - Layer x is `O0[i] + l1·(k0?2:1)·f(i) − N0`, then wrapped by the tile
    width `O[i]`. Constants were read from `X()`: 0.15f, 0.25f and 0.1f
    (`v29`, set at offset 0x3f0).
- **Recommendation:** do not read these fields. The arguments of `layerDraw`
  already contain the final x and y, including parallax, gyro and wrap. The
  readback in §2 gives the exact MVP. If Task 8 still wants the raw scroll,
  use this DexKit route:
  1. find the scene-state class as the first parameter type of the renderer
     constructor;
  2. take the float field written by its `(MotionEvent) → void` method.

  Neither step is proven unique here, so treat this route as optional.
- **Layer geometry:** each layer is one quad in local units, `[0, O[i]] ×
  [0, P[i]]`, with texture v = 1 at the top (`dk0.Y()` vertex layout: pos2,
  uv2, layerIndex1, stride 20).
  - `w = O[i]` follows from the spacing of the `layerDraw` x arguments.
  - The layer height `P[i]` is not passed to any method. If Task 5 needs
    layer-local v, resolve it: it is the **second distinct `float[]`
    field read** in the landscape's no-arg buffer-upload method, which
    invokes `glBufferData` twice (the first is `O`).
  - Uniqueness of that structural rule is not proven. **Fallback:** place
    vertically in screen fractions. To get them, multiply the tile MVP by
    (u·w, 0) and read the clip-space y of the layer's base.

## 4. `sceneField`: current scene id (REQUIRED, but no field needed)

- **Primary:** `args[0]` of the `setup(int, long)` before-hook (§2a). It fires
  on every scene build or change, on the GL thread, for that landscape
  instance.
- **Renderer link:** the renderer holds the landscape in exactly one field,
  identified by type (proven unique). Map renderer → landscape by
  reflection over the field types. No names are used.
- **Fallback:**
  - Use this after a hot reload, when the setup hook missed the last build.
    Read pref `selected_scene` (Int). `u71.w()` writes it, together with
    `sceneIndex`, every time it applies a scene, random-scene mode included.
  - The renderer's own copy is an int field (`vb0.g0`); `X()` compares it
    with 3 and 6. No DexKit anchor is offered for it because it is not
    needed.
- **Table** (from `q2.run` title switch, `xa1.onClick` Fuji picker,
  `dk0.b0`): see §2d.
  - Ids with a tree line: **0, 1, 2, 10**.
  - Monoliths (3), Dunes (4), Celestial Haven (5), Sky (6), Chill Hills (8)
    and Aurora Shallows (9) have no procedural tree line.
  - Id 7: no scene in this version.
  - Unknown ids → show nothing.

## 5. Preferences (REQUIRED for Task 4)

**File:** the default `SharedPreferences`,
`com.chilllive.chillwallpaperproject_preferences` (mode 0). `u83.c(Context)`
builds the name from `getPackageName() + "_preferences"`. The renderer,
engine, scene state and settings fragments all use it. Two other files exist
but are irrelevant: `my_app_prefs` (FCM) and `sys_chk_data` (license
checks).

The module's own keys `cabinSmokeEnabled` (Boolean) and `cabinSmokeIntensity`
(Int) do not collide with any app key.

**Dynamic Weather switch:** `liveWeatherKey` (Boolean, default `false`). Two
string resources (`l_w_k`, `liveWeatherKey`) both have this value. While it
is true, the live API data below is used. While it is false, the user's
sliders are used.

| Quantity | Live mode (`liveWeatherKey`=true) | Manual mode | Type / unit / notes |
|---|---|---|---|
| Weather condition | `weather_code_int_key` | same key; the manual picker (`sa1.onClick`) writes it too | Int, weatherapi.com condition code, default 1003. **Use this in both modes.** |
| Fog / mist | code ∈ {1030 mist, 1135 fog, 1147 freezing fog} | same | The app's fog flag (`u71.P1`) is also sticky in code. `fogEnabledKey` (Boolean, default true) is the user's *effect toggle* for drawing fog, not "is it foggy". `visibility_normalized_key` (Int 0..100, 100 = clear; live from API, manual from slider 0..100). |
| Precip type | snow codes {1066,1114,1117,1210,1213,1216,1219,1222,1225,1255,1258,1279,1282}; rain codes {1063,1072,1150,1153,1168,1171,1180,1183,1186,1189,1192,1195,1198,1201,1240,1243,1246,1273,1276} | same | `isSnowing` (Boolean) = code in the snow set. `isRaining` (Boolean) = `!isSnowing`. Both are written by `u71.n`. |
| Thunder | code ∈ {1087,1273,1276,1279,1282} | same | — |
| Precip amount | `precip_mm` (String, float mm/h) | `precipitationAmountKey` (Int 0..30, slider; ×0.5 → mm) | App: `rain = round(min(mm·5, 50)/50·30)`. |
| Wind | `wind_kph` (String float) + `wind_degree` (String float °) | `windStrengthKey` (Int −66..66, slider, default 15 in code / 10 in layout) | App: `windNorm = live ? round(min(kph,50)/50·cos(rad(deg))·65)/65 : windStrengthKey/65`. The result is signed east–west. `wind_dir` (String compass) is also written live. |
| Cloud cover | `cloudPercentage` (String int 0..100) | `cloudCoverKey` (Int 0..100, default 50) | Live mode also writes floats `cloudLow`, `cloudMid`, `cloudHigh`. |
| **Temperature** | `temperatureKeyText` (String, °C; `String.valueOf(float)` or `"%.2f"` with `Locale.ROOT`) | **none** | Parse with `toFloatOrNull()`. Hourly floats `hourly_temp_<h>` (°C) also exist. The model maps only `temp_c`; the string `temp_f` is absent from the dex. In manual mode, or before the first fetch, there is no temperature, so fall back to season (Review Focus 1). The key can be **stale**: a value written while live may remain after switching to manual. Read it only when `liveWeatherKey` is true. `lastUpdate` and `weatherUpdateKey` (String date) give its age. |
| Season | — | — | Computed, not stored. The app computes `f = (dayOfYear−1)/(365 or 366)`, plus 0.5 mod 1 when `hemisphere` (Int) == −1. It uses this when `autoSeason` (Boolean, default true). Otherwise `f = year_instant/366` (Int day slider, default 178), or random when `random_season` (Boolean) is set. **Season = f<0.216→3, <0.47→0, <0.724→1, <0.97→2, else 3**, where 0 Spring, 1 Summer, 2 Autumn, 3 Winter (`seasonList0..3`). `current_season` (Int, default 1) is read but overwritten by this mapping in `u71.x`, so do not trust it alone. |
| Day / night | `isDay`, `day`, `night` (Booleans written by `u71.b`; also `previousDay`, `previousNight`) | same | — |
| Sunrise / sunset | `sunriseTimeFloatKey`, `sunsetTimeFloatKey` | same | Float **hours** (defaults 6.0 / 18.0), from local astronomy (`kr1`) at the known location. Twilight: `morningStartFloat`, `morningEndFloat`, `eveningStartFloat`, `eveningEndFloat` (Float hours; colours peak exactly at sunrise/sunset, quarter sine to each end; defaults −1/+1.5 h and −1.5/+1 h). Saved copies: `sunriseTimeSavedFloatKey`, `sunsetTimeSavedFloatKey`. |
| Current time of day | `liveColors` (Boolean) true → wall clock | — | The effective hour is written as **`systemTime`** (Float hours, by `u71.A`). **Prefer `systemTime`.** Fallback: if `liveColors` is false, `manualColorKey` (Int minutes of day, the preview's time scrubber) / 60. If `randomTimeSwitchKey` is set the time is random and only `systemTime` reflects it. Otherwise use the wall clock (`hour + minute/60`). |
| Battery saver | — | — | Effective state = `batterySaverKey` OR (`PowerManager.isPowerSaveMode()` AND `phoneBatterySaverKey`) OR (`autoBatterySaverKey` AND battery% ≤ `autoBatterySaverSeekKey` (Int, default 15)). All keys are Boolean except the last. The app keeps the result in an engine field, not a pref. |
| Contrails (for reference) | `contrailsEnabledKey` (Boolean, default true) | — | — |

## 6. `effectsInflate`: Effects screen (REQUIRED for Task 9)

- **Fragment:** an AndroidX `Fragment` subclass (1.2.7.6: `lj1`). It is a
  child of the main settings fragment (`rb1`, `layout/fragment_settings`).
  - `onCreateView` is R8-renamed to `C(LayoutInflater, ViewGroup)`. It does
    `inflater.inflate(R.layout.effects_layout, container, false)`.
  - `onViewCreated` is R8-renamed to `M(View)`. It does `findViewById` for
    the 14 switches (including `R.id.contrail_switch`) and stores them in a
    `MaterialSwitch[]` field.
  - The parent's `B0(MaterialSwitch, String key, boolean default)` then sets
    each switch's state from the pref and adds a listener that writes the
    pref.
  - Clicking the row's parent `LinearLayout` toggles the switch.

```kotlin
val effectsLayout = res.getIdentifier("effects_layout", "layout", PKG)
val effectsCreateView = bridge.findMethod {
    matcher {
        returnType = "android.view.View"
        paramTypes("android.view.LayoutInflater", "android.view.ViewGroup")
        usingNumbers(effectsLayout)
    }
}.single()
val contrailSwitchId = res.getIdentifier("contrail_switch", "id", PKG)
val effectsViewCreated = bridge.findMethod {
    searchInClass(listOf(effectsCreateView.declaredClass!!))
    matcher { returnType = "void"; paramTypes("android.view.View"); usingNumbers(contrailSwitchId) }
}.single()
val switchTint = bridge.findMethod {             // parent fragment: re-tints a MaterialSwitch[] with the UI accent
    matcher { returnType = "void"; paramTypes("com.google.android.material.materialswitch.MaterialSwitch[]") }
}.single()
```

**Uniqueness:**
- Only one method in the APK uses the `effects_layout` literal, and only one
  uses the `contrail_switch` literal.
- Exactly one method takes `MaterialSwitch[]`.
- The fragment has exactly one field of type `MaterialSwitch[]`.

**Hook plan:**
1. **After-hook `effectsCreateView`** (its result is the inflated root): add
   the rows into the card that holds the Contrails row. That card is the
   parent of `R.id.toggle_contrails`. Insert after it or at the end. Adding
   rows before `onViewCreated` means the app's later colour pass (`rb1.j0`
   walks the `effects_layout` ViewGroup) sees them too. That pass may not
   recurse into every child; this was not checked.
2. **After-hook `switchTint`:** when the array contains the Contrails switch,
   copy its `trackTintList`, `thumbTintList` and `trackDecorationTintList` to
   the cabin switch. The app re-tints its switches through this method when
   the accent or day/night colours change (`rb1.k0`), using `wm.u`.
3. **Slider tint** (the app sets these by hand per slider):
   - `trackActiveTintList` = the accent;
   - `thumbTintList` = the accent;
   - `trackInactiveTintList` = the accent at lower alpha.

   Take the accent from the Contrails switch's track colour in the checked
   state.

**Resource names to look up with `getIdentifier`:**

| Use | Name |
|---|---|
| Contrails row / label / icon / switch id | `id/toggle_contrails`, `string/toggle_contrails_title` ("Contrails"), `drawable/contrail_icon`, `id/contrail_switch` |
| Card container | `LinearLayout`, `android:tag="card_bg"`, background `drawable/bg_card_settings`, bottom margin `dimen/short_margin`, horizontal margin `dimen/layout_margins` |
| Category header | `style/Widget.Chill.TextView.Category` (Contrails' card: `string/toggle_effect_title`) |
| Switch row | `style/Widget.Chill.LinearLayout.ListItem.TwoLine.Clickable` (parent `…ListItem.TwoLine`, background `drawable/ripple_list_item_bg`, clickable). Row background is overridden to `drawable/transparent_ripple_button_bottom_sheet`. |
| Icon | `style/Widget.Chill.ImageView.ListItem.Icon`: 24×24 dp, `marginEnd` 16 dp, **tint `?attr/colorOnSurfaceVariant`** |
| Label box | `style/Widget.Chill.LinearLayout.ListItem.TextBox.Stretch` (width 0, weight 1, vertical) |
| Label | `style/Widget.Chill.TextView.ListItem.Title`: `?attr/textAppearanceBodyLarge`, colour `?attr/colorOnSurface`, font `font/jost_medium`. Description: `style/Widget.Chill.TextView.ListItem.Description`. |
| Switch | `style/Widget.Chill.Switch` (parent `Widget.Material3.CompoundButton.MaterialSwitch`, `marginStart` 16 dp) |
| Slider header row | `style/Widget.Chill.LinearLayout.ListItem.SingleLine` (icon + `…TextBox.Stretch` + Title) |
| Slider | `com.google.android.material.slider.Slider`, **`style/Widget.Chill.Slider`** (0x7f14047b; parent `Widget.Material3.Slider`, `labelStyle` = `style/Widget.Chill.Tooltip`, `trackStopIndicatorSize` 0). Variant without label: `style/Widget.Chill.Slider.NoLabel`. Layout `marginStart` 35 dp, `marginEnd` 14 dp, `valueFrom` 0, `valueTo` 100, `stepSize` 1. |
| Candidate row icon | No smoke or cabin icon exists. Nearest matches: `drawable/mist_icon`, `drawable/fog_on_icon`, `drawable/tree_icon`. Or draw one in code. |

**Way to look native (recommendation):** widget styles cannot be applied after
construction. Instead, inflate the app's own layouts into a throwaway parent
and take ready-styled views from them:
- the `toggle_contrails` row from a second `effects_layout`;
- the `advanced_settings_tree_amount` header plus slider from `scenes_layout`.

Detach these views, then give them new ids, text and icon. Use the host's
`LayoutInflater` from the hooked `effectsCreateView` args, so the host theme
applies. The fallback is to build the views with a `ContextThemeWrapper` and
set colours from the theme attributes above.

## 7. Required / optional summary

| Target | Status | If missing |
|---|---|---|
| renderer + 3 callbacks | REQUIRED | No smoke at all. Log and stop the GL feature. |
| landscape `setup(int,long)` | REQUIRED (scene id) | Fall back to pref `selected_scene`. |
| `layerBind(IIII)` | REQUIRED | No smoke. |
| `layerDraw(FFI)` | REQUIRED | Use the before-`layerBind` insertion with no tile data. Without tile data there is no correct x, so disable the plume. |
| renderer → landscape field (by type) | OPTIONAL | Key state by landscape instance instead. |
| scroll field / depth factor | OPTIONAL | Not needed: `layerDraw` args carry the final offset. |
| layer height `P[i]` | OPTIONAL | Use screen-fraction placement. |
| `effectsCreateView` | REQUIRED for the UI | No injected row. The smoke still works with defaults (`cabinSmokeEnabled`=true, intensity 60). |
| `effectsViewCreated` | OPTIONAL | Wire our switch in `effectsCreateView` instead. |
| `switchTint(MaterialSwitch[])` | OPTIONAL | Static theme colours. They will not follow the app's accent changes. |

## 8. Open unknowns (cannot be settled from code)

- Whether the OS runs a separate lock-screen engine. Handle it by
  per-instance state.
- The real value of the `GL10` argument on the engine thread. Do not use it.
- Whether Chill Hills art includes painted trees.
- Whether the colour pass in `rb1.j0` recurses into injected rows.
- Which thread `effectsCreateView` runs on: assumed main, as with any
  Fragment.
- How `gyroParallaxKey` offsets layers. It is moot, because `layerDraw`
  arguments are final.
- DexKit DSL spellings above follow DexKit 2.x. Task 6 must compile them
  against the pinned version. The verifier proves the *conditions* are
  unique; it does not prove the DSL spelling.
