# Product Requirements Document (PRD): Perbaikan Regresi v0.1.6 (FYP/Following Feed, Double Navbar & Broken Search, Video Profil Kosong)

**Proyek:** FeurTok (`proj-9781b37d`)  
**Versi Dokumen:** 4.0  
**Author:** Project Manager (PM)  
**Status:** Ready for Architecture & Human Approval Gate #1  

---

## 1. Ringkasan Eksekutif & Analisis Akar Masalah (v0.1.6 vs v0.1.5)

Berdasarkan laporan pengujian pengguna pada **FeurTok v0.1.6**, ditemukan **4 gejala regresi utama** yang membuat pengalaman penggunaan berubah jauh dibandingkan **v0.1.5**:

1. **Daftar video TikTok di halaman FYP (`/foryou`) dan Following (`/following`) bermasalah / gagal termuat dengan normal.**
2. **Halaman Search (`/search`) menampilkan bottom navbar ganda (double navbar) dan tidak dapat digunakan.**
3. **Halaman Profile (`/@username`) setelah login menampilkan header profil lengkap (jumlah follower, bio, dll.), tetapi daftar video di bawahnya kosong.**
4. **Halaman Profile juga menampilkan bottom navbar ganda (double navbar).**

### Akar Masalah Teknis (Hasil Audit Kode)
1. **Akar Masalah Utama — Pergantian User-Agent dari Desktop ke Mobile di v0.1.6 (`MainActivity.kt` & `RequestFilter.kt`):**
   - Pada v0.1.5, FeurTok mengirim **Desktop Chrome User-Agent**, sehingga server `www.tiktok.com` menyajikan **TikTok Desktop Web App** — yang memiliki API JSON feed penuh (`/api/recommend/item_list`, `/api/following/item_list`), halaman Search web yang interaktif dan lengkap, grid video Profile penuh (`[data-e2e="user-post-item-list"]`), serta **tidak memiliki** mobile bottom navigation bar (hanya left sidebar yang sudah dibersihkan secara rapi oleh Two-Layer Sidebar Removal milik FeurTok).
   - Pada v0.1.6 (`proj-f1d27a24`), `MainActivity.kt` mengubah User-Agent menjadi **Mobile Android Chrome UA** (`WebSettings.getDefaultUserAgent(this)` tanpa `"; wv"`, tetapi tetap mengandung token `Android ... Mobile`). Akibatnya, `www.tiktok.com` langsung mengalihkan respons ke **TikTok Mobile Web (m-web)**:
     - Pada Mobile Web, feed FYP/Following membatasi payload JSON & struktur DOM yang diharapkan harvester YouTube-style grid FeurTok.
     - Pada Mobile Web, TikTok merender **bottom navigation bar mobile sendiri** tepat di atas `bottomNavBar` native FeurTok -> memicu **double navbar** di Search & Profile.
     - Pada Mobile Web, halaman `/search` dibatasi/didorong ke aplikasi native sehingga tidak bisa digunakan.
     - Pada Mobile Web, halaman `/@username` menampilkan header profil (follower, bio) namun mengosongkan/membatasi grid video di bawahnya.
2. **Akar Masalah Sekunder (Celah Defense-in-Depth di `TikTokScriptBuilder.kt`):**
   - Aturan CSS penyembunyian bottom navbar TikTok baru mencakup `[data-e2e="bottom-nav"]` dan `[class*="DivBottomBanner"]`, belum memiliki proteksi menyeluruh (CSS + deteksi geometris JS) terhadap varian mobile bottom tabbar/footer nav (`position: fixed` di bawah layar) apabila TikTok suatu saat merendernya pada viewport sempit.
   - Proteksi konten pada `TikTokScriptBuilder.kt` perlu menjamin elemen grid video profil (`[data-e2e="user-post-item-list"]`, `[data-e2e="user-post-item"]`) dan kontainer hasil pencarian (`[data-e2e="search_top-item-list"]`, `[data-e2e="search-video-item-list"]`) tidak pernah tersembunyi oleh aturan pembersihan navigasi.

