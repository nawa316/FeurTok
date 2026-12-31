# FeurTok Technical Architecture Specification & ADRs

**Proyek:** FeurTok (`proj-ca29aa8a`)  
**Versi Dokumen:** 5.0  
**Author:** System Architect / Tech Lead  
**Target Platform:** Android (`minSdk = 26`, `compileSdk = 35`, `targetSdk = 35`), Kotlin, AndroidX WebKit, WebView ES2020/CSS3 (`tiktok.com`), GitHub Actions CI/CD  
**Referensi:** [PRD.md](./PRD.md), [docs/DESIGN.md](./docs/DESIGN.md), [RequestFilter.kt](./app/src/main/java/com/feurtok/app/core/RequestFilter.kt), [MainActivity.kt](./app/src/main/java/com/feurtok/app/MainActivity.kt), [TikTokScriptBuilder.kt](./app/src/main/java/com/feurtok/app/core/TikTokScriptBuilder.kt), [MonochromeTokens.kt](./app/src/main/java/com/feurtok/app/ui/MonochromeTokens.kt)

---

## 1. Ringkasan Arsitektur & Tujuan v4.0

Versi 4.0 memperbaiki 4 regresi fungsional yang muncul pada v0.1.6 (feed FYP/Following gagal termuat normal, halaman Search memunculkan double navbar & tidak dapat digunakan, halaman Profile menampilkan header tanpa video di bawahnya + double navbar) dengan menggabungkan **stabilitas Desktop Web TikTok v0.1.5** dan **seluruh peningkatan performa & hygiene v0.1.6**:

1. **Clean Desktop Chrome User-Agent (`RequestFilter.buildDesktopUserAgent` + `MainActivity.kt`):** Mengembalikan server `www.tiktok.com` ke mode Desktop Web penuh (API feed JSON lengkap, halaman Search interaktif, grid video Profile 3 kolom penuh, tanpa mobile bottom navbar) sambil secara dinamis menyinkronkan versi `Chrome/X.Y.Z.W` dari Chromium WebView perangkat — bebas `"; wv"`, `"Version/X.Y"`, `"Android"`, dan `"Mobile"`.
2. **Defense-in-Depth Anti-Double-Navbar (`TikTokScriptBuilder.kt`):** Menyembunyikan seluruh varian bottom navbar TikTok melalui lapisan CSS + fungsi JS `hideTikTokBottomNav()` berbasis deteksi geometris (`position: fixed`/`sticky` di dasar viewport) dengan pengecualian ketat terhadap shell FeurTok, modal verifikasi, dan konten Profile/Search.
3. **Proteksi Konten Profile & Search serta Pembersihan Sidebar Search (`TikTokScriptBuilder.kt`):** Memperkuat `containsProfileContent(el)`, menambahkan `containsSearchContent(el)`, dan membersihkan left sidebar desktop pada halaman Search melalui CSS + `enforceSearchMobileWidth()`.
4. **Pelestarian 100% Peningkatan v0.1.6:** Pure Monochrome Dark ringan 60fps (zero `backdrop-filter`, zero `FLAG_BLUR_BEHIND`, zero `ZeroPaddingLayerDrawable`, kontras WCAG AA >= 4.5:1), host-only allowlist `isSecurityOrVerificationHost` (`mssdk*`, `verify*`, `*.ttwstatic.com`), `CookieManager.getInstance().flush()` pada `onPageFinished` & `onPause`, proteksi modal verifikasi puzzle (`VERIFY_MODAL_SELECTOR`, `isAuthOrVerifyPresent()`), FYP scroll-lock fix, dan pipeline CI/CD 2-job.

### Diagram Arsitektur Lapisan (v4.0)

```mermaid
flowchart TD
    subgraph Native["Android Native UI — Pure Monochrome Dark (Single-Layer Drawables, Zero Blur)"]
        MA["MainActivity.kt\n(buildDesktopUserAgent + CookieManager.flush)"]
        MT["MonochromeTokens.kt\n(#000000 / #121212 / #1E1E1E / #2A2A2A)"]
        SD["SettingsDialog.kt & FloatingTimerPill.kt & ExpressiveSwitch.kt"]
        TH["themes.xml (#000000)"]
    end

    subgraph Network["Network & UA Hygiene (RequestFilter.kt)"]
        UA["RequestFilter.buildDesktopUserAgent(rawUa)\nClean Desktop Chrome UA (Synced Chromium Version)"]
        RF["RequestFilter.shouldBlockSubresource()\nHost-Only Allowlist: mssdk* / verify* / *.ttwstatic.com"]
        BLK["Block Only Ads & Pure Telemetry\n(ads.tiktok.com, mon*.tiktokv.com, /api/ad/)"]
    end

    subgraph WebView["WebView Injected UI — TikTokScriptBuilder.kt (Zero backdrop-filter)"]
        DS["Document-Start Hook\n(#000000 early dark + fetch/XHR capture)"]
        CSS["Pure Monochrome Dark CSS\n(:where() zero-specificity + Anti-Double-Navbar\n+ Search/Profile Sidebar Removal + :not(captcha/verify))"]
        JS["JS Runtime\n(FYP/Following Harvester + hideTikTokBottomNav\n+ containsProfileContent & containsSearchContent\n+ enforceProfileMobileWidth & enforceSearchMobileWidth\n+ isAuthOrVerifyPresent() Early Return)"]
    end

    MA --> UA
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
   - Aturan penyembunyian bottom navbar (`footer`, `[class*="BottomNav"]`, `[class*="TabBar"]`, `[class*="FooterNav"]`) dan aturan styling tombol/teks/SVG pada `html.feurtok-profile-page` & `html.feurtok-search-page` wajib mengecualikan `#feurtok-yt-shell`, `#feurtok-watch-shell`, serta kontainer verifikasi/captcha.
