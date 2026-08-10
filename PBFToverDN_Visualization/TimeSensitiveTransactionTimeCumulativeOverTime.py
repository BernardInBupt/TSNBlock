#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Plot generation-time-attributed TimeSensitive latency cumulative values."""

from __future__ import annotations

import argparse
import csv
import json
from pathlib import Path
from typing import Dict, List

import matplotlib

matplotlib.use("Agg")

import matplotlib.pyplot as plt
import numpy as np


REQUIRED_COLUMNS = {
    "IntervalIndex",
    "IntervalStartTime",
    "IntervalEndTime",
    "GeneratedTimeSensitiveTxnCount",
    "CompletedTimeSensitiveTxnCount",
    "ExceededTimeSensitiveTxnCount",
    "UncommittedTimeSensitiveTxnCount",
    "TimeCumulativeValueUs",
    "TimeCumulativeValueMs",
}
DEFAULT_INTERVAL_COUNT = 30
DEFAULT_EXPECTED_ON_CHAIN_INTERVAL_US = 300_000


def parse_arguments() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Plot the TimeSensitive full-latency cumulative value from its interval CSV."
    )
    parser.add_argument("csv_path", type=Path, help="TimeSensitiveTransactionTimeCumulativeSummary*.csv")
    parser.add_argument("--output", type=Path, required=True, help="Destination PNG path")
    parser.add_argument(
        "--expected-interval-count",
        type=int,
        default=DEFAULT_INTERVAL_COUNT,
        help="Expected count of contiguous generation-time intervals; default: 30.",
    )
    parser.add_argument(
        "--expected-on-chain-interval-us",
        type=int,
        default=DEFAULT_EXPECTED_ON_CHAIN_INTERVAL_US,
        help="Strict on-chain latency threshold in microseconds; default: 300000.",
    )
    return parser.parse_args()


def load_rows(csv_path: Path, expected_interval_count: int) -> List[Dict[str, str]]:
    if expected_interval_count <= 0:
        raise ValueError("expected interval count must be positive")
    if not csv_path.is_file():
        raise FileNotFoundError(f"Interval summary does not exist: {csv_path}")
    with csv_path.open("r", encoding="utf-8-sig", newline="") as handle:
        reader = csv.DictReader(handle)
        if reader.fieldnames is None:
            raise ValueError("Interval summary has no CSV header")
        missing = REQUIRED_COLUMNS.difference(reader.fieldnames)
        if missing:
            raise ValueError(f"Interval summary is missing columns: {', '.join(sorted(missing))}")
        rows = list(reader)
    if len(rows) != expected_interval_count:
        raise ValueError(f"Expected exactly {expected_interval_count} intervals, found {len(rows)}")

    normalized: List[Dict[str, str]] = []
    previous_end = None
    for expected_index, row in enumerate(rows):
        index = int(row["IntervalIndex"])
        start = int(row["IntervalStartTime"])
        end = int(row["IntervalEndTime"])
        cumulative_us = int(row["TimeCumulativeValueUs"])
        if index != expected_index:
            raise ValueError(
                f"Interval indexes must be contiguous 0..{expected_interval_count - 1}; "
                f"found {index} at row {expected_index}"
            )
        if start < 0 or end <= start or cumulative_us < 0:
            raise ValueError(f"Invalid interval values at index {index}")
        if previous_end is not None and start != previous_end:
            raise ValueError(f"Intervals are not contiguous between {expected_index - 1} and {expected_index}")
        for count_column in (
            "GeneratedTimeSensitiveTxnCount",
            "CompletedTimeSensitiveTxnCount",
            "ExceededTimeSensitiveTxnCount",
            "UncommittedTimeSensitiveTxnCount",
        ):
            if int(row[count_column]) < 0:
                raise ValueError(f"Negative {count_column} at interval {index}")
        previous_end = end
        normalized.append(row)
    return normalized


def format_range(start_us: int, end_us: int) -> str:
    return f"{start_us / 1_000_000:.0f}-{end_us / 1_000_000:.0f}s"


def resolve_experiment_label(csv_path: Path) -> str:
    """Derive the protocol/mode label from the colocated immutable run snapshot when available."""
    static_path = csv_path.parent / "static1.json"
    if not static_path.is_file():
        return "TimeSensitive Transaction Time Cumulative Value"
    try:
        with static_path.open("r", encoding="utf-8") as handle:
            payload = json.load(handle)
        setting = payload["NetProtocolSetting"][0]
        protocol = str(setting.get("ALGO", "OLGR-BFT")).rsplit(".", maxsplit=1)[-1]
        protocol_label = "OLGR-BFT" if protocol == "OLGRBFT" else protocol
        mode = str(setting.get("OLGR_MODE", "NORMAL")).upper()
        leaders = setting.get("OLGR_PARALLEL_LEADER_COUNT")
        membership = "Dynamic" if setting.get("OLGR_DYNAMIC_MEMBERSHIP_ENABLED") else "Static"
        if protocol == "OLGRBFT" and leaders is not None:
            return f"{protocol_label} {mode} {membership} P={leaders}: TimeSensitive Transaction Time Cumulative Value"
        return f"{protocol_label}: TimeSensitive Transaction Time Cumulative Value"
    except (OSError, ValueError, KeyError, IndexError, TypeError):
        # The plotting data remains valid even if an older experiment has no readable static snapshot.
        return "TimeSensitive Transaction Time Cumulative Value"