### Keputusan Produk
Menggabungkan **stabilitas fungsional Desktop Web v0.1.5** dengan **seluruh peningkatan performa & hygiene v0.1.6**:
- Mengembalikan mode **Desktop Web TikTok** melalui **Clean Desktop Chrome User-Agent** yang secara dinamis menyinkronkan versi engine Chromium WebView perangkat (bebas `"; wv"`, bebas `"Version/X.Y"`, dan bebas token `"Android"` / `"Mobile"`).
- **Mempertahankan 100% perbaikan positif v0.1.6:** tema **Pure Monochrome Dark** yang ringan (zero `backdrop-filter`, zero `FLAG_BLUR_BEHIND`), allowlist host-only `mssdk*`/`verify*`/`*.ttwstatic.com` di `RequestFilter.kt`, `CookieManager.getInstance().flush()` di `MainActivity.kt`, proteksi modal verifikasi puzzle (`isAuthOrVerifyPresent()`), penghapusan sidebar kiri profil, perbaikan FYP scroll-lock, serta pipeline CI/CD 2-job.
- Menambahkan lapisan **defense-in-depth anti-double-navbar** (CSS + JS) serta proteksi eksplisit grid video Profile & interaktivitas Search di `TikTokScriptBuilder.kt`.

---

## 2. Scope & Non-Goals

### In-Scope
1. **Perbaikan Strategi User-Agent ke Clean Desktop Chrome (`RequestFilter.kt` & `MainActivity.kt`):**
   - Menambahkan fungsi murni `RequestFilter.buildDesktopUserAgent(rawUa: String?): String` (dengan fallback `FALLBACK_DESKTOP_USER_AGENT`) yang mengekstrak versi `Chrome/X.Y.Z.W` aktual dari `WebSettings.getDefaultUserAgent(this)` dan membentuk Desktop Chrome UA bersih tanpa `"; wv"`, `"Version/X.Y"`, `"Android"`, maupun `"Mobile"`.
   - Memperbarui `MainActivity.configureWebView()` untuk menggunakan `RequestFilter.buildDesktopUserAgent(rawUa)` dalam blok `try/catch` aman.
2. **Defense-in-Depth Anti-Double-Navbar & Proteksi Search/Profile (`TikTokScriptBuilder.kt`):**
   - Menambahkan aturan CSS & fungsi JS `hideTikTokBottomNav()` untuk mendeteksi dan menyembunyikan seluruh bottom navigation bar TikTok (termasuk varian class hashed/mobile dengan `position: fixed`/`sticky` di bagian bawah layar), tanpa pernah menyentuh `#feurtok-yt-shell`, `#feurtok-watch-shell`, `VERIFY_MODAL_SELECTOR`, maupun konten Profile/Search.
   - Memastikan halaman Search (`/search`) tetap responsif, interaktif, tidak tertutup elemen navigasi ganda, dan hasil pencarian video/akun tampil rapi dalam 2 kolom Monochrome Dark.
   - Memastikan halaman Profile (`/@username`) menampilkan header profil **dan** grid video 3 kolom (`[data-e2e="user-post-item-list"]`, `[data-e2e="user-post-item"]`, tab Liked/Favorites/Repost) secara utuh tanpa tersembunyi oleh sidebar/bottom-nav cleanup.
   - Memastikan harvester FYP & Following (`fetch`/`XHR`, SSR `__UNIVERSAL_DATA_FOR_REHYDRATION__`, React Fiber/DOM fallback) tetap kompatibel penuh dengan Desktop Web TikTok.
3. **Pelestarian 100% Peningkatan v0.1.6:**
   - Pure Monochrome Dark ringan (zero `backdrop-filter`, zero `FLAG_BLUR_BEHIND`, zero `ZeroPaddingLayerDrawable`, kontras WCAG AA >= 4.5:1).
   - Host-only allowlist `isSecurityOrVerificationHost` (`mssdk*`, `verify*`, `*.ttwstatic.com`), `CookieManager.flush()` pada `onPageFinished` dan `onPause`, serta proteksi modal verifikasi puzzle (`isAuthOrVerifyPresent()`).
   - Zero regression pada penghapusan sidebar profil, FYP scroll-lock fix, serta workflow CI/CD (`.github/workflows/build.yml` & `.github/workflows/release.yml`).
