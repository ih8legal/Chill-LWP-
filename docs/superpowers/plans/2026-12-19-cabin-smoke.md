# Cabin Smoke Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** An LSPosed module for Chill Live Wallpaper that draws weather- and temperature-driven chimney smoke rising from a hidden cabin in each wooded scene. Its switch and slider are injected into the app's own Effects screen.

**Architecture:**
- A pure-Kotlin core (`SmokeModel`, `Placements`) turns weather, temperature, time and settings into plume parameters. It is unit-tested on the JVM.
- Thin hooks attach to the app's GL renderer, its landscape draw and its Effects screen. They find their targets with DexKit, cache the results per app version, and draw one shader quad just before the nearest tree layer.
- Settings live in the app's own SharedPreferences.

**Tech Stack:**
- Kotlin, libxposed API/service 102.0.0 (hot reload), DexKit 2.x.
- OpenGL ES 2.0, Material Components (the host app's, used at runtime).
- JUnit 4 for JVM tests.
- GitHub Actions with the user's shared signing key.

**Spec:** `docs/superpowers/specs/2026-12-19-cabin-smoke-design.md`

## Global Constraints

- Target package `com.chilllive.chillwallpaperproject`, researched at 1.2.7.6 (versionCode 10200710). Device minSdk 32.
- Fixed scope (`staticScope=true`), `exceptionMode=protective`, `minApiVersion=102`, `targetApiVersion=102`, `autoHotReload=true`.
- Never hard-code obfuscated class, method or field names in module code. Every target is resolved by DexKit from anchors in `docs/research/anchors.md`.
- No module UI and no settings app. Settings go in the app's default SharedPreferences: `cabinSmokeEnabled` (Boolean, default `true`) and `cabinSmokeIntensity` (Int 0..100, default `60`).
- A missing target disables only its own feature and logs why. It never crashes the wallpaper or the settings screen.
- Log tag: `ChillCabin`.
- Night window glow is out of scope for v1.
- Build files, CI workflow, signing wiring and the DexKit loader are copied from `ih8legal/Flexboard-Lsposed` (branch `lsposed-module`) and `hxreborn/PixelInjector` (hot reload). Follow the user's `android-app-build` and `lsposed-module-workflow` skills.
- Module package and applicationId: `io.github.ih8legal.chillcabin`. `module.id` is the same.

## Review Focus

1. **No temperature yet** (Dynamic Weather on but never fetched, or the key is missing or stale). Expect: fall back to season, never zero smoke and never a crash. Test in Task 3 and Task 4.
2. **Two renderers at once** (the wallpaper preview open while the home-screen wallpaper runs, or a lock-screen engine). Expect: each renderer has its own GL program and smoke state, and neither breaks the other. Handled in Task 8 by keying state per renderer instance and verified on device.
3. **Scene changes mid-session**, including the app's own random scene rotation. Expect: the plume moves to the new scene's chimney, or disappears in Dunes and Monoliths. Unknown scene ids show nothing. Test in Task 5.
4. **An app update moves the code.** Expect: the cache is invalidated by version, unresolved features switch off with a log line, and the others keep working. Test in Task 6.
5. **Battery saver on, or the switch flipped while the wallpaper is visible.** Expect: smoke freezes under battery saver, and the switch takes effect on the next frame without a restart. Test in Task 4 for the live setting read; verify on device in Task 8.

---

### Task 1: Project scaffold, fixed scope and CI

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/wrapper/*` (force-add the jar), `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml` (with a `<queries>` entry for the target), `app/src/main/resources/META-INF/xposed/java_init.list`, `buildSrc/.../GenerateXposedModuleProp.kt`, `.github/workflows/build.yml`, `.gitignore`, `README.md`
- Create: `app/src/main/kotlin/io/github/ih8legal/chillcabin/ChillCabinModule.kt`
- Test: `app/src/test/kotlin/io/github/ih8legal/chillcabin/BuildConfigTest.kt`

**Interfaces:**
- Produces: `class ChillCabinModule : XposedModule`. It checks `BuildConfig.TARGET_PACKAGE` in `onPackageReady` and runs `install(app: Application, cl: ClassLoader)` after `Application.attach` returns. For now `install` only logs `"ChillCabin loaded <versionName>"`.
- Produces: `object Log { fun i(msg: String); fun w(msg: String, t: Throwable? = null) }` with tag `ChillCabin`.

- [ ] **Step 1:** Copy the AGP/Gradle versions, wrapper, signing config, workflow and `GenerateXposedModuleProp` from Flexboard-Lsposed, with the API at 102 as in PixelInjector. Set `target.package`, `module.id`, `version.name=0.1.0` and `version.code=1` in `gradle.properties`.
- [ ] **Step 2: Write the failing test**

```kotlin
@Test fun targetPackageIsChill() =
    assertEquals("com.chilllive.chillwallpaperproject", BuildConfig.TARGET_PACKAGE)
```

- [ ] **Step 3:** Run `./gradlew :app:testDebugUnitTest` in CI (push branch `cabin-smoke`). Expected: FAIL (field missing).
- [ ] **Step 4:** Add the `TARGET_PACKAGE` buildConfigField from `gradle.properties` and the entry class.
- [ ] **Step 5:** CI is green, and the artifact contains `META-INF/xposed/module.prop` with `staticScope=true`, `minApiVersion=102` and `autoHotReload=true`, plus `scope.list` holding the one package. Check with `unzip -p app-debug.apk META-INF/xposed/module.prop`.
- [ ] **Step 6:** Commit "Scaffold Chill Cabin module".

### Task 2: Research the anchors (no module code)

**Files:**
- Create: `docs/research/anchors.md`
- Create: `tools/research/index_apk.py` (outside the APK extraction dir; run with `python3 -I`)

**Interfaces:**
- Produces: `docs/research/anchors.md`. For each target below it records the anchor (strings, called methods, shape), proof of uniqueness against 1.2.7.6, and whether it is required or optional. Later tasks implement exactly these:
  - `renderer`: the class implementing `GLSurfaceView.Renderer` that references `"uPumpkinTex"`; its `onSurfaceCreated` / `onSurfaceChanged` / `onDrawFrame`.
  - `landscapeDraw`: the method on the landscape class (references `R.drawable.tree_christmas`) that draws layers. Name the exact call that draws the **nearest tree layer** and say how to hook just before it: either a per-layer method we wrap, using the layer-index argument, or the draw method plus a GL state check.
  - `scrollField`: the renderer float holding the current horizontal scroll, plus the depth factor the near tree layer applies to it.
  - `sceneField`: where the current scene id lives, and the id → scene table (expected 0/10 Fuji, 1 High Peaks, 2 Jagged, 4 Dunes, 5 Celestial Haven, 8 Chill Hills, plus Monoliths and Aurora Shallows). Say which scenes have a tree line.
  - Pref keys, live vs manual mode: temperature (`temp_c` vs `temperature_Key`, and its unit), `current_season` encoding, wind (`wind_kph`, `wind_degree`, `windStrengthKey`), `isRaining`, `isSnowing`, `precip_mm`/`precipitationAmountKey`, `cloudPercentage`/`cloudCoverKey`, `isDay`/`night`, fog (condition text or `fogEnabledKey`), `batterySaverKey`, the Dynamic Weather on/off key (`liveWeatherKey`), and the sunrise/sunset times plus manual-time keys, so `WeatherSource` can compute `daylight` and `twilight`. Also the SharedPreferences file name the app uses.
  - `effectsInflate`: how the Effects screen is created (the fragment or dialog that inflates `effects_layout`). Also the Contrails row's label resource `toggle_contrails_title`, and the name of the slider style used in `scenes_layout` (style `0x7f14047b`) and the row/label/icon/switch styles, so the module can look them up with `getIdentifier`.

- [ ] **Step 1:** Rebuild the androguard index of `base.apk` (methods → strings, invokes and field accesses) into a pickle, and disassemble the candidate methods with a real disassembler (`baksmali` from Maven Central, or androguard's `get_instructions`). Do not reason from the decompiler output.
- [ ] **Step 2:** Fill in each entry and prove each anchor matches exactly one target.
- [ ] **Step 3:** Commit "Research anchors for 1.2.7.6".

### Task 3: SmokeModel (pure Kotlin)

**Files:**
- Create: `app/src/main/kotlin/io/github/ih8legal/chillcabin/model/SmokeModel.kt`
- Test: `app/src/test/kotlin/io/github/ih8legal/chillcabin/model/SmokeModelTest.kt`

**Interfaces:**
- Produces:
  - `enum class Season { WINTER, SPRING, SUMMER, AUTUMN }`
  - `data class WeatherSnapshot(val tempC: Float?, val season: Season, val windKph: Float, val windFromDeg: Float, val raining: Boolean, val snowing: Boolean, val precipMm: Float, val fog: Float /*0..1*/, val daylight: Float /*0 night..1 day*/, val twilight: Float /*0..1 sunrise/sunset strength*/)`
  - `data class SmokeParams(val amount: Float /*0..1*/, val height: Float /*fraction of sky, ≤0.33*/, val thickness: Float, val lean: Float /*-1..1, sign = drift direction*/, val turbulence: Float, val fogBlend: Float, val tint: FloatArray /*rgb*/)`
  - `object SmokeModel { fun baseAmount(tempC: Float?, season: Season, minuteOfDay: Int): Float; fun params(w: WeatherSnapshot, minuteOfDay: Int, intensity: Int): SmokeParams }`
  - `class Smoother(val seconds: Float) { fun step(target: SmokeParams, dtSec: Float): SmokeParams }`

- [ ] **Step 1: Write the failing tests.** These pin the spec's values:

```kotlin
@Test fun coldIsThickAllDay() { for (m in listOf(180, 720, 1320)) assertEquals(1f, SmokeModel.baseAmount(0f, WINTER, m), 0.01f) }
@Test fun coolIsMedium() = assertEquals(0.55f, SmokeModel.baseAmount(10f, AUTUMN, 14*60), 0.05f)
@Test fun coolMorningHeavier() = assertTrue(SmokeModel.baseAmount(10f, AUTUMN, 7*60) > SmokeModel.baseAmount(10f, AUTUMN, 14*60))
@Test fun warmOutsideMealsIsZero() { for (m in listOf(3*60, 10*60, 15*60, 22*60)) assertEquals(0f, SmokeModel.baseAmount(25f, SUMMER, m), 0f) }
@Test fun warmMealWispsLight() { for (m in listOf(7*60+30, 12*60+30, 18*60+30)) assertEquals(0.3f, SmokeModel.baseAmount(25f, SUMMER, m), 0.05f) }
@Test fun mealWispFades() = assertTrue(SmokeModel.baseAmount(25f, SUMMER, 7*60+2) in 0.01f..0.29f)  // ~5-minute fade
@Test fun continuousAcrossBands() { var p = SmokeModel.baseAmount(-10f, WINTER, 600); var t = -10f
    while (t < 30f) { t += 0.1f; val a = SmokeModel.baseAmount(t, WINTER, 600); assertTrue(abs(a - p) < 0.05f); p = a } }
