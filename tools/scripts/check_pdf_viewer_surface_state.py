#!/usr/bin/env python3
"""Statically audit the typed PdfViewerSurfaceState bridge.

The reader surface is populated from two composition phases (document setup and
the stateful reader host), so a property may be assigned more than once while
the composition is rebuilt. What must never happen is an assignment whose
runtime category disagrees with the declared type, or two assignments for one
property that disagree with each other. This check is source only and runs
without an APK.
"""

from __future__ import annotations

import re
import sys
from collections import Counter, defaultdict
from dataclasses import dataclass
from pathlib import Path


SOURCE = Path(__file__).resolve().parents[2] / (
    "app/src/main/kotlin/pdf/PdfViewerScreen.kt"
)


@dataclass(frozen=True)
class Field:
    line: int
    type_name: str
    kind: str
    requires_assignment: bool


@dataclass(frozen=True)
class Assignment:
    line: int
    kind: str
    rhs: str


@dataclass(frozen=True)
class Use:
    line: int
    kind: str


WRAPPER_TYPES = (
    "PdfViewerBanner",
    "PdfViewerSpeechBubbleDetector",
    "PdfViewerSuspendPageAction",
)

# The bridge owns the mutable slots. Setup owns the animated vertical insets
# and hands the viewport read-only state so only the viewport observes frames.
MUTABLE_SLOTS = (
    "density", "isPdfTabStripVisible", "dockHeightPx", "statusBarHeightDp",
    "navBarHeight", "activeTheme", "selectedTool",
)
VIEWPORT_STATES = ("verticalHeaderHeight", "verticalFooterHeight")


def declared_kind(type_name: str) -> str:
    if re.match(r"(?:androidx\.compose\.runtime\.)?MutableState<", type_name):
        return "state"
    if re.match(r"(?:androidx\.compose\.runtime\.)?State<", type_name):
        return "readonly"
    if "PdfViewerMutableValue<" in type_name:
        return "mutable"
    if any(wrapper in type_name for wrapper in WRAPPER_TYPES):
        return "wrapper"
    return "plain"


def assignment_kind(rhs: str, field_kind: str) -> str:
    rhs = rhs.strip()
    if rhs.startswith("inputs.") and rhs[7:] in MUTABLE_INPUTS:
        return "mutable"
    if rhs.startswith("pdfViewerMutableValue("):
        return "mutable"
    if any(rhs.startswith(wrapper) for wrapper in WRAPPER_TYPES):
        return "wrapper"
    if field_kind in ("state", "readonly"):
        return field_kind
    # A function-typed surface field is deliberately plain even when its
    # assignment is written as a lambda. The declared type is authoritative.
    return field_kind if rhs.startswith("{") else "plain"


def cast_kind(cast: str) -> str:
    return declared_kind(cast.strip())


def fail(messages: list[str]) -> None:
    for message in messages:
        print(f"FAIL: {message}", file=sys.stderr)
    raise SystemExit(1)


if not SOURCE.is_file():
    fail([f"source file not found: {SOURCE}"])

source = SOURCE.read_text(encoding="utf-8")
lines = source.splitlines()
content_inputs = source.partition("class PdfViewerScreenContentInputs(")[2].split("\n)", 1)[0]
MUTABLE_INPUTS = set(re.findall(r"val (\w+): PdfViewerMutableValue<", content_inputs))
try:
    class_start = next(
        index
        for index, line in enumerate(lines)
        if re.fullmatch(r"(?:private|internal) class PdfViewerSurfaceState\(scope: CoroutineScope\) \{", line.strip())
    )
    class_end = next(
        index
        for index in range(class_start + 1, len(lines))
        if re.match(r"(?:private|internal) class PdfViewerMutableValue\b", lines[index])
    )
except StopIteration:
    fail(["could not locate PdfViewerSurfaceState boundaries"])

state_lines = lines[class_start + 1 : class_end]
state_source = "\n".join(state_lines)
if "Any?" in state_source:
    fail(["PdfViewerSurfaceState still contains an untyped Any? field"])

fields: dict[str, Field] = {}
field_pattern = re.compile(
    r"^\s*(?P<lateinit>lateinit\s+)?(?:var|val)\s+"
    r"(?P<name>\w+)\s*(?::\s*(?P<type>[^=]+?)(?:\s*=.*)?|\s*=\s*(?P<init>.+))$"
)
for line_number, line in enumerate(state_lines, class_start + 2):
    match = field_pattern.match(line)
    if not match:
        continue
    type_name = (match.group("type") or "").strip()
    if not type_name and re.match(r"(?:androidx\.compose\.runtime\.)?mutableStateOf[<(]", match.group("init")):
        type_name = "MutableState<*>"
    fields[match.group("name")] = Field(
        line=line_number,
        type_name=type_name,
        kind=declared_kind(type_name),
        requires_assignment=bool(match.group("lateinit")),
    )

