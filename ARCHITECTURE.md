# FeurTok Technical Architecture Specification & ADRs

**Proyek:** FeurTok (`proj-f1d27a24`)  
**Versi Dokumen:** 3.0  
**Author:** System Architect / Tech Lead  
**Target Platform:** Android (`minSdk = 26`, `compileSdk = 35`, `targetSdk = 35`), Kotlin, AndroidX WebKit, WebView ES2020/CSS3 (`tiktok.com`), GitHub Actions CI/CD  
**Referensi:** [PRD.md](./PRD.md), [docs/DESIGN.md](./docs/DESIGN.md), [RequestFilter.kt](./app/src/main/java/com/feurtok/app/core/RequestFilter.kt), [MainActivity.kt](./app/src/main/java/com/feurtok/app/MainActivity.kt), [TikTokScriptBuilder.kt](./app/src/main/java/com/feurtok/app/core/TikTokScriptBuilder.kt), [MonochromeTokens.kt](./app/src/main/java/com/feurtok/app/ui/MonochromeTokens.kt)

---

## 1. Ringkasan Arsitektur & Tujuan v3.0

Versi 3.0 mengembalikan seluruh lapisan visual FeurTok (Android Native UI & WebView Injected UI) dari Apple Liquid Glass ke **Pure Monochrome Dark** yang solid dan ringan demi responsivitas 60fps tanpa GPU backdrop-blur readback, sekaligus menerapkan **WebView Browser Hygiene & Verification Modal Protection** agar FeurTok tidak memicu tantangan verifikasi puzzle secara berlebihan pada halaman profil TikTok — **tanpa** membuat bot/bypass/solver CAPTCHA dan dengan **zero functional regression** terhadap perbaikan sebelumnya (penghapusan sidebar kiri profil, FYP scroll-lock fix, serta pipeline CI/CD 2-job).

### Diagram Arsitektur Lapisan (v3.0)

```mermaid
flowchart TD
    subgraph Native["Android Native UI — Pure Monochrome Dark (Single-Layer Drawables, Zero Blur)"]
        MA["MainActivity.kt\n(Sanitized Native UA + CookieManager.flush)"]
        MT["MonochromeTokens.kt\n(#000000 / #121212 / #1E1E1E / #2A2A2A)"]
        SD["SettingsDialog.kt & FloatingTimerPill.kt & ExpressiveSwitch.kt"]
        TH["themes.xml (#000000)"]
    end

    subgraph Network["Network & Navigation Hygiene (RequestFilter.kt)"]
        RF["RequestFilter.shouldBlockSubresource()\nHost-Only Allowlist: mssdk* / verify* / *.ttwstatic.com"]
        BLK["Block Only Ads & Pure Telemetry\n(ads.tiktok.com, mon*.tiktokv.com, /api/ad/)"]
    end

    subgraph WebView["WebView Injected UI — TikTokScriptBuilder.kt (Zero backdrop-filter)"]
        DS["Document-Start Hook\n(#000000 early dark + fetch/XHR capture)"]
        CSS["Pure Monochrome Dark CSS\n(:where() zero-specificity + :not(captcha/verify) guards)"]
        JS["JS Runtime\n(FYP Grid Signature Diffing + Profile Sidebar Removal\n+ isAuthOrVerifyPresent() Early Return)"]
    end

    MA --> RF
    RF --> BLK
    MA --> DS
    DS --> CSS
    DS --> JS
    MT --> MA
    MT --> SD
```

---

## 2. Tech Stack, Version Guardrails & CSS Specificity Migration Guardrail

1. **Android Native UI:** Kotlin + programmatic Android View hierarchy (`AppCompatActivity`, single-layer `GradientDrawable` + `RippleDrawable`). **Tanpa** pustaka UI/blur pihak ketiga, **tanpa** `LayerDrawable` berlapis, **tanpa** `FLAG_BLUR_BEHIND` / `blurBehindRadius` / `setBackgroundBlurRadius`, dan **tanpa** `outlineSpotShadowColor` / `outlineAmbientShadowColor`.
2. **WebView Runtime & CSS Framework Constraint:** AndroidX `WebViewCompat` (`DOCUMENT_START_SCRIPT`) dengan pure ES2020 JavaScript dan standard CSS3 (tidak menggunakan CSS framework/preprocessor seperti Tailwind v3/v4). Seluruh properti `backdrop-filter` dan `-webkit-backdrop-filter` **dilarang keras** pada `TikTokScriptBuilder.kt`.
3. **CSS Specificity Migration Guardrail (Zero-Specificity + Explicit Exclusions):**
   - Reset latar belakang gelap TikTok pada `forcePureDark` wajib mempertahankan `:where(...)` (spesifisitas `(0,0,0)`) dan mengecualikan baik shell FeurTok maupun modal verifikasi TikTok:
     `:not(#feurtok-yt-shell):not(#feurtok-watch-shell):not(#tiktok-verify-ele):not(.captcha_verify_container):not([id*="captcha"]):not([class*="captcha"]):not([class*="secsdk-captcha"]):not([class*="verify"])`
   - Aturan styling tombol, teks, dan SVG pada `html.feurtok-profile-page` & `html.feurtok-search-page` wajib mengecualikan kontainer verifikasi/captcha dan dilengkapi blok proteksi eksplisit agar modal puzzle tidak pernah terdistorsi atau terkena `grayscale(100%)`.
