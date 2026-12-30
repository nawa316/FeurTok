# Architecture Specification: FeurTok GitHub Actions Release Workflow

**Proyek:** FeurTok (`proj-3afe50ff`)  
**Versi Dokumen:** 1.0  
**Author:** System Architect / Tech Lead  
**Referensi:** [PRD.md](./PRD.md), [app/build.gradle.kts](./app/build.gradle.kts), [UpdateChecker.kt](./app/src/main/java/com/feurtok/app/update/UpdateChecker.kt)  

---

## 1. Ringkasan Arsitektur

Dokumen ini menetapkan arsitektur pipeline CI/CD rilis otomatis berbasis **GitHub Actions** untuk repositori **FeurTok** agar mendukung:
1. **Tag-based Release** (`push` tag SemVer `v*`).
2. **Merged Pull Request Release** (otomatis mendeteksi PR yang di-merge ke `main`/`master`, menentukan tag SemVer deterministik, membangun Release APK + SHA-256, menyusun changelog terstruktur, membuat tag, dan mempublikasikan GitHub Release dalam satu run terpadu).
3. **Manual Release** (`workflow_dispatch` dengan input opsional `tag` dan `prerelease`).
4. **Static Contract Test Suite** (Python `unittest` berbasis standard library) yang terintegrasi ke `.github/workflows/build.yml` dan `.github/workflows/release.yml` sebagai gerbang verifikasi pertama (mengikuti pola *episodic memory* `ep-7a939c2e`).

### Diagram Alur Pipeline (`release.yml`)

