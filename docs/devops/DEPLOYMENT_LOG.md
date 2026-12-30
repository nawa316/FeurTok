# Deployment & Release Readiness Log — FeurTok GitHub Actions Workflow Fix

**Proyek:** FeurTok (`proj-3a54c8a8`)  
**Tahap:** `DEPLOY_PROD` (Post-Gate #2 Verification & Handoff)  
**Role:** DevOps / SRE Engineer  
**Tanggal:** 2026-12-31  
**Baseline Versi Aplikasi (`app/build.gradle.kts`):** `versionName = "0.1.5"` (`versionCode = 6`)  
**Status Kesiapan:** `APPROVED_FOR_GITFLOW_AND_GITHUB_ACTIONS_ACTIVATION`  

---

## 1. Ringkasan Perubahan & Artefak CI/CD

Perbaikan error graf `needs` pada workflow rilis, pencegahan antrean *queued* pada workflow build, dan penguatan static contract tests telah selesai serta lolos verifikasi QA tanpa mengubah kode Android (`app/**`):

| Artefak | Perubahan / Peran |
|---|---|
| `.github/workflows/release.yml` | Menghapus job yatim `publish-release` (`needs: verify-and-build`), menyatukan `softprops/action-gh-release@v2` ke akhir job `release` (berjalan untuk tag `v*`, merge PR ke `main`/`master`, dan `workflow_dispatch`), mengubah `permissions` job `release` menjadi `contents: write` (dan `prepare` least-privilege `contents: read`, `pull-requests: read`), menambahkan `sha256sum -c` sebelum publikasi, menyertakan `release-notes.md` dalam upload artifact staging, serta menghapus duplikasi step `Run static contract tests` di job `release` (tetap berjalan sebagai gate tunggal di job `prepare`). |
| `.github/workflows/build.yml` | Menambahkan blok `concurrency` (`group: build-${{ github.workflow }}-${{ github.ref }}`, `cancel-in-progress: true`) agar run lama dibatalkan otomatis dan tidak menumpuk *queued*. |
| `tests/test_devops_contracts.py` | 14 static contract tests DevOps termasuk validasi graf `needs` antar job (DAG, anti-dangling job, anti-siklus, dan validasi ekspresi `needs.<job>.outputs`) untuk seluruh `.github/workflows/*.yml`, verifikasi 2-job `release.yml` + `contents: write` + bebas duplikasi static test, serta verifikasi `concurrency` pada `build.yml`. |
| `tests/test_qa_contracts.py` | 25 static contract tests QA (14 regresi v1.0 + 11 kontrak v2.0 `AC-01..AC-06` & negative tests `EC-01..EC-06` termasuk validator DAG `needs` dan paritas parser PyYAML/stdlib). |
| `docs/qa/QA_REPORT_RELEASE_WORKFLOW.md` | Laporan verifikasi QA (`0 Critical`, `0 Major`, `0 Minor`, status `APPROVED`). |
| `.github/release.yml`, `.github/scripts/resolve_release.py`, `.github/scripts/generate_changelog.py` | Konfigurasi release notes dan helper Python 3 stdlib tetap utuh dan tervalidasi regresi 100%. |

---

## 2. Status Eksekusi: `EXECUTED` vs `AUTOMATED_BY_GITFLOW` vs `MANUAL_HANDOFF_REQUIRED`

### 2.1 `EXECUTED` (Terverifikasi Aktual di Sandbox — `exit=0`)

| Langkah | Perintah / Bukti | Status | Hasil Aktual |
|---|---|---|---|
| Perbaikan `.github/workflows/release.yml` | Edit file & audit YAML | `EXECUTED` | 2-job bersih (`prepare` → `release`), `permissions: contents: write` di `release`, `softprops/action-gh-release@v2` terintegrasi di akhir `release`, 0 duplikasi `Run static contract tests`. |
| Perbaikan `.github/workflows/build.yml` | Edit file & audit YAML | `EXECUTED` | `concurrency` (`group: build-${{ github.workflow }}-${{ github.ref }}`, `cancel-in-progress: true`) aktif. |
| Static Contract Test Suite (DevOps + QA) | `python3 -m unittest discover -s tests -v` | `EXECUTED` (`exit=0`, `421ms`) | **39/39 PASS** (14 DevOps + 25 QA), mencakup validasi graf DAG `needs` semua `.github/workflows/*.yml`, negative tests `EC-01..EC-06`, dan regresi v1.0. |
| QA Sign-Off | `docs/qa/QA_REPORT_RELEASE_WORKFLOW.md` | `EXECUTED` | `APPROVED` (`0 Critical`, `0 Major`, `0 Minor`). |
| Human Approval Gate #2 | Persetujuan transisi ke `DEPLOY_PROD` | `EXECUTED` | Disetujui; siap diteruskan ke GitFlow otomatis (`orchestrator/gitflow.py`) dan aktivasi GitHub Actions di repositori remote. |
| Audit Batasan Scope (Non-Goals) | Inspeksi file workspace | `EXECUTED` | Tidak ada perubahan pada kode Android (`app/**`, `build.gradle.kts`, `UpdateChecker.kt`). |

### 2.2 `AUTOMATED_BY_GITFLOW` (Ditangani Otomatis Pasca *Final PM Sign-off*)

Sesuai kebijakan sandbox dan alur GitFlow proyek, operasi git berikut **tidak dijalankan secara manual di sandbox** dan akan ditangani otomatis oleh `orchestrator/gitflow.py` setelah *Final PM Sign-off*:
- Pembuatan branch rilis/fitur, `git commit` (`nawa316-bot`), `git push`, dan pembuatan Pull Request ke repositori remote.

### 2.3 `MANUAL_HANDOFF_REQUIRED` (Diperlukan di GitHub Remote Setelah *Human Approval Gate #2*)

Karena lingkungan sandbox lokal tidak menyediakan Android SDK/Gradle runtime (`./gradlew assembleRelease`) dan tidak memiliki akses eksekusi langsung ke GitHub Actions remote, langkah-langkah berikut wajib dijalankan oleh maintainer di repositori GitHub setelah PR di-review dan disetujui (*Gate #2*):

#### A. Konfigurasi Optional Signing Secrets (Jika Ingin APK Release Tertandatangani Keystore Produksi)
Buka **GitHub Repository → Settings → Secrets and variables → Actions → New repository secret**, lalu tambahkan:
1. `FEURTOK_KEYSTORE_BASE64`: hasil encode base64 file keystore Anda:
   ```bash
   base64 -w 0 feurtok-release.keystore
   ```
2. `FEURTOK_KEYSTORE_PASS`: password keystore.
3. `FEURTOK_KEY_ALIAS`: alias key (opsional, default: `feurtok`).
4. `FEURTOK_KEY_PASS`: password key (opsional, default mengikuti `FEURTOK_KEYSTORE_PASS`).

> **Catatan:** Jika `FEURTOK_KEYSTORE_BASE64` tidak diisi, pipeline tetap berjalan aman menggunakan fallback debug signing dan mencantumkan status `Debug-signed fallback (no release keystore configured)` di changelog rilis.

#### B. Verifikasi Live Rilis Otomatis via Merge Pull Request
1. Merge Pull Request ke branch `main` (atau `master`).
2. Buka tab **Actions → Release FeurTok APK** dan pastikan urutan step berikut hijau:
   - `Run static contract tests` (`python3 -m unittest discover -s tests -v`)
   - `Run Android unit tests` (`./gradlew testDebugUnitTest --stacktrace`)
   - `Build release APK` (`./gradlew assembleRelease`)
   - `Prepare release artifacts` (`FeurTok-<tag>.apk` & `FeurTok-<tag>.apk.sha256`)
   - `Generate structured changelog` (`release-notes.md`)
   - `Create and push release tag`
   - `Publish GitHub Release`
3. Pastikan di tab **Releases** muncul tag SemVer baru (mis. `v0.1.5` untuk rilis pertama, atau `v0.1.6` jika `v0.1.5` sudah ada) lengkap dengan highlight PR, daftar perubahan per kategori, APK, dan file `.sha256`.

#### C. Verifikasi Live Rilis via Tag Push (`v*`) (Opsional / Rilis Minor-Major)
```bash
git checkout main
git pull origin main
git tag -a v0.2.0 -m "Release v0.2.0"
git push origin v0.2.0
```

#### D. Verifikasi Live Manual Dispatch (`workflow_dispatch`) (Opsional / Prerelease)
1. Buka tab **Actions → Release FeurTok APK → Run workflow**.
2. Isi `tag` (mis. `v0.2.0-rc.1`) dan centang `prerelease: true`, lalu klik **Run workflow**.

---

## 3. Verifikasi Health Check Pasca-Rilis

Setelah GitHub Release terbit, verifikasi integritas artefak dan kompatibilitas in-app `UpdateChecker.kt`:

```bash
# 1. Verifikasi endpoint latest release yang dikonsumsi UpdateChecker.kt
curl -fsSL "https://api.github.com/repos/<owner>/FeurTok/releases/latest" | jq '{tag_name, name, prerelease, assets: [.assets[].name]}'

# 2. Verifikasi integritas checksum SHA-256 APK yang diunduh
sha256sum -c FeurTok-<tag>.apk.sha256
```

Kriteria sehat (Healthy):
- `tag_name` berformat `vX.Y.Z` dan lebih baru dari `versionName` sebelumnya.
- Daftar `assets` berisi `FeurTok-<tag>.apk` dan `FeurTok-<tag>.apk.sha256`.
- `sha256sum -c` mengembalikan `OK`.

---

## 4. Prosedur Rollback (Jika Terjadi Degradasi Rilis)

Jika APK pada tag `<bad_tag>` (mis. `v0.1.6`) mengalami crash atau regresi setelah publikasi:

1. **Tarik GitHub Release & Hapus Tag Bermasalah** (agar `releases/latest` otomatis kembali menunjuk ke rilis stabil sebelumnya dan `UpdateChecker.kt` berhenti menawarkan versi bermasalah):
   ```bash
   # Menggunakan GitHub CLI (atau hapus langsung via UI GitHub Releases)
   gh release delete <bad_tag> --yes
   git push origin ":refs/tags/<bad_tag>"
   git tag -d <bad_tag>
   ```
2. **Revert Commit PR Bermasalah di `main`** (membuat PR revert baru agar audit trail tetap bersih):
   ```bash
   git checkout main
   git pull origin main
   git checkout -b revert/rollback-<bad_tag>
   git revert <merge_commit_sha> -m 1
   git push -u origin revert/rollback-<bad_tag>
   ```
3. Setelah PR revert di-merge, workflow **Release FeurTok APK** akan otomatis membangun dan mempublikasikan rilis patch perbaikan berikutnya secara aman.
