# Chill Cabin

An LSPosed module for Chill Live Wallpaper that adds a thin plume of chimney smoke from a hidden
cabin in the wooded scenes. There is no module UI: the switch and slider appear inside the app's
own Effects screen. In December it also adds a Christmas star and a small nativity. Designs: `docs/superpowers/specs/`.

## What it does

Smoke appears only in **Mount Fuji (Forest)**, **Mount Fuji (Lake)**, **High Peaks** and
**Jagged Mountains**. Dunes, Monoliths, Celestial Haven, Sky, Chill Hills and Aurora Shallows show
none.

- Temperature drives the amount. Cold: thick smoke. Cool: medium, with bumps in the morning and
  evening. Warm: only thin wisps at breakfast, lunch and supper.
- Wind leans and stretches the plume. Rain thins and shortens it; snow makes it fuller and
  steadier. It takes its colour from the light of the scene: palette, season, haze and weather.
- With manual weather (no live temperature) it follows the season instead.
- Battery saver freezes the smoke in place.
- In the app's Effects screen, after Contrails, there is a **Chimney Smoke** switch and a
  **Smoke intensity** slider (0 to 100).

## Nativity star (December)

In Fuji Forest, High Peaks and Jagged, at night, on the left side of the screen:

- **Dec 1:** a faint star appears. It grows a little every night, to full on Dec 18.
- **Dec 18:** its light first reaches a small stable with Mary, Joseph and Jesus on the far hill, and
  grows to full on Dec 24.
- **Dec 31** is the last night.
- The app's own small Christmas star (Dec 24 to 27) is hidden while this one shows.

The app reshuffles its hills each time it builds a scene, so the module measures them and puts the
stable on flat ground on the far hill, or on the next one when nearer hills and trees cover that. The **Nativity Star** switch is below the smoke rows.

Preview without a phone: `python3 tools/preview/nativity_preview.py SCREENSHOT OUT.png` runs the
module's own shaders and artwork.

## When you won't see smoke

The switch is on and intensity is 100 (full) by default. How much smoke there is depends on temperature
and time of day, so an empty sky is often correct:

- **Cold (5 °C or below):** smoke all day.
- **Cool (8 to 15 °C):** medium, heavier in the morning (about 06:00 to 08:30) and evening
  (about 18:00 to 19:30).
- **Warm (18 °C or above):** only thin wisps around 07:00 to 08:00, 12:00 to 13:00 and 18:00 to
  19:00. Nothing at other times.
- Between those bands (5 to 8 °C, 15 to 18 °C) it blends from one to the next.
- **No live temperature** (manual weather, or before the first fetch): it follows the season from
  the date and your hemisphere. Winter behaves like cold, spring and autumn like cool, summer like
  warm (meal-time wisps only).
- **Night:** the plume is fainter, about two thirds of its daytime strength, and moonlit blue.
- **Scenes:** only Mount Fuji (Forest), Mount Fuji (Lake), High Peaks and Jagged Mountains.
- The switch off, or intensity 0, shows nothing.

## Requirements

- LSPosed (or a manager) supporting libxposed API 102.
- Chill Live Wallpaper (`com.chilllive.chillwallpaperproject`). Researched against 2.1.2 and 1.2.7.6; 1.2.7.6 was run on one device (Vector).
  Other versions are resolved again at first start; features that cannot be found switch off with a
  log line.

## Install

1. Open the latest green run of the `main` branch under Actions
   (https://github.com/ih8legal/Chill-LWP-/actions) and download the APK artifact.
2. Install the APK.
3. Enable **Chill Cabin** in the LSPosed manager. The scope is fixed to the wallpaper app.
4. Re-apply the wallpaper (or reboot) so the module loads. Force-stopping Chill Live Wallpaper
   also works, but it resets the live wallpaper, so you must then apply it again.

Signing: CI signs with the shared signing key when the `KEYSTORE_*` repository secrets exist, and
with a debug key otherwise. Switching between the two requires one uninstall, then install and
enable again.

Build (CI does this on every push): `./gradlew :app:testDebugUnitTest :app:assembleDebug`

## On-device checklist

Seen on a device so far: Fuji Forest by day and night, light wind, the Effects row and hot reload.
The other scenes, rain, strong wind, warm days and battery use are not checked yet.

1. Install the APK, enable **Chill Cabin** in LSPosed (scope is fixed to Chill Live Wallpaper),
   then re-apply the wallpaper or reboot so the module loads. (Force-stopping the app also works
   but resets the live wallpaper; apply it again afterwards.)
2. Start a capture: `adb logcat -s ChillCabin`. Expect `ChillCabin loaded …`, then
   `targets resolved by DexKit …` (first start) or `targets from cache …`, then
   `smoke hooks installed (6)`.
3. Open each wooded scene in turn (Fuji Forest, Fuji Lake, High Peaks, Jagged). Each should log
   `scene <id> … placement=true` and, once smoke is actually drawn, `first draw …`. A thin plume should rise from behind
   the nearest trees. Switch to Dunes or Monoliths: the plume disappears (`placement=false`).
4. Swipe across the home-screen pages: the plume must stay pinned to the same spot on the hills
   (it scrolls with the nearest layer) and repeat seamlessly across the layer tiles.
5. Toggle battery saver (the app's own Battery Saver option, or phone battery saver with the
   app's "follow phone" option on): the smoke freezes in place within about 6 seconds (phone battery saver is read at a throttled
   rate), and moves again when saver is off. It must not vanish.
6. Open the wallpaper preview (in the app or the system picker) while the home-screen wallpaper
   is running: both show smoke, and closing the preview does not break the home screen. Look
   for one `smoke GL ready for renderer …` line per renderer.
7. Wind: on a windy day the plume should lean the same way as the app's own clouds and rain.
   The `wind raw …` debug line records the raw values; send it if the lean looks reversed.
8. Effects row: open the app's Effects screen. A "Chimney Smoke" row (chimney icon, switch) sits
   right after Contrails, with a "Smoke intensity" slider (0 to 100) under it, styled like its
   neighbours. Check: the switch follows the app's accent colours (also after changing the accent
   or day/night), turning it off hides the slider and the plume vanishes on the next frame, the
   slider changes the plume live, a second visit to the screen shows one row only, and the values
   survive a restart. Expect `effects hooks installed` and `effects row injected after Contrails`;
   `effects row skipped` names what was missing.
9. Any line containing `smoke off` names what failed; the wallpaper itself must keep running.

## How to report back

- Screenshots of each wooded scene. Note where the smoke appears and where it should be.
- The output of `adb logcat -s ChillCabin`. The useful one-time lines are the resolver results
  (`targets resolved by DexKit` / `targets from cache`), `first draw`, `wind raw` and
  `slider listener adder`.

Hot reload is on, so placement and shader tuning is fast: rebuild, install, and the app picks up
the change without a restart. The old generation retires itself lazily: its pref listener closes on
its next callback after the new one has removed the old hooks.
