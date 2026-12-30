# FeurTok Design System — Apple Liquid Glass (Dark Mode) & Mobile Profile Spec

FeurTok menggabungkan arsitektur anti-doomscrolling (FYP grid bergaya YouTube dengan paginasi eksplisit, Watch View non-swipe, pemblokiran permukaan adiktif, dan Unlock Timer) dengan bahasa desain **Apple Liquid Glass Dark Mode** yang konsisten di seluruh permukaan **Android Native UI** (`MonochromeTokens.kt`, `MainActivity.kt`, `SettingsDialog.kt`, `FloatingTimerPill.kt`, `ExpressiveSwitch.kt`, `themes.xml`) dan **WebView Injected UI** (`TikTokScriptBuilder.kt`).

---

## 1. Filosofi Desain: Apple Liquid Glass (Dark Mode Comfortable)

1. **Ambient Obsidian Canvas:** Latar belakang utama menggunakan dark obsidian bernuansa cool-slate (`#080A0F`–`#0B0E14`) dengan gradasi ambient sangat halus, bukan hitam datar keras, agar permukaan kaca memiliki kedalaman alami namun tetap nyaman di mata saat sesi malam hari.
2. **Translucent Frosted Glass Surfaces:** Kartu, dock navigasi, pagination bar, modal dialog, dan floating pill menggunakan permukaan semi-transparan dengan `backdrop-filter: blur(...) saturate(180%)` (WebView) dan `LayerDrawable` berlapis (Android Native).
3. **Luminous Specular Borders:** Setiap permukaan kaca dibatasi oleh hairline border tipis `1px`/`1dp` bernuansa putih transparan (`rgba(255, 255, 255, 0.14–0.24)`) ditambah *inner top specular highlight* (`inset 0 1px 0 rgba(255, 255, 255, 0.22)`) yang meniru pantulan cahaya tepi kaca ala Apple.
4. **Soft Layered Shadows:** Elevasi dicapai lewat shadow lembut berlapis (`rgba(0, 0, 0, 0.42–0.55)`) tanpa garis tepi keras.
5. **Monochrome Restraint:** Tetap mempertahankan disiplin anti-distraksi FeurTok—putih murni (`#FFFFFF`) sebagai satu-satunya aksen utama untuk CTA aktif, tab terpilih, chip aktif, dan switch aktif.

---

## 2. Design Tokens

### 2.1 Color & Glass Surface Tokens