4. **Pengujian & Dokumentasi:**
   - Memperbarui JVM unit test (`app/src/test/java/com/feurtok/app/core/RequestFilterAndScriptTest.kt`), Static Contract Test Suite (`tests/test_qa_contracts.py`), dokumentasi (`ARCHITECTURE.md`, `docs/DESIGN.md`, laporan QA `docs/qa/QA_REPORT_V016_REGRESSION_FIX.md`, dan `docs/devops/DEPLOYMENT_LOG.md`).

### Non-Goals
1. **TIDAK** membangun CAPTCHA solver, auto-clicker, atau mekanisme bypass anti-bot.
2. Tidak mengubah fitur inti anti-doomscrolling (paginasi FYP/Following, Watch View, Unlock Timer, Permanent Lock, UpdateChecker).
3. Tidak mengubah desain tema Pure Monochrome Dark yang sudah ringan atau mengembalikan Apple Liquid Glass.
4. Tidak mengubah arsitektur CI/CD `.github/workflows/build.yml` dan `.github/workflows/release.yml` (hanya memastikan seluruh kontrak CI/CD tetap 100% PASS).
5. Tidak menjalankan eksekusi live `git push`, `gh`, atau `./gradlew` di lingkungan sandbox yang tidak menyediakannya.

---

## 3. User Stories & Functional Requirements

### User Stories
- **US-01 (User — FYP & Following Kembali Normal):** Sebagai pengguna FeurTok, saya ingin list video TikTok di halaman FYP dan Following kembali termuat lengkap dalam YouTube-style grid dengan paginasi eksplisit seperti v0.1.5.
- **US-02 (User — Search Dapat Digunakan Tanpa Double Navbar):** Sebagai pengguna FeurTok, saya ingin halaman Search menampilkan satu bottom navbar saja (milik FeurTok) dan saya dapat mengetik kata kunci, melihat hasil pencarian video/akun, serta membukanya dengan lancar.
- **US-03 (User — Profile Menampilkan Video Lengkap Tanpa Double Navbar):** Sebagai pengguna FeurTok yang sudah login, saya ingin halaman Profile menampilkan informasi akun (follower, bio, dll.) sekaligus daftar video 3 kolom di bawahnya secara lengkap, dengan hanya satu bottom navbar milik FeurTok dan tanpa sidebar kiri desktop.
- **US-04 (User — Tetap Ringan & Bersih Seperti v0.1.6):** Sebagai pengguna FeurTok, saya tetap ingin aplikasi ringan (Pure Monochrome Dark tanpa blur) serta mempertahankan persistensi cookie dan hygiene verifikasi dari v0.1.6.

### Functional Requirements
- **FR-01 — Clean Desktop Chrome User-Agent (`RequestFilter.kt` & `MainActivity.kt`):**
  - `RequestFilter.buildDesktopUserAgent(rawUa: String?): String` mengekstrak token `Chrome/<version>` dari `rawUa` bila tersedia (validasi format angka versi), lalu membentuk Desktop Chrome UA: `Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/<version> Safari/537.36` (fallback `Chrome/131.0.0.0` melalui `FALLBACK_DESKTOP_USER_AGENT`).
  - Hasil UA dijamin **tidak mengandung** `"; wv"`, `"Version/"`, `"Android"`, maupun `"Mobile"`.
  - `MainActivity.configureWebView()` menggunakan `RequestFilter.buildDesktopUserAgent(rawUa)` di dalam `try/catch` atas `WebSettings.getDefaultUserAgent(this)`.
