# FeurTok Release, Verification & Rollback Runbook

Dokumen ini menjadi panduan DevOps/SRE untuk verifikasi build, staging smoke test, *Human Approval Gate #2*, dan prosedur rollback rilis APK FeurTok.

---

## 1. CI/CD Pipeline Architecture

### Continuous Integration (`.github/workflows/build.yml`)
Berjalan otomatis pada setiap `push` dan `pull_request` ke `main`/`master` dengan izin minimal (`contents: read`):
1. **Static Contract Tests:** `python3 -m unittest discover -s tests -v` (memverifikasi kontrak QA AC-01..AC-09, EC-01..EC-05, dan kontrak DevOps/Security).
2. **JVM Unit Tests:** `./gradlew testDebugUnitTest --stacktrace`.
3. **Android Lint:** `./gradlew lintDebug --stacktrace`.
4. **Debug APK Build:** `./gradlew assembleDebug -Pfeurtok.repo=${{ github.repository }} --stacktrace`.
5. **Artifact Upload:** Mengunggah `FeurTok-debug-apk` dan laporan Android Lint untuk inspeksi/staging smoke test.

### Release Pipeline (`.github/workflows/release.yml`)
Terdiri dari 2 job terpisah untuk menegakkan **Human Approval Gate #2**:
1. **`verify-and-build` (`contents: read`):** Menjalankan contract tests, unit tests, Android Lint, build release APK (`isMinifyEnabled = true`, `isShrinkResources = true`), membersihkan `release.keystore` (`if: always()`), menghasilkan checksum `sha256sum`, dan mengunggah artifact staging.
2. **`publish-release` (`environment: production`, `contents: write`):** Membutuhkan persetujuan manual manusia (*Gate #2*) di GitHub Environment `production`, memverifikasi integritas artifact via `sha256sum -c FeurTok-*.apk.sha256`, lalu mempublikasikan GitHub Release.

---

## 2. Secrets & Security Hygiene
- Seluruh kredensial signing (`FEURTOK_KEYSTORE_BASE64`, `FEURTOK_KEYSTORE_PASS`, `FEURTOK_KEY_ALIAS`, `FEURTOK_KEY_PASS`) wajib disimpan di GitHub Actions Secrets, tidak pernah di-commit ke repository.
- `.gitignore` memblokir `*.keystore`, `*.jks`, dan `/local.properties`.
- `AndroidManifest.xml` menegakkan `android:usesCleartextTraffic="false"` dan `android:allowBackup="false"`.

---

## 3. Staging Smoke Test Checklist (Pra-Gate #2)
Unduh `FeurTok-debug-apk` atau `FeurTok-release-artifacts` dari GitHub Actions dan uji di perangkat Android (disarankan API 26–30 dan API 31–35):
- [ ] **US-1 Profile Full-Width:** Buka `/@username`, pastikan sidebar kiri desktop TikTok tidak terlihat dan grid 3 kolom tampil penuh tanpa scroll horizontal.
- [ ] **US-2 FYP Scroll Stability:** Buka dan tutup >= 5 video di FYP berturut-turut (termasuk tombol Back Android & "Back to grid"), pastikan scroll vertikal FYP tetap lancar dan posisi scroll terjaga.
- [ ] **US-3 Liquid Glass Dark Mode:** Verifikasi permukaan frosted glass, border tipis bercahaya, shadow lembut, keterbacaan teks dark mode, dan tidak ada crash pada Android API 26–30 maupun API 31+.
- [ ] **Anti-Doomscroll Integrity:** Pastikan paginasi FYP, pemblokiran Live/Shop/Ads, dan Unlock Timer berfungsi normal.

---

## 4. Prosedur Deployment (Gate #2)
1. Pastikan seluruh check pada Pull Request berstatus **hijau** (`Build & Test FeurTok`).
2. Merge Pull Request ke branch utama setelah review.
3. Buat dan push tag rilis (contoh: `git tag v0.1.6 && git push origin v0.1.6`) atau jalankan `workflow_dispatch`.
4. Setelah job `verify-and-build` hijau dan Staging Smoke Test lulus, reviewer menyetujui **Human Approval Gate #2** pada GitHub Environment `production` untuk mempublikasikan rilis.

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
