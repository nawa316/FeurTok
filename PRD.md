# Product Requirements Document (PRD): Perbaikan Scroll-Lock Video/FYP, Hygiene Verifikasi Profil, dan Paritas Versi Rilis (v0.1.8)

**Proyek:** FeurTok (`proj-ca29aa8a`)  
**Versi Dokumen:** 5.0  
**Author:** Project Manager (PM)  
**Status:** Ready for Architecture & Human Approval Gate #1  

---

## 1. Ringkasan Eksekutif & Analisis Akar Masalah

Berdasarkan laporan pengujian pengguna pada rilis GitHub terbaru (**FeurTok v0.1.7**), ditemukan **3 masalah utama** yang perlu dituntaskan secara menyeluruh tanpa memicu regresi pada perbaikan v0.1.6/v0.1.7:

1. **Ketidakcocokan Versi Rilis (`v0.1.7` di GitHub vs `0.1.5` di Aplikasi Terpasang):**
   - *Gejala:* Pengguna mengunduh dan menginstal APK terbaru dari GitHub Release (`v0.1.7`), namun di dalam aplikasi (Settings → Privacy and updates & `UpdateChecker`) versi yang tercatat masih `0.1.5`.
   - *Akar Masalah (Audit Kode & Episodic Memory `ep-e52004da`):* `app/build.gradle.kts` masih memuat nilai statis `versionCode = 6` dan `versionName = "0.1.5"`. Sementara itu, `.github/scripts/resolve_release.py` otomatis menaikkan tag GitHub Release menjadi `v0.1.6` lalu `v0.1.7`, tetapi `.github/workflows/release.yml` menjalankan `./gradlew assembleRelease -Pfeurtok.repo=...` **tanpa** menyuntikkan `versionName`/`versionCode` hasil resolusi ke Gradle. Akibatnya `BuildConfig.VERSION_NAME` tertinggal di `0.1.5` (memicu notifikasi update palsu terus-menerus di `UpdateChecker.kt`) dan `versionCode` stagnan di `6`.
2. **Scroll Terkunci (Freeze) saat Membuka Video & Saat Kembali ke FYP:**
   - *Gejala:* Terkadang ketika pengguna mengetuk salah satu video, halaman Watch View tidak dapat di-scroll; dan ketika kembali ke halaman FYP, halaman FYP ikut tidak dapat di-scroll.
   - *Akar Masalah (Audit `TikTokScriptBuilder.kt` & `FeurWebView.kt`):*
     - **Interferensi listener `touchmove`/`wheel` TikTok:** Web app TikTok mendaftarkan listener `touchmove` dan `wheel` (dengan `e.preventDefault()`) pada `window`/`document` untuk mengontrol swipe carousel-nya. FeurTok sebelumnya baru mencegat `keydown` (`ArrowDown`/`ArrowUp`), belum mengisolasi event `touchmove`/`wheel` di fase capture sejak `document-start` untuk `#feurtok-yt-shell` dan `#feurtok-watch-shell`.
     - **Tumpukan dua scroll container `position: fixed` aktif bersamaan:** Saat `openWatchView(item)` membuka `#feurtok-watch-shell`, `#feurtok-yt-shell` di belakangnya tetap `display: block` dengan `overflow-y: auto`. Di Android Chromium WebView, menumpuk dua kontainer scroll fullscreen `position: fixed` dengan `<video controls autoplay>` di lapisan atas memicu *compositor touch hit-test / scroll-node desync*.
     - **Background poller tetap berjalan saat Watch View terbuka:** `isYtGridActive()` tidak mengecek `!state.watchVideo`, sehingga `setInterval` (1,1 detik) dan `window.__feurtokSweep()` masih memanggil `renderShell()` dan `nudgeNativeFeedLoader()` (yang memanipulasi `window.scrollTo` & `WheelEvent`) ketika pengguna sedang menonton video.
     - **Kurangnya `touch-action: pan-y` pada `.ft-player-box` / `<video>` dan pemulihan compositor pada `closeWatchView()`:** Gestur gulir vertikal di atas elemen `<video>` dapat tertahan, dan saat kembali ke FYP, lock inline dari TikTok (`overflow: hidden` / `touch-action: none`) atau stale scroll layer pada `#feurtok-yt-shell` tidak selalu direset penuh.