- **FR-02 — Defense-in-Depth Anti-Double-Navbar (`TikTokScriptBuilder.kt`):**
  - CSS menyembunyikan seluruh selector bottom navbar TikTok (`[data-e2e="bottom-nav"]`, `[class*="BottomNav"]`, `[class*="TabBar"]`, `[class*="DivBottomNav"]`, `[class*="FooterNav"]`, `html.feurtok-search-page footer`, `html.feurtok-profile-page footer` — dengan pengecualian shell FeurTok dan modal verifikasi).
  - JS menyediakan fungsi `hideTikTokBottomNav()` yang dipanggil pada `window.__feurtokSweep()` dan interval health check untuk menyembunyikan elemen `position: fixed`/`sticky` yang menempel di bawah viewport (`rect.bottom >= vh - 8`, `rect.height <= 110`, lebar dominan >= 60% viewport) apabila bukan bagian dari `#feurtok-yt-shell`, `#feurtok-watch-shell`, `VERIFY_MODAL_SELECTOR`, `containsProfileContent()`, atau `containsSearchContent()`.
- **FR-03 — Proteksi Grid Video Profile & Konten Search (`TikTokScriptBuilder.kt`):**
  - `containsProfileContent(el)` dan helper baru `containsSearchContent(el)` melindungi seluruh kontainer video profil (`[data-e2e="user-post-item-list"]`, `[data-e2e="user-post-item"]`, `[data-e2e="user-liked-item-list"]`, `[data-e2e="favorites-item-list"]`, `[data-e2e="user-repost-item-list"]`) dan hasil pencarian (`[data-e2e="search_top-item-list"]`, `[data-e2e="search-video-item-list"]`, `[data-e2e="search-user-item"]`, `#main-content-general_search`, `#main-content-search_video`) agar tidak pernah disembunyikan oleh `hideLeftSidebarElement()` maupun `hideTikTokBottomNav()`.
  - `html.feurtok-search-page` menyembunyikan left sidebar desktop TikTok (`aside`, `nav:not([role="tablist"])`) dan melebarkan kontainer pencarian ke 100% lebar ponsel agar hasil pencarian dapat diakses penuh tanpa gangguan layout.
- **FR-04 — Pelestarian Penuh Peningkatan v0.1.6:**
  - Pertahankan Pure Monochrome Dark (0 `backdrop-filter`, 0 `FLAG_BLUR_BEHIND`, 0 `ZeroPaddingLayerDrawable`, WCAG AA >= 4.5:1), allowlist host-only `isSecurityOrVerificationHost` (`mssdk*`, `verify*`, `*.ttwstatic.com`), `CookieManager.getInstance().flush()` di `onPageFinished` dan `onPause`, proteksi modal verifikasi (`isAuthOrVerifyPresent()`), penghapusan sidebar profil, dan FYP scroll-lock fix.

---

## 4. Acceptance Criteria (AC)