4. **Standar WebView Browser Hygiene & Batasan Etika Verifikasi:**
   - FeurTok **TIDAK** membangun CAPTCHA solver, auto-clicker, auto-bypass, atau spoofing anti-bot.
   - Seluruh 4 pilar WebView Browser Hygiene tetap ditegakkan: (1) pemisahan host-only allowlist security/integrity SDK (`mssdk*`, `verify*`, `*.ttwstatic.com`) dari telemetry blocklist, (2) persistensi cookie deterministik via `CookieManager.getInstance().flush()`, (3) sanitasi UA bersih tanpa `"; wv"`/`"Version/X.Y"` dengan versi Chromium sinkron perangkat (disesuaikan ke Desktop Chrome untuk kompatibilitas API Desktop Web TikTok), dan (4) isolasi modal auth/verifikasi dari injeksi DOM/CSS.

---

## 3. Architecture Decision Records (ADR)

### ADR-001 (v4.0): Strategi Clean Desktop Chrome User-Agent (`RequestFilter.buildDesktopUserAgent` & `MainActivity.kt`)

- **Konteks:** Pada v0.1.6 (`proj-f1d27a24`), `MainActivity.configureWebView()` mengubah User-Agent menjadi Mobile Android Chrome UA (`RequestFilter.sanitizeUserAgent` yang mempertahankan token `Android ... Mobile`). Akibatnya, `www.tiktok.com` mengalihkan respons ke **TikTok Mobile Web (m-web)** yang:
  1. Membatasi payload JSON `/api/recommend/item_list` & `/api/following/item_list` serta struktur DOM harvester FYP/Following.
  2. Merender mobile bottom navigation bar sendiri tepat di atas `bottomNavBar` native FeurTok (**double navbar** di Search & Profile).
  3. Membatasi halaman `/search` agar mendorong pengguna ke aplikasi native sehingga tidak dapat digunakan.
  4. Menampilkan header `/@username` namun mengosongkan daftar video di bawahnya pada Mobile Web.
- **Keputusan:**
  1. **Tambahkan Konstanta & Pure Function di `RequestFilter.kt`:**
     ```kotlin
     const val FALLBACK_DESKTOP_USER_AGENT =
         "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

     private val CHROME_VERSION_REGEX = Regex("""\bChrome/(\d+(?:\.\d+){1,3})\b""", RegexOption.IGNORE_CASE)

     /**
      * Builds a clean Desktop Chrome User-Agent synchronized with the device WebView's
      * actual Chromium version (stripped of `; wv`, `Version/X.Y`, `Android`, and `Mobile`)
      * so www.tiktok.com serves the full Desktop Web App (FYP/Following JSON feeds,
      * interactive Search, full Profile video grid, and no mobile bottom navbar).
      */
     fun buildDesktopUserAgent(rawUa: String?): String {
         val chromeVersion = rawUa
             ?.let { CHROME_VERSION_REGEX.find(it)?.groupValues?.getOrNull(1) }
             ?.takeIf { it.isNotBlank() }
         return if (chromeVersion != null) {
             "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chromeVersion Safari/537.36"
         } else {
             FALLBACK_DESKTOP_USER_AGENT
         }
     }
     ```
  2. **Pertahankan `FALLBACK_MOBILE_USER_AGENT` dan `sanitizeUserAgent(rawUa: String?): String`** di `RequestFilter.kt` untuk kompatibilitas backward pada helper/test yang mungkin masih merujuknya, sementara jalur aktif WebView menggunakan `buildDesktopUserAgent`.
  3. **Perbarui `MainActivity.configureWebView()`:**
     ```kotlin
     val rawUa = try {
         WebSettings.getDefaultUserAgent(this)
     } catch (_: Throwable) {
         settings.userAgentString
     }
     settings.userAgentString = RequestFilter.buildDesktopUserAgent(rawUa)
     ```
  4. **Jaminan Keamanan & Edge Case (AC-01 & EC-01):**
     - Bila `rawUa` valid dari Android WebView (mis. `...; wv) ... Version/4.0 Chrome/134.0.6998.135 Mobile Safari/537.36`), hasilnya adalah:
       `Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.6998.135 Safari/537.36`.
     - Bila `rawUa` `null`, kosong, tidak valid, tanpa token `Chrome/`, atau `WebSettings.getDefaultUserAgent(this)` melempar exception, jatuh aman ke `FALLBACK_DESKTOP_USER_AGENT`.
     - Hasil akhir dijamin **tidak pernah** mengandung `"; wv"`, `"Version/"`, `"Android"`, atau `"Mobile"`.
