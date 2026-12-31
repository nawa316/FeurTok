# Product Requirements Document (PRD): Revert ke Style Monochrome Dark Ringan & Perbaikan Pemicu Verifikasi Puzzle TikTok pada Halaman Profil

**Proyek:** FeurTok (`proj-f1d27a24`)  
**Versi Dokumen:** 3.0  
**Author:** Project Manager (PM)  
**Status:** Ready for Architecture & Human Approval Gate #1  

---

## 1. Ringkasan Eksekutif & Akar Masalah

Berdasarkan umpan balik pengguna terhadap rilis Apple Liquid Glass sebelumnya, terdapat **2 masalah utama** yang menurunkan kenyamanan penggunaan aplikasi **FeurTok**:

1. **Penurunan Performa UI akibat Apple Liquid Glass:**
   - Di lapisan **WebView Injected UI** (`TikTokScriptBuilder.kt`), penggunaan `backdrop-filter: blur(...) saturate(...)` secara ekstensif pada kartu FYP, chip, pagination bar, sticky header, search/profile cards, dan watch view memaksa kompositor GPU Android WebView melakukan real-time backdrop readback & blur setiap frame scroll, membuat scrolling dan transisi terasa lambat/janky.
   - Di lapisan **Android Native UI** (`MonochromeTokens.kt`, `MainActivity.kt`, `SettingsDialog.kt`, `FloatingTimerPill.kt`, `ExpressiveSwitch.kt`), penggunaan `ZeroPaddingLayerDrawable` (3 lapis gradient per view), `applyWindowBlurIfSupported` (`FLAG_BLUR_BEHIND` / `blurBehindRadius`), `applySoftShadow` (spot/ambient shadow tint), dan gradient ambient canvas menambah beban overdraw/rendering yang tidak perlu.
   - **Keputusan Produk:** Menghapus tema Apple Liquid Glass dan mengembalikan seluruh permukaan UI (Android Native & WebView Injected) ke **style lama Pure Monochrome Dark** yang solid, kontras tinggi, dan ringan — **tanpa menghilangkan perbaikan fungsional sebelumnya** (perbaikan sidebar profil, perbaikan FYP scroll-lock, serta CI/CD release workflow).

2. **Sering Munculnya Verifikasi Puzzle Putar (CAPTCHA) TikTok saat Membuka Profil:**
   - Audit kode menemukan beberapa faktor internal klien FeurTok yang secara tidak sengaja memicu deteksi anti-bot TikTok (khususnya pada endpoint profil `/@username` dan `/api/post/item_list`) serta berpotensi mengganggu modal verifikasi bila muncul:
     1. **Pemblokiran Security/Integrity SDK TikTok (`RequestFilter.kt`):** `TELEMETRY_HOSTS` memasukkan `mssdk-va.tiktokv.com`, sehingga saat `blockTelemetry = true` (default ON), TikTok Web gagal memperoleh token integritas (`msToken` / signature `mssdk`) dan langsung menantang pengguna dengan puzzle verifikasi. Selain itu, domain verifikasi resmi (`verify*.tiktok.com`, `verify*.tiktokv.com`, `*.ttwstatic.com`) belum di-whitelist secara eksplisit di `isAuthOrMediaHost`.
     2. **Persistensi Cookie Verifikasi & Sesi (`MainActivity.kt`):** `CookieManager.getInstance().flush()` belum dipanggil pada lifecycle navigasi/pause, sehingga cookie sesi & hasil verifikasi (`s_v_web_id`, `ttwid`, `msToken`, `verify_fp`) berisiko tidak tersimpan ke disk dan memaksa verifikasi berulang.
     3. **Anomali Fingerprint User-Agent vs Lingkungan Android WebView (`MainActivity.kt`):** User-Agent di-hardcode ke desktop Linux `X11; Linux x86_64 ... Chrome/131.0.0.0` pada perangkat Android mobile dengan viewport 360–430px & layar sentuh, menciptakan sinyal ketidaksesuaian yang tinggi pada sistem anti-bot profil TikTok.
     4. **Gangguan DOM/CSS Injeksi terhadap Modal Verifikasi (`TikTokScriptBuilder.kt`):** Fungsi `enforceProfileMobileWidth()` belum berhenti ketika `isAuthOrVerifyPresent()` aktif, serta aturan CSS global profil (`button`, `svg`, `transform: none !important`) berisiko merusak tampilan/interaksi slider putar puzzle jika tantangan verifikasi muncul.
   - **Batasan Etika & Keamanan:** FeurTok **TIDAK** boleh membuat bot solver, auto-clicker, atau mekanisme bypass CAPTCHA. Perbaikan murni berupa *legitimate WebView browser hygiene* agar FeurTok tidak memicu false-positive anti-bot dan selalu membiarkan modal verifikasi resmi TikTok bekerja utuh apabila TikTok tetap memintanya.