3. **Slider Puzzle Verifikasi Masih Muncul saat Mengakses Profile (`/@username`):**
   - *Gejala:* Ketika membuka halaman Profile, TikTok masih memunculkan modal verifikasi slider puzzle.
   - *Akar Masalah & Batasan Transparan:*
     - **Batasan Kebijakan & Server Pihak Ketiga:** Slider puzzle (CAPTCHA/verifikasi manusia) dipicu oleh server keamanan TikTok (`verify.tiktok.com`) berdasarkan sinyal sesi/IP/WebView. Sesuai kebijakan produk dan standar keamanan, FeurTok **TIDAK** dan **TIDAK AKAN** membangun CAPTCHA solver, auto-clicker, atau mekanisme bypass anti-bot.
     - **Celah Hygiene WebView yang Sah & Dapat Diperbaiki di FeurTok:**
       1. `CookieManager.getInstance().flush()` saat ini hanya dipanggil di `onPageFinished` dan `onPause`. Ketika pengguna menyelesaikan slider puzzle di halaman SPA `/@username`, TikTok tidak memicu `onPageFinished` baru, sehingga cookie hasil verifikasi (`s_v_web_id`, `ttwid`, dll.) berisiko belum tersimpan permanen ke disk sebelum pengguna berpindah halaman atau menutup aplikasi.
       2. `MainActivity.openProfileTab()` memanggil `navigateToUrl("https://www.tiktok.com/@$handle")` setiap kali tab Profile ditekan meskipun WebView sudah berada di profil tersebut, memicu full page reload yang tidak perlu dan meningkatkan risiko tantangan verifikasi ulang.
       3. Deteksi `VERIFY_MODAL_SELECTOR` dan proteksi gestur horizontal pada modal verifikasi perlu memastikan seluruh varian modal verifikasi (`#tiktok-verify-ele`, `.captcha_verify_container`, `[class*="secsdk-captcha"]`, `[class*="captcha-verify"]`, `[class*="verify-bar"]`) tidak pernah terganggu CSS/JS FeurTok saat pengguna menggeser slider secara manual.
       4. Kelas User-Agent **WAJIB tetap Clean Desktop Chrome UA** (`RequestFilter.buildDesktopUserAgent`), karena perubahan ke Mobile UA di v0.1.6 terbukti merusak 4 permukaan sekaligus (`ep-9f722753`).

---

## 2. Scope & Non-Goals

### In-Scope
1. **Paritas Versi Rilis 2-Lapis (`app/build.gradle.kts`, `.github/scripts/resolve_release.py`, `.github/workflows/release.yml`):**
   - Menaikkan default `versionCode = 9` dan `versionName = "0.1.8"` di `app/build.gradle.kts` (melampaui v0.1.7).
   - Menambahkan dukungan properti Gradle opsional `-Pfeurtok.versionName` dan `-Pfeurtok.versionCode` di `app/build.gradle.kts` dengan fallback aman ke nilai default.
   - Memperluas `.github/scripts/resolve_release.py` untuk mengeluarkan output `version_name` (tanpa awalan `v`, mis. `0.1.8`) dan `version_code` (integer deterministik yang selalu naik secara monoton mengikuti SemVer & >= baseline Gradle).
   - Memperbarui `.github/workflows/release.yml` agar meneruskan `-Pfeurtok.versionName=${{ needs.prepare.outputs.version_name }} -Pfeurtok.versionCode=${{ needs.prepare.outputs.version_code }}` ke `./gradlew assembleRelease`, sehingga `BuildConfig.VERSION_NAME`, Settings UI, `UpdateChecker.kt`, dan Android `versionCode` **selalu 100% sinkron** dengan tag GitHub Release.
