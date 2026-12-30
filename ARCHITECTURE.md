# Architecture Specification: FeurTok GitHub Actions CI/CD & Release Workflow

**Proyek:** FeurTok (`proj-3a54c8a8`, melanjutkan `proj-3afe50ff`)  
**Versi Dokumen:** 2.0  
**Author:** System Architect / Tech Lead  
**Referensi:** [PRD.md](./PRD.md), [.github/workflows/release.yml](./.github/workflows/release.yml), [.github/workflows/build.yml](./.github/workflows/build.yml), [app/build.gradle.kts](./app/build.gradle.kts), [UpdateChecker.kt](./app/src/main/java/com/feurtok/app/update/UpdateChecker.kt)  

---

## 1. Ringkasan Arsitektur

Dokumen ini menetapkan arsitektur pipeline CI/CD rilis dan build otomatis berbasis **GitHub Actions** untuk repositori **FeurTok** dengan cakupan:
1. **Tag-based Release** (`push` tag SemVer `v*`).
2. **Merged Pull Request Release** (otomatis mendeteksi PR yang di-merge ke `main`/`master`, menentukan tag SemVer deterministik, membangun Release APK + SHA-256, menyusun changelog terstruktur, membuat tag, memverifikasi checksum, dan mempublikasikan GitHub Release dalam satu pipeline 2-job terpadu).
3. **Manual Release** (`workflow_dispatch` dengan input opsional `tag` dan `prerelease`).
4. **Concurrency Control pada Build CI (`build.yml`)** untuk membatalkan run lama pada ref yang sama agar antrean runner tidak menumpuk *queued*.
5. **Static Contract Test Suite + Workflow DAG Validator** (Python 3 stdlib `unittest`) yang memvalidasi graf `needs` antar job di seluruh `.github/workflows/*.yml`, permissions, concurrency, urutan step, dan tanpa duplikasi step (mengikuti pola *episodic memory* `ep-926a2295` & `ep-7a939c2e`).

### Diagram Alur Pipeline (`release.yml` — Arsitektur 2-Job Terpadu)

```mermaid
flowchart TD
    T1["push: tags 'v*'"] --> J1
    T2["push: branches [main, master]"] --> J1
    T3["workflow_dispatch (tag?, prerelease?)"] --> J1

    subgraph J1["Job 1: prepare (concurrency: release-feurtok, cancel-in-progress: false)"]
        C1["Checkout (fetch-depth: 0)"] --> S1["Run static contract tests (python3 -m unittest)"]
        S1 --> R1["resolve_release.py: Deteksi Event, Validasi Merged PR, & Resolusi Tag SemVer"]
    end

    R1 -->|should_release == false| SKIP["Skip Release (Non-PR Push / Unmerged PR / Already Tagged)"]
    R1 -->|should_release == true| J2

    subgraph J2["Job 2: release (needs: prepare, permissions: contents: write)"]
        C2["Checkout (fetch-depth: 0)"] --> S2["Run static contract tests (1x, no duplicate)"]
        S2 --> JDK["Setup JDK 21 + Setup Gradle"]
        JDK --> UT["./gradlew testDebugUnitTest --stacktrace"]
        UT --> KS["Decode Keystore Opsional (Fallback Debug Signing)"]
        KS --> BUILD["./gradlew assembleRelease -Pfeurtok.repo=..."]
        BUILD --> CLEAN["Clean up decoded keystore (if: always())"]
        CLEAN --> ART["Package FeurTok-<tag>.apk & generate .sha256"]
        ART --> CL["generate_changelog.py -> release-notes.md"]
        CL --> TAG{"create_tag == true?"}
        TAG -->|Yes| PTAG["git tag -a <tag> & git push origin refs/tags/<tag>"]
        TAG -->|No| VSHA
        PTAG --> VSHA["Verify SHA-256: sha256sum -c FeurTok-<tag>.apk.sha256"]
        VSHA --> PUB["softprops/action-gh-release@v2 (body_path: release-notes.md + APK + SHA-256)"]
    end
```

---

## 2. Architecture Decision Records (ADR)

### ADR-001: Strategi Trigger Merged PR (`push` ke `main`/`master` + Verifikasi Merged PR) vs `pull_request: [closed]`

