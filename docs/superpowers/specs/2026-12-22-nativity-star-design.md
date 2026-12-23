# Nativity star

A Christmas star that grows through December and, in the week before Christmas, shines a light down
on a small nativity in the background. Asked for by the user on 2026-12-22.

## Decided by the user
- The star appears on Dec 1 and slowly gets brighter. Seven days before Christmas its light shines
  down on a nativity silhouette. Everything is gone on Jan 1.
- Star on the bigger end, nativity small. Only a stable, Mary, Joseph and Jesus.
- Placement A, the far hill, but much smaller than the 13 % mockup: 3 % of the screen width, picked on
  the phone with a temporary slider.
- A switch to test it.

## Our calls (shown to the user with the mockups)
- Star full on Dec 18; light from Dec 18, full on Dec 24; both full through Dec 31.
- Night only, following the app's own sunrise and sunset timing.
- The app's own small star (nights of Dec 24 to 27, near the clock) is hidden while ours shows.
- On the left, across from the smoke, clear of centred app names. Star and nativity share one x, so
  the light always falls straight down, also while scrolling.
- The stable stands on the hill as measured on the device: the app shuffles its four hill pictures
  and stretches each to a random height for every scene it builds, so no fixed height can work.
- It stays on the far hill when no nearer hill or tree covers it, else it steps forward to the next
  hill, in front of that hill's trees (asked for in Jagged, where the far hill is low; the same
  happens now and then in the other two scenes).
- Fuji Lake has none: it has no far hill and nobody here can see that scene.

## Approaches considered
- **Quads in the app's own draw loop (chosen):** the star goes behind mountains and nearer clouds,
  the nativity behind nearer hills. Uses the two calls the smoke already hooks.
- **Overlay after the frame:** simpler, but the star would sit in front of everything.
- **Bitmaps for star and light:** big textures for what a few lines of shader do; only the stable and
  figures are a texture, drawn from path data at its exact pixel size.
