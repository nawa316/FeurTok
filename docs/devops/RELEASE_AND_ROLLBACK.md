# FeurTok Release, Verification & Rollback Runbook

Dokumen ini menjadi panduan DevOps/SRE untuk verifikasi build, staging smoke test, *Human Approval Gate #2*, dan prosedur rollback rilis APK FeurTok.

---

## 1. CI/CD Pipeline Architecture

### Continuous Integration (`.github/workflows/build.yml`)
Berjalan otomatis pada setiap `push` dan `pull_request` ke `main`/`master` dengan izin minimal (`contents: read`) dan `concurrency` (`group: build-${{ github.workflow }}-${{ github.ref }}`, `cancel-in-progress: true`) agar run lama dibatalkan otomatis dan tidak menumpuk *queued*:
1. **Static Contract Tests:** `python3 -m unittest discover -s tests -v` (memverifikasi kontrak DevOps/QA termasuk graf `needs` DAG semua workflow).
2. **JVM Unit Tests:** `./gradlew testDebugUnitTest --stacktrace`.
3. **Android Lint:** `./gradlew lintDebug --stacktrace`.
4. **Debug APK Build:** `./gradlew assembleDebug -Pfeurtok.repo=${{ github.repository }} --stacktrace`.
5. **Artifact Upload:** Mengunggah `FeurTok-debug-apk` dan laporan Android Lint untuk inspeksi/staging smoke test.

### Release Pipeline (`.github/workflows/release.yml`)
Berjalan untuk trigger `push` tag `v*`, merge Pull Request ke `main`/`master`, dan `workflow_dispatch`, dengan `concurrency` (`group: release-feurtok`, `cancel-in-progress: false`) dan arsitektur 2-job (`prepare` → `release`):
1. **`prepare` (`contents: read`, `pull-requests: read`):** Checkout full history (`fetch-depth: 0`), menjalankan static contract tests (`python3 -m unittest discover -s tests -v`) satu kali sebagai gate awal, lalu menjalankan `.github/scripts/resolve_release.py` untuk memverifikasi konteks rilis (merged PR / tag `v*` / dispatch) dan menentukan tag SemVer `vX.Y.Z`.
2. **`release` (`needs: prepare`, `if: needs.prepare.outputs.should_release == 'true'`, `contents: write`):** Menjalankan `./gradlew testDebugUnitTest`, decode keystore opsional, `./gradlew assembleRelease`, membersihkan `release.keystore` (`if: always()`), menghasilkan & memverifikasi checksum `sha256sum -c`, menyusun `release-notes.md` via `.github/scripts/generate_changelog.py`, membuat & push tag SemVer (bila `create_tag == 'true'`), mengunggah staging artifact (`FeurTok-*.apk`, `.sha256`, `release-notes.md`), lalu mempublikasikan GitHub Release melalui `softprops/action-gh-release@v2`.

---

## 2. Secrets & Security Hygiene
- Seluruh kredensial signing (`FEURTOK_KEYSTORE_BASE64`, `FEURTOK_KEYSTORE_PASS`, `FEURTOK_KEY_ALIAS`, `FEURTOK_KEY_PASS`) wajib disimpan di GitHub Actions Secrets, tidak pernah di-commit ke repository.
- `.gitignore` memblokir `*.keystore`, `*.jks`, dan `/local.properties`.
- `AndroidManifest.xml` menegakkan `android:usesCleartextTraffic="false"` dan `android:allowBackup="false"`.

---

## 3. Staging Smoke Test Checklist (Pra-Gate #2)
Unduh `FeurTok-debug-apk` atau `FeurTok-release-artifacts` dari GitHub Actions dan uji di perangkat Android (disarankan API 26–30 dan API 31–35):
- [ ] **FYP & Following Video List (Desktop Chrome UA):** Buka tab **FYP** (`/foryou`) dan **Following** (`/following`), pastikan daftar video YouTube-style grid termuat penuh dengan paginasi eksplisit tanpa halaman kosong.
- [ ] **Search Single Bottom Navbar & Responsiveness:** Buka tab **Search** (`/search`), pastikan hanya tampil **1 bottom navbar** (milik FeurTok, tanpa double navbar TikTok), sidebar kiri desktop tersembunyi, kotak pencarian responsif, dan hasil pencarian video/akun tampil rapi serta dapat dibuka.
- [ ] **Profile Logged-In Video Grid & Single Navbar:** Login dan buka tab **Profile** (`/@username`), pastikan header profil (follower, bio) **dan** grid video 3 kolom di bawahnya tampil lengkap, tanpa sidebar kiri desktop, tanpa scroll horizontal, dan tanpa double bottom navbar.
- [ ] **Pure Monochrome Dark (Lightweight & 60fps):** Verifikasi latar `#000000` solid, permukaan `#121212`/`#1C1C1C`/`#1E1E1E` tanpa efek blur/frosted glass, kontras WCAG AA, dan scrolling FYP/SettingsDialog lancar 60fps tanpa lag di API 26–35.
- [ ] **TikTok Profile Verification Hygiene:** Pastikan cookie sesi tersimpan (`CookieManager.flush()`) dan apabila modal verifikasi puzzle muncul tetap tampil berwarna penuh, tidak terpotong, serta slider putar berfungsi normal.
- [ ] **FYP Scroll Stability & Anti-Doomscroll Integrity:** Buka dan tutup >= 5 video di FYP berturut-turut (termasuk tombol Back Android & "Back to grid"), pastikan posisi scroll terjaga, serta pemblokiran Live/Shop/Ads (`ads.tiktok.com`, `mon-va.tiktokv.com`) dan Unlock Timer berfungsi normal.

---

## 4. Prosedur Deployment (Gate #2)
1. Pastikan seluruh check pada Pull Request berstatus **hijau** (`Build & Test FeurTok`).
2. Setelah *Human Approval Gate #2* disetujui, merge Pull Request ke branch utama (`main`/`master`) untuk memicu rilis otomatis via `Release FeurTok APK` (`prepare` → `release`), atau buat dan push tag rilis (contoh: `git tag -a v0.2.0 -m "Release v0.2.0" && git push origin v0.2.0`), atau jalankan `workflow_dispatch`.
3. Pastikan job `prepare` dan `release` hijau serta GitHub Release memuat `FeurTok-<tag>.apk`, `FeurTok-<tag>.apk.sha256`, dan `release-notes.md`.

---

## 5. Prosedur Rollback
Jika ditemukan regresi kritis pasca-rilis:
1. **Rollback Kode di Branch Utama:**
   ```bash
   git revert <commit_sha_bermasalah>
   git push origin main
   ```
2. **Tandai Rilis Bermasalah & Pulihkan Rilis Sebelumnya:**
   - Pada GitHub Releases, tandai rilis bermasalah sebagai *Pre-release* atau tarik/hapus asset APK yang terdampak.
   - Arahkan pengguna kembali ke tag stabil sebelumnya (`v0.1.5`) atau rilis hotfix baru setelah revert (`v0.1.7`) melalui pipeline CI/CD penuh + *Gate #2*.
3. **Verifikasi Integritas APK Rollback:**
   ```bash
   sha256sum -c FeurTok-<stable_version>.apk.sha256
   ```
