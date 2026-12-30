import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent


def read_text(rel_path: str) -> str:
    return (ROOT / rel_path).read_text(encoding="utf-8")


class FeurTokDevOpsContractTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.build_wf = read_text(".github/workflows/build.yml")
        cls.release_wf = read_text(".github/workflows/release.yml")
        cls.gradle_app = read_text("app/build.gradle.kts")
        cls.manifest = read_text("app/src/main/AndroidManifest.xml")
        cls.gitignore = read_text(".gitignore")
        cls.runbook = read_text("docs/devops/RELEASE_AND_ROLLBACK.md")

    def test_ci_build_workflow_has_least_privilege_and_separate_steps(self) -> None:
        for token in [
            "permissions:",
            "contents: read",
            "python3 -m unittest discover -s tests -v",
            "./gradlew testDebugUnitTest --stacktrace",
            "./gradlew lintDebug --stacktrace",
            "./gradlew assembleDebug",
            "actions/upload-artifact@v4",
        ]:
            self.assertIn(token, self.build_wf, f"Missing CI build requirement: {token}")

    def test_release_workflow_has_gate2_checksum_and_keystore_cleanup(self) -> None:
        for token in [
            "verify-and-build:",
            "publish-release:",
            "needs: verify-and-build",
            "environment: production",
            "python3 -m unittest discover -s tests -v",
            "./gradlew testDebugUnitTest --stacktrace",
            "./gradlew lintDebug --stacktrace",
            "./gradlew assembleRelease",
            "rm -f release.keystore",
            "sha256sum",
            "sha256sum -c FeurTok-*.apk.sha256",
        ]:
            self.assertIn(token, self.release_wf, f"Missing release pipeline requirement: {token}")

    def test_gradle_signing_uses_env_vars_and_hardened_release(self) -> None:
        for token in [
            'System.getenv("FEURTOK_KEYSTORE")',
            'System.getenv("FEURTOK_KEYSTORE_PASS")',
            'System.getenv("FEURTOK_KEY_ALIAS")',
            'System.getenv("FEURTOK_KEY_PASS")',
            "isMinifyEnabled = true",
            "isShrinkResources = true",
        ]:
            self.assertIn(token, self.gradle_app, f"Missing Gradle security/release config: {token}")

    def test_android_manifest_security_defaults(self) -> None:
        self.assertIn('android:usesCleartextTraffic="false"', self.manifest)
        self.assertIn('android:allowBackup="false"', self.manifest)

    def test_gitignore_blocks_keystore_and_local_secrets(self) -> None:
        for pattern in ["*.keystore", "*.jks", "/local.properties"]:
            self.assertIn(pattern, self.gitignore, f"Missing secret ignore pattern: {pattern}")

    def test_release_and_rollback_runbook_complete(self) -> None:
        for section in [
            "Gate #2",
            "Smoke Test",
            "Rollback",
            "sha256sum -c",
            "git revert",
        ]:
            self.assertIn(section, self.runbook, f"Missing runbook section/step: {section}")


if __name__ == "__main__":
    unittest.main()
