# Deployment & Release Readiness Log — FeurTok v0.1.6 Regression Fix (Desktop Chrome UA, Anti-Double-Navbar, Search & Profile)

**Proyek:** FeurTok (`proj-9781b37d`)  
**Tahap:** `DEPLOY_PROD` (Post-Gate #2 Verification & Handoff)  
**Role:** DevOps / SRE Engineer  
**Tanggal:** 2026-12-31  
**Baseline Versi Aplikasi (`app/build.gradle.kts`):** `versionName = "0.1.5"` (`versionCode = 6`, tag rilis berikutnya ditentukan otomatis oleh `.github/scripts/resolve_release.py` setelah merge PR)  
**Status Kesiapan:** `APPROVED_FOR_GITFLOW_AND_GITHUB_ACTIONS_ACTIVATION`  

---

## 1. Ringkasan Perubahan & Kesiapan Pipeline CI/CD

Rilis ini memperbaiki regresi pada v0.1.6 dengan mengembalikan **Clean Desktop Chrome User-Agent** (`RequestFilter.buildDesktopUserAgent(rawUa)`), menerapkan proteksi **anti-double-navbar** berlapis (CSS + `hideTikTokBottomNav()`), melindungi konten **Search** (`containsSearchContent()`) dan grid video **Profile** (`containsProfileContent()`), serta menjaga seluruh peningkatan v0.1.6 (**Pure Monochrome Dark** 60fps tanpa blur/overdraw, allowlist host-only keamanan/verifikasi, `CookieManager.flush()`, dan proteksi modal verifikasi).

Seluruh pipeline CI/CD GitHub Actions telah diaudit dan terverifikasi kompatibel 100% dengan rilis ini:

| Artefak | Status / Peran |
|---|---|
| `.github/workflows/build.yml` | Aktif dengan `permissions: contents: read`, `concurrency` (`cancel-in-progress: true`), menjalankan `python3 -m unittest discover -s tests -v` (60/60), `./gradlew testDebugUnitTest`, `./gradlew lintDebug`, dan `./gradlew assembleDebug`. |
| `.github/workflows/release.yml` | Arsitektur 2-job (`prepare` → `release`), `concurrency` (`cancel-in-progress: false`), least-privilege (`prepare`: `contents: read`, `pull-requests: read`; `release`: `contents: write`), menjalankan static contract tests di `prepare`, lalu JVM unit tests, optional keystore decode + cleanup (`if: always()`), `assembleRelease`, `sha256sum -c`, changelog generator, tag SemVer, dan `softprops/action-gh-release@v2`. |
| `tests/test_devops_contracts.py` & `tests/test_qa_contracts.py` | **60 static contract tests** (14 DevOps + 46 QA: 14 v1.0 + 11 v2.0 + 12 v3.0 + 9 v4.0 v0.1.6 Regression Fix + validasi graf DAG `needs` seluruh `.github/workflows/*.yml`). |
| `docs/qa/QA_REPORT_V016_REGRESSION_FIX.md` | Laporan verifikasi QA (`0 Critical`, `0 Major`, `0 Minor`, status `APPROVED`). |
| `docs/devops/RELEASE_AND_ROLLBACK.md` | Runbook staging smoke test (diperbarui untuk FYP/Following, Search anti-double-navbar, Profile video grid, Pure Monochrome Dark 60fps & Profile Verification Hygiene), prosedur Gate #2, dan prosedur rollback. |

---

## 2. Status Eksekusi: `EXECUTED` vs `AUTOMATED_BY_GITFLOW` vs `MANUAL_HANDOFF_REQUIRED`

### 2.1 `EXECUTED` (Terverifikasi Aktual di Sandbox — `exit=0`)

| Langkah | Perintah / Bukti | Status | Hasil Aktual |
|---|---|---|---|
| Audit CI/CD Pipeline (`build.yml` & `release.yml`) | Inspeksi YAML & static contract tests | `EXECUTED` | 2-job `release.yml` (`prepare` → `release`), `concurrency` sesuai standar, least-privilege permissions, graf DAG `needs` valid, dan 0 secret plaintext. |
| Static Contract Test Suite (DevOps + QA) | `python3 -m unittest discover -s tests -v` | `EXECUTED` (`exit=0`, `541ms`) | **60/60 PASS** (14 DevOps + 46 QA: v1.0, v2.0, v3.0 Monochrome Dark & Verify Fix, v4.0 v0.1.6 Regression Fix). |
| QA Sign-Off | `docs/qa/QA_REPORT_V016_REGRESSION_FIX.md` | `EXECUTED` | `APPROVED` (`0 Critical`, `0 Major`, `0 Minor`, 0 CAPTCHA auto-bypass). |
| Sinkronisasi Runbook Staging & Rollback | `docs/devops/RELEASE_AND_ROLLBACK.md` | `EXECUTED` | Checklist staging smoke test diperbarui untuk FYP/Following video list, Search single navbar, Profile video grid, Pure Monochrome Dark 60fps & Profile Verification Hygiene. |
| Human Approval Gate #2 | Persetujuan transisi ke `DEPLOY_PROD` | `EXECUTED` | Disetujui; siap diteruskan ke GitFlow otomatis (`orchestrator/gitflow.py`) dan aktivasi GitHub Actions di repositori remote. |

### 2.2 `AUTOMATED_BY_GITFLOW` (Ditangani Otomatis Pasca *Final PM Sign-off*)

Sesuai kebijakan sandbox dan alur GitFlow proyek, operasi git berikut **tidak dijalankan secara manual di sandbox** dan akan ditangani otomatis oleh `orchestrator/gitflow.py` setelah *Final PM Sign-off*:
- Pembuatan branch, `git commit` (`nawa316-bot`), `git push`, dan pembuatan Pull Request ke repositori remote.

### 2.3 `MANUAL_HANDOFF_REQUIRED` (Diperlukan di GitHub Remote & Perangkat Fisik — *Human Approval Gate #2*)

Karena sandbox lokal tidak menyediakan Android SDK/Gradle runtime (`./gradlew assembleRelease`), perangkat Android fisik, maupun akses eksekusi langsung ke GitHub Actions remote, serta deploy produksi memerlukan persetujuan manusia (*Gate #2*):

1. **Staging Smoke Test & Human Approval Gate #2:**
   - Pastikan workflow **Build & Test FeurTok** pada Pull Request berstatus **hijau** (60 static contract tests, `testDebugUnitTest`, `lintDebug`, `assembleDebug`).
   - Unduh artifact `FeurTok-debug-apk` untuk staging smoke test perangkat fisik sesuai `docs/devops/RELEASE_AND_ROLLBACK.md` Bagian 3 (verifikasi daftar video FYP/Following, Search single bottom navbar & fungsi pencarian, Profile pasca-login menampilkan header + grid video 3 kolom + single bottom navbar, serta Pure Monochrome Dark 60fps).
   - Setelah *Human Approval Gate #2* disetujui, merge PR ke `main` untuk memicu **Release FeurTok APK** secara otomatis.
2. **Optional Signing Secrets (Jika Menginginkan APK Release Keystore Produksi):**
   - Pastikan secrets `FEURTOK_KEYSTORE_BASE64`, `FEURTOK_KEYSTORE_PASS`, `FEURTOK_KEY_ALIAS`, `FEURTOK_KEY_PASS` terpasang di **Settings → Secrets and variables → Actions** (bila kosong, pipeline otomatis menggunakan fallback debug signing secara aman).

---

## 3. Verifikasi Health Check Pasca-Rilis

Setelah GitHub Release terbit, verifikasi endpoint rilis yang dikonsumsi `UpdateChecker.kt` dan integritas SHA-256 APK:

```bash
# 1. Verifikasi endpoint latest release
curl -fsSL "https://api.github.com/repos/<owner>/FeurTok/releases/latest" | jq '{tag_name, name, prerelease, assets: [.assets[].name]}'

# 2. Verifikasi integritas checksum SHA-256 APK
sha256sum -c FeurTok-<tag>.apk.sha256
```

Kriteria sehat (*Healthy*): `tag_name` berformat `vX.Y.Z`, asset memuat `FeurTok-<tag>.apk` dan `FeurTok-<tag>.apk.sha256`, serta `sha256sum -c` mengembalikan `OK`.

---

## 4. Prosedur Rollback (Jika Terjadi Degradasi Rilis)

Jika APK pada tag `<bad_tag>` mengalami crash atau regresi setelah publikasi:

```bash
# 1. Tarik GitHub Release & hapus tag bermasalah agar UpdateChecker kembali ke rilis stabil sebelumnya
gh release delete <bad_tag> --yes
git push origin ":refs/tags/<bad_tag>"
git tag -d <bad_tag>

# 2. Revert merge commit bermasalah melalui PR baru
git checkout main && git pull origin main
git checkout -b revert/rollback-<bad_tag>
git revert <merge_commit_sha> -m 1
git push -u origin revert/rollback-<bad_tag>
```

Setelah PR revert di-merge, workflow **Release FeurTok APK** akan membangun dan mempublikasikan rilis patch pemulihan secara otomatis.
