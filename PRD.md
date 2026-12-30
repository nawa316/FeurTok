# Product Requirements Document (PRD): GitHub Actions Tag & PR-Merge APK Release Workflow

**Proyek:** FeurTok (`proj-3afe50ff`)  
**Versi Dokumen:** 1.0  
**Author:** Project Manager (PM)  
**Status:** Ready for Architecture & Human Approval Gate #1  

---

## 1. Ringkasan Eksekutif & Konteks

Repositori **FeurTok** saat ini sudah memiliki dua workflow dasar:
- `.github/workflows/build.yml` — menjalankan unit test (`./gradlew testDebugUnitTest`) dan build debug APK pada `push` dan `pull_request` ke `main`/`master`.
- `.github/workflows/release.yml` — hanya berjalan pada `push` tag `v*` dan `workflow_dispatch`, menggunakan shallow checkout default (`fetch-depth: 1`), serta hanya mengandalkan `generate_release_notes: true` tanpa kategorisasi changelog, tanpa ringkasan artefak/checksum di body rilis, dan **belum mendukung trigger otomatis saat Pull Request di-merge**.

Selain itu, aplikasi Android FeurTok memiliki `UpdateChecker.kt` yang memeriksa `https://api.github.com/repos/<owner>/<repo>/releases/latest`, membandingkan `tag_name` berformat SemVer (`vX.Y.Z`) terhadap `BuildConfig.VERSION_NAME` (`app/build.gradle.kts`, saat ini `0.1.5`), dan menampilkan `body` (changelog) rilis di dalam dialog in-app update.

**Tujuan:** Menghadirkan pipeline GitHub Actions release yang andal, aman, dan otomatis sehingga:
1. Push tag SemVer (`v*`) memicu build Release APK, perhitungan SHA-256, pembuatan changelog lengkap, dan publikasi GitHub Release.
2. **Merge Pull Request** ke branch utama (`main`/`master`) secara otomatis memicu proses rilis APK lengkap dengan penentuan tag SemVer deterministik dan changelog terstruktur.

---

## 2. Scope & Non-Goals

### In-Scope
1. Pembaruan/penambahan workflow GitHub Actions di `.github/workflows/release.yml` (dan workflow pendukung/reusable bila diperlukan sesuai keputusan Architect).
2. Konfigurasi kategorisasi release notes di `.github/release.yml` serta mekanisme pembuatan changelog lengkap (mencakup PR/commit sejak tag sebelumnya, kategori perubahan, dan metadata artefak APK + SHA-256).
3. Mekanisme resolusi versi & auto-tagging SemVer (`vX.Y.Z`) saat PR di-merge agar sinkron dengan `app/build.gradle.kts` dan kompatibel dengan `UpdateChecker.kt`.
4. Integrasi static contract test suite (Python `unittest`) pada `.github/workflows/build.yml` dan `.github/workflows/release.yml` (mengikuti *episodic memory* `ep-7a939c2e`).
5. Pembaruan dokumentasi penggunaan & konfigurasi secrets/release di `README.md`.

### Non-Goals
1. Perubahan logika fitur aplikasi Android (`app/src/main/java/**`, UI, WebView, atau `UpdateChecker.kt`).
2. Publikasi ke Google Play Store atau F-Droid.
3. Pembuatan/penyimpanan file keystore produksi di dalam repositori (tetap dikelola user melalui GitHub Repository Secrets).

---

## 3. User Stories & Functional Requirements

### User Stories
- **US-01 (Maintainer — Tag Release):** Sebagai maintainer, saya ingin mendorong tag git seperti `v0.2.0` agar GitHub Actions otomatis menjalankan unit test, membangun Release APK + file SHA-256, menyusun changelog lengkap, dan mempublikasikan GitHub Release.
- **US-02 (Maintainer — PR Merge Release):** Sebagai maintainer, saya ingin setiap Pull Request yang di-merge ke `main`/`master` otomatis memicu build Release APK dan mempublikasikan GitHub Release lengkap dengan changelog tanpa langkah tagging manual yang rawan lupa.
- **US-03 (End User — In-App Update & Verifikasi):** Sebagai pengguna FeurTok, saya ingin melihat changelog yang jelas dan terstruktur di halaman GitHub Release maupun dialog in-app `UpdateChecker.kt`, serta mengunduh APK beserta checksum SHA-256.