- **Trade-off:**
  - *Pro:* Memulihkan 100% fungsionalitas v0.1.5 (FYP/Following grid, Search interaktif, Profile grid 3 kolom lengkap, tanpa mobile bottom navbar) dengan versi Chromium selalu sinkron perangkat (tidak usang) dan tetap dipasangkan dengan 3 pilar hygiene v0.1.6 (`mssdk*`/`verify*`/`*.ttwstatic.com` allowlist, `CookieManager.flush()`, dan proteksi penuh modal verifikasi puzzle).
  - *Kontra:* Server TikTok menyajikan left sidebar desktop pada halaman Profile & Search; diatasi secara tuntas oleh Two-Layer Sidebar Removal CSS + JS di ADR-003.

---

### ADR-002 (v4.0): Defense-in-Depth Anti-Double-Navbar (CSS + JS `hideTikTokBottomNav()`)

- **Konteks:** Meskipun Desktop Chrome UA menghilangkan mobile bottom navbar secara default, TikTok dapat tetap merender footer/bottom tabbar responsif pada viewport ponsel (360–430px) atau saat pengguna mengakses rute tertentu. Diperlukan proteksi dua lapis agar pengguna **tidak pernah** melihat dua bottom navbar (TikTok + native FeurTok `bottomNavBar`).
- **Keputusan (`TikTokScriptBuilder.kt`):**
  1. **Lapisan 1 — CSS Universal & Page-Scoped Bottom-Nav Hiding:**
     Perluas blok penyembunyian universal di `buildCss()` untuk mencakup seluruh varian selector bottom navbar TikTok (dengan pengecualian shell FeurTok & modal verifikasi):
     ```css
     [data-e2e="bottom-nav"],
     [class*="BottomNav"]:not(#feurtok-yt-shell *):not(#feurtok-watch-shell *),
     [class*="DivBottomNav"]:not(#feurtok-yt-shell *):not(#feurtok-watch-shell *),
     [class*="TabBar"]:not(#feurtok-yt-shell *):not(#feurtok-watch-shell *),
     [class*="FooterNav"]:not(#feurtok-yt-shell *):not(#feurtok-watch-shell *),
     html.feurtok-search-page footer:not(#feurtok-yt-shell *):not(#feurtok-watch-shell *):not(#tiktok-verify-ele):not(.captcha_verify_container):not([class*="secsdk-captcha"]),
     html.feurtok-profile-page footer:not(#feurtok-yt-shell *):not(#feurtok-watch-shell *):not(#tiktok-verify-ele):not(.captcha_verify_container):not([class*="secsdk-captcha"]) {
       display: none !important;
     }
     ```
  2. **Lapisan 2 — JS Geometric & Semantic Guard (`hideTikTokBottomNav()`):**
     - Tambahkan fungsi `hideTikTokBottomNav()` di `buildInjectionScript()` dan panggil pada `window.__feurtokSweep()`, `MutationObserver`, dan `setInterval(..., 1100)`.
     - Spesifikasi algoritma `hideTikTokBottomNav()`:
       ```js
       function hideTikTokBottomNav() {
         if (isAuthOrVerifyPresent()) return;
         try {
           const vw = Math.max(window.innerWidth || 0, document.documentElement.clientWidth || 0);
           const vh = Math.max(window.innerHeight || 0, document.documentElement.clientHeight || 0);
           if (!vw || !vh) return;
           const candidates = document.querySelectorAll(
             '[data-e2e="bottom-nav"], [class*="BottomNav"], [class*="DivBottomNav"], [class*="TabBar"], [class*="FooterNav"], nav, footer, [role="navigation"], body > div, #app > div, #app > div > div'
           );
           for (let i = 0; i < candidates.length; i++) {
             const el = candidates[i];
             if (!el || el === document.body || el === document.documentElement || el.id === 'app') continue;
             if (el.id === 'feurtok-yt-shell' || el.id === 'feurtok-watch-shell') continue;
             if (el.closest && el.closest('#feurtok-yt-shell, #feurtok-watch-shell')) continue;
             if (el.matches && el.matches(VERIFY_MODAL_SELECTOR)) continue;
             if (el.closest && el.closest(VERIFY_MODAL_SELECTOR)) continue;
             if (el.getAttribute('data-feurtok-hidden') === '1') continue;
             if (containsProfileContent(el) || containsSearchContent(el)) continue;

             const cs = window.getComputedStyle(el);
             if (cs.display === 'none') continue;
             if (cs.position !== 'fixed' && cs.position !== 'sticky') continue;

             const rect = el.getBoundingClientRect();
             if (rect.height > 0 && rect.height <= 110 && rect.bottom >= vh - 8 && rect.width >= vw * 0.6) {
               el.setAttribute('data-feurtok-hidden', '1');
               el.style.setProperty('display', 'none', 'important');
               el.style.setProperty('height', '0px', 'important');
             }
           }
         } catch (_) {}
       }
       ```
     - **Jaminan Zero False-Positive (EC-02):** Kriteria `position: fixed|sticky`, `rect.bottom >= vh - 8`, `rect.height <= 110`, dan `rect.width >= vw * 0.6` ditambah guard eksplisit `containsProfileContent(el)`, `containsSearchContent(el)`, `#feurtok-yt-shell`, `#feurtok-watch-shell`, dan `VERIFY_MODAL_SELECTOR` menjamin grid video profil, daftar hasil search, shell FeurTok, dan modal captcha tidak pernah disembunyikan.