| Token Semantik | CSS Variable (`TikTokScriptBuilder.kt`) | Nilai WebView (CSS) | Konstanta Android (`MonochromeTokens.kt`) | Nilai Android (ARGB) | Penggunaan |
|---|---|---|---|---|---|
| Canvas Base | `--ft-canvas` | `#080A0F` | `SURFACE` | `0xFF080A0F` | Latar belakang halaman, WebView backdrop, window background |
| Canvas Ambient | `--ft-canvas-ambient` | `radial-gradient(circle at 18% 0%, rgba(120,145,190,0.10), transparent 48%), radial-gradient(circle at 85% 18%, rgba(255,255,255,0.05), transparent 42%), #080A0F` | `SURFACE_AMBIENT` | `0xFF0D1119` | Gradient halus latar belakang agar efek frosted glass terlihat hidup |
| Glass Chrome | `--ft-glass-chrome` | `rgba(14, 17, 24, 0.76)` | `GLASS_CHROME` | `0xC20E1118` | Top bar, bottom nav dock, Watch View sticky topbar |
| Glass Base | `--ft-glass-bg` | `rgba(22, 26, 36, 0.62)` | `SURFACE_CONTAINER` | `0x9E161A24` | Video cards, list rows, Search/Profile cards, empty/loading boxes |
| Glass Elevated | `--ft-glass-bg-elevated` | `rgba(32, 38, 52, 0.72)` | `SURFACE_CONTAINER_HIGH` | `0xB8202634` | Pagination dock, tonal pills, modal cards, status cards, chips |
| Glass High / Float | `--ft-glass-bg-high` | `rgba(44, 52, 70, 0.78)` | `GLASS_FLOAT` | `0xC72C3446` | Floating Timer Pill, active hover/pressed surface |
| Glass Scrim | `--ft-glass-scrim` | `rgba(5, 7, 11, 0.74)` | `GLASS_SCRIM` | `0xBD05070B` | Dimming backdrop untuk modal dialog |
| Specular Border | `--ft-glass-border` | `rgba(255, 255, 255, 0.14)` | `OUTLINE_VARIANT` | `0x24FFFFFF` | Hairline stroke `1px`/`1dp` kartu & container |
| Specular Border Strong | `--ft-glass-border-strong` | `rgba(255, 255, 255, 0.24)` | `OUTLINE` | `0x3DFFFFFF` | Border dock melayang, Floating Timer Pill, input fokus, tombol outlined |
| Specular Top Highlight | `--ft-glass-highlight` | `rgba(255, 255, 255, 0.22)` | `GLASS_SPECULAR_TOP` | `0x38FFFFFF` | Pantulan tepi atas (`inset 0 1px 0`) / gradient stroke atas |
| Text Primary | `--ft-text-primary` | `#F2F5FA` | `ON_SURFACE` | `0xFFF2F5FA` | Judul video, headline, label utama, ikon aktif |
| Text Secondary | `--ft-text-secondary` | `#B2BAC8` | `ON_SURFACE_VARIANT` | `0xFFB2BAC8` | Metadata kreator, ringkasan baris, header seksi, placeholder |
| Text Muted | `--ft-text-muted` | `#8A93A5` | `ON_SURFACE_MUTED` | `0xFF8A93A5` | Teks footer sekunder, durasi non-kritis, label disabled |
| Accent Primary | `--ft-primary` | `#FFFFFF` | `PRIMARY` | `0xFFFFFFFF` | Filled CTA buttons, active tab pill, active chip, checked switch |
| On Primary | `--ft-on-primary` | `#0B0E14` | `ON_PRIMARY` | `0xFF0B0E14` | Teks/ikon di atas tombol putih `PRIMARY` |
| Ripple / Press | `--ft-ripple` | `rgba(255, 255, 255, 0.16)` | `RIPPLE` | `0x29FFFFFF` | Feedback sentuhan (ripple/active state) |

### 2.2 Blur, Saturation & Shadow Tokens

| Level | WebView CSS (`backdrop-filter` & `-webkit-backdrop-filter`) | WebView `box-shadow` | Android Native Elevation & Shadow |
|---|---|---|---|
| **SM** (Chip, Pill, Duration Badge) | `blur(12px) saturate(160%)` | `0 4px 14px rgba(0, 0, 0, 0.32), inset 0 1px 0 rgba(255, 255, 255, 0.18)` | `elevation = 3dp` |
| **MD** (Card, Pagination Dock, Info Box) | `blur(20px) saturate(180%)` | `0 10px 28px rgba(0, 0, 0, 0.42), inset 0 1px 0 rgba(255, 255, 255, 0.20)` | `elevation = 6dp` |
| **LG** (Sticky Topbar, Floating Pill, Modal) | `blur(28px) saturate(190%)` | `0 16px 40px rgba(0, 0, 0, 0.56), inset 0 1px 0 rgba(255, 255, 255, 0.24)` | `elevation = 12dp` (API 28+: `outlineSpotShadowColor = 0x99000000`, `outlineAmbientShadowColor = 0x66000000`) |

### 2.3 Typography Scale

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

### 2.4 Spacing, Radius & Breakpoints

- **Spacing Scale:** `4dp`, `6dp`, `8dp`, `12dp`, `14dp`, `16dp`, `20dp`, `24dp`, `28dp`.
- **Corner Radius:**
  - `CORNER_XL_DP = 28dp` — Modal cards, floating bottom nav dock.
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

## 3. Aksesibilitas & Matriks Kontras WCAG AA (AC-09 & EC-04)

Seluruh pasangan warna dihitung terhadap warna komposit terburuk (*worst-case opaque blend* di atas `#080A0F` maupun saat *fallback* tanpa blur):

