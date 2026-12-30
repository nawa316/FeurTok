# Product Requirements Document (PRD) — FeurTok UI/UX Fix & Liquid Glass Redesign

**Project:** FeurTok (`proj-44a26f0f`)
**Platform:** Android (Kotlin, Min SDK 26, Target SDK 35) + Injected WebView JS/CSS (`tiktok.com`)
**Status:** Planning Approved (Ready for Architecture & Design)

---

## 1. Ringkasan Eksekutif & Konteks

FeurTok adalah aplikasi Android berbasis WebView untuk mengakses TikTok dengan pendekatan anti-doomscrolling (FYP grid bergaya YouTube dengan paginasi eksplisit, Watch View non-swipe, pemblokiran permukaan adiktif, dan Unlock Timer). Karena WebView menggunakan User-Agent desktop Chrome agar API feed TikTok tetap lengkap, terdapat dua bug UX kritis pada tampilan mobile serta kebutuhan pembaruan visual:

1. **Bug Halaman Profile:** Sidebar navigasi sebelah kiri versi desktop TikTok masih terlihat atau menyisakan gutter/margin kiri sehingga konten profil tidak tampil penuh (*full-width*) dan terfokus seperti aplikasi TikTok mobile asli.
2. **Bug FYP Scroll Lock:** Setelah menonton beberapa video di FYP (membuka dan menutup Watch View berulang kali atau saat batch feed baru masuk), halaman FYP terkadang macet dan tidak bisa di-scroll ke bawah.
3. **Redesign Tema Apple Liquid Glass (Dark Mode):** Mengubah tampilan aplikasi (baik WebView shell/halaman injeksi maupun chrome/dialog Android native) ke bahasa desain *Liquid Glass* ala Apple—permukaan *translucent frosted glass*, efek *backdrop-blur*, border tipis bercahaya (*specular hairline border*), shadow lembut berlapis, dan tetap nyaman di mata pada *dark mode*.

---

## 2. Scope & Non-Goals

### In-Scope
- **Perbaikan Bug Profile Left Sidebar (`TikTokScriptBuilder.kt`):** Menyembunyikan seluruh variasi sidebar kiri desktop TikTok (termasuk selector semantik, *hashed class*, `<aside>`, `nav`, dan panel fixed-left) serta menormalkan *computed* `margin-left`/`padding-left`/`grid-template-columns` agar halaman profil tampil 100% full-width mobile-native.
- **Perbaikan Bug FYP Scroll Lock (`TikTokScriptBuilder.kt`, `FeurWebView.kt`):** Menghilangkan penyebab scroll freeze setelah menonton beberapa video (mencegah rewrite `innerHTML` berulang tanpa perubahan state, menjaga & memulihkan posisi scroll `#feurtok-yt-shell`, membersihkan scroll-lock & fokus saat `closeWatchView()`, menegakkan `overflow-y: auto; touch-action: pan-y; overscroll-behavior-y: contain`, serta memastikan `FeurWebView` tidak pernah memblokir gesture scroll vertikal).
- **Tema Apple Liquid Glass Dark Mode:**
  - **WebView UI (`TikTokScriptBuilder.kt`):** Translucent glass cards, `backdrop-filter: blur(...) saturate(180%)`, border tipis bercahaya `rgba(255,255,255,0.14–0.24)` + inner top highlight, shadow lembut, ambient dark canvas nyaman di mata (`#07080B`–`#0D1017`), diterapkan pada FYP Grid, Watch View, Pagination Dock, Duration Chips, Search, Profile, dan Login.
  - **Native Android UI (`MonochromeTokens.kt`, `MainActivity.kt`, `SettingsDialog.kt`, `FloatingTimerPill.kt`, `ExpressiveSwitch.kt`, `themes.xml`):** Glass layered drawables (translucent fill + gradient luminous stroke + inner highlight sheen + soft elevation shadow) dengan dukungan blur opsional API 31+ (`RenderEffect` / window blur) dan fallback translucent elegan untuk API 26–30.
- **Dokumentasi & Pengujian:** Pembaruan `docs/DESIGN.md`, penambahan unit test di `app/src/test/java/com/feurtok/app/core/RequestFilterAndScriptTest.kt`, verifikasi CI/CD (`.github/workflows/build.yml`), serta commit, push, dan pull request.

### Non-Goals (Out of Scope)
- Tidak mengubah backend, server, atau database (aplikasi ini murni client-side Android/WebView).
- Tidak menghapus atau melemahkan fitur inti anti-doomscrolling (paginasi FYP, pemblokiran infinite scroll/Live/Shop/Ads, Unlock Timer, Permanent Lock).
- Tidak menambahkan dependensi pihak ketiga berat yang tidak diperlukan (tetap memakai AndroidX/WebKit dan Kotlin standar yang sudah ada).
- Tidak mengubah kebijakan Google OAuth di WebView.