| ID | Kriteria Penerimaan (Objektif & Terukur) | Metode Verifikasi |
|---|---|---|
| **AC-01** | `RequestFilter.buildDesktopUserAgent(rawUa)` menghasilkan Desktop Chrome User-Agent yang menyinkronkan versi `Chrome/X.Y.Z.W` dari UA WebView perangkat, tidak mengandung `"; wv"`, `"Version/"`, `"Android"`, atau `"Mobile"`, dan `MainActivity.configureWebView()` menggunakannya di dalam `try/catch` yang aman. | JVM unit test (`RequestFilterAndScriptTest.kt`) & Static contract test (`test_qa_contracts.py`) |
| **AC-02** | `TikTokScriptBuilder.kt` memiliki proteksi anti-double-navbar berlapis: CSS menyembunyikan `[data-e2e="bottom-nav"]`, `[class*="BottomNav"]`, `[class*="TabBar"]`, `[class*="FooterNav"]`, dan JS `hideTikTokBottomNav()` menyembunyikan elemen fixed/sticky di bagian bawah viewport sambil mengecualikan shell FeurTok, modal verifikasi, serta konten Profile/Search. | JVM unit test & Static contract test (`test_qa_contracts.py`) |
| **AC-03** | Halaman Search (`html.feurtok-search-page`) dan Profile (`html.feurtok-profile-page`) dilindungi oleh `containsProfileContent` dan `containsSearchContent` sehingga `[data-e2e="user-post-item-list"]`, `[data-e2e="user-post-item"]`, `[data-e2e="search_top-item-list"]`, dan `[data-e2e="search-video-item-list"]` tidak pernah disembunyikan oleh pembersih navigasi, serta sidebar kiri desktop turut disembunyikan di halaman Search. | JVM unit test & Static contract test |
| **AC-04** | Harvester FYP & Following (`isCapturableUrl`, `/api/recommend/item_list`, `/api/following/item_list`, `__UNIVERSAL_DATA_FOR_REHYDRATION__`, `extractFromReactFiber`, `harvestDomFallback`) serta perbaikan FYP scroll-lock (`lastShellSignature`, `lastWatchSignature`, `savedGridScrollTop`, `releaseVideoElement`, `ensureShellScrollable`) tetap utuh 100%. | JVM unit test & Static contract test |
| **AC-05** | Seluruh perbaikan hygiene & performa v0.1.6 tetap utuh 100%: 0 `backdrop-filter` / `FLAG_BLUR_BEHIND` / `#080A0F`, kontras WCAG AA >= 4.5:1, allowlist host-only `isSecurityOrVerificationHost` (`mssdk*`, `verify*`, `*.ttwstatic.com`), `CookieManager.getInstance().flush()` di `onPageFinished` & `onPause`, dan early-return `if (isAuthOrVerifyPresent()) return;` di `enforceProfileMobileWidth()`. | JVM unit test & Static contract test |
| **AC-06** | Seluruh JVM unit tests di `RequestFilterAndScriptTest.kt` mencakup pengujian Desktop UA, anti-double-navbar, proteksi Profile/Search, allowlist security, dan seluruh regression guard sebelumnya. | Static contract test & Code review |
| **AC-07** | Seluruh Static Contract Test Suite (`python3 -m unittest discover -s tests -v`) lulus 100% (0 failures, 0 errors), termasuk seluruh kontrak workflow CI/CD (`.github/workflows/build.yml` & `.github/workflows/release.yml` beserta DAG `needs`). | Eksekusi `python3 -m unittest discover -s tests -v` |

---

## 5. Skenario Negatif & Edge Cases (EC)

| ID | Skenario Negatif / Edge Case | Perilaku yang Diharapkan (Terukur) |
|---|---|---|
| **EC-01** | **Input User-Agent Rusak, Kosong, `null`, atau Tanpa Token `Chrome/`** (mis. perangkat mengirim UA abnormal atau `getDefaultUserAgent()` melempar exception) | `RequestFilter.buildDesktopUserAgent()` jatuh aman ke `FALLBACK_DESKTOP_USER_AGENT` tanpa crash, tetap Desktop Chrome valid (tanpa `"; wv"`, tanpa `"Mobile"`, tanpa `"Android"`). |
| **EC-02** | **False-Positive Penghapusan Konten oleh `hideTikTokBottomNav()`** (mis. grid video profil `[data-e2e="user-post-item-list"]`, daftar hasil search, `#feurtok-yt-shell`, `#feurtok-watch-shell`, atau modal verifikasi berada di bagian bawah layar) | `hideTikTokBottomNav()` melewati setiap elemen yang berada di dalam/mengandung `#feurtok-yt-shell`, `#feurtok-watch-shell`, `VERIFY_MODAL_SELECTOR`, `containsProfileContent()`, atau `containsSearchContent()` sehingga video profil, hasil search, dan modal captcha tidak pernah disembunyikan. |
| **EC-03** | **Ad/Telemetry Bypass via Substring Spoofing pada Allowlist** (mis. `https://ads.tiktok.com/?ref=mssdk` atau `https://mon-va.tiktokv.com/verify`) | Allowlist `isSecurityOrVerificationHost` tetap host-only, sehingga URL iklan & telemetry yang menyisipkan `mssdk`/`verify` di path atau query tetap diblokir (`shouldBlockSubresource == true`). |
| **EC-04** | **Modal Verifikasi Puzzle Muncul saat Membuka Profil** (`#tiktok-verify-ele` atau `.secsdk-captcha-drag-wrapper` aktif di `/@username`) | `isAuthOrVerifyPresent()` bernilai `true`; `enforceProfileMobileWidth()` dan `hideTikTokBottomNav()` langsung berhenti/melewati modal verifikasi, dan CSS profil tidak menimpa dimensi atau warna puzzle. |
| **EC-05** | **Regresi Liquid Glass / Blur atau Pelanggaran Kontras WCAG AA** | Zero `backdrop-filter`, zero `FLAG_BLUR_BEHIND`, zero `#080A0F` di seluruh file UI, serta seluruh pasangan warna Monochrome Dark tetap >= 4.5:1 (WCAG AA). |
| **EC-06** | **Regresi Workflow CI/CD & Kesiapan Release** | Seluruh pengujian kontrak `.github/workflows/build.yml` dan `.github/workflows/release.yml` (YAML valid, DAG `needs`, `permissions`, `concurrency`, dan skrip release) tetap 100% PASS. |