| Elemen | Foreground | Background (Efektif) | Rasio Kontras | Standar WCAG |
|---|---|---|---|---|
| Teks Utama di atas Canvas | `#F2F5FA` | `#080A0F` | **18.4 : 1** | AAA (Lulus AA >= 4.5:1) |
| Teks Utama di atas Glass Base | `#F2F5FA` | `#161A24` (komposit) | **15.7 : 1** | AAA (Lulus AA >= 4.5:1) |
| Teks Utama di atas Glass Elevated | `#F2F5FA` | `#202634` (komposit) | **13.5 : 1** | AAA (Lulus AA >= 4.5:1) |
| Teks Utama di atas Glass High | `#F2F5FA` | `#2C3446` (komposit) | **11.1 : 1** | AAA (Lulus AA >= 4.5:1) |
| Teks Sekunder di atas Glass Base | `#B2BAC8` | `#161A24` (komposit) | **8.8 : 1** | AAA (Lulus AA >= 4.5:1) |
| Teks Sekunder di atas Glass Elevated | `#B2BAC8` | `#202634` (komposit) | **7.5 : 1** | AAA (Lulus AA >= 4.5:1) |
| Teks Muted di atas Glass Base | `#8A93A5` | `#161A24` (komposit) | **5.5 : 1** | AA (Lulus AA >= 4.5:1) |
| Primary Pill Button | `#0B0E14` | `#FFFFFF` | **19.1 : 1** | AAA (Lulus AA >= 4.5:1) |
| Specular Border (Kontrol UI) | `rgba(255,255,255,0.24)` | `#080A0F` | Non-text accent + luminance step | Terbaca jelas di dark mode |

### Aturan Aksesibilitas Tambahan
- **Target Sentuh Minimum:** Semua tombol interaktif native minimal `minHeight = 48dp` (`52dp` untuk pill button utama, `64dp` untuk list row); di WebView minimal `min-height: 40px–44px` dengan padding nyaman.
- **Navigasi Keyboard & Focus State:** Di WebView, seluruh `.ft-card`, `.ft-chip`, `.ft-pill-btn`, `.ft-upnext-row` harus memiliki `:focus-visible { outline: 2px solid rgba(255, 255, 255, 0.72); outline-offset: 2px; }`.
- **Label & Peran Semantik:** `ExpressiveSwitch` mempertahankan `AccessibilityNodeInfo` (`Switch`, `isCheckable`, `isChecked`); tombol WebView menggunakan `<button type="button">` dan teks deskriptif yang jelas.
- **Kompatibilitas Grayscale & Force Pure Dark (EC-04):**
  - Saat **Grayscale** aktif, seluruh elemen kehilangan kromatisitas, namun tangga luminance Liquid Glass (`#080A0F` < `#161A24` < `#202634` < `#2C3446` < `#FFFFFF`) serta specular hairline border tetap mempertahankan pemisahan visual yang tajam.
  - Saat **Force Pure Dark** mati (`false`), shell FYP/Watch dan chrome native tetap memakai Liquid Glass dark mode yang konsisten tanpa merusak layout Profile atau scroll FYP.

---

## 4. Strategi Fallback Android API 26–30 & WebView Tanpa Blur (EC-03)

Aplikasi menargetkan `minSdk = 26` dan `targetSdk = 35`. Seluruh efek Liquid Glass harus **100% bebas crash (`NoSuchMethodError` / `VerifyError`)** pada perangkat lama.

### 4.1 Native Android (`MonochromeTokens.kt` & Dialogs)
- **Baseline Universal (API 26–35):**
  - Semua permukaan glass dibangun menggunakan `LayerDrawable` standar Android SDK:
    1. **Layer 0 (Base Translucent Fill):** `GradientDrawable` vertikal halus (mis. `GLASS_ELEVATED` atas sedikit lebih terang `0xC4262E3E` ke bawah `0xB3181D28`).
    2. **Layer 1 (Top Specular Sheen):** `GradientDrawable` gradasi linear atas-ke-bawah (`0x26FFFFFF` -> `0x05FFFFFF` -> `0x00FFFFFF`) untuk ilusi pantulan cahaya kaca.
    3. **Layer 2 (Luminous Hairline Border):** `GradientDrawable` transparan dengan `stroke = 1dp` berwarna `OUTLINE_VARIANT` (`0x24FFFFFF`) atau `OUTLINE` (`0x3DFFFFFF`).
  - Dibungkus `RippleDrawable(RIPPLE, layerDrawable, mask)` untuk elemen klikabel.
