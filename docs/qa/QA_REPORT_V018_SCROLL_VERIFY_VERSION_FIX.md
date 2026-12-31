# QA Verification Report: Perbaikan Scroll-Lock Video/FYP, Hygiene Verifikasi Profil, dan Paritas Versi Rilis (v0.1.8)

**Proyek:** FeurTok (`proj-ca29aa8a`)  
**Tahap:** QA Verification (`QA_VERIFICATION`)  
**Author:** QA Tester / Quality Engineer  
**Tanggal:** 2026-12-31  
**Referensi:** [PRD.md](../../PRD.md), [ADR-SCROLL-ISOLATION-VERIFY-MODAL.md](../ADR/ADR-SCROLL-ISOLATION-VERIFY-MODAL.md), [ARCHITECT_REVIEW_V017.md](../review/ARCHITECT_REVIEW_V017.md), [tests/test_qa_contracts.py](../../tests/test_qa_contracts.py), [tests/test_v017_contracts.py](../../tests/test_v017_contracts.py), [tests/test_devops_contracts.py](../../tests/test_devops_contracts.py)

---

## 1. Ringkasan Eksekutif & Status Release Sign-Off

| Metrik | Hasil |
|---|---|
| **Cakupan Acceptance Criteria (v5.0)** | 7 / 7 (`AC-01` .. `AC-07`) terverifikasi |
| **Cakupan Edge Cases / Negatif (v5.0)** | 6 / 6 (`EC-01` .. `EC-06`) terverifikasi |
| **Cakupan Regresi v1.0, v2.0, v3.0 & v4.0** | 46 test QA (`v1.0..v4.0`) + 14 test DevOps + 17 test v0.1.7/v0.1.8 tetap utuh 100% |
| **Total Static Contract Test Suite** | `tests/test_devops_contracts.py` (14) + `tests/test_qa_contracts.py` (59: 14 v1.0 + 11 v2.0 + 12 v3.0 + 9 v4.0 + 13 v5.0) + `tests/test_v017_contracts.py` (17) = **90 test cases** |
| **Cakupan JVM Unit Tests** | `RequestFilterAndScriptTest.kt` (17 test methods) + `V017ScrollIsolationAndVersionParityTest.kt` (6 test methods) = **23 JVM test methods** |
| **Bug Critical / Major** | **0 Critical, 0 Major** (`BUG-01` & `BUG-02` yang ditemukan pada putaran QA pertama telah diperbaiki dan terverifikasi lulus) |
| **Temuan Minor / Non-Blocking Follow-up** | **1 Minor (`OBS-02`)** (`OBS-01` telah diselesaikan) |
| **Batasan Etika & Keamanan** | 0 CAPTCHA solver / auto-bypass; allowlist host-only murni *WebView browser hygiene*; ProGuard keep-rule `@JavascriptInterface` aktif |
| **Rekomendasi Sign-Off** | **APPROVED (Conditional on Gate #2 Physical-Device Smoke Matrix)** — 90/90 static contract tests PASS (`python3 -m unittest discover -s tests -v`, `exit=0`) |

---

## 2. Batasan Lingkungan & Strategi Pengujian

Karena lingkungan sandbox eksekusi lokal tidak menyediakan Android SDK/Gradle runtime (`./gradlew`), perangkat Android fisik untuk simulasi gestur sentuh WebView/compositor, maupun akses jaringan live ke server TikTok / GitHub Actions:
1. **Static Contract Test Suite (`tests/test_qa_contracts.py` — Python 3 stdlib):**
   - Menambahkan suite `TestQAV018ScrollVerifyVersionFixContracts` (13 test methods) yang memverifikasi seluruh `AC-01`..`AC-07` dan `EC-01`..`EC-06` secara deterministik tanpa menghapus atau melemahkan satu pun regression guard v1.0–v4.0 maupun `tests/test_v017_contracts.py`.
   - Memverifikasi parser parity (PyYAML vs Python 3 stdlib fallback) dan DAG `needs` pada seluruh `.github/workflows/*.yml`, kalkulasi kontras WCAG 2.1 AA, negative host-only security tests, serta ProGuard keep-rules untuk `FeurTokJsBridge`.
2. **Audit JVM Unit Tests (`RequestFilterAndScriptTest.kt` & `V017ScrollIsolationAndVersionParityTest.kt`):**
   - Memverifikasi bahwa seluruh kontrak baru (`onVerificationCompleted`, `installScrollIsolation`, `closeWatchView` `try...finally`, `isAlreadyOnProfileUrl`, baseline Gradle `0.1.8`/`9` + override properties) tercakup untuk dijalankan pada GitHub Actions (`build.yml` & `release.yml`).
3. **Mandatory Physical-Device Gate #2 Smoke Matrix (§5):**
   - Uji statis tidak dapat memvalidasi perilaku nyata Android Chromium compositor, respons server TikTok (`verify.tiktok.com`), maupun R8/ProGuard runtime binding; seluruh skenario tersebut dikunci secara objektif pada Gate #2.

---

## 3. Matriks Traceability Pengujian v5.0 (AC-01..AC-07 & EC-01..EC-06)

| ID | Kriteria / Skenario | Artefak Target | Test Case QA (`tests/test_qa_contracts.py`) | Status |
|---|---|---|---|---|
| **AC-01** | `app/build.gradle.kts` menetapkan baseline `versionCode = 9` & `versionName = "0.1.8"` (0 referensi stale `0.1.5`) serta mendukung override `-Pfeurtok.versionCode` & `-Pfeurtok.versionName` dengan fallback aman | `app/build.gradle.kts` | `test_v5_ac01_gradle_version_baseline_and_optional_property_overrides` | PASS |
| **AC-02** | `.github/workflows/release.yml` menurunkan `VERSION_NAME="${TAG#v}"` & `VERSION_CODE="${GITHUB_RUN_NUMBER}"`, meneruskan keduanya ke `./gradlew assembleRelease`, memvalidasi `output-metadata.json` sebelum publish, dan `resolve_release.py` mem-parse `(0, 1, 8)` dengan benar | `.github/workflows/release.yml`, `.github/scripts/resolve_release.py` | `test_v5_ac02_release_workflow_version_parity_and_metadata_gate` | PASS |
| **AC-03** | `TikTokScriptBuilder.buildDocumentStartHookScript()` memasang capture-phase passive guard (`touchmove` & `wheel`) untuk `#feurtok-yt-shell` / `#feurtok-watch-shell`, mengecualikan `VERIFY_EXCLUSION_SEL` + menandai `.isolated-module`, dan melewati iframe captcha/verify | `TikTokScriptBuilder.kt` | `test_v5_ac03_document_start_scroll_isolation_and_verify_exclusion` | PASS |
| **AC-04** | `openWatchView()` menyembunyikan `#feurtok-yt-shell`, `isYtGridActive()` & `nudgeNativeFeedLoader()` berhenti saat `state.watchVideo` aktif, `.ft-player-box`/video memakai `touch-action: pan-y`, `closeWatchView()` memulihkan scroll & reflow dalam `try...finally` + `rAF`, dan `onPageFinished()` memanggil `resetScrollIsolation()` | `TikTokScriptBuilder.kt`, `MainActivity.kt` | `test_v5_ac04_watch_view_single_scroll_container_and_deterministic_recovery` | PASS |
| **AC-05** | `FeurTokJsBridge` mengekspos `@JavascriptInterface fun onVerificationCompleted()`, `MainActivity.kt` mem-flush cookie dengan cooldown `VERIFICATION_RELOAD_COOLDOWN_MS` & guard `isAlreadyOnProfileUrl()`, `TikTokScriptBuilder.kt` memicu sekali per transisi `wasVerifyPresent: true -> false`, dan `openProfileTab()` mencegah reload berulang | `FeurWebView.kt`, `MainActivity.kt`, `TikTokScriptBuilder.kt` | `test_v5_ac05_verification_completed_bridge_cookie_flush_and_profile_reload_guard` | PASS |
| **AC-06** | Seluruh kontrak v0.1.6/v0.1.7 tetap utuh 100%: Clean Desktop Chrome UA, anti-double-navbar, `containsProfileContent`/`containsSearchContent`, Pure Monochrome Dark (0 blur, WCAG AA), host-only allowlist, dan vertical scroll pass-through di `FeurWebView` | `MainActivity.kt`, `FeurWebView.kt`, `RequestFilter.kt`, `TikTokScriptBuilder.kt` | `test_v5_ac06_v016_v017_contracts_preserved_intact` | PASS |
| **AC-07** | Seluruh Static Contract Test Suite (90 test cases), JVM test coverage, parser parity, dan DAG `needs` seluruh `.github/workflows/*.yml` valid 100% | `tests/*.py`, `RequestFilterAndScriptTest.kt`, `V017ScrollIsolationAndVersionParityTest.kt`, `.github/workflows/*.yml` | `test_v5_ac07_jvm_tests_and_all_workflow_dags_ready` + seluruh suite (90 tests) | PASS |
| **EC-01** | Properti Gradle `-Pfeurtok.versionCode` / `-Pfeurtok.versionName` null, kosong, whitespace, atau non-numerik jatuh aman ke `(9, "0.1.8")` | `app/build.gradle.kts` | `test_v5_ec01_negative_blank_or_invalid_gradle_version_properties_fallback_safely` | PASS |
| **EC-02** | Prerelease tag (`v0.1.8-rc.1`) dan auto-bump patch berulang (`v0.1.9`, `v0.1.10`, `v0.1.11`) tetap monoton dan kompatibel dengan `UpdateChecker.isNewerVersion()` | `.github/scripts/resolve_release.py`, `UpdateChecker.kt` | `test_v5_ec02_negative_prerelease_and_repeated_patch_bumps_update_checker_compat` | PASS |
| **EC-03** | Buka-tutup Watch View berulang & tombol Back sistem membersihkan seluruh `#feurtok-watch-shell` di dalam `try...finally` dan memulihkan scroll FYP | `TikTokScriptBuilder.kt`, `MainActivity.kt` | `test_v5_ec03_negative_repeated_watch_close_and_back_navigation_restores_scroll` | PASS |
| **EC-04** | Urutan pengecekan `VERIFY_EXCLUSION_SEL` mendahului isolasi `#feurtok-yt-shell`/`#feurtok-watch-shell`, CSS mengecualikan `.isolated-module`, dan 0 kode CAPTCHA bypass | `TikTokScriptBuilder.kt`, `MainActivity.kt`, `RequestFilter.kt` | `test_v5_ec04_negative_verify_slider_not_intercepted_by_scroll_isolation_or_css` | PASS |
| **EC-05** | Negative test allowlist host-only menolak domain spoofing/iklan, malformed UA jatuh aman ke Clean Desktop Chrome UA, dan kontras WCAG AA >= 4.5:1 | `RequestFilter.kt`, `MonochromeTokens.kt`, `TikTokScriptBuilder.kt` | `test_v5_ec05_negative_host_only_allowlist_and_desktop_ua_and_wcag_guards` | PASS |
| **EC-06** | `app/proguard-rules.pro` mempertahankan `@android.webkit.JavascriptInterface <methods>;` pada `FeurTokJsBridge` untuk build release (`isMinifyEnabled = true`), serta integritas CI/CD workflow tetap utuh | `app/proguard-rules.pro`, `app/build.gradle.kts`, `.github/workflows/*.yml` | `test_v5_ec06_proguard_keeps_javascript_interface_and_ci_workflows_valid` | PASS |

---

## 4. Daftar Bug & Observasi Non-Blocking

### Bug Critical & Major (Status Terkini: 0 Tersisa — Seluruh Temuan Telah Diperbaiki & Diverifikasi)

1. **`BUG-01` [CRITICAL — RESOLVED]: Duplikasi definisi `isAlreadyOnProfileUrl(handle: String)` dan blok verifikasi duplikat di `MainActivity.kt`**
   - **Akar Masalah:** Sebelumnya terdapat definisi duplikat `private fun isAlreadyOnProfileUrl(handle: String): Boolean` serta deklarasi duplikat `verificationReloadCooldownMs`/`onVerificationCompletedCallback`/`handleVerificationCompleted` di `MainActivity.kt` L89–L115 yang berisiko *Kotlin Conflicting overloads* dan menyebabkan `test_v5_ac05` gagal.
   - **Verifikasi Perbaikan:** Blok duplikat telah dihapus; kini hanya terdapat 1 definisi kanonis `private fun isAlreadyOnProfileUrl(handle: String): Boolean` di [MainActivity.kt](file:///mnt/data/FeurTok/app/src/main/java/com/feurtok/app/MainActivity.kt#L946) (terverifikasi oleh regression guard `count("private fun isAlreadyOnProfileUrl(") == 1` di `tests/test_qa_contracts.py`).

2. **`BUG-02` [MAJOR — RESOLVED]: Regex `\d+L` gagal mencocokkan Kotlin numeric literal `10_000L`**
   - **Akar Masalah:** Regex `VERIFICATION_RELOAD_COOLDOWN_MS\s*=\s*\d+L` di `tests/test_v017_contracts.py` dan `V017ScrollIsolationAndVersionParityTest.kt` tidak mencocokkan karakter underscore `_` pada `10_000L`.
   - **Verifikasi Perbaikan:** Keduanya telah diperbarui ke `[\d_]+L` ([tests/test_v017_contracts.py](file:///mnt/data/FeurTok/tests/test_v017_contracts.py#L94) dan [V017ScrollIsolationAndVersionParityTest.kt](file:///mnt/data/FeurTok/app/src/test/java/com/feurtok/app/core/V017ScrollIsolationAndVersionParityTest.kt#L136)) dan 90/90 static contract tests kini lulus penuh (`exit=0`).

### Observasi Minor / Non-Blocking
- **Minor / Non-Blocking Observations (selaras dengan `ARCHITECT_REVIEW_V017.md` & `ARCHITECT_REVIEW_V018.md`):**
  1. **OBS-01 (Dead Code — Resolved):** Definisi duplikat awal `window.__feurtokResetScrollIsolation` di `app/src/main/java/com/feurtok/app/core/TikTokScriptBuilder.kt` telah dibersihkan sehingga kini hanya tersisa implementasi kanonis tunggal.
  2. **OBS-02 (Fresh-Fork `versionCode` Floor & Strict Metadata — Minor, Follow-up):** Di `.github/workflows/release.yml`, `VERSION_CODE="${GITHUB_RUN_NUMBER}"` dapat lebih rendah dari baseline `9` pada fork baru dengan `GITHUB_RUN_NUMBER < 9`, dan pengecekan `if [ -f "$METADATA_FILE" ]` akan melewati validasi jika `output-metadata.json` tidak terbentuk. Dijadwalkan untuk sprint berikutnya.
- **Batasan Peran QA:** QA hanya memodifikasi `tests/test_qa_contracts.py` dan menulis laporan ini di `docs/qa/QA_REPORT_V018_SCROLL_VERIFY_VERSION_FIX.md`. Tidak ada perubahan langsung pada kode produksi `app/**` maupun `.github/**`.

---

## 5. Mandatory Physical-Device Gate #2 Smoke Matrix

Karena sandbox tidak menyediakan perangkat Android fisik, build R8/ProGuard release, maupun koneksi live ke server TikTok, seluruh skenario berikut **WAJIB** diverifikasi sebelum promosi rilis produksi:

| ID | Skenario Uji Perangkat Fisik (Gate #2) | Langkah Singkat | Hasil yang Diharapkan | Status Gate #2 |
|---|---|---|---|---|
| **SM-01** | **Paritas Versi APK Release (R8/ProGuard)** | Bangun / unduh `FeurTok-v0.1.8.apk` dari GitHub Actions release workflow, instal menimpa `v0.1.5`/`v0.1.7`, lalu buka **Settings → Privacy and updates**. | Instalasi upgrade berhasil tanpa uninstall; versi di Settings dan `BuildConfig.VERSION_NAME` tampil persis **`0.1.8`** (bukan `0.1.5`); `UpdateChecker` tidak memicu notifikasi update palsu. | Pending Physical Device |
| **SM-02** | **Watch View Scroll & Video Touch Passthrough** | Di tab **FYP**, ketuk kartu video acak untuk membuka Watch View; lakukan gestur gulir vertikal mulai dari area atas `<video>` menuju daftar **Rekomendasi Selanjutnya**. | Halaman Watch View menggulir mulus ke bawah dan kembali ke atas tanpa freeze, termasuk saat gestur dimulai tepat di atas player video. | Pending Physical Device |
| **SM-03** | **Kembali ke FYP (Tombol Back Sistem & Tombol UI) — 5x Siklus** | Dari Watch View, tekan tombol Back sistem (dan ulangi dengan tombol Back UI) sebanyak 5 kali berturut-turut pada video berbeda; gulir halaman FYP setelah setiap kali kembali. | `#feurtok-watch-shell` tertutup tuntas, posisi scroll `savedGridScrollTop` pulih, dan halaman FYP selalu dapat digulir mulus tanpa pernah terkunci. | Pending Physical Device |
| **SM-04** | **Profile Slider Puzzle Isolation & Cookie Persistence** | Buka tab **Profile** (`/@username`); jika TikTok menampilkan slider puzzle verifikasi, geser potongan puzzle secara manual hingga selesai, lalu force-close aplikasi dan buka kembali tab Profile. | Modal slider tampil utuh (tanpa terpotong/grayscale/terhalang), geser horizontal mulus; setelah selesai `onVerificationCompleted()` mem-flush cookie tanpa loop reload; setelah relaunch sesi tetap bertahan. | Pending Physical Device |
| **SM-05** | **Profile Tab Anti-Redundant Reload** | Saat sudah berada di halaman `/@username`, ketuk ulang tab **Profile** di bottom nav 3 kali. | WebView tidak melakukan full page reload berulang dan tidak memicu tantangan verifikasi baru yang tidak perlu. | Pending Physical Device |
| **SM-06** | **R8/ProGuard JS Bridge Integrity (Release APK)** | Uji pada **Release APK** (`isMinifyEnabled = true`, bukan hanya Debug APK): verifikasi `FeurTokBridge.onVerificationCompleted()`, `onWatchModeChanged()`, dan `onPageBatchSizeChanged()` tetap terpanggil (cek via `adb logcat` / perilaku UI). | Tidak ada `TypeError: window.FeurTokBridge.onVerificationCompleted is not a function`; cookie flush & state Watch Mode bekerja identik dengan Debug build. | Pending Physical Device |
| **SM-07** | **Regresi 4 Permukaan (FYP, Following, Search, Profile)** | Uji tab FYP, Following, Search (cari kata kunci & buka hasil), dan Profile (cek grid video 3 kolom + header). | Desktop Chrome UA aktif, grid FYP/Following terpaginasi penuh, Search & Profile hanya memiliki **1 bottom navbar** (milik FeurTok), 0 sidebar kiri desktop, dan tema Pure Monochrome Dark tanpa lag. | Pending Physical Device |
| **SM-08** | **Android 13–15 Runtime Hygiene & Orientasi** | Putar perangkat ke landscape lalu portrait di Watch View & FYP, serta uji dengan izin notifikasi default/denied di Android 13–15. | Tidak ada crash, tidak ada scroll-lock setelah rotasi layar, dan WebView tetap responsif. | Pending Physical Device |
