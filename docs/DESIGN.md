# FeurTok Design System

FeurTok shares the same Material 3 Expressive monochrome dark visual language as FeurTube (`MonochromeTokens.kt` and `ExpressiveSwitch.kt`), extending it into the injected YouTube-style FYP grid and Watch View (`TikTokScriptBuilder.kt`).

## Palette

- `SURFACE`: `#0E0E0E` — Base page background, top/bottom chrome, and grid backdrop.
- `SURFACE_CONTAINER`: `#1B1B1B` — List rows, video cards, pagination bar, and modal cards.
- `SURFACE_CONTAINER_HIGH`: `#262626` — Tonal pills, raised controls, timer pill.
- `ON_SURFACE`: `#F4F4F4` — Primary labels, video titles, and glyphs.
- `ON_SURFACE_VARIANT`: `#ABABAB` — Secondary metadata, creator handles, and section headers.
- `OUTLINE`: `#757575` — Unchecked control borders and thumbs.
- `OUTLINE_VARIANT`: `#3A3A3A` — Subtle 1dp dividers and card strokes.
- `PRIMARY`: `#FFFFFF` — Monochrome accent for filled buttons, active tab pills, active filter chips, and checked switches.
- `ON_PRIMARY`: `#101010` — Foreground text/icons on white accents.

## Layout & Geometry

- **YouTube-style FYP Grid**: 2-column thumbnail grid on portrait phones, scaling to 3–4 columns on landscape/tablet (or 1-column YouTube mobile style via Settings). Explicit pagination controls replace infinite scrolling.
- **Watch View**: Single-video player with playback controls and a finite "Rekomendasi Selanjutnya" list stacked below in portrait and docked as a 36% sidebar on wide screens (`>= 780px`).
- **Connected list groups**: `MonochromeTokens.sealGroup(...)` applies `24dp` outer corner radius, `4dp` inner joints, and `3dp` vertical spacing between rows.
- **Edge-to-edge safety**: System status bar, display cutout, and three-button/gesture navigation bar insets are handled dynamically via `WindowInsetsCompat`.
