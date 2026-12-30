# QA Verification Report: FeurTok GitHub Actions Release Workflow

**Proyek:** FeurTok (`proj-3afe50ff`)  
**Tahap:** QA Verification (`TASK-03`)  
**Author:** QA Tester / Quality Engineer  
**Tanggal:** 2026-12-31  
**Referensi:** [PRD.md](../../PRD.md), [ARCHITECTURE.md](../../ARCHITECTURE.md)  

---

## 1. Ringkasan Eksekutif & Status Release Sign-Off

| Metrik | Hasil |
|---|---|
| **Cakupan Acceptance Criteria** | 6 / 6 (`AC-01` .. `AC-06`) terverifikasi penuh |
| **Cakupan Edge Cases / Negatif** | 5 / 5 (`EC-01` .. `EC-05`) terverifikasi penuh |
| **Static Contract Test Suite** | `tests/test_devops_contracts.py` (11 test) + `tests/test_qa_contracts.py` (14 test) = **25 test cases** |
| **Bug Critical / Major / Minor** | **0 Critical, 0 Major, 0 Minor** |
| **Rekomendasi Sign-Off** | **APPROVED** (setelah verifikasi `python3 -m unittest discover -s tests -v` lulus 100% di sandbox) |

---

## 2. Batasan Lingkungan & Strategi Pengujian

Sesuai kondisi sandbox eksekusi lokal (tanpa Android SDK/Gradle runtime dan tanpa akses remote GitHub Actions/`git push`), strategi pengujian menerapkan **Static Contract Test Suite** berbasis Python 3 standard library (`unittest`) mengikuti *episodic memory* `ep-7a939c2e`:
1. Validasi sintaks & struktur YAML (`.github/workflows/release.yml`, `.github/workflows/build.yml`, `.github/release.yml`) dengan PyYAML bila tersedia dan fallback structural checks yang ketat.
2. Pengujian langsung (import & simulasi) fungsi murni di `.github/scripts/resolve_release.py` dan `.github/scripts/generate_changelog.py` mencakup seluruh cabang logika trigger, SemVer, PR merge, dan edge case.
3. Simulasi kompatibilitas terhadap `app/src/main/java/com/feurtok/app/update/UpdateChecker.kt` (`parseSemver`, `isNewerVersion`, dan jendela pratinjau `take(400)`).
4. Integrasi `python3 -m unittest discover -s tests -v` sebagai gerbang pertama pada kedua workflow CI (`build.yml` dan `release.yml`).

---

## 3. Matriks Traceability Pengujian (AC-01..AC-06 & EC-01..EC-05)

