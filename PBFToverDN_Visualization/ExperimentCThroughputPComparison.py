#!/usr/bin/env python3
"""Create the strict P=1..10 ExperimentC QC-threshold throughput comparison."""

from __future__ import annotations

import argparse
import csv
import json
import math
import re
from dataclasses import dataclass
from pathlib import Path

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt


SCRIPT_DIR = Path(__file__).resolve().parent
OUTPUT_ROOT = SCRIPT_DIR / "output"
BASE_TPS = 100.0
P_VALUES = tuple(range(1, 11))
FULL_BLOCK_QC_TARGET = 10
MEMORY_OPTIMIZED_SUFFIX = "Base100MemoryOptimized"


@dataclass(frozen=True)
class ExperimentSpec:
    protocol: str
    p: int
    segment_size: int
    directory: Path


@dataclass(frozen=True)
class ThroughputRow:
    protocol: str
    p: int
    segment_size: int
    final_multiplier_xbase: float
    full_block_qc_threshold_offered_tps: float
    final_rate_scale: float
    final_uniform_rate_per_flow_tx_per_sec: float
    completed_cycles: int
    full_block_qc_count: int
    simulation_time_us: int
    stop_reason: str
    source_directory: str


def parse_arguments() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Plot ExperimentC full-block QC offered-load thresholds for ISSHotStuff and OLGR-BFT."
    )
    parser.add_argument(
        "--output-root",
        type=Path,
        default=OUTPUT_ROOT,
        help="Root containing the 20 Base100 experiment directories.",
    )
    parser.add_argument(
        "--result-dir",
        type=Path,
        default=OUTPUT_ROOT / "ExperimentCThroughputP1toP10Base100MemoryOptimized",
        help="Directory for the strict 20-row CSV and final PNG.",
    )
    parser.add_argument(
        "--output-suffix",
        default=MEMORY_OPTIMIZED_SUFFIX,
        help="One uniform suffix shared by all 20 fresh ExperimentC source directories.",
    )
    parser.add_argument(
        "--start-p",
        type=int,
        default=1,
        help="First parallel-leader value to include (default: 1).",
    )
    parser.add_argument(
        "--end-p",
        type=int,
        default=10,
        help="Last parallel-leader value to include (default: 10).",
    )
    parser.add_argument(
        "--title-suffix",
        default="",
        help="Optional parenthesized context appended to the chart title, for example a ramp profile.",
    )
    parser.add_argument(
        "--title",
        default="ExperimentC Throughput Threshold Comparison (1XBase = 100 TPS)",
        help="Exact chart title before any optional --title-suffix is appended.",
    )
    parser.add_argument(
        "--allow-existing-result-dir",
        action="store_true",
        help="Replace only the generated CSV and PNG inside an explicitly selected existing result directory.",
    )
    parser.add_argument(
        "--source-suffix-map",
        default="",
        help=(
            "Optional semicolon-separated P-range mapping for experiments created with different "
            "output suffixes, for example '1-5=Legacy;6-9=Step05;10=FixedP10'. "
            "When omitted, --output-suffix applies to every requested P."
        ),
    )
    return parser.parse_args()


def parse_source_suffix_map(raw_value: str, p_values: tuple[int, ...], default_suffix: str) -> dict[int, str]:
    """Resolve an explicit suffix per P while rejecting ambiguous or incomplete mixed batches."""
    if not raw_value.strip():
        return {p: default_suffix for p in p_values}

    suffix_by_p: dict[int, str] = {}
    for entry in raw_value.split(";"):
        if "=" not in entry:
            raise ValueError(f"Invalid --source-suffix-map entry: {entry!r}")
        range_text, suffix = (part.strip() for part in entry.split("=", 1))
        if not suffix:
            raise ValueError(f"Output suffix is empty for range {range_text!r}")
        match = re.fullmatch(r"(\d+)(?:-(\d+))?", range_text)
        if match is None:
            raise ValueError(f"Invalid P range in --source-suffix-map: {range_text!r}")
        start = int(match.group(1))
        end = int(match.group(2) or start)
        if start < 1 or end > 10 or start > end:
            raise ValueError(f"P range outside [1, 10]: {range_text!r}")
        for p in range(start, end + 1):
            if p in suffix_by_p:
                raise ValueError(f"Duplicate source suffix mapping for P={p}")
            suffix_by_p[p] = suffix

    missing = [p for p in p_values if p not in suffix_by_p]
    extra = [p for p in suffix_by_p if p not in p_values]
    if missing or extra:
        raise ValueError(f"Source suffix map mismatch; missing={missing}, extra={extra}")
    return suffix_by_p


