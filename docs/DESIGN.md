# FeurTok Design System — Pure Monochrome Dark & Mobile Profile Spec

FeurTok menggabungkan arsitektur anti-doomscrolling (FYP grid bergaya YouTube dengan paginasi eksplisit, Watch View non-swipe, pemblokiran permukaan adiktif, dan Unlock Timer) dengan bahasa desain **Pure Monochrome Dark** yang ringan, kontras tinggi, dan konsisten di seluruh permukaan **Android Native UI** (`MonochromeTokens.kt`, `MainActivity.kt`, `SettingsDialog.kt`, `FloatingTimerPill.kt`, `ExpressiveSwitch.kt`, `themes.xml`) dan **WebView Injected UI** (`TikTokScriptBuilder.kt`).

---

## 1. Filosofi Desain: Pure Monochrome Dark (Lightweight & 60fps)

1. **True Black Canvas (`#000000`):** Latar belakang utama menggunakan hitam murni solid untuk menghemat daya OLED, menghilangkan beban overdraw ambient gradient, dan menjaga fokus penuh pada konten.
2. **Solid Elevated Surfaces (Zero Blur):** Kartu, dock navigasi, pagination bar, modal dialog, dan floating pill menggunakan permukaan solid datar (`#121212`, `#1C1C1C`, `#1E1E1E`) dengan hairline border `1px`/`1dp` (`#2A2A2A` / `#444444`). Seluruh `backdrop-filter`, `-webkit-backdrop-filter`, `LayerDrawable` berlapis, dan `FLAG_BLUR_BEHIND` dihapus 100% agar scrolling FYP dan transisi UI berjalan ringan 60fps.
3. **Monochrome Restraint:** Putih murni (`#FFFFFF`) menjadi satu-satunya aksen utama untuk CTA aktif, tab terpilih, chip aktif, dan switch aktif — tanpa warna distraktif.
4. **Verification Modal Integrity:** Seluruh override gaya gelap dan normalisasi layout profil secara eksplisit mengecualikan kontainer modal verifikasi/CAPTCHA resmi TikTok (`#tiktok-verify-ele`, `.captcha_verify_container`, `[id*="captcha"]`, `[class*="captcha"]`, `[class*="secsdk-captcha"]`) agar modal puzzle selalu tampil utuh, berwarna penuh, dan interaktif apabila TikTok menampilkannya.

---

## 2. Design Tokens

### 2.1 Color & Surface Tokens

| Token Semantik | CSS Variable (`TikTokScriptBuilder.kt`) | Nilai WebView (CSS) | Konstanta Android (`MonochromeTokens.kt`) | Nilai Android (ARGB) | Penggunaan |
|---|---|---|---|---|---|
| Canvas Base | `--ft-canvas` | `#000000` | `SURFACE` | `0xFF000000` | Latar belakang halaman, WebView backdrop, top/bottom chrome, `themes.xml` window background |
| Surface Base | `--ft-surface` | `#121212` | `SURFACE_CONTAINER` | `0xFF121212` | Video cards, pagination dock, list rows (`sealGroup`), modal cards, Search/Profile cards, empty/loading boxes |
| Surface Elevated | `--ft-surface-elevated` | `#1C1C1C` | `SURFACE_CONTAINER_HIGH` | `0xFF1E1E1E` | Tonal pills, Up-Next rows, Floating Timer Pill, input fokus, switch track unchecked |
| Surface Hover / Active | `--ft-surface-hover` | `#242424` | — | — | Feedback tekan (`:active`) tombol & kartu WebView |
| Border Standard | `--ft-border` | `#2A2A2A` | `OUTLINE_VARIANT` | `0xFF2A2A2A` | Hairline stroke `1px`/`1dp` kartu, container, divider |
| Border Strong | `--ft-border-strong` | `#444444` | `OUTLINE` | `0xFF444444` | Border tombol outlined, input fokus, Floating Timer Pill, switch track unchecked |
| Scrim | — | — | `SCRIM` | `0xCC000000` | Dimming backdrop untuk modal/overlay native |
| Text Primary | `--ft-text-primary` | `#FFFFFF` | `ON_SURFACE` | `0xFFFFFFFF` | Judul video, headline, label utama, ikon aktif |
| Text Secondary | `--ft-text-secondary` | `#B3B3B3` | `ON_SURFACE_VARIANT` | `0xFFB3B3B3` | Metadata kreator, ringkasan baris, header seksi, placeholder |
| Text Muted | `--ft-text-muted` | `#8E8E8E` | `ON_SURFACE_MUTED` | `0xFF8E8E8E` | Teks footer sekunder, label non-kritis, radio unchecked |
| Accent Primary | `--ft-primary` | `#FFFFFF` | `PRIMARY` | `0xFFFFFFFF` | Filled CTA buttons, active tab pill, active chip, checked switch |
| On Primary | `--ft-on-primary` | `#000000` | `ON_PRIMARY` | `0xFF000000` | Teks/ikon di atas tombol putih `PRIMARY` |
| Ripple / Press | — | — | `RIPPLE` | `0x29FFFFFF` | Feedback sentuhan (`RippleDrawable`) native |

