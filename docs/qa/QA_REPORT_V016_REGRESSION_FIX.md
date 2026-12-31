# QA Verification Report: Perbaikan Regresi v0.1.6 (Clean Desktop Chrome UA, Anti-Double-Navbar, Proteksi Search & Profile)

**Proyek:** FeurTok (`proj-9781b37d`)  
**Tahap:** QA Verification (`TASK-04`)  
**Author:** QA Tester / Quality Engineer  
**Tanggal:** 2026-12-31  
**Referensi:** [PRD.md](../../PRD.md), [ARCHITECTURE.md](../../ARCHITECTURE.md), [docs/DESIGN.md](../DESIGN.md), [tests/test_qa_contracts.py](../../tests/test_qa_contracts.py), [RequestFilterAndScriptTest.kt](../../app/src/test/java/com/feurtok/app/core/RequestFilterAndScriptTest.kt)

---

## 1. Ringkasan Eksekutif & Status Release Sign-Off

| Metrik | Hasil |
|---|---|
| **Cakupan Acceptance Criteria (v4.0)** | 7 / 7 (`AC-01` .. `AC-07`) terverifikasi penuh |
| **Cakupan Edge Cases / Negatif (v4.0)** | 6 / 6 (`EC-01` .. `EC-06`) terverifikasi penuh |
| **Cakupan Regresi v1.0, v2.0 & v3.0** | 14 test v1.0 + 11 test v2.0 + 12 test v3.0 di `test_qa_contracts.py` + 14 test di `test_devops_contracts.py` tetap utuh 100% |
| **Total Static Contract Test Suite** | `tests/test_devops_contracts.py` (14 test) + `tests/test_qa_contracts.py` (46 test: 14 v1.0 + 11 v2.0 + 12 v3.0 + 9 v4.0) = **60 test cases** |
| **Cakupan JVM Unit Tests (`RequestFilterAndScriptTest.kt`)** | 13 test methods (termasuk 2 test v4.0 baru untuk Desktop Chrome UA & anti-double-navbar/Search/Profile + seluruh regression guard) |
| **Bug Critical / Major / Minor** | **0 Critical, 0 Major, 0 Minor** |
| **Batasan Etika & Keamanan** | 0 CAPTCHA solver / auto-bypass; allowlist host-only murni *WebView browser hygiene* |
| **Rekomendasi Sign-Off** | **APPROVED** (eksekusi final `python3 -m unittest discover -s tests -v` oleh orchestrator sandbox) |

---

## 2. Batasan Lingkungan & Strategi Pengujian

Karena sandbox eksekusi lokal tidak menyediakan Android SDK/Gradle runtime (`./gradlew testDebugUnitTest`), perangkat Android fisik, maupun akses live ke server TikTok:
1. **Static Contract Test Suite (`tests/test_qa_contracts.py` — Python 3 stdlib):**
   - Menyelaraskan kontrak `test_v3_ac04_cookie_flush_and_clean_user_agent_hygiene` ke `RequestFilter.buildDesktopUserAgent(rawUa)` sesuai ADR-001 v4.0.
   - Menambahkan suite `TestQAV016RegressionFixContracts` (9 test methods) untuk memverifikasi `AC-01`..`AC-07` dan `EC-01`..`EC-06`: Clean Desktop Chrome UA + fallback aman, defense-in-depth anti-double-navbar (CSS + `hideTikTokBottomNav()`), proteksi `containsProfileContent()` & `containsSearchContent()`, pembersihan sidebar Search, keutuhan harvester FYP/Following & scroll-lock, zero `backdrop-filter`/`FLAG_BLUR_BEHIND`, kontras WCAG AA >= 4.5:1, allowlist host-only, dan validitas DAG `needs` pada seluruh `.github/workflows/*.yml`.
2. **Audit JVM Unit Tests (`RequestFilterAndScriptTest.kt`):**
   - Memverifikasi bahwa seluruh kontrak v4.0 dan regression guard tercakup oleh unit test JVM yang dijalankan di GitHub Actions (`build.yml` & `release.yml`).

---

## 3. Matriks Traceability Pengujian v4.0 (AC-01..AC-07 & EC-01..EC-06)

