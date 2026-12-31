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
2. **`release` (`needs: prepare`, `if: needs.prepare.outputs.should_release == 'true'`, `contents: write`):** Menjalankan `./gradlew testDebugUnitTest`, decode keystore opsional, `./gradlew assembleRelease` dengan override versi `-Pfeurtok.versionName="${TAG#v}"` & `-Pfeurtok.versionCode="${GITHUB_RUN_NUMBER}"`, membersihkan `release.keystore` (`if: always()`), memverifikasi paritas `output-metadata.json` (`versionName == ${TAG#v}`), menghasilkan & memverifikasi checksum `sha256sum -c`, menyusun `release-notes.md` via `.github/scripts/generate_changelog.py`, membuat & push tag SemVer (bila `create_tag == 'true'`), mengunggah staging artifact (`FeurTok-*.apk`, `.sha256`, `release-notes.md`), lalu mempublikasikan GitHub Release melalui `softprops/action-gh-release@v2`.

---

## 2. Secrets & Security Hygiene
- Seluruh kredensial signing (`FEURTOK_KEYSTORE_BASE64`, `FEURTOK_KEYSTORE_PASS`, `FEURTOK_KEY_ALIAS`, `FEURTOK_KEY_PASS`) wajib disimpan di GitHub Actions Secrets, tidak pernah di-commit ke repository.
- `.gitignore` memblokir `*.keystore`, `*.jks`, dan `/local.properties`.
- `AndroidManifest.xml` menegakkan `android:usesCleartextTraffic="false"` dan `android:allowBackup="false"`.

---

## 3. Staging Smoke Test Checklist (Pra-Gate #2 — Matriks SM-01..SM-08)
Unduh `FeurTok-debug-apk` atau `FeurTok-release-artifacts` dari GitHub Actions dan uji di perangkat Android (disarankan API 26–30 dan API 31–35):
- [ ] **SM-01 — Paritas Versi APK Release (R8/ProGuard):** Instal `FeurTok-v0.1.8.apk` dari GitHub Release, buka **Settings → Privacy and updates**, pastikan versi tampil persis **`0.1.8`** (bukan `0.1.5`) dan `UpdateChecker` tidak memicu notifikasi update palsu.
- [ ] **SM-02 — Watch View Scroll & Video Touch Passthrough:** Buka video dari tab **FYP**, lakukan gestur gulir vertikal mulai dari area atas `<video>` menuju daftar **Rekomendasi Selanjutnya**; pastikan gulir mulus tanpa freeze.
- [ ] **SM-03 — Kembali ke FYP (Back Sistem & Tombol UI — 5x Siklus):** Buka dan tutup >= 5 video di FYP berturut-turut (Back Android & tombol UI), pastikan `#feurtok-watch-shell` tertutup tuntas, posisi scroll terjaga, dan FYP tidak pernah terkunci.
- [ ] **SM-04 — Profile Slider Puzzle Isolation & Cookie Persistence:** Buka tab **Profile** (`/@username`); jika modal verifikasi slider puzzle muncul, pastikan tampil berwarna penuh, tidak terpotong/terhalang, geser manual mulus, dan cookie ter-flush (`CookieManager.flush()`) pasca-verifikasi tanpa loop reload.
- [ ] **SM-05 — Profile Tab Anti-Redundant Reload:** Saat sudah berada di `/@username`, ketuk ulang tab **Profile** 3 kali; pastikan WebView tidak melakukan full page reload berulang.
- [ ] **SM-06 — R8/ProGuard JS Bridge Integrity (Release APK):** Pada **Release APK** (`isMinifyEnabled = true`), pastikan `FeurTokBridge.onVerificationCompleted()`, `onWatchModeChanged()`, dan `onPageBatchSizeChanged()` berjalan normal tanpa `TypeError`.
- [ ] **SM-07 — Regresi 4 Permukaan (Desktop Chrome UA & Pure Monochrome Dark):** Verifikasi **FYP** & **Following** (grid terpaginasi penuh), **Search** (1 bottom navbar, tanpa sidebar desktop, hasil responsif), dan **Profile** (header + grid video 3 kolom + 1 bottom navbar), dengan tema `#000000` solid tanpa blur, 60fps, serta pemblokiran Live/Shop/Ads dan Unlock Timer normal.
- [ ] **SM-08 — Android 13–15 Runtime Hygiene & Orientasi:** Rotasi landscape ↔ portrait di Watch View & FYP tanpa crash atau scroll-lock.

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
   - Pada GitHub Releases, tandai rilis bermasalah sebagai *Pre-release* atau tarik/hapus release & tag bermasalah (`gh release delete <bad_tag> --yes && git push origin :refs/tags/<bad_tag>`).
   - Arahkan pengguna kembali ke tag stabil sebelumnya atau rilis hotfix baru (mis. `v0.1.9`) setelah PR revert di-merge melalui pipeline CI/CD penuh + *Gate #2*.
3. **Verifikasi Integritas APK Rollback:**
   ```bash
   sha256sum -c FeurTok-<stable_version>.apk.sha256
   ```
