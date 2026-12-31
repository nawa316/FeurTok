# Post-Mortem & Retrospective Report: FeurTok GitHub Actions Workflow Fix & DAG Validation

**Proyek:** FeurTok (`proj-3a54c8a8`, tindak lanjut `proj-3afe50ff`)  
**Tanggal:** 2026-12-31  
**Author:** Knowledge Curator (Meta-Learner)  
**Referensi GitFlow:** Commit `fb5b06d` | Branch `feat/feurtok-3a54c8a8` | PR [#3](https://github.com/nawa316/FeurTok/pull/3)  
**Dokumen Terkait:** [PRD.md](../../PRD.md), [ARCHITECTURE.md](../../ARCHITECTURE.md), [QA_REPORT_RELEASE_WORKFLOW.md](../qa/QA_REPORT_RELEASE_WORKFLOW.md), [DEPLOYMENT_LOG.md](../devops/DEPLOYMENT_LOG.md)

---

## 1. Ringkasan Eksekutif & Metrik Proyek

Proyek ini memperbaiki cacat kritis pada pipeline GitHub Actions **FeurTok** (`.github/workflows/release.yml` dan `.github/workflows/build.yml`) serta menutup celah validasi struktural pada *Static Contract Test Suite* (`tests/test_devops_contracts.py` dan `tests/test_qa_contracts.py`) tanpa menyentuh kode Android (`app/**`).

| Metrik | Nilai Aktual | Bukti Objektif |
|---|---|---|
| **Komposisi Tim Aktual** | 3 role aktif (`architect`, `devops`, `qa-tester`) | Brief proyek & `DEPLOYMENT_LOG.md` (0 perubahan `app/**`) |
| **Bug Report (`Critical` / `Major` / `Minor`)** | `0` / `0` / `0` (pasca-perbaikan) | `docs/qa/QA_REPORT_RELEASE_WORKFLOW.md` §1 & §5 |
| **`qa_reject_rate`** | `0%` (First-Pass Approval) | `docs/qa/QA_REPORT_RELEASE_WORKFLOW.md` §1 (`APPROVED`) |
| **`avg_retry_per_task`** | `0.0` | `Retry count: 0` |
| **Cakupan AC & Edge Cases** | `6/6` AC v2.0 + `6/6` EC v2.0 + `100%` regresi v1.0 | `tests/test_devops_contracts.py` (14), `tests/test_qa_contracts.py` (25) |
| **Hasil Verifikasi Sandbox** | **39/39 PASS** (`exit=0`, `482ms`) | `python3 -m unittest discover -s tests -v` |
| **GitFlow Delivery** | Commit `fb5b06d`, PR #3 | `feat/feurtok-3a54c8a8` → `https://github.com/nawa316/FeurTok/pull/3` |

---

## 2. Analisis Akar Masalah (5 Whys Ringkas) — Insiden Workflow Sebelum Perbaikan

### Gejala (Apa yang Gagal)
1. **Broken Job Graph (`Critical`):** Job yatim `publish-release` di `.github/workflows/release.yml` mendeklarasikan `needs: verify-and-build` (padahal hanya ada `prepare` dan `release`), membatasi trigger ke `startsWith(github.ref, 'refs/tags/v')`, merujuk `needs.prepare.outputs.*` tanpa `prepare` di `needs`, dan tidak menyertakan `release-notes.md` di artifact.
2. **Permissions Override (`Major`):** Job `release` meng-override `permissions` menjadi `contents: read`, sehingga `git push origin "refs/tags/$TAG"` dan publish GitHub Release gagal.
3. **Duplikasi Step (`Minor`):** Step `Run static contract tests` tereksekusi ganda pada job `release`.
4. **Antrean Build Menumpuk (`Major`):** `.github/workflows/build.yml` belum memiliki blok `concurrency`, menyebabkan run lama terus *queued* saat push/PR beruntun.

### 5 Whys Ringkas
1. **Mengapa cacat tersebut lolos ke `main` walau 25/25 static contract tests v1.0 lulus?**  
   Karena test v1.0 memeriksa kecocokan *substring global* (`"contents: write" in release_yml`, `"prepare" in jobs`) dan tidak memeriksa graf `jobs -> needs`, cakupan *per-job block*, maupun jumlah kemunculan step.
2. **Mengapa test v1.0 hanya menggunakan pemeriksaan substring global?**  
   Karena lingkungan sandbox tidak memiliki runner live GitHub Actions atau `actionlint`, sehingga fokus awal v1.0 terarah ke unit test script Python (`resolve_release.py`, `generate_changelog.py`).
3. **Mengapa `build.yml` tidak memiliki `concurrency` sejak awal?**  
   Karena pada siklus v1.0 (`proj-3afe50ff`), kebijakan `concurrency` hanya dispesifikasikan untuk `release.yml` (`cancel-in-progress: false`) dan tidak diaudit pada workflow CI pendamping (`build.yml`).
4. **Akar Masalah Utama (Root Cause):**  
   Belum adanya standar wajib **Workflow DAG (`needs`) & Per-Job Structural Contract Validation** pada *Static Contract Test Suite* untuk seluruh `.github/workflows/*.yml`, serta belum adanya checklist *concurrency policy* untuk semua workflow CI/CD.
5. **Tahap Pencegahan Lebih Awal:**  
   - **Architecture / Planning:** Tetapkan kebijakan `concurrency` & *least-privilege per-job permissions* untuk **semua** file workflow (CI build = `cancel-in-progress: true`, Release = `cancel-in-progress: false`).  
   - **DevOps & QA:** Wajibkan validator graf `needs` (DAG, anti-dangling, anti-siklus, validasi ekspresi `needs.<job>.*`) berbasis Python 3 stdlib (dengan paritas PyYAML) + negative unit tests untuk semua `.github/workflows/*.yml`.

---

## 3. Apa yang Berjalan Baik & Catatan Konsistensi Minor

### Wins
1. **Arsitektur 2-Job Bersih & Least-Privilege Lebih Ketat:** DevOps menyatukan publikasi `softprops/action-gh-release@v2` ke akhir job `release` (dengan `sha256sum -c` dan upload `release-notes.md`), menyetel top-level `release.yml` ke `contents: read`, `prepare` ke `contents: read` + `pull-requests: read`, dan menaikkan `contents: write` **hanya** pada job `release`. Duplikasi static test dihilangkan sepenuhnya (jalan 1x di `prepare`).
2. **Dual-Mode DAG Validator (PyYAML + Pure Python 3 Stdlib):** Baik `tests/test_devops_contracts.py` maupun `tests/test_qa_contracts.py` kini memindai seluruh `.github/workflows/*.yml`, memvalidasi graf `needs` (scalar, inline list, multiline list), anti-self-loop, anti-siklus, serta ekspresi `needs.<job>.*`, lengkap dengan 6 negative tests (`EC-01..EC-06`).
3. **Disiplin Scope 100%:** Nol perubahan pada `app/**` atau konfigurasi Gradle (`AC-06` terpenuhi).

### Catatan Konsistensi Dokumentasi (Minor)
- Diagram di `ARCHITECTURE.md` (§1 baris 32 & §2 ADR-004 baris 117) masih menampilkan step `Run static contract tests` di job `release` dan top-level `contents: write`, sementara implementasi final `.github/workflows/release.yml` lebih aman dan bersih (top-level `contents: read`, static tests 1x di `prepare`). Di proyek berikutnya, pastikan pembaruan kecil arsitektur yang muncul saat implementasi segera disinkronkan kembali ke `ARCHITECTURE.md`.

---

## 4. Klasifikasi Pelajaran & Usulan Pembaruan `team-brain/`

| Kategori | Ringkasan Pelajaran | Bukti Objektif | Tindak Lanjut |
|---|---|---|---|
| **Playbook / Role Update** *(Insiden Critical & Pola >= 4x)* | **Wajibkan Workflow `needs` DAG & Per-Job Structural Validation** (anti-dangling job, anti-siklus, validasi ekspresi `needs.<job>.*`, per-job `permissions`, dan `count == 1` untuk step gate) dalam SOP *Static Contract Testing* untuk seluruh `.github/workflows/*.yml` — jangan pernah hanya mengandalkan pengecekan substring global. | Commit `fb5b06d`, PR #3, `tests/test_devops_contracts.py` (`test_workflow_needs_graph_valid_dag_for_all_workflows`), `tests/test_qa_contracts.py` (`validate_needs_dag`, 39/39 PASS dalam `482ms`). | Ajukan PR ke `team-brain/playbooks/static-contract-testing.md` (menunggu approval Architect/User). |
| **Template Update** | **Standar Concurrency Matrix GitHub Actions:** Setiap template CI build wajib menyertakan `concurrency: { group: build-${{ github.workflow }}-${{ github.ref }}, cancel-in-progress: true }`, sedangkan workflow release/deploy wajib `cancel-in-progress: false`. | `.github/workflows/build.yml`, `.github/workflows/release.yml`, commit `fb5b06d`, `PRD.md` FR-03/AC-04. | Ajukan PR ke `team-brain/templates/github-actions-ci-cd.md` (menunggu approval Architect/User). |
| **Episodic Only** | **Sinkronisasi Diagram Arsitektur Pasca-Hardening DevOps:** Jika DevOps memperketat *least-privilege* atau menghapus step duplikat melampaui diagram awal, sinkronkan kembali `ARCHITECTURE.md` sebelum penutupan proyek agar tidak menimbulkan drift dokumentasi. | `ARCHITECTURE.md` §1/ADR-004 vs `.github/workflows/release.yml` (commit `fb5b06d`). | Simpan ke `episodic_memories` & bagikan sebagai evolusi role `architect` dan `devops`. |
