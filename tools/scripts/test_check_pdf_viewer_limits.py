"""Check both PDF facades without building an APK."""

from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest


class PdfLimitsTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac"), "requires JDK")
    def test_jvm_checks_overlay_entry_and_helper_lambdas(self):
        script = Path(__file__).with_name("check_pdf_viewer_jvm_method_limits.py")
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            # A tiny facade pair exercises the real classfile reader. Declare
            # a duplicate method in Screen to ensure it cannot mask a missing overlay.
            methods = """
                PdfViewerScreen PdfViewerDocumentSetup PdfViewerScreenContent
                PdfViewerScreenOverlays PdfViewerSurfaceContent PdfViewerDocumentViewport
                PdfViewerChromeSurface PdfViewerChromeMusicianAndIndicators
                PdfViewerChromeNavigation PdfViewerChromeBottomAndEditing PdfSpeechReturn
                PdfZoomIndicator PdfTextDockLayer PdfSpeechOverlay PdfAutoScrollOverlay
                PdfViewerPaginationPage PdfViewerReaderSurface
            """.split()
            entries = "".join(f"static void {name}() {{}}" for name in methods)
            overlay = "static void PdfViewerScreenOverlays() {}"
            args = ", ".join(f"int x{i}" for i in range(97))
            fixture = root / "Fixture.java"
            fixture.write_text(
                f"class PdfViewerScreenKt {{ {entries} }}\n"
                f"class PdfViewerOverlaysKt {{ {overlay} }}\n"
                "class Empty {}\n"
                f"class Oversized {{ {overlay} static void helper$lambda$0({args}) {{}} }}\n"
            )
            subprocess.run(["javac", str(fixture)], check=True)

            def check():
                return subprocess.run(
                    [sys.executable, str(script), str(root / "PdfViewerScreenKt.class")],
                    text=True, capture_output=True,
                )

            result = check()
            self.assertEqual(0, result.returncode, result.stderr)
            for stub, error in (
                ("Empty", "missing compiled reader method PdfViewerScreenOverlays"),
                ("Oversized", "97 captured parameter slots"),
            ):
                shutil.copyfile(root / f"{stub}.class", root / "PdfViewerOverlaysKt.class")
                result = check()
                self.assertEqual(1, result.returncode)
                self.assertIn(error, result.stderr)

    def test_dex_combines_surviving_lambda_families_and_checks_each_limit(self):
        script = Path(__file__).with_name("check_pdf_viewer_dex_limits.sh").read_text()
        checker = script.split("<<'PY'\n", 1)[1].split("\nPY", 1)[0]

        def dump(owner, registers=40, captures=1, slots=1):
            prefix = f"Lio/github/fpqc/doxa/pdf/{owner}Kt"
            fields = "".join(f"name          : 'f${i}'\n" for i in range(captures))
            return f"""Class descriptor  : '{prefix};'
Direct methods
name          : 'helper$lambda$0'
type          : '()V'
registers     : {registers}
Class descriptor  : '{prefix}$$ExternalSyntheticLambda0;'
Instance fields
{fields}Direct methods
name          : '<init>'
type          : '({'I' * slots})V'
registers     : 10
"""

        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "dump.txt"
            for owner, other in (("PdfViewerScreen", "PdfViewerOverlays"), ("PdfViewerOverlays", "PdfViewerScreen")):
                for data, error in (
                    (dump(owner), None),
                    (dump(owner) + dump(other, captures=201), "captures 201 fields"),
                    (dump(owner) + dump(other, registers=241), "uses 241 registers"),
                    (dump(owner) + dump(other, slots=241), "241 parameter slots"),
                    (dump("Other"), "no PDF viewer"),
                ):
                    with self.subTest(owner=owner, error=error):
                        path.write_text(data)
                        result = subprocess.run(
                            [sys.executable, "-", str(path)], input=checker, text=True, capture_output=True,
                        )
                        self.assertEqual(int(error is not None), result.returncode, result.stderr)
                        if error:
                            self.assertIn(error, result.stderr)


if __name__ == "__main__":
    unittest.main()