4. **Batasan Etika & Keamanan Verifikasi:** FeurTok **TIDAK** membangun CAPTCHA solver, auto-clicker, auto-bypass, atau spoofing anti-bot. Seluruh perubahan murni berupa *legitimate WebView browser hygiene* dan menjaga modal verifikasi resmi TikTok tetap utuh apabila TikTok menampilkannya agar pengguna dapat menyelesaikannya secara langsung.

---

## 3. Architecture Decision Records (ADR)

### ADR-001: Revert Android Native UI dari Apple Liquid Glass ke Pure Monochrome Dark Ringan

- **Konteks:** Implementasi Apple Liquid Glass sebelumnya menambahkan `ZeroPaddingLayerDrawable` (3 lapis `GradientDrawable` per view + kalkulasi `brightenSlightly`/`darkenSlightly`), `applyWindowBlurIfSupported` (`FLAG_BLUR_BEHIND` / `blurBehindRadius`), `applySoftShadow` (`outlineSpotShadowColor`/`outlineAmbientShadowColor`), gradient ambient canvas, dan specular stroke pada `ExpressiveSwitch`. Hal ini meningkatkan overdraw dan beban rendering tanpa manfaat fungsional.
- **Keputusan:**
  1. **Palet Solid Pure Monochrome Dark (`MonochromeTokens.kt` & `themes.xml`):**

     | Konstanta `MonochromeTokens` | Nilai ARGB | Hex | Penggunaan |
     |---|---|---|---|
     | `SURFACE` | `0xFF000000.toInt()` | `#000000` | Canvas utama, `topBar`, `bottomNavBar`, `searchBarContainer`, `webView`, `SettingsDialog` root, `themes.xml` `windowBackground`/`colorBackground` |
     | `SURFACE_CONTAINER` | `0xFF121212.toInt()` | `#121212` | Connected list rows (`sealGroup`), modal cards, search input unfocused, tombol `Search` |
     | `SURFACE_CONTAINER_HIGH` | `0xFF1E1E1E.toInt()` | `#1E1E1E` | Tombol `TONAL`, `Settings` pill, `FloatingTimerPill`, search input focused, `ExpressiveSwitch` track unchecked, leading glyph circle |
     | `OUTLINE_VARIANT` | `0xFF2A2A2A.toInt()` | `#2A2A2A` | Hairline border `1dp` standar, divider `1px` top/bottom chrome |
     | `OUTLINE` | `0xFF444444.toInt()` | `#444444` | Border tombol `OUTLINED`, fokus input, `FloatingTimerPill`, `ExpressiveSwitch` track unchecked |
     | `ON_SURFACE` | `0xFFFFFFFF.toInt()` | `#FFFFFF` | Teks utama, headline, judul baris, ikon aktif |
     | `ON_SURFACE_VARIANT` | `0xFFB3B3B3.toInt()` | `#B3B3B3` | Teks sekunder, ringkasan baris, tab tidak aktif, placeholder |
     | `ON_SURFACE_MUTED` | `0xFF8E8E8E.toInt()` | `#8E8E8E` | Label non-kritis / radio unchecked (rasio kontras 5.7:1 di atas `#121212`, lulus WCAG AA) |
     | `PRIMARY` | `0xFFFFFFFF.toInt()` | `#FFFFFF` | Tombol `FILLED`, tab aktif, `ExpressiveSwitch` checked track |
     | `ON_PRIMARY` | `0xFF000000.toInt()` | `#000000` | Teks/ikon di atas `PRIMARY` |
     | `RIPPLE` | `0x29FFFFFF` | `rgba(255,255,255,0.16)` | Touch ripple feedback |
     | `SCRIM` | `0xCC000000.toInt()` | `rgba(0,0,0,0.80)` | Backdrop dimming modal/overlay |

  2. **Eliminasi Simbol & API Berat (AC-02 & EC-03):**
     - **Hapus sepenuhnya** dari `MonochromeTokens.kt`, `MainActivity.kt`, `SettingsDialog.kt`, `FloatingTimerPill.kt`, `ExpressiveSwitch.kt`, dan `themes.xml`:
       - `ZeroPaddingLayerDrawable`, `LayerDrawable`, `buildGlassLayerDrawable`, `brightenSlightly`, `darkenSlightly`
       - `glassSurface`, `glassCardBackground`, `glassChromeBarBackground`, `ambientCanvasBackground`
       - `applyWindowBlurIfSupported`, `FLAG_BLUR_BEHIND`, `blurBehindRadius`, `setBackgroundBlurRadius`
       - `applySoftShadow`, `outlineSpotShadowColor`, `outlineAmbientShadowColor`, `SHADOW_SPOT`, `SHADOW_AMBIENT`
       - Seluruh konstanta `GLASS_*`, `SURFACE_AMBIENT`, `CANVAS_DEEP`, dan literal `#080A0F` (termasuk di teks deskripsi `SettingsDialog.kt` dan copy `"Liquid Glass"` di `MainActivity.kt`)
       - `specularPaint` / `specularRect` / `specularInset` di `ExpressiveSwitch.kt`
  3. **Builder Ringan Single-Layer (API 26–35):**
     - `roundedSurface(context, fillColor, topRadiusDp, bottomRadiusDp, strokeColor, strokeWidthDp)` -> 1 `GradientDrawable` solid (+ optional `1dp` stroke) dibungkus `RippleDrawable` bila clickable.
     - `cardBackground(context, fillColor, radiusDp, strokeColor, strokeWidthDp)` -> 1 `GradientDrawable` solid non-ripple.
     - `sealGroup(context, group, fillColor)` -> menerapkan `roundedSurface(..., strokeColor = OUTLINE_VARIANT, strokeWidthDp = 1f)` pada tiap baris dengan `CORNER_L_DP` luar, `CORNER_JOINT_DP` dalam, dan gap `ROW_GAP_DP`.
     - `FloatingTimerPill` menggunakan `cardBackground(context, SURFACE_CONTAINER_HIGH, CORNER_FULL_DP, OUTLINE, 1f)` tanpa `applySoftShadow`.
     - `themes.xml` menetapkan `windowBackground` = `#000000`, `colorBackground` = `#000000`, `textColorPrimary` = `#FFFFFF`, `textColorSecondary` = `#B3B3B3`.
