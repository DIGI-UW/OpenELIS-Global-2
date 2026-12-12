#!/usr/bin/env python3
"""Report backend instruction coverage by architectural layer from a JaCoCo CSV.

Parses JaCoCo CSV output (typically target/site/jacoco/jacoco.csv) and aggregates
instruction coverage across OpenELIS Global 2's architectural layers:
controller, service, dao, valueholder, form, other, and all.

Designed for both direct developer inspection and integration with
scripts/run-ci-checks.sh and .github/workflows/backend.yml.
"""

import argparse
import csv
from dataclasses import dataclass
from pathlib import Path
import sys

DEFAULT_CSV_PATH = Path("target/site/jacoco/jacoco.csv")

LAYERS = ("controller", "service", "dao", "valueholder", "form", "other")
ALL_GROUPS = (*LAYERS, "all")

LAYER_SEGMENTS = {
    "controller": ("controller",),
    "service": ("service", "services", "historyservices"),
    "dao": ("dao", "daoimpl"),
    "valueholder": ("valueholder",),
    "form": ("form", "formbean"),
}

REQUIRED_COLUMNS = ("PACKAGE", "INSTRUCTION_MISSED", "INSTRUCTION_COVERED")


@dataclass
class LayerCounts:
    """Instruction counts for a single layer or overall total."""

    missed: int = 0
    covered: int = 0

    @property
    def total(self) -> int:
        return self.missed + self.covered

    @property
    def percentage(self) -> float:
        if self.total == 0:
            return 0.0
        return (100.0 * self.covered) / self.total


def classify_layer(package_name: str) -> str:
    """Map a Java package name to its OpenELIS architectural layer."""
    segments = [segment.strip() for segment in package_name.split(".") if segment.strip()]
    for layer, keywords in LAYER_SEGMENTS.items():
        if any(segment in keywords for segment in segments):
            return layer
    return "other"


class EmptyReportError(ValueError):
    """Raised when a JaCoCo CSV contains zero total instructions."""


def read_jacoco_csv(csv_path: Path) -> dict[str, LayerCounts]:
    """Aggregate instruction coverage by architectural layer from a JaCoCo CSV."""
    if not csv_path.is_file():
        raise FileNotFoundError(
            f"JaCoCo CSV not found at {csv_path}. Run Maven tests (e.g., `mvn test jacoco:report`) first."
        )

    counts = {group: LayerCounts() for group in ALL_GROUPS}
    with csv_path.open("r", encoding="utf-8", newline="") as handle:
        reader = csv.DictReader(handle)
        if reader.fieldnames is None:
            raise ValueError(f"JaCoCo CSV at {csv_path} is missing a header row.")
        missing_columns = [column for column in REQUIRED_COLUMNS if column not in reader.fieldnames]
        if missing_columns:
            raise ValueError(
                f"JaCoCo CSV at {csv_path} is missing required columns: {', '.join(missing_columns)}"
            )

        for row_number, row in enumerate(reader, start=2):
            package = (row.get("PACKAGE") or "").strip()
            try:
                missed = int((row.get("INSTRUCTION_MISSED") or "").strip())
                covered = int((row.get("INSTRUCTION_COVERED") or "").strip())
            except ValueError as exc:
                raise ValueError(
                    f"Invalid instruction counts on row {row_number} of {csv_path}: {exc}"
                ) from exc
            if missed < 0 or covered < 0:
                raise ValueError(
                    f"Negative instruction counts on row {row_number} of {csv_path}"
                )

            layer = classify_layer(package)
            counts[layer].missed += missed
            counts[layer].covered += covered
            counts["all"].missed += missed
            counts["all"].covered += covered

    if counts["all"].total == 0:
        raise EmptyReportError(f"Unable to compute instruction coverage from {csv_path}: 0 instructions found.")

    return counts


def render_text(counts: dict[str, LayerCounts]) -> str:
    """Render a plain-text per-layer instruction coverage table."""
    lines = [
        "Backend layer coverage report (instruction coverage)",
        "----------------------------------------------------",
    ]
    for group in ALL_GROUPS:
        entry = counts[group]
        lines.append(
            f"{group:<12} : {entry.percentage:6.2f}% (covered={entry.covered}, total={entry.total})"
        )
    return "\n".join(lines) + "\n"


