"""Compare per-block transaction counts around the shared 3-minute traffic peak."""

from __future__ import annotations

import argparse
import csv
from collections import defaultdict
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable

import matplotlib.pyplot as plt


REPO_ROOT = Path(__file__).resolve().parents[1]
OUTPUT_ROOT = REPO_ROOT / "PBFToverDN_Visualization" / "output"
OUTPUT_PATH = OUTPUT_ROOT / "不同共识协议面对高峰流量时出块变化对比图.png"
SIMULATION_DURATION_US = 180_000_000
INTERVAL_COUNT = 10


@dataclass(frozen=True)
class Experiment:
    label: str
    directory: str
    protocol: str


EXPERIMENTS = (
    Experiment(
        "Dynamic TS OLGR P=2",
        "OLGRBFTTSP2Y1BestEffortWaitLoad2xMaxBlock256Proc20xConst40xShrinkAll20P20",
        "OLGRBFT",
    ),
    Experiment(
        "Dynamic Normal OLGR P=2",
        "OLGRBFTNormalP2Y1BestEffortWaitLoad2xMaxBlock256Proc1x",
        "OLGRBFT",
    ),
    Experiment(
        "Static Normal OLGR P=2",
        "OLGRBFTNormalP2NoDynamicBestEffortWaitLoad2xMaxBlock256Proc1x",
        "OLGRBFT",
    ),
    Experiment(
        "ISSHotstuff P=2",
        "ISSHotStuffP2S1BestEffortWaitLoad2xMaxBlock256Proc1x",
        "ISSHotStuff",
    ),
    Experiment(
        "Hotstuff",
        "HotStuffBestEffortWaitLoad2xMaxBlock256Proc1x",
        "HotStuff",
    ),
)


def parse_arguments() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Create the five-experiment peak block-formation comparison figure."
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=OUTPUT_PATH,
        help="PNG output path. Defaults to the named comparison image in output/.",
    )
    return parser.parse_args()


def minutes(time_us: int) -> float:
    return time_us / 60_000_000.0


def load_rows(experiment: Experiment) -> list[dict[str, str]]:
    csv_path = OUTPUT_ROOT / experiment.directory / "HotStuffCommitSummary1.csv"
    if not csv_path.exists():
        raise FileNotFoundError(f"Missing commit summary for {experiment.label}: {csv_path}")
    with csv_path.open("r", encoding="utf-8", newline="") as handle:
        rows = list(csv.DictReader(handle))
    if not rows:
        raise ValueError(f"Empty commit summary for {experiment.label}: {csv_path}")
    return rows


def interval_averages(rows: Iterable[dict[str, str]]) -> tuple[list[float], list[float], float]:
    width_us = SIMULATION_DURATION_US / INTERVAL_COUNT
    values: list[list[int]] = [[] for _ in range(INTERVAL_COUNT)]
    for row in rows:
        index = min(INTERVAL_COUNT - 1, int(int(row["Time"]) / width_us))
        values[index].append(int(row["TxnCount"]))
    centers = [minutes(int((index + 0.5) * width_us)) for index in range(INTERVAL_COUNT)]
    averages = [sum(bucket) / len(bucket) if bucket else 0.0 for bucket in values]
    return centers, averages, minutes(int(width_us))


def round_statistics(rows: Iterable[dict[str, str]]) -> tuple[str | None, list[tuple[int, int, int]]]:
    rows = list(rows)
    round_column = "Year" if "Year" in rows[0] else "Epoch" if "Epoch" in rows[0] else None
    if round_column is None:
        return None, []
    totals: dict[int, list[int]] = defaultdict(lambda: [0, 0])
    for row in rows:
        round_id = int(row[round_column])
        totals[round_id][0] += int(row["TxnCount"])
        totals[round_id][1] = max(totals[round_id][1], int(row["Time"]))
    return round_column, [
        (round_id, total, end_time)
        for round_id, (total, end_time) in sorted(totals.items())
    ]


def membership_events(experiment: Experiment) -> list[dict[str, str]]:
    event_path = OUTPUT_ROOT / experiment.directory / "OLGRMembershipEventSummary1.csv"
    if not event_path.exists():
        return []
    with event_path.open("r", encoding="utf-8", newline="") as handle:
        return [
            row
            for row in csv.DictReader(handle)
            if row.get("Phase") == "LOCK_ACQUIRED" and row.get("EventType") in {"JOIN", "SHRINK"}
        ]


def plot_membership_events(axis: plt.Axes, events: Iterable[dict[str, str]]) -> None:
    labels_seen: set[str] = set()
    for event in events:
        is_join = event["EventType"] == "JOIN"
        event_label = "Scale up" if is_join else "Scale down"
        axis.axvline(
            minutes(int(event["Time"])),
            color="#238b45" if is_join else "#cb181d",
            linestyle="-." if is_join else ":",
            linewidth=2.0,
            alpha=0.9,
            label=event_label if event_label not in labels_seen else None,
            zorder=5,
        )
        labels_seen.add(event_label)