2. **Perbaikan Menyeluruh Scroll-Lock Watch View & FYP (`TikTokScriptBuilder.kt`):**
   - **Document-Start Touch & Wheel Isolation:** Mendaftarkan listener capture-phase (`{ capture: true, passive: true }`) pada `window` di `buildDocumentStartHookScript()` untuk event `touchmove` dan `wheel` yang menarget elemen di dalam `#feurtok-yt-shell` atau `#feurtok-watch-shell` (`e.stopImmediatePropagation()`), sehingga skrip TikTok tidak pernah bisa memanggil `preventDefault()` dan membekukan scroll FeurTok.
   - **Single Active Scroll Container Isolation:** Menyembunyikan `#feurtok-yt-shell` (`display: none`, `pointer-events: none`) saat `openWatchView(item)` aktif, serta mencegah `isYtGridActive()` / `setInterval` memanggil `renderShell()` atau `nudgeNativeFeedLoader()` selama `state.watchVideo` terbuka.
   - **Video Player Vertical Scroll Passthrough:** Menambahkan `touch-action: pan-y !important` pada `.ft-player-box` dan `.ft-player-box video` agar gestur gulir vertikal di atas video tidak membekukan halaman Watch View.
   - **Deterministic Scroll Recovery saat Kembali ke FYP:** Pada `closeWatchView()` dan transisi `popstate`/Back ke FYP, lepaskan `<video>`, hapus `#feurtok-watch-shell`, bersihkan inline lock `overflow`/`touch-action`/`pointer-events` yang mungkin disuntikkan TikTok pada `html`/`body`, tampilkan kembali `#feurtok-yt-shell`, jalankan `ensureShellScrollable(ytShell)` dengan forced reflow (`void ytShell.offsetHeight`), dan pulihkan `savedGridScrollTop`.
3. **Hygiene Sesi & UX Verifikasi Profil yang Sah (`MainActivity.kt`, `FeurWebView.kt`, `RequestFilter.kt`, `TikTokScriptBuilder.kt`):**
   - Menambahkan callback bridge `onVerificationCompleted()` di `FeurTokJsBridge` (`FeurWebView.kt`) dan `MainActivity.kt` untuk langsung memanggil `flushWebViewCookies()` begitu modal verifikasi TikTok menghilang dari DOM (transisi `wasVerifyPresent === true -> false`), agar cookie verifikasi tersimpan permanen seketika.
   - Mencegah full reload berulang di `MainActivity.openProfileTab()` apabila `webView.url` sudah berada pada `/@<handle>` yang sama (case-insensitive).
   - Memperkuat `VERIFY_MODAL_SELECTOR` dan isolasi CSS/JS agar slider puzzle dapat diselesaikan pengguna secara mulus tanpa gangguan layout/warna/touch, dengan tetap mempertahankan **Clean Desktop Chrome UA** (`RequestFilter.buildDesktopUserAgent`) dan allowlist host-only `isSecurityOrVerificationHost`.
4. **Pengujian & Dokumentasi:**
   - Memperbarui JVM unit test (`RequestFilterAndScriptTest.kt`), Static Contract Test Suite (`tests/test_devops_contracts.py` & `tests/test_qa_contracts.py`), dokumentasi arsitektur (`ARCHITECTURE.md`, `docs/ARCHITECTURE.md`), laporan QA (`docs/qa/QA_REPORT_V018_SCROLL_VERIFY_VERSION_FIX.md`), dan `docs/devops/DEPLOYMENT_LOG.md` lengkap dengan **Physical-Device Gate #2 Smoke Matrix**.