---

## 2. Scope & Non-Goals

### In-Scope
1. **Revert Styling ke Pure Monochrome Dark (Android Native UI):**
   - Mengembalikan `MonochromeTokens.kt`, `MainActivity.kt`, `SettingsDialog.kt`, `FloatingTimerPill.kt`, `ExpressiveSwitch.kt`, dan `app/src/main/res/values/themes.xml` ke style lama Monochrome Dark yang solid & ringan (`#000000` canvas, `#121212`/`#1A1A1A` surface container, `#FFFFFF` primary, `#000000` on-primary, hairline border solid `#2A2A2A`).
   - Menghapus `ZeroPaddingLayerDrawable`, `applyWindowBlurIfSupported` (`FLAG_BLUR_BEHIND`, `blurBehindRadius`), `applySoftShadow` (`outlineSpotShadowColor`/`outlineAmbientShadowColor`), `glassSurface`, `glassCardBackground`, `glassChromeBarBackground`, `ambientCanvasBackground`, serta specular stroke pada `ExpressiveSwitch`.
2. **Revert Styling ke Pure Monochrome Dark (WebView Injected UI):**
   - Menghapus seluruh `backdrop-filter`, `-webkit-backdrop-filter`, `--ft-glass-*`, ambient gradient, dan multi-layer `box-shadow` dari `TikTokScriptBuilder.kt`.
   - Mengembalikan tampilan FYP grid, Watch View, Search, Profile, dan Login page ke Pure Monochrome Dark solid & ringan dengan tetap mempertahankan kontras WCAG AA dan fokus aksesibilitas.
   - **Mempertahankan 100% perbaikan fungsional sebelumnya:** Two-Layer Profile Sidebar removal, full-width 3-kolom mobile profile grid, serta FYP scroll-lock fix (`lastShellSignature`, `lastWatchSignature`, `savedGridScrollTop`, `releaseVideoElement`, `ensureShellScrollable`).
3. **Perbaikan WebView Hygiene & Proteksi Modal Verifikasi Profil:**
   - Memperbarui `RequestFilter.kt`: mengeluarkan `mssdk*` dari `TELEMETRY_HOSTS` dan menambahkan allowlist eksplisit untuk host security/verification/static resmi TikTok (`mssdk*.tiktokv.com`, `verify*.tiktok.com`, `verify*.tiktokv.com`, `*.ttwstatic.com`) pada `isAuthOrMediaHost` agar token integritas & aset verifikasi tidak pernah diblokir, sambil tetap memblokir iklan & telemetry murni (`ads.tiktok.com`, `mon*.tiktokv.com`, `analytics.tiktok.com`, dll.).
   - Memperbarui `MainActivity.kt`: memanggil `CookieManager.getInstance().flush()` secara aman (pada `onPageFinished` dan `onPause`) agar cookie sesi/verifikasi persisten; merapikan konfigurasi User-Agent agar konsisten dan tidak mengirim sinyal anomali berlebih sambil tetap menjaga fungsi FYP/Following/Search/Profile.
   - Memperbarui `TikTokScriptBuilder.kt`: memastikan `enforceProfileMobileWidth()` langsung berhenti (`early return`) saat `isAuthOrVerifyPresent()` bernilai `true`; melindungi elemen modal verifikasi (`#tiktok-verify-ele`, `.captcha_verify_container`, `[id*="captcha"]`, `[class*="captcha"]`, `[class*="verify"]`) dari override CSS `button`/`svg`/`transform` maupun penyembunyian elemen.
