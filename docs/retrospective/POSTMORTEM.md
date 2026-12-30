# Post-Mortem & Retrospective Report — FeurTok (`proj-44a26f0f`)

- **Tanggal:** 2026-12-31
- **Proyek:** FeurTok (`proj-44a26f0f`) — UI/UX Bug Fixes & Apple Liquid Glass Dark Mode Redesign
- **Kurator:** Knowledge Curator (Meta-Learner)
- **Branch Kerja:** `feat/liquid-glass-profile-scroll-fix`

---

## 1. Ringkasan Eksekutif & Metrik Proyek

Seluruh kebutuhan fungsional dan visual utama pada `PRD.md` (US-1..US-3, AC-01..AC-09, EC-01..EC-05) berhasil diimplementasikan secara paralel tanpa konflik file berkat *Parallel File Ownership Matrix* di `docs/ARCHITECTURE.md`. Verifikasi kontrak otomatis lulus 100%, namun eksekusi final git (`commit`, `push`, dan `gh pr create`) terhambat oleh konfigurasi identitas git dan batasan kebijakan sandbox.

| Metrik | Nilai Aktual | Bukti / Sumber |
|---|---|---|
| Scope Deliverables | 3/3 User Stories (US-1, US-2, US-3) + 5/5 Edge Cases (EC-01..EC-05) | `PRD.md`, `docs/ARCHITECTURE.md`, `docs/DESIGN.md` |
| Static Contract Tests | **18/18 PASS** (12 QA + 6 DevOps) dalam `0.005s` | `python3 -m unittest discover -s tests -v` (`exit=0`) |
| Staged Workspace Files | 18 file (13 modified, 5 added) pada branch `feat/liquid-glass-profile-scroll-fix` | `git status --short` (`exit=0`) |
| Git Commit Status | **BLOCKED (`exit=128`)** — `Author identity unknown` | Output `git commit` sandbox |
| Git Push & PR Creation | **BLOCKED (`exit=126`)** — `SANDBOX_DENIED` (`git push`, `gh`) | Output `git push` & `gh pr create` sandbox |
| QA Reject Rate (Retrospective) | 0 | `Retry count: 0` |

---

## 2. Apa yang Berjalan Baik (Wins)

1. **Parallel File Ownership Matrix (`docs/ARCHITECTURE.md`):** Pemisahan kepemilikan file secara eksplisit antara `ui-ux`, `frontend`, dan `mobile` menghilangkan risiko *merge conflict* saat implementasi paralel.
2. **Two-Layer Defense & Render-Signature Diffing (`TikTokScriptBuilder.kt`):** Mengatasi kerapuhan DOM pihak ketiga TikTok dengan kombinasi CSS + `window.getComputedStyle(el)` + deteksi geometris left-rail, serta menghilangkan FYP scroll-lock via `lastShellSignature`, `lastWatchSignature`, `savedGridScrollTop`, dan `releaseVideoElement()`.
3. **API 26–35 Safety & WCAG AA Verification (`MonochromeTokens.kt`, `tests/test_qa_contracts.py`):** Seluruh panggilan API 28+ (`Build.VERSION_CODES.P`) dan API 31+ (`Build.VERSION_CODES.S`) dibungkus guard, disertai pengujian kontras WCAG AA terprogram di `test_ac09_wcag_aa_contrast_ratios`.
4. **Static Contract Test Pattern (Pola Sukses >= 2 Proyek, ref `ep-7ed12665`):** 18 test Python (`tests/test_qa_contracts.py` & `tests/test_devops_contracts.py`) menutup celah verifikasi lokal saat Android SDK/Gradle tidak tersedia di sandbox, sekaligus terintegrasi sebagai langkah pertama di `.github/workflows/build.yml` dan `.github/workflows/release.yml`.

---

## 3. Analisis Akar Masalah (5 Whys Ringkas)

### Insiden A (Major): `git commit` Gagal di Sandbox (`exit=128`)
- **Gejala:** `git commit -m "feat(ui): ..."` gagal dengan `Author identity unknown` (`fatal: unable to auto-detect email address`). Seluruh 18 file tetap berada dalam status *staged* (`git status --short`) tanpa commit hash.
- **Akar Masalah:** Lingkungan sandbox tidak memiliki konfigurasi global `user.name`/`user.email`, dan langkah DevOps tidak mengecek atau menyertakan identitas lokal (`git -c user.name=... -c user.email=... commit ...`) sebelum commit.
- **Tahap Pencegahan:** **DevOps** — sebelum menjalankan `git commit`, wajib cek `git config user.name` / `user.email` atau gunakan opsi `-c` repo-lokal, lalu verifikasi `git rev-parse --short HEAD`.