### Non-Goals
1. **TIDAK** membangun CAPTCHA solver, auto-clicker, bypass anti-bot, atau spoofing sidik jari untuk mengelabui server verifikasi TikTok.
2. **TIDAK** mengubah kelas User-Agent dari Desktop Chrome ke Mobile Android Chrome (terbukti merusak 4 permukaan TikTok pada v0.1.6 / `ep-9f722753`).
3. Tidak mengubah desain tema Pure Monochrome Dark (zero `backdrop-filter`, zero `FLAG_BLUR_BEHIND`, WCAG AA >= 4.5:1).
4. Tidak mengubah fitur inti anti-doomscrolling (paginasi FYP/Following, Unlock Timer, Permanent Lock).
5. Tidak menjalankan eksekusi live `git push`, `gh`, atau `./gradlew` di lingkungan sandbox yang tidak menyediakannya.

---

## 3. User Stories & Functional Requirements

### User Stories
- **US-01 (Paritas Versi Rilis):** Sebagai pengguna FeurTok yang menginstal APK terbaru dari GitHub Release (mis. `v0.1.8`), saya ingin versi yang tampil di Settings dan dipakai `UpdateChecker` sama persis dengan versi GitHub Release (`0.1.8`), bukan tertinggal di `0.1.5`.
- **US-02 (Scroll Watch View & FYP Tidak Pernah Macet):** Sebagai pengguna FeurTok, saya ingin selalu bisa menggulir halaman Watch View setelah mengetuk video mana pun, dan ketika kembali ke halaman FYP saya tetap bisa menggulir daftar video FYP tanpa pernah macet.
- **US-03 (Sesi Verifikasi Profil Tersimpan & Tidak Terganggu):** Sebagai pengguna FeurTok, ketika TikTok menampilkan slider puzzle pada halaman Profile, saya ingin dapat menyelesaikannya dengan mulus tanpa terhalang UI FeurTok, dan setelah selesai cookie sesi saya langsung tersimpan permanen serta tidak dipicu reload berulang saat mengetuk tab Profile.

### Functional Requirements
- **FR-01 — Release Version Parity 2-Lapis (`app/build.gradle.kts`, `resolve_release.py`, `release.yml`):**
  - `app/build.gradle.kts` menetapkan baseline `versionCode = 9` dan `versionName = "0.1.8"`, serta menerima properti opsional `-Pfeurtok.versionName` dan `-Pfeurtok.versionCode` (tervalidasi integer positif untuk `versionCode` dan string non-kosong untuk `versionName`, fallback ke default jika kosong/tidak valid).
  - `resolve_release.py` menghasilkan output `version_name` (SemVer tanpa awalan `v`, mis. `0.1.8` atau `0.2.0-rc.1`) dan `version_code` (integer positif deterministik yang naik monoton mengikuti `(major, minor, patch)` dan selalu `>=` `gradle_version_code`).
  - `.github/workflows/release.yml` mengekspos `version_name` & `version_code` pada `jobs.prepare.outputs` dan meneruskannya ke `./gradlew assembleRelease -Pfeurtok.repo=${{ github.repository }} -Pfeurtok.versionName=${{ needs.prepare.outputs.version_name }} -Pfeurtok.versionCode=${{ needs.prepare.outputs.version_code }} --stacktrace`.
- **FR-02 — Document-Start Scroll Event Isolation (`TikTokScriptBuilder.kt`):**
  - `buildDocumentStartHookScript()` mendaftarkan listener capture-phase pasif (`{ capture: true, passive: true }`) pada `window` untuk `touchmove` dan `wheel` sebelum skrip TikTok berjalan; bila `e.target.closest('#feurtok-yt-shell, #feurtok-watch-shell')` cocok, panggil `e.stopImmediatePropagation()` agar listener TikTok tidak dapat memanggil `e.preventDefault()`.