- **Konteks:** Kita harus memicu rilis APK saat PR di-merge ke `main`/`master` tanpa:
  1. Terblokir oleh limitasi `GITHUB_TOKEN` (push tag oleh `GITHUB_TOKEN` tidak mentrigger workflow lain).
  2. Gagal saat PR berasal dari **fork repository** (`pull_request: types: [closed]` pada fork PR tidak memiliki `contents: write` maupun akses ke `secrets.FEURTOK_KEYSTORE_*`).
  3. Membocorkan secrets ke kode PR yang belum di-merge (`pull_request_target` berisiko tinggi bila salah konfigurasi).
- **Keputusan:**
  1. Menggunakan trigger **`on.push.branches: [main, master]`** bersama **`on.push.tags: ['v*']`** dan **`on.workflow_dispatch`** dalam satu workflow terpadu `.github/workflows/release.yml`.
  2. Pada event `push` ke `main`/`master`, script `.github/scripts/resolve_release.py` memverifikasi apakah `GITHUB_SHA` berasal dari **Pull Request yang benar-benar di-merge** melalui GitHub REST API `GET /repos/{owner}/{repo}/commits/{sha}/pulls` (dengan retry 3x jeda 2 detik untuk *eventual consistency* indexing GitHub).
  3. Sebuah PR dinyatakan valid HANYA jika `merged_at` tidak kosong (`merged_at != null`) **dan** `base.ref` sama dengan branch target (`main`/`master`).
  4. Jika PR ditutup tanpa di-merge (`merged == false`), GitHub **tidak** memicu event `push` ke `main`/`master`, dan guard eksplisit di script resolver mengembalikan `should_release=false`.
  5. Jika `HEAD` sudah memiliki tag `v*` (`git tag --points-at HEAD 'v*'`), resolver mengembalikan `should_release=false` untuk mencegah rilis ganda pada commit yang sama.
- **Trade-off:**
  - *Pro:* Berfungsi identik untuk **same-repo PR maupun fork PR**; 100% aman karena hanya mengeksekusi kode yang sudah di-merge ke branch utama; mendukung Merge Commit, Squash Merge, dan Rebase Merge; nol risiko double-release karena pembuatan tag & publikasi terjadi di run yang sama dan `GITHUB_TOKEN` tag push tidak mentrigger ulang `on.push.tags`.
  - *Kontra:* Direct commit ke `main`/`master` tanpa PR tidak otomatis merilis APK (direct commit tetap bisa dirilis via push tag `v*` atau `workflow_dispatch`).

---

### ADR-002: Resolusi Versi SemVer Deterministik & Kompatibilitas `UpdateChecker.kt`

- **Konteks:** `app/src/main/java/com/feurtok/app/update/UpdateChecker.kt` memeriksa `releases/latest` dan membandingkan `tag_name` terhadap `BuildConfig.VERSION_NAME` (`app/build.gradle.kts`, saat ini `"0.1.5"`) dengan:
  ```kotlin
  val clean = raw.trim().removePrefix("v").removePrefix("V").substringBefore('-')
  return clean.split('.').map { it.toIntOrNull() ?: 0 }
  ```
- **Keputusan:**
  1. Seluruh tag rilis wajib memenuhi pola SemVer ketat:
     ```regex
     ^v(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-[0-9A-Za-z.-]+)?$
     ```
  2. **Aturan Resolusi Tag (`resolve_release.py`):**
     - **Tag Push (`refs/tags/v*`):** Gunakan `GITHUB_REF_NAME` apa adanya setelah validasi regex SemVer. `create_tag=false`, `is_prerelease=('-' in tag)`.
     - **Merged PR Push (`refs/heads/main` atau `refs/heads/master`):**
       1. Baca `versionName` dari `app/build.gradle.kts` (`versionName\s*=\s*"(\d+\.\d+\.\d+)"`) -> `gradle_ver = (M, m, p)`.
       2. Kumpulkan seluruh tag git yang cocok `^v(\d+)\.(\d+)\.(\d+)$` -> cari tuple maksimum `max_tag_ver`.
       3. Jika belum ada tag SemVer sama sekali: `target_ver = gradle_ver`.
       4. Jika `gradle_ver > max_tag_ver`: `target_ver = gradle_ver`.
       5. Jika `gradle_ver <= max_tag_ver`: `target_ver = (max_tag_ver[0], max_tag_ver[1], max_tag_ver[2] + 1)`.
       6. `tag = f"v{target_ver[0]}.{target_ver[1]}.{target_ver[2]}"`, `create_tag=true`, `is_prerelease=false`.
     - **Manual `workflow_dispatch`:**
       - Jika input `tag` diisi: validasi regex SemVer; `create_tag = (tag not in existing_tags)`.
       - Jika input `tag` kosong: gunakan algoritma otomatis `gradle_ver` vs `max_tag_ver` di atas dengan `create_tag=true`.
       - `is_prerelease = input_prerelease or ('-' in tag)`.
  3. **Tidak memodifikasi `app/build.gradle.kts` di dalam CI:** Kode Android dan konfigurasi Gradle dikunci (Non-Goal PRD). Jika di proyek mendatang `app/build.gradle.kts` masuk scope, pertimbangkan parameter override `-PversionName` agar `BuildConfig.VERSION_NAME` sinkron 1:1 dengan tag auto-bump tanpa auto-commit CI.
