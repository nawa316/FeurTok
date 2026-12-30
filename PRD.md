# Product Requirements Document (PRD): Perbaikan Error & Antrean GitHub Actions Workflow + Validasi Graf `needs`

**Proyek:** FeurTok (`proj-3a54c8a8`)  
**Versi Dokumen:** 2.0  
**Author:** Project Manager (PM)  
**Status:** Ready for Architecture & Human Approval Gate #1  

---

## 1. Ringkasan Eksekutif & Akar Masalah

Audit pada pipeline GitHub Actions repositori **FeurTok** (branch `main`) menemukan beberapa cacat kritis yang menyebabkan kegagalan eksekusi workflow rilis dan penumpukan antrean build:

1. **Broken Job Dependency Graph pada `.github/workflows/release.yml`:**
   - Job `publish-release` mendeklarasikan `needs: verify-and-build`, padahal hanya terdapat job `prepare` dan `release`. GitHub Actions langsung menolak workflow ini sebagai konfigurasi tidak valid.
   - Kondisi `if: startsWith(github.ref, 'refs/tags/v')` pada `publish-release` memblokir publikasi rilis saat dipicu oleh **merge PR ke `main`/`master`** maupun **`workflow_dispatch`**.
   - `publish-release` merujuk `needs.prepare.outputs.*` tanpa menyertakan `prepare` di `needs`, serta merujuk `body_path: release-notes.md` padahal `release-notes.md` tidak di-upload oleh `actions/upload-artifact@v4`.
2. **Insufficient Permissions pada Job `release` (`.github/workflows/release.yml`):**
   - Job `release` meng-override `permissions` menjadi `contents: read`, sehingga step `Create and push release tag` (`git push origin "refs/tags/$TAG"`) dan publikasi GitHub Release gagal karena kekurangan hak tulis (`contents: write`).
3. **Duplikasi Step Static Contract Tests pada Job `release`:**
   - Job `release` menjalankan `python3 -m unittest discover -s tests -v` dua kali (`Run static contract tests (QA & DevOps)` dan `Run static contract tests`).
4. **Penumpukan Antrean (*Queued Runs*) pada `.github/workflows/build.yml`:**
   - `.github/workflows/build.yml` belum memiliki blok `concurrency`, sehingga push atau update PR beruntun menumpuk run lama di antrean runner.
5. **Celah Validasi Static Contract Tests:**
   - `tests/test_devops_contracts.py` dan `tests/test_qa_contracts.py` belum memvalidasi graf `needs` antar job di seluruh `.github/workflows/*.yml`, sehingga referensi job invalid (`needs: verify-and-build`) lolos dari pengujian lokal.

**Tujuan:** Memperbaiki seluruh error dan antrean pada `.github/workflows/release.yml` dan `.github/workflows/build.yml`, serta memperkuat static contract tests agar cacat graf `needs`, permissions, concurrency, dan duplikasi step terdeteksi otomatis sejak tahap pengujian lokal maupun CI, **tanpa mengubah kode aplikasi Android**.

---

## 2. Scope & Non-Goals

### In-Scope
1. Perbaikan `.github/workflows/release.yml`:
   - Menghapus/memperbaiki job `publish-release` yang memakai `needs: verify-and-build` dengan menyatukan `softprops/action-gh-release@v2` (beserta verifikasi checksum SHA-256) ke akhir job `release` (atau opsi 3-job valid dengan `needs: [prepare, release]`, upload `release-notes.md` ke artifact, dan `if: needs.prepare.outputs.should_release == 'true'` sesuai keputusan Architect) agar rilis berjalan konsisten untuk trigger tag `v*`, merge PR ke `main`/`master`, maupun `workflow_dispatch`.
   - Mengubah `permissions` job `release` menjadi `contents: write` untuk mendukung `Create and push release tag` dan publikasi GitHub Release.
   - Menghapus duplikasi step `Run static contract tests` pada job `release`.
