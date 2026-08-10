#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Create a reusable four-mode OLGR-BFT TimeSensitive latency comparison."""

from __future__ import annotations

import argparse
import csv
import json
import re
from pathlib import Path
from typing import Dict, Iterable, List, Tuple

import matplotlib

matplotlib.use("Agg")

import matplotlib.pyplot as plt
import numpy as np


INTERVAL_COUNT = 30
DEFAULT_EXPECTED_ON_CHAIN_INTERVAL_US = 300_000
CASE_ORDER = (
    ("Normal Static", "#4c78a8"),
    ("Normal Dynamic", "#f58518"),
    ("TS Static", "#54a24b"),
    ("TS Dynamic", "#b279a2"),
)
REQUIRED_INTERVAL_COLUMNS = (
    "IntervalIndex",
    "IntervalStartTime",
    "IntervalEndTime",
    "GeneratedTimeSensitiveTxnCount",
    "CompletedTimeSensitiveTxnCount",
    "ExceededTimeSensitiveTxnCount",
    "UncommittedTimeSensitiveTxnCount",
    "TimeCumulativeValueUs",
    "TimeCumulativeValueMs",
)


def parse_arguments() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Compare TimeSensitive full-latency cumulative values across four OLGR-BFT modes."
    )
    parser.add_argument("--normal-static", type=Path, required=True)
    parser.add_argument("--normal-dynamic", type=Path, required=True)
    parser.add_argument("--ts-static", type=Path, required=True)
    parser.add_argument("--ts-dynamic", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True, help="Four-panel comparison PNG")
    parser.add_argument("--interval-summary-output", type=Path, required=True, help="Reusable 120-row CSV")
    parser.add_argument("--experiment-summary-output", type=Path, required=True, help="Reusable four-row CSV")
    parser.add_argument(
        "--expected-on-chain-interval-us",
        type=int,
        default=DEFAULT_EXPECTED_ON_CHAIN_INTERVAL_US,
        help="Expected strict latency threshold in microseconds; default: 300000.",
    )
    return parser.parse_args()


def read_interval_rows(case_name: str, directory: Path) -> List[Dict[str, str]]:
    path = directory / "TimeSensitiveTransactionTimeCumulativeSummary1.csv"
    if not path.is_file():
        raise FileNotFoundError(f"{case_name}: missing interval summary {path}")
    with path.open("r", encoding="utf-8-sig", newline="") as handle:
        reader = csv.DictReader(handle)
        if reader.fieldnames is None:
            raise ValueError(f"{case_name}: interval summary has no header")
        missing = set(REQUIRED_INTERVAL_COLUMNS).difference(reader.fieldnames)
        if missing:
            raise ValueError(f"{case_name}: missing columns {', '.join(sorted(missing))}")
        rows = list(reader)
    if len(rows) != INTERVAL_COUNT:
        raise ValueError(f"{case_name}: expected {INTERVAL_COUNT} intervals, found {len(rows)}")
    previous_end = None
    for expected_index, row in enumerate(rows):
        index = int(row["IntervalIndex"])
        start = int(row["IntervalStartTime"])
        end = int(row["IntervalEndTime"])
        if index != expected_index or start < 0 or end <= start:
            raise ValueError(f"{case_name}: invalid interval row {expected_index}")
        if previous_end is not None and start != previous_end:
            raise ValueError(f"{case_name}: intervals are not contiguous")
        if any(int(row[column]) < 0 for column in REQUIRED_INTERVAL_COLUMNS[3:-1]):
            raise ValueError(f"{case_name}: negative count or cumulative value at interval {index}")
        previous_end = end
    return rows


def read_static(directory: Path) -> Dict[str, object]:
    path = directory / "static1.json"
    if not path.is_file():
        raise FileNotFoundError(f"Missing static configuration: {path}")
    with path.open("r", encoding="utf-8") as handle:
        return json.load(handle)["NetProtocolSetting"][0]


def read_stop_line(directory: Path) -> str:
    path = directory / "DEBUGGER1.txt"
    if not path.is_file():
        return ""
    for line in path.read_text(encoding="utf-8", errors="replace").splitlines():
        if line.startswith("BFT StopReason:"):
            return line.strip()
    return ""


