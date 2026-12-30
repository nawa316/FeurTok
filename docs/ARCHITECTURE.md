# FeurTok Technical Architecture & ADRs

**Project:** FeurTok (`proj-44a26f0f`)  
**Scope:** Profile Left Sidebar Fix, FYP Scroll-Lock Fix, and Apple Liquid Glass Dark Mode Redesign  
**Target Platform:** Android (`minSdk = 26`, `compileSdk = 35`, `targetSdk = 35`), Kotlin, AndroidX WebKit, WebView JS/CSS (`tiktok.com`)

---

## 1. Tech Stack & Version Guardrails

- **Android Native UI:** Kotlin + programmatic Android View hierarchy (`AppCompatActivity`, `LayerDrawable`, `GradientDrawable`, `RippleDrawable`). **No** third-party UI/blur libraries added.
- **WebView Runtime:** AndroidX `WebViewCompat` (`DOCUMENT_START_SCRIPT`) injecting pure ES2020 JavaScript and standard CSS3 (no CSS preprocessor or external framework such as Tailwind).
- **Backward Compatibility Guardrail:** Every Android API 28+ (`outlineSpotShadowColor`) and API 31+ (`FLAG_BLUR_BEHIND` / `blurBehindRadius`) call MUST be wrapped in `Build.VERSION.SDK_INT >= Build.VERSION_CODES.P` / `Build.VERSION_CODES.S` guards with a `try/catch` fallback (EC-03).
- **CSS Specificity Migration Guardrail:** Legacy `forcePureDark` rules in `TikTokScriptBuilder.buildCss()` use `!important` heavily on TikTok's DOM. To prevent `forcePureDark` from overriding Liquid Glass translucency or `backdrop-filter`, all legacy dark background overrides MUST exclude FeurTok's own shells and glass classes via `:not(#feurtok-yt-shell):not(#feurtok-watch-shell):not([class*="ft-glass"])` and keep zero-specificity `:where(...)` scoping wherever TikTok host selectors are reset.

---

## 2. Parallel File Ownership Matrix

To allow `ui-ux`, `frontend`, and `mobile` to execute concurrently without merge conflicts:

| Task | Owner | Owned Files (Exclusive Write) |
|---|---|---|
| **T-01** | `ui-ux` | `docs/DESIGN.md` |
| **T-02** | `architect` | `docs/ARCHITECTURE.md` |
| **T-03a** | `frontend` | `app/src/main/java/com/feurtok/app/core/TikTokScriptBuilder.kt`, `app/src/test/java/com/feurtok/app/core/RequestFilterAndScriptTest.kt` |
| **T-03b** | `mobile` | `app/src/main/java/com/feurtok/app/ui/MonochromeTokens.kt`, `app/src/main/java/com/feurtok/app/MainActivity.kt`, `app/src/main/java/com/feurtok/app/ui/SettingsDialog.kt`, `app/src/main/java/com/feurtok/app/ui/FloatingTimerPill.kt`, `app/src/main/java/com/feurtok/app/ui/ExpressiveSwitch.kt`, `app/src/main/java/com/feurtok/app/web/FeurWebView.kt`, `app/src/main/res/values/themes.xml` |
| **T-04** | `qa-tester` | QA verification reports & regression checks (no production code edits) |
| **T-05** | `devops` | `.github/workflows/build.yml` verification, git commit, push, PR |

---

## 3. ADR-001: Profile Left Sidebar Removal & Full-Width Mobile Layout

### Context & Root Cause
FeurTok intentionally uses a desktop Chrome User-Agent so TikTok serves full feed JSON payloads. On Profile routes (`/@username`, `/profile`), TikTok renders a `240px` desktop left sidebar and applies a matching left offset via CSS classes (and sometimes CSS Grid tracks).
- Current CSS only hides `[data-e2e="nav-sidebar"]`, `[class*="DivSideNavContainer"]`, and `[class*="SideNavContainer"]`, missing hashed/obfuscated sidebar containers (`<aside>`, `<nav>`, `[class*="Sider"]`, `[class*="SideNav"]`, `[class*="LeftBar"]`).
- Current `enforceProfileMobileWidth()` only inspects inline `el.style.marginLeft` / `el.style.paddingLeft`, missing class-driven computed offsets.