- **Trade-off:**
  - *Pro:* Nol overdraw multi-layer, nol alokasi bitmap/blur window di GPU compositor, kompatibilitas identik API 26–35 tanpa percabangan versi blur, kontras maksimal WCAG AAA (`21:1` primary, `8.9:1` secondary di atas `#121212`).
  - *Kontra:* Tampilan kembali flat/solid tanpa efek kedalaman kaca transparan (sesuai permintaan eksplisit pengguna).

---

### ADR-002: Revert WebView Injected CSS ke Pure Monochrome Dark Ringan (Zero `backdrop-filter`)

- **Konteks:** `TikTokScriptBuilder.buildCss()` menggunakan `backdrop-filter: blur(12px–28px) saturate(...)` pada lebih dari 12 selector (kartu FYP, chip, pagination bar, Watch View topbar/panels, kartu Search & Profile). Di Android Chromium WebView, setiap elemen `backdrop-filter` di dalam scroll container memaksa readback framebuffer GPU pada setiap frame scroll, menyebabkan frame drop berat.
- **Keputusan:**
  1. **Kontrak Token CSS Solid (`TikTokScriptBuilder.kt`):**
     ```css
     :root {
       --ft-canvas: #000000;
       --ft-surface: #121212;
       --ft-surface-elevated: #1C1C1C;
       --ft-surface-hover: #242424;
       --ft-border: #2A2A2A;
       --ft-border-strong: #444444;
       --ft-text-primary: #FFFFFF;
       --ft-text-secondary: #B3B3B3;
       --ft-text-muted: #8E8E8E;
       --ft-primary: #FFFFFF;
       --ft-on-primary: #000000;
     }
     ```
  2. **Eliminasi Total Efek Berat (AC-01 & EC-03):**
     - Hapus **100%** kemunculan `backdrop-filter`, `-webkit-backdrop-filter`, blok `@supports not (...backdrop-filter...)`, `--ft-glass-*`, `--ft-canvas-ambient`, `radial-gradient`, multi-layer `box-shadow`, serta literal `#080A0F` (termasuk di `buildDocumentStartHookScript()` yang dikembalikan ke `background-color:#000000!important;color:#FFFFFF!important;` dan `--tux-colorBGPrimary: #000000 !important;`).
     - `.ft-skel-card` menggunakan solid `background: var(--ft-surface); border: 1px solid var(--ft-border);`.
     - Pertahankan `:focus-visible { outline: 2px solid #FFFFFF; outline-offset: 2px; }` untuk aksesibilitas.
  3. **Matriks Kontras WCAG AA/AAA (EC-04):**
     - `#FFFFFF` di atas `#000000` (`21.0:1`), `#121212` (`18.7:1`), `#1C1C1C` (`17.1:1`), `#1E1E1E` (`16.6:1`) -> AAA.
     - `#B3B3B3` di atas `#000000` (`10.0:1`), `#121212` (`8.9:1`), `#1C1C1C` (`8.1:1`), `#1E1E1E` (`7.9:1`) -> AAA.
     - `#8E8E8E` di atas `#121212` (`5.7:1`) -> AA (>= 4.5:1).
     - `#000000` di atas `#FFFFFF` (`21.0:1`) -> AAA.
  4. **Zero Functional Regression (FR-06 & AC-06):**
     - Pertahankan utuh Two-Layer Profile Sidebar removal (`containsProfileContent`, `hideLeftSidebarElement`, `[data-e2e="nav-sidebar"]`, `[data-e2e="side-nav"]`, `[class*="SideNav"]`, `[class*="Sider"]`, `[class*="LeftBar"]`, `html.feurtok-profile-page aside:not(.ft-watch-aside)`, `html.feurtok-profile-page nav:not([role="tablist"])`, `grid-template-columns: repeat(3, minmax(0, 1fr)) !important;`, `window.getComputedStyle`).
     - Pertahankan utuh FYP Scroll-Lock Fix (`lastShellSignature`, `lastWatchSignature`, `savedGridScrollTop`, `releaseVideoElement`, `v.removeAttribute('src')`, `ensureShellScrollable`, `touch-action: pan-y !important;`, `overscroll-behavior-y: contain !important;`, `height: 100% !important;`, `requestAnimationFrame`).
- **Trade-off:**
  - *Pro:* GPU WebView hanya melakukan rasterisasi layer solid tanpa readback blur; scrolling FYP, perpindahan tab, dan Watch View jauh lebih ringan dan hemat baterai.
  - *Kontra:* Tidak ada efek frosted blur saat kartu meluncur di bawah sticky topbar (digantikan batas solid `#2A2A2A`).

---

### ADR-003: Host-Only Security & Verification SDK Allowlist di `RequestFilter.kt`

