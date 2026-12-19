# Chill Cabin

An LSPosed module for Chill Live Wallpaper (`com.chilllive.chillwallpaperproject`) that draws
weather- and temperature-driven chimney smoke from a hidden cabin in the wooded scenes.

No module UI. The switch and slider are injected into the app's own Effects screen.
Scope is fixed to the wallpaper app. Design: `docs/superpowers/specs/2026-12-19-cabin-smoke-design.md`.

Build (CI does this on every push): `./gradlew :app:testDebugUnitTest :app:assembleDebug`

## Where the smoke appears

Cabins sit only in the scenes with a tree line: **Mount Fuji (Forest)**, **Mount Fuji (Lake)**,
**High Peaks** and **Jagged Mountains**. Dunes, Monoliths, Celestial Haven, Sky, Chill Hills and
Aurora Shallows show no smoke.

## On-device checklist

Nothing below has been seen running yet; please send the logcat with any report.

1. Install the APK, enable **Chill Cabin** in LSPosed (scope is fixed to Chill Live Wallpaper),
   then force-stop the wallpaper app (or reboot) so the module loads.
2. Start a capture: `adb logcat -s ChillCabin`. Expect `ChillCabin loaded …`, then
   `targets resolved by DexKit …` (first start) or `targets from cache …`, then
   `smoke hooks installed (6)`.
3. Open each wooded scene in turn (Fuji Forest, Fuji Lake, High Peaks, Jagged). Each should log
   `scene <id> … placement=true` and, once, `first draw …`. A thin plume should rise from behind
   the nearest trees. Switch to Dunes or Monoliths: the plume disappears (`placement=false`).
4. Swipe across the home-screen pages: the plume must stay pinned to the same spot on the hills
   (it scrolls with the nearest layer) and repeat seamlessly across the layer tiles.
5. Toggle battery saver (the app's own Battery Saver option, or phone battery saver with the
   app's "follow phone" option on): the smoke freezes in place within about a second, and moves
   again when saver is off. It must not vanish.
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
