"""Exercise the committed recipe inputs without writing tags or fetching upstream."""
import contextlib
import io
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

import fdroid_recipe


class RecipeTest(unittest.TestCase):
    def setUp(self):
        root = Path(__file__).resolve().parents[2]
        self.rev = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=root, text=True).strip()
        self.version = fdroid_recipe.field((root / 'app/build.gradle.kts').read_text(),
                                           r'^ +versionName = "([\w.-]+)"$')
        self.dir = tempfile.TemporaryDirectory()
        self.addCleanup(self.dir.cleanup)
        self.root = root

    def generate(self, release, tag=""):
        run = subprocess.check_output

        def git(args, **kwargs):
            if args[1] == "tag":
                self.assertEqual(args[2:], ["--points-at", self.rev, "--list", "v" + self.version])
                return tag
            return run(args, cwd=self.root, **kwargs)

        args = ["recipe", "--release"] if release else ["recipe"]
        with contextlib.chdir(self.dir.name), mock.patch.object(sys, "argv", args), \
                mock.patch.object(subprocess, "check_output", git), \
                contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
            fdroid_recipe.main()
            mode = "fdroid-release" if release else "fdroid-draft"
            output = Path("build", mode, self.rev)
            self.assertTrue((output / "srclibs/ComposeContent.yml").is_file())
            return (output / "metadata/io.github.fpqc.doxa.libre.yml").read_text()

    def test_rehearsal_has_no_upstream(self):
        recipe = self.generate(False)
        self.assertIn(f"commit: {self.rev}", recipe)
        self.assertNotIn("binary:", recipe)
        self.assertNotIn("AllowedAPKSigningKeys", recipe)

    def test_release_requires_correct_tag(self):
        with self.assertRaises(SystemExit):
            self.generate(True)

    def test_release_pins_cert_and_exact_asset(self):
        recipe = self.generate(True, "v" + self.version)
        self.assertIn(f"versionName: {self.version}-libre\n", recipe)
        self.assertIn(f"binary: https://github.com/fpqc/doxa/releases/download/v{self.version}/"
                      f"Doxa-libre-{self.version}.apk\n", recipe)
        self.assertIn(f"AllowedAPKSigningKeys: {fdroid_recipe.SIGNER}\n", recipe)
        self.assertIn(fdroid_recipe.SIGNER, (self.root / "docs/BUILDING.md").read_text())
