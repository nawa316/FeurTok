## Ringkasan Perubahan (`proj-3afe50ff`)

**Brief:** halo, selamat pagi, saya ingin menambahkan workflow github di repository ini untuk release berdasarkan tag, pastikan dari merge pullreq juga mentrigger release dari build apknya lengkap dengan changelog

- **Base Branch:** `main`
- **Feature Branch:** `feat/feurtok-3afe50ff`
- **Tim Pelaksana:** architectx1, devopsx1, qa-testerx1

## Catatan PM Sign-Off
Final PM Sign-off APPROVED untuk FeurTok (proj-3afe50ff). Seluruh kriteria PRD (FR-01..FR-06, AC-01..AC-06, EC-01..EC-05) terpenuhi dan lulus 25/25 static contract tests (11 DevOps + 14 QA) dengan 0 bug serta panduan handoff & rollback lengkap di docs/devops/DEPLOYMENT_LOG.md.

## Daftar File yang Diubah (`git diff --stat`)
```text
.github/release.yml                         |  29 ++
 .github/scripts/generate_changelog.py       | 184 +++++++++
 .github/scripts/resolve_release.py          | 320 ++++++++++++++++
 .github/workflows/build.yml                 |   3 +
 .github/workflows/release.yml               | 115 +++++-
 .sandbox-logs/PR-BODY.md                    |  40 ++
 .sandbox-logs/deploy_prod-devops.log        |  30 ++
 .sandbox-logs/implementation-frontend.log   |   6 +
 .sandbox-logs/implementation-mobile.log     |   6 +
 .sandbox-logs/qa_verification-qa-tester.log |  30 ++
 .sandbox-logs/release_prep-devops.log       |  30 ++
 ARCHITECTURE.md                             | 216 +++++++++++
 PRD.md                                      | 142 +++++++
 README.md                                   |  38 +-
 docs/devops/DEPLOYMENT_LOG.md               | 127 +++++++
 docs/qa/QA_REPORT_RELEASE_WORKFLOW.md       |  73 ++++
 tests/test_devops_contracts.py              | 207 ++++++++++
 tests/test_qa_contracts.py                  | 562 ++++++++++++++++++++++++++++
 18 files changed, 2145 insertions(+), 13 deletions(-)
```

## Checklist Verifikasi
- [x] Implementasi dikerjakan di branch terisolasi (`feat/feurtok-3afe50ff`)
- [x] Code Review oleh System Architect: **APPROVED**
- [x] Verifikasi QA Tester: **PASSED**
- [x] Final Sign-off oleh Project Manager: **APPROVED**