def render_markdown(counts: dict[str, LayerCounts]) -> str:
    """Render a Markdown summary table of per-layer instruction coverage."""
    lines = [
        "## Backend layer instruction coverage",
        "",
        "| Layer | Instruction coverage | Covered | Total |",
        "|---|--:|--:|--:|",
    ]
    for group in ALL_GROUPS:
        entry = counts[group]
        lines.append(
            f"| {group} | {entry.percentage:.2f}% | {entry.covered:,} | {entry.total:,} |"
        )
    return "\n".join(lines) + "\n"


def parse_layer_threshold(value: str) -> tuple[str, float]:
    """Parse a LAYER=PERCENT threshold specification."""
    layer, separator, raw_threshold = value.partition("=")
    if not separator or layer not in ALL_GROUPS:
        raise argparse.ArgumentTypeError(
            f"expected LAYER=PERCENT with LAYER in {', '.join(ALL_GROUPS)}, got {value!r}"
        )
    try:
        threshold = float(raw_threshold)
    except ValueError as exc:
        raise argparse.ArgumentTypeError(f"invalid percentage in {value!r}") from exc
    if not 0.0 <= threshold <= 100.0:
        raise argparse.ArgumentTypeError(f"threshold must be between 0 and 100, got {threshold}")
    return layer, threshold


def check_thresholds(
    counts: dict[str, LayerCounts], min_overall: float | None, min_layers: list[tuple[str, float]]
) -> list[str]:
    """Evaluate optional instruction coverage thresholds and return violation messages."""
    thresholds: dict[str, float] = {}
    if min_overall is not None:
        thresholds["all"] = min_overall
    for layer, threshold in min_layers:
        thresholds[layer] = threshold

    failures = []
    for group, minimum in thresholds.items():
        actual = counts[group].percentage
        if actual < minimum:
            failures.append(
                f"{group} instruction coverage {actual:.2f}% is below minimum {minimum:.2f}%"
            )
    return failures


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument(
        "csv_positional",
        nargs="?",
        metavar="CSV_PATH",
        help=f"path to JaCoCo CSV report (default: {DEFAULT_CSV_PATH})",
    )
    parser.add_argument(
        "--csv",
        dest="csv_flag",
        metavar="FILE",
        help=f"path to JaCoCo CSV report (default: {DEFAULT_CSV_PATH})",
    )
    parser.add_argument(
        "--summary",
        metavar="FILE",
        help="append the Markdown instruction coverage summary to this file",
    )
    parser.add_argument(
        "--min-overall",
        type=float,
        metavar="PERCENT",
        help="fail if overall instruction coverage is below PERCENT (0-100)",
    )
    parser.add_argument(
        "--min-layer",
        action="append",
        default=[],
        type=parse_layer_threshold,
        metavar="LAYER=PERCENT",
        help="fail if LAYER instruction coverage is below PERCENT (repeatable)",
    )
    return parser


def resolve_csv_path(args: argparse.Namespace) -> Path:
    if args.csv_positional and args.csv_flag:
        raise ValueError("Specify either positional CSV_PATH or --csv FILE, not both.")
    return Path(args.csv_flag or args.csv_positional or DEFAULT_CSV_PATH)


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)

    if args.min_overall is not None and not 0.0 <= args.min_overall <= 100.0:
        print(f"ERROR: --min-overall must be between 0 and 100, got {args.min_overall}", file=sys.stderr)
        return 2

    try:
        csv_path = resolve_csv_path(args)
        counts = read_jacoco_csv(csv_path)
    except EmptyReportError as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 3
    except (FileNotFoundError, ValueError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 2

    print(render_text(counts), end="")

    if args.summary:
        summary_path = Path(args.summary)
        summary_path.parent.mkdir(parents=True, exist_ok=True)
        with summary_path.open("a", encoding="utf-8") as handle:
            handle.write(render_markdown(counts))

    failures = check_thresholds(counts, args.min_overall, args.min_layer)
    for failure in failures:
        print(f"ERROR: {failure}", file=sys.stderr)
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