### Functional Requirements
- **FR-01 — Tag-Based Release Trigger:** Workflow harus terpicu oleh `push` tag dengan pola `v*` (mis. `v0.1.6`, `v1.0.0`, `v1.0.0-rc.1`).
- **FR-02 — Merged Pull Request Release Trigger:** Ketika PR di-merge ke branch utama (`main` atau `master`), workflow otomatis:
  - Memverifikasi bahwa event berasal dari PR yang benar-benar di-merge (bukan sekadar closed/unmerged).
  - Menentukan tag SemVer target (`vX.Y.Z`) berdasarkan `versionName` di `app/build.gradle.kts` dan tag git yang sudah ada.
  - Membuat & mendorong tag rilis secara aman, lalu langsung menjalankan build APK & publikasi GitHub Release dalam alur yang tidak terblokir oleh limitasi `GITHUB_TOKEN` (yang tidak mentrigger workflow sekunder pada tag push).
- **FR-03 — Manual Dispatch Support:** Mempertahankan `workflow_dispatch` dengan input opsional (mis. custom tag / flag prerelease) untuk kebutuhan rilis darurat atau uji manual.
- **FR-04 — Complete Structured Changelog:** Setiap rilis harus menghasilkan changelog lengkap yang memuat:
  - Ringkasan perubahan terstruktur per kategori (menggunakan `.github/release.yml` dan/atau generator changelog dari riwayat commit/PR sejak tag sebelumnya dengan `fetch-depth: 0`).
  - Daftar commit/PR yang masuk dalam rilis tersebut (beserta referensi PR jika dipicu dari merge PR).
  - Informasi artefak (nama file `FeurTok-<tag>.apk`, nilai checksum `SHA-256`, dan keterangan status signing).
- **FR-05 — Build, Test & Artifact Integrity:** Sebelum merilis APK, pipeline wajib menjalankan:
  1. Static contract tests (Python `unittest`).
  2. Unit tests Android (`./gradlew testDebugUnitTest --stacktrace`).
  3. Build Release APK (`./gradlew assembleRelease -Pfeurtok.repo=${{ github.repository }} --stacktrace`) dengan dukungan optional signing keystore via GitHub Secrets (`FEURTOK_KEYSTORE_BASE64`, `FEURTOK_KEYSTORE_PASS`, `FEURTOK_KEY_ALIAS`, `FEURTOK_KEY_PASS`).
  4. Pengemasan artefak `FeurTok-<tag>.apk` dan `FeurTok-<tag>.apk.sha256` yang dilampirkan ke GitHub Release.
- **FR-06 — Concurrency & Security Hardening:**
  - Menggunakan `permissions` minimal yang eksplisit (`contents: write`, `pull-requests: read`).
  - Menggunakan `concurrency` group pada pipeline rilis dengan `cancel-in-progress: false` agar dua PR yang di-merge berdekatan tidak saling menimpa tag/rilis.
  - Tidak mengekspos secrets ke kode PR yang belum di-merge.

---

## 4. Acceptance Criteria (AC)

| ID | Kriteria Penerimaan (Objektif & Terukur) | Metode Verifikasi |
|---|---|---|
| **AC-01** | `.github/workflows/release.yml` valid secara sintaks YAML dan memiliki trigger `push.tags: ['v*']`, mekanisme trigger saat PR di-merge ke `main`/`master`, serta `workflow_dispatch`. | Static contract test (PyYAML/parser) |
| **AC-02** | Checkout pada workflow rilis menggunakan `fetch-depth: 0` (full history & tags) agar deteksi tag sebelumnya dan generasi changelog berbasis git log akurat. | Static contract test |
| **AC-03** | Konfigurasi `.github/release.yml` tersedia dengan kategori perubahan yang jelas (mis. Features, Bug Fixes, CI/Maintenance, Other Changes) dan workflow menghasilkan body changelog lengkap (termasuk daftar perubahan + informasi checksum SHA-256). | Static contract test + simulasi script changelog |
| **AC-04** | Logika penentuan tag pada PR merge selalu menghasilkan format SemVer `v<major>.<minor>.<patch>` yang valid menurut `UpdateChecker.kt`, serta mengotomatisasi kenaikan patch jika tag `v<versionName>` sudah ada di git. | Unit/contract test pada logika resolusi versi |
| **AC-05** | Pipeline menjalankan static contract tests dan `./gradlew testDebugUnitTest` sebelum `./gradlew assembleRelease`, menghasilkan `FeurTok-<tag>.apk` dan `FeurTok-<tag>.apk.sha256`, serta melampirkannya pada publikasi GitHub Release. | Static contract test |
| **AC-06** | `permissions` eksplisit (`contents: write`) dan `concurrency` (`cancel-in-progress: false`) terkonfigurasi; `README.md` terdokumentasi dengan alur rilis tag, PR merge, dan daftar secrets opsional. | Static contract test + review dokumen |