4. **Pengujian & Dokumentasi:**
   - Memperbarui JVM unit test (`app/src/test/java/com/feurtok/app/core/RequestFilterAndScriptTest.kt`), Static Contract Test Suite (`tests/test_qa_contracts.py` & `tests/test_devops_contracts.py`), serta dokumentasi (`ARCHITECTURE.md`, `docs/DESIGN.md`, laporan QA, dan `docs/devops/DEPLOYMENT_LOG.md`).

### Non-Goals
1. **TIDAK** membangun CAPTCHA solver, auto-bypass, spoof anti-bot, atau otomasi interaksi puzzle.
2. Tidak mengubah fitur inti anti-doomscrolling (paginasi FYP/Following, Watch View, Unlock Timer, Permanent Lock, UpdateChecker).
3. Tidak mengubah arsitektur 2-job CI/CD `.github/workflows/release.yml` dan `.github/workflows/build.yml` yang sudah stabil (hanya memastikan seluruh static contract tests tetap lulus 100%).
4. Tidak menjalankan eksekusi live `git push` atau `gh` yang diblokir oleh sandbox.

---

## 3. User Stories & Functional Requirements

### User Stories
- **US-01 (User — Responsif & Ringan dengan Style Lama):** Sebagai pengguna FeurTok, saya ingin aplikasi kembali menggunakan style Monochrome Dark lama tanpa efek blur/Liquid Glass agar scrolling FYP, berpindah tab, dan membuka Settings terasa ringan serta responsif tanpa lag.
- **US-02 (User — Buka Profil Tanpa Verifikasi Puzzle Berulang):** Sebagai pengguna FeurTok, saya ingin dapat membuka halaman profil TikTok secara normal tanpa terus-menerus dipicu verifikasi puzzle putar akibat pemblokiran SDK integritas atau hilangnya cookie sesi; dan jika TikTok tetap menampilkan puzzle, saya dapat memutar dan menyelesaikannya dengan lancar.
- **US-03 (Maintainer & QA — Zero Regression & Automated Guardrails):** Sebagai maintainer/QA, saya ingin seluruh perbaikan fungsional sebelumnya (sidebar profil, FYP scroll-lock, ad/telemetry blocking, dan workflow CI/CD) tetap berfungsi dan terverifikasi oleh unit test serta static contract tests.

### Functional Requirements
- **FR-01 — Eliminasi Total Efek Berat Liquid Glass (Native UI):**
  - `MonochromeTokens.kt` menggunakan warna solid Pure Monochrome Dark (`SURFACE = 0xFF000000`, `SURFACE_CONTAINER = 0xFF121212`, `SURFACE_CONTAINER_HIGH = 0xFF1E1E1E`, `OUTLINE_VARIANT = 0xFF2A2A2A`, `OUTLINE = 0xFF444444`, `ON_SURFACE = 0xFFFFFFFF`, `ON_SURFACE_VARIANT = 0xFFB3B3B3`, `PRIMARY = 0xFFFFFFFF`, `ON_PRIMARY = 0xFF000000`).
  - Seluruh permukaan (`roundedSurface`, `cardBackground`, `sealGroup`, `makePillButton`, `showMonochromeCard`, `topBar`, `bottomNavBar`, `FloatingTimerPill`, `ExpressiveSwitch`, `SettingsDialog`) memakai single-layer `GradientDrawable` (+ `RippleDrawable` bila clickable) tanpa `LayerDrawable` berlapis, tanpa `FLAG_BLUR_BEHIND` / `blurBehindRadius`, dan tanpa `outlineSpotShadowColor`/`outlineAmbientShadowColor`.
  - `themes.xml` kembali memakai `#000000` sebagai `windowBackground` dan `colorBackground`, serta `#FFFFFF` / `#B3B3B3` untuk warna teks.
- **FR-02 — Eliminasi Total Efek Berat Liquid Glass (WebView CSS):**
  - `TikTokScriptBuilder.buildCss()` tidak boleh memuat satu pun properti `backdrop-filter` atau `-webkit-backdrop-filter`, serta tidak menggunakan gradient ambient / multi-layer glass shadow.
  - Menggunakan variabel/warna solid Monochrome Dark (`#000000`, `#121212`, `#1C1C1C`, `#2A2A2A`, `#FFFFFF`, `#B3B3B3`) untuk `#feurtok-yt-shell`, `#feurtok-watch-shell`, halaman Search, Profile, dan Login.
