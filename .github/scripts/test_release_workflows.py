import base64
import importlib.util
import itertools
import json
import os
import plistlib
import re
import shlex
import shutil
import subprocess
import sys
import tempfile
import textwrap
import unittest
import uuid
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
WORKFLOWS = ROOT / ".github" / "workflows"


def workflow(name: str) -> str:
    return (WORKFLOWS / name).read_text(encoding="utf-8")


class ReleaseWorkflowContracts(unittest.TestCase):
    def job(self, text: str, name: str) -> str:
        match = re.search(
            r"(?ms)^  " + re.escape(name) + r":\n(.*?)(?=^  [a-z][a-z0-9-]*:\n|\Z)", text
        )
        self.assertIsNotNone(match, f"Missing workflow job: {name}")
        return match.group(1)

    def test_orchestrators_upload_tv_by_default_without_extra_review_inputs(self) -> None:
        for name, gate, source in (
            ("release-all.yml", "create-release", "github.sha"),
            ("release-all-existing.yml", "prepare-release", "needs.prepare-release.outputs.sha"),
        ):
            with self.subTest(workflow=name):
                text = workflow(name)
                self.assertRegex(text, r"(?m)^      skip_tvos_testflight:\n(?:        .*\n)*?        default: false$")
                for removed in ("tvos_review_pr", "tvos_review_accepted", "TVOS_REVIEW", "pull-requests:", "statuses:"):
                    self.assertNotIn(removed, text)
                tv = self.job(text, "tvos-testflight")
                self.assertIn(f"needs: {gate}" if gate == "create-release" else "needs: [prepare-release, tests]", tv)
                self.assertIn("if: ${{ !inputs.skip_tvos_testflight }}", tv)
                self.assertIn("uses: ./.github/workflows/tvos-testflight.yml", tv)
                self.assertIn("source_sha: ${{ " + source + " }}", tv)
                self.assertIn("upload: true", tv)
                self.assertIn("secrets: inherit", tv)
                # TV runs its own native tests and cannot bypass them via phone skip_tests.
                self.assertNotIn("skip_tests", tv)
                self.assertNotIn("tvos-release.py review", self.job(text, gate))
                summary = self.job(text, "summary")
                self.assertIn("tvos-testflight]", summary)
                self.assertIn("needs.tvos-testflight.result", summary)
        main = self.job(workflow("release-all.yml"), "create-release")
        for path in (
            "tvosApp/PhoenixTV.xcodeproj/project.pbxproj",
            "shared/src/commonMain/kotlin/com/devil/phoenixproject/util/Constants.kt",
        ):
            self.assertIn(path, main)
        self.assertIn('[ "$TVOS_VERSIONS" != "$ANDROID_VERSION" ]', main)
        self.assertIn('[ "$SHARED_VERSION" != "$ANDROID_VERSION" ]', main)

    def test_existing_release_pins_dispatched_main_before_testing_and_building(self) -> None:
        prepare = self.job(workflow("release-all-existing.yml"), "prepare-release")
        self.assertIn('"${{ github.ref }}" != "refs/heads/main"', prepare)
        self.assertIn("ref: ${{ github.sha }}", prepare)
        self.assertIn("SOURCE_SHA: ${{ github.sha }}", prepare)
        self.assertIn('test "$(git rev-parse HEAD)" = "$SOURCE_SHA"', prepare)
        self.assertIn('--version "${TAG#v}" --check', prepare)
        self.assertNotIn("SKIP_TVOS", prepare)
        tv = self.job(workflow("release-all-existing.yml"), "tvos-testflight")
        self.assertIn("source_sha: ${{ needs.prepare-release.outputs.sha }}", tv)
        self.assertIn("Source SHA: ${{ needs.prepare-release.outputs.sha }}", self.job(workflow("release-all-existing.yml"), "summary"))

    def test_existing_release_prepare_accepts_current_main_and_rejects_version_drift(self) -> None:
        prepare = self.job(workflow("release-all-existing.yml"), "prepare-release")
        step = prepare.split("      - name: Verify existing release and source version\n", 1)[1]
        script = textwrap.dedent(step.split("        run: |\n", 1)[1]).replace(
            "${{ github.repository }}", "example/phoenix"
        )
        bash = shutil.which("bash")
        if os.name == "nt":
            # Local Windows runs need Git Bash rather than the WSL launcher on PATH.
            bash = str(Path(os.environ.get("ProgramFiles", "C:/Program Files")) / "Git/bin/bash.exe")
        if not bash or not Path(bash).is_file():
            self.skipTest("Bash is required for prepare-step regression coverage")
        current_sha = "a" * 40
        cases = [("v1.0.9", drift) for drift in (None, "android", "shared", "ios", "tvos")]
        cases += [("1.0.9", None), ("v1.0.9-rc1", None)]
        for tag, drift in cases:
            with self.subTest(tag=tag, drift=drift), tempfile.TemporaryDirectory() as raw:
                fixture = Path(raw)
                files = {
                    "settings.gradle.kts": "",
                    "androidApp/build.gradle.kts": 'versionName = "1.0.9"\n',
                    "shared/src/commonMain/kotlin/com/devil/phoenixproject/util/Constants.kt": 'const val APP_VERSION = "1.0.9"\n',
                    "iosApp/PhoenixApp/PhoenixApp.xcodeproj/project.pbxproj": "MARKETING_VERSION = 1.0.9;\n" * 2,
                    "tvosApp/PhoenixTV.xcodeproj/project.pbxproj": "MARKETING_VERSION = 1.0.9;\n" * 2,
                }
                if drift:
                    prefix = {"android": "androidApp/", "shared": "shared/", "ios": "iosApp/", "tvos": "tvosApp/"}[drift]
                    files = {path: content.replace("1.0.9", "1.0.10") if path.startswith(prefix) else content
                             for path, content in files.items()}
                for path, content in files.items():
                    target = fixture / path
                    target.parent.mkdir(parents=True, exist_ok=True)
                    target.write_text(content, encoding="utf-8")
                checker = ".agents/skills/update-phoenix-version/scripts/update_version.py"
                (fixture / checker).parent.mkdir(parents=True)
                shutil.copyfile(ROOT / checker, fixture / checker)
                (fixture / "bin").mkdir()
                for name, body in {
                    "gh": 'echo "$*" >> gh-calls\n[ "$1 $2" = "release view" ]\n',
                    "git": 'echo "$*" >> git-calls\n[ "$*" = "rev-parse HEAD" ] || exit 99\necho "$SOURCE_SHA"\n',
                }.items():
                    fake = fixture / "bin" / name
                    fake.write_text("#!/bin/sh\n" + body, encoding="utf-8", newline="\n")
                    fake.chmod(0o755)
                prefix = 'export PATH="$PWD/bin:$PATH"\npython3() { ' + shlex.quote(Path(sys.executable).as_posix()) + ' "$@"; }\n'
                result = subprocess.run(
                    [bash, "-c", prefix + script], cwd=fixture,
                    env=os.environ | {"TAG": tag, "SOURCE_SHA": current_sha, "GITHUB_OUTPUT": "output"},
                    capture_output=True, text=True, check=False,
                )
                if tag != "v1.0.9":
                    self.assertNotEqual(result.returncode, 0)
                    self.assertIn(f"Invalid release tag '{tag}' (expected vX.Y.Z).", result.stderr)
                    self.assertFalse((fixture / "gh-calls").exists())
                    self.assertFalse((fixture / "git-calls").exists())
                    self.assertFalse((fixture / "output").exists(), "Invalid tags must not unlock downstream jobs")
                else:
                    self.assertEqual((fixture / "gh-calls").read_text().strip(), "release view v1.0.9 --repo example/phoenix")
                    self.assertEqual((fixture / "git-calls").read_text().strip(), "rev-parse HEAD")
                if drift:
                    self.assertNotEqual(result.returncode, 0)
                    self.assertIn("expected 1.0.9, found 1.0.10", result.stderr)
                    self.assertFalse((fixture / "output").exists(), "Failed validation must not unlock downstream jobs")
                elif tag == "v1.0.9":
                    self.assertEqual(result.returncode, 0, result.stderr)
                    self.assertEqual((fixture / "output").read_text(), f"sha={current_sha}\n")
                for path, content in files.items():
                    self.assertEqual((fixture / path).read_text(), content, "Version validation must never rewrite source")

    def test_mobile_store_condition_truth_tables(self) -> None:
        text = workflow("release-all.yml")
        states = ("success", "failure", "cancelled", "skipped")
        for store, asset, store_skip, asset_skip in (
            ("android-playstore", "android-apk", "skip_android_playstore", "skip_android_apk"),
            ("ios-testflight", "ios-ipa", "skip_ios_testflight", "skip_ios_ipa"),
        ):
            body = self.job(text, store)
            condition = re.search(r"(?m)^    if: \$\{\{ (.*?) \}\}$", body).group(1)
            # Evaluate the actual checked-in expression for every relevant status/input
            # combination, including skipped assets and failure/cancellation blocking.
            for cancelled, skip_store, skip_asset, release, artifact in itertools.product(
                (False, True), (False, True), (False, True), states, states
            ):
                values = {
                    "cancelled()": cancelled,
                    f"inputs.{store_skip}": skip_store,
                    f"inputs.{asset_skip}": skip_asset,
                    "needs.create-release.result": release,
                    f"needs.{asset}.result": artifact,
                }
                expression = condition
                for token, value in values.items():
                    expression = expression.replace(token, repr(value))
                expression = expression.replace("&&", " and ").replace("||", " or ").replace("!", " not ")
                actual = eval(expression.strip(), {"__builtins__": {}}, {})
                expected = (not cancelled and release == "success" and not skip_store and
                            (artifact == "success" or (skip_asset and artifact == "skipped")))
                with self.subTest(store=store, **values):
                    self.assertEqual(actual, expected)

    def test_ios_release_konan_cache_follows_gradle_version_inputs(self) -> None:
        ci_text = workflow("ci-tests.yml")
        ci_keys = re.findall(
            r"(?m)^[ ]+key: \$\{\{ runner\.os \}\}-\$\{\{ runner\.arch \}\}-konan-\$\{\{ hashFiles\([^)]+\) \}\}$",
            ci_text,
        )
        self.assertGreaterEqual(len(ci_keys), 1)
        expected_key = ci_keys[0].strip()
        restore_prefix = "restore-keys: |\n            ${{ runner.os }}-${{ runner.arch }}-konan-\n"
        self.assertEqual(ci_text.count(restore_prefix), len(ci_keys))
        self.assertIn("gradle/libs.versions.toml", expected_key)
        self.assertIn("**/*.gradle*", expected_key)
        self.assertIn("**/gradle-wrapper.properties", expected_key)
        self.assertNotRegex(expected_key, r"\d+\.\d+\.\d+")
        for name in (
            "ios-release-ipa.yml",
            "ios-testflight.yml",
            "ios-testflight-internal.yml",
        ):
            with self.subTest(workflow=name):
                text = workflow(name)
                self.assertIn("path: ~/.konan", text)
                self.assertRegex(text, r"uses: actions/cache@[0-9a-f]{40}")
                self.assertIn(expected_key, text)
                self.assertIn(restore_prefix, text)
                self.assertNotRegex(text, r"konan-\d+\.\d+\.\d+")

    def test_ios_archives_use_xcode_26_sdk(self) -> None:
        for name in (
            "ios-release-ipa.yml",
            "ios-testflight.yml",
            "ios-testflight-internal.yml",
        ):
            with self.subTest(workflow=name):
                text = workflow(name)
                build_section = text.split("- name: Build shared framework", 1)[0]
                self.assertIn("runs-on: macos-26", build_section)
                self.assertIn(
                    "xcode-select -s /Applications/Xcode_26.2.app/Contents/Developer",
                    build_section,
                )

    def test_kotlin_native_release_links_fit_the_free_arm64_runner(self) -> None:
        # Kotlin 2.5.0 dropped the Intel macOS host, and Gradle skips the link
        # while reporting BUILD SUCCESSFUL. gradlew splits GRADLE_OPTS on spaces,
        # so the heap flags must travel through the user-home gradle.properties.
        for name in (
            "ios-release-ipa.yml",
            "ios-release-link.yml",
            "ios-testflight.yml",
            "ios-testflight-internal.yml",
            "tvos-build.yml",
            "tvos-testflight.yml",
        ):
            with self.subTest(workflow=name):
                text = workflow(name)
                self.assertNotIn("macos-26-intel", text)
                self.assertNotIn("-Dorg.gradle.jvmargs=-Xmx8g", text)
                self.assertIn(
                    "org.gradle.jvmargs=-Xmx5g -XX:+UseSerialGC -XX:MinHeapFreeRatio=10 "
                    "-XX:MaxHeapFreeRatio=20 -Dfile.encoding=UTF-8",
                    text,
                )
                self.assertIn("kotlin.native.disableCompilerDaemon=false", text)
        for name in (
            "ios-release-ipa.yml",
            "ios-release-link.yml",
            "ios-testflight.yml",
            "ios-testflight-internal.yml",
        ):
            with self.subTest(workflow=name):
                text = workflow(name)
                self.assertRegex(text, r"(?m)^    runs-on: macos-26$")
                self.assertIn("releaseFramework/shared.framework/shared ]]", text)

    def test_ios_archives_free_gradle_memory_before_xcodebuild(self) -> None:
        # Release #98 (v1.1.0) lost its macos-26-intel runner 46 minutes into
        # the iOS build. Daemons hold their heap into xcodebuild archive otherwise.
        for name in (
            "ios-release-ipa.yml",
            "ios-testflight.yml",
            "ios-testflight-internal.yml",
        ):
            with self.subTest(workflow=name):
                text = workflow(name)
                gradle = text.index("./gradlew --no-daemon :shared:linkReleaseFrameworkIosArm64")
                stop = text.index("./gradlew --stop")
                archive = text.index("- name: Archive app")
                self.assertLess(gradle, stop)
                self.assertLess(stop, archive)
                self.assertIn("pkill -f KotlinCompileDaemon", text)
                self.assertEqual(text.count("memory_pressure -Q 2>/dev/null | tail -1); swap"), 2)

    def test_testflight_build_and_upload_use_compatible_runners(self) -> None:
        for name in ("ios-testflight.yml", "ios-testflight-internal.yml"):
            with self.subTest(workflow=name):
                text = workflow(name)
                # Contract is SHA-pinned uses + runner/tooling split. Do not assert
                # Dependabot version comments (`# v4`, `# v7.0.1`, …); those move
                # independently of the pin. SHA pinning is also covered by
                # test_release_workflow_actions_are_sha_pinned.
                self.assertRegex(
                    text,
                    r"(?ms)^  build:.*?runs-on: macos-26.*?uses: actions/upload-artifact@[0-9a-f]{40}",
                )
                self.assertRegex(
                    text,
                    r"(?ms)^  upload(?:-and-distribute)?:.*?needs: build.*?runs-on: macos-15"
                    r".*?uses: actions/download-artifact@[0-9a-f]{40}"
                    r".*?xcode-select -s /Applications/Xcode_16\.4\.app/Contents/Developer"
                    r".*?xcrun altool",
                )
                self.assertNotIn("github.run_attempt", text)
                self.assertGreaterEqual(text.count("testflight-ipa-${{ github.run_id }}"), 2)
                self.assertRegex(
                    text,
                    r"(?ms)uses: actions/upload-artifact@[0-9a-f]{40}.*?overwrite: true",
                )

    def test_internal_testflight_upload_does_not_probe_distribution(self) -> None:
        # The internal workflow uploads with altool and stops. It has no
        # distribution step, so the copied JWT poll (and its "will retry"
        # warning) must not come back. The public workflow still uses that JWT.
        internal = workflow("ios-testflight-internal.yml")
        upload = re.search(
            r"(?ms)^  upload:\n(?P<body>.*?)(?=^  [a-z][a-z0-9-]*:\n|\Z)",
            internal,
        )
        self.assertIsNotNone(upload)
        body = upload.group("body")
        self.assertIn("xcrun altool --upload-package", body)
        self.assertIn("AuthKey_${APPSTORE_API_KEY_ID}.p8", body)
        for absent in (
            "setup-python",
            "pip install cryptography",
            "generate_jwt",
            "sleep 30",
            "distribution step will retry",
            "Verifying upload reached App Store Connect",
        ):
            self.assertNotIn(absent, internal)

        public = workflow("ios-testflight.yml")
        self.assertIn("pip install cryptography", public)
        self.assertIn("generate_jwt", public)
        self.assertIn("distribution step will retry", public)
        self.assertIn("- name: Add build to TestFlight test group", public)

    def test_store_jobs_are_not_blocked_by_the_other_platform(self) -> None:
        for name, release_job in (("release-all.yml", "create-release"),):
            with self.subTest(workflow=name):
                text = workflow(name)
                android = re.search(
                    r"(?ms)^  android-playstore:\n(?P<body>.*?)(?=^  [a-z][a-z0-9-]*:\n)",
                    text,
                )
                ios = re.search(
                    r"(?ms)^  ios-testflight:\n(?P<body>.*?)(?=^  [a-z][a-z0-9-]*:\n)",
                    text,
                )
                self.assertIsNotNone(android)
                self.assertIsNotNone(ios)
                android_body = android.group("body")
                ios_body = ios.group("body")
                self.assertIn(f"needs: [{release_job}, android-apk]", android_body)
                self.assertNotIn("ios-ipa", android_body)
                self.assertIn(f"needs: [{release_job}, ios-ipa]", ios_body)
                self.assertNotIn("android-apk", ios_body)

        existing = workflow("release-all-existing.yml")
        self.assertIn("needs: [prepare-release, tests]\n    if: ${{ !inputs.skip_android_playstore }}", existing)
        self.assertIn("needs: [prepare-release, tests]\n    if: ${{ !inputs.skip_ios_testflight }}", existing)
        self.assertNotIn("needs: [prepare-release, tests, android-apk]", existing)
        self.assertNotIn("needs: [prepare-release, tests, ios-ipa]", existing)

        self.assertNotIn(
            "APK and IPA builds complete before store publication begins.",
            workflow("release-all.yml"),
        )

    def test_releases_are_gated_on_unit_tests(self) -> None:
        self.assertIn(
            "./gradlew -Pskip.supabase.check=true :shared:testAndroidHostTest :androidApp:testDebugUnitTest",
            workflow("release-tests.yml"),
        )
        for name, first_job in (
            ("release-all.yml", "create-release"),
            ("android-playstore.yml", "build-and-upload"),
            ("android-release-apk.yml", "build-and-attach"),
            ("ios-release-ipa.yml", "build-and-attach"),
            ("ios-testflight.yml", "build"),
            ("ios-testflight-internal.yml", "build"),
        ):
            with self.subTest(workflow=name):
                text = workflow(name)
                self.assertRegex(
                    text,
                    r"\n  tests:\n(?:    if: github\.ref == 'refs/heads/main'\n)?"
                    r"    uses: \./\.github/workflows/release-tests\.yml\n",
                )
                self.assertIn(f"\n  {first_job}:\n    needs: tests\n", text)
        gate = workflow("release-tests.yml")
        self.assertNotIn("continue-on-error", gate)
        self.assertNotIn("|| true", gate)
        # Orchestrators test once up front, build exactly the tested commit, and tell the
        # platform workflows they call to skip the re-run.
        for name, first_job in (("release-all.yml", "create-release"),):
            with self.subTest(workflow=name):
                text = workflow(name)
                self.assertEqual(text.count("skip_tests: true"), 4)
                self.assertIn(
                    f"\n  {first_job}:\n    needs: tests\n"
                    "    if: ${{ !cancelled() && needs.tests.result != 'failure' }}\n",
                    text,
                )
        release_all = workflow("release-all.yml")
        self.assertIn("ref: ${{ needs.tests.outputs.sha }}", release_all)
        # The test gate must check out the dispatched SHA, not the moving main branch.
        self.assertIn(
            "    uses: ./.github/workflows/release-tests.yml\n"
            "    with:\n"
            "      ref: ${{ github.sha }}\n",
            release_all,
        )
        self.assertNotIn("ref: main\n", release_all)
        self.assertEqual(
            workflow("release-all-existing.yml").count(
                "source_ref: ${{ needs.prepare-release.outputs.sha }}"
            ),
            4,
        )
        existing = workflow("release-all-existing.yml")
        self.assertIn("ref: ${{ needs.prepare-release.outputs.sha }}", existing)
        self.assertNotIn("gh api", self.job(existing, "prepare-release"))
        self.assertIn('echo "sha=$SOURCE_SHA" >> "$GITHUB_OUTPUT"', existing)
        self.assertNotIn("gh release delete-asset", existing)
        self.assertIn("needs: [prepare-release, tests]", existing)
        # Direct dispatch of a platform workflow must run the tests: skip only via an input
        # that defaults to false, and test the ref that is built.
        for name in (
            "android-playstore.yml",
            "android-release-apk.yml",
            "ios-release-ipa.yml",
            "ios-testflight.yml",
        ):
            with self.subTest(workflow=name):
                text = workflow(name)
                self.assertIn(
                    "\n  tests:\n    uses: ./.github/workflows/release-tests.yml\n    with:\n"
                    "      ref: ${{ inputs.source_ref }}\n"
                    "      skip: ${{ inputs.skip_tests || false }}\n",
                    text,
                )
                self.assertRegex(
                    text,
                    r"(?m)^      skip_tests:\n(?:        (?!default:).*\n)*        default: false\n",
                )
                self.assertEqual(text.count("skip_tests"), 2)
        internal = workflow("ios-testflight-internal.yml")
        self.assertIn(
            "\n  tests:\n    uses: ./.github/workflows/release-tests.yml\n\n", internal
        )  # no `with:`, so it can never be skipped

    def test_release_workflow_actions_are_sha_pinned(self) -> None:
        for name in (
            "release-all.yml",
            "release-all-existing.yml",
            "release-tests.yml",
            "android-playstore.yml",
            "android-release-apk.yml",
            "ios-release-ipa.yml",
            "ios-testflight.yml",
            "ios-testflight-internal.yml",
        ):
            with self.subTest(workflow=name):
                refs = re.findall(r"(?m)^\s*(?:- )?uses: (\S+)", workflow(name))
                self.assertTrue(refs)
                for ref in refs:
                    if not ref.startswith("./"):
                        self.assertRegex(ref, r"@[0-9a-f]{40}$")

    def test_play_version_preflight_is_one_shared_script(self) -> None:
        script = ROOT / ".github" / "scripts" / "resolve-play-version-code.sh"
        self.assertTrue(script.is_file())
        steps = []
        for name in ("android-release-apk.yml", "android-playstore.yml"):
            text = workflow(name)
            start = text.index("      # This workflow may build a historical tag, whose checkout predates the helper.\n")
            end = text.index("      - name: Write Supabase credentials to local.properties")
            step = text[start:end]
            steps.append(step)
            self.assertIn(".github/scripts/resolve-play-version-code.sh", step)
            self.assertIn("${{ github.workflow_sha }}", step)
            self.assertIn("id: version", step)
            self.assertIn("PACKAGE_NAME: com.devil.phoenixproject", step)
            self.assertIn("VERSION_CODE_OVERRIDE: ${{ inputs.versionCodeOverride }}", step)
            self.assertNotIn("androidpublisher.googleapis.com", step)
            self.assertNotIn("PLAY_MAX_VERSION_CODE", step)
            self.assertIn(
                "-Pversion.code=${{ steps.version.outputs.selected_version_code }}",
                text,
            )
        self.assertEqual(steps[0], steps[1])

    def test_release_asset_replacement_is_staged_and_uses_workflow_sha_helper(self) -> None:
        for name in ("android-release-apk.yml", "ios-release-ipa.yml"):
            with self.subTest(workflow=name):
                text = workflow(name)
                self.assertIn("replace_release_asset.py", text)
                self.assertIn("${{ github.workflow_sha }}", text)
                self.assertIn("Stage and promote", text)
                self.assertNotIn("gh release upload", text)
                self.assertNotIn("--clobber", text)

    def test_android_release_builds_run_the_dex_type_check(self) -> None:
        # #1365/#1368: R8 output that ART rejects must fail the build before any upload.
        for name, build_task in (
            ("android-release-apk.yml", ":androidApp:assembleRelease"),
            ("android-playstore.yml", ":androidApp:bundleRelease"),
        ):
            with self.subTest(workflow=name):
                text = workflow(name)
                start = text.index(f"./gradlew {build_task}")
                invocation = text[start : text.index("rm keystore.jks", start)]
                self.assertRegex(invocation, r"(?m)^ +:androidApp:verifyReleaseDexTypes \\$")
                step_start = text.rindex("      - name:", 0, start)
                step_end = text.index("      - name:", start)
                self.assertNotIn("continue-on-error", text[step_start:step_end])
                # Later steps (the upload) must not run after a failed build.
                self.assertNotIn("always()", text[step_end:])

    def test_release_dex_type_check_is_self_tested_with_fixtures(self) -> None:
        # #1368: the checker must prove it still detects the String/Throwable failure class
        # before it is allowed to guard a release build, and PR CI must run that proof.
        build_gradle = (ROOT / "androidApp" / "build.gradle.kts").read_text(encoding="utf-8")
        self.assertTrue(
            (ROOT / "androidApp" / "config" / "ReleaseDexTypeCheckFixtures.java").is_file(),
            "checker fixtures are missing",
        )
        self.assertRegex(
            build_gradle, r'register<TestReleaseDexTypesTask>\("testReleaseDexTypes"\)'
        )
        # verifyReleaseDexTypes must not run without its fixtures passing first.
        verify_task = re.search(
            r'(?ms)^tasks\.register<VerifyReleaseDexTypesTask>\("verifyReleaseDexTypes"\) \{\n(?P<body>.*?)^\}',
            build_gradle,
        )
        if verify_task is None:
            self.fail("verifyReleaseDexTypes task registration is missing")
        self.assertRegex(
            verify_task.group("body"),
            r'(?m)^\s*dependsOn\("testReleaseDexTypes"\)\s*$',
        )
        self.assertIn(":androidApp:testReleaseDexTypes", workflow("ci-tests.yml"))

    def test_ci_host_unit_tests_share_one_gradle_invocation(self) -> None:
        text = workflow("ci-tests.yml")
        job = re.search(
            r"(?ms)^  unit-tests:\n(?P<body>.*?)(?=^  [a-z][a-z0-9-]*:\n)", text
        )
        self.assertIsNotNone(job)
        body = job.group("body")
        combined = (
            "run: ./gradlew -Pskip.supabase.check=true "
            ":shared:testAndroidHostTest :androidApp:testDebugUnitTest "
            ":androidApp:testReleaseDexTypes --continue\n"
        )
        self.assertEqual(body.count(combined), 1)
        self.assertNotIn("Run shared module unit tests", body)
        self.assertNotIn("Run androidApp unit tests", body)
        self.assertNotIn("continue-on-error", body)
        self.assertIn("name: Upload test results\n        if: always()", body)
        self.assertIn("shared/build/test-results/", body)
        self.assertIn("androidApp/build/test-results/", body)
        self.assertIn("check_name: 'Shared Module Test Results'", body)
        self.assertIn("check_name: 'Android App Unit Test Results'", body)

    def test_ci_path_filter_still_runs_for_sealed_backend_handoff_and_qa_docs(self) -> None:
        text = workflow("ci-tests.yml")
        on_block = text.split("permissions:", 1)[0]
        self.assertNotIn("paths-ignore:", on_block)
        sealed_paths = (
            "    paths:\n"
            "      - '**'\n"
            "      - '!**.md'\n"
            "      - '!docs/**'\n"
            "      - 'docs/backend-handoff/**'\n"
            "      - 'docs/qa/**'\n"
        )
        self.assertEqual(on_block.count(sealed_paths), 2)

    def test_ci_ios_simulator_tests_are_blocking_and_run_on_prs(self) -> None:
        text = workflow("ci-tests.yml")
        self.assertNotIn("verifyCommonMainPhoenixDatabaseMigration", text)
        job = re.search(
            r"(?ms)^  ios-simulator-tests:\n(?P<body>.*?)(?=^  [a-z][a-z0-9-]*:\n)", text
        )
        self.assertIsNotNone(job)
        body = job.group("body")
        self.assertNotIn("continue-on-error", body)
        self.assertIn(":shared:iosSimulatorArm64Test", body)
        self.assertIn("runs-on: macos-latest", body)
        self.assertIn("-Xmx4g", body)
        self.assertIn("uses: mikepenz/action-junit-report@", body)
        self.assertIn("fail_on_failure: true", body)
        self.assertNotIn("fail_on_failure: false", body)
        self.assertNotIn("github.event_name == 'workflow_dispatch'", body)
        self.assertIn(":shared:iosSimulatorArm64Test", workflow("release-tests.yml"))

        android_it = self.job(text, "android-instrumentation-tests")
        self.assertIn(":androidApp:connectedDebugAndroidTest", android_it)

    def test_ios_release_workflows_validate_supabase_config_and_archived_plist(self) -> None:
        script_path = ROOT / ".github" / "scripts" / "ios_supabase_config.py"
        self.assertTrue(script_path.is_file(), "ios_supabase_config.py helper is missing")
        spec = importlib.util.spec_from_file_location("ios_supabase_config", script_path)
        assert spec is not None and spec.loader is not None
        helper = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(helper)

        for name in (
            "ios-release-ipa.yml",
            "ios-testflight.yml",
            "ios-testflight-internal.yml",
        ):
            with self.subTest(workflow=name):
                text = workflow(name)
                write_idx = text.index(" write-xcconfig")
                archive_idx = text.index("- name: Archive app")
                verify_idx = text.index(" verify-plist")
                export_idx = text.index("- name: Export .ipa")
                self.assertLess(write_idx, archive_idx)
                self.assertLess(archive_idx, verify_idx)
                self.assertLess(verify_idx, export_idx)
                self.assertIn(
                    "PhoenixApp.xcarchive/Products/Applications/PhoenixApp.app/Info.plist",
                    text[verify_idx:export_idx],
                )
                self.assertNotIn("sed 's|//|/$()/|g'", text)

        anon_payload = (
            base64.urlsafe_b64encode(json.dumps({"role": "anon"}).encode())
            .decode()
            .rstrip("=")
        )
        service_payload = (
            base64.urlsafe_b64encode(json.dumps({"role": "service_role"}).encode())
            .decode()
            .rstrip("=")
        )
        list_payload = (
            base64.urlsafe_b64encode(json.dumps([1, 2, 3]).encode())
            .decode()
            .rstrip("=")
        )
        valid_anon_jwt = f"eyJhbGciOiJIUzI1NiJ9.{anon_payload}.sig"
        invalid_service_jwt = f"eyJhbGciOiJIUzI1NiJ9.{service_payload}.sig"
        invalid_list_jwt = f"eyJhbGciOiJIUzI1NiJ9.{list_payload}.sig"
        valid_env = {
            "SUPABASE_URL": "https://fixture.supabase.co",
            "SUPABASE_ANON_KEY": valid_anon_jwt,
        }

        with tempfile.TemporaryDirectory() as raw:
            root = Path(raw)
            xcconfig = root / "Supabase.xcconfig"
            helper.write_supabase_xcconfig(xcconfig, env=valid_env)
            written = xcconfig.read_text(encoding="utf-8")
            self.assertIn("SUPABASE_URL = https:/$()/fixture.supabase.co", written)
            self.assertIn(f"SUPABASE_ANON_KEY = {valid_anon_jwt}", written)

            publishable_env = {
                "SUPABASE_URL": "https://fixture.supabase.co",
                "SUPABASE_ANON_KEY": "sb_publishable_fixture123",
            }
            helper.write_supabase_xcconfig(xcconfig, env=publishable_env)
            self.assertIn("sb_publishable_fixture123", xcconfig.read_text(encoding="utf-8"))

            plist = root / "Info.plist"
            plist.write_bytes(plistlib.dumps(valid_env))
            helper.verify_archived_info_plist(plist, env=valid_env)

            for bad_env in (
                {"SUPABASE_URL": "", "SUPABASE_ANON_KEY": valid_anon_jwt},
                {"SUPABASE_URL": "https://fixture.supabase.co", "SUPABASE_ANON_KEY": ""},
                {"SUPABASE_URL": "http://fixture.supabase.co", "SUPABASE_ANON_KEY": valid_anon_jwt},
                {"SUPABASE_URL": "https://$(HOST)", "SUPABASE_ANON_KEY": valid_anon_jwt},
                {"SUPABASE_URL": "https://fixture.supabase.co", "SUPABASE_ANON_KEY": "sb_secret_" + uuid.uuid4().hex},
                {"SUPABASE_URL": "https://fixture.supabase.co", "SUPABASE_ANON_KEY": invalid_service_jwt},
                {"SUPABASE_URL": "https://fixture.supabase.co", "SUPABASE_ANON_KEY": invalid_list_jwt},
                {"SUPABASE_URL": "https://fixture.supabase.co", "SUPABASE_ANON_KEY": "placeholder"},
                {"SUPABASE_URL": "https://fixture.supabase.co", "SUPABASE_ANON_KEY": "$(SUPABASE_ANON_KEY)"},
            ):
                with self.subTest(bad_env=bad_env):
                    with self.assertRaises(ValueError):
                        helper.write_supabase_xcconfig(root / "bad.xcconfig", env=bad_env)

            for bad_plist in (
                {},
                {"SUPABASE_URL": "https:", "SUPABASE_ANON_KEY": valid_anon_jwt},
                {"SUPABASE_URL": "$(SUPABASE_URL)", "SUPABASE_ANON_KEY": valid_anon_jwt},
                {"SUPABASE_URL": "https://fixture.supabase.co", "SUPABASE_ANON_KEY": ""},
            ):
                with self.subTest(bad_plist=bad_plist):
                    plist.write_bytes(plistlib.dumps(bad_plist))
                    with self.assertRaises(ValueError):
                        helper.verify_archived_info_plist(plist, env=valid_env)

            # Verify CLI entrypoint fails closed with exit code 1 when env is missing/invalid.
            saved_url = os.environ.pop("SUPABASE_URL", None)
            saved_key = os.environ.pop("SUPABASE_ANON_KEY", None)
            try:
                self.assertEqual(helper.main(["write-xcconfig", "--output", str(xcconfig)]), 1)
                os.environ["SUPABASE_URL"] = valid_env["SUPABASE_URL"]
                os.environ["SUPABASE_ANON_KEY"] = invalid_list_jwt
                import contextlib
                import io
                stderr_buf = io.StringIO()
                with contextlib.redirect_stderr(stderr_buf):
                    self.assertEqual(helper.main(["write-xcconfig", "--output", str(xcconfig)]), 1)
                self.assertIn("ERROR:", stderr_buf.getvalue())
                os.environ["SUPABASE_ANON_KEY"] = valid_env["SUPABASE_ANON_KEY"]
                plist.write_bytes(plistlib.dumps(valid_env))
                self.assertEqual(helper.main(["write-xcconfig", "--output", str(xcconfig)]), 0)
                self.assertEqual(helper.main(["verify-plist", "--plist", str(plist)]), 0)
            finally:
                if saved_url is not None:
                    os.environ["SUPABASE_URL"] = saved_url
                else:
                    os.environ.pop("SUPABASE_URL", None)
                if saved_key is not None:
                    os.environ["SUPABASE_ANON_KEY"] = saved_key
                else:
                    os.environ.pop("SUPABASE_ANON_KEY", None)

    def test_workflows_do_not_run_repo_scripts_before_checkout_and_ipa_uses_pinned_ios_release(self) -> None:
        for path in sorted(WORKFLOWS.glob("*.yml")):
            text = path.read_text(encoding="utf-8")
            jobs = re.findall(
                r"(?ms)^  ([a-z][a-z0-9-]*):\n(.*?)(?=^  [a-z][a-z0-9-]*:\n|\Z)",
                text,
            )
            self.assertTrue(jobs, f"No jobs parsed in {path.name}")
            for job_name, job_body in jobs:
                if "steps:" not in job_body:
                    continue
                pre_checkout = (
                    job_body.split("actions/checkout@", 1)[0]
                    if "actions/checkout@" in job_body
                    else job_body
                )
                with self.subTest(workflow=path.name, job=job_name):
                    self.assertNotIn(".github/scripts/", pre_checkout)
                    self.assertNotIn("./.github/", pre_checkout)

        ipa = workflow("ios-release-ipa.yml")
        checkout_idx = ipa.index("uses: actions/checkout@")
        fetch_idx = ipa.index("/${{ github.workflow_sha }}/.github/scripts/$script")
        bump_idx = ipa.index('python3 "$RUNNER_TEMP/ios-release.py" bump-build-number')
        legacy_idx = ipa.index('python3 "$RUNNER_TEMP/ios-release.py" install-legacy-framework')
        signing_idx = ipa.index('python3 "$RUNNER_TEMP/ios-release.py" install-signing')
        self.assertLess(checkout_idx, fetch_idx)
        self.assertLess(fetch_idx, bump_idx)
        self.assertLess(bump_idx, legacy_idx)
        self.assertLess(legacy_idx, signing_idx)
        # Every other reference to ios-release.py in ios-release-ipa.yml must go through
        # $RUNNER_TEMP/ios-release.py so historical source_ref checkouts cannot fail.
        self.assertNotIn(".github/scripts/ios-release.py", ipa)

    def test_pinned_ios_helpers_execute_without_helpers_in_the_source_checkout(self) -> None:
        bash = shutil.which("bash")
        if os.name == "nt":
            bash = str(Path(os.environ.get("ProgramFiles", "C:/Program Files")) / "Git/bin/bash.exe")
        if not bash or not Path(bash).is_file():
            self.skipTest("Bash is required for the historical source-ref regression")

        revision = "a" * 40
        helper_names = ("ios-release.py", "ios_supabase_config.py", "tvos-release.py")
        for name, job_name in (
            ("ios-release-ipa.yml", "build-and-attach"),
            ("ios-testflight.yml", "build"),
            ("ios-testflight.yml", "upload-and-distribute"),
        ):
            with self.subTest(workflow=name, job=job_name), tempfile.TemporaryDirectory() as raw:
                fixture = Path(raw)
                checkout = fixture / "historical-source"
                checkout.mkdir()
                tools_dir = fixture / "runner-temp"
                tools_dir.mkdir()
                authoritative = fixture / "workflow-revision"
                authoritative.mkdir()
                for script_name in helper_names:
                    shutil.copyfile(ROOT / ".github/scripts" / script_name, authoritative / script_name)

                # The source checkout deliberately has no .github/scripts directory.
                # curl serves only the immutable workflow revision, without network access.
                fake_curl = fixture / "fake_curl.py"
                fake_curl.write_text(
                    "import os, shutil, sys\n"
                    "from pathlib import Path\n"
                    "args = sys.argv[1:]\n"
                    "url = next(arg for arg in args if arg.startswith('https://'))\n"
                    "expected = 'https://raw.githubusercontent.com/example/phoenix/' + os.environ['WORKFLOW_REVISION'] + '/.github/scripts/'\n"
                    "assert url.startswith(expected), url\n"
                    "name = url[len(expected):]\n"
                    "assert '/' not in name\n"
                    "destination = args[args.index('--output') + 1]\n"
                    "shutil.copyfile(Path(os.environ['AUTHORITATIVE_HELPERS']) / name, destination)\n"
                    "with open(os.environ['FETCH_LOG'], 'a') as log: log.write(url + '\\n')\n",
                    encoding="utf-8",
                )
                body = self.job(workflow(name), job_name)
                fetch = body.split("      - name: Fetch pinned iOS release helpers\n", 1)[1]
                fetch = fetch.split("      - name:", 1)[0]
                script = textwrap.dedent(fetch.split("        run: |\n", 1)[1])
                script = script.replace("${{ github.repository }}", "example/phoenix")
                script = script.replace("${{ github.workflow_sha }}", revision)
                prefix = "python3() { " + shlex.quote(Path(sys.executable).as_posix()) + ' "$@"; }\n'
                prefix += "curl() { python3 " + shlex.quote(fake_curl.as_posix()) + ' "$@"; }\n'
                result = subprocess.run(
                    [bash, "-eo", "pipefail", "-c", prefix + script], cwd=checkout,
                    env=os.environ | {
                        "RUNNER_TEMP": tools_dir.as_posix(), "GH_TOKEN": "fixture-token",
                        "AUTHORITATIVE_HELPERS": authoritative.as_posix(),
                        "WORKFLOW_REVISION": revision, "FETCH_LOG": str(fixture / "fetch.log"),
                    },
                    capture_output=True, text=True, check=False,
                )
                self.assertEqual(result.returncode, 0, result.stderr)
                urls = (fixture / "fetch.log").read_text().splitlines()
                self.assertEqual([url.rsplit("/", 1)[1] for url in urls], list(helper_names))
                self.assertNotIn("python3 .github/scripts/ios", body)
                self.assertIn('python3 "$RUNNER_TEMP/ios-release.py"', body)

                config_env = os.environ | {
                    "SUPABASE_URL": "https://fixture.supabase.co",
                    "SUPABASE_ANON_KEY": "sb_publishable_fixture",
                }
                config_helper = tools_dir / "ios_supabase_config.py"
                config = checkout / "Supabase.xcconfig"
                plist = checkout / "Info.plist"
                plist.write_bytes(plistlib.dumps({key: config_env[key] for key in ("SUPABASE_URL", "SUPABASE_ANON_KEY")}))
                for command in (
                    [str(tools_dir / "ios-release.py"), "--help"],
                    [str(config_helper), "write-xcconfig", "--output", str(config)],
                    [str(config_helper), "verify-plist", "--plist", str(plist)],
                ):
                    result = subprocess.run(
                        [sys.executable, *command], cwd=checkout, env=config_env,
                        capture_output=True, text=True, check=False,
                    )
                    self.assertEqual(result.returncode, 0, result.stderr)
                self.assertIn("https:/$()/fixture.supabase.co", config.read_text())


if __name__ == "__main__":
    unittest.main()
