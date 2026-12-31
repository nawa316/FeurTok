# Architecture Review — v0.1.8 Hardening (v0.1.7 Field Regressions)

## Verdict: APPROVED (with non-blocking follow-ups)

### Checklist Verification

1. **Version Parity (GitHub Tag vs Installed APK)** — PASS
   - `app/build.gradle.kts` sets `versionCode = 9`, `versionName = "0.1.8"` and supports `-Pfeurtok.versionCode` / `-Pfeurtok.versionName` overrides.
   - `.github/workflows/release.yml` passes `-Pfeurtok.versionName="$VERSION_NAME"` and `-Pfeurtok.versionCode="$VERSION_CODE"` to `./gradlew assembleRelease` and validates `output-metadata.json` against `${TAG#v}`.
   - Covered by `tests/test_v017_contracts.py::TestVersionParity` and `V017ScrollIsolationAndVersionParityTest.gradleDefaultsMatchReleaseVersion`.

2. **Profile Slider Puzzle / Verification Modal Isolation** — PASS
   - `TikTokScriptBuilder.kt` skips captcha/verify iframes (`window.self !== window.top`), excludes `VERIFY_EXCLUSION_SEL` / `VERIFY_MODAL_SELECTOR` from capture-phase scroll isolation, marks modals with `.isolated-module`, and guards injected CSS with `:not(.isolated-module)` plus explicit `pointer-events: auto !important; touch-action: auto !important; filter: none !important;`.
   - `RequestFilter.kt` preserves host-only allowlist (`isSecurityOrVerificationHost`) and Clean Desktop Chrome UA (`buildDesktopUserAgent`).
   - `MainActivity.kt` & `FeurWebView.kt` wire `FeurTokJsBridge.onVerificationCompleted()` with `flushWebViewCookies()`, `VERIFICATION_RELOAD_COOLDOWN_MS = 10_000L`, and `isAlreadyOnProfileUrl()` guard. ProGuard retains `@JavascriptInterface` methods.

3. **Watch View & FYP Scroll Freeze Prevention** — PASS
   - `TikTokScriptBuilder.kt` implements `installScrollIsolation()`, `ensureShellScrollable()`, `closeWatchView()` (with `try...finally`, inline overflow/touch-action/pointer-events cleanup, compositor reflow, and `requestAnimationFrame` restore), `window.__feurtokHandleBack()`, and `window.__feurtokResetScrollIsolation()`.
   - `MainActivity.kt` invokes `resetScrollIsolation()` in `onPageFinished()` and checks `window.__feurtokHandleBack()` before `webView.goBack()`.

### Non-Blocking Follow-Up Recommendations
- **Dead code cleanup:** Remove the first superseded definition of `window.__feurtokResetScrollIsolation` in `app/src/main/java/com/feurtok/app/core/TikTokScriptBuilder.kt` (L1407–L1413), which is immediately overwritten by the fuller implementation at L1522–L1549.
- **Monotonic `versionCode` & strict metadata gate:** In `.github/workflows/release.yml`, guard `VERSION_CODE` so it never drops below the baseline (`9`) on fresh forks/workflows (`GITHUB_RUN_NUMBER < 9`), and fail explicitly if `output-metadata.json` is missing.
- **Gate #2 Physical Device Smoke Test:** Verify on a physical Android device: (1) Profile tab captcha slider drag & cookie persistence, (2) Watch View scroll -> Back -> FYP scroll, (3) APK upgrade install showing exact tag version.