@Test fun noTempFallsBackToSeason() { assertTrue(SmokeModel.baseAmount(null, WINTER, 600) > 0.8f)
    assertEquals(0f, SmokeModel.baseAmount(null, SUMMER, 600), 0f); assertTrue(SmokeModel.baseAmount(null, SUMMER, 7*60+30) > 0.2f) }
@Test fun rainThinsAndLowers() / snowThickens() / windLeansMonotonic(0,10,25,40 kph -> |lean| increasing, 40+ >= 0.85) /
      windDirectionSetsSign(from 270° west wind -> lean > 0) / fogBlendTracksFog() / nightTintDarker() / intensityScalesAmount(0 -> 0, 100 -> base, 60 -> 0.6 * base) /
      smootherConvergesWithoutOvershoot(after 3 * seconds within 5% of target, never past it)
```

  Band edges: cold below 5 °C, cool 5–15 °C, warm above 18 °C. Blend linearly from 1.0 to 0.55 between 5 and ~8 °C, and from 0.55 to the warm curve between 15 and 18 °C. Meal windows run 07:00–08:00, 12:00–13:00 and 18:00–19:00 local time, at 0.3 with a 5-minute fade at each edge. The warm curve is meal-windows-only. Season fallback: winter = cold, autumn and spring = cool, summer = warm.
- [ ] **Step 2:** Run `./gradlew :app:testDebugUnitTest --tests '*SmokeModelTest'` (CI). Expected: FAIL.
- [ ] **Step 3:** Implement the model.
- [ ] **Step 4:** Tests pass.
- [ ] **Step 5:** Commit "SmokeModel: temperature, meal-time wisps, weather shaping".

### Task 4: Settings and WeatherSource

**Files:**
- Create: `app/src/main/kotlin/io/github/ih8legal/chillcabin/prefs/Keys.kt`, `Settings.kt`, `WeatherSource.kt`
- Test: `app/src/test/kotlin/io/github/ih8legal/chillcabin/prefs/WeatherSourceTest.kt`, plus `FakePrefs.kt` (an in-memory `SharedPreferences` for tests)

**Interfaces:**
- Consumes: the pref keys from `docs/research/anchors.md`; `WeatherSnapshot` and `Season` (Task 3).
- Produces:
  - `object Keys { const val ENABLED = "cabinSmokeEnabled"; const val INTENSITY = "cabinSmokeIntensity" /* + app keys from research */ }`
  - `object Defaults { const val ENABLED = true; const val INTENSITY = 60 }`
  - `class Settings(prefs: () -> SharedPreferences?) { val enabled: Boolean; val intensity: Int; val batterySaver: Boolean }` with live getters.
  - `class WeatherSource(prefs: SharedPreferences) { fun snapshot(): WeatherSnapshot; fun close() }`. It caches the snapshot and refreshes it from an `OnSharedPreferenceChangeListener`, held strongly; no per-frame disk reads.

- [ ] **Step 1: Write the failing tests.**
  - `emptyPrefsGiveSeasonFallback` (`tempC == null`, season from `current_season`, or from the date when that is missing).
  - `liveTemperatureReadInCelsius`, which converts if research shows Fahrenheit is stored.
  - `manualModeIgnoresStaleLiveTemp`: with Dynamic Weather off, `tempC == null`.
  - `changeListenerUpdatesSnapshot`.
  - `settingsDefaults` (enabled is true and intensity is 60 on empty prefs).
  - `settingsReadLive`: flipping `cabinSmokeEnabled` in the prefs changes `Settings.enabled` immediately.
- [ ] **Step 2:** Tests fail.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Tests pass.
- [ ] **Step 5:** Commit "Read weather, temperature and settings from app prefs".

### Task 5: Per-scene chimney placements

**Files:**
- Create: `app/src/main/kotlin/io/github/ih8legal/chillcabin/model/Placements.kt`
- Test: `app/src/test/kotlin/io/github/ih8legal/chillcabin/model/PlacementsTest.kt`

**Interfaces:**
- Produces: `data class Placement(val x: Float /*0..1 across the scene's scroll width*/, val y: Float /*0..1 bottom..top, at the tree line*/, val depth: Float /*parallax factor of the near tree layer*/, val scale: Float)` and `object Placements { fun forScene(sceneId: Int): Placement? }`.

- [ ] **Step 1: Write the failing tests.** `duneAndMonolithsHaveNone`, `unknownSceneIdHasNone` (−1, 99), `everyWoodedSceneHasOne` (the wooded ids from research), and `placementsInsideScene` (x and y in 0..1).
- [ ] **Step 2:** Tests fail.
- [ ] **Step 3:** Implement with first-guess values. Put the x/y guesses for each scene in the tree band identified in research, and the depth value from research. A comment says the values are tuned from device screenshots.
- [ ] **Step 4:** Tests pass.
- [ ] **Step 5:** Commit.

### Task 6: DexKit resolver and cache

**Files:**
- Create: `app/src/main/kotlin/io/github/ih8legal/chillcabin/resolve/Targets.kt`, `Resolver.kt`, `ResolverCache.kt`
- Test: `app/src/test/kotlin/io/github/ih8legal/chillcabin/resolve/ResolverCacheTest.kt`

**Interfaces:**
- Consumes: the anchors from `docs/research/anchors.md`.
- Produces:
  - `data class MethodRef(val cls: String, val name: String, val ret: String, val params: List<String>)` and `data class FieldRef(val cls: String, val name: String, val type: String)`, both JSON round-trippable.
  - `data class ResolvedTargets(val renderer: String?, val onSurfaceCreated: MethodRef?, val onSurfaceChanged: MethodRef?, val onDrawFrame: MethodRef?, val nearTreeDraw: MethodRef?, val scroll: FieldRef?, val scene: FieldRef?, val effectsInflate: MethodRef?)`. `effectsInflate` is optional; the rest are required for the smoke.
  - `object Resolver { fun resolve(apkPaths: List<String>): ResolvedTargets }`. It loads `dexkit` once and opens every split.
  - `class ResolverCache(dir: File) { fun key(appVersionCode: Long, lastUpdate: Long, moduleVersionCode: Int): String; fun load(key: String): ResolvedTargets?; fun save(key: String, t: ResolvedTargets) }`. It lives in device-protected storage and saves only complete results.

- [ ] **Step 1: Write the failing tests.** `roundTripsJson`, `keyChangesWithAppVersion` / `WithLastUpdate` / `WithModuleVersion`, `missingOptionalStillCached` (effectsInflate null is still saved), and `missingRequiredNotCached`.
- [ ] **Step 2:** Tests fail.
- [ ] **Step 3:** Implement. Each resolver query matches the anchor written in the research doc.
- [ ] **Step 4:** Tests pass.
- [ ] **Step 5:** Commit.

### Task 7: SmokeRenderer (GL)

**Files:**
- Create: `app/src/main/kotlin/io/github/ih8legal/chillcabin/gl/SmokeShader.kt` (GLSL as constants), `SmokeRenderer.kt`, `Uniforms.kt`
- Test: `app/src/test/kotlin/io/github/ih8legal/chillcabin/gl/UniformsTest.kt`

**Interfaces:**
- Consumes: `SmokeParams` (Task 3) and `Placement` (Task 5).
- Produces:
  - `class SmokeRenderer { fun create(): Boolean; fun draw(p: SmokeParams, pl: Placement, scrollX: Float, viewW: Int, viewH: Int, timeSec: Float); fun release() }`. `create()` builds the program and quad and returns false (and logs) on any compile or link error.
  - `object Uniforms { fun quadRect(pl: Placement, p: SmokeParams, scrollX: Float, viewW: Int, viewH: Int): FloatArray /*x0,y0,x1,y1 in NDC*/ }`.
- Shader look:
  - A quad anchored at the chimney, extending up by `height` and sideways by `lean`.
  - Fragment: two octaves of scrolling value noise advected upward. The column widens with height and bends by `lean · h²`.
  - Alpha = `amount` × vertical fade (fully gone at the top) × soft side falloff (no hard edges). The base is hidden by the trees drawn after it.
  - `fogBlend` mixes toward the fog/sky colour near the top.
  - Premultiplied alpha blending (`GL_ONE, GL_ONE_MINUS_SRC_ALPHA`, as the app uses). The renderer restores the GL state it changes (program, blend, bound buffers and textures).

- [ ] **Step 1: Write the failing tests.**
  - `quadFollowsScroll`: scrollX +0.1 moves x0 by `0.1 × depth`, mapped to NDC.
  - `zeroAmountQuadStillValid`.
  - `quadHeightCappedAtThirdOfSky`.
  - `leanWidensQuadOnDriftSide`.
- [ ] **Step 2:** Tests fail.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Tests pass, and CI compiles the GL code.
- [ ] **Step 5:** Commit.

### Task 8: Scene hooks and hot reload

**Files:**
- Create: `app/src/main/kotlin/io/github/ih8legal/chillcabin/hooks/SceneHooks.kt`
- Modify: `ChillCabinModule.kt` (install path, `onHotReloading`, `onHotReloaded`)

**Interfaces:**
- Consumes: `ResolvedTargets` (Task 6), `SmokeRenderer` (Task 7), `SmokeModel`/`Smoother` (Task 3), `WeatherSource`/`Settings` (Task 4), `Placements` (Task 5).
- Produces: `object SceneHooks { fun install(module: XposedModule, cl: ClassLoader, t: ResolvedTargets, app: Application): List<HookHandle> }`.

- [ ] **Step 1:** Keep state per renderer instance in a `WeakHashMap<Any, SmokeState>` (`SmokeRenderer`, `Smoother`, last frame time). This covers Review Focus #2.
- [ ] **Step 2:** In `onSurfaceCreated`, after `proceed`: release the old state's GL objects without deleting them (the context is gone) and `create()` new ones. In `onSurfaceChanged`, store the viewport.
- [ ] **Step 3:** Before the near-tree draw:
  - Do nothing unless `Settings.enabled`, the scene has a `Placement`, and the scene id is readable.
  - Compute `SmokeModel.params(...)` with the local time and intensity.
  - Step the smoother: freeze it with `dt=0` and a fixed time under battery saver.
  - Draw.
  - Wrap everything in a try/catch. The first failure logs and turns the smoke off for that renderer.
- [ ] **Step 3b:** `onHotReloading` saves the app's class loader and the live renderer instances. `onHotReloaded` unhooks the old handles, then reinstalls. GL objects are recreated lazily on the next draw, because the old module's handles are unusable. Tag any startup-only work so a reload skips it.
- [ ] **Step 4:** CI is green. Write a short on-device checklist in `README.md`: enable the module, open each wooded scene, swipe pages, toggle battery saver, open the wallpaper preview while the home-screen wallpaper runs, and capture `logcat -s ChillCabin`.
- [ ] **Step 5:** Commit "Draw smoke in wooded scenes; hot reload".

### Task 9: Chimney Smoke row in the Effects screen

**Files:**
- Create: `app/src/main/kotlin/io/github/ih8legal/chillcabin/hooks/EffectsHooks.kt`, `ui/ChimneyIcon.kt` (a code-drawn `Drawable`: a small cabin roof with a chimney and three rising dots), `ui/SmokeRowBinder.kt`
- Test: `app/src/test/kotlin/io/github/ih8legal/chillcabin/ui/SmokeRowBinderTest.kt`

**Interfaces:**
- Consumes: `effectsInflate` (Task 6), `Keys`/`Defaults` (Task 4), and the style names from research.
- Produces:
  - `class SmokeRowBinder(prefs: SharedPreferences) { fun initialChecked(): Boolean; fun initialIntensity(): Int; fun onChecked(v: Boolean); fun onIntensity(v: Int); fun sliderVisible(checked: Boolean): Boolean }`. This is the view-free logic.
  - `object EffectsHooks { fun install(...): List<HookHandle> }`.

- [ ] **Step 1: Write the failing tests.**
  - `defaultsOnAndSixty`.
  - `toggleWritesKey`.
  - `intensityClampedAndWritten`: −5 → 0, 140 → 100.
  - `sliderHiddenWhenOff`.
- [ ] **Step 2:** Tests fail.
- [ ] **Step 3:** Implement the binder.
- [ ] **Step 4:** Tests pass.
- [ ] **Step 5:** After the Effects layout inflates:
  - Find the row whose label text equals `getString(toggle_contrails_title)`.
  - Build a sibling row with the same styles (copy the `LayoutParams`, background, padding and text appearance from the Contrails row's children). Give it the label "Chimney Smoke", `ChimneyIcon` tinted with the Contrails icon's `imageTintList`, and a new `MaterialSwitch` created with the switch style's `ContextThemeWrapper`.
  - Add a `Slider` built with the app's slider style (0..100, step 1, the same margins as in `scenes_layout`), labelled "Smoke intensity". Insert the row right after Contrails and the slider under it.
  - Bind both through `SmokeRowBinder`.
  - If the Contrails row isn't found, insert nothing and log it.
- [ ] **Step 6:** CI is green. Add "Effects row" to the device checklist.
- [ ] **Step 7:** Commit "Chimney Smoke switch and slider in Effects".

### Task 10: Release v0.1.0 for device testing

**Files:**
- Modify: `README.md` (what it does, install steps, the shared-key one-time uninstall note, the device checklist, how to send screenshots and logs), `gradle.properties` (confirm `version.code` was bumped with every target change)

- [ ] **Step 1:** Push branch `cabin-smoke`. Confirm CI is green and the signed debug APK artifact exists.
- [ ] **Step 2:** Tell the user that everything is compile-verified only. Ask them to install it, go through the checklist, and send screenshots of each wooded scene plus `logcat -s ChillCabin`. Placement and shader tuning follow from those, using hot reload.
