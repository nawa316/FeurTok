# Code Review Report v0.1.7 — 3 Issues Found

## Issue 1: Version Mismatch (GitHub 0.1.7 vs App 0.1.5)
**Root cause:** `.github/workflows/release.yml` step `Build release APK` hanya menjalankan `./gradlew assembleRelease -Pfeurtok.repo=${{ github.repository }}` tanpa meneruskan `-Pfeurtok.versionName` dan `-Pfeurtok.versionCode` dari tag. Dengan demikian APK selalu menggunakan default di `app/build.gradle.kts` (saat ini 0.1.8, tetapi pada rilis sebelumnya bisa jadi 0.1.5).

**Fix:** Ubah step build menjadi:
```yaml
- name: Build release APK
  env:
    TAG: ${{ needs.prepare.outputs.tag }}
  run: |
    VERSION_NAME="${TAG#v}"
    VERSION_CODE="${GITHUB_RUN_NUMBER}"
    ./gradlew assembleRelease \
      -Pfeurtok.repo=${{ github.repository }} \
      -Pfeurtok.versionName="$VERSION_NAME" \
      -Pfeurtok.versionCode="$VERSION_CODE" \
      --stacktrace
```
**Catatan:** Pastikan `versionCode` monoton naik; gunakan `GITHUB_RUN_NUMBER` atau nilai counter khusus.

## Issue 2: Slider Puzzle Muncul Saat Akses Profile
**Dugaan:** Global `touchmove`/`wheel` handler pada `installScrollIsolation` (TikTokScriptBuilder) menggunakan `target.closest('#feurtok-yt-shell, #feurtok-watch-shell')` lalu `e.stopImmediatePropagation()`. Jika modal captcha TikTok dirender di dalam salah satu shell tersebut (atau selector `closest` tidak akurat), gerakan sentuh pada slider puzzle akan terhenti dan tidak dapat diselesaikan.

**Rekomendasi:** Perluas pengecualian eksplisit untuk elemen captcha/verifikasi sebelum `stopImmediatePropagation`:
```js
function installScrollIsolation() {
  const isolateShellScroll = function(e) {
    try {
      const target = e && e.target;
      if (!target || typeof target.closest !== 'function') return;
      // Jangan pernah menyentuh captcha/verifikasi TikTok
      if (target.closest('[data-e2e="captcha"], .verify-modal, #captcha_container, [class*="captcha"]')) {
        return;
      }
      if (target.closest('#feurtok-yt-shell, #feurtok-watch-shell')) {
        e.stopImmediatePropagation();
      }
    } catch (_) {}
  };
  window.addEventListener('touchmove', isolateShellScroll, { capture: true, passive: true });
  window.addEventListener('wheel', isolateShellScroll, { capture: true, passive: true });
}
```

## Issue 3: Watch/Video & FYP Scroll Freeze
**Dugaan:** `closeWatchView()` di `TikTokScriptBuilder` menyembunyikan `#feurtok-yt-shell` dengan `display:none` dan `pointer-events:none`, kemudian memulihkan dengan `display:block` dan `ensureShellScrollable`. Namun ada kemungkinan properti `pointer-events` atau `touch-action` tidak kembali normal karena race condition atau error JS sebelum restore selesai.

**Rekomendasi:**
- Pindahkan seluruh logika pemulihan ke dalam blok `try...finally` dan pastikan selalu memanggil `ensureShellScrollable(ytShell)` atau mengembalikan inline style secara eksplisit.
- Hindari `stopImmediatePropagation()` pada event `wheel` untuk shell yang sama; gunakan passive listener non-blocking.
- Tambahkan logging JS bridge (`console.log` yang diteruskan ke logcat) untuk memantau state `activeContainer` dan properti DOM saat freeze terjadi.

## Verifikasi
- Setelah patch, jalankan static contract tests: `python3 -m unittest discover -s tests -v`.
- Lakukan uji fisik: buka profile → selesaikan captcha (jika muncul) → buka video → scroll watch → back → scroll FYP. Pastikan tidak ada freeze.

**Status:** Menunggu implementasi dan validasi QA.