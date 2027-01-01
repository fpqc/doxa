"""Regression fixtures for the source-only PDF surface check."""

from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest


SOURCE = """\
private class PdfViewerSurfaceState(scope: CoroutineScope) {
    val autoScroll = ReaderAutoScrollSession(scope)
    val activeTheme = mutableStateOf(defaultTheme)
    val selectedTool: androidx.compose.runtime.MutableState<Tool> = mutableStateOf(pen)
    var density: MutableState<Density> = mutableStateOf(d)
    var isPdfTabStripVisible: MutableState<Boolean> = mutableStateOf(false)
    var dockHeightPx: MutableState<Float> = mutableStateOf(0f)
    var statusBarHeightDp: MutableState<Dp> = mutableStateOf(0.dp)
    var navBarHeight: MutableState<Int> = mutableStateOf(0)
    lateinit var verticalHeaderHeight: State<Dp>
    lateinit var verticalFooterHeight: State<Dp>
    lateinit var selectionStyleSnapshot: PdfViewerMutableValue<List<PdfAnnotation>?>
}
private class PdfViewerMutableValue<T>
surfaceState.activeTheme.value = theme
surfaceState.selectedTool.value = tool
surfaceState.density.value = density
surfaceState.isPdfTabStripVisible.value = tabs
surfaceState.dockHeightPx.value = dockHeight
surfaceState.statusBarHeightDp.value = status
surfaceState.navBarHeight.value = nav
surfaceState.verticalHeaderHeight = header
surfaceState.verticalFooterHeight = footer
surfaceState.selectionStyleSnapshot =
    pdfViewerMutableValue({ snapshot }, { snapshot = it })
if (surfaceState.navBarHeight.value == 0) return
"""


class PdfSurfaceTest(unittest.TestCase):
    def check_source(self, source, overlay=""):
        with tempfile.TemporaryDirectory() as folder:
            script = Path(__file__).with_name("check_pdf_viewer_surface_state.py")
            copy = Path(folder) / "tools/scripts" / script.name
            copy.parent.mkdir(parents=True)
            shutil.copyfile(script, copy)
            viewer = Path(folder) / "app/src/main/kotlin/pdf/PdfViewerScreen.kt"
            viewer.parent.mkdir(parents=True)
            viewer.write_text(source, encoding="utf-8")
            if overlay is not None:
                viewer.with_name("PdfViewerOverlays.kt").write_text(overlay, encoding="utf-8")
            return subprocess.run([sys.executable, str(copy)], text=True, capture_output=True)

    def test_forwarding_preserves_the_input_delegate_kind(self):
        content = """private class PdfViewerScreenContentInputs(
    val snapshot: PdfViewerMutableValue<List<PdfAnnotation>?>,
)
"""
        source = SOURCE.replace("pdfViewerMutableValue({ snapshot }, { snapshot = it })", "inputs.snapshot")
        forwarded = self.check_source(content + source)
        self.assertEqual(0, forwarded.returncode, forwarded.stderr)
        unwrapped = self.check_source(content.replace("PdfViewerMutableValue", "List") + source)
        self.assertNotEqual(0, unwrapped.returncode)

    def test_state_handles_and_wrapped_selection(self):
        result = self.check_source(SOURCE)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("surface assignments: 10", result.stdout)

    def test_internal_bridge_and_overlay_share_the_contract(self):
        source = SOURCE.replace("private class", "internal class")
        assignment = "surfaceState.density.value = density"
        valid = self.check_source(source.replace(assignment, ""), assignment)
        self.assertEqual(0, valid.returncode, valid.stderr)
        for overlay, error in (
            (None, "source file not found"),
            ("surfaceState.density = density", "PdfViewerOverlays.kt:1: write density.value"),
            ("val bad = surfaceState.verticalFooterHeight as MutableState<Dp>", "read/cast as"),
            ("surfaceState.selectionStyleSnapshot = plainValue()", "declared as mutable but assigned"),
        ):
            with self.subTest(overlay=overlay):
                result = self.check_source(source, overlay)
                self.assertEqual(1, result.returncode)
                self.assertIn(error, result.stderr)

    def test_invalid_bindings(self):
        for old, new, error in (
            ("mutableStateOf(defaultTheme)", "defaultTheme", "expected state bridge fields: activeTheme"),
            ("selectedTool.value =", "selectedTool =", "write selectedTool.value"),
            ("navBarHeight.value = nav", "navBarHeight.value == nav", "without an assignment: navBarHeight"),
            ("verticalHeaderHeight: State", "verticalHeaderHeight: MutableState", "expected readonly bridge fields"),
            ("verticalFooterHeight =", "verticalFooterHeight.value =", "cannot write .value"),
            ("pdfViewerMutableValue(", "plainValue(", "declared as mutable but assigned"),
            ("dockHeightPx.value =", "missing.value =", "assignments target undeclared fields: missing"),
        ):
            with self.subTest(old=old):
                result = self.check_source(SOURCE.replace(old, new))
                self.assertEqual(1, result.returncode)
                self.assertIn(error, result.stderr)


if __name__ == "__main__":
    unittest.main()