2. Pembaruan `.github/workflows/build.yml`:
   - Menambahkan blok `concurrency` dengan `group: build-${{ github.workflow }}-${{ github.ref }}` dan `cancel-in-progress: true`.
3. Penguatan Static Contract Test Suite:
   - Menambahkan validasi graf `needs` antar job untuk **seluruh** file `.github/workflows/*.yml` (keberadaan target job, deteksi self-dependency, deteksi siklus/circular dependency) di `tests/test_devops_contracts.py` dan `tests/test_qa_contracts.py`.
   - Memastikan kontrak baru (permissions job `release`, tidak ada duplikasi step static tests di job `release`, concurrency di `build.yml` & `release.yml`, kelengkapan publikasi untuk tag/PR-merge/dispatch) teruji dan `python3 -m unittest discover -s tests -v` lulus 100%.
4. Pembaruan dokumen arsitektur/QA/DevOps handoff terkait perbaikan ini.

### Non-Goals
1. **Tidak ada perubahan kode Android** (`app/src/**`, `app/build.gradle.kts`, `build.gradle.kts`, Gradle wrapper, atau resource Android).
2. Tidak mengubah logika bisnis versioning/changelog pada `.github/scripts/resolve_release.py` dan `.github/scripts/generate_changelog.py` kecuali jika benar-benar ditemukan bug terkait perbaikan workflow.
3. Tidak melakukan perubahan infrastruktur eksternal atau eksekusi live `git push` / `gh` di luar batasan sandbox.

---

## 3. User Stories & Functional Requirements

### User Stories
- **US-01 (Maintainer — Valid Release Pipeline):** Sebagai maintainer, saya ingin `.github/workflows/release.yml` valid tanpa error `needs: verify-and-build` dan mampu mempublikasikan GitHub Release APK + SHA-256 + changelog baik saat push tag `v*`, merge PR ke `main`/`master`, maupun `workflow_dispatch`.
- **US-02 (Maintainer — Fast CI Queue):** Sebagai maintainer, saya ingin `.github/workflows/build.yml` otomatis membatalkan run lama pada branch/PR yang sama ketika commit baru didorong agar antrean CI tidak menumpuk *queued*.
- **US-03 (QA & DevOps — Automated Workflow Graph Guard):** Sebagai QA/DevOps, saya ingin static contract tests secara otomatis memvalidasi graf `needs` seluruh `.github/workflows/*.yml` agar referensi job yang salah atau dependensi sirkular langsung gagal di pengujian lokal sebelum masuk ke GitHub Actions.

### Functional Requirements
- **FR-01 — Perbaikan Struktur Job & Publikasi di `release.yml`:**
  - Tidak ada lagi referensi job tak dikenal (`verify-and-build`).
  - Publikasi GitHub Release (`softprops/action-gh-release@v2`) dieksekusi untuk seluruh trigger valid (`push` tag `v*`, merge PR ke `main`/`master`, dan `workflow_dispatch`) setiap kali `needs.prepare.outputs.should_release == 'true'`, dengan verifikasi checksum `sha256sum -c` sebelum publikasi, lampiran `FeurTok-<tag>.apk` & `FeurTok-<tag>.apk.sha256`, serta `body_path: release-notes.md`.
- **FR-02 — Perbaikan Permissions & Eliminasi Duplikasi Step di `release.yml`:**
  - Job `release` memiliki `permissions: contents: write` agar step `Create and push release tag` dan `Publish GitHub Release` memiliki izin tulis yang diperlukan.
  - Job `release` hanya menjalankan step `python3 -m unittest discover -s tests -v` **tepat satu kali** (duplikasi step dihapus).
- **FR-03 — Concurrency Control pada `build.yml`:**
  - Menambahkan blok top-level:
    ```yaml
    concurrency:
      group: build-${{ github.workflow }}-${{ github.ref }}
      cancel-in-progress: true
    ```
  - Tetap mempertahankan `permissions: contents: read` pada `build.yml` dan `cancel-in-progress: false` pada `release.yml`.