- **FR-03 — Single Active Scroll Container & Deterministic Recovery (`TikTokScriptBuilder.kt`):**
  - `openWatchView(item)` menyembunyikan `#feurtok-yt-shell` (`display: none`, `pointer-events: none`) sebelum merender `#feurtok-watch-shell`.
  - `isYtGridActive()` mengembalikan `false` saat `state.watchVideo` aktif (atau interval/sweep mengecek `!state.watchVideo`) sehingga `renderShell()` dan `nudgeNativeFeedLoader()` tidak pernah berjalan di latar belakang Watch View.
  - `.ft-player-box` dan `.ft-player-box video` menerapkan `touch-action: pan-y !important`.
  - `closeWatchView()` melepaskan `<video>`, menghapus `#feurtok-watch-shell`, membersihkan inline `overflow`/`touch-action`/`pointer-events` lock dari TikTok, menampilkan kembali `#feurtok-yt-shell`, menjalankan `ensureShellScrollable(ytShell)` + forced reflow, dan memulihkan `savedGridScrollTop`.
- **FR-04 — Profile Verification Cookie Persistence & Reload Avoidance (`FeurWebView.kt`, `MainActivity.kt`, `TikTokScriptBuilder.kt`):**
  - `FeurTokJsBridge` menambahkan `@JavascriptInterface fun onVerificationCompleted()` yang memanggil `flushWebViewCookies()` di `MainActivity.kt`.
  - `TikTokScriptBuilder.kt` melacak transisi `state.wasVerifyPresent`: ketika `isAuthOrVerifyPresent()` berubah dari `true` ke `false`, ia memanggil `FeurTokBridge.onVerificationCompleted()` sekali per transisi.
  - `MainActivity.openProfileTab()` tidak memanggil `webView.loadUrl(...)` ulang apabila URL aktif WebView sudah menunjuk ke profil `/@<handle>` yang sama (mengabaikan trailing slash dan huruf besar/kecil).
  - Mempertahankan 100% peningkatan v0.1.6/v0.1.7: Clean Desktop Chrome UA (`buildDesktopUserAgent`), Pure Monochrome Dark (zero blur, WCAG AA), host-only `isSecurityOrVerificationHost`, anti-double-navbar CSS+JS, dan proteksi konten Profile/Search.

---

## 4. Acceptance Criteria (AC)

| ID | Kriteria Penerimaan (Objektif & Terukur) | Metode Verifikasi |
|---|---|---|
| **AC-01** | `app/build.gradle.kts` memiliki baseline `versionName = "0.1.8"` & `versionCode = 9` serta mendukung override `-Pfeurtok.versionName` dan `-Pfeurtok.versionCode` dengan fallback aman ke nilai default. | Static contract test (`test_devops_contracts.py` & `test_qa_contracts.py`) |
| **AC-02** | `.github/scripts/resolve_release.py` menghasilkan output `version_name` (tanpa awalan `v`) dan `version_code` (integer positif monoton `>=` baseline Gradle), serta `.github/workflows/release.yml` mengekspos keduanya pada `prepare.outputs` dan meneruskannya ke `./gradlew assembleRelease`. | Static contract test (`test_devops_contracts.py` & `test_qa_contracts.py`) |
| **AC-03** | `TikTokScriptBuilder.buildDocumentStartHookScript()` memasang capture-phase passive guard pada `window` untuk `touchmove` & `wheel` yang mengisolasi `#feurtok-yt-shell` dan `#feurtok-watch-shell` via `stopImmediatePropagation()`. | JVM unit test (`RequestFilterAndScriptTest.kt`) & Static contract test (`test_qa_contracts.py`) |
| **AC-04** | `openWatchView()` menyembunyikan `#feurtok-yt-shell` saat Watch View aktif, `nudgeNativeFeedLoader()` / background feed poller tidak berjalan saat `state.watchVideo` aktif, `.ft-player-box` / `video` memiliki `touch-action: pan-y`, dan `closeWatchView()` mereset scroll/compositor lock serta memulihkan `savedGridScrollTop` di `#feurtok-yt-shell`. | JVM unit test & Static contract test (`test_qa_contracts.py`) |
| **AC-05** | `FeurTokJsBridge` menyediakan `@JavascriptInterface fun onVerificationCompleted()`, `MainActivity.kt` menghubungkannya ke `flushWebViewCookies()`, `TikTokScriptBuilder.kt` memicu `onVerificationCompleted()` saat transisi verifikasi selesai (`wasVerifyPresent: true -> false`), dan `openProfileTab()` mencegah reload berulang pada URL profil yang sama. | JVM unit test & Static contract test (`test_qa_contracts.py`) |
| **AC-06** | Seluruh perbaikan v0.1.6/v0.1.7 tetap utuh 100%: Clean Desktop Chrome UA (`buildDesktopUserAgent`), anti-double-navbar CSS+JS (`hideTikTokBottomNav`), `containsProfileContent`/`containsSearchContent`, Pure Monochrome Dark (0 `backdrop-filter`, 0 `FLAG_BLUR_BEHIND`, WCAG AA >= 4.5:1), dan host-only `isSecurityOrVerificationHost`. | JVM unit test & Static contract test (`test_qa_contracts.py`) |
| **AC-07** | Seluruh Static Contract Test Suite (`python3 -m unittest discover -s tests -v`) lulus 100% (0 failures, 0 errors), termasuk validasi DAG `needs` dan kesiapan CI/CD release. | Eksekusi `python3 -m unittest discover -s tests -v` |