def expected_experiments(
    output_root: Path, suffix_by_p: dict[int, str], p_values: tuple[int, ...]
) -> list[ExperimentSpec]:
    experiments: list[ExperimentSpec] = []
    for p in p_values:
        output_suffix = suffix_by_p[p]
        experiments.append(
            ExperimentSpec(
                protocol="ISSHotStuff",
                p=p,
                segment_size=1,
                directory=output_root / f"ISSHotStuffP{p}S1ExperimentCThroughput{output_suffix}",
            )
        )
        experiments.append(
            ExperimentSpec(
                protocol="OLGRBFT",
                p=p,
                segment_size=1,
                directory=output_root / f"OLGRBFTNormalP{p}NoDynamicExperimentCThroughput{output_suffix}",
            )
        )
    return experiments


def parse_summary(path: Path) -> dict[str, str]:
    if not path.is_file():
        raise FileNotFoundError(f"Missing ExperimentC summary: {path}")
    result: dict[str, str] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if ":" not in line:
            continue
        key, value = line.split(":", 1)
        result[key.strip()] = value.strip()
    return result


def parse_multiplier(value: str, path: Path) -> float:
    match = re.fullmatch(r"([0-9]+(?:\.[0-9]+)?)XBase", value)
    if match is None:
        raise ValueError(f"Invalid FinalLoadMultiplierXBase in {path}: {value!r}")
    return float(match.group(1))


def require_equal(label: str, actual: object, expected: object, source: Path) -> None:
    if actual != expected:
        raise ValueError(f"{source}: {label} expected {expected!r}, found {actual!r}")


def require_close(label: str, actual: float, expected: float, source: Path) -> None:
    if not math.isclose(actual, expected, rel_tol=1e-9, abs_tol=1e-9):
        raise ValueError(f"{source}: {label} expected {expected}, found {actual}")


