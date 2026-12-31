# ADR: WebView Scroll Isolation & Verify Modal Isolation

Status: Accepted (v0.1.8)

## Context
User reports:
- Captcha/slider puzzle appears when accessing profile.
- Video page sometimes becomes unscrollable; returning to FYP also freezes scrolling.
- GitHub Release tag showed `v0.1.7` while installed APK reported `0.1.5`.
Root cause: missing isolation of auth/verify modals from injected DOM/CSS, missing deterministic scroll isolation/reset when toggling Watch View / FYP shells, and missing Gradle version override in `.github/workflows/release.yml`.

## Decision
1. Implement verify modal & scroll isolation in `TikTokScriptBuilder.kt`:
   - Add `installScrollIsolation()` at document-start capture phase to isolate `#feurtok-yt-shell` and `#feurtok-watch-shell` touch/wheel events while explicitly excluding verify/captcha containers (`VERIFY_EXCLUSION_SEL` / `VERIFY_MODAL_SELECTOR`) and skipping captcha/verify iframes (`window.self !== window.top`).
   - Use `:not(.isolated-module)` / `:not(.isolated-module *)` guards in injected CSS to exempt verify modals, and mark detected modals via `markIsolatedVerifyModals()`.
   - Implement `ensureShellScrollable(shell)`, `closeWatchView()` (wrapped in `try...finally` with compositor reflow and `requestAnimationFrame` restore), `window.__feurtokHandleBack()`, and `window.__feurtokResetScrollIsolation()`.
2. Implement native verification & scroll reset hooks in `MainActivity.kt` & `FeurWebView.kt`:
   - Wire `FeurTokJsBridge.onVerificationCompleted()` to `flushWebViewCookies()` with `VERIFICATION_RELOAD_COOLDOWN_MS` and `isAlreadyOnProfileUrl()` guard (preventing unbounded reload loops).
   - Call `resetScrollIsolation()` (invoking `window.__feurtokResetScrollIsolation()`) in `onPageFinished()`, and invoke `window.__feurtokHandleBack()` before `webView.goBack()`.
   - Keep `FeurWebView` vertical scroll pass-through while locking horizontal pan (`lockHorizontalScroll = true`).
3. Version parity:
   - Synchronize `app/build.gradle.kts` defaults (`versionCode = 9`, `versionName = "0.1.8"`) with optional `-Pfeurtok.versionName` / `-Pfeurtok.versionCode` overrides.
   - Pass overrides in `.github/workflows/release.yml` and verify `output-metadata.json` parity against `${TAG#v}`.

## Consequences
Positive: fixes all three field regressions, complies with learned WebView browser hygiene (`proj-f1d27a24`), Desktop UA surface compatibility (`proj-9781b37d`), and release version parity (`proj-3afe50ff`).
Negative: requires careful DOM selector maintenance and physical-device verification on Gate #2 (profile captcha, watch-to-FYP scroll, and APK upgrade install).

## References
- PRD v0.1.7 / v0.1.8
- Learned rule `proj-f1d27a24`: isolate auth/verify modals from DOM/CSS injection & flush cookies deterministically.
- Learned rule `proj-9781b37d`: preserve Clean Desktop Chrome UA for www.tiktok.com.
- Learned rule `proj-3afe50ff`: version parity via Gradle property override.