- **Trade-off:**
  - *Pro:* Tag selalu valid bagi `UpdateChecker.kt`, tidak pernah gagal karena `tag already exists`, dan bebas dari auto-commit CI yang mengotori riwayat git.
  - *Kontra:* Jika maintainer tidak menaikkan `versionName` di `app/build.gradle.kts` sebelum PR di-merge, `BuildConfig.VERSION_NAME` di dalam APK tetap mengikuti nilai terakhir di Gradle sementara tag GitHub Release naik patch (`v0.1.6`), sehingga pengguna versi lama tetap terdeteksi mendapat update oleh `UpdateChecker.kt` (`remoteTag > localVersion`).

---

### ADR-003: Desain Changelog Terstruktur, `.github/release.yml`, & UX `UpdateChecker.kt`

- **Konteks:** `UpdateChecker.kt` memotong `release.body` pada **400 karakter pertama** (`release.notes.trim().take(400)`) untuk ditampilkan di dialog in-app update.
- **Keputusan:**
  1. Mempertahankan `.github/release.yml` untuk kategorisasi release notes GitHub (`Features`, `Bug Fixes`, `CI/CD & Maintenance`, `Documentation`, `Other Changes`, serta eksklusi `ignore-for-release`, `dependabot`, `renovate`).
  2. Mempertahankan `.github/scripts/generate_changelog.py` (Python 3 stdlib only, `fetch-depth: 0`) untuk menghasilkan `release-notes.md` dengan highlight PR di 400 karakter pertama, daftar perubahan terkategori, nama APK + file `.sha256` + digest SHA-256 + status signing, dan tautan compare bila `previous_tag` ada.
  3. `softprops/action-gh-release@v2` menggunakan `body_path: release-notes.md`, `tag_name`, `name`, `prerelease`, dan `make_latest`.

---

### ADR-004: Keamanan, Urutan Build-Test-Tag, & Zero-External-Dependency Scripts

- **Keputusan:**
  1. **Least-Privilege Permissions:**
     - `.github/workflows/release.yml`: top-level `contents: write` dan `pull-requests: read`; job `release` mendeklarasikan `contents: write`.
     - `.github/workflows/build.yml`: top-level `contents: read` (dilarang eskalasi ke `write`).
     - Dilarang menggunakan `pull_request_target` atau custom PAT untuk tag push di seluruh workflow.
  2. **Test & Build BEFORE Tag Push & Publish:** Tag git (`git tag -a` + `git push`) HANYA dieksekusi di Job `release` **setelah** static contract tests, `./gradlew testDebugUnitTest`, `./gradlew assembleRelease`, pembuatan `.sha256`, dan `generate_changelog.py` seluruhnya lulus.
  3. **Zero-Dependency Python Helper Scripts & Contract Tests:** `.github/scripts/*.py` dan `tests/test_*_contracts.py` hanya mengandalkan Python 3 standard library (dengan PyYAML bersifat opsional bila terpasang) agar cepat, deterministik, dan bebas *supply-chain risk*.

---

### ADR-005: Penyatuan Verifikasi SHA-256 & `softprops/action-gh-release@v2` ke Akhir Job `release` (2-Job Terpadu)

