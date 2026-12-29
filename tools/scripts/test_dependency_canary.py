import unittest
from pathlib import Path

import dependency_canary as canary


class CanaryTest(unittest.TestCase):
    def setUp(self):
        self.files = {canary.CATALOG: """[versions]
activityCompose = "1.9.2"
[libraries]
compose = { module = "androidx.activity:activity-compose", version.ref = "activityCompose" }
""", canary.PROPERTIES: "bom=2026.06.01\n"}

    def test_stable_is_default_and_compares_numeric_versions(self):
        versions = {"1.9.9", "1.10.0", "1.11.0-rc01", "9.0.0-SNAPSHOT", "9.0.0\nextra=bad"}
        updated = canary.candidates(self.files, ["activityCompose"], fetch=lambda _: versions)
        self.assertIn('activityCompose = "1.10.0"', updated[canary.CATALOG])
        self.assertIn('activityCompose = "1.9.2"', self.files[canary.CATALOG])

    def test_preview_order_and_stable_promotion(self):
        key = lambda v: canary.version_key(v, True)
        ordered = ["1.9.9", "1.10.0-alpha02", "1.10.0-Beta1", "1.10.0-rc01", "1.10.0"]
        self.assertEqual(sorted(reversed(ordered), key=key), ordered)
        update = canary.candidates(self.files, ["activityCompose"], True, lambda _: set(ordered[:-1]))
        self.assertIn("1.10.0-rc01", update[canary.CATALOG])

    def test_preview_suffixes_are_optional_and_numeric(self):
        ordered = ["2.5.0-Alpha", "2.5.0-Beta", "2.5.0-RC", "2.5.0-rc01", "2.5.0-RC.2", "2.5.0-RC10"]
        for value in ordered:
            self.assertIsNone(canary.version_key(value, False))
        self.assertEqual(sorted(reversed(ordered), key=lambda v: canary.version_key(v, True)), ordered)
        for invalid in ("2.5.0-RC.", "2.5.0-rc.2.1", "2.5.0-Beta-SNAPSHOT", "2.5.0-RC\nextra=bad"):
            self.assertIsNone(canary.version_key(invalid, True))

    def test_shared_pin_requires_plugin_and_all_library_variants(self):
        files = {canary.CATALOG: """[versions]
composeMultiplatform = "1.0.0"
[libraries]
ui = { module = "org.jetbrains.compose.ui:ui", version.ref = "composeMultiplatform" }
foundation = { group = "org.jetbrains.compose.foundation", name = "foundation", version.ref = "composeMultiplatform" }
"""}
        published = {
            "org.jetbrains.compose:compose-gradle-plugin": {"1.1.0", "1.3.0", "1.4.0"},
            "org.jetbrains.compose.ui:ui": {"1.1.0", "1.2.0", "1.3.0"},
            "org.jetbrains.compose.foundation:foundation": {"1.1.0", "1.2.0", "1.4.0"},
        }
        updated = canary.candidates(files, ["composeMultiplatform"], fetch=published.__getitem__)
        self.assertIn('composeMultiplatform = "1.1.0"', updated[canary.CATALOG])
        published["org.jetbrains.compose.ui:ui"].remove("1.1.0")
        with self.assertRaisesRegex(ValueError, "no common versions"):
            canary.candidates(files, ["composeMultiplatform"], fetch=published.__getitem__)

    def test_litert_requires_the_gpu_api_to_move_with_the_runtime(self):
        files = {p: Path(p).read_text() for p in (canary.CATALOG, canary.PROPERTIES)}
        def versions(module):
            return {"1.4.2"} if module.endswith(":litert-gpu-api") else {"1.4.2", "2.5.0"}
        self.assertEqual(canary.candidates(files, ["litert"], fetch=versions), files)

    def test_no_downgrade_and_no_partial_update_on_bad_metadata(self):
        self.assertEqual(canary.candidates(self.files, ["bom"], fetch=lambda _: {"2026.05.00"}), self.files)
        with self.assertRaises(ValueError):
            canary.candidates(self.files, ["bom", "activityCompose"],
                              fetch=lambda module: {"2026.12.00"} if module.endswith(":compose-bom") else set())
        self.assertEqual(self.files[canary.PROPERTIES], "bom=2026.06.01\n")

    def test_pins_and_workflow_match_actual_build(self):
        files = {p: Path(p).read_text() for p in (canary.CATALOG, canary.PROPERTIES)}
        pins = [name for group in canary.GROUPS.values() for name in group]
        self.assertEqual(canary.candidates(files, pins, fetch=lambda _: {"0.0.0"}), files)
        workflow = Path(".github/workflows/dependency-canary.yml").read_text()
        self.assertIn("options: [all, " + ", ".join(canary.GROUPS) + "]", workflow)
        renderer = next(line.strip() for line in Path(".github/workflows/checks.yml").read_text().splitlines()
                        if line.strip().startswith("ref: "))
        self.assertIn(renderer, workflow)
        # ci_android exports ANDROID_NDK_HOME through GITHUB_ENV for subsequent steps.
        steps = workflow.split("\n      - ")
        sdk = next(i for i, step in enumerate(steps) if "bash tools/scripts/ci_android.sh" in step)
        gradle = next(i for i, step in enumerate(steps) if "./gradlew " in step)
        self.assertLess(sdk, gradle)
        for i in (sdk, gradle):
            self.assertIn("if: steps.plan.outputs.changed == 'true'", steps[i])