- **FR-03 — Allowlist Security/Verification SDK di `RequestFilter.kt`:**
  - `mssdk-va.tiktokv.com` (dan seluruh subdomain `mssdk*.tiktokv.com`, `verify*.tiktok.com`, `verify*.tiktokv.com`, `*.ttwstatic.com`) **tidak boleh** diblokir oleh `shouldBlockSubresource()`, bahkan ketika `blockTelemetry = true` dan `Surface.ADS` aktif.
  - Pemblokiran iklan (`ads.tiktok.com`, `/api/ad/`, dll.) dan telemetry murni (`mon-va.tiktokv.com`, `/monitor_web/`, `google-analytics.com`, dll.) tetap aktif seperti semula.
- **FR-04 — Persistensi Cookie & Kebersihan WebView di `MainActivity.kt`:**
  - `CookieManager.getInstance().flush()` dipanggil secara aman saat `onPageFinished` dan `onPause` agar cookie sesi & verifikasi tersimpan permanen.
  - User-Agent WebView dibersihkan secara deterministik sesuai keputusan Architect (menghilangkan token `"; wv"` dan mencegah anomali platform/versi yang tidak perlu) tanpa merusak pengambilan feed/profil TikTok.
- **FR-05 — Proteksi Modal Verifikasi di `TikTokScriptBuilder.kt`:**
  - `enforceProfileMobileWidth()` langsung melakukan early return bila `isAuthOrVerifyPresent()` bernilai `true`.
  - `isAuthOrVerifyPresent()` mendeteksi kontainer verifikasi TikTok secara komprehensif (`#tiktok-verify-ele`, `.captcha_verify_container`, `[id*="captcha"]`, `[class*="captcha"]`, `[class*="secsdk-captcha"]`, `iframe[src*="captcha"]`, `iframe[src*="verify"]`).
  - Selector CSS profil/search tidak boleh menimpa styling `button`, `svg`, atau `transform` di dalam kontainer verifikasi/captcha.
- **FR-06 — Zero Functional Regression:**
  - Fitur penghapusan sidebar profil (anchor + geometric + computed-style), layout profil 3 kolom, dan perbaikan FYP scroll-lock (`lastShellSignature`, `lastWatchSignature`, `savedGridScrollTop`, `releaseVideoElement`, `ensureShellScrollable`) tetap utuh.

---

## 4. Acceptance Criteria (AC)