### Decision
Implement a **Two-Layer Defense** in `TikTokScriptBuilder.kt`:

1. **Layer 1 — Expanded Static CSS (`buildCss`)**:
   - Hide desktop sidebar and header variants unconditionally:
     `[data-e2e="nav-sidebar"]`, `[data-e2e="side-nav"]`, `[class*="DivSideNav"]`, `[class*="SideNav"]`, `[class*="Sider"]`, `[class*="LeftNav"]`, `[class*="LeftBar"]`, `[class*="DivHeaderWrapper"]`, `[data-e2e="top-header"]`, plus `html.feurtok-profile-page aside` and `html.feurtok-profile-page nav:not([role="tablist"])`.
   - On `html.feurtok-profile-page`, enforce `margin-left: 0 !important; padding-inline-start: 0 !important; width: 100% !important; max-width: 100% !important; min-width: 0 !important;` on `#app`, `main`, `#main-content-others_homepage`, and layout wrappers.
   - Preserve the 3-column symmetric video grid (`grid-template-columns: repeat(3, minmax(0, 1fr)) !important;`) exclusively on `[data-e2e="user-post-item-list"]`, `[data-e2e="user-liked-item-list"]`, `[data-e2e="favorites-item-list"]`, and `[data-e2e="user-repost-item-list"]` (AC-03).

2. **Layer 2 — Structural & Computed-Style JS Enforcement (`enforceProfileMobileWidth()`)**:
   - **Anchor-Based Sidebar Detection:** Locate navigation anchors (`[data-e2e="nav-foryou"]`, `[data-e2e="nav-following"]`, `[data-e2e="nav-explore"]`, `[data-e2e="nav-live"]`, `[data-e2e="nav-upload"]`, `a[href="/foryou"]`, `a[href="/following"]`) outside FeurTok shells. Walk up at most 6 ancestors (stopping before `body`, `#app`, `#main-content-others_homepage`) to find the left-rail container (`rect.left <= 12 && rect.width >= 48 && rect.width <= 340`) that does **not** contain profile content (`[data-e2e="user-title"]`, `[data-e2e="user-post-item-list"]`, `[data-e2e="user-avatar"]`), and mark `data-feurtok-hidden="1"` + `display: none !important`.
   - **Geometric Left-Rail Fallback (EC-01):** Check bounded structural candidates (`aside, nav, [role="navigation"], #app > div, #app > div > div, main > div`). If `rect.left <= 8 && rect.width >= 140 && rect.width <= 320 && rect.height >= vh * 0.5` and it contains no profile content, hide it.
   - **Computed-Style Offset Normalization (AC-02):** Using `window.getComputedStyle(el)` on bounded layout containers (`#app, main, #main-content-others_homepage, #app > div, #app > div > div, main > div, [class*="Layout"], [class*="Container"]`):
     - If `parseFloat(cs.marginLeft) >= 40` -> `el.style.setProperty('margin-left', '0px', 'important')`.
     - If `parseFloat(cs.paddingLeft) >= 40` -> `el.style.setProperty('padding-left', '10px', 'important')` (or `0px` on outer wrappers).
     - If `cs.display === 'grid'` and the element is not a `user-*-item-list` and `cs.gridTemplateColumns` has a left rail track (`>= 120px` and `<= 340px`) followed by another track -> `el.style.setProperty('grid-template-columns', 'minmax(0, 1fr)', 'important')`.
     - If `parseFloat(cs.minWidth) > vw` or `parseFloat(cs.width) > vw` -> clamp to `min-width: 0px`, `width: 100%`, `max-width: 100%`.

### Trade-offs
- Scanning bounded structural selectors instead of `querySelectorAll('*')` avoids layout thrashing during periodic sweeps while still catching obfuscated React wrappers.

