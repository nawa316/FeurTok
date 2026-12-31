## Ringkasan Perubahan (`proj-3a54c8a8`)

**Brief:** Perbaiki error dan antrean GitHub Actions pada repo FeurTok di .github/workflows/release.yml dan .github/workflows/build.yml dari branch main: (1) pada .github/workflows/release.yml, hapus/perbaiki job publish-release yang memakai needs: verify-and-build (hanya ada prepare dan release) dengan menyatukan softprops/action-gh-release@v2 ke akhir job release (atau needs: [prepare, release], upload release-notes.md ke artifact, dan if: needs.prepare.outputs.should_release == 'true') agar jalan untuk tag v*, merge PR ke main/master, maupun workflow_dispatch, ubah permissions job release menjadi contents: write untuk Create and push release tag dan publish release, serta hapus duplikasi step Run static contract tests di job release; (2) pada .github/workflows/build.yml, tambahkan concurrency (group: build-${{ github.workflow }}-${{ github.ref }}, cancel-in-progress: true) agar run lama dibatalkan dan tidak menumpuk queued; (3) tambahkan validasi graf needs antar job di static contract tests (tests/test_devops_contracts.py dan tests/test_qa_contracts.py) untuk semua .github/workflows/*.yml, lalu verifikasi python3 -m unittest discover -s tests -v lulus 100%, dengan fokus hanya pada Architect, DevOps, dan QA Tester tanpa mengubah kode Android.

- **Base Branch:** `main`
- **Feature Branch:** `feat/feurtok-3a54c8a8`
- **Tim Pelaksana:** architectx1, devopsx1, qa-testerx1

## Catatan PM Sign-Off
Final PM Sign-off APPROVED untuk FeurTok (proj-3a54c8a8): perbaikan .github/workflows/release.yml (2-job prepare->release dengan softprops/action-gh-release@v2 terpadu, permissions contents: write, bebas duplikasi static test), penambahan concurrency cancel-in-progress pada .github/workflows/build.yml, serta validasi graf needs DAG untuk seluruh .github/workflows/*.yml di tests/test_devops_contracts.py dan tests/test_qa_contracts.py (39/39 PASS, 0 bug QA, 0 perubahan kode Android).

## Daftar File yang Diubah (`git diff --stat`)
```text
.../__pycache__/generate_changelog.cpython-314.pyc | Bin 0 -> 11018 bytes
 .../__pycache__/resolve_release.cpython-314.pyc    | Bin 0 -> 17284 bytes
 .github/workflows/build.yml                        |   4 +
 .github/workflows/release.yml                      |  33 +-
 .sandbox-logs/PR-BODY.md                           |  51 ++-
 .sandbox-logs/deploy_prod-devops.log               |  10 +-
 .sandbox-logs/qa_verification-qa-tester.log        |  10 +-
 .sandbox-logs/release_prep-devops.log              |  10 +-
 ARCHITECTURE.md                                    | 272 +++++++-----
 PRD.md                                             | 179 ++++----
 docs/devops/DEPLOYMENT_LOG.md                      |  32 +-
 docs/devops/RELEASE_AND_ROLLBACK.md                |  15 +-
 docs/qa/QA_REPORT_RELEASE_WORKFLOW.md              |  69 +--
 docs/retrospective/POSTMORTEM_RELEASE_WORKFLOW.md  |  63 +++
 .../test_devops_contracts.cpython-314.pyc          | Bin 0 -> 15197 bytes
 .../__pycache__/test_qa_contracts.cpython-314.pyc  | Bin 0 -> 33205 bytes
 tests/test_devops_contracts.py                     | 209 ++++++++-
 tests/test_qa_contracts.py                         | 483 ++++++++++++++++++++-
 18 files changed, 1121 insertions(+), 319 deletions(-)
```

## Checklist Verifikasi
- [x] Implementasi dikerjakan di branch terisolasi (`feat/feurtok-3a54c8a8`)
- [x] Tersinkronisasi dengan `origin/main` terbaru (bebas merge conflict)
- [x] Code Review oleh System Architect: **APPROVED**
- [x] Verifikasi QA Tester: **PASSED**
- [x] Final Sign-off oleh Project Manager: **APPROVED**