def load_row(spec: ExperimentSpec) -> ThroughputRow:
    summary_path = spec.directory / "ExperimentCThroughputSummary1.txt"
    static_path = spec.directory / "static1.json"
    summary = parse_summary(summary_path)
    if not static_path.is_file():
        raise FileNotFoundError(f"Missing static experiment configuration: {static_path}")
    static_document = json.loads(static_path.read_text(encoding="utf-8"))
    settings = static_document.get("NetProtocolSetting", [{}])
    if not isinstance(settings, list) or len(settings) != 1 or not isinstance(settings[0], dict):
        raise ValueError(f"Invalid NetProtocolSetting shape in {static_path}")
    setting = settings[0]

    expected_algo = "TSNBlock.node.consensus." + spec.protocol
    require_equal("ALGO", setting.get("ALGO"), expected_algo, static_path)
    require_equal("SELECTED_BFT_EXPERIMENT_PROFILE", setting.get("SELECTED_BFT_EXPERIMENT_PROFILE"), "C", static_path)
    require_equal("EXPERIMENT_C_BASE_TOTAL_TX_PER_SEC", float(setting.get("EXPERIMENT_C_BASE_TOTAL_TX_PER_SEC")), BASE_TPS, static_path)
    require_equal("ENABLE_BFT_STOP_BY_TIME", setting.get("ENABLE_BFT_STOP_BY_TIME"), False, static_path)
    require_equal("ENABLE_BFT_STOP_BY_HEIGHT", setting.get("ENABLE_BFT_STOP_BY_HEIGHT"), False, static_path)
    require_equal("ENABLE_BFT_STOP_BY_FULL_BLOCK_QC_COUNT", setting.get("ENABLE_BFT_STOP_BY_FULL_BLOCK_QC_COUNT"), True, static_path)
    require_equal("EXPERIMENT_C_FULL_BLOCK_QC_TARGET", int(setting.get("EXPERIMENT_C_FULL_BLOCK_QC_TARGET")), FULL_BLOCK_QC_TARGET, static_path)
    require_equal("MAX_TRANSACTIONS_PER_BLOCK", int(setting.get("MAX_TRANSACTIONS_PER_BLOCK")), 256, static_path)

    if spec.protocol == "ISSHotStuff":
        require_equal("ISS_PARALLEL_LEADER_COUNT", int(setting.get("ISS_PARALLEL_LEADER_COUNT")), spec.p, static_path)
        require_equal("ISS_SEGMENT_SIZE", int(setting.get("ISS_SEGMENT_SIZE")), spec.segment_size, static_path)
    else:
        require_equal("OLGR_PARALLEL_LEADER_COUNT", int(setting.get("OLGR_PARALLEL_LEADER_COUNT")), spec.p, static_path)
        require_equal("OLGR_MODE", setting.get("OLGR_MODE"), "NORMAL", static_path)
        require_equal("OLGR_DYNAMIC_MEMBERSHIP_ENABLED", setting.get("OLGR_DYNAMIC_MEMBERSHIP_ENABLED"), False, static_path)

    stop_reason = summary.get("ExperimentC StopReason")
    require_equal("ExperimentC StopReason", stop_reason, f"STOP_BY_FULL_BLOCK_QC_COUNT_{FULL_BLOCK_QC_TARGET}", summary_path)
    full_qc_count = int(summary.get("FullBlockQcCount", "-1"))
    require_equal("FullBlockQcCount", full_qc_count, FULL_BLOCK_QC_TARGET, summary_path)
    require_equal("Protocol", summary.get("Protocol"), expected_algo, summary_path)

    multiplier = parse_multiplier(summary.get("FinalLoadMultiplierXBase", ""), summary_path)
    final_rate_scale = float(summary.get("FinalRateScale", "nan"))
    final_per_flow = float(summary.get("FinalUniformRatePerFlowTxPerSec", "nan"))
    require_close("FinalRateScale", final_rate_scale, 20.0 * multiplier, summary_path)
    require_close("FinalUniformRatePerFlowTxPerSec", final_per_flow, multiplier, summary_path)

    return ThroughputRow(
        protocol=spec.protocol,
        p=spec.p,
        segment_size=spec.segment_size,
        final_multiplier_xbase=multiplier,
        full_block_qc_threshold_offered_tps=multiplier * BASE_TPS,
        final_rate_scale=final_rate_scale,
        final_uniform_rate_per_flow_tx_per_sec=final_per_flow,
        completed_cycles=int(summary.get("CompletedCycles", "-1")),
        full_block_qc_count=full_qc_count,
        simulation_time_us=int(summary.get("SimulationTime", "-1")),
        stop_reason=stop_reason,
        source_directory=str(spec.directory),
    )


def write_csv(rows: list[ThroughputRow], path: Path) -> None:
    with path.open("w", encoding="utf-8", newline="") as handle:
        writer = csv.DictWriter(handle, fieldnames=list(ThroughputRow.__dataclass_fields__))
        writer.writeheader()
        for row in rows:
            writer.writerow(row.__dict__)