def plot(
    rows: List[Dict[str, str]],
    output_path: Path,
    expected_on_chain_interval_us: int,
    experiment_label: str,
) -> None:
    if expected_on_chain_interval_us <= 0:
        raise ValueError("expected on-chain interval must be positive")
    starts = np.array([int(row["IntervalStartTime"]) for row in rows])
    ends = np.array([int(row["IntervalEndTime"]) for row in rows])
    cumulative_ms = np.array([float(row["TimeCumulativeValueMs"]) for row in rows])
    exceeded = np.array([int(row["ExceededTimeSensitiveTxnCount"]) for row in rows])
    generated = np.array([int(row["GeneratedTimeSensitiveTxnCount"]) for row in rows])
    completed = np.array([int(row["CompletedTimeSensitiveTxnCount"]) for row in rows])
    uncommitted = np.array([int(row["UncommittedTimeSensitiveTxnCount"]) for row in rows])

    # Explicit margins remain stable when every bar is zero and all 30 interval labels are visible.
    figure, axis = plt.subplots(figsize=(18, 8.6))
    figure.subplots_adjust(left=0.075, right=0.985, top=0.88, bottom=0.25)
    positions = np.arange(len(rows))
    bars = axis.bar(
        positions,
        cumulative_ms,
        width=0.72,
        color="#cb6d38",
        edgecolor="#582f1f",
        linewidth=1.15,
        label="Full latency cumulative value",
    )
    max_value = float(cumulative_ms.max()) if len(cumulative_ms) else 0.0
    # A fixed offset of 1 ms makes Matplotlib expand a zero-only chart's bounding box by orders of
    # magnitude. Keep the labels inside an explicit small y range in that legitimate all-zero case.
    if max_value == 0.0:
        axis.set_ylim(0.0, 1.0)
        label_offset = 0.03
    else:
        label_offset = max_value * 0.018
    for bar, timeout_count in zip(bars, exceeded):
        axis.text(
            bar.get_x() + bar.get_width() / 2,
            bar.get_height() + label_offset,
            str(timeout_count),
            ha="center",
            va="bottom",
            fontsize=9.5,
            fontweight="bold",
            color="#582f1f",
        )

    # Keep the two calls separate for the older Matplotlib shipped in this study environment.
    axis.set_xticks(positions)
    axis.set_xticklabels(
        [format_range(start, end) for start, end in zip(starts, ends)],
        rotation=45,
        ha="right",
        fontsize=8.5,
    )
    axis.set_xlabel("Transaction generation-time interval", fontweight="bold")
    axis.set_ylabel("TimeSensitive time cumulative value (ms)", fontweight="bold")
    axis.set_title(
        experiment_label,
        fontsize=14,
        fontweight="bold",
        pad=15,
    )
    axis.grid(axis="y", linestyle=":", alpha=0.45)
    axis.set_axisbelow(True)
    axis.legend(loc="upper left", frameon=True)
    threshold_ms = expected_on_chain_interval_us / 1_000
    annotation = (
        f"{threshold_ms:g} ms threshold | first replica commit/execute completion | generation-time interval attribution\n"
        f"Full actual latency is summed only when latency > {threshold_ms:g} ms"
    )
    axis.text(
        0.5,
        -0.21,
        annotation,
        transform=axis.transAxes,
        ha="center",
        va="top",
        fontsize=10,
        color="#353535",
    )
    axis.text(
        0.99,
        0.98,
        "Generated / completed / uncommitted TS:\n"
        f"{generated.sum()} / {completed.sum()} / {uncommitted.sum()}",
        transform=axis.transAxes,
        ha="right",
        va="top",
        fontsize=9.5,
        bbox={"boxstyle": "round,pad=0.4", "facecolor": "#fff8ef", "edgecolor": "#c88a5c"},
    )
    output_path.parent.mkdir(parents=True, exist_ok=True)
    figure.savefig(output_path, dpi=190, bbox_inches="tight")
    plt.close(figure)


def main() -> None:
    arguments = parse_arguments()
    plot(
        load_rows(arguments.csv_path, arguments.expected_interval_count),
        arguments.output,
        arguments.expected_on_chain_interval_us,
        resolve_experiment_label(arguments.csv_path),
    )


if __name__ == "__main__":
    main()