- **Progressive Enhancement (API 31+ / Android 12+):**
  - Selalu dibungkus guard eksplisit:
    ```kotlin
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        // Opsional: window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        // window.attributes.blurBehindRadius = 28
        // window.setBackgroundBlurRadius(32) // khusus window dialog/modal yang mendukung
    }
    ```
  - Tidak pernah memanggil `RenderEffect` atau `setBackgroundBlurRadius` tanpa cek `Build.VERSION.SDK_INT >= Build.VERSION_CODES.S`.

### 4.2 WebView (`TikTokScriptBuilder.kt`)
- Selalu deklarasikan `-webkit-backdrop-filter` berdampingan dengan `backdrop-filter`.
- Sediakan fallback `@supports` untuk WebView yang menonaktifkan composited backdrop blur:
  ```css
  @supports not ((backdrop-filter: blur(1px)) or (-webkit-backdrop-filter: blur(1px))) {
    :root {
      --ft-glass-bg: rgba(22, 26, 36, 0.90);
      --ft-glass-bg-elevated: rgba(30, 36, 48, 0.94);
      --ft-glass-chrome: rgba(12, 15, 22, 0.96);
    }
  }
  ```

---

## 5. Spesifikasi Komponen & Seluruh State UI

Setiap komponen mendokumentasikan state `default`, `loading`, `empty`, `error`, dan `success` (bila relevan).

### 5.1 Native Android Chrome (`MainActivity.kt`, `FloatingTimerPill.kt`, `SettingsDialog.kt`, `ExpressiveSwitch.kt`)

1. **Top Bar & Native Search Bar:**
   - **Default:** Permukaan `GLASS_CHROME` dengan garis pemisah bawah halus `1px` (`OUTLINE_VARIANT`). Brand `◇ FeurTok` (`ON_SURFACE`), tombol `Search` (pill glass `SURFACE_CONTAINER` + hairline border), tombol `Settings` (pill glass `SURFACE_CONTAINER_HIGH` + border lebih terang).
   - **Success (Update Available):** Tombol `Settings` menampilkan indikator titik `Settings •` dengan kontras tinggi.
   - **Search Active:** `searchBarContainer` muncul dengan input pill `GLASS_BASE`, border `OUTLINE` saat fokus, dan tombol `Cari` bergaya `PRIMARY` (`#FFFFFF` / `#0B0E14`).
2. **Bottom Navigation Dock:**
   - **Default:** Container melayang/tersemat di bawah dengan permukaan `GLASS_CHROME`, padding inset navigasi sistem, dan hairline border atas `OUTLINE_VARIANT`.
   - **Active Tab:** Pill `PRIMARY` (`#FFFFFF`) dengan teks `ON_PRIMARY` (`#0B0E14`).
   - **Inactive Tab:** Teks `ON_SURFACE_VARIANT` (`#B2BAC8`), transparan, ripple putih `RIPPLE`.
3. **Floating Timer Pill (`FloatingTimerPill.kt`):**
   - **Default (Active Session):** Pill `CORNER_FULL_DP`, permukaan `GLASS_FLOAT`, border bercahaya `OUTLINE` (`0x4DFFFFFF`), elevasi `8dp`, teks `◔ MM:SS` (`ON_SURFACE`). Dapat di-drag bebas.
   - **Paused / Inactive (`empty`):** `View.GONE`.
   - **Tap Action:** Membuka glass modal card (`showMonochromeCard`) dengan opsi **Pause** (`FILLED`) dan **Skip** (`OUTLINED`).