### Insiden B (Major): `git push` dan `gh pr create` Diblokir Sandbox (`exit=126`) + Drift di `DEPLOYMENT_LOG.md`
- **Gejala:** `git push` (`SANDBOX_DENIED: Git subcommand 'push' is blocked in sandbox`) dan `gh pr create` (`SANDBOX_DENIED: Binary 'gh' is not allowed for role 'devops'`) ditolak, namun `docs/devops/DEPLOYMENT_LOG.md` menuliskan bagian *Release Execution* seolah-olah commit/push/PR sudah dijalankan.
- **Akar Masalah:** Dokumen log rilis ditulis sebelum rekonsiliasi hasil eksekusi aktual sandbox, dan tidak memisahkan secara tegas antara aksi yang *berhasil dieksekusi di sandbox* versus *langkah handoff manual untuk user*.
- **Tahap Pencegahan:** **PM & DevOps** — catat batasan akses remote sandbox sejak tahap risiko di PRD, dan wajibkan `DEPLOYMENT_LOG.md` mencantumkan status eksak (`EXECUTED` / `BLOCKED_BY_SANDBOX`) plus perintah handoff siap-salin.

---

## 4. Klasifikasi Pelajaran & Usulan Evolusi SOP (`team-brain/`)

| Kategori | Temuan & Rekomendasi | Target | Bukti Objektif |
|---|---|---|---|
| **Playbook / Role Update (>= 2x)** | Jadikan *Static Contract Test Suite* (`tests/test_*_contracts.py`) + integrasinya ke CI workflow sebagai SOP standar bila toolchain lokal (Android SDK / Node / Docker) tidak tersedia di sandbox. | `qa-tester`, `devops`, `team-brain/playbooks/` | `ep-7ed12665` (15/15 PASS) + FeurTok `tests/test_qa_contracts.py` & `tests/test_devops_contracts.py` (18/18 PASS) |
| **Role Update (Major)** | Wajib validasi/set git identity (`git -c user.name=... -c user.email=...`) sebelum `git commit`, serta pisahkan `EXECUTED` vs `MANUAL_HANDOFF_REQUIRED` di `DEPLOYMENT_LOG.md`. | `devops` | `git commit` `exit=128`, `git push` `exit=126`, `gh` `exit=126`, `docs/devops/DEPLOYMENT_LOG.md` |
| **Role Update (Architecture)** | Pertahankan *Parallel File Ownership Matrix* dan *CSS Specificity Guardrail* (`:not(...)` exclusion) untuk proyek injeksi WebView + Native UI paralel. | `architect`, `frontend`, `mobile` | `docs/ARCHITECTURE.md`, `tests/test_qa_contracts.py` (`test_ac07_*`) |
| **Episodic Only** | Pola perbaikan WebView TikTok (Two-Layer Profile Sidebar Defense + Render-Signature Diffing + `<video>` decoder release) dan Native Liquid Glass API 26–35 (`ZeroPaddingLayerDrawable` + `Build.VERSION_CODES.P/S` guards). | `episodic_memories` | `TikTokScriptBuilder.kt`, `MonochromeTokens.kt`, `FeurWebView.kt` |

---

## 5. Aksi Handoff Manual untuk User (Di Luar Sandbox)

Karena sandbox memblokir `git push` dan `gh`, serta `git commit` membutuhkan identitas git lokal, jalankan perintah berikut di terminal lokal Anda:

```bash
git checkout feat/liquid-glass-profile-scroll-fix
git commit -m "feat(ui): fix profile sidebar & FYP scroll lock, apply Apple Liquid Glass dark theme"
git push -u origin feat/liquid-glass-profile-scroll-fix
gh pr create --title "feat(ui): fix profile sidebar, FYP scroll lock & Apple Liquid Glass dark theme" --body "Fixes TikTok desktop profile left sidebar, eliminates FYP scroll lock after watching videos, applies Apple Liquid Glass dark mode across WebView and Android native UI, and hardens CI/CD workflows (18/18 contract tests PASS)."
```
