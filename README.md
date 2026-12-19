# Chill Cabin

An LSPosed module for Chill Live Wallpaper (`com.chilllive.chillwallpaperproject`) that draws
weather- and temperature-driven chimney smoke from a hidden cabin in the wooded scenes.

No module UI. The switch and slider are injected into the app's own Effects screen.
Scope is fixed to the wallpaper app. Design: `docs/superpowers/specs/2026-12-19-cabin-smoke-design.md`.

Build (CI does this on every push): `./gradlew :app:testDebugUnitTest :app:assembleDebug`