def read_transaction_counts(case_name: str, directory: Path) -> Tuple[int, int, int, int, int]:
    path = directory / "TimeSensitiveTransactionLatencySummary1.csv"
    if not path.is_file():
        raise FileNotFoundError(f"{case_name}: missing transaction summary {path}")
    with path.open("r", encoding="utf-8-sig", newline="") as handle:
        rows = list(csv.DictReader(handle))
    completed = [row for row in rows if row["FirstCommitExecuteCompletionTime"]]
    exceeded = [row for row in completed if row["ExceededExpectedInterval"] == "true"]
    uncommitted = [row for row in rows if not row["FirstCommitExecuteCompletionTime"]]
    contribution = sum(int(row["CumulativeContributionUs"]) for row in rows)
    if any(int(row["FirstCommitExecuteCompletionTime"]) < int(row["GenerationTime"]) for row in completed):
        raise ValueError(f"{case_name}: completion time precedes generation time")
    if any(int(row["CumulativeContributionUs"]) != 0 for row in uncommitted):
        raise ValueError(f"{case_name}: uncommitted transaction has a cumulative contribution")
    return len(rows), len(completed), len(exceeded), len(uncommitted), contribution


def build_case(case_name: str, directory: Path, expected_on_chain_interval_us: int) -> Dict[str, object]:
    rows = read_interval_rows(case_name, directory)
    static = read_static(directory)
    generated, completed, exceeded, uncommitted, transaction_contribution = read_transaction_counts(case_name, directory)
    interval_generated = sum(int(row["GeneratedTimeSensitiveTxnCount"]) for row in rows)
    interval_completed = sum(int(row["CompletedTimeSensitiveTxnCount"]) for row in rows)
    interval_exceeded = sum(int(row["ExceededTimeSensitiveTxnCount"]) for row in rows)
    interval_uncommitted = sum(int(row["UncommittedTimeSensitiveTxnCount"]) for row in rows)
    interval_contribution = sum(int(row["TimeCumulativeValueUs"]) for row in rows)
    if (generated, completed, exceeded, uncommitted, transaction_contribution) != (
        interval_generated,
        interval_completed,
        interval_exceeded,
        interval_uncommitted,
        interval_contribution,
    ):
        raise ValueError(f"{case_name}: transaction and interval totals disagree")
    if static.get("TIME_SENSITIVE_LATENCY_INTERVAL_COUNT") != INTERVAL_COUNT:
        raise ValueError(f"{case_name}: static interval count is not {INTERVAL_COUNT}")
    if static.get("TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US") != expected_on_chain_interval_us:
        raise ValueError(
            f"{case_name}: expected latency threshold is not {expected_on_chain_interval_us} us"
        )
    return {
        "case": case_name,
        "directory": directory,
        "rows": rows,
        "static": static,
        "stop_line": read_stop_line(directory),
        "generated": generated,
        "completed": completed,
        "exceeded": exceeded,
        "uncommitted": uncommitted,
        "cumulative_us": transaction_contribution,
    }


def format_interval(start_us: int, end_us: int) -> str:
    return f"{start_us / 1_000_000:.0f}-{end_us / 1_000_000:.0f}s"


def write_interval_summary(cases: Iterable[Dict[str, object]], output: Path) -> None:
    output.parent.mkdir(parents=True, exist_ok=True)
    fields = ["Case", "SourceDirectory", *REQUIRED_INTERVAL_COLUMNS]
    with output.open("w", encoding="utf-8", newline="") as handle:
        writer = csv.DictWriter(handle, fieldnames=fields)
        writer.writeheader()
        for case in cases:
            for row in case["rows"]:
                writer.writerow({
                    "Case": case["case"],
                    "SourceDirectory": str(case["directory"]),
                    **{field: row[field] for field in REQUIRED_INTERVAL_COLUMNS},
                })


def write_experiment_summary(cases: Iterable[Dict[str, object]], output: Path) -> None:
    output.parent.mkdir(parents=True, exist_ok=True)
    fields = [
        "Case", "SourceDirectory", "Protocol", "OlgrMode", "ConfiguredP", "DynamicMembershipEnabled",
        "MembershipVersionAtStart", "MaxTransactionsPerBlock", "ProcessingBaseline", "RateScale",
        "ExpectedOnChainIntervalUs", "IntervalCount", "GeneratedTimeSensitiveTxnCount",
        "CompletedTimeSensitiveTxnCount", "ExceededTimeSensitiveTxnCount", "UncommittedTimeSensitiveTxnCount",
        "TimeCumulativeValueUs", "TimeCumulativeValueMs", "StopSummary",
    ]
    with output.open("w", encoding="utf-8", newline="") as handle:
        writer = csv.DictWriter(handle, fieldnames=fields)
        writer.writeheader()
        for case in cases:
            static = case["static"]
            writer.writerow({
                "Case": case["case"],
                "SourceDirectory": str(case["directory"]),
                "Protocol": static.get("ALGO"),
                "OlgrMode": static.get("OLGR_MODE"),
                "ConfiguredP": static.get("OLGR_PARALLEL_LEADER_COUNT"),
                "DynamicMembershipEnabled": static.get("OLGR_DYNAMIC_MEMBERSHIP_ENABLED"),
                "MembershipVersionAtStart": static.get("OLGR_MEMBERSHIP_VERSION_AT_START"),
                "MaxTransactionsPerBlock": static.get("MAX_TRANSACTIONS_PER_BLOCK"),
                "ProcessingBaseline": static.get("CONSENSUS_PROCESSING_BASELINE_LABEL"),
                "RateScale": static.get("BLOCKCHAIN_TRANSACTION_RATE_RATIO"),
                "ExpectedOnChainIntervalUs": static.get("TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US"),
                "IntervalCount": static.get("TIME_SENSITIVE_LATENCY_INTERVAL_COUNT"),
                "GeneratedTimeSensitiveTxnCount": case["generated"],
                "CompletedTimeSensitiveTxnCount": case["completed"],
                "ExceededTimeSensitiveTxnCount": case["exceeded"],
                "UncommittedTimeSensitiveTxnCount": case["uncommitted"],
                "TimeCumulativeValueUs": case["cumulative_us"],
                "TimeCumulativeValueMs": case["cumulative_us"] / 1_000.0,
                "StopSummary": case["stop_line"],
            })