- **Konteks:** Pada `.github/workflows/release.yml` di branch `main`, terdapat 3 cacat kritis pada definisi job:
  1. Job `publish-release` mendeklarasikan `needs: verify-and-build`, padahal workflow hanya mendefinisikan job `prepare` dan `release` (menyebabkan error konfigurasi langsung di GitHub Actions).
  2. Job `publish-release` memakai `if: startsWith(github.ref, 'refs/tags/v')` yang memblokir publikasi rilis untuk merge PR ke `main`/`master` dan `workflow_dispatch`, merujuk `needs.prepare.outputs.*` tanpa `prepare` di `needs`, serta memakai `body_path: release-notes.md` tanpa meng-upload `release-notes.md` ke artifact.
  3. Job `release` meng-override `permissions` menjadi `contents: read` (menggagalkan `git push origin "refs/tags/$TAG"` dan publikasi rilis) serta menjalankan `python3 -m unittest discover -s tests -v` dua kali (step duplikat `Run static contract tests (QA & DevOps)` dan `Run static contract tests`).
- **Keputusan:**
  1. **Hapus job `publish-release` sepenuhnya** dan satukan step verifikasi checksum SHA-256 serta publikasi GitHub Release ke akhir job `release` (arsitektur 2-job: `prepare` -> `release`).
  2. **Permissions Job `release`:** Ubah `permissions` pada job `release` dari `contents: read` menjadi:
     ```yaml
     permissions:
       contents: write
     ```
     agar step `Create and push release tag` dan `Publish GitHub Release` (`softprops/action-gh-release@v2`) memiliki izin tulis yang diperlukan.
  3. **Trigger Guard Universal:** Job `release` tetap dijaga oleh `needs: prepare` dan `if: needs.prepare.outputs.should_release == 'true'` (tanpa filter `startsWith(github.ref, 'refs/tags/v')`), sehingga publikasi berjalan konsisten untuk:
     - `push` tag `v*`
     - merge PR ke `main`/`master`
     - `workflow_dispatch`
     dan dilewati sepenuhnya bila `should_release != 'true'` (**EC-03**).
  4. **Eliminasi Duplikasi Step:** Job `release` hanya menjalankan `python3 -m unittest discover -s tests -v` **tepat 1 kali** (hapus step duplikat kedua setelah `Set up Gradle`).
  5. **Urutan Step Wajib di Job `release`:**
     1. `Checkout repository` (`actions/checkout@v4`, `fetch-depth: 0`)
     2. `Run static contract tests` (`python3 -m unittest discover -s tests -v`) — tepat 1 kali
     3. `Set up JDK 21` & `Set up Gradle`
     4. `Run Android unit tests` (`./gradlew testDebugUnitTest --stacktrace`)
     5. `Decode release keystore (optional)` (`if [ -n "$FEURTOK_KEYSTORE_BASE64" ]`)
     6. `Build release APK` (`./gradlew assembleRelease -Pfeurtok.repo=${{ github.repository }} --stacktrace`)
     7. `Clean up decoded keystore` (`if: always()`)
     8. `Prepare release artifacts` (`FeurTok-${TAG}.apk` & `FeurTok-${TAG}.apk.sha256`)
     9. `Generate structured changelog` (`python3 .github/scripts/generate_changelog.py ... --output release-notes.md`)
     10. `Create and push release tag` (`if: needs.prepare.outputs.create_tag == 'true'`)
     11. `Verify artifact SHA-256 checksums`:
         ```yaml
         - name: Verify artifact SHA-256 checksums
           env:
             TAG: ${{ needs.prepare.outputs.tag }}
           run: sha256sum -c "FeurTok-${TAG}.apk.sha256"
         ```
     12. `Publish GitHub Release` (`softprops/action-gh-release@v2` dengan `tag_name`, `name`, `body_path: release-notes.md`, `prerelease`, `make_latest`, serta `files` berisi `FeurTok-${{ needs.prepare.outputs.tag }}.apk` dan `FeurTok-${{ needs.prepare.outputs.tag }}.apk.sha256`).
     13. *(Opsional Audit Artifact)* Step `actions/upload-artifact@v4` boleh dipertahankan di akhir job `release` (menyertakan `FeurTok-*.apk`, `FeurTok-*.apk.sha256`, dan `release-notes.md`, `retention-days: 14`) untuk arsip CI tanpa memengaruhi alur publikasi.