---

## 5. Skenario Negatif & Edge Cases (EC)

| ID | Skenario Negatif / Edge Case | Perilaku yang Diharapkan (Terukur) |
|---|---|---|
| **EC-01** | **PR Ditutup Tanpa Di-Merge (`merged == false`)** | Workflow rilis TIDAK menjalankan pembuatan tag, build release APK, maupun publikasi GitHub Release (diblokir oleh guard kondisi yang eksplisit). |
| **EC-02** | **Duplicate Tag saat PR Di-Merge** (`versionName` di `app/build.gradle.kts` sudah memiliki tag `v0.1.5` di git) | Alih-alih gagal dengan error `tag already exists`, resolver otomatis menghitung tag patch berikutnya (`v0.1.6` atau lebih tinggi dari tag SemVer terbaru) sehingga rilis tetap sukses dan terdeteksi lebih baru oleh `UpdateChecker.kt`. |
| **EC-03** | **Rilis Pertama (Belum Ada Tag Sebelumnya di Repo)** | Generator changelog menangani kondisi tanpa previous tag dengan aman (tidak gagal pada `git describe` / `git rev-list`), dan tetap menghasilkan daftar commit/PR yang valid. |
| **EC-04** | **Keystore Secrets Tidak Diisi** (`FEURTOK_KEYSTORE_BASE64` kosong) | Step decode keystore dilewati tanpa error; Gradle tetap membangun APK menggunakan fallback debug signing (sesuai `app/build.gradle.kts`), dan catatan rilis tetap terbentuk tanpa membocorkan nilai secret. |
| **EC-05** | **Pencegahan Double-Release / Infinite Loop & Keamanan Fork PR** | Push tag otomatis oleh workflow tidak memicu rilis ganda/loop tak berujung; event trigger tidak mengeksekusi kode untrusted dari PR yang belum di-merge dengan akses secrets; dan workflow tetap memperhatikan perilaku token pada PR dari fork vs same-repo. |

---

## 6. Risiko, Batasan Lingkungan & Mitigasi

1. **Batasan Sandbox Eksekusi Lokal (Android SDK/Gradle & GitHub Remote):**
   - *Risiko:* Lingkungan sandbox tidak menyediakan Android SDK/Gradle runtime untuk menjalankan `./gradlew assembleRelease` secara lokal, serta memblokir remote `git push` dan eksekusi live GitHub Actions / CLI `gh`.
   - *Mitigasi:* Mengadopsi pola teruji (*episodic memory* `ep-7a939c2e`) berupa **Static Contract Test Suite (Python `unittest`)** di direktori `tests/` yang memvalidasi struktur YAML workflow, logika shell/script versioning & changelog (termasuk simulasi skenario EC-01..EC-05), serta keamanan konfigurasi. Handoff manual ke user akan mencantumkan langkah eksplisit untuk `git push`, uji PR merge, dan verifikasi tab **GitHub Actions** di repositori remote.
2. **Limitasi `GITHUB_TOKEN` pada Chained Tag Push:**
   - *Risiko:* Di GitHub Actions, tag yang dibuat dan di-push menggunakan `GITHUB_TOKEN` tidak akan mentrigger workflow lain yang mendengarkan `on: push: tags`.
   - *Mitigasi:* Architect merancang alur terpadu (mis. reusable workflow `workflow_call` atau job berantai dalam `release.yml`) sehingga setelah tag dibuat pada PR merge, job build & publish release langsung dieksekusi dalam run yang sama.
