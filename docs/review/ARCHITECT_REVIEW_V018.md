# Architect Review: v0.1.8 Scroll Isolation, Verify Modal Isolation, and Version Parity

Status: APPROVED (conditional on physical-device Gate #2)

## Review Scope
Meninjau perbaikan regresi lapangan:
1. Slider puzzle verifikasi muncul saat akses profile.
2. Halaman video terkadang tidak bisa discroll; kembali ke FYP juga terkunci.
3. Paritas versi GitHub Release menunjukkan 0.1.7 sementara APK terinstall 0.1.5.

## Findings
- Version parity: app/build.gradle.kts baseline (versionCode=9, versionName="0.1.8") dan override Gradle property terpasang benar; release.yml memvalidasi output-metadata.json.
- Scroll isolation: TikTokScriptBuilder.kt memasang capture-phase guard touchmove/wheel dengan eksklusi verify modal; closeWatchView menggunakan try...finally dan requestAnimationFrame; onPageFinished memanggil resetScrollIsolation.
- Verify modal isolation: VERIFY_EXCLUSION_SEL dan penandaan .isolated-module menghindari intercept CSS/JS; bridge onVerificationCompleted mem-flush cookie dengan cooldown dan guard isAlreadyOnProfileUrl.
- Security: tidak ada CAPTCHA auto-bypass; ProGuard keep-rule FeurTokJsBridge @JavascriptInterface aktif; host-only allowlist tetap terjaga.
- Testing: 90 static contract tests + 23 JVM unit tests all pass (verified by orchestrator sandbox).

## Conditions
- Physical-device Gate #2 smoke matrix (SM-01..SM-08) wajib dieksekusi sebelum rilis produksi.
- Non-blocking follow-up: `OBS-02` (`versionCode` floor >= 9 & strict `output-metadata.json` check di `.github/workflows/release.yml`) dijadwalkan pada sprint berikutnya (`OBS-01` duplikasi `window.__feurtokResetScrollIsolation`, `BUG-01` duplikasi `MainActivity.kt`, dan `BUG-02` regex `V017ScrollIsolationAndVersionParityTest.kt` telah terverifikasi bersih).

## Conclusion
Tidak ada pelanggaran arsitektur, keamanan, atau kontrak. Approve code review.