---

## 5. Skenario Negatif & Edge Cases (EC)

| ID | Skenario Negatif / Edge Case | Perilaku yang Diharapkan (Terukur) |
|---|---|---|
| **EC-01** | **Properti Gradle `-Pfeurtok.versionName` / `-Pfeurtok.versionCode` Kosong, Blank, atau Non-Numerik** (mis. build lokal developer `./gradlew assembleDebug` tanpa flag CI) | `app/build.gradle.kts` jatuh aman ke nilai default (`versionCode = 9`, `versionName = "0.1.8"`) tanpa error kompilasi Gradle. |
| **EC-02** | **Prerelease Tag atau Auto-Bump Patch Berulang pada `resolve_release.py`** (mis. `v0.1.8-rc.1`, atau 3x PR merge berturut-turut menjadi `v0.1.9`, `v0.1.10`) | `version_name` mempertahankan string versi tanpa `v` (`0.1.8-rc.1`, `0.1.10`), `version_code` selalu integer positif yang naik ketat secara monoton (`version_code(v0.1.10) > version_code(v0.1.9) > version_code(v0.1.8)`), dan kompatibel dengan `UpdateChecker.isNewerVersion()`. |
| **EC-03** | **Pengguna Membuka & Menutup Watch View Berulang Kali (atau Menekan Tombol Back Sistem saat Video Diputar / Setelah Gagal Stream)** | `#feurtok-watch-shell` dan elemen `<video>` dibersihkan tuntas, `#feurtok-yt-shell` kembali tampil dengan `overflow-y: auto` & `touch-action: pan-y`, dan posisi scroll `savedGridScrollTop` pulih tanpa scroll freeze. |
| **EC-04** | **Interaksi Slider Puzzle Verifikasi Muncul di Halaman Profile atau FYP** | Guard `touchmove`/`wheel` **HANYA** mengisolasi `#feurtok-yt-shell` dan `#feurtok-watch-shell` (bukan modal captcha/verify); `isAuthOrVerifyPresent()` menghentikan sweep layout & menyembunyikan shell agar pengguna bisa menggeser slider puzzle secara normal, lalu `onVerificationCompleted()` langsung mem-flush cookie saat modal tertutup. |
| **EC-05** | **Ad/Telemetry Bypass via Substring Spoofing & Regresi UA/Blur/WCAG** | Allowlist `isSecurityOrVerificationHost` tetap host-only, `buildDesktopUserAgent()` tetap bebas `"; wv"`/`"Android"`/`"Mobile"`, dan 0 `backdrop-filter` / `FLAG_BLUR_BEHIND` / pelanggaran WCAG AA. |
| **EC-06** | **Regresi Workflow CI/CD (`build.yml` & `release.yml`) & `proguard-rules.pro`** | Seluruh kontrak YAML, DAG `needs`, `permissions`, `concurrency`, serta keep-rule `@JavascriptInterface` pada `FeurTokJsBridge` tetap 100% valid sehingga `onVerificationCompleted()` tidak terhapus oleh R8/ProGuard pada build release. |