```mermaid
flowchart TD
    T1["push: tags 'v*'"] --> J1
    T2["push: branches [main, master]"] --> J1
    T3["workflow_dispatch (tag?, prerelease?)"] --> J1

    subgraph J1["Job 1: prepare (concurrency: release-feurtok, cancel-in-progress: false)"]
        C1["Checkout (fetch-depth: 0)"] --> S1["Run Static Contract Tests (python3 -m unittest)"]
        S1 --> R1["resolve_release.py: Deteksi Event, Validasi Merged PR, & Resolusi Tag SemVer"]
    end

    R1 -->|should_release == false| SKIP["Skip Release (EC-01 / Non-PR Push / Already Tagged)"]
    R1 -->|should_release == true| J2

    subgraph J2["Job 2: release (needs: prepare)"]
        C2["Checkout (fetch-depth: 0) + Setup JDK 21 + Setup Gradle"] --> UT["./gradlew testDebugUnitTest --stacktrace"]
        UT --> KS["Decode Keystore Opsional (EC-04: Fallback Debug Signing)"]
        KS --> BUILD["./gradlew assembleRelease -Pfeurtok.repo=..."]
        BUILD --> ART["Package FeurTok-<tag>.apk & FeurTok-<tag>.apk.sha256"]
        ART --> CL["generate_changelog.py -> release-notes.md"]
        CL --> TAG{"create_tag == true?"}
        TAG -->|Yes| PTAG["git tag -a <tag> & git push origin refs/tags/<tag> (GITHUB_TOKEN)"]
        TAG -->|No| PUB
        PTAG --> PUB["softprops/action-gh-release@v2 (body_path: release-notes.md + APK + SHA-256)"]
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
  4. Jika PR ditutup tanpa di-merge (`merged == false`), GitHub **tidak** memicu event `push` ke `main`/`master`, dan bahkan jika payload PR non-merged diuji pada script resolver, guard eksplisit mengembalikan `should_release=false` (memenuhi **EC-01**).
  5. Jika `HEAD` sudah memiliki tag `v*` (`git tag --points-at HEAD 'v*'`), resolver mengembalikan `should_release=false` untuk mencegah rilis ganda pada commit yang sama (**EC-05**).
- **Trade-off:**
  - *Pro:* Berfungsi identik untuk **same-repo PR maupun fork PR** (keduanya mendapat `contents: write` dan `FEURTOK_KEYSTORE_*` secrets setelah merge); 100% aman karena hanya mengeksekusi kode yang sudah di-merge ke branch utama; mendukung Merge Commit, Squash Merge, dan Rebase Merge; nol risiko double-release karena pembuatan tag & publikasi terjadi di run yang sama dan `GITHUB_TOKEN` tag push tidak mentrigger ulang `on.push.tags`.
  - *Kontra:* Direct commit ke `main`/`master` tanpa PR tidak otomatis merilis APK (disengaja sesuai permintaan user; direct commit tetap bisa dirilis via push tag `v*` atau `workflow_dispatch`).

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
     - **Tag Push (`refs/tags/v*`):** Gunakan `GITHUB_REF_NAME` apa adanya setelah validasi regex SemVer. `create_tag=false`, `is_prerelease=(' - ' in tag)` (tepatnya `'-' in tag`).
     - **Merged PR Push (`refs/heads/main` atau `refs/heads/master`):**
       1. Baca `versionName` dari `app/build.gradle.kts` (`versionName\s*=\s*"(\d+\.\d+\.\d+)"`) -> `gradle_ver = (M, m, p)`.
       2. Kumpulkan seluruh tag git yang cocok `^v(\d+)\.(\d+)\.(\d+)$` -> cari tuple maksimum `max_tag_ver`.
       3. Jika belum ada tag SemVer sama sekali (**EC-03**): `target_ver = gradle_ver`.
       4. Jika `gradle_ver > max_tag_ver` (maintainer menaikkan `versionName` di PR): `target_ver = gradle_ver`.
       5. Jika `gradle_ver <= max_tag_ver` (tag `v<versionName>` sudah ada — **EC-02**): `target_ver = (max_tag_ver[0], max_tag_ver[1], max_tag_ver[2] + 1)`.
       6. `tag = f"v{target_ver[0]}.{target_ver[1]}.{target_ver[2]}"`, `create_tag=true`, `is_prerelease=false`.
     - **Manual `workflow_dispatch`:**
       - Jika input `tag` diisi: validasi regex SemVer; `create_tag = (tag not in existing_tags)`.
       - Jika input `tag` kosong: gunakan algoritma otomatis `gradle_ver` vs `max_tag_ver` di atas dengan `create_tag=true`.
       - `is_prerelease = input_prerelease or ('-' in tag)`.
  3. **Tidak memodifikasi `app/build.gradle.kts` di dalam CI:** Pipeline tidak melakukan auto-commit ke `main` agar tidak memicu commit loop dan menjaga Non-Goals PRD. Maintainer dapat menaikkan `versionName`/`versionCode` secara eksplisit di PR saat merilis minor/major baru.
- **Trade-off:**
  - *Pro:* Tag selalu valid bagi `UpdateChecker.kt`, tidak pernah gagal karena `tag already exists`, dan bebas dari auto-commit CI yang mengotori riwayat git.
  - *Kontra:* Jika maintainer tidak menaikkan `versionName` di `app/build.gradle.kts` sebelum PR di-merge, `BuildConfig.VERSION_NAME` di dalam APK tetap mengikuti nilai terakhir di Gradle sementara tag GitHub Release naik patch (`v0.1.6`), sehingga pengguna versi lama tetap terdeteksi mendapat update oleh `UpdateChecker.kt` (nilai `remoteTag > localVersion`).

---

### ADR-003: Desain Changelog Terstruktur, `.github/release.yml`, & UX `UpdateChecker.kt`

- **Konteks:** `UpdateChecker.kt` memotong `release.body` pada **400 karakter pertama** (`release.notes.trim().take(400)`) untuk ditampilkan di dialog in-app update.
- **Keputusan:**
  1. Menyediakan `.github/release.yml` sebagai konfigurasi resmi kategorisasi release notes GitHub:
     - `🚀 Features` (`labels: [feature, enhancement]`)
     - `🐛 Bug Fixes` (`labels: [bug, fix]`)
     - `🔧 CI/CD & Maintenance` (`labels: [ci, chore, maintenance, dependencies]`)
     - `📚 Documentation` (`labels: [documentation, docs]`)
     - `✨ Other Changes` (`labels: ["*"]`)
     - `exclude`: `labels: [ignore-for-release]`, `authors: [dependabot, renovate]`
  2. Menyediakan script deterministik `.github/scripts/generate_changelog.py` (Python 3 stdlib only, dijalankan dengan `fetch-depth: 0`) yang menghasilkan file `release-notes.md` berstruktur:
     1. **Highlight Triggering PR** (jika dipicu dari merge PR): `#<num> <title> (@<author>)` tepat di bagian atas agar langsung terbaca dalam 400 karakter pertama `UpdateChecker.kt`.
     2. **Categorized Changes** (berdasarkan Conventional Commits `feat`, `fix`, `ci`/`chore`/`build`/`refactor`/`perf`/`test`, `docs`, dan fallback `Other Changes`) dari rentang `<previous_tag>..HEAD` (atau seluruh commit hingga `HEAD` bila `previous_tag` kosong — **EC-03**).
     3. **Artifacts & Verification**:
        - Nama APK: `FeurTok-<tag>.apk`
        - File checksum: `FeurTok-<tag>.apk.sha256`
        - Nilai hash `SHA-256` aktual (dibaca dari file `.sha256`)
        - Status signing: `Signed with release keystore` atau `Debug-signed fallback (no release keystore configured)` (**EC-04**; dilarang mencetak nilai secret).
     4. **Full Changelog Link**: `https://github.com/<repo>/compare/<previous_tag>...<tag>` (hanya jika `previous_tag` ada).
  3. `softprops/action-gh-release@v2` menggunakan `body_path: release-notes.md`, `tag_name`, `name`, `prerelease`, dan `make_latest`.