| ID | Kriteria Penerimaan (Objektif & Terukur) | Metode Verifikasi |
|---|---|---|
| **AC-01** | Tidak ada satu pun kemunculan `backdrop-filter` maupun `-webkit-backdrop-filter` di `TikTokScriptBuilder.kt`, dan tema WebView menggunakan palet solid Pure Monochrome Dark (`#000000`, `#121212`, `#1C1C1C`, `#2A2A2A`). | Static contract test (`test_qa_contracts.py`) & JVM unit test (`RequestFilterAndScriptTest.kt`) |
| **AC-02** | Android Native UI (`MonochromeTokens.kt`, `MainActivity.kt`, `SettingsDialog.kt`, `FloatingTimerPill.kt`, `ExpressiveSwitch.kt`, `themes.xml`) tidak menggunakan `FLAG_BLUR_BEHIND`, `blurBehindRadius`, `setBackgroundBlurRadius`, `ZeroPaddingLayerDrawable`, maupun `outlineSpotShadowColor`, serta menggunakan palet solid `#000000` / `#121212` / `#1E1E1E`. | Static contract test (`test_qa_contracts.py`) |
| **AC-03** | `RequestFilter.shouldBlockSubresource()` mengembalikan `false` (TIDAK memblokir) untuk host security/verification (`https://mssdk-va.tiktokv.com/...`, `https://mssdk-sg.tiktokv.com/...`, `https://verify.tiktok.com/...`, `https://verify-sg.tiktokv.com/...`, `https://sf16-website-login.neutral.ttwstatic.com/...`) meskipun `blockTelemetry = true` dan `Surface.ADS` diblokir, namun tetap mengembalikan `true` untuk `ads.tiktok.com` dan `mon-va.tiktokv.com`. | JVM unit test (`RequestFilterAndScriptTest.kt`) & Static contract test |
| **AC-04** | `MainActivity.kt` memanggil `CookieManager.getInstance().flush()` pada lifecycle yang tepat (`onPageFinished` dan `onPause`) serta menggunakan konfigurasi User-Agent yang bersih dan konsisten sesuai spesifikasi Architect (tanpa `"; wv"`). | Static contract test & Code review |
| **AC-05** | `TikTokScriptBuilder.kt` memiliki early-return `if (isAuthOrVerifyPresent()) return;` di dalam `enforceProfileMobileWidth()`, mendeteksi kontainer `secsdk-captcha`/`captcha_verify_container`/`#tiktok-verify-ele`, dan mengecualikan kontainer captcha/verify dari override CSS profil. | JVM unit test & Static contract test |
| **AC-06** | Seluruh perbaikan fungsional sebelumnya tetap terjaga tanpa regresi: penghapusan sidebar profil (`containsProfileContent`, `hideLeftSidebarElement`, `grid-template-columns: repeat(3, minmax(0, 1fr))`) dan FYP scroll-lock (`lastShellSignature`, `lastWatchSignature`, `savedGridScrollTop`, `releaseVideoElement`, `ensureShellScrollable`). | JVM unit test & Static contract test |
| **AC-07** | Seluruh Static Contract Test Suite (`python3 -m unittest discover -s tests -v`) lulus 100% (0 failures, 0 errors), termasuk seluruh kontrak workflow CI/CD (`.github/workflows/build.yml` & `.github/workflows/release.yml` beserta validasi DAG `needs`). | Eksekusi `python3 -m unittest discover -s tests -v` |

---

## 5. Skenario Negatif & Edge Cases (EC)

| ID | Skenario Negatif / Edge Case | Perilaku yang Diharapkan (Terukur) |
|---|---|---|
| **EC-01** | **Ad/Telemetry Bypass via Substring Spoofing pada Allowlist** (mis. `https://ads.tiktok.com/?ref=mssdk` atau `https://mon-va.tiktokv.com/verify`) | Allowlist `isAuthOrMediaHost` hanya memeriksa **host** (bukan query/path), sehingga URL iklan/telemetry yang menyisipkan kata `mssdk`/`verify` di path atau query tetap diblokir (`shouldBlockSubresource == true`). |
| **EC-02** | **Modal Verifikasi Puzzle Muncul di Halaman Profil** (`#tiktok-verify-ele` atau `.secsdk-captcha-drag-wrapper` aktif di DOM saat berada di `/@username`) | `isAuthOrVerifyPresent()` mengembalikan `true`, `enforceProfileMobileWidth()` langsung berhenti tanpa mengubah `transform`/`width`/`display` elemen captcha, dan CSS profil tidak menimpa warna/bentuk tombol atau SVG di dalam modal verifikasi. |
| **EC-03** | **Sisa Token Liquid Glass atau Blur API pada File Native/WebView** | Static contract test memindai seluruh file UI Kotlin, `themes.xml`, dan `TikTokScriptBuilder.kt` dan langsung gagal jika masih ditemukan `backdrop-filter`, `FLAG_BLUR_BEHIND`, `blurBehindRadius`, atau warna ambient `#080A0F`. |
| **EC-04** | **Kontras Teks & Aksesibilitas Monochrome Dark (WCAG AA)** | Kombinasi warna solid baru (`ON_SURFACE` `#FFFFFF` di atas `#000000`/`#121212`/`#1E1E1E`, `ON_SURFACE_VARIANT` `#B3B3B3` di atas `#121212`, `ON_PRIMARY` `#000000` di atas `#FFFFFF`) memenuhi rasio kontras WCAG AA (>= 4.5:1) dan terverifikasi otomatis di contract test. |
| **EC-05** | **User-Agent Fallback saat `WebSettings.getDefaultUserAgent()` Gagal / Kosong** | Jika pengambilan UA default sistem melempar exception atau kosong, aplikasi jatuh ke fallback UA bersih yang valid (tanpa crash dan tanpa menyertakan `"; wv"`). |
| **EC-06** | **Regresi Workflow CI/CD & Kesiapan Release** | Seluruh pengujian kontrak `.github/workflows/build.yml` dan `.github/workflows/release.yml` (validasi YAML, graf DAG `needs`, `permissions`, `concurrency`, dan skrip release) tetap 100% PASS setelah pembaruan kode Android. |