- **Trade-off:**
  - *Pro:* Kebal terhadap pergantian nama class hashed TikTok di masa depan; memastikan hanya `bottomNavBar` native FeurTok yang tampil di bawah layar.
  - *Kontra:* Menambah satu sweep ringan pada selector terbatas di `window.__feurtokSweep` & interval 1.1 detik (di-skip cepat bagi elemen yang sudah ditandai `data-feurtok-hidden="1"`).

---

### ADR-003 (v4.0): Proteksi Konten Profile & Search serta Pembersihan Sidebar Halaman Search (`TikTokScriptBuilder.kt`)

- **Konteks:** Dengan kembalinya Desktop Web TikTok, halaman Search (`/search`) dan Profile (`/@username`) sama-sama menyajikan left sidebar desktop (~240px) dan kontainer konten utama yang perlu dilindungi dari pembersih navigasi agar grid video profil & hasil pencarian tampil utuh 100% di layar ponsel.
- **Keputusan (`TikTokScriptBuilder.kt`):**
  1. **Perkuat `containsProfileContent(el)`:**
     Pastikan selector mencakup eksplisit `[data-e2e="user-post-item"]` di samping `[data-e2e="user-post-item-list"]`, `[data-e2e="user-liked-item-list"]`, `[data-e2e="favorites-item-list"]`, `[data-e2e="user-repost-item-list"]`, `[data-e2e="user-title"]`, `[data-e2e="user-avatar"]`, dan `#main-content-others_homepage`.
  2. **Tambahkan `containsSearchContent(el)`:**
     ```js
     function containsSearchContent(el) {
       if (!el) return false;
       const sel = '[data-e2e="search_top-item-list"], [data-e2e="search-video-item-list"], [data-e2e="search-user-item"], #main-content-general_search, #main-content-search_video, #main-content-search_user';
       if (el.matches && el.matches(sel)) return true;
       return !!(el.querySelector && el.querySelector(sel));
     }
     ```
  3. **Proteksi Terpadu di `hideLeftSidebarElement(el)`:**
     Perbarui guard dari `if (containsProfileContent(el)) return;` menjadi `if (containsProfileContent(el) || containsSearchContent(el)) return;` sehingga elemen pencarian tidak pernah terhapus.
  4. **Pembersihan Sidebar Kiri & Full-Width Responsive Layout di Halaman Search:**
     - **CSS (`buildCss()`):**
       - Tambahkan selector sidebar Search sejajar dengan aturan Profile:
         - `html.feurtok-search-page aside:not(.ft-watch-aside)`
         - `html.feurtok-search-page nav:not([role="tablist"])`
         - `html.feurtok-search-page [role="navigation"]:not([role="tablist"])`
       - Pastikan `#main-content-general_search`, `#main-content-search_video`, `#main-content-search_user`, dan `html.feurtok-search-page [class*="DivSearchWrapper"]` memiliki `width: 100% !important; max-width: 100% !important; min-width: 0 !important; margin-left: 0 !important; margin-right: 0 !important; box-sizing: border-box !important;`.
       - Pertahankan grid 2 kolom hasil pencarian (`[data-e2e="search_top-item-list"]`, `[data-e2e="search-video-item-list"]`) dan grid 3 kolom video profil (`[data-e2e="user-post-item-list"]`, `[data-e2e="user-liked-item-list"]`, `[data-e2e="favorites-item-list"]`, `[data-e2e="user-repost-item-list"]`).
     - **JS (`enforceSearchMobileWidth()`):**
       - Pertahankan `enforceProfileMobileWidth()` **utuh** (termasuk `if (!isProfileRoute(location.pathname)) return;` diikuti `if (isAuthOrVerifyPresent()) return;` demi zero regression).
       - Tambahkan fungsi terpisah `enforceSearchMobileWidth()` (dipanggil di `window.__feurtokSweep()` dan `setInterval(..., 1100)`) yang diawali:
         ```js
         if (!isSearchRoute(location.pathname)) return;
         if (isAuthOrVerifyPresent()) return;
         ```
         lalu menyembunyikan left sidebar desktop (anchor-based & geometric rail, menggunakan `hideLeftSidebarElement`) serta menormalisasi `margin-left`, `padding-left`, `grid-template-columns`, dan `min-width` pada kontainer Search (`#main-content-general_search`, `#main-content-search_video`, `#main-content-search_user`, `[class*="DivSearchWrapper"]`, `#app`, `main`) ke lebar ponsel 100%.
- **Trade-off:**
  - *Pro:* Halaman Search responsif penuh di layar ponsel (tidak terhimpit sidebar 240px), tombol/tab Search tetap interaktif, dan seluruh video Profile maupun hasil Search dilindungi dari false-positive cleanup.
  - *Kontra:* Sedikit duplikasi pola normalisasi antara `enforceProfileMobileWidth()` dan `enforceSearchMobileWidth()`; dapat berbagi helper kecil jika diperlukan tanpa mengubah signature/guard `enforceProfileMobileWidth()`.

---

### ADR-004 (v4.0): Pelestarian 100% Peningkatan v0.1.6 (Pure Monochrome Dark, WebView Hygiene, Verification Protection & FYP Harvester/Scroll-Lock)

Seluruh keputusan arsitektur positif dari v3.0 (`proj-f1d27a24`) **dipertahankan 100%** tanpa regresi:

1. **Pure Monochrome Dark Solid 60fps (Android Native UI & WebView CSS):**
   - Palet solid `#000000` (canvas), `#121212` (surface), `#1C1C1C`/`#1E1E1E` (elevated), `#2A2A2A`/`#444444` (border), `#FFFFFF` (primary/on-surface), `#B3B3B3` (secondary), `#8E8E8E` (muted) dengan seluruh rasio kontras WCAG AA >= 4.5:1.
   - Zero `backdrop-filter`, zero `-webkit-backdrop-filter`, zero `FLAG_BLUR_BEHIND`, zero `blurBehindRadius`, zero `setBackgroundBlurRadius`, zero `ZeroPaddingLayerDrawable`, zero `outlineSpotShadowColor`, zero `#080A0F`, zero `--ft-glass-`.
2. **Host-Only Security & Verification SDK Allowlist (`RequestFilter.kt`):**
   - `mssdk*` tetap **tidak ada** di `TELEMETRY_HOSTS` maupun `AD_HOSTS`.
   - `isSecurityOrVerificationHost(host: String)` tetap host-only (tidak pernah memeriksa path/query — aman terhadap EC-03 spoofing seperti `https://ads.tiktok.com/?ref=mssdk` atau `https://mon-va.tiktokv.com/verify`) dan mengizinkan `mssdk*.tiktokv.com`, `mssdk*.tiktok.com`, `verify*.tiktok.com`, `verify*.tiktokv.com`, serta `*.ttwstatic.com`.
   - `MainActivity.shouldOverrideUrlLoading` tetap menjaga navigasi host verifikasi tetap berada di dalam WebView (`!RequestFilter.isSecurityOrVerificationHost(host)`).
3. **Persistensi Cookie Deterministik (`MainActivity.kt`):**
   - `flushWebViewCookies()` (dibungkus `try/catch` atas `CookieManager.getInstance().flush()`) tetap dipanggil pada `onPageFinished` dan `onPause`.
4. **Proteksi Modal Verifikasi Puzzle (`TikTokScriptBuilder.kt`):**
   - `VERIFY_MODAL_SELECTOR` tetap mengecualikan bare `[class*="verify"]` agar tidak false-positive pada badge verifikasi kreator, dan mencakup `#tiktok-verify-ele`, `.captcha_verify_container`, `[id*="captcha"]`, `[class*="captcha"]`, `[class*="secsdk-captcha"]`, `iframe[src*="captcha"]`, `iframe[src*="verify"]`.
   - `enforceProfileMobileWidth()`, `enforceSearchMobileWidth()`, dan `hideTikTokBottomNav()` melakukan early-return saat `isAuthOrVerifyPresent()` aktif; `hideLeftSidebarElement()` & `hideOpenAppPrompts()` melewati elemen di dalam `VERIFY_MODAL_SELECTOR`; blok CSS profil mempertahankan `max-width: none !important;` dan `filter: none !important;` pada kontainer verifikasi.
5. **Harvester FYP/Following & FYP Scroll-Lock Fix (`TikTokScriptBuilder.kt`):**
   - Mempertahankan `isCapturableUrl` (`/api/recommend/item_list`, `/api/following/item_list`, `/api/post/item_list`, `/api/search/`), `__UNIVERSAL_DATA_FOR_REHYDRATION__`, `extractFromReactFiber`, `harvestDomFallback`, serta `lastShellSignature`, `lastWatchSignature`, `savedGridScrollTop`, `releaseVideoElement`, `v.removeAttribute('src')`, `ensureShellScrollable`, `touch-action: pan-y !important;`, `overscroll-behavior-y: contain !important;`, `height: 100% !important;`, dan `requestAnimationFrame`.

---

### ADR-005 (v4.0): Pelestarian Arsitektur CI/CD 2-Job, Matriks Concurrency & Per-Job Permissions

- **Konteks:** Pipeline `.github/workflows/build.yml` dan `.github/workflows/release.yml` (serta `.github/scripts/resolve_release.py`, `.github/scripts/generate_changelog.py`, `.github/release.yml`) sudah stabil dan teruji 100% oleh static contract tests + DAG validator `needs`. Sesuai Non-Goal PRD v4.0, kedua workflow tidak diubah; seluruh perubahan kode Android v4.0 wajib tetap lulus seluruh kontrak CI/CD serta kontrak downstream `UpdateChecker.kt` (SemVer ketat `vX.Y.Z` & batas pratinjau 400 karakter).
- **Matriks Concurrency & Per-Job Permissions Seluruh Workflow (Tersinkronisasi 1:1 dengan Implementasi Final):**

  | Workflow | Trigger | Kebijakan `concurrency` | Top-Level `permissions` | Per-Job `permissions` & `needs` | Catatan Verifikasi |
  |---|---|---|---|---|---|
  | `.github/workflows/build.yml` | `push` (`main`, `master`), `pull_request` (`main`, `master`), `workflow_dispatch` | `group: build-${{ github.workflow }}-${{ github.ref }}`, `cancel-in-progress: true` | `contents: read` | `build` (`needs: []`): mewarisi `contents: read` | Menjalankan `unittest` -> `testDebugUnitTest` -> `lintDebug` -> `assembleDebug` |
  | `.github/workflows/release.yml` | `push` (`tags: ['v*']`, `branches: [main, master]`), `workflow_dispatch` (`tag?`, `prerelease?`) | `group: release-feurtok`, `cancel-in-progress: false` | `contents: read` | `prepare` (`needs: []`): `contents: read`, `pull-requests: read` (menjalankan `unittest` 1x); `release` (`needs: prepare`, `if: needs.prepare.outputs.should_release == 'true'`): `contents: write` | 2-job terpadu (`prepare -> release`), zero duplikasi step `unittest`, `sha256sum -c` sebelum `softprops/action-gh-release@v2`; tanpa `pull_request_target` |