---

## 4. ADR-002: FYP Scroll-Lock Elimination & Watch View Lifecycle

### Context & Root Cause
After opening and closing multiple videos in FYP, vertical scrolling in `#feurtok-yt-shell` freezes. Root causes identified in `TikTokScriptBuilder.kt`:
1. `renderShell()` unconditionally rewrites `shell.innerHTML = ...` on every `window.__feurtokSweep()` and background `addItems()`, destroying the Android Chromium compositor scroll layer inside a `position: fixed; overflow-y: auto` container.
2. `window.__feurtokSweep()` unconditionally calls `renderWatchShell()` when `state.watchVideo` is set, recreating `<video>` mid-playback.
3. `openWatchView()` does not save `#feurtok-yt-shell.scrollTop`; `closeWatchView()` does not release `<video>` decoders, does not restore `scrollTop`, and does not re-assert `overflow-y: auto; touch-action: pan-y; pointer-events: auto`.
4. `#feurtok-yt-shell` and `#feurtok-watch-shell` omit explicit `height: 100% !important; touch-action: pan-y !important; overscroll-behavior-y: contain !important;`.

### Decision

1. **Render-Signature Diffing in `renderShell(force = false)` (AC-04):**
   - Track `state.lastShellSignature` and `state.savedGridScrollTop`.
   - Compute signature from: `feedKey`, `feed.page`, `pageSize`, `state.durationFilter`, `cfg.singleColumn`, `cfg.hideVanityCounts`, `feed.loadingNext`, `needsLogin`, `hasFullNextPage`, and the active page item IDs + cover presence (`pageItems.map(i => i.id + ':' + (i.cover ? '1' : '0')).join(',')`).
   - If `!force && shell.childElementCount > 0 && state.lastShellSignature === sig`: **skip `shell.innerHTML` rewrite**, only ensuring `shell.style.display = 'block'`, `shell.style.pointerEvents = 'auto'`, and `updateRouteClasses()`.
   - When a re-render IS required on the same page (e.g., background `addItems()` fills remaining cards), preserve `const prevScroll = shell.scrollTop` and restore it immediately after updating `innerHTML`. Reset `scrollTop = 0` only on explicit page navigation or filter changes.

2. **Watch View Signature Diffing & Clean Lifecycle (AC-05, AC-06, EC-02):**
   - Track `state.lastWatchSignature`.
   - In `openWatchView(item)`:
     - Save `state.savedGridScrollTop = ytShell.scrollTop || 0` **only when `!state.watchVideo`** (so tapping "Rekomendasi Selanjutnya" inside Watch View preserves the original grid scroll position).
     - Release any active `<video>` before switching items (`v.pause(); v.removeAttribute('src'); v.load();`).
     - Reset `state.lastWatchSignature = ''`, set `state.watchVideo = item`, call `notifyBridgeWatchState(true)`, `updateRouteClasses()`, and `renderWatchShell(true)`.
   - In `renderWatchShell(force = false)`:
     - Compute `watchSig` from `item.id`, `cfg.blockRelated`, `cfg.hideVanityCounts`, and `upNext` item IDs.
     - If `!force && shell && shell.childElementCount > 0 && state.lastWatchSignature === watchSig`: return immediately without touching `<video>` or DOM.
   - In `closeWatchView()`:
     - Always find and clean up `#feurtok-watch-shell` even if `state.watchVideo` is already null (prevents orphaned overlays in EC-02).
     - Release `<video>` (`pause()`, `removeAttribute('src')`, `load()`) before `el.remove()`.
     - Reset `state.watchVideo = null`, `state.lastWatchSignature = ''`, call `notifyBridgeWatchState(false)`, blur `document.activeElement`, call `updateRouteClasses()` and `renderShell()`.
     - Restore `#feurtok-yt-shell` scrollability (`overflow-y: auto !important`, `touch-action: pan-y !important`, `pointer-events: auto !important`) and restore `scrollTop = state.savedGridScrollTop` synchronously and in `requestAnimationFrame`.