---

## 6. Risiko, Batasan Lingkungan & Mitigasi

1. **Batasan Sandbox Eksekusi Lokal (Tanpa Android SDK/Gradle & Tanpa Live `git push`/`gh`):**
   - *Risiko:* Sandbox tidak memiliki Android SDK/Gradle untuk menjalankan `./gradlew testDebugUnitTest` atau `./gradlew assembleDebug` secara lokal, serta memblokir remote `git push` dan CLI `gh` (pelajaran `proj-44a26f0f` & `ep-926a2295`). Selain itu, perilaku anti-bot server-side TikTok bersifat dinamis dan tidak dapat diuji live dari sandbox offline.
   - *Mitigasi:* Menggunakan **Static Contract Test Suite (`tests/test_qa_contracts.py` & `tests/test_devops_contracts.py`)** yang memverifikasi kontrak kode Kotlin/XML/YAML secara deterministik di sandbox, sembari memperbarui JVM unit test (`RequestFilterAndScriptTest.kt`) agar dijalankan otomatis oleh GitHub Actions (`build.yml` & `release.yml`). DevOps menyertakan instruksi handoff manual yang eksplisit di `docs/devops/DEPLOYMENT_LOG.md` untuk menjalankan Gradle test/build, `git push`, PR, serta verifikasi langsung pada perangkat Android.
2. **Trade-off User-Agent Mobile vs Desktop pada TikTok Web:**
   - *Risiko:* Jika User-Agent diubah sepenuhnya ke mobile Android, TikTok kadang menampilkan banner "Open in App" atau membatasi batch JSON FYP; sebaliknya jika User-Agent desktop Linux tidak konsisten dengan layar mobile Android, sistem anti-bot profil lebih agresif.
   - *Mitigasi:* Architect menentukan strategi User-Agent yang paling seimbang (mis. membersihkan UA default WebView Android atau menyediakan UA Chrome modern yang konsisten tanpa `"; wv"` sekaligus memastikan `RequestFilter` & `TikTokScriptBuilder` tetap menangkap JSON feed dan menyembunyikan prompt "Open in App").
3. **Risiko Regresi Tak Sengaja saat Revert Styling di `TikTokScriptBuilder.kt`:**
   - *Risiko:* `TikTokScriptBuilder.kt` berukuran >2.700 baris; pengeditan CSS bisa tidak sengaja menghapus aturan perbaikan sidebar profil atau scroll-lock FYP.
   - *Mitigasi:* Mempertahankan seluruh tes regresi `profileSidebarRemovalCoversHashedContainersAndComputedStyles` dan `fypScrollLockFixIncludesSignatureDiffingScrollRestoreAndDecoderCleanup` serta menambahkan kontrak verifikasi baru di `tests/test_qa_contracts.py`.

---

## 7. Komposisi Tim (`team_plan`)