### 2.2 Typography Scale

| Role | Font Family | Size | Weight | Line Height / Tracking |
|---|---|---|---|---|
| Settings Headline | `sans-serif-medium` | `30sp` | Medium (500) | `-0.02em` |
| Feed Title (WebView) | `-apple-system, BlinkMacSystemFont, "Roboto", sans-serif` | `24px` | SemiBold (600) | `-0.02em` |
| Title Large (Dialog / Card) | `sans-serif-medium` | `22sp` | Medium (500) | `-0.01em` |
| Watch Video Title | System Sans | `16px` | SemiBold (600) | `1.4` |
| Row Title / Action Pill | `sans-serif-medium` | `15sp–16sp` | Regular/Medium | `1.25` |
| Body Copy | `sans-serif` | `14sp` | Regular (400) | `1.3` |
| Section Label / Chip / Nav Tab | `sans-serif-medium` | `13sp` | Medium (500) | `0.01em` |
| Card Title (FYP / Up Next) | System Sans | `13px` | Medium (500) | `1.3` (2-line clamp) |
| Metadata / Caption / Duration | System Sans | `11.5px–12px` | Regular/SemiBold | `1.25` |

### 2.3 Spacing, Radius & Breakpoints

- **Spacing Scale:** `4dp`, `6dp`, `8dp`, `12dp`, `14dp`, `16dp`, `20dp`, `24dp`, `28dp`.
- **Corner Radius:**
  - `CORNER_XL_DP = 28dp` — Modal cards.
  - `CORNER_L_DP = 24dp` — Outer corners connected list groups (`sealGroup`), pagination dock, Watch View panels.
  - `CORNER_M_DP = 18dp` — FYP video cards, skeleton cards.
  - `CORNER_S_DP = 14dp` — Up-Next rows, Profile/Search grid items.
  - `CORNER_JOINT_DP = 4dp` — Inner joints pada connected list groups (gap vertikal `3dp`).
  - `CORNER_FULL_DP = 200dp` (`999px`) — Pill buttons, duration chips, search input, Floating Timer Pill.
- **Responsive Breakpoints:**
  - **Compact Portrait (`< 760px`):** FYP 2-kolom (atau 1-kolom via Settings), Profile 3-kolom, Watch View stacked (player di atas, "Rekomendasi Selanjutnya" di bawah).
  - **Medium / Landscape (`>= 760px`):** FYP 3-kolom; Watch View split 2-kolom (`64%` player utama, `36%` sidebar "Rekomendasi Selanjutnya" max `390px`) mulai `>= 780px`.
  - **Expanded / Tablet (`>= 1080px` landscape):** FYP 4-kolom, container max-width `1120px–1160px`.
- **Edge-to-Edge Safety:** Status bar, display cutout, dan gesture/3-button navigation bar insets selalu ditangani melalui `WindowInsetsCompat` (`systemBars() or displayCutout()`).

---