3. **CSS Scroll & Route Class Synchronization (EC-05):**
   - Add `height: 100% !important; touch-action: pan-y !important; overscroll-behavior-y: contain !important;` to `#feurtok-yt-shell` and `#feurtok-watch-shell`.
   - Ensure `updateRouteClasses()` runs on every route transition, `openWatchView()`, `closeWatchView()`, and `nativeBypass` toggle so `html.feurtok-shell-open` never remains stuck on Search/Profile/Login pages.

4. **Native `FeurWebView.kt` Vertical Scroll Safety:**
   - Keep `lockHorizontalScroll = true` restricting ONLY `x` / `deltaX` to `0` in `scrollTo`, `scrollBy`, and `overScrollBy`, while always passing `y` / `deltaY` / `scrollRangeY` / `maxOverScrollY` through unmodified.
   - Ensure `isVerticalScrollBarEnabled = true` and never intercept vertical touch gestures.

---

## 5. ADR-003: Apple Liquid Glass Dark Mode Architecture (API 26–35 + WebView)

### Visual & Contrast Contract (AC-07, AC-08, AC-09, EC-04)
- **Dark-Mode Comfortable Palette:** Deep cool-obsidian canvas (`#07080B` -> `#0D1017`) with low-saturation translucent frosted glass surfaces so both normal dark mode and `Grayscale` mode (EC-04) maintain WCAG AA contrast (`>= 4.5:1` body text, `>= 3:1` UI controls).
- **Primary Text:** `#F2F5FA` (`> 14:1` on dark glass).
- **Secondary Text:** `#A8B3C5` / `rgba(242, 245, 250, 0.72)` (`> 7.5:1` on dark glass).
- **Primary Glass Pill Accent:** `#F5F7FA` fill with `#0B0E14` ink (`> 17:1`).

### WebView CSS Token Contract (`TikTokScriptBuilder.kt`)
Define CSS custom properties on `:root`:
- `--ft-canvas: #07080B`
- `--ft-canvas-elevated: #0D1017`
- `--ft-glass-bg: rgba(24, 28, 38, 0.64)`
- `--ft-glass-bg-elevated: rgba(34, 40, 54, 0.74)`
- `--ft-glass-bg-subtle: rgba(18, 22, 30, 0.50)`
- `--ft-glass-border: rgba(255, 255, 255, 0.16)`
- `--ft-glass-border-strong: rgba(255, 255, 255, 0.24)`
- `--ft-glass-highlight: rgba(255, 255, 255, 0.20)`
- `--ft-glass-shadow: 0 12px 32px rgba(0, 0, 0, 0.45), 0 2px 8px rgba(0, 0, 0, 0.30)`
- `--ft-glass-blur: blur(20px) saturate(180%)`
- `--ft-glass-blur-sm: blur(14px) saturate(160%)`

Every glass surface MUST include:
- Both `backdrop-filter` and `-webkit-backdrop-filter`.
- Specular hairline border (`1px solid var(--ft-glass-border)`) + inner top highlight (`box-shadow: inset 0 1px 0 var(--ft-glass-highlight), var(--ft-glass-shadow)`).
- `@supports not ((backdrop-filter: blur(1px)) or (-webkit-backdrop-filter: blur(1px)))` fallback raising glass background opacity to `rgba(24, 28, 38, 0.90)` for WebViews without hardware backdrop blur (EC-03).