| Role | Jumlah | Fokus Tugas |
|---|---:|---|
| `architect` | 1 | Memperbarui `ARCHITECTURE.md` dengan desain revert Liquid Glass -> Pure Monochrome Dark, strategi WebView hygiene (allowlist `mssdk`/verify, `CookieManager.flush()`, strategi User-Agent, proteksi modal verifikasi), dan *Parallel File Ownership Matrix* antara `mobile` dan `frontend`. |
| `mobile` | 1 | Mengembalikan Android Native UI (`MonochromeTokens.kt`, `MainActivity.kt`, `SettingsDialog.kt`, `FloatingTimerPill.kt`, `ExpressiveSwitch.kt`, `themes.xml`) ke style Monochrome Dark lama yang ringan, memperbarui `RequestFilter.kt` (allowlist `mssdk`/verify), menambahkan `CookieManager.flush()` & hygiene UA di `MainActivity.kt`, serta memperbarui `RequestFilterAndScriptTest.kt`. |
| `frontend` | 1 | Menghapus total Liquid Glass / `backdrop-filter` di `TikTokScriptBuilder.kt` dan mengembalikan CSS ke Pure Monochrome Dark ringan (zero regression pada sidebar profil & FYP scroll-lock), mengamankan `enforceProfileMobileWidth()` & CSS profil dari modal verifikasi puzzle, serta memperbarui `docs/DESIGN.md`. |
| `qa-tester` | 1 | Memperbarui `tests/test_qa_contracts.py` untuk menguji AC-01..AC-07 dan EC-01..EC-06 (termasuk zero `backdrop-filter`, zero `FLAG_BLUR_BEHIND`, WCAG AA contrast, allowlist `mssdk`/verify, verify-modal safety, dan zero regression), menjalankan `python3 -m unittest discover -s tests -v`, dan membuat laporan QA di `docs/qa/QA_REPORT_MONOCHROME_AND_VERIFY_FIX.md`. |
| `devops` | 1 | Memverifikasi seluruh kontrak CI/CD (`tests/test_devops_contracts.py`, `.github/workflows/build.yml`, `.github/workflows/release.yml`) tetap 100% PASS, menjalankan `python3 -m unittest discover -s tests -v`, dan memperbarui `docs/devops/DEPLOYMENT_LOG.md` dengan status sandbox serta langkah handoff manual. |
| `ui-ux` | 0 | Tidak diperlukan (mengembalikan ke desain Monochrome Dark lama yang tokennya sudah terdefinisi jelas). |
| `backend` | 0 | Tidak ada komponen backend. |
| `data-engineer` | 0 | Tidak ada komponen data pipeline. |

---

## 8. Backlog Teknis Terurut (Bebas Dependensi Sirkular)

1. **TASK-01 — Desain Arsitektur Revert Monochrome Dark & WebView Verification Hygiene (`architect`)**
   - *Depends on:* None
   - *Deliverable:* Pembaruan `ARCHITECTURE.md` berisi spesifikasi token Monochrome Dark solid (Native & WebView), allowlist host `mssdk`/verify di `RequestFilter.kt`, strategi `CookieManager.flush()` & User-Agent di `MainActivity.kt`, proteksi modal verifikasi di `TikTokScriptBuilder.kt`, serta *Parallel File Ownership Matrix*.
2. **TASK-02 — Revert Native UI ke Monochrome Dark & Perbaikan `RequestFilter.kt` + `MainActivity.kt` (`mobile`)**
   - *Depends on:* TASK-01
   - *Deliverable:* Pembaruan `MonochromeTokens.kt`, `MainActivity.kt`, `SettingsDialog.kt`, `FloatingTimerPill.kt`, `ExpressiveSwitch.kt`, `themes.xml`, `RequestFilter.kt`, dan `RequestFilterAndScriptTest.kt`.
3. **TASK-03 — Revert WebView CSS ke Monochrome Dark & Proteksi Modal Verifikasi di `TikTokScriptBuilder.kt` (`frontend`)**
   - *Depends on:* TASK-01 (paralel dengan TASK-02 berkat pemisahan kepemilikan file)
   - *Deliverable:* Pembaruan `TikTokScriptBuilder.kt` (hapus 100% `backdrop-filter` & glass tokens, jaga fix sidebar profil & FYP scroll-lock, amankan modal verifikasi puzzle) serta pembaruan `docs/DESIGN.md`.
4. **TASK-04 — Pembaruan QA Static Contract Tests & Verifikasi 100% Pass (`qa-tester`)**
   - *Depends on:* TASK-02, TASK-03
   - *Deliverable:* Pembaruan `tests/test_qa_contracts.py` (AC-01..AC-07, EC-01..EC-06), eksekusi `python3 -m unittest discover -s tests -v` 100% PASS, dan laporan `docs/qa/QA_REPORT_MONOCHROME_AND_VERIFY_FIX.md`.
5. **TASK-05 — Verifikasi Kesiapan CI/CD Release & Handoff Manual (`devops`)**
   - *Depends on:* TASK-04
   - *Deliverable:* Verifikasi `tests/test_devops_contracts.py` & workflow CI/CD tetap 100% PASS serta pembaruan `docs/devops/DEPLOYMENT_LOG.md` dengan instruksi handoff manual untuk build/test Gradle & push/PR.
