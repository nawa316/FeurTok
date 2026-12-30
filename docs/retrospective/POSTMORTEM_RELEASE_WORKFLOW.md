# Post-Mortem & Retrospective Report: FeurTok GitHub Actions Release Workflow

**Proyek:** FeurTok (`proj-3afe50ff`)  
**Tanggal:** 2026-12-31  
**Author:** Knowledge Curator (Meta-Learner)  
**Referensi GitFlow:** Commit `592b69a` | Branch `feat/feurtok-3afe50ff` | PR [#2](https://github.com/nawa316/FeurTok/pull/2)  
**Dokumen Terkait:** [PRD.md](../../PRD.md), [ARCHITECTURE.md](../../ARCHITECTURE.md), [QA_REPORT_RELEASE_WORKFLOW.md](../qa/QA_REPORT_RELEASE_WORKFLOW.md), [DEPLOYMENT_LOG.md](../devops/DEPLOYMENT_LOG.md)

---

## 1. Ringkasan Eksekutif & Metrik Proyek

Pipeline rilis otomatis berbasis GitHub Actions untuk repositori Android **FeurTok** (mendukung trigger push tag SemVer `v*`, merge Pull Request ke `main`/`master`, dan `workflow_dispatch` lengkap dengan build Release APK, SHA-256, dan changelog terstruktur) selesai dikerjakan dalam 1 siklus penuh tanpa regresi dan tanpa *QA rejection*.

| Metrik | Nilai Aktual | Bukti Objektif |
|---|---|---|
| **Total Task Diselesaikan** | 4 / 4 (`TASK-01` .. `TASK-04`) | `PRD.md` §8, `DEPLOYMENT_LOG.md` |
| **Komposisi Tim Aktual** | 3 role aktif (`architect`, `devops`, `qa-tester`) | `PRD.md` §7 (right-sized, 0 role tidak relevan) |
| **Bug Report (`Critical` / `Major` / `Minor`)** | `0` / `0` / `0` | `docs/qa/QA_REPORT_RELEASE_WORKFLOW.md` §5 |
| **`qa_reject_rate`** | `0%` (First-Pass Approval) | `docs/qa/QA_REPORT_RELEASE_WORKFLOW.md` §1 |
| **`avg_retry_per_task`** | `0.0` | `Retry count: 0` |
| **Cakupan AC & Edge Cases** | `6/6` AC (`AC-01..AC-06`) & `5/5` EC (`EC-01..EC-05`) | `tests/test_devops_contracts.py` (11), `tests/test_qa_contracts.py` (14) |
| **Hasil Verifikasi Sandbox** | **25/25 PASS** (`exit=0`, `286ms`) | `python3 -m unittest discover -s tests -v` |
| **GitFlow Delivery** | Commit `592b69a`, PR #2 | `feat/feurtok-3afe50ff` → `https://github.com/nawa316/FeurTok/pull/2` |

---

## 2. Apa yang Berjalan Sangat Baik (Wins)

1. **Desain Trigger Merged-PR yang Aman & Bebas Loop (`ADR-001`):**
   - Menghindari jebakan `pull_request: [closed]` (yang kehilangan `contents: write` dan secrets pada fork PR) serta risiko keamanan `pull_request_target`, dengan memakai `push.branches: [main, master]` + verifikasi REST API `/commits/{sha}/pulls` (retry 3x) dan eksekusi 2-job (`prepare` → `release`) dalam satu workflow run.
   - Menghindari limitasi `GITHUB_TOKEN` pada chained tag push sekaligus menjamin tidak ada infinite loop atau orphan tag (tag baru dibuat setelah unit test & `assembleRelease` lulus).
2. **Kontrak Downstream Consumer Sejak Tahap Desain (`ADR-002` & `ADR-003`):**
   - Architect dan QA menginspeksi `app/src/main/java/com/feurtok/app/update/UpdateChecker.kt` sebelum implementasi. Hasilnya, format tag `vX.Y.Z` kompatibel 100% dengan `parseSemver`/`isNewerVersion`, dan highlight Merged PR ditempatkan di bagian paling atas `release-notes.md` agar terbaca dalam jendela `take(400)` dialog in-app update.
3. **Zero-Dependency Python Helper Scripts + Static Contract Test Suite (Berulang >= 3 Proyek):**
   - `.github/scripts/resolve_release.py` dan `.github/scripts/generate_changelog.py` ditulis dengan *pure functions* berbasis Python 3 standard library sehingga bisa di-import dan diuji langsung oleh 25 test cases (`tests/test_devops_contracts.py` + `tests/test_qa_contracts.py`) dalam `<300ms` walau sandbox tidak memiliki Android SDK/Gradle atau akses GitHub Actions live.
4. **Pemisahan Status Handoff yang Transparan:**
   - `DEPLOYMENT_LOG.md` memisahkan secara eksplisit antara `EXECUTED` (terverifikasi lokal), `AUTOMATED_BY_GITFLOW`, dan `MANUAL_HANDOFF_REQUIRED` (setup secrets keystore & live verification di GitHub Actions), disertai prosedur health check dan rollback.

---

## 3. Analisis Akar Masalah (5 Whys Ringkas) & Risiko Residual

Tidak ada insiden `Critical` maupun `Major` selama eksekusi proyek ini. Namun terdapat **2 temuan risiko residual** yang perlu dicatat untuk pencegahan di proyek mendatang:

### Temuan R-01: Potensi Sinkronisasi `BuildConfig.VERSION_NAME` vs Tag Auto-Bump (`EC-02`)
- **Gejala Potensial:** Saat PR di-merge tanpa menaikkan `versionName` di `app/build.gradle.kts` (`0.1.5`) sementara tag `v0.1.5` sudah ada, `resolve_release.py` menaikkan tag rilis menjadi `v0.1.6` agar tidak gagal `tag already exists`. Namun `BuildConfig.VERSION_NAME` di dalam APK tetap `0.1.5`.
- **Akar Masalah:** `app/build.gradle.kts` dikunci sebagai *Non-Goal* pada `PRD.md` §2, sehingga CI sengaja tidak mengubah file Gradle (`ADR-002`).
- **Tahap Pencegahan:** Tahap **Planning/Architecture** pada proyek berikutnya yang mengizinkan modifikasi `app/build.gradle.kts` sebaiknya menerima `-Pfeurtok.versionName` / `-Pfeurtok.versionCode` dari Gradle property saat `assembleRelease` sehingga versi internal APK selalu sinkron 1:1 dengan tag rilis tanpa perlu auto-commit ke `main`.

### Temuan R-02: Eksekusi Ganda Static Contract Tests di Dua Job (`release.yml`)
- **Gejala:** Step `Run static contract tests` (`python3 -m unittest discover -s tests -v`) dijalankan di job `prepare` (baris 50) dan dijalankan ulang di job `release` (baris 80).
- **Akar Masalah:** Defense-in-depth saat menyusun kedua job secara independen. Dampaknya sangat kecil (~0.3 detik), namun pada proyek dengan test suite lebih besar sebaiknya dijalankan sekali di job `prepare` (karena `release` sudah `needs: prepare`).

---

## 4. Klasifikasi Pelajaran & Usulan Pembaruan `team-brain/`

| Kategori | Ringkasan Pelajaran | Bukti Objektif | Tindak Lanjut |
|---|---|---|---|
| **Playbook / Role Update** *(Pola >= 3x)* | **Static Contract Test Suite (Python 3 stdlib `unittest`) + Pure-Function Helper Scripts** sebagai standar wajib untuk proyek CI/CD / mobile / infrastruktur ketika toolchain native (Android SDK/Gradle/Docker/GitHub Actions) tidak tersedia di sandbox. | `ep-7ed12665` (15/15 PASS), `ep-7a939c2e` (18/18 PASS), `proj-3afe50ff` / commit `592b69a` (25/25 PASS dalam `286ms`). | Ajukan PR promosi SOP ke `team-brain/playbooks/static-contract-testing.md` (menunggu approval Architect/User). |
| **Template / Playbook Update** | **GitHub Actions Merged-PR + Tag Release Pattern** (`push.branches` + `/commits/{sha}/pulls` retry + 2-job `prepare`→`release` + `concurrency: cancel-in-progress: false` + build/test sebelum `git tag && push`). | `.github/workflows/release.yml`, `.github/scripts/resolve_release.py`, `ARCHITECTURE.md` ADR-001/004, commit `592b69a`. | Ajukan PR reusable workflow template ke `team-brain/templates/github-release-workflow.md`. |
| **Episodic Only** | **Downstream Consumer Contract Check (`UpdateChecker.kt`)**: memverifikasi parser SemVer dan batas pratinjau `take(400)` karakter sebelum merancang format tag & changelog. | `ARCHITECTURE.md` ADR-002/003, `tests/test_qa_contracts.py` (`test_ac03_changelog_categorization_and_update_checker_400_char_window`), commit `592b69a`. | Simpan ke `episodic_memories` & bagikan sebagai aturan evolusi role (`architect`, `devops`, `qa-tester`). |