### Native Android Liquid Glass Architecture (`MonochromeTokens.kt`, API 26–35)
- **Preserve all existing public symbols** in `MonochromeTokens` (`SURFACE`, `SURFACE_CONTAINER`, `SURFACE_CONTAINER_HIGH`, `ON_SURFACE`, `ON_SURFACE_VARIANT`, `OUTLINE`, `OUTLINE_VARIANT`, `PRIMARY`, `ON_PRIMARY`, `RIPPLE`, `roundedSurface`, `cardBackground`, `sealGroup`, etc.) while updating their palette values and adding Liquid Glass builders:
  - `CANVAS_DEEP = 0xFF07080B.toInt()`
  - `GLASS_FILL = 0xB8181C26.toInt()`
  - `GLASS_FILL_ELEVATED = 0xCC222836.toInt()`
  - `GLASS_FILL_CHROME = 0xD90E1118.toInt()`
  - `GLASS_BORDER = 0x2EFFFFFF`
  - `GLASS_BORDER_STRONG = 0x42FFFFFF`
  - `GLASS_SPECULAR_TOP = 0x38FFFFFF`
  - `GLASS_SPECULAR_BOTTOM = 0x08FFFFFF`
  - `GLASS_SCRIM = 0xB305060A.toInt()`
- **Layered Glass Drawable (`glassSurface(...)` & `glassCardBackground(...)`):**
  - Built with `LayerDrawable` (100% compatible with API 26–35):
    1. Translucent fill `GradientDrawable` (`fillColor`).
    2. Top-to-bottom specular highlight `GradientDrawable` (`GLASS_SPECULAR_TOP` -> `Color.TRANSPARENT` -> `GLASS_SPECULAR_BOTTOM`) inset by `1px`.
    3. Luminous hairline stroke `GradientDrawable` (`1dp` in `strokeColor`).
    4. Optional `RippleDrawable` wrapper for clickable controls.
  - Soft elevation shadows via `view.elevation = dpF(context, 8f–10f)` plus API 28+ `outlineAmbientShadowColor` / `outlineSpotShadowColor` guarded by `Build.VERSION.SDK_INT >= Build.VERSION_CODES.P`.
- **Optional Window Blur (`applyWindowBlurIfSupported(window, radiusPx)`):**
  - Strictly guarded with `if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)` + `try/catch` setting `FLAG_BLUR_BEHIND` and `window.attributes.blurBehindRadius = radiusPx`. Gracefully no-ops on API 26–30 (EC-03).

---

## 6. Verification & Code Review Contract

### Unit Test Requirements (`RequestFilterAndScriptTest.kt`)
T-03a must keep all existing tests passing (updating `#0E0E0E` assertions only if intentionally replaced by `--ft-canvas` / `#07080B`, or preserving `#0E0E0E` compatibility where appropriate) and add tests covering:
1. **Profile Sidebar Fix (AC-01, AC-02, EC-01):** Script contains `getComputedStyle`, `nav-foryou`, geometric left-rail detection, and expanded sidebar CSS selectors (`SideNav`, `Sider`, `LeftBar`, `aside`).
2. **FYP Scroll-Lock Fix (AC-04, AC-05, AC-06, EC-02):** Script contains render-signature diffing (`lastShellSignature`, `lastWatchSignature`), scroll restoration (`savedGridScrollTop`), `touch-action: pan-y`, `overscroll-behavior-y: contain`, and `<video>` decoder cleanup on `closeWatchView`.
3. **Liquid Glass CSS (AC-07, EC-03):** CSS contains `--ft-glass-bg`, `backdrop-filter`, `-webkit-backdrop-filter`, `@supports not`, and specular inner highlight (`inset 0 1px 0`).

### Code Review Checklist Gates (System Architect)
Before approving PRs from `frontend` and `mobile`:
- [ ] All AC-01..AC-09 and EC-01..EC-05 satisfied with zero scope creep.
- [ ] No API 28+/31+ call unguarded by `Build.VERSION.SDK_INT` checks.
- [ ] No `forcePureDark` `!important` rule overrides Liquid Glass translucency on `#feurtok-yt-shell` or `#feurtok-watch-shell`.
- [ ] No unescaped JS/CSS template characters in Kotlin raw string inside `TikTokScriptBuilder.kt`.
- [ ] `FeurWebView` never blocks vertical scroll (`deltaY` / `y`).
- [ ] All unit tests in `RequestFilterAndScriptTest.kt` and CI workflow `.github/workflows/build.yml` pass.