- **Konteks:** `RequestFilter.TELEMETRY_HOSTS` sebelumnya memasukkan `"mssdk-va.tiktokv.com"`. Saat `blockTelemetry = true` (default ON), permintaan SDK integritas web TikTok (`mssdk`) dibatalkan dengan HTTP `204`, sehingga halaman profil (`/@username`, `/api/post/item_list`) kehilangan token integritas sesi (`msToken` / signature) dan langsung menantang pengguna dengan puzzle verifikasi. Selain itu, domain verifikasi dan aset statis resmi (`verify*.tiktok.com`, `verify*.tiktokv.com`, `*.ttwstatic.com`) belum di-allowlist secara eksplisit.
- **Keputusan:**
  1. **Hapus `mssdk-va.tiktokv.com`** dari `TELEMETRY_HOSTS` (pastikan tidak ada satu pun host `mssdk*` di `TELEMETRY_HOSTS` maupun `AD_HOSTS`).
  2. **Tambahkan fungsi publik host-only `isSecurityOrVerificationHost(host: String): Boolean`** di `RequestFilter.kt` dan panggil di awal `isAuthOrMediaHost(host)`:
     ```kotlin
     fun isSecurityOrVerificationHost(host: String): Boolean {
         val h = host.lowercase()
         return h == "ttwstatic.com" ||
             h.endsWith(".ttwstatic.com") ||
             ((h == "mssdk.tiktokv.com" || h == "mssdk.tiktok.com" ||
                 h.startsWith("mssdk-") || h.startsWith("mssdk.")) &&
                 (h.endsWith(".tiktokv.com") || h.endsWith(".tiktok.com"))) ||
             ((h == "verify.tiktok.com" || h == "verify.tiktokv.com" ||
                 h.startsWith("verify-") || h.startsWith("verify.")) &&
                 (h.endsWith(".tiktok.com") || h.endsWith(".tiktokv.com")))
     }
     ```
  3. **Keamanan Host-Only (EC-01):** Pemeriksaan allowlist **HANYA** mengevaluasi `uri.host` yang sudah di-lowercase, **TIDAK PERNAH** mengevaluasi `path` atau `query`. Akibatnya:
     - `https://mssdk-va.tiktokv.com/web/report` -> `false` (diizinkan)
     - `https://mssdk-sg.tiktokv.com/web/common` -> `false` (diizinkan)
     - `https://verify.tiktok.com/captcha/get` -> `false` (diizinkan)
     - `https://verify-sg.tiktokv.com/captcha/verify` -> `false` (diizinkan)
     - `https://sf16-website-login.neutral.ttwstatic.com/obj/tiktok-web-login-static/verify.js` -> `false` (diizinkan)
     - `https://ads.tiktok.com/?ref=mssdk` -> `true` (tetap diblokir oleh `AD_HOSTS`)
     - `https://mon-va.tiktokv.com/verify` -> `true` (tetap diblokir oleh `TELEMETRY_HOSTS`)
     - `https://ads-verify.tiktok.com/api/ad/fetch` -> `true` (tetap diblokir karena prefix host bukan `verify.`/`verify-`)
  4. **Navigasi Internal Verifikasi (`MainActivity.kt`):** Pada `shouldOverrideUrlLoading`, tambahkan `&& !RequestFilter.isSecurityOrVerificationHost(host)` bersama `isTikTokHost(host)` dan `isAuthHost(host)` agar redirect halaman verifikasi pada `verify*.tiktokv.com` tidak dilempar ke browser eksternal.
- **Trade-off:**
  - *Pro:* Mengizinkan sesi web TikTok memperoleh token integritas & aset verifikasi resmi tanpa melemahkan pemblokiran iklan (`ads.tiktok.com`, `/api/ad/`, `doubleclick.net`) maupun telemetry murni (`mon*.tiktokv.com`, `log*.tiktokv.com`, `mcs*.tiktokv.com`, `/monitor_web/`, `google-analytics.com`).
  - *Kontra:* Endpoint `mssdk*.tiktokv.com` tidak lagi diblokir oleh toggle `blockTelemetry` (trade-off yang memang diperlukan agar halaman profil berfungsi normal).

---

### ADR-004: WebView Browser Hygiene — Persistensi Cookie (`CookieManager.flush`) & Konsistensi User-Agent (`MainActivity.kt`)

- **Konteks:**
  1. `MainActivity.kt` sebelumnya tidak pernah memanggil `CookieManager.getInstance().flush()`, sehingga cookie sesi dan verifikasi (`s_v_web_id`, `ttwid`, `msToken`, `verify_fp`) bisa hilang saat aplikasi berpindah ke background atau ditutup, memicu tantangan verifikasi berulang.
  2. `MainActivity.kt` sebelumnya meng-hardcode User-Agent desktop Linux `X11; Linux x86_64 ... Chrome/131.0.0.0`, menciptakan ketidakcocokan tajam terhadap runtime Android Chromium WebView sesungguhnya (`Sec-CH-UA-Platform: "Android"`, `Sec-CH-UA-Mobile: ?1`, versi Chromium aktual perangkat, layar sentuh, dan viewport 360–430px).