---

## 3. Analisis Akar Masalah Teknis (Baseline Codebase)

1. **Profile Sidebar Bug (`TikTokScriptBuilder.kt`):**
   - CSS saat ini hanya menyembunyikan `[data-e2e="nav-sidebar"]`, `[class*="DivSideNavContainer"]`, dan `[class*="SideNavContainer"]`, sehingga melewatkan variasi elemen sidebar kiri terbaru (`aside`, `nav`, `[class*="Sider"]`, `[class*="SideNav"]`, `[class*="LeftBar"]`, atau container ancestor dari `[data-e2e="nav-foryou"]`).
   - Fungsi `enforceProfileMobileWidth()` hanya memeriksa *inline style* (`el.style.marginLeft`), padahal TikTok menerapkan offset kiri (`240px`) melalui CSS class (*computed style*).
2. **FYP Scroll Lock Bug (`TikTokScriptBuilder.kt` & `FeurWebView.kt`):**
   - `window.__feurtokSweep()` dan `addItems()` memanggil `renderShell()` yang selalu menimpa `shell.innerHTML = ...` secara penuh meski daftar item/halaman/filter tidak berubah. Pada Android Chromium WebView, penghancuran DOM berulang di dalam container `position: fixed; overflow-y: auto` saat/setelah membuka Watch View merusak *scroll compositor layer* dan mereset/mengunci scroll vertikal.
   - `renderWatchShell()` juga ikut dipanggil ulang saat `__feurtokSweep()` berjalan ketika `state.watchVideo` aktif.
   - `closeWatchView()` menghapus `#feurtok-watch-shell` tanpa memulihkan posisi scroll `#feurtok-yt-shell`, tanpa memastikan `touch-action: pan-y` dan `overflow-y: auto` aktif kembali, dan tanpa membersihkan potensi scroll-lock dari DOM TikTok di belakang layar.

---

## 4. User Stories & Acceptance Criteria (Objektif & Teruji QA)

### US-1: Halaman Profile Full-Width Tanpa Sidebar Kiri
> Sebagai pengguna FeurTok di HP, saya ingin saat membuka profil TikTok (`/@username` atau `/profile`), sidebar navigasi sebelah kiri benar-benar hilang dan tampilan profil memenuhi lebar layar secara rapi seperti aplikasi TikTok mobile asli.

- **AC-01:** Saat berada di rute profil (`isProfileRoute(location.pathname) === true`), seluruh variasi sidebar navigasi kiri desktop TikTok (termasuk `[data-e2e="nav-sidebar"]`, `[class*="SideNav"]`, `[class*="Sider"]`, `<aside>`/`<nav>` navigasi kiri, dan container ancestor dari link navigasi samping) tersembunyi (`display: none !important`).
- **AC-02:** Fungsi penormalan layout profil memeriksa `window.getComputedStyle(el)` (bukan hanya `el.style`) untuk menghapus `margin-left` / `padding-left` berlebih (mis. offset sidebar `>= 40px`) dan memaksa container utama profil menggunakan lebar `100%` tanpa *horizontal scroll* (`scrollWidth <= clientWidth`).
- **AC-03:** Grid video profil (`user-post-item-list`, `user-liked-item-list`, `favorites-item-list`, `user-repost-item-list`) tetap tampil 3 kolom simetris memenuhi lebar layar dengan header profil (avatar, handle, statistik, tombol aksi, tab) terpusat/rapi.

### US-2: FYP Tetap Lancar Di-Scroll Ke Bawah Setelah Menonton Beberapa Video
> Sebagai pengguna FeurTok, saya ingin bisa membuka dan menutup banyak video di FYP secara berulang tanpa pernah mengalami layar FYP macet / tidak bisa di-scroll ke bawah.

- **AC-04:** `renderShell()` menerapkan *render-signature diffing* (hanya menulis ulang DOM saat feedKey, page, pageSize, filter, jumlah/ID item pada halaman aktif, loadingNext, atau authRequired benar-benar berubah) sehingga sweep periodik atau event minor tidak menghancurkan scroll container.
- **AC-05:** Posisi scroll vertikal `#feurtok-yt-shell` (`scrollTop`) disimpan sebelum `openWatchView()` dan dipulihkan saat `closeWatchView()`, serta `#feurtok-yt-shell` dan `#feurtok-watch-shell` secara eksplisit memiliki `overflow-y: auto !important; touch-action: pan-y !important; overscroll-behavior-y: contain !important; height: 100% !important;`.
- **AC-06:** `window.__feurtokSweep()` tidak menulis ulang `renderWatchShell()` jika video yang sedang diputar di `state.watchVideo` sama dengan yang sudah ter-render, dan `closeWatchView()` selalu membersihkan elemen video, menghapus `#feurtok-watch-shell`, menyinkronkan class `feurtok-shell-open`, serta memastikan `#feurtok-yt-shell` tetap interaktif (`pointer-events: auto`).