---

### ADR-004: Keamanan, Concurrency, Urutan Build-Test-Tag, & Zero-External-Dependency Scripts

- **Keputusan:**
  1. **Least-Privilege Permissions:** Top-level `permissions:` eksplisit hanya `contents: write` dan `pull-requests: read`.
  2. **Global Release Concurrency:**
     ```yaml
     concurrency:
       group: release-feurtok
       cancel-in-progress: false
     ```
     Menjamin dua PR yang di-merge berdekatan mengantre secara sekuensial sehingga tidak terjadi race condition penomoran tag.
  3. **Test & Build BEFORE Tag Push:** Tag git (`git tag -a` + `git push`) HANYA dieksekusi di Job `release` **setelah** static contract tests, `./gradlew testDebugUnitTest`, dan `./gradlew assembleRelease` seluruhnya lulus. Mencegah orphan tag saat build gagal.
  4. **Zero-Dependency Python Helper Scripts:** `.github/scripts/resolve_release.py` dan `.github/scripts/generate_changelog.py` hanya memakai Python 3 standard library agar cepat, deterministik, bebas *supply-chain risk*, dan dapat langsung di-import oleh `unittest` lokal.
  5. **Integrasi `build.yml`:** Menambahkan step `Run static contract tests` (`python3 -m unittest discover -s tests -v`) di `.github/workflows/build.yml` sebelum `./gradlew testDebugUnitTest`.

---

## 3. Kontrak Antarmuka Script Helper

### 3.1 `.github/scripts/resolve_release.py`

Harus menyediakan fungsi murni (*pure functions*) yang dapat di-import langsung oleh `unittest`, plus CLI entrypoint:

- `SEMVER_TAG_RE`: regex `^v(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-[0-9A-Za-z.-]+)?$`
- `parse_gradle_version(gradle_content: str) -> tuple[int, int, int]`
- `parse_semver_tag(tag: str) -> tuple[int, int, int] | None`
- `compute_next_tag(gradle_version: tuple[int, int, int], existing_tags: list[str]) -> str`
- `find_previous_tag(existing_tags: list[str], current_tag: str | None = None) -> str | None`
- `extract_merged_pr(pulls_payload: list[dict], target_branch: str) -> dict | None`
  - Mengembalikan PR pertama yang memiliki `merged_at` truthy (atau `merged is True`) **dan** `base.ref == target_branch`; mengembalikan `None` jika tidak ada (memastikan **EC-01**).
- `resolve_release_context(...) -> dict` mengembalikan key wajib:
  - `should_release` (`bool`), `reason` (`str`), `tag` (`str`), `create_tag` (`bool`), `previous_tag` (`str`), `is_prerelease` (`bool`), `pr_number` (`str`), `pr_title` (`str`), `pr_author` (`str`), `pr_url` (`str`).
- **CLI Usage:** Menulis output ke `$GITHUB_OUTPUT` (jika env var tersedia) atau stdout dalam format `key=value`.

### 3.2 `.github/scripts/generate_changelog.py`

Harus menyediakan fungsi murni yang dapat di-import oleh `unittest`, plus CLI entrypoint:

- `categorize_commits(commits: list[dict]) -> dict[str, list[dict]]`
  - Kategori output: `"Features"`, `"Bug Fixes"`, `"CI/CD & Maintenance"`, `"Documentation"`, `"Other Changes"`.
- `render_changelog(tag: str, previous_tag: str | None, commits: list[dict], repo: str, apk_filename: str, sha256_value: str, signing_status: str, pr_info: dict | None = None) -> str`
  - Wajib aman ketika `previous_tag` adalah `None` atau `""` (**EC-03**).
  - Wajib aman ketika `commits` kosong (menampilkan fallback message yang rapi).
  - Wajib mencantumkan `apk_filename`, `apk_filename + ".sha256"`, `sha256_value`, dan `signing_status`.
- **CLI Usage:**
  ```bash
  python3 .github/scripts/generate_changelog.py \
    --tag "$TAG" \
    --previous-tag "$PREVIOUS_TAG" \
    --repo "$GITHUB_REPOSITORY" \
    --apk-file "FeurTok-${TAG}.apk" \
    --sha256-file "FeurTok-${TAG}.apk.sha256" \
    --signing-status "$SIGNING_STATUS" \
    --pr-number "$PR_NUMBER" \
    --pr-title "$PR_TITLE" \
    --pr-author "$PR_AUTHOR" \
    --pr-url "$PR_URL" \
    --output release-notes.md
  ```