- **Keputusan:**
  1. **Persistensi Cookie Deterministik (`MainActivity.kt`):**
     - Tambahkan helper aman:
       ```kotlin
       private fun flushWebViewCookies() {
           try {
               CookieManager.getInstance().flush()
           } catch (_: Throwable) {
               // Abaikan bila WebView provider belum siap pada edge device.
           }
       }
       ```
     - Panggil `flushWebViewCookies()` pada:
       1. `WebViewClient.onPageFinished(view, url)` — menyimpan cookie segera setelah halaman/profil/verifikasi selesai dimuat.
       2. `MainActivity.onPause()` — memastikan cookie dari navigasi SPA atau penyelesaian verifikasi interaktif selalu tertulis ke disk sebelum app ke background.
  2. **Sanitized Native Android Chrome User-Agent (`RequestFilter.sanitizeUserAgent` + `MainActivity.kt`):**
     - Daripada meng-hardcode UA desktop Linux yang bertentangan dengan perangkat Android, gunakan UA default Chromium WebView perangkat (`WebSettings.getDefaultUserAgent(this)`) lalu bersihkan **hanya** penanda embedded WebView (`"; wv"` dan `"Version/X.Y"`) melalui pure function `RequestFilter.sanitizeUserAgent(rawUa: String?): String`:
       ```kotlin
       const val FALLBACK_MOBILE_USER_AGENT =
           "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

       fun sanitizeUserAgent(rawUa: String?): String {
           val cleaned = rawUa
               ?.replace(Regex(";\\s*wv\\b", RegexOption.IGNORE_CASE), "")
               ?.replace(Regex("\\bVersion/\\d+(?:\\.\\d+)*\\s*", RegexOption.IGNORE_CASE), "")
               ?.replace(Regex("\\s{2,}"), " ")
               ?.trim()
               .orEmpty()
           return if (cleaned.isNotBlank() && cleaned.contains("Mozilla/")) {
               cleaned
           } else {
               FALLBACK_MOBILE_USER_AGENT
           }
       }
       ```
     - Di `MainActivity.configureWebView()`:
       ```kotlin
       val rawUa = try {
           WebSettings.getDefaultUserAgent(this)
       } catch (_: Throwable) {
           settings.userAgentString
       }
       settings.userAgentString = RequestFilter.sanitizeUserAgent(rawUa)
       ```
     - **EC-05 Guard:** Bila `WebSettings.getDefaultUserAgent(this)` melempar exception atau menghasilkan string kosong/tidak valid, fallback `FALLBACK_MOBILE_USER_AGENT` digunakan tanpa crash dan tanpa `"; wv"`.
- **Trade-off (Mobile Chrome UA vs Desktop Linux UA):**
  - *Pro:* HTTP `User-Agent`, `Sec-CH-UA` Client Hints, versi engine Chromium perangkat, dimensi viewport mobile, dan fitur touch 100% konsisten (standar *browser hygiene*, bukan spoofing); halaman profil TikTok juga secara alami merender layout mobile yang lebih rapi; `TikTokScriptBuilder` tetap menangkap JSON feed melalui hook `fetch`/`XHR`, SSR hydration (`__UNIVERSAL_DATA_FOR_REHYDRATION__`), React Fiber/DOM fallback, serta menyembunyikan prompt "Open in App" (`hideOpenAppPrompts`).
  - *Kontra:* Jika TikTok menyajikan banner "Open in App" tambahan pada mobile UA, `hideOpenAppPrompts()` menangani penyembunyiannya; bila perangkat tablet/landscape tetap menerima layout desktop, Two-Layer Profile Sidebar removal tetap aktif sebagai *defense-in-depth*.

---

### ADR-005: Proteksi Modal Verifikasi Puzzle pada `TikTokScriptBuilder.kt`

- **Konteks:** Ketika TikTok menampilkan modal verifikasi puzzle putar di atas halaman profil (`/@username`), terdapat tiga potensi gangguan di `TikTokScriptBuilder.kt`:
  1. `enforceProfileMobileWidth()` tidak memeriksa `isAuthOrVerifyPresent()` di awal fungsi, sehingga saat modal aktif fungsi tersebut tetap berjalan setiap 1.1 detik dan dapat menimpa `width`, `max-width`, atau `transform` (`translateX >= 100` -> `transform: none !important`).
  2. `isAuthOrVerifyPresent()` belum menyertakan `[id*="captcha"]`, `[class*="captcha"]`, dan `[class*="secsdk-captcha"]`.
  3. Aturan CSS global profil (`html.feurtok-profile-page *`, `html.feurtok-profile-page button:not([class*="ft-"])`, `html.feurtok-profile-page svg { filter: grayscale(100%) !important; }`) dapat mengubah ukuran elemen puzzle, membulatkan tombol kontrol captcha, atau menghilangkan warna gambar puzzle.