3. **Akses Secrets & Write Token pada Merged Fork PR:**
   - *Risiko:* Event `pull_request: types: [closed]` pada PR dari fork tidak memiliki `contents: write` maupun akses secrets (`FEURTOK_KEYSTORE_BASE64`).
   - *Mitigasi:* Architect mengevaluasi dan memilih mekanisme trigger yang aman dan konsisten (mis. `push` ke `main`/`master` dengan deteksi commit merge PR, atau `pull_request: [closed]` + dokumentasi eksplisit batasan fork PR) tanpa mengorbankan keamanan secrets.
4. **Kompatibilitas SemVer dengan `UpdateChecker.kt`:**
   - *Risiko:* Format tag non-SemVer (mis. `release-2026-12-31`) menyebabkan `UpdateChecker.parseSemver()` gagal membandingkan versi dengan `BuildConfig.VERSION_NAME`.
   - *Mitigasi:* Semua tag otomatis wajib mengikuti pola `v<major>.<minor>.<patch>` dan diverifikasi oleh contract test.

---

## 7. Komposisi Tim (`team_plan`)

Karena scope proyek ini murni **CI/CD & GitHub Actions Release Automation** (tanpa perubahan UI/UX, backend server, frontend web, data pipeline, maupun kode fitur aplikasi Android), komposisi tim ditetapkan secara ramping dan fokus:

| Role | Jumlah | Fokus Tugas |
|---|---:|---|
| `architect` | 1 | Merancang arsitektur workflow (`ARCHITECTURE.md`), strategi trigger PR-merge vs tag `v*`, resolusi versi/tag SemVer, desain generator changelog & `.github/release.yml`, serta kontrak pengujian statis. |
| `devops` | 1 | Mengimplementasikan `.github/workflows/release.yml`, `.github/release.yml`, script pendukung versioning/changelog, update `.github/workflows/build.yml` & `README.md`, serta static contract tests DevOps. |
| `qa-tester` | 1 | Menulis & menjalankan static contract tests (`tests/`) untuk seluruh AC-01..AC-06 dan EC-01..EC-05, memverifikasi hasil simulasi changelog/versioning, dan menerbitkan QA Report. |
| `ui-ux` | 0 | Tidak diperlukan (tidak ada perubahan antarmuka). |
| `backend` | 0 | Tidak diperlukan (tidak ada backend API). |
| `frontend` | 0 | Tidak diperlukan (tidak ada web frontend). |
| `data-engineer` | 0 | Tidak diperlukan (tidak ada pipeline data). |
| `mobile` | 0 | Tidak diperlukan (tidak ada modifikasi kode Kotlin/Android app). |

---

## 8. Backlog Teknis Terurut (Bebas Dependensi Sirkular)

1. **TASK-01 — Arsitektur Release Workflow & Kontrak (`architect`)**  
   - *Depends on:* None  
   - *Deliverable:* `ARCHITECTURE.md` berisi diagram alur trigger (Tag `v*`, PR Merge, `workflow_dispatch`), keputusan penanganan `GITHUB_TOKEN` & fork PR, spesifikasi algoritma resolusi versi SemVer, format changelog, dan daftar kontrak QA.
2. **TASK-02 — Implementasi Workflow, Changelog Config & Dokumentasi (`devops`)**  
   - *Depends on:* TASK-01  
   - *Deliverable:* `.github/workflows/release.yml`, `.github/release.yml`, script helper (jika ditentukan di arsitektur), pembaruan `.github/workflows/build.yml` (step static contract test), pembaruan `README.md`, dan `tests/test_devops_contracts.py`.
3. **TASK-03 — Verifikasi QA & Static Contract Testing (`qa-tester`)**  
   - *Depends on:* TASK-02  
   - *Deliverable:* `tests/test_qa_contracts.py` yang menguji seluruh AC-01..AC-06 & EC-01..EC-05, eksekusi `python3 -m unittest discover -s tests -v` (100% PASS), serta `docs/qa/QA_REPORT_RELEASE_WORKFLOW.md`.
4. **TASK-04 — Validasi Kesiapan Release & Handoff Manual (`devops`)**  
   - *Depends on:* TASK-03  
   - *Deliverable:* `docs/devops/DEPLOYMENT_LOG.md` berisi hasil verifikasi akhir dan panduan handoff manual untuk push ke GitHub, konfigurasi Secrets opsional, serta pengujian tag & PR merge di repositori remote.