---

## 6. Risiko, Batasan Lingkungan & Mitigasi

1. **Batasan Kebijakan & Server Pihak Ketiga (TikTok Slider Puzzle / CAPTCHA):**
   - *Risiko:* TikTok dapat tetap menampilkan slider puzzle pada akses Profile berdasarkan reputasi IP, sesi baru/belum login, atau kebijakan anti-bot server TikTok sendiri.
   - *Mitigasi:* Transparan bahwa FeurTok **tidak mem-bypass CAPTCHA**; FeurTok meminimalkan pemicu ulang yang tidak perlu (flush cookie instan pasca-verifikasi, tidak reload ulang tab Profile yang sudah terbuka, menjaga allowlist host verifikasi) dan memastikan modal slider 100% fungsional untuk diselesaikan pengguna.
2. **Batasan Sandbox Eksekusi Lokal (Tanpa Android SDK/Gradle, Tanpa Perangkat Fisik, Tanpa `git push`/`gh`):**
   - *Risiko:* Lingkungan sandbox tidak memiliki Android SDK/Gradle (`./gradlew`), tidak dapat menjalankan uji gestur sentuh WebView pada perangkat Android fisik, serta memblokir remote `git push` dan CLI `gh` (`proj-44a26f0f`, `ep-e52004da`, `ep-9f722753`).
   - *Mitigasi:* Memvalidasi seluruh kontrak secara deterministik melalui **Static Contract Test Suite** (`python3 -m unittest discover -s tests -v`), melengkapi JVM unit test untuk GitHub Actions, serta menyertakan **Mandatory Physical-Device Gate #2 Smoke Matrix** dan panduan handoff manual (`git push`/PR/verifikasi APK fisik) secara eksplisit di `docs/qa/QA_REPORT_V018_SCROLL_VERIFY_VERSION_FIX.md` dan `docs/devops/DEPLOYMENT_LOG.md`.
3. **Risiko ProGuard/R8 Menghapus Method Bridge Baru (`onVerificationCompleted`):**
   - *Risiko:* Build release mengaktifkan `isMinifyEnabled = true`, sehingga method JS bridge baru berisiko terhapus jika tidak tercakup aturan ProGuard.
   - *Mitigasi:* `app/proguard-rules.pro` sudah memiliki `-keepclassmembers class com.feurtok.app.web.FeurTokJsBridge { @android.webkit.JavascriptInterface <methods>; }` dan akan diverifikasi secara eksplisit pada `EC-06`.

---

## 7. Komposisi Tim (`team_plan`)