### US-3: Tema Apple Liquid Glass (Dark Mode Comfortable)
> Sebagai pengguna FeurTok, saya ingin antarmuka aplikasi memiliki estetika Apple Liquid Glass (translucent frosted glass, backdrop-blur, border tipis bercahaya, shadow lembut) yang tetap nyaman digunakan dalam mode gelap.

- **AC-07 (WebView Liquid Glass):** CSS injeksi di `TikTokScriptBuilder.kt` menggunakan token warna dark-glass (`--ft-glass-bg`, `--ft-glass-bg-elevated`, `--ft-glass-border`, `--ft-glass-highlight`, `--ft-glass-shadow`, `--ft-canvas`), efek `backdrop-filter: blur(...) saturate(180%)` + `-webkit-backdrop-filter`, border tipis bercahaya (`1px solid rgba(255,255,255,0.14–0.22)` + inner top highlight `inset 0 1px 0 rgba(255,255,255,0.20)`), dan soft shadow pada kartu video, chip filter, pagination dock, Watch View topbar/info/aside, serta kartu Search/Profile.
- **AC-08 (Native Android Liquid Glass):** `MonochromeTokens.kt`, `MainActivity.kt`, `SettingsDialog.kt`, `FloatingTimerPill.kt`, `ExpressiveSwitch.kt`, dan `themes.xml` diperbarui dengan permukaan translucent dark glass, border tipis bercahaya (gradient stroke / inner specular highlight), shadow lembut, dan top bar / bottom nav dock / modal card / floating timer pill bergaya Liquid Glass.
- **AC-09 (Kenyamanan Dark Mode & Kontras):** Teks utama (`>= #F2F5FA`) dan teks sekunder (`>= rgba(242,245,250,0.70)`) di atas permukaan glass gelap memenuhi keterbacaan minimal rasio kontras WCAG AA (`>= 4.5:1` untuk teks normal, `>= 3:1` untuk teks besar/kontrol UI) tanpa silau berlebih.

---

## 5. Skenario Negatif & Edge Cases (EC-01..EC-05)

- **EC-01 (Hashed / Dynamic TikTok Sidebar on Profile):** Jika TikTok merender sidebar kiri menggunakan nama class acak/hashed (tanpa `DivSideNavContainer`) tetapi berupa `<aside>`/`<nav>` di tepi kiri (`left <= 8px`, lebar `140–320px`, tinggi `>= 50%` viewport) atau memiliki child `[data-e2e="nav-foryou"]` / `[data-e2e="nav-following"]`, skrip profil tetap mendeteksi dan menyembunyikannya serta menghapus *computed* `margin-left`/`padding-left` pada container konten utama.
- **EC-02 (Stress Test Buka-Tutup Watch View >= 5 Video + Background Fetch):** Membuka 5+ video berturut-turut (termasuk berpindah via "Rekomendasi Selanjutnya", menutup dengan tombol "← Back to grid" maupun tombol Back Android, sembari payload `addItems()` masuk di latar belakang) tidak boleh membuat `#feurtok-yt-shell` kehilangan kemampuan scroll vertikal atau meninggalkan `#feurtok-watch-shell` yatim (*orphaned*).
- **EC-03 (Graceful Fallback Android API 26–30 & WebView Tanpa Hardware Blur):** Pada perangkat Android API 26–30 (di mana `RenderEffect.createBlurEffect` / `setBackgroundBlurRadius` tidak tersedia) atau WebView yang menonaktifkan `backdrop-filter`, seluruh API spesifik versi dibungkus guard `Build.VERSION.SDK_INT >= Build.VERSION_CODES.S` (API 31) dan fallback warna translucent dark glass tetap tajam, terbaca, dan bebas `NoSuchMethodError` / crash.
- **EC-04 (Kompatibilitas Grayscale & Force Pure Dark):** Saat pengguna mengaktifkan mode **Grayscale** atau mematikan/menyalakan **Force Pure Dark** di Settings, tema Liquid Glass tetap menjaga keterbacaan kontras, tidak memunculkan warna menyilaukan, dan tidak mengganggu layout profil maupun scroll FYP.
- **EC-05 (Transisi Antar Tab & Native Bypass):** Berpindah dari FYP -> Watch View -> "Interact on TikTok" (`nativeBypass = true`) -> kembali ke FYP -> pindah ke Search -> pindah ke Profile -> kembali ke FYP harus selalu menyinkronkan class `feurtok-shell-open`, `feurtok-profile-page`, `feurtok-search-page` dengan benar sehingga scroll halaman Search/Profile/Login tidak pernah terkunci oleh `html.feurtok-shell-open`.