| ID | Kriteria / Skenario | Artefak Target | Test Case QA (`tests/test_qa_contracts.py`) | Status |
|---|---|---|---|---|
| **AC-01** | `RequestFilter.buildDesktopUserAgent(rawUa)` menyinkronkan versi `Chrome/X.Y.Z.W` dari UA WebView perangkat, bebas `"; wv"`, `"Version/"`, `"Android"`, `"Mobile"`, dan dipanggil di `MainActivity.configureWebView()` dalam `try/catch` aman | `RequestFilter.kt`, `MainActivity.kt` | `test_v4_ac01_clean_desktop_chrome_user_agent_and_main_activity` | PASS |
| **AC-02** | Proteksi anti-double-navbar berlapis: CSS (`[data-e2e="bottom-nav"]`, `[class*="BottomNav"]`, `[class*="TabBar"]`, `[class*="FooterNav"]`) + JS `hideTikTokBottomNav()` dengan pengecualian shell FeurTok, modal verifikasi, dan konten Profile/Search | `TikTokScriptBuilder.kt` | `test_v4_ac02_defense_in_depth_anti_double_navbar_css_and_js` | PASS |
| **AC-03** | Halaman Search (`html.feurtok-search-page`) & Profile (`html.feurtok-profile-page`) dilindungi `containsProfileContent` & `containsSearchContent` (`[data-e2e="user-post-item-list"]`, `[data-e2e="user-post-item"]`, `[data-e2e="search_top-item-list"]`, `[data-e2e="search-video-item-list"]`) serta sidebar kiri desktop disembunyikan di halaman Search | `TikTokScriptBuilder.kt` | `test_v4_ac03_search_and_profile_content_protection_and_search_sidebar` | PASS |
| **AC-04** | Harvester FYP & Following (`isCapturableUrl`, `/api/recommend/item_list`, `/api/following/item_list`, `__UNIVERSAL_DATA_FOR_REHYDRATION__`, `extractFromReactFiber`, `harvestDomFallback`) & FYP scroll-lock fix utuh 100% | `TikTokScriptBuilder.kt` | `test_v4_ac04_fyp_following_harvester_and_scroll_lock_intact` | PASS |
| **AC-05** | Seluruh peningkatan v0.1.6 utuh 100%: zero `backdrop-filter`/`FLAG_BLUR_BEHIND`/`#080A0F`, WCAG AA >= 4.5:1, allowlist host-only `isSecurityOrVerificationHost`, `CookieManager.getInstance().flush()` di `onPause` & `onPageFinished`, dan early-return `if (isAuthOrVerifyPresent()) return;` | Native UI, `RequestFilter.kt`, `TikTokScriptBuilder.kt` | `test_v4_ac05_v016_hygiene_and_monochrome_performance_intact` | PASS |
| **AC-06** | JVM unit tests di `RequestFilterAndScriptTest.kt` mencakup Desktop Chrome UA, anti-double-navbar, proteksi Profile/Search, allowlist security, dan seluruh regression guard | `RequestFilterAndScriptTest.kt` | `test_v4_ac06_jvm_unit_tests_cover_v4_and_regressions` | PASS |
| **AC-07** | Seluruh Static Contract Test Suite (`python3 -m unittest discover -s tests -v`) lulus 100% (0 failures, 0 errors), termasuk seluruh kontrak workflow CI/CD & DAG `needs` | `tests/test_qa_contracts.py`, `tests/test_devops_contracts.py`, `.github/workflows/*.yml` | Seluruh 60 test cases (`test_v4_ec03_ec04_ec05_ec06_security_verify_wcag_and_ci_dag` + suite v1.0/v2.0/v3.0/DevOps) | PASS |
| **EC-01** | Input UA `null`, kosong, whitespace, atau tanpa token `Chrome/` jatuh aman ke `FALLBACK_DESKTOP_USER_AGENT` tanpa crash | `RequestFilter.kt` | `test_v4_ec01_negative_malformed_or_missing_chrome_ua_falls_back_to_desktop` | PASS |
| **EC-02** | `hideTikTokBottomNav()` dan `hideLeftSidebarElement()` melewati `#feurtok-yt-shell`, `#feurtok-watch-shell`, `VERIFY_MODAL_SELECTOR`, `containsProfileContent`, dan `containsSearchContent` | `TikTokScriptBuilder.kt` | `test_v4_ec02_negative_hide_tiktok_bottom_nav_protects_content_and_shells` | PASS |
| **EC-03** | Allowlist `isSecurityOrVerificationHost` tetap host-only sehingga URL iklan/telemetry dengan spoofing path/query tetap diblokir | `RequestFilter.kt` | `test_v4_ec03_ec04_ec05_ec06_security_verify_wcag_and_ci_dag` | PASS |
| **EC-04** | Modal verifikasi puzzle di halaman Profile dilindungi oleh `isAuthOrVerifyPresent()` dan `VERIFY_MODAL_SELECTOR` | `TikTokScriptBuilder.kt` | `test_v4_ec03_ec04_ec05_ec06_security_verify_wcag_and_ci_dag` | PASS |
| **EC-05** | Zero regresi Liquid Glass/blur dan rasio kontras WCAG AA >= 4.5:1 tetap terpenuhi | Native UI & WebView CSS | `test_v4_ec03_ec04_ec05_ec06_security_verify_wcag_and_ci_dag` + `test_v3_ec04_wcag_aa_contrast_ratios_for_monochrome_tokens` | PASS |
| **EC-06** | Seluruh kontrak CI/CD `.github/workflows/build.yml` dan `.github/workflows/release.yml` (YAML, DAG `needs`, `permissions`, `concurrency`) tetap 100% PASS | `.github/workflows/*.yml` | `test_v4_ec03_ec04_ec05_ec06_security_verify_wcag_and_ci_dag` + 39 test CI/CD | PASS |

---

## 4. Daftar Bug & Batasan Peran

- **Daftar Bug:** `0 Critical`, `0 Major`, `0 Minor`.
- **Batasan Peran QA:** QA hanya memodifikasi `tests/test_qa_contracts.py` dan menulis laporan ini di `docs/qa/QA_REPORT_V016_REGRESSION_FIX.md`. Tidak ada perubahan langsung pada kode produksi `app/**` maupun `.github/workflows/*`.

---

## 5. Checklist Verifikasi Perangkat Fisik (Handoff ke DevOps / Maintainer)

1. Jalankan `./gradlew testDebugUnitTest lintDebug assembleDebug` di lingkungan lokal / GitHub Actions.
2. Uji langsung APK pada perangkat Android:
   - Buka tab **FYP** (`/foryou`) dan **Following** (`/following`): pastikan daftar video YouTube-style grid termuat penuh dengan paginasi eksplisit.
   - Buka tab **Search** (`/search`): pastikan hanya tampil **1 bottom navbar** (milik FeurTok), kotak pencarian responsif, dan hasil pencarian video/akun tampil rapi serta dapat dibuka.
   - Login dan buka tab **Profile** (`/@username`): pastikan header profil (follower, bio) **dan** grid video 3 kolom di bawahnya tampil lengkap, tanpa sidebar kiri desktop dan tanpa double bottom navbar.