4. **Settings Dialog (`SettingsDialog.kt`) & `ExpressiveSwitch.kt`:**
   - **Default:** Full-screen ambient obsidian (`SURFACE`), connected list groups (`sealGroup`) menggunakan glass layered rows (`24dp` sudut luar, `4dp` sudut dalam, `3dp` gap, border tipis `0x1FFFFFFF`).
   - **Disabled / Frozen (Permanent Lock):** `alpha = 0.38f`, non-clickable, deskripsi menampilkan keterangan `(frozen by Permanent lock)`.
   - **ExpressiveSwitch:** Track `52×32dp`, unchecked menggunakan translucent glass fill (`SURFACE_CONTAINER_HIGH`) + stroke `OUTLINE`; checked bertransisi halus (`180ms`) ke `PRIMARY` (`#FFFFFF`) dengan thumb `ON_PRIMARY` dan ikon centang `PRIMARY`.
5. **Native Overlay Cards (Blocked Surface / Search Empty / Profile Login Prompt):**
   - Backdrop `GLASS_SCRIM` (`0xBD05070B`), kartu utama `CORNER_XL_DP` (`28dp`) dengan glass layered surface, specular top sheen, border `OUTLINE`, shadow lembut, dan tombol aksi pill (`FILLED` + `OUTLINED`).

### 5.2 WebView FYP & Following Grid (`#feurtok-yt-shell`)

| State | Spesifikasi Visual & Perilaku |
|---|---|
| **`default` (Loaded Grid)** | Latar `--ft-canvas-ambient`. Header judul (`For You` / `Following`) + subtitle status halaman + tombol glass pill (`8/hal ▾`, `Refresh`). Baris chip filter durasi (`All`, `< 30s`, `30s–2m`, `> 2m`) dengan chip aktif `PRIMARY`. Grid video (2-kolom portrait / 1-kolom opsional) berisi `.ft-card` bergaya frosted glass (`--ft-glass-bg`, `blur(20px)`, `border-radius: 18px`, specular border, soft shadow). Badge durasi `.ft-dur` berupa micro-glass pill (`rgba(10,12,18,0.72)` + `blur(10px)` + border `0.16`). Pagination dock di bawah (`.ft-pagination`) berupa glass bar `border-radius: 24px` dengan tombol `← Sebelumnya`, indikator `Hal N`, dan CTA `Muat Berikutnya (+N)` / `Halaman N+1 →`. |
| **`loading` (Initial / Next Batch)** | Saat batch awal kosong: tampilkan 4 `.ft-skel-card` glass shimmer (gradasi halus `rgba(255,255,255,0.04)`–`rgba(255,255,255,0.10)`) + `.ft-empty-box` glass berstatus `Loading For You batch…` beserta tombol `Muat ulang batch` dan `Tampilkan TikTok asli / Login`. Saat memuat halaman berikutnya: tombol next berubah menjadi `Memuat +N…` dalam state `disabled` (`opacity: 0.45`). |
| **`empty` (Filter Kosong)** | `.ft-empty-box` glass (`border-radius: 24px`) menampilkan pesan `No videos match this duration filter` dan tombol primary `Show all videos`. |
| **`error` / `auth-required` (Following)** | `.ft-empty-box` glass menampilkan instruksi login Email / Username / No. HP + catatan kebijakan Google OAuth, dengan tombol `Login Email / HP` (`PRIMARY`) dan `Coba lagi` (glass pill). |
| **`success` (Scroll Continuity — US-2)** | Container `#feurtok-yt-shell` mengunci `overflow-y: auto !important; touch-action: pan-y !important; overscroll-behavior-y: contain !important; height: 100% !important;`. Saat `renderShell()` dipanggil ulang oleh sweep tanpa perubahan signature data, DOM tidak ditulis ulang sehingga tidak ada flicker dan posisi `scrollTop` tetap utuh. Membuka lalu menutup Watch View memulihkan posisi `scrollTop` tepat di kartu yang terakhir dilihat. |

### 5.3 WebView Watch View (`#feurtok-watch-shell`)

