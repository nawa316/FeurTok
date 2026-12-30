# Deployment & Release Readiness Log — FeurTok GitHub Actions Release Workflow

**Proyek:** FeurTok (`proj-3afe50ff`)  
**Tahap:** `DEPLOY_PROD` (Post-Gate #2 Verification & Handoff)  
**Role:** DevOps / SRE Engineer  
**Tanggal:** 2026-12-31  
**Baseline Versi Aplikasi (`app/build.gradle.kts`):** `versionName = "0.1.5"` (`versionCode = 6`)  
**Status Kesiapan:** `APPROVED_FOR_GITFLOW_AND_GITHUB_ACTIONS_ACTIVATION`  

---

## 1. Ringkasan Artefak Release Pipeline

Seluruh artefak CI/CD, script helper, dokumentasi, dan contract tests telah disiapkan sesuai [PRD.md](../../PRD.md) dan [ARCHITECTURE.md](../../ARCHITECTURE.md):

| Artefak | Peran |
|---|---|
| `.github/workflows/release.yml` | Pipeline rilis 2-job (`prepare` → `release`) untuk trigger `push` tag `v*`, merge PR ke `main`/`master`, dan `workflow_dispatch`. |
| `.github/workflows/build.yml` | Pipeline CI utama yang menjalankan static contract tests sebelum `./gradlew testDebugUnitTest` dan `assembleDebug`. |
| `.github/release.yml` | Konfigurasi kategorisasi GitHub Release Notes (`Features`, `Bug Fixes`, `CI/CD & Maintenance`, `Documentation`, `Other Changes`) & eksklusi bot/label. |
| `.github/scripts/resolve_release.py` | Resolver deterministik (Python 3 stdlib) untuk verifikasi merged PR, SemVer `vX.Y.Z` (kompatibel `UpdateChecker.kt`), auto-bump patch saat duplicate tag, dan guard anti-double-release. |
| `.github/scripts/generate_changelog.py` | Generator Markdown changelog terstruktur (PR highlight dalam 400 karakter pertama, kategorisasi commit, metadata APK + SHA-256 + status signing, dan tautan compare). |
| `tests/test_devops_contracts.py` | 11 static contract tests DevOps (`AC-01..AC-06`, `EC-01..EC-05`). |
| `tests/test_qa_contracts.py` | 14 static contract tests QA (`AC-01..AC-06`, `EC-01..EC-05`, kompatibilitas `UpdateChecker.kt`). |
| `docs/qa/QA_REPORT_RELEASE_WORKFLOW.md` | Laporan verifikasi QA (`0 Critical`, `0 Major`, `0 Minor`, status `APPROVED`). |
| `README.md` | Dokumentasi alur rilis tag, merge PR, `workflow_dispatch`, dan daftar optional signing secrets. |

---

## 2. Status Eksekusi: `EXECUTED` vs `AUTOMATED_BY_GITFLOW` vs `MANUAL_HANDOFF_REQUIRED`

### 2.1 `EXECUTED` (Terverifikasi Aktual di Sandbox — `exit=0`)

| Langkah | Perintah / Bukti | Status | Hasil Aktual |
|---|---|---|---|
| Static Contract Test Suite (DevOps + QA) | `python3 -m unittest discover -s tests -v` | `EXECUTED` (`exit=0`, `288ms`) | **25/25 PASS** (11 DevOps + 14 QA), mencakup seluruh `AC-01..AC-06` dan `EC-01..EC-05`. |
| Human Approval Gate #2 | Persetujuan transisi ke `DEPLOY_PROD` | `EXECUTED` | Disetujui; siap diteruskan ke GitFlow otomatis (`orchestrator/gitflow.py`) dan aktivasi GitHub Actions di repositori remote. |
| Audit Keamanan & Concurrency Workflow | Inspeksi `.github/workflows/release.yml` & `.github/workflows/build.yml` | `EXECUTED` | `permissions` eksplisit (`contents: write`, `pull-requests: read`), `concurrency` (`group: release-feurtok`, `cancel-in-progress: false`), tanpa `pull_request_target`, tanpa PAT loop, dan guard keystore opsional tanpa mencetak nilai secret. |
| Verifikasi Kompatibilitas `UpdateChecker.kt` | Simulasi di `tests/test_qa_contracts.py` | `EXECUTED` (`exit=0`) | Format tag `vX.Y.Z` terdeteksi lebih baru oleh `parseSemver`/`isNewerVersion`, dan highlight PR berada pada 400 karakter pertama `release-notes.md`. |
| Audit Batasan Scope (Non-Goals) | Inspeksi file workspace | `EXECUTED` | Tidak ada modifikasi pada `app/**`, `build.gradle.kts`, maupun `UpdateChecker.kt`. |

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