def plot(cases: List[Dict[str, object]], output: Path, expected_on_chain_interval_us: int) -> None:
    max_cumulative_ms = max(
        float(row["TimeCumulativeValueMs"])
        for case in cases for row in case["rows"]
    )
    figure, axes = plt.subplots(2, 2, figsize=(21, 13), sharex=True, sharey=True, constrained_layout=True)
    for axis, case, (_, color) in zip(axes.flat, cases, CASE_ORDER):
        rows = case["rows"]
        positions = np.arange(INTERVAL_COUNT)
        cumulative_ms = np.array([float(row["TimeCumulativeValueMs"]) for row in rows])
        exceeded = np.array([int(row["ExceededTimeSensitiveTxnCount"]) for row in rows])
        starts = [int(row["IntervalStartTime"]) for row in rows]
        ends = [int(row["IntervalEndTime"]) for row in rows]
        bars = axis.bar(positions, cumulative_ms, width=0.76, color=color, edgecolor="#303030", linewidth=0.7)
        label_offset = max(1.0, max_cumulative_ms * 0.012)
        for bar, count in zip(bars, exceeded):
            if count > 0:
                axis.text(
                    bar.get_x() + bar.get_width() / 2,
                    bar.get_height() + label_offset,
                    str(count),
                    ha="center", va="bottom", fontsize=7.5, fontweight="bold", color="#252525",
                )
        static = case["static"]
        axis.set_title(
            f"{case['case']} | mode={static.get('OLGR_MODE')} | dynamic={static.get('OLGR_DYNAMIC_MEMBERSHIP_ENABLED')}",
            fontweight="bold", fontsize=13,
        )
        axis.grid(axis="y", linestyle=":", alpha=0.45)
        axis.set_axisbelow(True)
        axis.set_ylim(0, max_cumulative_ms * 1.13 if max_cumulative_ms > 0 else 1.0)
        axis.set_xticks(positions)
        axis.set_xticklabels([format_interval(start, end) for start, end in zip(starts, ends)], rotation=52, ha="right", fontsize=7.5)
    for axis in axes[:, 0]:
        axis.set_ylabel("Cumulative excess delay", fontweight="bold")
    for axis in axes[1, :]:
        axis.set_xlabel("TimeSensitive transaction generation-time interval", fontweight="bold")
    threshold_ms = expected_on_chain_interval_us / 1_000
    figure.suptitle(
        "OLGR-BFT TimeSensitive Timeout Cumulative Value Comparison",
        fontsize=16, fontweight="bold",
    )
    output.parent.mkdir(parents=True, exist_ok=True)
    figure.savefig(output, dpi=190, bbox_inches="tight")
    plt.close(figure)


def main() -> None:
    arguments = parse_arguments()
    directory_by_case = {
        "Normal Static": arguments.normal_static,
        "Normal Dynamic": arguments.normal_dynamic,
        "TS Static": arguments.ts_static,
        "TS Dynamic": arguments.ts_dynamic,
    }
    if arguments.expected_on_chain_interval_us <= 0:
        raise ValueError("expected on-chain interval must be positive")
    cases = [
        build_case(case_name, directory_by_case[case_name], arguments.expected_on_chain_interval_us)
        for case_name, _ in CASE_ORDER
    ]
    write_interval_summary(cases, arguments.interval_summary_output)
    write_experiment_summary(cases, arguments.experiment_summary_output)
    plot(cases, arguments.output, arguments.expected_on_chain_interval_us)


if __name__ == "__main__":
    main()