- **Catatan Trade-off Versi APK:** `app/build.gradle.kts` saat ini disetel ke `versionName = "0.1.7"` dan `versionCode = 8` (sinkron dengan tag release v0.1.7). Gunakan override via Gradle property `-PversionName` dan `-PversionCode` pada workflow release; jangan pernah mengaktifkan auto-commit CI untuk bump versi.

---

## 4. Parallel File Ownership Matrix v5.0 (`proj-ca29aa8a`)

Pemisahan kepemilikan file ketat agar `mobile` (TASK-02) dan `frontend` (TASK-03) bekerja 100% paralel tanpa merge conflict:

| Task | Role | File yang Dimiliki (Exclusive Write) | Aturan & Batasan |
|---|---|---|---|
| **TASK-01** | `architect` | `ARCHITECTURE.md`, `docs/ARCHITECTURE.md`, `app/build.gradle.kts` | Sumber kebenaran kontrak arsitektur v5.0, strategi Desktop Chrome UA, defense-in-depth anti-double-navbar, proteksi Profile/Search, Release Version Parity 2-lapis, Document-Start Scroll Isolation, dan review gates. |
| **TASK-02** | `mobile` | `app/src/main/java/com/feurtok/app/core/RequestFilter.kt`, `app/src/main/java/com/feurtok/app/MainActivity.kt`, `app/src/test/java/com/feurtok/app/core/RequestFilterAndScriptTest.kt` | Dilarang mengedit `TikTokScriptBuilder.kt`, `docs/DESIGN.md`, file UI Monochrome lainnya, `tests/*`, atau `.github/workflows/*`. Unit test `RequestFilterAndScriptTest.kt` mengacu tepat pada kontrak ADR-001..004. |
| **TASK-03** | `frontend` | `app/src/main/java/com/feurtok/app/core/TikTokScriptBuilder.kt`, `docs/DESIGN.md` | Dilarang mengedit `RequestFilter.kt`, `MainActivity.kt`, file Native UI, `RequestFilterAndScriptTest.kt`, `tests/*`, atau `.github/workflows/*`. Wajib memenuhi kontrak ADR-002..004 secara persis. |
| **TASK-04** | `qa-tester` | `tests/test_qa_contracts.py`, `docs/qa/QA_REPORT_V016_REGRESSION_FIX.md` | Dilarang mengubah kode produksi; pertahankan 100% test CI/CD v1.0/v2.0 dan selaraskan test UA v3.0 ke kontrak Desktop Chrome UA v4.0 serta tambahkan suite v4.0 (AC-01..AC-07, EC-01..EC-06). |
| **TASK-05** | `devops` | `docs/devops/DEPLOYMENT_LOG.md` *(verifikasi read-only atas `tests/test_devops_contracts.py`, `.github/workflows/build.yml`, `.github/workflows/release.yml`)* | Pastikan seluruh `python3 -m unittest discover -s tests -v` lulus 100% dan dokumentasikan instruksi handoff manual Gradle/git/device test (FYP, Following, Search, Profile setelah login). |
| **Locked (Read-Only)** | — | `MonochromeTokens.kt`, `SettingsDialog.kt`, `FloatingTimerPill.kt`, `ExpressiveSwitch.kt`, `themes.xml`, `build.gradle.kts`, `gradle/**`, `settings.gradle.kts`, `FeurWebView.kt`, `UpdateChecker.kt`, `.github/workflows/*`, `.github/scripts/*`, `.github/release.yml` | Tidak disentuh pada proyek ini (Non-Goal PRD v4.0). |

---

## 4A. ADR v5.0 — Release Version Parity 2-lapis, Document-Start Scroll Isolation, dan Profile Verification Cookie Flush & Reload Guard

### ADR-006 v5.0 — Release Version Parity 2-lapis (`app/build.gradle.kts` vs Git Tag)
- `versionCode`/`versionName` di `app/build.gradle.kts` wajib disamakan dengan tag release terbaru; aplikasi FeurTok v0.1.7 menetapkan `versionCode=8`, `versionName="0.1.7"`.
- Pipeline rilis mendukung override deterministik `-PversionName` dan `-PversionCode`; perubahan versi dilakukan lewat PR eksplisit, bukan auto-commit CI.
- `UpdateChecker` harus membaca `BuildConfig.VERSION_NAME` dan membandingkan dengan tag GitHub; tanpa parity, fitur update akan gagal.