def plot(
    rows: list[ThroughputRow], path: Path, p_values: tuple[int, ...], title: str, title_suffix: str
) -> None:
    grouped = {protocol: sorted((row for row in rows if row.protocol == protocol), key=lambda row: row.p)
               for protocol in ("ISSHotStuff", "OLGRBFT")}
    if any(len(grouped[protocol]) != len(p_values) for protocol in grouped):
        raise ValueError("Refusing to plot an incomplete ExperimentC comparison for the requested P range.")

    plt.rcParams["font.sans-serif"] = ["Microsoft YaHei", "SimHei", "DejaVu Sans"]
    plt.rcParams["axes.unicode_minus"] = False
    figure, axis = plt.subplots(figsize=(13.5, 8.0), constrained_layout=True)
    palette = {
        "ISSHotStuff": ("#0b6e99", "ISSHotStuff", "--"),
        "OLGRBFT": ("#d45a20", "OLGR-BFT NORMAL (Static)", "-"),
    }
    for protocol, protocol_rows in grouped.items():
        color, label, line_style = palette[protocol]
        axis.plot(
            [row.p for row in protocol_rows],
            [row.full_block_qc_threshold_offered_tps for row in protocol_rows],
            color=color,
            marker="o",
            markersize=8.5,
            markeredgecolor="white",
            markeredgewidth=1.2,
            linewidth=2.7,
            linestyle=line_style,
            label=label,
            zorder=3,
        )

    title = title.strip()
    if not title:
        raise ValueError("Chart title must not be empty.")
    if title_suffix.strip():
        title += f"\n({title_suffix.strip()})"
    axis.set_title(title, fontsize=16, fontweight="bold", pad=14)
    axis.set_xlabel("Parallel leaders P", fontsize=12)
    axis.set_ylabel("Full-block QC threshold offered load (TPS)", fontsize=12)
    axis.set_xticks(p_values)
    axis.set_xlim(min(p_values) - 0.35, max(p_values) + 0.35)
    axis.set_ylim(bottom=0)
    axis.grid(axis="y", linestyle="--", linewidth=0.8, alpha=0.35)
    axis.legend(loc="upper left", frameon=True, framealpha=0.96, fontsize=10.5)
    axis.text(
        0.99,
        0.02,
        "Metric: final input load when the 10th real 256-txn block QC forms\n"
        "It is an offered-load threshold, not average committed throughput.",
        transform=axis.transAxes,
        ha="right",
        va="bottom",
        fontsize=9.3,
        color="#333333",
        bbox={"boxstyle": "round,pad=0.45", "facecolor": "#f7f3eb", "edgecolor": "#b9ab95", "alpha": 0.94},
    )
    figure.savefig(path, dpi=220, bbox_inches="tight")
    plt.close(figure)


def main() -> None:
    arguments = parse_arguments()
    if arguments.start_p < 1 or arguments.end_p > 10 or arguments.start_p > arguments.end_p:
        raise ValueError("P range must satisfy 1 <= start-p <= end-p <= 10.")
    p_values = tuple(range(arguments.start_p, arguments.end_p + 1))
    suffix_by_p = parse_source_suffix_map(
        arguments.source_suffix_map, p_values, arguments.output_suffix
    )
    rows = [
        load_row(spec)
        for spec in expected_experiments(arguments.output_root, suffix_by_p, p_values)
    ]
    arguments.result_dir.mkdir(parents=True, exist_ok=arguments.allow_existing_result_dir)
    range_label = f"P{arguments.start_p}toP{arguments.end_p}"
    csv_path = arguments.result_dir / f"ExperimentCThroughput{range_label}.csv"
    png_path = arguments.result_dir / f"ISSHotStuff_vs_OLGRBFT_ExperimentCThroughput{range_label}.png"
    write_csv(rows, csv_path)
    plot(rows, png_path, p_values, arguments.title, arguments.title_suffix)
    print(f"Wrote ExperimentC comparison CSV: {csv_path}")
    print(f"Wrote ExperimentC comparison image: {png_path}")


if __name__ == "__main__":
    main()