---

## 4. Parallel File Ownership Matrix

Untuk mencegah merge conflict antar role selama fase implementasi dan verifikasi:

| Role | File yang Dimiliki (Write) | Aturan |
|---|---|---|
| `architect` | `ARCHITECTURE.md` | Sumber kebenaran kontrak arsitektur. |
| `devops` | `.github/workflows/release.yml`, `.github/workflows/build.yml`, `.github/release.yml`, `.github/scripts/resolve_release.py`, `.github/scripts/generate_changelog.py`, `README.md`, `tests/test_devops_contracts.py`, `docs/devops/DEPLOYMENT_LOG.md` | Dilarang memodifikasi `app/**` atau file milik `qa-tester`. |
| `qa-tester` | `tests/test_qa_contracts.py`, `docs/qa/QA_REPORT_RELEASE_WORKFLOW.md` | Dilarang memodifikasi workflow/script produksi; hanya memverifikasi dan melaporkan temuan. |
| **Locked (Read-Only)** | `app/**`, `build.gradle.kts`, `gradle/**`, `settings.gradle.kts` | Tidak disentuh pada proyek ini (Non-Goal PRD). |

---

## 5. Kontrak Pengujian Statis (Static Contract Test Matrix)

Seluruh pengujian dijalankan via `python3 -m unittest discover -s tests -v` (zero external pip dependency — jika PyYAML tidak terpasang di sandbox, test harus memiliki fallback parser/validator atau validasi struktural yang andal tanpa gagal import).

| Target | Cakupan Verifikasi Wajib (`tests/test_devops_contracts.py` & `tests/test_qa_contracts.py`) |
|---|---|
| **AC-01** | `.github/workflows/release.yml` valid sintaks, memiliki trigger `push.tags: ['v*']`, `push.branches: [main, master]`, dan `workflow_dispatch`. |
| **AC-02** | Semua step `actions/checkout@v4` di `release.yml` menyertakan `fetch-depth: 0`. |
| **AC-03** | `.github/release.yml` ada dan memuat kategori perubahan (`Features`, `Bug Fixes`, `CI/CD & Maintenance`, `Other Changes`); `generate_changelog.py` menghasilkan markdown berisi kategori perubahan + `FeurTok-<tag>.apk` + nilai `SHA-256`. |
| **AC-04** | `resolve_release.py` menghasilkan tag `v<major>.<minor>.<patch>` yang lolos aturan `UpdateChecker.kt` (`parseSemver`/`isNewerVersion`), memakai `versionName` Gradle jika lebih baru, dan auto-increment patch jika tag sudah ada. |
| **AC-05** | `release.yml` & `build.yml` menjalankan `python3 -m unittest discover -s tests -v`; `release.yml` menjalankan `./gradlew testDebugUnitTest` sebelum `./gradlew assembleRelease`, menghasilkan `FeurTok-<tag>.apk` + `.sha256`, membuat tag setelah build sukses, dan melampirkannya pada `softprops/action-gh-release@v2`. |
| **AC-06** | `permissions` eksplisit (`contents: write`, `pull-requests: read`), `concurrency` (`cancel-in-progress: false`), dan `README.md` mendokumentasikan alur tag release, PR-merge release, serta secrets keystore opsional. |
| **EC-01** | Simulasi PR ditutup tanpa di-merge (`merged_at: null`, `merged: false`) dan direct non-PR push -> `resolve_release_context()` mengembalikan `should_release == False`. |
| **EC-02** | Simulasi duplicate tag (`versionName = 0.1.5`, existing tags `["v0.1.4", "v0.1.5"]`) -> `compute_next_tag()` mengembalikan `"v0.1.6"` (bukan error duplicate). |
| **EC-03** | Simulasi rilis pertama (`existing_tags = []`, `previous_tag = None`) -> `compute_next_tag()` mengembalikan `"v0.1.5"` dan `render_changelog()` tetap sukses tanpa crash/link compare rusak. |
| **EC-04** | Simulasi `FEURTOK_KEYSTORE_BASE64` kosong -> step keystore di `release.yml` memiliki guard `if [ -n "$FEURTOK_KEYSTORE_BASE64" ]`, tidak mencetak secret, dan `render_changelog()` menampilkan status fallback debug signing. |
| **EC-05** | Simulasi `HEAD` sudah bertag `v0.1.5` pada branch push -> `should_release == False`; tidak ada `pull_request_target` di workflow; tidak ada pemakaian PAT untuk tag push yang bisa memicu loop. |