- **Keputusan:**
  1. **Deteksi Komprehensif Modal Verifikasi (`isAuthOrVerifyPresent()`):**
     - Gunakan selector khusus kontainer modal/iframe verifikasi (sengaja **tidak** menggunakan `[class*="verify"]` polos pada deteksi boolean JS agar tidak false-positive pada badge centang biru profil kreator terverifikasi):
       ```js
       const VERIFY_MODAL_SELECTOR =
         '#tiktok-verify-ele, .captcha_verify_container, [id*="captcha"], [class*="captcha"], [class*="secsdk-captcha"], iframe[src*="captcha"], iframe[src*="verify"]';
       ```
     - Pastikan `isAuthOrVerifyPresent()` mengembalikan `true` untuk rute auth (`/login`, `/signup`, `/passport`) atau bila `document.querySelector(VERIFY_MODAL_SELECTOR)` ditemukan di DOM.
  2. **Early Return Wajib di `enforceProfileMobileWidth()` & Guard Helper DOM (AC-05, EC-02):**
     - Baris pertama `enforceProfileMobileWidth()`:
       ```js
       if (!isProfileRoute(location.pathname)) return;
       if (isAuthOrVerifyPresent()) return;
       ```
     - Di `hideLeftSidebarElement(el)` dan `hideOpenAppPrompts()`: lewati elemen bila `el.closest(VERIFY_MODAL_SELECTOR)` bernilai truthy.
  3. **Proteksi CSS Modal Verifikasi (`buildCss`):**
     - Pada `html.feurtok-shell-open body > ...`, tambahkan eksklusi `:not(#tiktok-verify-ele):not(.captcha_verify_container):not([id*="captcha"]):not([class*="captcha"]):not([class*="secsdk-captcha"])` agar portal verifikasi tidak pernah tersembunyi di transisi tick.
     - Pada aturan `html.feurtok-profile-page *`, `html.feurtok-profile-page button`, `html.feurtok-search-page button`, `html.feurtok-profile-page svg`, dan `html.feurtok-search-page svg`, tambahkan eksklusi `:not(#tiktok-verify-ele):not(.captcha_verify_container):not([id*="captcha"]):not([class*="captcha"]):not([class*="secsdk-captcha"]):not([class*="verify"])`.
     - Tambahkan blok proteksi eksplisit di akhir aturan halaman profil/search:
       ```css
       #tiktok-verify-ele,
       .captcha_verify_container,
       [id*="captcha"],
       [class*="captcha"],
       [class*="secsdk-captcha"] {
         max-width: none !important;
       }
       #tiktok-verify-ele *,
       .captcha_verify_container *,
       [id*="captcha"] *,
       [class*="captcha"] *,
       [class*="secsdk-captcha"] * {
         filter: none !important;
       }
       ```
       dan jangan pernah menimpa `transform`, `background`, atau `border-radius` di dalam kontainer tersebut (gunakan `:where(...)` + `:not(...)` pada aturan tombol profil sehingga styling asli tombol/slider captcha menang secara alami).
- **Trade-off:**
  - *Pro:* Modal puzzle verifikasi TikTok tampil utuh, berwarna penuh, dan interaktif 100% apabila TikTok menampilkannya; sekaligus tidak pernah memicu false-positive pada badge verifikasi kreator.
  - *Kontra:* Menambah sedikit kompleksitas selector CSS pada `buildCss()`, terkelola bersih melalui konstanta/blok terstruktur.

---

### ADR-006: Pelestarian Arsitektur CI/CD 2-Job & Kebijakan Concurrency/Permissions

- **Konteks:** Pipeline `.github/workflows/build.yml` dan `.github/workflows/release.yml` (serta skrip `.github/scripts/resolve_release.py`, `.github/scripts/generate_changelog.py`, dan `.github/release.yml`) sudah stabil dan teruji 100% oleh static contract tests + DAG validator `needs`. Sesuai Non-Goal PRD v3.0, kedua workflow tidak diubah; seluruh perubahan kode Android v3.0 wajib tetap lulus seluruh kontrak CI/CD serta kontrak downstream `UpdateChecker.kt` (SemVer ketat `vX.Y.Z` & batas pratinjau 400 karakter).
- **Matriks Concurrency & Per-Job Permissions Seluruh Workflow (Tersinkronisasi 1:1 dengan Implementasi Final):**

  | Workflow | Trigger | Kebijakan `concurrency` | Top-Level `permissions` | Per-Job `permissions` & `needs` | Catatan Verifikasi |
  |---|---|---|---|---|---|
  | `.github/workflows/build.yml` | `push` (`main`, `master`), `pull_request` (`main`, `master`), `workflow_dispatch` | `group: build-${{ github.workflow }}-${{ github.ref }}`, `cancel-in-progress: true` | `contents: read` | `build` (`needs: []`): mewarisi `contents: read` | Menjalankan `unittest` -> `testDebugUnitTest` -> `lintDebug` -> `assembleDebug` |
  | `.github/workflows/release.yml` | `push` (`tags: ['v*']`, `branches: [main, master]`), `workflow_dispatch` (`tag?`, `prerelease?`) | `group: release-feurtok`, `cancel-in-progress: false` | `contents: read` | `prepare` (`needs: []`): `contents: read`, `pull-requests: read` (menjalankan `unittest` 1x); `release` (`needs: prepare`, `if: needs.prepare.outputs.should_release == 'true'`): `contents: write` | 2-job terpadu (`prepare -> release`), zero duplikasi step `unittest`, `sha256sum -c` sebelum `softprops/action-gh-release@v2`; tanpa `pull_request_target` |

- **Catatan Trade-off Versi APK:** `app/build.gradle.kts` tetap dikunci (`versionName = "0.1.5"`). Apabila pada proyek mendatang `app/build.gradle.kts` masuk scope rilis, pertimbangkan override via Gradle property `-PversionName` agar `BuildConfig.VERSION_NAME` sinkron 1:1 dengan auto-bump tag tanpa auto-commit CI.

---

## 4. Parallel File Ownership Matrix (`proj-f1d27a24`)

Pemisahan kepemilikan file ketat agar `mobile` (TASK-02) dan `frontend` (TASK-03) bekerja 100% paralel tanpa merge conflict:

| Task | Role | File yang Dimiliki (Exclusive Write) | Aturan & Batasan |
|---|---|---|---|
| **TASK-01** | `architect` | `ARCHITECTURE.md`, `docs/ARCHITECTURE.md` | Sumber kebenaran kontrak arsitektur, token, hygiene WebView, dan review gates. |
| **TASK-02** | `mobile` | `app/src/main/java/com/feurtok/app/ui/MonochromeTokens.kt`, `app/src/main/java/com/feurtok/app/MainActivity.kt`, `app/src/main/java/com/feurtok/app/ui/SettingsDialog.kt`, `app/src/main/java/com/feurtok/app/ui/FloatingTimerPill.kt`, `app/src/main/java/com/feurtok/app/ui/ExpressiveSwitch.kt`, `app/src/main/res/values/themes.xml`, `app/src/main/java/com/feurtok/app/core/RequestFilter.kt`, `app/src/test/java/com/feurtok/app/core/RequestFilterAndScriptTest.kt` | Dilarang mengedit `TikTokScriptBuilder.kt`, `docs/DESIGN.md`, `tests/*`, atau `.github/workflows/*`. Unit test `RequestFilterAndScriptTest.kt` mengacu tepat pada kontrak token & guard di ADR-002..005. |
| **TASK-03** | `frontend` | `app/src/main/java/com/feurtok/app/core/TikTokScriptBuilder.kt`, `docs/DESIGN.md` | Dilarang mengedit file Native UI, `RequestFilter.kt`, `RequestFilterAndScriptTest.kt`, `tests/*`, atau `.github/workflows/*`. Wajib memenuhi kontrak token & guard di ADR-002 & ADR-005 secara persis. |
| **TASK-04** | `qa-tester` | `tests/test_qa_contracts.py`, `docs/qa/QA_REPORT_MONOCHROME_AND_VERIFY_FIX.md` | Dilarang mengubah kode produksi; pertahankan 100% test CI/CD lama dan tambahkan suite kontrak v3.0 (AC-01..AC-07, EC-01..EC-06). |
| **TASK-05** | `devops` | `docs/devops/DEPLOYMENT_LOG.md` *(verifikasi read-only atas `tests/test_devops_contracts.py`, `.github/workflows/build.yml`, `.github/workflows/release.yml`)* | Pastikan seluruh `python3 -m unittest discover -s tests -v` lulus 100% dan dokumentasikan instruksi handoff manual Gradle/git/device test. |
| **Locked (Read-Only)** | — | `app/build.gradle.kts`, `build.gradle.kts`, `gradle/**`, `settings.gradle.kts`, `app/src/main/java/com/feurtok/app/web/FeurWebView.kt`, `app/src/main/java/com/feurtok/app/update/UpdateChecker.kt`, `.github/workflows/*`, `.github/scripts/*`, `.github/release.yml` | Tidak disentuh pada proyek ini (Non-Goal PRD v3.0). |

---

## 5. Kontrak Pengujian (JVM Unit Tests & Static Contract Test Matrix v3.0)

### 5.1 JVM Unit Tests (`app/src/test/java/com/feurtok/app/core/RequestFilterAndScriptTest.kt` — `mobile`)
1. **Perbarui assertion lama** `#080A0F` -> `#000000` dan ganti `liquidGlassDarkThemeIncludesTokensBackdropBlurFallbackAndFocusRing()` dengan `pureMonochromeDarkThemeEliminatesBackdropBlurAndProtectsVerifyModals()` (assert `--ft-canvas: #000000;`, `--ft-surface: #121212;`, `--ft-surface-elevated: #1C1C1C;`, `--ft-border: #2A2A2A;`, `!contains("backdrop-filter")`, `!contains("-webkit-backdrop-filter")`, `!contains("#080A0F")`, `:focus-visible`).
2. **Tambahkan `allowsSecurityAndVerificationHostsWithoutAdOrTelemetryBypass()` (AC-03 & EC-01):**
   - Assert `shouldBlockSubresource == false` untuk `https://mssdk-va.tiktokv.com/web/report`, `https://mssdk-sg.tiktokv.com/web/common`, `https://verify.tiktok.com/captcha/get`, `https://verify-sg.tiktokv.com/captcha/verify`, `https://sf16-website-login.neutral.ttwstatic.com/obj/verify.js` dengan `blockTelemetry = true` dan `Surface.defaultBlockedSet()`.
   - Assert `shouldBlockSubresource == true` untuk `https://ads.tiktok.com/?ref=mssdk`, `https://mon-va.tiktokv.com/verify`, `https://ads.tiktok.com/api/ad/fetch`, `https://mon-va.tiktokv.com/monitor_web/collect`.
3. **Tambahkan `sanitizesUserAgentWithoutWvAndProvidesFallback()` (AC-04 & EC-05):**
   - Assert `RequestFilter.sanitizeUserAgent(...)` menghapus `"; wv"` dan `Version/4.0`, mempertahankan versi Chrome & token Android asli, serta mengembalikan `FALLBACK_MOBILE_USER_AGENT` bersih saat input `null`/kosong/invalid.
4. **Tambahkan `profileWidthGuardYieldsToVerificationModals()` (AC-05 & EC-02):**
   - Assert `buildInjectionScript` memuat `if (isAuthOrVerifyPresent()) return;` di dalam `enforceProfileMobileWidth`, mendeteksi `secsdk-captcha`, `captcha_verify_container`, `#tiktok-verify-ele`, dan `buildCss` mengecualikan kontainer captcha/verify dari override profil.