## 3. Aksesibilitas & Matriks Kontras WCAG AA/AAA (EC-04)

| Elemen | Foreground | Background | Rasio Kontras | Standar WCAG |
|---|---|---|---|---|
| Teks Utama di atas Canvas | `#FFFFFF` | `#000000` | **21.0 : 1** | AAA (Lulus AA >= 4.5:1) |
| Teks Utama di atas Surface | `#FFFFFF` | `#121212` | **18.7 : 1** | AAA (Lulus AA >= 4.5:1) |
| Teks Utama di atas Surface Elevated (WebView) | `#FFFFFF` | `#1C1C1C` | **17.1 : 1** | AAA (Lulus AA >= 4.5:1) |
| Teks Utama di atas Surface Elevated (Native) | `#FFFFFF` | `#1E1E1E` | **16.6 : 1** | AAA (Lulus AA >= 4.5:1) |
| Teks Sekunder di atas Canvas | `#B3B3B3` | `#000000` | **10.0 : 1** | AAA (Lulus AA >= 4.5:1) |
| Teks Sekunder di atas Surface | `#B3B3B3` | `#121212` | **8.9 : 1** | AAA (Lulus AA >= 4.5:1) |
| Teks Sekunder di atas Surface Elevated | `#B3B3B3` | `#1C1C1C` | **8.1 : 1** | AAA (Lulus AA >= 4.5:1) |
| Teks Muted di atas Surface | `#8E8E8E` | `#121212` | **5.7 : 1** | AA (Lulus AA >= 4.5:1) |
| Primary Pill Button | `#000000` | `#FFFFFF` | **21.0 : 1** | AAA (Lulus AA >= 4.5:1) |

### Aturan Aksesibilitas Tambahan
- **Target Sentuh Minimum:** Semua tombol interaktif native minimal `minHeight = 48dp` (`52dp` untuk pill button utama, `64dp` untuk list row); di WebView minimal `min-height: 40px` dengan padding nyaman.
- **Navigasi Keyboard & Focus State:** Di WebView, seluruh `.ft-card`, `.ft-chip`, `.ft-pill-btn`, `.ft-upnext-row` memiliki `:focus-visible { outline: 2px solid #FFFFFF; outline-offset: 2px; }`.
- **Label & Peran Semantik:** `ExpressiveSwitch` mempertahankan `AccessibilityNodeInfo` (`Switch`, `isCheckable`, `isChecked`); tombol WebView menggunakan `<button type="button">`.
- **Rendering Universal API 26–35:** Seluruh komponen Native menggunakan single-layer `GradientDrawable` (+ `RippleDrawable` bila klikabel) tanpa percabangan blur API versi OS, sehingga identik dan bebas crash di API 26–35.

---

## 4. Spesifikasi Komponen & Seluruh State UI

### 4.1 Native Android Chrome (`MainActivity.kt`, `FloatingTimerPill.kt`, `SettingsDialog.kt`, `ExpressiveSwitch.kt`)

1. **Top Bar & Native Search Bar:**
   - **Default:** Permukaan solid `SURFACE` (`#000000`) dengan divider `1px` (`OUTLINE_VARIANT`). Brand `◇ FeurTok` (`ON_SURFACE`), tombol `Search` (`SURFACE_CONTAINER`), tombol `Settings` (`SURFACE_CONTAINER_HIGH`).
   - **Success (Update Available):** Tombol `Settings` menampilkan indikator `Settings •`.
   - **Search Active:** `searchBarContainer` muncul dengan input pill `SURFACE_CONTAINER`, border `OUTLINE` saat fokus, dan tombol `Cari` bergaya `PRIMARY` (`#FFFFFF` / `#000000`).
2. **Bottom Navigation Dock:**
   - **Default:** Container solid `SURFACE` (`#000000`) dengan divider atas `OUTLINE_VARIANT`.
   - **Active Tab:** Pill `PRIMARY` (`#FFFFFF`) dengan teks `ON_PRIMARY` (`#000000`).
   - **Inactive Tab:** Teks `ON_SURFACE_VARIANT` (`#B3B3B3`), transparan, ripple putih `RIPPLE`.