---

## 6. Risiko, Batasan Lingkungan & Mitigasi

1. **Batasan Sandbox Eksekusi Lokal (Tanpa Android SDK/Gradle, Tanpa Live TikTok Web, Tanpa `git push`/`gh`):**
   - *Risiko:* Sandbox tidak memiliki Android SDK/Gradle untuk menjalankan `./gradlew testDebugUnitTest` atau `./gradlew assembleDebug`, tidak dapat melakukan pengujian live terhadap server TikTok di WebView Android fisik, dan memblokir remote `git push` serta CLI `gh` (pelajaran `proj-44a26f0f` & `ep-fb0deadc`).
   - *Mitigasi:* Menggunakan **Static Contract Test Suite (`tests/test_qa_contracts.py` & `tests/test_devops_contracts.py`)** yang memverifikasi seluruh kontrak Kotlin/XML/YAML secara deterministik di sandbox, memperbarui JVM unit test (`RequestFilterAndScriptTest.kt`) untuk dieksekusi oleh GitHub Actions, serta menyediakan checklist handoff manual yang eksplisit di `docs/devops/DEPLOYMENT_LOG.md` untuk uji perangkat Android (FYP, Following, Search, Profile setelah login) dan `git push`/PR.
2. **Trade-off Desktop Chrome UA vs Potensi Verifikasi TikTok:**
   - *Risiko:* Menggunakan Desktop Chrome UA pada perangkat Android pernah dikaitkan dengan verifikasi profil di v0.1.5; namun beralih ke Mobile UA di v0.1.6 terbukti merusak FYP/Following, Search, video Profile, dan memunculkan double navbar.
   - *Mitigasi:* Tetap memakai **Desktop Chrome UA** yang **versi Chromium-nya disinkronkan dengan WebView perangkat** (tidak hardcoded usang & bebas `"; wv"`), dikombinasikan dengan 3 perbaikan hygiene v0.1.6 yang tetap dipertahankan (`mssdk*`/`verify*`/`*.ttwstatic.com` allowlist, `CookieManager.flush()`, dan proteksi penuh modal verifikasi puzzle). Ini memulihkan 100% fungsi v0.1.5 sambil tetap mengurangi pemicu verifikasi false-positive dibanding v0.1.5.
3. **Risiko Regresi pada `TikTokScriptBuilder.kt` (>2.700 baris):**
   - *Risiko:* Penambahan aturan anti-double-navbar atau selector Search/Profile bisa tidak sengaja mengganggu grid video profil atau FYP scroll-lock.
   - *Mitigasi:* Menerapkan guard eksplisit (`containsProfileContent`, `containsSearchContent`, `VERIFY_MODAL_SELECTOR`) dan memverifikasi seluruh kontrak regresi lewat `tests/test_qa_contracts.py` dan `RequestFilterAndScriptTest.kt`.

---

## 7. Komposisi Tim (`team_plan`)