| ID | Kriteria / Skenario | Artefak Target | Test Case QA (`tests/test_qa_contracts.py`) | Status |
|---|---|---|---|---|
| **AC-01** | YAML valid, trigger `push.tags: ['v*']`, `push.branches: [main, master]`, `workflow_dispatch` (`tag`, `prerelease`), arsitektur 2-job `prepare` -> `release` | `.github/workflows/release.yml` | `test_ac01_workflow_syntax_triggers_and_jobs` | PASS |
| **AC-02** | Seluruh step `actions/checkout@v4` di `release.yml` memakai `fetch-depth: 0` | `.github/workflows/release.yml` | `test_ac02_every_checkout_uses_fetch_depth_zero` | PASS |
| **AC-03** | `.github/release.yml` memuat kategori & exclude; `generate_changelog.py` mengkategorikan commit, menampilkan highlight PR di 400 karakter pertama (`UpdateChecker.kt`), menyertakan APK, `.sha256`, SHA-256 hash, signing status, dan link compare | `.github/release.yml`, `.github/scripts/generate_changelog.py`, `UpdateChecker.kt` | `test_ac03_release_config_categories_and_exclusions`, `test_ac03_changelog_categorization_and_update_checker_400_char_window`, `test_ac03_read_sha256_digest_and_end_to_end_temp_file_render` | PASS |
| **AC-04** | Resolusi tag SemVer `vX.Y.Z` valid & lebih baru bagi `UpdateChecker.kt`; mendukung tag push, PR merge, dan `workflow_dispatch`; menolak tag non-SemVer | `.github/scripts/resolve_release.py`, `app/build.gradle.kts`, `UpdateChecker.kt` | `test_ac04_semver_resolution_and_update_checker_compatibility`, `test_ac04_tag_push_and_workflow_dispatch_resolution`, `test_ac04_github_output_writer_sanitization` | PASS |
| **AC-05** | `build.yml` & `release.yml` menjalankan `unittest` sebelum `./gradlew testDebugUnitTest`; urutan `release.yml`: `unittest` -> `testDebugUnitTest` -> keystore -> `assembleRelease` -> `sha256sum` -> `generate_changelog.py` -> `git tag/push` -> `softprops/action-gh-release@v2` | `.github/workflows/build.yml`, `.github/workflows/release.yml` | `test_ac05_ci_and_release_step_ordering_and_artifacts` | PASS |
| **AC-06** | `permissions` (`contents: write`, `pull-requests: read`), `concurrency` (`cancel-in-progress: false`), dan dokumentasi lengkap di `README.md` | `.github/workflows/release.yml`, `README.md` | `test_ac06_permissions_concurrency_and_readme_documentation` | PASS |
| **EC-01** | PR ditutup tanpa merge (`merged: false`, `merged_at: null`), PR ke branch lain, direct commit non-PR, dan event tidak didukung -> `should_release == False` | `.github/scripts/resolve_release.py` | `test_ec01_unmerged_pr_wrong_branch_and_direct_push_blocked` | PASS |
| **EC-02** | Duplicate tag (`v0.1.5` sudah ada) & tag repositori lebih tinggi (`v0.1.9`) -> auto-bump patch (`v0.1.6` / `v0.1.10`) tanpa gagal `tag already exists` | `.github/scripts/resolve_release.py` | `test_ec02_duplicate_tag_and_ahead_tags_auto_increment_patch` | PASS |
| **EC-03** | Rilis pertama tanpa tag sebelumnya (`existing_tags=[]`, `previous_tag=None`) & daftar commit kosong -> tidak crash dan tanpa broken `/compare/` link | `.github/scripts/resolve_release.py`, `.github/scripts/generate_changelog.py` | `test_ec03_first_release_and_empty_commits_handled_safely` | PASS |
| **EC-04** | Keystore secrets kosong -> guard `if [ -n "$FEURTOK_KEYSTORE_BASE64" ]` aktif, fallback debug signing, tanpa mencetak nilai secret | `.github/workflows/release.yml` | `test_ec04_keystore_fallback_and_no_secret_leakage` | PASS |
| **EC-05** | Commit `HEAD` sudah bertag -> skip release; tidak ada `pull_request_target`; menggunakan `secrets.GITHUB_TOKEN` (bebas infinite loop & aman untuk fork PR setelah merge) | `.github/workflows/release.yml`, `.github/workflows/build.yml`, `.github/scripts/resolve_release.py` | `test_ec05_no_double_release_and_fork_pr_security` | PASS |

---

## 4. Audit Keamanan & Batasan Scope

- **Least Privilege:** `release.yml` menetapkan `permissions` eksplisit hanya `contents: write` dan `pull-requests: read`.
- **Anti-Injection & Fork PR Safety:** Tidak menggunakan `pull_request_target`; seluruh eksekusi release pada PR berjalan setelah kode di-merge ke `main`/`master`.
- **Anti-Secret Leakage:** `FEURTOK_KEYSTORE_PASS`, `FEURTOK_KEY_PASS`, dan `FEURTOK_KEY_ALIAS` tidak pernah dicetak ke log/stdout; `FEURTOK_KEYSTORE_BASE64` hanya didekode ke file sementara jika tidak kosong.
- **Anti-Race Condition:** `concurrency: { group: release-feurtok, cancel-in-progress: false }` memastikan rilis berdekatan antre secara sekuensial.
- **Non-Goals Terjaga:** Tidak ada perubahan pada `app/**`, `build.gradle.kts`, maupun `UpdateChecker.kt`.

---

## 5. Daftar Bug

Tidak ditemukan bug (`0 Critical`, `0 Major`, `0 Minor`).

---

## 6. Checklist Verifikasi Live (Handoff ke Maintainer di GitHub)

Karena eksekusi Gradle/Android SDK dan GitHub Actions live tidak tersedia di sandbox lokal, verifikasi akhir berikut direkomendasikan setelah `git push` ke GitHub:
1. **Verifikasi PR Merge Release:** Buat PR kecil ke `main`, merge PR tersebut, lalu pastikan workflow **Release FeurTok APK** membuat tag SemVer baru (`v0.1.5` atau `v0.1.6`), melampirkan `FeurTok-<tag>.apk` + `FeurTok-<tag>.apk.sha256`, dan menampilkan highlight PR + changelog lengkap di tab **Releases**.
2. **Verifikasi Tag Push Release:** Jalankan `git tag -a v0.2.0 -m "Release v0.2.0" && git push origin v0.2.0` dan pastikan rilis `v0.2.0` terbit tanpa duplikasi.
3. **Verifikasi Negative Case (Unmerged PR):** Tutup PR uji tanpa merge dan pastikan workflow **Release FeurTok APK** tidak terpicu.
4. **Verifikasi Keystore Opsional:** Uji rilis tanpa secrets (pastikan changelog menampilkan `Debug-signed fallback`) dan dengan secrets `FEURTOK_KEYSTORE_*` (pastikan changelog menampilkan `Signed with release keystore`).