3. **Floating Timer Pill (`FloatingTimerPill.kt`):**
   - **Default (Active Session):** Pill `CORNER_FULL_DP`, permukaan solid `SURFACE_CONTAINER_HIGH` (`#1E1E1E`), border `OUTLINE` (`#444444`), teks `◔ MM:SS` (`ON_SURFACE`). Dapat di-drag bebas.
   - **Paused / Inactive (`empty`):** `View.GONE`.
4. **Settings Dialog (`SettingsDialog.kt`) & `ExpressiveSwitch.kt`:**
   - **Default:** Full-screen true black (`SURFACE`), connected list groups (`sealGroup`) menggunakan single-layer solid `SURFACE_CONTAINER` (`#121212`) + hairline border `OUTLINE_VARIANT` (`#2A2A2A`).
   - **Disabled / Frozen (Permanent Lock):** `alpha = 0.38f`, non-clickable.
   - **ExpressiveSwitch:** Track `52×32dp`, unchecked solid `SURFACE_CONTAINER_HIGH` + stroke `OUTLINE`; checked bertransisi halus (`180ms`) ke `PRIMARY` (`#FFFFFF`) dengan thumb `ON_PRIMARY` dan ikon centang `PRIMARY`.

### 4.2 WebView FYP & Following Grid (`#feurtok-yt-shell`)

| State | Spesifikasi Visual & Perilaku |
|---|---|
| **`default` (Loaded Grid)** | Latar `--ft-canvas` (`#000000`). Header judul (`For You` / `Following`) + subtitle status halaman + tombol solid pill (`8/hal ▾`, `Refresh`). Baris chip filter durasi (`All`, `< 30s`, `30s–2m`, `> 2m`) dengan chip aktif `PRIMARY`. Grid video berisi `.ft-card` solid (`--ft-surface`, `border: 1px solid var(--ft-border)`, `border-radius: 18px`, tanpa blur/shadow). Badge durasi `.ft-dur` solid gelap (`rgba(0, 0, 0, 0.84)`). Pagination dock (`.ft-pagination`) solid `--ft-surface` `border-radius: 24px`. |
| **`loading` (Initial / Next Batch)** | Saat batch awal kosong: 4 `.ft-skel-card` solid (`--ft-surface` + `--ft-border`) + `.ft-empty-box` berstatus `Loading For You batch…`. Saat memuat halaman berikutnya: tombol next berubah menjadi `Memuat +N…` dalam state `disabled`. |
| **`empty` (Filter Kosong)** | `.ft-empty-box` solid menampilkan pesan `No videos match this duration filter` dan tombol primary `Show all videos`. |
| **`error` / `auth-required` (Following)** | `.ft-empty-box` menampilkan instruksi login Email / Username / No. HP dengan tombol `Login Email / HP` (`PRIMARY`) dan `Coba lagi`. |
| **`success` (Scroll Continuity)** | Container `#feurtok-yt-shell` mengunci `overflow-y: auto !important; touch-action: pan-y !important; overscroll-behavior-y: contain !important; height: 100% !important;`. `installScrollIsolation()` di `document-start` mengisolasi `touchmove`/`wheel` (capture-phase pasif) khusus untuk `#feurtok-yt-shell` & `#feurtok-watch-shell` (mengecualikan modal captcha/verifikasi). Render-signature diffing (`lastShellSignature`) mencegah penulisan ulang DOM yang tidak perlu, hanya satu scroll container aktif pada satu waktu (`#feurtok-yt-shell` disembunyikan saat Watch View terbuka), dan `closeWatchView()` memulihkan inline lock, reflow compositor, serta `savedGridScrollTop` dalam blok `try...finally` + `requestAnimationFrame`. |

### 4.3 WebView Watch View (`#feurtok-watch-shell`)