- **FR-04 — Validasi Graf `needs` pada Static Contract Tests:**
  - `tests/test_devops_contracts.py` dan `tests/test_qa_contracts.py` memindai seluruh `.github/workflows/*.yml` secara dinamis.
  - Memverifikasi bahwa setiap job ID dalam `needs` (baik string tunggal maupun list string) ada di daftar `jobs` workflow tersebut, tidak merujuk dirinya sendiri, dan membentuk Directed Acyclic Graph (DAG) bebas siklus.
  - Validasi wajib berjalan deterministik menggunakan Python 3 stdlib (dengan PyYAML bila tersedia, serta fallback parser YAML stdlib bila PyYAML tidak terpasang).

---

## 4. Acceptance Criteria (AC)

| ID | Kriteria Penerimaan (Objektif & Terukur) | Metode Verifikasi |
|---|---|---|
| **AC-01** | `.github/workflows/release.yml` valid secara YAML, tidak memuat `verify-and-build` maupun guard `startsWith(github.ref, 'refs/tags/v')` yang memblokir PR merge/dispatch, dan seluruh job memiliki graf `needs` yang valid (`prepare` -> `release`, atau `prepare` + `release` -> `publish-release` dengan `if: needs.prepare.outputs.should_release == 'true'` dan artifact `release-notes.md`). | Static contract test (`test_devops_contracts.py` & `test_qa_contracts.py`) |
| **AC-02** | Job `release` pada `.github/workflows/release.yml` mendeklarasikan `permissions` dengan `contents: write` (bukan `contents: read`), sehingga step `Create and push release tag` dan `softprops/action-gh-release@v2` memiliki hak akses yang sesuai. | Static contract test |
| **AC-03** | Step `python3 -m unittest discover -s tests -v` muncul tepat **1 kali** di dalam job `release` (duplikasi dihapus), dan urutan eksekusi tetap: static contract tests -> `./gradlew testDebugUnitTest` -> decode keystore -> `./gradlew assembleRelease` -> sha256 -> `generate_changelog.py` -> create/push tag -> verify sha256 -> `softprops/action-gh-release@v2`. | Static contract test |
| **AC-04** | `.github/workflows/build.yml` memiliki blok `concurrency` dengan `group: build-${{ github.workflow }}-${{ github.ref }}` dan `cancel-in-progress: true`, sementara `release.yml` tetap mempertahankan `cancel-in-progress: false`. | Static contract test |
| **AC-05** | Baik `tests/test_devops_contracts.py` maupun `tests/test_qa_contracts.py` memiliki pengujian validasi graf `needs` untuk **semua** file `.github/workflows/*.yml` (termasuk pengujian negatif terhadap referensi job tak ada dan siklus dependensi), dan `python3 -m unittest discover -s tests -v` lulus 100% (0 failures, 0 errors). | Eksekusi `python3 -m unittest discover -s tests -v` |
| **AC-06** | Tidak ada satu pun file di bawah direktori `app/` atau konfigurasi Gradle yang diubah (`git status` / diff hanya menyentuh `.github/workflows/*`, `tests/*`, dan dokumen proyek). | Review diff / verifikasi QA |

---

## 5. Skenario Negatif & Edge Cases (EC)