5. **Pertahankan 100%** test regresi `profileSidebarRemovalCoversHashedContainersAndComputedStyles()` dan `fypScrollLockFixIncludesSignatureDiffingScrollRestoreAndDecoderCleanup()` (AC-06).

### 5.2 Static Contract Test Suite (`tests/test_qa_contracts.py` — `qa-tester`)
Tambahkan kelas test baru di `tests/test_qa_contracts.py` tanpa menghapus satu pun test CI/CD v1.0/v2.0:

| Target | Cakupan Verifikasi Wajib (`python3 -m unittest discover -s tests -v`) |
|---|---|
| **AC-01** | `TikTokScriptBuilder.kt` memiliki 0 kemunculan `backdrop-filter` / `-webkit-backdrop-filter` / `#080A0F` / `--ft-glass-`, dan memuat palet solid `#000000`, `#121212`, `#1C1C1C`, `#2A2A2A`. |
| **AC-02** | Seluruh file Native UI (`MonochromeTokens.kt`, `MainActivity.kt`, `SettingsDialog.kt`, `FloatingTimerPill.kt`, `ExpressiveSwitch.kt`, `themes.xml`) memiliki 0 kemunculan `FLAG_BLUR_BEHIND`, `blurBehindRadius`, `setBackgroundBlurRadius`, `ZeroPaddingLayerDrawable`, `outlineSpotShadowColor`, `outlineAmbientShadowColor`, `#080A0F`, dan memuat palet solid `#000000` / `#121212` / `#1E1E1E` / `#2A2A2A`. |
| **AC-03 & EC-01** | `RequestFilter.kt` tidak mencantumkan `mssdk` pada `TELEMETRY_HOSTS`, mendefinisikan `isSecurityOrVerificationHost` yang dipanggil di `isAuthOrMediaHost` berdasarkan `host` saja (bukan path/query) untuk `mssdk*`, `verify*`, dan `*.ttwstatic.com`, sambil mempertahankan `ads.tiktok.com` di `AD_HOSTS` dan `mon-va.tiktokv.com` di `TELEMETRY_HOSTS`. |
| **AC-04 & EC-05** | `MainActivity.kt` memanggil `CookieManager.getInstance().flush()` (via `flushWebViewCookies()`) di `onPageFinished` dan `onPause`, tidak lagi meng-hardcode `X11; Linux x86_64`, menggunakan `WebSettings.getDefaultUserAgent` + `RequestFilter.sanitizeUserAgent` dengan fallback aman tanpa `"; wv"`. |
| **AC-05 & EC-02** | `TikTokScriptBuilder.kt` memiliki `if (isAuthOrVerifyPresent()) return;` di dalam `enforceProfileMobileWidth()`, mendeteksi `secsdk-captcha`, `captcha_verify_container`, `#tiktok-verify-ele`, `[id*="captcha"]`, `[class*="captcha"]`, serta mengecualikan/melindungi kontainer verifikasi dari override CSS profil & `grayscale(100%)`. |
| **AC-06** | Regression guard: `containsProfileContent`, `hideLeftSidebarElement`, `grid-template-columns: repeat(3, minmax(0, 1fr))`, `lastShellSignature`, `lastWatchSignature`, `savedGridScrollTop`, `releaseVideoElement`, `ensureShellScrollable` tetap ada di `TikTokScriptBuilder.kt`. |
| **AC-07 & EC-04 & EC-06** | Kalkulasi rasio kontras WCAG AA (>= 4.5:1) atas pasangan warna solid baru (`#FFFFFF`, `#B3B3B3`, `#8E8E8E` di atas `#000000`/`#121212`/`#1C1C1C`/`#1E1E1E`, dan `#000000` di atas `#FFFFFF`), serta 100% PASS seluruh test CI/CD & DAG `needs` (`test_qa_contracts.py` + `test_devops_contracts.py`). |

---

## 6. Code Review Checklist Gates (System Architect)

Sebelum menyetujui PR dari `mobile` (TASK-02) dan `frontend` (TASK-03):
- [ ] Nol sisa `backdrop-filter`, `-webkit-backdrop-filter`, `FLAG_BLUR_BEHIND`, `blurBehindRadius`, `setBackgroundBlurRadius`, `ZeroPaddingLayerDrawable`, `outlineSpotShadowColor`, `GLASS_*`, atau `#080A0F` di seluruh file produksi.
- [ ] Allowlist `isSecurityOrVerificationHost` hanya memeriksa `host` (aman terhadap bypass query/path EC-01) dan tidak pernah membangun mekanisme bypass/solver CAPTCHA.
- [ ] `CookieManager.getInstance().flush()` dibungkus `try/catch` dan dipanggil pada `onPageFinished` serta `onPause`.
- [ ] `RequestFilter.sanitizeUserAgent` bebas `"; wv"`, konsisten dengan runtime Android WebView, dan memiliki fallback aman saat `getDefaultUserAgent()` gagal.
- [ ] `enforceProfileMobileWidth()` langsung return saat `isAuthOrVerifyPresent()` aktif, dan `isAuthOrVerifyPresent()` tidak false-positive pada badge verifikasi kreator.
- [ ] Seluruh fitur anti-doomscrolling, penghapusan sidebar profil, dan FYP scroll-lock fix terjaga tanpa regresi.
- [ ] Tidak ada file di luar Parallel File Ownership Matrix yang dimodifikasi; seluruh JVM unit test (`RequestFilterAndScriptTest.kt`) dan Static Contract Tests (`tests/`) lulus 100%.