| State | Spesifikasi Visual & Perilaku |
|---|---|
| **`default` (Playing)** | Sticky topbar solid (`.ft-watch-topbar`, `--ft-canvas`, border bawah `--ft-border`) dengan tombol `← Back to grid`, `1x` speed, `Loop: Off/On`. `.ft-player-box` (`#000000`, `border-radius: 20px`, border `--ft-border`, `touch-action: pan-y !important`) membungkus `<video>` (`max-height: 68vh`, `touch-action: pan-y !important`) agar gestur gulir vertikal di atas video tidak membekukan Watch View. Kartu `.ft-video-info` dan panel `.ft-watch-aside` ("Rekomendasi Selanjutnya") menggunakan permukaan solid `--ft-surface`. Setiap `.ft-upnext-row` menggunakan `--ft-surface-elevated` dengan `border-radius: 14px`. |
| **`success` (Video Ended)** | `.ft-ended-banner` solid (`--ft-surface-elevated`) muncul dengan tombol `Replay` (`PRIMARY`). |
| **`error` (Stream Unavailable / Expired)** | `.ft-player-fallback` menampilkan pesan jelas dengan tombol primary `Open clean TikTok player`. |
| **`empty` (No Up-Next)** | Panel `.ft-watch-aside` menampilkan teks sekunder `Browse more FYP batches to populate Up Next recommendations.` (atau tersembunyi jika `RELATED_VIDEOS` diblokir). |

---

## 5. Spesifikasi Layout Profile & Search Mobile Full-Width, Anti-Double-Navbar & Proteksi Modal Verifikasi

### 5.1 Penghilangan Sidebar Kiri & Normalisasi Lebar Profile dan Search (Zero Regression)
1. **CSS Selector Komprehensif:** Saat `html.feurtok-profile-page` atau `html.feurtok-search-page` aktif, sembunyikan `[data-e2e="nav-sidebar"]`, `[data-e2e="side-nav"]`, `[class*="SideNav"]`, `[class*="Sider"]`, `[class*="LeftBar"]`, `aside:not(.ft-watch-aside)`, `nav:not([role="tablist"])`, dan `[role="navigation"]:not([role="tablist"])`. Kontainer utama Search (`#main-content-general_search`, `#main-content-search_video`, `#main-content-search_user`, `[class*="DivSearchWrapper"]`) dinormalisasi ke `width: 100%`, `max-width: 100%`, `margin-left: 0`, `margin-right: 0`.
2. **Deteksi Struktural & Geometris JS (`enforceProfileMobileWidth()` & `enforceSearchMobileWidth()`):**
   - Mendeteksi anchor navigasi (`[data-e2e="nav-foryou"]`, dll.) serta panel left-rail geometris tanpa menyentuh konten utama.
   - Membaca `window.getComputedStyle(el)` untuk menormalkan `margin-left`, `padding-left`, `grid-template-columns`, dan `min-width`.
3. **Proteksi Konten Profile & Search (`containsProfileContent` & `containsSearchContent`):**
   - `containsProfileContent(el)` melindungi `[data-e2e="user-title"]`, `[data-e2e="user-post-item-list"]`, `[data-e2e="user-post-item"]`, `[data-e2e="user-liked-item-list"]`, `[data-e2e="favorites-item-list"]`, `[data-e2e="user-repost-item-list"]`, `[data-e2e="user-avatar"]`, dan `#main-content-others_homepage`.
   - `containsSearchContent(el)` melindungi `[data-e2e="search_top-item-list"]`, `[data-e2e="search-video-item-list"]`, `[data-e2e="search-user-item"]`, `#main-content-general_search`, `#main-content-search_video`, dan `#main-content-search_user`.
   - `hideLeftSidebarElement(el)` dan `hideTikTokBottomNav()` selalu melewati elemen yang memenuhi `containsProfileContent(el) || containsSearchContent(el)`.
4. **Grid Video Profile & Hasil Search:**
   - Profile (`[data-e2e="user-post-item-list"]`, `user-liked-item-list`, `favorites-item-list`, `user-repost-item-list`) menggunakan grid 3 kolom (`repeat(3, minmax(0, 1fr))`, `gap: 6px`).
   - Search (`[data-e2e="search_top-item-list"]`, `[data-e2e="search-video-item-list"]`) menggunakan grid 2 kolom (`repeat(2, minmax(0, 1fr))`, `gap: 10px`).

