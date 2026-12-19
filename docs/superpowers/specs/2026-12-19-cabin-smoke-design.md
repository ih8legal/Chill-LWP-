# Chill Live Wallpaper: Cabin Smoke module (design)

Date: 2026-12-19
Target: Chill Live Wallpaper, package `com.chilllive.chillwallpaperproject`, version 1.2.7.6 (versionCode 10200710), min SDK 32, target SDK 37. The user supplied the `.apks` (base + arm64 + en + xxhdpi splits).

## Intent

A small touch of life in the user's live wallpaper: a cabin hidden in the woods that you almost never see, with a thin trail of chimney smoke rising above the tree line. The smoke reacts to the same weather the wallpaper already shows. It should feel like something the original developer made, both in the scene and in the settings.

## Goals

- Every wooded scene gets one cabin at a fixed, hand-picked spot deep in the tree line, hidden behind the nearest tree layer. In practice only the smoke shows.
- Night window glow: **not in v1** (my call, pending the user; it needs its own compositing through tree gaps, per-scene positions and tuning). Kept as a follow-up.
- Smoke is a soft, thin column that rises, widens and fades out about a third of the way up the sky.
- Temperature sets how much smoke there is (the user's idea: whether someone is heating the cabin):
  - Cold (below about 5 °C / 40 °F): thick, steady plume all day.
  - Cool (about 5–15 °C / 40–60 °F): medium plume, a bit heavier morning and evening.
  - Warm (above about 18 °C / 65 °F): stove out, except a light cook-fire wisp three times a day around traditional meal times (user's decision). My call on timing: breakfast about 7–8 am, lunch about 12–1 pm, supper about 6–7 pm local time, each fading in and out over a few minutes.
  - Between bands the amount blends smoothly, with no step changes.
  - No live temperature (manual weather, or Dynamic Weather off): follow the season instead, heaviest in winter and lightest in summer, with summer using the meal-time wisps.
  - The intensity slider scales the result on top.
- Weather (shapes the smoke that temperature allows):
  - Wind bends the plume (light wind = slight lean, strong wind = nearly flat) and it drifts with the wind direction.
  - Rain makes it thinner and shorter.
  - Snow makes it thicker and steadier.
  - Fog blends the top of the plume into the fog.
  - Light: pale grey by day, tinted at sunrise and sunset, faint and moonlit at night.
- The smoke slides with the scene when the user swipes between home pages (same parallax as the trees it sits behind).
- Settings live inside the app's own Effects screen: a "Chimney Smoke" switch row placed right after the Contrails row, and a "Smoke intensity" slider under it that shows only while the switch is on. They look like the neighbouring rows.

## Non-goals

- No companion or settings app, and no settings in the LSPosed manager. (The user explicitly rejected a companion app.)
- No new scenes, and no other new scene elements in this version.
- No visible, detailed cabin model.

## Anti-goals (a failure even if it works)

- Smoke that looks pasted on: not moving with parallax, drawn in front of the trees, or with hard edges.
- Noticeable battery or frame-rate cost. The app has its own power-saving mode; the smoke must respect it.
- Settings that look foreign in the app (wrong style, spacing, or colours).
- Crashing the wallpaper or settings when the app updates. A missing hook disables only its own feature.

## Constraints

- The app code is obfuscated (R8) and also uses pairip. Never hard-code obfuscated names; find targets with DexKit, cached per app version + module version.
- The module cannot add resources to the host app. The row icon (a small chimney) is drawn in code and tinted to match the sibling icons; label strings come from the module (English for now).
- The wallpaper service and the settings activity run in the same process (no `android:process` in the manifest), so both read and write the app's own SharedPreferences.
- Rendering is OpenGL ES 2.0 inside the app's `GLSurfaceView.Renderer`.

## Approaches considered

Smoke rendering:

1. **Shader plume (chosen by the user).** One quad per scene, drawn with a fragment shader that produces a soft column from scrolling noise. Wind, rain, snow, fog and light come in as uniforms. It is very cheap (a single draw call) and always smooth, but it reads as a continuous wisp, not puffs.
2. Particles. Dozens of soft puffs spawned at the chimney, each drifting and fading. It looks more physical up close, but costs more CPU/GPU, and in strong wind the puffs can look like dots.

Settings:

- Injected into the app's Effects screen (chosen). The only option that meets "feels native" without a companion app.
- Rejected: a companion settings app, and settings in the LSPosed manager.

## What was learned from the APK (decompiled with androguard)

Treat as read from code, not observed running.

- **Renderer:** the class that implements `GLSurfaceView.Renderer` (currently `vb0`) owns all scene objects and has `onSurfaceCreated`, `onSurfaceChanged` and `onDrawFrame`. Stable anchors: it is the only class referencing the string `"uPumpkinTex"`, and it loads shaders from asset paths like `"shaders/north_star/north_star.vert"`.
- **Landscape and trees:** one class (currently `dk0`) builds the mountain layers and the tree layer. It picks tree sprites with `Random.nextInt(7)` and swaps in sprite 7 (`drawable/tree_christmas`) with 5% chance in December. Scene selection is an int field (observed values: 0/10 Fuji, 1 High Peaks, 2 Jagged, 4 Dunes, 5 Celestial Haven, 8 Chill Hills; to be confirmed). Anchor: references `R.drawable.tree_christmas` and the December `Calendar.get(MONTH) == 11` check.
- **Draw order:** layers go back to front: sky, stars, sun, moon, mountains/trees, then rain and the dimmer (`assets/element_map.json`). The smoke has to be drawn after the far layers and before the nearest tree layer. The exact call to slip in front of needs bytecode reading of the landscape class's draw method.
- **Parallax:** shaders take `u_xScroll` / `uOffsetX`; the renderer holds the current scroll offset in a float field. The smoke must use the same value and depth factor as the layer it hides behind.
- **Weather (SharedPreferences keys, by name, not obfuscated):** `wind_kph`, `wind_degree`, `wind_dir`, `isRaining`, `isSnowing`, `precip_mm`, `cloudPercentage`, `isDay`, `night`, plus the user sliders `windStrengthKey`, `precipitationAmountKey`, `cloudCoverKey`, and toggles such as `fogEnabledKey`, `batterySaverKey`. Which keys apply in live versus manual weather mode still has to be confirmed.
- **Effects screen:** layout `effects_layout` (resource names are not obfuscated). Each row is a `LinearLayout` (icon `ImageView`, label `TextView`, `MaterialSwitch`). The Contrails row's label is `string/toggle_contrails_title` and its pref key is `contrailsEnabledKey`. The app's slider is `com.google.android.material.slider.Slider` with a shared style, used in `scenes_layout` and `weather_layout` (0..100, step 1).

## Decided how

- Repo: `ih8legal/chill-lwp-` (empty at start; everything is new). The shared signing-key secrets must be added to it before CI can produce installable builds (could not be checked from here).
- Kotlin, libxposed API 102 with hot reload, `autoHotReload=true` (my call: placement and shader tuning need many quick iterations; reference implementations are PixelInjector and Flexboard). Fixed scope for the one package, `exceptionMode=protective`. Shared signing key and CI per the user's `android-app-build` skill.
- Hot reload carries over the renderer and landscape objects (target-app objects only) so the smoke reattaches without restarting the wallpaper. GL resources are recreated on the next `onSurfaceCreated`/draw, because GL handles belong to the old module code.
- No module UI. Settings are stored in the app's own default SharedPreferences under module-prefixed keys: `cabinSmokeEnabled` (default on) and `cabinSmokeIntensity` (0..100, default 60).
- Hooks, each in its own try-guarded group:
  1. Renderer `onSurfaceCreated`/`onSurfaceChanged`: build the smoke shader program and quad; recreate after context loss.
  2. Landscape draw, just before the nearest tree layer: draw the plume for the current scene, with the current scroll offset.
  3. Effects screen inflate: find the Contrails row by its label resource, clone its structure and styles into "Chimney Smoke", add the app-styled Slider below, and bind both to the prefs.
- Weather read from SharedPreferences through a change listener (no per-frame disk reads). The plume eases toward new values over a few seconds instead of snapping.
- Per-scene table: chimney position (x in scene space, y at the tree line), layer depth, and scale. Scenes without woods (Dunes, Monoliths, and possibly Celestial Haven) get no cabin.
- Respect power saving: when the app's battery saver is on, the plume freezes, the same as the app's other animations.

## Left to the builder

- The exact hook points and DexKit anchors, proven unique against the APK.
- Shader details (noise type, falloff), within the look described above.
- Per-scene chimney placement, which will need tuning on the device from the user's screenshots.
- How to detect fog (weather condition text versus the fog toggle).
- Where the app keeps the current temperature. The code has `temp_c` (WeatherAPI field name) and a `temperature_Key` pref; confirm which is saved and when, and its unit. The current season is in the `current_season` pref, with `ss2.o()` computing it from the date and hemisphere.

## Verification

- With no SDK and no device in the sandbox, a build is only known to compile (CI). The look, placement and hooks are unverified until the user runs it and sends screenshots plus logcat lines tagged with the module name.