for expected, names in (("state", MUTABLE_SLOTS), ("readonly", VIEWPORT_STATES)):
    missing = [name for name in names if name not in fields or fields[name].kind != expected]
    if missing:
        fail([f"expected {expected} bridge fields: " + ", ".join(missing)])

# Declarations live in the host. Both files must obey the same bridge contract.
overlays = SOURCE.with_name("PdfViewerOverlays.kt")
if not overlays.is_file():
    fail([f"source file not found: {overlays}"])
overlay_start = len(lines) + 2
lines.extend(["", *overlays.read_text(encoding="utf-8").splitlines()])


def location(number: int) -> str:
    if number >= overlay_start:
        return f"{overlays.name}:{number - overlay_start + 1}"
    return f"{SOURCE.name}:{number}"


assignments: dict[str, list[Assignment]] = defaultdict(list)
assignment_pattern = re.compile(
    r"\bsurfaceState\.(?P<name>\w+)(?P<slot>\.value)?\s*=(?!=)\s*(?P<rhs>.*)$"
)
for line_number, line in enumerate(lines, 1):
    match = assignment_pattern.search(line)
    if not match:
        continue
    property_name = match.group("name")
    field = fields.get(property_name)
    rhs = match.group("rhs").strip()
    if not rhs and line_number < len(lines):
        rhs = lines[line_number].strip()
    if match.group("slot"):
        if field and field.kind != "state":
            fail([f"{location(line_number)}: cannot write .value of {property_name} ({field.kind})"])
        kind = "state"
    else:
        if property_name in MUTABLE_SLOTS:
            fail([f"{location(line_number)}: write {property_name}.value without replacing the state"])
        kind = assignment_kind(rhs, field.kind if field else "plain")
    assignments[property_name].append(
        Assignment(line=line_number, kind=kind, rhs=rhs)
    )

uses: dict[str, list[Use]] = defaultdict(list)
property_pattern = re.compile(r"\bsurfaceState\.(\w+)")
for line_number, line in enumerate(lines, 1):
    assignment_match = assignment_pattern.search(line)
    for match in property_pattern.finditer(line):
        property_name = match.group(1)
        if assignment_match and assignment_match.start("name") == match.start(1):
            continue
        tail = line[match.end() :]
        cast_match = re.search(r"\bas\s+([^);]+)", tail)
        fallback_kind = fields[property_name].kind if property_name in fields else "plain"
        uses[property_name].append(
            Use(
                line=line_number,
                kind=cast_kind(cast_match.group(1))
                if cast_match
                else fallback_kind,
            )
        )

failures: list[str] = []
unknown_assignments = sorted(set(assignments) - set(fields))
if unknown_assignments:
    failures.append(
        "assignments target undeclared fields: " + ", ".join(unknown_assignments)
    )

missing_assignments = sorted(
    name
    for name, field in fields.items()
    if (field.requires_assignment or name in MUTABLE_SLOTS) and name not in assignments
)
if missing_assignments:
    failures.append(
        "required fields without an assignment: " + ", ".join(missing_assignments)
    )

for property_name, values in sorted(assignments.items()):
    field = fields.get(property_name)
    if field is None:
        continue
    categories = {value.kind for value in values}
    if categories != {field.kind}:
        locations = ", ".join(
            f"{location(value.line)} ({value.kind})" for value in values
        )
        failures.append(
            f"{property_name} declared as {field.kind} but assigned as {locations}"
        )
    used_categories = {use.kind for use in uses.get(property_name, [])}
    incompatible_uses = used_categories - {field.kind}
    if incompatible_uses:
        failures.append(
            f"{property_name} declared as {field.kind} but read/cast as "
            f"{sorted(incompatible_uses)}"
        )

if failures:
    fail(failures)

kind_counts = Counter(field.kind for field in fields.values())
duplicate_writes = sum(1 for values in assignments.values() if len(values) > 1)
print(f"PdfViewerSurfaceState fields: {len(fields)}")
print(
    "field categories: "
    + ", ".join(
        f"{kind}={kind_counts.get(kind, 0)}"
        for kind in ("mutable", "state", "readonly", "plain", "wrapper")
    )
)
print(f"surface assignments: {sum(len(values) for values in assignments.values())}")
print(f"surface reads: {sum(len(values) for values in uses.values())}")
print(f"same-category repeated assignments: {duplicate_writes}")
print("PASS: PdfViewerSurfaceState assignments, duplicate writes, and casts are type-compatible")
