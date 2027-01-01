#!/usr/bin/env python3
"""Guard the reader inset formulas while PdfViewerScreen is split into composables.

Compare the host bindings and the extracted geometry with HEAD. The matching
behavior tests, including the visibility truth table, live in PdfOverlayGeometryTest.
"""

from __future__ import annotations

import re
import subprocess
import sys
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
SOURCE_REPO_PATH = "app/src/main/kotlin/pdf/PdfViewerScreen.kt"


def normalize(block: str) -> str:
    """Ignore formatting and comments while comparing formula blocks."""

    block = re.sub(r"//.*", "", block)
    block = re.sub(r"/\*.*?\*/", "", block, flags=re.DOTALL)
    return re.sub(r"\s+", "", block)


def committed_source(path: str) -> str:
    return subprocess.check_output(
        ["git", "show", f"HEAD:{path}"],
        cwd=ROOT,
        text=True,
    )


def block_between(source: str, start: str, end: str) -> str:
    start_index = source.find(start)
    if start_index < 0:
        raise AssertionError(f"missing formula anchor: {start}")
    end_index = source.find(end, start_index + len(start))
    if end_index < 0:
        raise AssertionError(f"missing formula terminator: {end}")
    return source[start_index:end_index]


def assert_contains(source: str, pattern: str, label: str) -> None:
    if re.search(pattern, source, flags=re.DOTALL) is None:
        raise AssertionError(f"missing {label}: /{pattern}/")


def assert_same_as_benchmark(current: str, benchmark: str, start: str, end: str, label: str) -> None:
    current_block = normalize(block_between(current, start, end))
    benchmark_block = normalize(block_between(benchmark, start, end))
    if current_block != benchmark_block:
        raise AssertionError(
            f"{label} differs from the committed Android benchmark\n"
            f"current:   {current_block}\n"
            f"benchmark: {benchmark_block}"
        )


def main() -> int:
    current = (ROOT / SOURCE_REPO_PATH).read_text()
    benchmark = committed_source(SOURCE_REPO_PATH)
    for name in ("PdfOverlayInsets.kt", "PdfDragGeometry.kt"):
        path = f"app/src/main/kotlin/pdf/{name}"
        if normalize((ROOT / path).read_text()) != normalize(committed_source(path)):
            raise AssertionError(f"{name} differs from HEAD; check the geometry tests")

    formula_blocks = (
        ("vertical dock insets", "val verticalHeaderHeight = animateDpAsState(", "var errorMessage by remember"),
        ("top overlay", "val topInset = rememberPdfOverlayInset(", "PdfViewerChromeMusicianAndIndicators("),
        ("playback overlay", "val playbackInset = rememberPdfOverlayInset(", "PdfSpeechOverlay("),
        ("drag clearance", "val dragClearancePx = pdfDragClearancePx(", "val verticalStatusBarHeightDp ="),
    )
    for label, start, end in formula_blocks:
        assert_same_as_benchmark(current, benchmark, start, end, label)

    assert_contains(current, r"val\s+showStandardBars\s*=\s*showBars\s*&&\s*!isEditMode", "standard-bar visibility")
    assert_contains(current, r"contentWindowInsets\s*=\s*WindowInsets\(0,\s*0,\s*0,\s*0\)", "scaffold inset opt-out")
    assert_contains(
        current,
        r"val\s+effectiveNavBarHeight\s*=\s*if\s*\(\s*isSplitPane\s*\)\s*0\s*else\s*navBarHeight",
        "split-view navigation-bar opt-out",
    )
    assert_contains(current, r"PdfSpeechOverlay\(surfaceState, playbackInset\)", "speech overlay inset")
    assert_contains(current, r"PdfAutoScrollOverlay\(surfaceState, playbackInset\)", "auto-scroll overlay inset")

    print("PASS: PDF viewport and overlay geometry match HEAD")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (AssertionError, subprocess.CalledProcessError) as error:
        print(f"FAIL: {error}", file=sys.stderr)
        raise SystemExit(1)