- **Trade-off (2-Job Terpadu vs 3-Job `publish-release`):**
  - *Pro:* Graf `needs` minimal (`prepare -> release`); nol overhead provisioning runner kedua dan transfer artifact transit (`release-notes.md`, APK, `.sha256`); file lokal `release-notes.md` dan checksum selalu sinkron langsung di runner yang sama; menghilangkan seluruh celah mismatch output antar-job.
  - *Kontra:* Tidak menggunakan GitHub Deployment Environment terpisah (`environment: production`) untuk manual approval sebelum publikasi. Bila suatu saat dibutuhkan manual approval gate, pola 3-job dapat diaktifkan kembali dengan `needs: [prepare, release]`, `if: needs.prepare.outputs.should_release == 'true'`, dan menyertakan `release-notes.md` dalam artifact upload.

---

### ADR-006: Kebijakan Concurrency Control pada `.github/workflows/build.yml` vs `.github/workflows/release.yml`

- **Konteks:** `.github/workflows/build.yml` belum memiliki blok `concurrency`, sehingga push commit atau update PR beruntun memicu banyak run paralel/antrean (*queued*) pada branch atau PR yang sama.
- **Keputusan:**
  1. Pada `.github/workflows/build.yml`, tambahkan blok top-level:
     ```yaml
     concurrency:
       group: build-${{ github.workflow }}-${{ github.ref }}
       cancel-in-progress: true
     ```
     dengan tetap mempertahankan `permissions: contents: read`.
  2. Pada `.github/workflows/release.yml`, tetap pertahankan blok top-level:
     ```yaml
     concurrency:
       group: release-feurtok
       cancel-in-progress: false
     ```
- **Trade-off:**
  - *Pro:* Commit baru pada PR/branch yang sama segera membatalkan build lama sehingga runner tidak menumpuk *queued*, sementara PR/branch berbeda tetap berjalan independen karena group memakai `github.workflow` dan `github.ref`. Sebaliknya, `release.yml` tetap antre secara sekuensial (`cancel-in-progress: false`) agar proses tag dan rilis tidak pernah terputus di tengah jalan maupun mengalami race condition penomoran SemVer.
  - *Kontra:* Run `build.yml` untuk commit intermediate yang langsung ditimpa commit baru akan berstatus *cancelled* (perilaku yang diinginkan pada CI).

---

### ADR-007: Spesifikasi Validator DAG Graf `needs` untuk Seluruh `.github/workflows/*.yml`