def plot_experiment(axis: plt.Axes, experiment: Experiment, max_round_total: int) -> None:
    rows = load_rows(experiment)
    times = [int(row["Time"]) for row in rows]
    txn_counts = [int(row["TxnCount"]) for row in rows]
    x_minutes = [minutes(value) for value in times]
    centers, averages, width_minutes = interval_averages(rows)

    axis.bar(
        centers,
        averages,
        width=width_minutes * 0.9,
        color="#ff7f0e",
        alpha=0.25,
        edgecolor="none",
        label="Interval average TxnCount",
        zorder=1,
    )

    is_ts_olgr = experiment.protocol == "OLGRBFT" and rows[0].get("OLGRMode") == "TS"
    if is_ts_olgr:
        ts_indexes = [
            index
            for index, row in enumerate(rows)
            if row.get("SegmentType") == "TS" or row.get("SegmentId") == "0"
        ]
        ts_index_set = set(ts_indexes)
        normal_indexes = [index for index in range(len(rows)) if index not in ts_index_set]
        axis.scatter(
            [x_minutes[index] for index in ts_indexes],
            [txn_counts[index] for index in ts_indexes],
            color="#d95f02",
            s=9,
            alpha=0.72,
            label="TS Segment 0 block TxnCount",
            zorder=2,
        )
        axis.scatter(
            [x_minutes[index] for index in normal_indexes],
            [txn_counts[index] for index in normal_indexes],
            color="#167d8d",
            s=9,
            alpha=0.65,
            marker="s",
            label="Normal Segment block TxnCount",
            zorder=2,
        )
    else:
        axis.scatter(
            x_minutes,
            txn_counts,
            color="#1f77b4",
            s=8,
            alpha=0.68,
            label="Committed block TxnCount",
            zorder=2,
        )

    round_column, totals = round_statistics(rows)
    right_axis = None
    if totals:
        right_axis = axis.twinx()
        right_axis.scatter(
            [minutes(end_time) for _, _, end_time in totals],
            [total for _, total, _ in totals],
            color="#9467bd",
            s=10,
            alpha=0.56,
            marker="^",
            label=f"{round_column} total TxnCount",
            zorder=3,
        )
        right_axis.set_ylim(0, max_round_total)
        right_axis.set_ylabel(f"TxnCount per {round_column.lower()}", color="#9467bd", fontsize=9)
        right_axis.tick_params(axis="y", labelcolor="#9467bd", labelsize=8)
        right_axis.grid(False)
    else:
        axis.text(
            0.99,
            0.93,
            "Single chain: no Year/Epoch total",
            transform=axis.transAxes,
            ha="right",
            va="top",
            fontsize=8,
            color="#555555",
        )

    plot_membership_events(axis, membership_events(experiment))
    for time_point in (0.5, 1.5, 2.5):
        axis.axvline(time_point, color="#777777", linestyle="--", linewidth=0.8, alpha=0.65, zorder=0)
    axis.set_xlim(0, 3.0)
    axis.set_ylim(0, 270)
    axis.set_title(experiment.label, loc="left", fontsize=13, fontweight="bold")
    axis.set_ylabel("TxnCount per committed block")
    axis.grid(axis="y", linestyle="--", alpha=0.25)

    handles, labels = axis.get_legend_handles_labels()
    if right_axis is not None:
        extra_handles, extra_labels = right_axis.get_legend_handles_labels()
        handles.extend(extra_handles)
        labels.extend(extra_labels)
    axis.legend(handles, labels, loc="upper left", fontsize=7.5, framealpha=0.9, ncol=2)


def main() -> None:
    arguments = parse_arguments()
    all_rows = [load_rows(experiment) for experiment in EXPERIMENTS]
    max_round_total = max(
        (total for rows in all_rows for _, total, _ in round_statistics(rows)[1]),
        default=1,
    )
    max_round_total = int(((max_round_total + 49) // 50) * 50)

    plt.rcParams["font.sans-serif"] = ["Microsoft YaHei", "SimHei", "DejaVu Sans"]
    plt.rcParams["axes.unicode_minus"] = False
    figure, axes = plt.subplots(len(EXPERIMENTS), 1, figsize=(16, 23), sharex=True, constrained_layout=True)
    figure.suptitle(
        "Block Formation Under Peak Traffic Across Consensus Protocols",
        fontsize=18,
        fontweight="bold",
    )

    for axis, experiment in zip(axes, EXPERIMENTS):
        plot_experiment(axis, experiment, max_round_total)

    axes[-1].set_xlabel("Simulation Time (minutes)")
    for time_point, label in ((0.5, "Stable"), (1.5, "Peak"), (2.5, "Return")):
        axes[-1].annotate(
            label,
            (time_point, 0),
            xytext=(0, -24),
            textcoords="offset points",
            ha="center",
            va="top",
            fontsize=9,
            color="#555555",
        )

    output_path = arguments.output.resolve()
    output_path.parent.mkdir(parents=True, exist_ok=True)
    figure.savefig(output_path, dpi=180, bbox_inches="tight")
    plt.close(figure)
    print(f"Output: {output_path}")
    print(f"Shared Year/Epoch total axis: 0..{max_round_total}")
    for experiment, rows in zip(EXPERIMENTS, all_rows):
        print(f"{experiment.label}: {len(rows)} committed blocks")


if __name__ == "__main__":
    main()