| ID | Skenario Negatif / Edge Case | Perilaku yang Diharapkan (Terukur) |
|---|---|---|
| **EC-01** | **Dangling / Unknown `needs` Reference** (mis. job mendefinisikan `needs: verify-and-build` atau `needs: [prepare, nonexistent]`) | Helper/validator graf `needs` di contract test mendeteksi referensi tak dikenal dan melaporkan error secara eksplisit (dibuktikan dengan unit test negatif pada fungsi validator). |
| **EC-02** | **Circular atau Self Dependency pada `needs`** (mis. `a -> b -> a` atau `release -> release`) | Validator graf `needs` mendeteksi siklus/self-loop melalui traversal DAG (mis. DFS/Kahn's algorithm) dan menggagalkan validasi. |
| **EC-03** | **Trigger Non-Tag (`push` merge PR ke `main`/`master` & `workflow_dispatch`) vs Skip (`should_release == 'false'`)** | Publikasi GitHub Release TIDAK dibatasi oleh `startsWith(github.ref, 'refs/tags/v')`; jalan saat `needs.prepare.outputs.should_release == 'true'` untuk semua trigger valid, dan dilewati sepenuhnya bila `should_release != 'true'` (mis. direct push non-PR atau PR belum di-merge). |
| **EC-04** | **Permissions Mismatch & Least-Privilege Guard** | Job `release` wajib `contents: write` untuk push tag & publish release; `build.yml` tetap `contents: read` (tidak boleh eskalasi ke `write`); tidak ada `pull_request_target` di seluruh workflow. |
| **EC-05** | **Concurrency Misconfiguration** | `build.yml` wajib `cancel-in-progress: true` dengan group berbasis `github.workflow` dan `github.ref` agar PR/branch berbeda tidak saling membatalkan; `release.yml` wajib `cancel-in-progress: false` agar rilis tidak terpotong di tengah jalan. |
| **EC-06** | **Duplikasi Step & Lingkungan Tanpa PyYAML** | Static contract test gagal jika job `release` memiliki >1 step `unittest discover -s tests`, dan parser graf `needs` tetap berfungsi akurat menggunakan Python 3 stdlib murni meskipun `PyYAML` tidak terpasang di runner/sandbox. |

---

## 6. Risiko, Batasan Lingkungan & Mitigasi

1. **Batasan Sandbox Eksekusi Lokal (Tanpa Android SDK/Gradle & Tanpa Live GitHub Actions / Remote Push):**
   - *Risiko:* Lingkungan sandbox tidak menyediakan Android SDK/Gradle untuk menjalankan `./gradlew`, serta memblokir remote `git push` dan CLI `gh` (sesuai pelajaran `proj-44a26f0f` & `ep-926a2295`), sehingga validasi live di server GitHub Actions tidak dapat dieksekusi langsung dari sandbox.
   - *Mitigasi:* Menggunakan **Static Contract Test Suite (Python 3 stdlib `unittest`)** yang memvalidasi sintaks YAML, graf `needs` (DAG), permissions, concurrency, urutan step, dan skenario negatif `EC-01..EC-06`. Pada tahap akhir, DevOps menyertakan panduan handoff manual eksplisit (`docs/devops/DEPLOYMENT_LOG.md`) bagi user untuk menjalankan `git push`, membuka/merge PR atau `workflow_dispatch`, dan memverifikasi status hijau di tab **GitHub Actions**.
2. **Perbedaan Format `needs` di GitHub Actions YAML:**
   - *Risiko:* Atribut `needs` dapat ditulis sebagai string tunggal (`needs: prepare`), inline list (`needs: [prepare, release]`), atau multiline YAML list. Parser regex sederhana rentan melewatkan format tertentu.
   - *Mitigasi:* Architect menentukan spesifikasi parser graf `needs` yang mendukung ketiga bentuk tersebut (via PyYAML bila tersedia + fallback parser struktural berbasis indentasi Python 3 stdlib yang diuji unit test).
3. **Regresi Kontrak Eksisting (`AC-01..AC-06` & `EC-01..EC-05` sebelumnya):**
   - *Risiko:* Perubahan struktur `release.yml` bisa mematahkan test eksisting di `tests/test_devops_contracts.py` atau `tests/test_qa_contracts.py` (mis. urutan index step atau ekspektasi jumlah job).
   - *Mitigasi:* Menjalankan penuh `python3 -m unittest discover -s tests -v` dan menyinkronkan kontrak lama + kontrak baru tanpa mengurangi cakupan keamanan atau fungsionalitas sebelumnya.

---

## 7. Komposisi Tim (`team_plan`)

Sesuai brief dan prinsip *right-sizing* untuk proyek CI/CD murni tanpa perubahan kode Android:

| Role | Jumlah | Fokus Tugas |
|---|---:|---|
| `architect` | 1 | Memperbarui `ARCHITECTURE.md` dengan keputusan desain penyatuan `softprops/action-gh-release@v2` ke akhir job `release` (2-job `prepare` -> `release`), spesifikasi `permissions` & `concurrency`, serta desain validator graf `needs` DAG untuk semua `.github/workflows/*.yml`. |
| `devops` | 1 | Memperbaiki `.github/workflows/release.yml` dan `.github/workflows/build.yml`, menambahkan validasi graf `needs` & kontrak baru di `tests/test_devops_contracts.py`, menjalankan verifikasi `unittest`, dan memperbarui `docs/devops/DEPLOYMENT_LOG.md` untuk handoff manual. |
| `qa-tester` | 1 | Menambahkan validasi graf `needs` (termasuk negative tests EC-01..EC-06) di `tests/test_qa_contracts.py`, memverifikasi tidak ada perubahan pada kode Android, memastikan `python3 -m unittest discover -s tests -v` 100% PASS, dan memperbarui `docs/qa/QA_REPORT_RELEASE_WORKFLOW.md`. |
| `ui-ux` | 0 | Tidak diperlukan (tidak ada perubahan UI/UX). |
| `backend` | 0 | Tidak diperlukan (tidak ada perubahan backend). |
| `frontend` | 0 | Tidak diperlukan (tidak ada perubahan frontend). |
| `data-engineer` | 0 | Tidak diperlukan (tidak ada perubahan data pipeline). |
| `mobile` | 0 | Tidak diperlukan (dilarang mengubah kode Android). |

---

## 8. Backlog Teknis Terurut (Bebas Dependensi Sirkular)

1. **TASK-01 — Desain Perbaikan Workflow & Spesifikasi Validator Graf `needs` (`architect`)**
   - *Depends on:* None
   - *Deliverable:* Pembaruan `ARCHITECTURE.md` (keputusan arsitektur job `release` + publish terpadu, `permissions: contents: write`, `concurrency` pada `build.yml`, serta kontrak algoritma validasi DAG `needs` untuk semua `.github/workflows/*.yml`).
2. **TASK-02 — Perbaikan `.github/workflows/release.yml`, `build.yml` & DevOps Contract Tests (`devops`)**
   - *Depends on:* TASK-01
   - *Deliverable:* `.github/workflows/release.yml` (hapus `publish-release` bermasalah, satukan verifikasi SHA-256 + `softprops/action-gh-release@v2` ke akhir job `release`, ubah `permissions` job `release` ke `contents: write`, hapus duplikasi step static contract tests), `.github/workflows/build.yml` (tambah `concurrency` dengan `cancel-in-progress: true`), serta update `tests/test_devops_contracts.py` (validasi graf `needs` semua workflow + kontrak baru).
3. **TASK-03 — QA Static Contract Tests & Verifikasi 100% Pass (`qa-tester`)**
   - *Depends on:* TASK-02
   - *Deliverable:* Pembaruan `tests/test_qa_contracts.py` (validasi graf `needs` semua `.github/workflows/*.yml`, negative tests EC-01..EC-06, verifikasi zero Android changes), eksekusi `python3 -m unittest discover -s tests -v` lulus 100%, serta pembaruan `docs/qa/QA_REPORT_RELEASE_WORKFLOW.md`.
4. **TASK-04 — Validasi Kesiapan Release & Handoff Manual (`devops`)**
   - *Depends on:* TASK-03
   - *Deliverable:* Pembaruan `docs/devops/DEPLOYMENT_LOG.md` berisi ringkasan hasil verifikasi test dan instruksi handoff manual untuk `git push` ke remote & verifikasi GitHub Actions.