- **Konteks:** Cacat `needs: verify-and-build` sebelumnya lolos karena test suite tidak memvalidasi graf ketergantungan (`needs`) antar job pada file workflow. Selain itu, lingkungan sandbox maupun runner minimal bisa jadi tidak memiliki `PyYAML`.
- **Keputusan:** Menetapkan spesifikasi kontrak validator graf `needs` yang wajib diimplementasikan dan dijalankan di **kedua** suite (`tests/test_devops_contracts.py` dan `tests/test_qa_contracts.py`) untuk seluruh file `.github/workflows/*.yml`:
  1. **Discovery Dinamis:** Pindai semua file `sorted((ROOT / ".github" / "workflows").glob("*.yml"))` (dan pastikan daftar workflow tidak kosong, minimal memuat `build.yml` dan `release.yml`).
  2. **Parsing Graf `jobs -> needs` (`extract_workflow_job_needs(yaml_text: str) -> dict[str, list[str]]`):**
     - **Path PyYAML (jika `yaml` tersedia):** Parse via `yaml.safe_load(yaml_text)`, ambil mapping `jobs`, lalu normalkan `needs` per job:
       - absen / `None` -> `[]`
       - `str` -> `[needs.strip()]`
       - `list` -> `[str(item).strip() for item in needs]`
     - **Fallback Parser Python 3 Stdlib (wajib tersedia & diuji langsung untuk EC-06):**
       - Cari baris top-level `jobs:` (indentasi 0).
       - Deteksi setiap `job_id` pada level indentasi anak langsung pertama di bawah `jobs:` (abaikan baris kosong dan komentar `#`).
       - Di dalam setiap blok `job_id`, deteksi atribut `needs:` pada level properti job dan dukung ketiga sintaks valid GitHub Actions:
         1. Scalar string: `needs: prepare` (termasuk tanda kutip tunggal/ganda dan komentar inline `# ...`)
         2. Inline flow list: `needs: [prepare, release]`
         3. Multiline YAML sequence:
            ```yaml
            needs:
              - prepare
              - release
            ```
  3. **Algoritma Validasi DAG (`validate_needs_dag(job_needs: dict[str, list[str]], workflow_name: str = "<workflow>") -> list[str]`):**
     - Mengembalikan list string error (kosong `[]` berarti graf valid).
     - **Rule 1 — Non-empty jobs:** Jika `job_needs` kosong, laporkan error.
     - **Rule 2 — No Self-Dependency (EC-02):** Jika `dep == job_id`, tambahkan error eksplisit yang mencantumkan `workflow_name` dan `job_id`.
     - **Rule 3 — Target Existence / No Dangling Reference (EC-01):** Jika `dep not in job_needs`, tambahkan error eksplisit yang mencantumkan `workflow_name`, `job_id`, dan `dep`.
     - **Rule 4 — Acyclic Graph / Cycle Detection (EC-02):** Jalankan DFS 3-warna (`0 = unvisited`, `1 = visiting`, `2 = visited`) pada seluruh node `job_needs`. Jika ditemukan edge ke node berstatus `visiting`, rekonstruksi siklus (`a -> b -> a`) dan tambahkan error eksplisit.
  4. **Verifikasi Negatif Wajib:** Kedua test suite (atau minimal `test_qa_contracts.py` secara komprehensif + `test_devops_contracts.py` untuk sanity check) wajib menguji validator pada:
     - Dangling reference (`needs: verify-and-build`, `needs: [prepare, nonexistent]`) -> gagal dengan pesan error.
     - Self-dependency (`release -> release`) -> gagal dengan pesan error.
     - Circular dependency (`a -> b -> a`, `a -> b -> c -> a`) -> gagal dengan pesan error.
     - Fallback parser stdlib pada ketiga format `needs` (scalar, inline list, multiline list) -> hasil identik dan akurat tanpa `PyYAML`.
- **Trade-off:**
  - *Pro:* Menutup total celah referensi job invalid atau siklus `needs` di semua workflow (termasuk workflow baru yang ditambahkan di masa depan), deterministik 100% di sandbox tanpa dependensi eksternal.
  - *Kontra:* Fallback parser stdlib dirancang khusus untuk struktur standar GitHub Actions (`jobs:` -> `<job_id>:` -> `needs:`), bukan parser YAML spesifikasi penuh 1.2 (dimitigasi dengan tetap menggunakan `yaml.safe_load` sebagai primary path bila PyYAML terpasang).

---

## 3. Kontrak Antarmuka Script Helper (Tidak Berubah dari v1.0)

### 3.1 `.github/scripts/resolve_release.py`
Pure functions Python 3 stdlib yang di-import langsung oleh `unittest`:
- `SEMVER_TAG_RE`, `parse_gradle_version`, `parse_semver_tag`, `compute_next_tag`, `find_previous_tag`, `extract_merged_pr`, `resolve_release_context`, `write_github_outputs`.

### 3.2 `.github/scripts/generate_changelog.py`
Pure functions Python 3 stdlib yang di-import langsung oleh `unittest`:
- `categorize_commits`, `read_sha256_digest`, `render_changelog`.

*(Catatan: Kedua script tidak perlu dimodifikasi kecuali ditemukan bug selama verifikasi.)*

---

## 4. Parallel File Ownership Matrix

Untuk mencegah merge conflict dan menjaga batasan Non-Goal PRD (`proj-3a54c8a8`):

| Role | File yang Dimiliki (Write) | Aturan |
|---|---|---|
| `architect` | `ARCHITECTURE.md` | Sumber kebenaran kontrak arsitektur, ADR, dan spesifikasi validator DAG. |
| `devops` | `.github/workflows/release.yml`, `.github/workflows/build.yml`, `tests/test_devops_contracts.py`, `docs/devops/DEPLOYMENT_LOG.md` | Dilarang memodifikasi `app/**`, file Gradle, atau file milik `qa-tester`. |
| `qa-tester` | `tests/test_qa_contracts.py`, `docs/qa/QA_REPORT_RELEASE_WORKFLOW.md` | Dilarang memodifikasi `.github/workflows/*` atau kode produksi; hanya memverifikasi dan melaporkan temuan. |
| **Locked (Read-Only)** | `app/**`, `build.gradle.kts`, `gradle/**`, `settings.gradle.kts`, `.github/scripts/**`, `.github/release.yml` | Tidak disentuh pada proyek ini (Non-Goal PRD). |