---

## 6. Risiko & Mitigasi (Berdasarkan Episodic Memory & Learned Rules)

| Risiko | Dampak | Mitigasi |
|---|---|---|
| Perubahan nama CSS class TikTok web (hashed class) | Sidebar kiri profil muncul kembali | Kombinasikan selector atribut `data-e2e`/semantik + deteksi geometris/struktural JS berbasis `getComputedStyle` & bounding rect pada `enforceProfileMobileWidth()`. |
| `innerHTML` re-render berulang di Android WebView | Scroll FYP macet & video Watch View berkedip | Terapkan signature diffing sebelum render, simpan/pulihkan `scrollTop`, dan kunci `touch-action: pan-y` + `overscroll-behavior-y: contain`. |
| Crash API blur pada Android API 26–30 | Crash saat membuka Settings/Dialog | Gunakan `Build.VERSION.SDK_INT >= Build.VERSION_CODES.S` guard dan LayerDrawable translucent glass sebagai baseline universal. |
| Keterbatasan binary Android SDK / Gradle di sandbox (ref: `ep-7ed12665`) | Build/test lokal bisa gagal jika SDK tidak terpasang | QA menulis & menjalankan unit test Kotlin (`RequestFilterAndScriptTest.kt`) + fallback static contract verification jika toolchain Gradle tidak tersedia, serta DevOps memverifikasi `.github/workflows/build.yml`. |

---

## 7. Backlog Teknis Terurut (Bebas Dependensi Sirkular)

1. **T-01 — Design Spec Liquid Glass & Profile Mobile (`ui-ux`):** Memperbarui `docs/DESIGN.md` dengan spesifikasi lengkap palet dark-glass, radius blur, specular borders, shadow, aturan kontras WCAG AA, dan layout profil mobile full-width.
2. **T-02 — Technical Architecture & Contracts (`architect`):** Menyusun desain teknis perbaikan Profile sidebar (CSS + JS computed-style), perbaikan FYP scroll lock (state diffing + scroll restoration + WebView touch safety), dan arsitektur drawable/token Liquid Glass API 26–35.
3. **T-03a — WebView Bug Fixes & Liquid Glass CSS (`frontend`, paralel dengan T-03b):** Memperbaiki bug Profile sidebar, memperbaiki bug FYP scroll lock, menerapkan Liquid Glass CSS di `TikTokScriptBuilder.kt`, dan memperbarui/menambah unit test di `RequestFilterAndScriptTest.kt`.
4. **T-03b — Native Android Liquid Glass UI & WebView Scroll Safety (`mobile`, paralel dengan T-03a):** Menerapkan Liquid Glass pada `MonochromeTokens.kt`, `MainActivity.kt`, `SettingsDialog.kt`, `FloatingTimerPill.kt`, `ExpressiveSwitch.kt`, `themes.xml`, serta memverifikasi keamanan scroll vertikal pada `FeurWebView.kt`.
5. **T-04 — QA Verification & Regression Testing (`qa-tester`, bergantung pada T-03a & T-03b):** Menguji seluruh AC-01..AC-09 dan EC-01..EC-05, menjalankan `./gradlew testDebugUnitTest` (atau static contract test jika sandbox tanpa Android SDK), dan melaporkan hasil QA.
6. **T-05 — CI/CD Readiness, Commit, Push & PR (`devops`, bergantung pada T-04):** Memverifikasi konfigurasi `.github/workflows/build.yml`, memastikan build/test siap rilis, lalu menyiapkan & mengeksekusi commit, push, dan pull request.

---

## 8. Komposisi Tim Dinamis (`team_plan`)

- **architect (1):** Arsitektur perbaikan 2 bug & sistem token Liquid Glass + code review.
- **ui-ux (1):** Desain Liquid Glass dark mode & spesifikasi layout profil mobile (`docs/DESIGN.md`).
- **frontend (1):** Implementasi WebView JS/CSS (`TikTokScriptBuilder.kt`) + unit test (`RequestFilterAndScriptTest.kt`).
- **mobile (1):** Implementasi Android native UI Liquid Glass (`MonochromeTokens.kt`, `MainActivity.kt`, `SettingsDialog.kt`, `FloatingTimerPill.kt`, `ExpressiveSwitch.kt`, `themes.xml`, `FeurWebView.kt`).
- **qa-tester (1):** Verifikasi menyeluruh AC-01..AC-09 & EC-01..EC-05.
- **devops (1):** Verifikasi CI/CD readiness (`.github/workflows/build.yml`) serta eksekusi commit, push, dan PR.
- **backend (0) & data-engineer (0):** Tidak diperlukan karena proyek murni aplikasi Android client-side UI/Frontend.
