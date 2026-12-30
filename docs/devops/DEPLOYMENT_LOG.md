# FeurTok Deployment & Release Verification Log

- **Project:** FeurTok (`proj-44a26f0f`)
- **Stage:** `DEPLOY_PROD` (Post-Gate #2)
- **Target Branch:** `feat/liquid-glass-profile-scroll-fix`
- **Target Release Artifact:** Android APK via GitHub Actions (`.github/workflows/build.yml` & `.github/workflows/release.yml`)

---

## 1. Pre-Deploy Verification Results

| Check | Command | Result |
|---|---|---|
| QA Static Contract Tests (AC-01..AC-09, EC-01..EC-05) | `python3 -m unittest discover -s tests -v` | **PASS (12/12)** |
| DevOps & Security Contract Tests | `python3 -m unittest discover -s tests -v` | **PASS (6/6)** |
| Total Automated Contract Suite | `python3 -m unittest discover -s tests -v` | **PASS (18/18 in 0.006s)** |
| Secrets & Ignore Hygiene | `.gitignore` (`*.keystore`, `*.jks`, `/local.properties`, `.sandbox-logs/`) | **VERIFIED** |

---

## 2. CI/CD & Release Readiness

- **CI Pipeline (`.github/workflows/build.yml`):** Least-privilege (`contents: read`), menjalankan contract tests, `./gradlew testDebugUnitTest`, `./gradlew lintDebug`, `./gradlew assembleDebug`, dan mengunggah Debug APK serta laporan Lint.
- **Release Pipeline (`.github/workflows/release.yml`):** Memisahkan `verify-and-build` dan `publish-release` dengan `environment: production` (*Human Approval Gate #2*), membersihkan `release.keystore` (`if: always()`), serta memverifikasi integritas APK dengan `sha256sum -c`.

---

## 3. Release Execution & Rollback Reference

1. Perubahan di-commit ke branch `feat/liquid-glass-profile-scroll-fix` (tanpa `.sandbox-logs/` dan tanpa file secret).
2. Branch di-push ke remote origin dan diajukan sebagai Pull Request agar GitHub Actions `Build & Test FeurTok` menjalankan full JVM unit test, Android Lint, dan Debug APK build.
3. Jika terjadi degradasi pasca-merge/rilis, ikuti prosedur rollback pada `docs/devops/RELEASE_AND_ROLLBACK.md` (`git revert <commit_sha>` + verifikasi `sha256sum -c` pada APK stabil sebelumnya).