| State | Spesifikasi Visual & Perilaku |
|---|---|
| **`default` (Playing)** | Sticky glass topbar (`.ft-watch-topbar`, `--ft-glass-chrome`, `blur(28px)`, border bawah `--ft-glass-border`) dengan tombol `← Back to grid`, `1x` speed, `Loop: Off/On`. `.ft-player-box` (`border-radius: 20px`, border specular, shadow lembut) membungkus `<video>` dengan `max-height: 68vh`. Kartu `.ft-video-info` dan panel `.ft-watch-aside` ("Rekomendasi Selanjutnya") memakai permukaan frosted glass (`--ft-glass-bg`, `blur(20px)`, `border-radius: 20px`). Setiap `.ft-upnext-row` berupa inner glass tile (`border-radius: 14px`, hover/active sheen). |
| **`success` (Video Ended)** | `.ft-ended-banner` muncul di bawah player dengan permukaan glass elevated (`Video finished · Auto-advance blocked`) dan tombol `Replay` (`PRIMARY`). |
| **`error` (Stream Unavailable / Expired)** | `.ft-player-fallback` di dalam `.ft-player-box` menampilkan pesan jelas (`Direct stream unavailable` / `Stream expired or protected by TikTok`) dengan tombol primary `Open clean TikTok player` yang membuka URL native TikTok (`nativeBypass = true`). |
| **`empty` (No Up-Next)** | Panel `.ft-watch-aside` menampilkan teks sekunder `No related videos captured yet.` (atau tersembunyi jika `RELATED_VIDEOS` diblokir). |

---

## 6. Spesifikasi Layout Profile Mobile Full-Width (US-1 / AC-01..AC-03 & EC-01)

Karena WebView memakai User-Agent desktop Chrome, halaman profil TikTok (`/@username` dan `/profile`) secara default merender sidebar navigasi kiri desktop (`~240px`) dan menyisakan margin/padding kiri. Halaman profil di FeurTok wajib tampil **100% full-width mobile-native** menyerupai aplikasi TikTok asli.

### 6.1 Struktur Wireframe Mobile Profile (`100vw`, Zero Left Gutter)

```text
+------------------------------------------+
|  [ Native Liquid Glass Top Bar ]         |
+------------------------------------------+
|  (No Left Sidebar — 0px left margin)     |
|                                          |
|              [ Avatar 84px ]             |
|              @creatorhandle              |
|            Creator Display Name          |
|         12 Following · 45K Followers     |
|         Bio singkat rata rapi...         |
|       [ Follow (White Pill) ] [ ⋯ ]      |
|                                          |
|  [ Videos ]   [ Reposts ]   [ Liked ]    |
|  ----------                              |
|  +----------+ +----------+ +----------+  |
|  |  Thumb   | |  Thumb   | |  Thumb   |  |
|  |  (9:12)  | |  (9:12)  | |  (9:12)  |  |
|  +----------+ +----------+ +----------+  |
|  +----------+ +----------+ +----------+  |
|  |  Thumb   | |  Thumb   | |  Thumb   |  |
|  +----------+ +----------+ +----------+  |
+------------------------------------------+
|  [ Native Liquid Glass Bottom Nav ]      |
+------------------------------------------+
```

### 6.2 Aturan Penghilangan Sidebar Kiri & Normalisasi Lebar
1. **CSS Selector Komprehensif (AC-01):** Saat `html.feurtok-profile-page` aktif (dan secara umum di viewport mobile), sembunyikan (`display: none !important; width: 0 !important; min-width: 0 !important;`):
   - `[data-e2e="nav-sidebar"]`, `[class*="SideNav"]`, `[class*="Sider"]`, `[class*="LeftBar"]`, `[class*="NavContainer"]`
   - `aside`, `nav[aria-label*="Side"]`, `nav[aria-label*="Main"]`, `[role="navigation"]` yang merupakan sidebar desktop kiri
   - Top header desktop TikTok (`[data-e2e="top-header"]`, `[class*="DivHeaderWrapper"]`).
2. **Deteksi Struktural & Geometris JS untuk Hashed Classes (EC-01):**
   - `enforceProfileMobileWidth()` harus mendeteksi elemen `<aside>`, `<nav>`, atau panel *fixed/sticky* di tepi kiri (`rect.left <= 8`, lebar `120px–340px`, tinggi `>= 45%` `window.innerHeight`), serta ancestor container terdekat dari `[data-e2e="nav-foryou"]` / `[data-e2e="nav-following"]` / `[data-e2e="nav-explore"]`, lalu menandainya `data-feurtok-hidden="1"` (`display: none !important`).