---

## 5. Kontrak Pengujian Statis (Static Contract Test Matrix v2.0)

Seluruh pengujian dijalankan via `python3 -m unittest discover -s tests -v` (zero external pip dependency, 100% PASS). Test baru ditambahkan tanpa menghapus jaminan kontrak v1.0 (SemVer, `UpdateChecker.kt`, changelog 400-char preview, keystore guard, fork-PR safety).

| Target | Cakupan Verifikasi Wajib (`tests/test_devops_contracts.py` & `tests/test_qa_contracts.py`) |
|---|---|
| **AC-01** | `.github/workflows/release.yml` valid YAML, tidak memuat `verify-and-build` maupun guard `startsWith(github.ref, 'refs/tags/v')`, hanya memiliki 2 job (`prepare` -> `release`) dengan `if: needs.prepare.outputs.should_release == 'true'`, serta mempertahankan trigger `push.tags: ['v*']`, `push.branches: [main, master]`, dan `workflow_dispatch`. |
| **AC-02** | Job `release` pada `.github/workflows/release.yml` mendeklarasikan `permissions` dengan `contents: write` (bukan `contents: read`), sehingga step `Create and push release tag` dan `softprops/action-gh-release@v2` memiliki izin tulis yang sah. |
| **AC-03** | Step `python3 -m unittest discover -s tests -v` muncul tepat **1 kali** di dalam job `release` (duplikasi dihapus), dan urutan eksekusi tetap: static contract tests -> `./gradlew testDebugUnitTest` -> decode keystore -> `./gradlew assembleRelease` -> `.sha256` -> `generate_changelog.py` -> create/push tag -> `sha256sum -c` -> `softprops/action-gh-release@v2`. |
| **AC-04** | `.github/workflows/build.yml` memiliki blok `concurrency` dengan `group: build-${{ github.workflow }}-${{ github.ref }}` dan `cancel-in-progress: true` (serta tetap `permissions: contents: read`), sementara `release.yml` tetap mempertahankan `cancel-in-progress: false`. |
| **AC-05** | Kedua file `tests/test_devops_contracts.py` dan `tests/test_qa_contracts.py` memindai seluruh `.github/workflows/*.yml` dan memvalidasi graf `needs` DAG (keberadaan target job, no self-dependency, acyclic), dilengkapi unit test negatif, dan `python3 -m unittest discover -s tests -v` lulus 100%. |
| **AC-06** | Tidak ada satu pun file di bawah `app/` atau konfigurasi Gradle yang diubah. |
| **EC-01** | Validator graf `needs` menolak referensi job tak dikenal (`needs: verify-and-build`, `needs: [prepare, nonexistent]`). |
| **EC-02** | Validator graf `needs` menolak self-dependency (`release -> release`) dan siklus (`a -> b -> a` / `a -> b -> c -> a`). |
| **EC-03** | Publikasi `softprops/action-gh-release@v2` tidak dibatasi oleh `startsWith(github.ref, 'refs/tags/v')`; berjalan untuk tag `v*`, merge PR ke `main`/`master`, dan `workflow_dispatch` saat `should_release == 'true'`, dan dilewati saat `should_release != 'true'`. |
| **EC-04** | Guard least-privilege: job `release` memakai `contents: write`, `build.yml` tetap `contents: read`, tidak ada `pull_request_target` atau secret echo di seluruh workflow. |
| **EC-05** | Guard concurrency: `build.yml` memakai `cancel-in-progress: true` dengan `github.workflow` + `github.ref`; `release.yml` memakai `cancel-in-progress: false`. |
| **EC-06** | Guard duplikasi step (job `release` memiliki tepat 1 step `unittest discover -s tests`) & fallback parser graf `needs` Python 3 stdlib teruji langsung pada scalar, inline list, dan multiline list tanpa `PyYAML`. |