| Role | Jumlah | Fokus Tugas |
|---|---:|---|
| `architect` | 1 | Memperbarui `ARCHITECTURE.md` (dan `docs/ARCHITECTURE.md`) dengan ADR v5.0: arsitektur 2-lapis Release Version Parity, Document-Start Scroll Isolation + Single-Active-Scroll-Container, Profile Verification Cookie Flush & Reload Guard, *Surface Compatibility Impact Matrix*, dan *Parallel File Ownership Matrix*. |
| `mobile` | 1 | Memperbarui `app/build.gradle.kts` (baseline `0.1.8`/`versionCode=9` + properti `-Pfeurtok.versionName`/`-Pfeurtok.versionCode`), menambahkan `onVerificationCompleted()` di `FeurWebView.kt`, menghubungkan flush cookie & pencegahan reload berulang tab Profile di `MainActivity.kt`, serta memperbarui `RequestFilterAndScriptTest.kt`. |
| `frontend` | 1 | Mengimplementasikan Document-Start `touchmove`/`wheel` isolation, penyembunyian `#feurtok-yt-shell` saat Watch View aktif, jeda poller latar belakang saat `state.watchVideo` aktif, `touch-action: pan-y` pada `.ft-player-box`/video, pemulihan compositor scroll di `closeWatchView()`, serta pelacakan `wasVerifyPresent` → `onVerificationCompleted()` di `TikTokScriptBuilder.kt`. |
| `devops` | 1 | Memperluas `.github/scripts/resolve_release.py` (`version_name` & `version_code` monoton), memperbarui `.github/workflows/release.yml` (passing `-Pfeurtok.versionName` & `-Pfeurtok.versionCode`), memperbarui `tests/test_devops_contracts.py`, dan memperbarui `docs/devops/DEPLOYMENT_LOG.md` dengan status sandbox + handoff manual Gate #2. |
| `qa-tester` | 1 | Memperbarui `tests/test_qa_contracts.py` untuk menguji v5.0 `AC-01..AC-07` dan `EC-01..EC-06` (menjaga 100% kontrak v1.0–v4.0 tetap hijau), menjalankan `python3 -m unittest discover -s tests -v`, dan menyusun `docs/qa/QA_REPORT_V018_SCROLL_VERIFY_VERSION_FIX.md` beserta **Physical-Device Gate #2 Smoke Matrix**. |
| `ui-ux` | 0 | Tidak diperlukan (tidak ada perubahan bahasa desain visual Pure Monochrome Dark). |
| `backend` | 0 | Tidak ada komponen backend. |
| `data-engineer` | 0 | Tidak ada komponen data pipeline. |
| `security-engineer` | 0 | Kontrak keamanan (host-only allowlist, zero secret leakage, ProGuard keep-rules) dicakup langsung oleh `architect`, `devops`, dan `qa-tester`. |

---

## 8. Backlog Teknis Terurut (Bebas Dependensi Sirkular)

1. **TASK-01 — Desain Arsitektur v5.0 & Parallel File Ownership Matrix (`architect`)**
   - *Depends on:* None
   - *Deliverable:* Pembaruan `ARCHITECTURE.md` dan `docs/ARCHITECTURE.md` berisi ADR-001..ADR-003 v5.0, *Surface Compatibility Impact Matrix*, dan *Parallel File Ownership Matrix*.
2. **TASK-02 — Android Version Parity, Bridge `onVerificationCompleted`, Profile Reload Guard & JVM Unit Tests (`mobile`)**
   - *Depends on:* TASK-01
   - *Deliverable:* Pembaruan `app/build.gradle.kts`, `FeurWebView.kt`, `MainActivity.kt`, dan `RequestFilterAndScriptTest.kt`.
3. **TASK-03 — WebView Scroll-Lock Fix (Watch View & FYP) & Verification Transition Hook (`frontend`)**
   - *Depends on:* TASK-01 (paralel dengan TASK-02 dan TASK-04 berkat pemisahan kepemilikan file)
   - *Deliverable:* Pembaruan `TikTokScriptBuilder.kt`.
4. **TASK-04 — CI/CD Release Version Injection & DevOps Contracts (`devops`)**
   - *Depends on:* TASK-01 (paralel dengan TASK-02 dan TASK-03)
   - *Deliverable:* Pembaruan `.github/scripts/resolve_release.py`, `.github/workflows/release.yml`, `tests/test_devops_contracts.py`, dan `docs/devops/DEPLOYMENT_LOG.md`.
5. **TASK-05 — QA Static Contract Suite v5.0, Verifikasi 100% Pass & Physical-Device Smoke Matrix (`qa-tester`)**
   - *Depends on:* TASK-02, TASK-03, TASK-04
   - *Deliverable:* Pembaruan `tests/test_qa_contracts.py`, eksekusi `python3 -m unittest discover -s tests -v` 100% PASS, dan `docs/qa/QA_REPORT_V018_SCROLL_VERIFY_VERSION_FIX.md`.