| Role | Jumlah | Fokus Tugas |
|---|---:|---|
| `architect` | 1 | Memperbarui `ARCHITECTURE.md` dengan ADR v4.0: strategi Clean Desktop Chrome UA (sinkron versi Chromium WebView), defense-in-depth anti-double-navbar (CSS + JS), proteksi konten Profile/Search, pelestarian hygiene v0.1.6, dan *Parallel File Ownership Matrix*. |
| `mobile` | 1 | Mengimplementasikan `RequestFilter.buildDesktopUserAgent()` + `FALLBACK_DESKTOP_USER_AGENT` di `RequestFilter.kt`, memperbarui `MainActivity.configureWebView()` (pertahankan `CookieManager.flush()` & allowlist security), serta memperbarui `RequestFilterAndScriptTest.kt`. |
| `frontend` | 1 | Menambahkan defense-in-depth anti-double-navbar (CSS + `hideTikTokBottomNav()`), proteksi `containsSearchContent()` & `containsProfileContent()`, serta pembersihan sidebar halaman Search di `TikTokScriptBuilder.kt` (pertahankan zero `backdrop-filter`, proteksi modal verifikasi, dan FYP scroll-lock), serta memperbarui `docs/DESIGN.md`. |
| `qa-tester` | 1 | Memperbarui `tests/test_qa_contracts.py` untuk menguji AC-01..AC-07 dan EC-01..EC-06 (menyelaraskan kontrak UA ke Desktop Chrome UA v4.0 sambil mempertahankan 100% test CI/CD, DAG `needs`, WCAG AA, dan regression guards), menjalankan `python3 -m unittest discover -s tests -v`, dan menulis `docs/qa/QA_REPORT_V016_REGRESSION_FIX.md`. |
| `devops` | 1 | Memverifikasi `tests/test_devops_contracts.py` dan seluruh suite `python3 -m unittest discover -s tests -v` lulus 100%, serta memperbarui `docs/devops/DEPLOYMENT_LOG.md` dengan status sandbox dan langkah handoff manual (Gradle build/test, uji perangkat fisik, git push/PR). |
| `ui-ux` | 0 | Tidak diperlukan (tidak ada perubahan bahasa desain visual Pure Monochrome Dark). |
| `backend` | 0 | Tidak ada komponen backend. |
| `data-engineer` | 0 | Tidak ada komponen data pipeline. |

---

## 8. Backlog Teknis Terurut (Bebas Dependensi Sirkular)

1. **TASK-01 — Desain Arsitektur Perbaikan Regresi v0.1.6 (`architect`)**
   - *Depends on:* None
   - *Deliverable:* Pembaruan `ARCHITECTURE.md` (dan `docs/ARCHITECTURE.md`) berisi ADR v4.0 (`buildDesktopUserAgent`, anti-double-navbar CSS+JS, proteksi konten Profile/Search, pelestarian hygiene v0.1.6) dan *Parallel File Ownership Matrix*.
2. **TASK-02 — Implementasi Clean Desktop Chrome UA & Pembaruan JVM Unit Tests (`mobile`)**
   - *Depends on:* TASK-01
   - *Deliverable:* Pembaruan `RequestFilter.kt`, `MainActivity.kt`, dan `RequestFilterAndScriptTest.kt`.
3. **TASK-03 — Defense-in-Depth Anti-Double-Navbar & Proteksi Konten Search/Profile (`frontend`)**
   - *Depends on:* TASK-01 (paralel dengan TASK-02 berkat pemisahan kepemilikan file)
   - *Deliverable:* Pembaruan `TikTokScriptBuilder.kt` dan `docs/DESIGN.md`.
4. **TASK-04 — Pembaruan QA Static Contract Tests & Verifikasi 100% Pass (`qa-tester`)**
   - *Depends on:* TASK-02, TASK-03
   - *Deliverable:* Pembaruan `tests/test_qa_contracts.py`, eksekusi `python3 -m unittest discover -s tests -v` 100% PASS, dan `docs/qa/QA_REPORT_V016_REGRESSION_FIX.md`.
5. **TASK-05 — Verifikasi Kesiapan CI/CD Release & Handoff Manual (`devops`)**
   - *Depends on:* TASK-04
   - *Deliverable:* Verifikasi `tests/test_devops_contracts.py` & workflow CI/CD 100% PASS serta pembaruan `docs/devops/DEPLOYMENT_LOG.md` dengan instruksi handoff manual.