### ADR-007 v5.0 — Document-Start Scroll Isolation + Single-Active-Scroll-Container
- `buildDocumentStartHookScript()` di `TikTokScriptBuilder.kt` memasang state `window.__feurtokScrollState = { activeContainer: null, savedDocumentScrollY: 0, savedGridScrollTop: 0 };`.
- Hanya satu container scroll aktif pada satu waktu: `document.documentElement` (FYP/Following/Search/Profile) atau `#feurtok-yt-shell` (grid paginasi), tidak keduanya.
- Saat watch view dibuka (`openWatchView`), simpan `document.scrollingElement.scrollTop`, lalu set `overflow-y:hidden` pada `body` dan aktifkan `#feurtok-watch-shell`; saat ditutup, restore scroll dan aktifkan kembali `#feurtok-yt-shell`.
- Dilarang memanipulasi `scrollTop` tanpa `requestAnimationFrame`; gunakan `touch-action: pan-y !important; overscroll-behavior-y: contain !important;` hanya pada elemen grid.

### ADR-008 v5.0 — Profile Verification Cookie Flush & Reload Guard
- Setelah verifikasi puzzle/usia/captcha di halaman Profile, native `MainActivity` harus memanggil `CookieManager.getInstance().flush()` sebelum `reload()`/navigasi.
- `TikTokScriptBuilder.kt` menambahkan penanda `window.__feurtokProfileVerificationDone = true` dan guard `if (isAuthOrVerifyPresent()) return;` di setiap fungsi enforcement (`enforceProfileMobileWidth()`, `hideTikTokBottomNav()`, `enforceSearchMobileWidth()`).
- Reload hanya dilakukan saat signature Profile berubah dan tidak ada elemen verifikasi aktif; hindari reload saat slider puzzle tampil.

### Surface Compatibility Impact Matrix v5.0
| Surface | Release Parity | Scroll Isolation | Cookie Flush & Reload Guard | Risk & Rollback |
|---|---|---|---|---|
| FYP/Following | APK version parity | Single grid container active | no impact | restore savedGridScrollTop |
| Search | APK version parity | document scroll | no impact | no grid |
| Profile | APK version parity | document scroll | flush + guard reload | avoid reload on puzzle |
| Watch/Video | APK version parity | watch shell active | no impact | release video element |
| Auth/Verify | APK version parity | excluded from scroll isolation | guaranteed no reload | preserve modal |

---

## 5. Kontrak Pengujian (JVM Unit Tests & Static Contract Test Matrix v4.0)

### 5.1 JVM Unit Tests (`app/src/test/java/com/feurtok/app/core/RequestFilterAndScriptTest.kt` — `mobile`)
1. **Tambahkan `buildsCleanDesktopUserAgentSyncedWithDeviceChromeVersion()` (AC-01 & EC-01):**
   - Assert `RequestFilter.buildDesktopUserAgent(...)` dengan input Android WebView UA (`...; wv) ... Version/4.0 Chrome/134.0.6998.135 Mobile Safari/537.36`) menghasilkan Desktop Chrome UA yang mengandung `X11; Linux x86_64`, `Chrome/134.0.6998.135`, dan **tidak mengandung** `"; wv"`, `"Version/"`, `"Android"`, atau `"Mobile"`.
   - Assert `null`, `""`, `"   "`, dan UA tanpa token `Chrome/` jatuh aman ke `RequestFilter.FALLBACK_DESKTOP_USER_AGENT` (valid Desktop Chrome tanpa `"; wv"`, `"Android"`, `"Mobile"`).
2. **Tambahkan `antiDoubleNavbarAndSearchProfileProtectionArePresentInScript()` (AC-02, AC-03 & EC-02):**
   - Assert `buildCss()` memuat `[data-e2e="bottom-nav"]`, `[class*="BottomNav"]`, `[class*="TabBar"]`, `[class*="FooterNav"]`, `html.feurtok-search-page aside:not(.ft-watch-aside)`, dan `html.feurtok-search-page nav:not([role="tablist"])`.
   - Assert `buildInjectionScript()` memuat `function hideTikTokBottomNav()`, `function containsSearchContent(el)`, `function enforceSearchMobileWidth()`, `containsProfileContent`, `[data-e2e="user-post-item"]`, `[data-e2e="search_top-item-list"]`, dan `[data-e2e="search-video-item-list"]`.
3. **Pertahankan 100%** seluruh test v3.0: `allowsSecurityAndVerificationHostsWithoutAdOrTelemetryBypass`, `pureMonochromeDarkThemeEliminatesBackdropBlurAndProtectsVerifyModals`, `profileWidthGuardYieldsToVerificationModals`, `profileSidebarRemovalCoversHashedContainersAndComputedStyles`, `fypScrollLockFixIncludesSignatureDiffingScrollRestoreAndDecoderCleanup`, dan `sanitizesUserAgentWithoutWvAndProvidesFallback`.

### 5.2 Static Contract Test Suite (`tests/test_qa_contracts.py` — `qa-tester`)
Pertahankan 100% test CI/CD v1.0/v2.0, selaraskan assertion UA pada `TestQAMonochromeAndVerifyFixContracts` (`test_v3_ac04_cookie_flush_and_clean_user_agent_hygiene` agar memverifikasi `RequestFilter.buildDesktopUserAgent(rawUa)` + `CookieManager.flush()`, bukan larangan `X11; Linux x86_64`), dan tambahkan kelas test v4.0:

| Target | Cakupan Verifikasi Wajib (`python3 -m unittest discover -s tests -v`) |
|---|---|
| **AC-01 & EC-01** | `RequestFilter.kt` mendefinisikan `FALLBACK_DESKTOP_USER_AGENT` dan `buildDesktopUserAgent(rawUa: String?): String` yang mengekstrak versi `Chrome/` aktual dan mengembalikan Desktop Chrome UA tanpa `"; wv"`, `"Version/"`, `"Android"`, `"Mobile"`, dengan fallback aman untuk `null`/kosong/invalid; `MainActivity.kt` memanggil `RequestFilter.buildDesktopUserAgent(rawUa)` di dalam `try/catch` atas `WebSettings.getDefaultUserAgent(this)`. |
| **AC-02 & EC-02** | `TikTokScriptBuilder.kt` memiliki CSS penyembunyian `[data-e2e="bottom-nav"]`, `[class*="BottomNav"]`, `[class*="TabBar"]`, `[class*="FooterNav"]`, serta fungsi JS `hideTikTokBottomNav()` (dipanggil di `__feurtokSweep` & `setInterval`) yang memeriksa `position: fixed`/`sticky` di dasar viewport sambil mengecualikan `#feurtok-yt-shell`, `#feurtok-watch-shell`, `VERIFY_MODAL_SELECTOR`, `containsProfileContent`, dan `containsSearchContent`. |
| **AC-03** | `TikTokScriptBuilder.kt` mendefinisikan `containsProfileContent(el)` (mencakup `[data-e2e="user-post-item-list"]` & `[data-e2e="user-post-item"]`), `containsSearchContent(el)` (mencakup `[data-e2e="search_top-item-list"]` & `[data-e2e="search-video-item-list"]`), memanggil keduanya di `hideLeftSidebarElement` & `hideTikTokBottomNav`, serta menyembunyikan left sidebar desktop di halaman Search (CSS + `enforceSearchMobileWidth()`). |
| **AC-04** | Harvester FYP/Following (`/api/recommend/item_list`, `/api/following/item_list`, `__UNIVERSAL_DATA_FOR_REHYDRATION__`, `extractFromReactFiber`, `harvestDomFallback`) dan FYP scroll-lock fix (`lastShellSignature`, `lastWatchSignature`, `savedGridScrollTop`, `releaseVideoElement`, `ensureShellScrollable`) tetap utuh 100%. |
| **AC-05 & EC-03..EC-05** | Seluruh hygiene & Pure Monochrome Dark v0.1.6 utuh 100%: zero `backdrop-filter`/`FLAG_BLUR_BEHIND`/`#080A0F`, kontras WCAG AA >= 4.5:1, allowlist host-only `isSecurityOrVerificationHost` (kebal spoofing query/path), `CookieManager.getInstance().flush()` di `onPageFinished` & `onPause`, dan early-return `if (isAuthOrVerifyPresent()) return;` di `enforceProfileMobileWidth()`, `enforceSearchMobileWidth()`, serta `hideTikTokBottomNav()`. |
| **AC-06 & AC-07 & EC-06** | `RequestFilterAndScriptTest.kt` mencakup seluruh test baru & regresi; seluruh `python3 -m unittest discover -s tests -v` (termasuk CI/CD `build.yml`, `release.yml`, dan DAG `needs`) lulus 100%. |

---

## 6. Code Review Checklist Gates (System Architect)

Sebelum menyetujui PR dari `mobile` (TASK-02) dan `frontend` (TASK-03):
- [ ] `RequestFilter.buildDesktopUserAgent(rawUa)` menyinkronkan versi `Chrome/X.Y.Z.W`, bebas `"; wv"`, `"Version/"`, `"Android"`, `"Mobile"`, dan jatuh aman ke `FALLBACK_DESKTOP_USER_AGENT` untuk input invalid/`null`.
- [ ] `MainActivity.configureWebView()` memanggil `RequestFilter.buildDesktopUserAgent(rawUa)` di dalam `try/catch`, serta mempertahankan `flushWebViewCookies()` pada `onPageFinished` dan `onPause`.
- [ ] `TikTokScriptBuilder.kt` memiliki proteksi anti-double-navbar berlapis (CSS + `hideTikTokBottomNav()`) dengan guard eksplisit `#feurtok-yt-shell`, `#feurtok-watch-shell`, `VERIFY_MODAL_SELECTOR`, `containsProfileContent`, dan `containsSearchContent`.
- [ ] `containsProfileContent(el)` dan `containsSearchContent(el)` melindungi grid video profil (`[data-e2e="user-post-item-list"]`, `[data-e2e="user-post-item"]`) dan hasil pencarian (`[data-e2e="search_top-item-list"]`, `[data-e2e="search-video-item-list"]`), serta left sidebar desktop dibersihkan pada halaman Search (`html.feurtok-search-page` + `enforceSearchMobileWidth()`).
- [ ] Nol sisa `backdrop-filter`, `-webkit-backdrop-filter`, `FLAG_BLUR_BEHIND`, `ZeroPaddingLayerDrawable`, atau `#080A0F`; allowlist `isSecurityOrVerificationHost` tetap host-only tanpa mekanisme bypass/solver CAPTCHA.
- [ ] Tidak ada file di luar Parallel File Ownership Matrix yang dimodifikasi; seluruh JVM unit test (`RequestFilterAndScriptTest.kt`) dan Static Contract Tests (`tests/`) lulus 100%.