### 5.2 Defense-in-Depth Anti-Double-Navbar (CSS + `hideTikTokBottomNav()`)
1. **Lapisan 1 — CSS Universal & Page-Scoped:** Menyembunyikan `[data-e2e="bottom-nav"]`, `[class*="BottomNav"]`, `[class*="DivBottomNav"]`, `[class*="TabBar"]`, `[class*="FooterNav"]`, serta `footer` pada `html.feurtok-search-page` dan `html.feurtok-profile-page` dengan pengecualian `#feurtok-yt-shell`, `#feurtok-watch-shell`, dan kontainer verifikasi/captcha.
2. **Lapisan 2 — JS Geometric Guard (`hideTikTokBottomNav()`):** Dipanggil pada `window.__feurtokSweep()`, `MutationObserver`, dan interval 1.1 detik untuk menyembunyikan elemen `position: fixed`/`sticky` yang menempel di dasar viewport (`rect.bottom >= vh - 8`, `rect.height <= 110`, `rect.width >= vw * 0.6`) sambil mengecualikan `#feurtok-yt-shell`, `#feurtok-watch-shell`, `VERIFY_MODAL_SELECTOR`, `containsProfileContent(el)`, dan `containsSearchContent(el)` agar hanya `bottomNavBar` native FeurTok yang tampil.

### 5.3 Proteksi Modal Verifikasi / Puzzle CAPTCHA
1. **Deteksi Modal (`VERIFY_MODAL_SELECTOR`, `isAuthOrVerifyPresent()` & `trackVerificationTransition()`):**
   - Mendeteksi rute auth (`/login`, `/signup`, `/passport`) serta kontainer `#tiktok-verify-ele`, `.captcha_verify_container`, `#captcha_container`, `.verify-modal`, `[data-e2e="captcha"]`, `[id*="captcha"]`, `[class*="captcha"]`, `[class*="secsdk-captcha"]`, `[class*="captcha-verify"]`, `[class*="verify-bar"]`, `iframe[src*="captcha"]`, dan `iframe[src*="verify"]`.
   - Sengaja tidak memakai `[class*="verify"]` polos pada deteksi boolean JS agar tidak false-positive pada badge centang verifikasi kreator.
   - `trackVerificationTransition()` memantau transisi `state.wasVerifyPresent` dari `true` ke `false` dan memanggil `FeurTokBridge.onVerificationCompleted()` sekali per transisi agar cookie hasil verifikasi langsung di-flush oleh lapisan native.
2. **Early Return, Scroll Exclusion & DOM Guard:**
   - `installScrollIsolation()` secara eksplisit melewati seluruh elemen di dalam `VERIFY_EXCLUSION_SEL` sebelum mengisolasi `#feurtok-yt-shell, #feurtok-watch-shell` sehingga gestur geser slider puzzle tidak pernah terintersepsi.
   - `enforceProfileMobileWidth()`, `enforceSearchMobileWidth()`, dan `hideTikTokBottomNav()` segera berhenti (`if (isAuthOrVerifyPresent()) return;`) saat modal verifikasi aktif.
   - `hideLeftSidebarElement()` dan `hideOpenAppPrompts()` melewati elemen di dalam `VERIFY_MODAL_SELECTOR`.
3. **CSS Exclusion & Color Preservation:**
   - Reset latar gelap (`:where(...)`), override `button`, `max-width`, dan `filter: grayscale(100%)` pada SVG mengecualikan seluruh kontainer captcha/verifikasi, dan blok proteksi eksplisit memastikan `#tiktok-verify-ele`, `.captcha_verify_container`, `[id*="captcha"]`, `[class*="captcha"]`, `[class*="secsdk-captcha"]`, `[class*="captcha-verify"]`, dan `[class*="verify-bar"]` mempertahankan `max-width: none !important`, `touch-action: auto !important`, serta `filter: none !important` untuk seluruh elemen anaknya.
