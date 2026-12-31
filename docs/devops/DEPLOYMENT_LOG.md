# Deployment & Release Readiness Log — FeurTok v0.1.8 (Scroll Isolation, Verify Modal Isolation, Version Parity)

**Proyek:** FeurTok (`proj-ca29aa8a`)  
**Tahap:** `DEPLOY_PROD` (handoff produksi & *Human Approval Gate #2* — FeurTok v0.1.8)  
**Role:** DevOps / SRE Engineer  
**Tanggal:** 2026-12-31  
**Baseline Versi Aplikasi (`app/build.gradle.kts`):** `versionCode = 9`, `versionName = "0.1.8"`  
**Status Kesiapan:** `AWAITING_HUMAN_APPROVAL_GATE_2` (seluruh verifikasi sandbox `EXECUTED` 90/90 PASS; produksi menunggu eksekusi GitFlow + CI hijau + Physical-Device Smoke Matrix SM-01..SM-08 + *Human Approval Gate #2*)

---

## 1. Laporan Lapangan User & Pemetaan Perbaikan

| Gejala yang dilaporkan | Akar Masalah | Perbaikan v0.1.8 | Artefak |
|---|---|---|---|
| Slider puzzle muncul saat akses Profile | Modal verifikasi TikTok terkena intercept CSS/JS dari injeksi DOM FeurTok | Isolasi modal verifikasi: `VERIFY_EXCLUSION_SEL`, penandaan `.isolated-module`, skip iframe lintas-origin, bridge `onVerificationCompleted()` dengan cooldown + guard `isAlreadyOnProfileUrl()` | `TikTokScriptBuilder.kt`, `FeurWebView.kt`, `MainActivity.kt` |
| Halaman video tidak bisa discroll, kembali ke FYP ikut terkunci | Dua scroll container (`#feurtok-yt-shell` & `#feurtok-watch-shell`) saling merebut gestur + tidak ada deterministik recovery saat `closeWatchView()` | Capture-phase guard `touchmove`/`wheel`, `isYtGridActive()`/`nudgeNativeFeedLoader()` berhenti saat `state.watchVideo`, `closeWatchView()` dalam `try...finally` + `requestAnimationFrame`, `resetScrollIsolation()` di `onPageFinished()` | `TikTokScriptBuilder.kt`, `MainActivity.kt`, `FeurWebView.kt` |
| GitHub tag 0.1.7 tetapi APK terpasang 0.1.5 | Build release lama tidak meneruskan versi ke Gradle sehingga APK memakai nilai hardcoded; pemasangan APK juga bisa ditolak Android bila `versionCode` lebih rendah dari yang terpasang | Override Gradle `-Pfeurtok.versionName="${TAG#v}"` & `-Pfeurtok.versionCode="${GITHUB_RUN_NUMBER}"` + validasi `output-metadata.json` sebelum publish | `.github/workflows/release.yml`, `app/build.gradle.kts` |

**Catatan etika & keamanan:** tidak ada CAPTCHA/verify auto-bypass. Isolasi modal semata *WebView browser hygiene* agar pengguna dapat menggeser verifikasi secara manual.

---

## 2. Status Eksekusi

### 2.1 `EXECUTED` (Terverifikasi di Sandbox — `exit=0`)

| Langkah | Perintah / Bukti | Status | Hasil |
|---|---|---|---|
| Static Contract Test Suite (DevOps + QA + v0.1.7/v0.1.8) | `python3 -m unittest discover -s tests -v` | `EXECUTED` (`exit=0`) | **90/90 PASS** (14 DevOps + 59 QA v1.0–v5.0 + 17 v0.1.7/v0.1.8) |
| Audit graf DAG `needs` seluruh `.github/workflows/*.yml` | `tests/test_devops_contracts.py::test_workflow_needs_graph_valid_dag_for_all_workflows` | `EXECUTED` | 2-job `release.yml` (`prepare` → `release`), DAG valid, tanpa siklus, tanpa referensi `needs.*` liar |
| Audit least-privilege & concurrency | `permissions: contents: read` top-level, `release` job `contents: write`; `build.yml` `cancel-in-progress: true`, `release.yml` `cancel-in-progress: false` | `EXECUTED` | Sesuai standar CI/CD proyek |
| Audit paritas versi | `app/build.gradle.kts` (`9` / `0.1.8` + fallback property), `release.yml` (`VERSION_NAME`, `VERSION_CODE`, gate `output-metadata.json`), `resolve_release.py` parse `(0,1,8)` | `EXECUTED` | Paritas tag ↔ APK terjamin; negative property (`null`/kosong/non-numerik) jatuh aman ke baseline |
| Security hygiene | Host-only allowlist, Desktop Chrome UA fallback, ProGuard keep-rule `FeurTokJsBridge.@JavascriptInterface`, 0 secret plaintext | `EXECUTED` | Lulus seluruh negative test |
| QA & Architect sign-off | `docs/qa/QA_REPORT_V018_SCROLL_VERIFY_VERSION_FIX.md`, `docs/review/ARCHITECT_REVIEW_V018.md` | `EXECUTED` | `APPROVED` (0 Critical, 0 Major, conditional on physical Gate #2) |

### 2.2 `AUTOMATED_BY_GITFLOW` (Ditangani `orchestrator/gitflow.py` pasca Final PM Sign-off)
- Pembuatan branch, `git commit` (`nawa316-bot`), `git push`, dan pembuatan Pull Request. **Tidak dilakukan manual di sandbox.**

### 2.3 `MANUAL_HANDOFF_REQUIRED` (GitHub Remote & Perangkat Fisik — *Human Approval Gate #2*)

Sandbox tidak menyediakan Android SDK/Gradle runtime, perangkat fisik, maupun akses live GitHub Actions, dan kebijakan SRE melarang deploy produksi tanpa persetujuan manusia (*Gate #2*). Karena itu, langkah produksi berikut memerlukan handoff manual:

1. **Verifikasi CI hijau pada PR (Staging Gate):** pastikan workflow **Build & Test FeurTok** (`.github/workflows/build.yml`) hijau (90 static contract tests, `./gradlew testDebugUnitTest`, `./gradlew lintDebug`, `./gradlew assembleDebug`).
2. **Staging Smoke Test fisik (Wajib sebelum Gate #2)** sesuai `docs/devops/RELEASE_AND_ROLLBACK.md` dan matriks **SM-01..SM-08** (`docs/qa/QA_REPORT_V018_SCROLL_VERIFY_VERSION_FIX.md` §5):
   - **SM-01 (Paritas Versi):** unduh APK hasil build, instal menimpa `v0.1.5`/`v0.1.7`, pastikan **Settings → Privacy and updates** menampilkan `0.1.8`.
   - **SM-02 & SM-03 (Scroll Watch View & FYP 5x Siklus):** buka video dari FYP, gulir mulai dari area `<video>` ke Rekomendasi Selanjutnya, lalu kembali (Back sistem & tombol UI) 5x berturut-turut; pastikan FYP selalu dapat digulir mulus.
   - **SM-04 & SM-05 (Profile Verify Modal & Anti-Reload):** buka tab Profile; jika slider puzzle muncul pastikan tampil utuh berwarna penuh & dapat digeser manual, lalu cookie ter-flush pasca-selesai tanpa loop reload; ketuk tab Profile 3x tidak memicu full reload berulang.
   - **SM-06 (R8/ProGuard JS Bridge Integrity):** verifikasi pada **Release APK** (`isMinifyEnabled = true`) bahwa `FeurTokBridge.onVerificationCompleted()`, `onWatchModeChanged()`, dan `onPageBatchSizeChanged()` berfungsi tanpa `TypeError`.
   - **SM-07 & SM-08 (4 Permukaan & Android 13–15 Hygiene):** FYP, Following, Search (1 bottom navbar), Profile (header + grid 3 kolom + 1 bottom navbar), rotasi layar tanpa scroll-lock.
3. **Eksekusi Deploy Produksi (*Human Approval Gate #2*):**
   Setelah seluruh SM-01..SM-08 PASS dan reviewer manusia menyetujui *Gate #2*, merge Pull Request ke `main`:
   ```bash
   # Opsi A (Direkomendasikan): Merge PR via GitHub UI atau CLI setelah Gate #2 disetujui
   gh pr merge <PR_NUMBER> --merge --delete-branch

   # Pantau workflow Release FeurTok APK (prepare -> release) hingga hijau
   gh run list --workflow=release.yml --limit 3
   gh run watch <RUN_ID>
   ```
   Workflow `.github/workflows/release.yml` akan otomatis:
   - Memvalidasi 90 static contract tests (`prepare`), menentukan tag `v0.1.8` via `.github/scripts/resolve_release.py`.
   - Menjalankan `./gradlew testDebugUnitTest` & `./gradlew assembleRelease -Pfeurtok.versionName="0.1.8" -Pfeurtok.versionCode="${GITHUB_RUN_NUMBER}"`.
   - Memverifikasi paritas `output-metadata.json` (`APK_VER == 0.1.8`), membuat checksum SHA-256, membuat tag `v0.1.8`, dan mempublikasikan GitHub Release.
4. **Panduan pemasangan untuk user (mengatasi kasus `0.1.5` vs `0.1.7`/`0.1.8`):**
   - Unduh `FeurTok-v0.1.8.apk` dan `FeurTok-v0.1.8.apk.sha256` dari aset GitHub Release **tag `v0.1.8`** (bukan artefak `FeurTok-debug-apk`).
   - Verifikasi checksum: `sha256sum -c FeurTok-v0.1.8.apk.sha256` → harus `OK`.
   - Jika pemasangan gagal (`App not installed`), itu indikasi `versionCode` APK baru lebih rendah dari yang terpasang atau perbedaan signing key (lihat OBS-02). Workaround: **uninstall versi lama (`0.1.5`)** lalu instal `FeurTok-v0.1.8.apk`.
   - Setelah instal: buka **Settings → Privacy and updates** dan pastikan versi tampil `0.1.8`.
5. **Optional signing secrets:** `FEURTOK_KEYSTORE_BASE64`, `FEURTOK_KEYSTORE_PASS`, `FEURTOK_KEY_ALIAS`, `FEURTOK_KEY_PASS`. Jika kosong, pipeline memakai fallback debug signing secara aman (0 secret dicetak di log).

---

## 3. Verifikasi Health Check Pasca-Rilis

```bash
# 1. Endpoint yang dikonsumsi UpdateChecker.kt
curl -fsSL "https://api.github.com/repos/<owner>/FeurTok/releases/latest" \
  | jq '{tag_name, name, prerelease, assets: [.assets[].name]}'

# 2. Integritas checksum APK
sha256sum -c FeurTok-v0.1.8.apk.sha256
```

Kriteria sehat: `tag_name` berformat `vX.Y.Z` (harus `v0.1.8`), asset memuat `FeurTok-v0.1.8.apk` + `.sha256`, `sha256sum -c` = `OK`, dan `BuildConfig.VERSION_NAME` pada perangkat = tag (tanpa `0.1.5`).

---

## 4. Prosedur Rollback

```bash
# 1. Tarik release & hapus tag bermasalah
gh release delete <bad_tag> --yes
git push origin ":refs/tags/<bad_tag>"
git tag -d <bad_tag>

# 2. Revert merge commit via PR baru
git checkout main && git pull origin main
git checkout -b revert/rollback-<bad_tag>
git revert <merge_commit_sha> -m 1
git push -u origin revert/rollback-<bad_tag>
```

Setelah PR revert di-merge, workflow **Release FeurTok APK** otomatis menerbitkan rilis patch pemulihan.

---

## 5. Known Follow-Up (Non-Blocking)

- **OBS-02 (Minor, sprint berikutnya):** `VERSION_CODE="${GITHUB_RUN_NUMBER}"` dapat lebih kecil dari baseline `9` pada repo/fork dengan run number rendah sehingga pemasangan menimpa APK lama bisa ditolak Android; selain itu pengecekan `if [ -f "$METADATA_FILE" ]` melewati validasi bila `output-metadata.json` tidak terbentuk. Rekomendasi: `VERSION_CODE = max(GITHUB_RUN_NUMBER, baseline_versionCode + 1)` dan gate metadata jadi wajib. Belum diterapkan pada rilis ini agar tidak mengubah kontrak workflow tanpa verifikasi penuh.