3. **Normalisasi Computed Style (AC-02):**
   - `enforceProfileMobileWidth()` wajib membaca `window.getComputedStyle(el)` (bukan hanya `el.style`) untuk container profil (`#app`, `main`, `#main-content-others_homepage`, `[class*="DivLayoutContainer"]`, `[class*="DivMainContainer"]`, `[class*="DivUserContainer"]`, `[class*="DivShareLayout"]`, dan anak langsung `#app`/`main`).
   - Jika `parseFloat(cs.marginLeft) >= 40` atau `parseFloat(cs.paddingLeft) >= 40`, paksa `margin-left: 0 !important; padding-left: 12px !important;`.
   - Jika container menggunakan CSS Grid 2-kolom untuk sidebar+konten (`grid-template-columns` memiliki 2 track dengan kolom pertama sidebar), paksa `grid-template-columns: minmax(0, 1fr) !important;`.
   - Pastikan `document.documentElement.scrollWidth <= window.innerWidth` (tidak ada horizontal overflow).
4. **Estetika Liquid Glass pada Halaman Profile (AC-03 & AC-07):**
   - **Header Profil:** Padding horizontal `12px–16px`, avatar, handle, statistik, dan tombol aksi (`Follow`, `Message`, dll.) terbungkus rapi dengan `flex-wrap: wrap` dan gaya glass pill (tombol Follow utama menggunakan `PRIMARY` `#FFFFFF` / `#0B0E14`).
   - **Tab Bar (Videos / Liked / Favorites / Reposts):** Permukaan glass transparan tipis dengan border bawah `--ft-glass-border` dan indikator tab aktif berwarna putih (`#FFFFFF`).
   - **Video Grid 3-Kolom:** `[data-e2e="user-post-item-list"]`, `user-liked-item-list`, `favorites-item-list`, `user-repost-item-list` menggunakan `display: grid !important; grid-template-columns: repeat(3, minmax(0, 1fr)) !important; gap: 6px !important; width: 100% !important;`. Setiap item menggunakan `border-radius: 14px`, permukaan `--ft-glass-bg`, dan hairline border `--ft-glass-border`.

---

## 7. End-to-End User Flows

### Flow 1: Intentional FYP -> Watch View -> Scroll Restoration
1. Pengguna membuka tab **For You** -> `#feurtok-yt-shell` menampilkan batch terbatas (mis. 8 video) dalam kartu Liquid Glass.
2. Pengguna scroll ke bawah hingga kartu ke-6 (`scrollTop = Y`) lalu mengetuk video -> `openWatchView()` menyimpan `savedScrollTop = Y` dan menampilkan `#feurtok-watch-shell` di atas grid.
3. Pengguna menonton video, mengganti kecepatan atau berpindah lewat "Rekomendasi Selanjutnya", lalu mengetuk `← Back to grid` atau tombol Back Android.
4. `closeWatchView()` membersihkan video & `#feurtok-watch-shell`, menyinkronkan class root, dan memulihkan `#feurtok-yt-shell.scrollTop = Y`. Scroll vertikal tetap responsif 100%.

### Flow 2: Profile Mobile Full-Width
1. Pengguna mengetuk tab **Profile** (atau link `@username` dari Watch View / Search).
2. Jika belum login, Native Profile Overlay (Liquid Glass modal card) menawarkan **Login Email / HP** atau **Cari @user**.
3. Saat halaman `/@username` termuat, `html.feurtok-profile-page` aktif, sidebar kiri desktop disembunyikan sepenuhnya (CSS + JS computed-style), dan header + 3-kolom video grid memenuhi `100%` lebar layar HP tanpa scroll horizontal.

### Flow 3: Settings & Unlock Timer
1. Pengguna mengetuk tombol glass **Settings** di top bar -> `SettingsDialog` tampil dengan connected list groups bergaya Liquid Glass.
2. Pengguna mengaktifkan **Unlock Timer** dan memulai sesi -> `FloatingTimerPill` muncul melayang dengan efek frosted glass & border bercahaya.
3. Mengetuk pill membuka glass card **Pause / Skip**; menyelesaikan sesi otomatis menyembunyikan pill dan menerapkan kembali blokir permukaan.
