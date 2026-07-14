#!/usr/bin/env python3
"""
HotStuff / ISSHotStuff 高峰期 ProcessingRatio 反向变化诊断实验。

脚本承担三件彼此分离的工作：
1. 只构建一次 simulator，然后用 JVM system properties 运行固定实验矩阵；
2. 从逐节点诊断 CSV 按协议角色重新组合时间口径，并对 3 个种子计算 95% t 置信区间；
3. 输出两张根因图和一份中文结论报告。

重要口径：
- HotStuff leader 随 view 轮转，因此 leader 构块/QC 要跨节点求和，replica proposal 处理跨节点取平均；
- ISS 的构块/QC 对 owner leader 取平均，proposal 处理对非 owner replica 取平均；
- DummyConsensusRatio 来自旧 ConsensusTimeBreakdown CSV，是端到端重叠指标，只画折线，不再和处理分解相加。
"""

from __future__ import annotations

import argparse
import csv
import json
import math
import os
import shutil
import statistics
import subprocess
import sys
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Dict, Iterable, List, Sequence

import matplotlib.pyplot as plt
import numpy as np


REPO_ROOT = Path(__file__).resolve().parents[1]
SIMULATOR_ROOT = REPO_ROOT / "simulator"
INSTALL_LIB = SIMULATOR_ROOT / "build" / "install" / "simulator" / "lib"
DEFAULT_OUTPUT_ROOT = Path(__file__).resolve().parent / "output" / "ISSProcessingRatioStudy"
FIXED_SEEDS = [20260706, 20260713, 20260720]
T_95_DF2 = 4.303


@dataclass(frozen=True)
class ExperimentConfig:
    label: str
    protocol: str
    parallel_leaders: int
    segment_size: int


MATRIX: Sequence[ExperimentConfig] = (
    ExperimentConfig("HS", "HotStuff", 1, 1),
    ExperimentConfig("ISS-P1-S1", "ISSHotStuff", 1, 1),
    ExperimentConfig("ISS-P1-S4", "ISSHotStuff", 1, 4),
    ExperimentConfig("ISS-P1-S8", "ISSHotStuff", 1, 8),
    ExperimentConfig("ISS-P1-S10", "ISSHotStuff", 1, 10),
    ExperimentConfig("ISS-P4-S1", "ISSHotStuff", 4, 1),
    ExperimentConfig("ISS-P4-S10", "ISSHotStuff", 4, 10),
)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--build", action="store_true", help="运行 build installDist 后再开始实验")
    parser.add_argument("--repetitions", type=int, default=3, help="每个组合的重复次数，默认 3")
    parser.add_argument("--resume", action="store_true", help="跳过已有正常 STOP_BY_TIME 输出的 run")
    parser.add_argument("--analyze-only", action="store_true", help="不启动 Java，只重新汇总已有 run")
    parser.add_argument("--java-xmx", default="16g", help="Java 最大堆，例如 16g/32g")
    parser.add_argument("--output-root", type=Path, default=DEFAULT_OUTPUT_ROOT)
    parser.add_argument(
        "--configs",
        default="",
        help="逗号分隔的配置标签；为空表示完整矩阵，例如 ISS-P1-S1,ISS-P1-S10",
    )
    parser.add_argument(
        "--smoke-seconds",
        type=int,
        default=0,
        help="大于 0 时用该秒数覆盖 3min 截止时间，仅用于短时 smoke",
    )
    parser.add_argument(
        "--iss-commit-blocks-epoch",
        action="store_true",
        help="仅用于 ISS 对照实验：等待 commit/执行完成后才登记 finality 并推进下一 epoch",
    )
    return parser.parse_args()


def selected_matrix(config_filter: str) -> List[ExperimentConfig]:
    if not config_filter.strip():
        return list(MATRIX)
    labels = {value.strip() for value in config_filter.split(",") if value.strip()}
    selected = [config for config in MATRIX if config.label in labels]
    missing = labels - {config.label for config in selected}
    if missing:
        raise ValueError(f"未知配置标签: {sorted(missing)}")
    return selected


def seeds_for(repetitions: int) -> List[int]:
    if repetitions < 1:
        raise ValueError("--repetitions 必须 >= 1")
    seeds = list(FIXED_SEEDS[:repetitions])
    while len(seeds) < repetitions:
        seeds.append(FIXED_SEEDS[-1] + 7 * (len(seeds) - len(FIXED_SEEDS) + 1))
    return seeds


def run_checked(command: Sequence[str], cwd: Path) -> None:
    print("运行:", " ".join(command), flush=True)
    subprocess.run(command, cwd=cwd, check=True)


def build_install_dist() -> None:
    gradle = str(SIMULATOR_ROOT / "gradlew.bat")
    run_checked([gradle, "build", "installDist"], SIMULATOR_ROOT)


def java_command(
    config: ExperimentConfig,
    seed: int,
    run_dir: Path,
    java_xmx: str,
    smoke_seconds: int,
    iss_commit_blocks_epoch: bool,
) -> List[str]:
    properties = [
        f"-Dtsn.study.protocol={config.protocol}",
        f"-Dtsn.study.issSegmentSize={config.segment_size}",
        f"-Dtsn.study.issParallelLeaders={config.parallel_leaders}",
        f"-Dtsn.study.seed={seed}",
        f"-Dtsn.study.runTag={config.label}-seed{seed}",
        f"-Dtsn.study.outputDir={run_dir.resolve()}",
        f"-Dtsn.study.issCommitBlocksEpoch={str(iss_commit_blocks_epoch).lower()}",
    ]
    if smoke_seconds > 0:
        properties.append(f"-Dtsn.study.stopTime={smoke_seconds * 1_000_000}")
    return [
        "java",
        f"-Xmx{java_xmx}",
        "-Dfile.encoding=UTF-8",
        *properties,
        "-cp",
        str(INSTALL_LIB / "*"),
        "TSNBlock.simulator.Main",
    ]


def expected_stop_time(smoke_seconds: int) -> int:
    return smoke_seconds * 1_000_000 if smoke_seconds > 0 else 180_000_000


def run_is_complete(run_dir: Path, smoke_seconds: int) -> bool:
    log_path = run_dir / "run.log"
    diagnosis_path = run_dir / "ISSProcessingRatioDiagnosis1.csv"
    if not log_path.exists() or not diagnosis_path.exists() or diagnosis_path.stat().st_size <= 200:
        return False
    stop_marker = f"BFT StopReason:STOP_BY_TIME_{expected_stop_time(smoke_seconds)}"
    return stop_marker in log_path.read_text(encoding="utf-8", errors="replace")


def run_experiment(
    config: ExperimentConfig,
    seed: int,
    output_root: Path,
    java_xmx: str,
    smoke_seconds: int,
    resume: bool,
    iss_commit_blocks_epoch: bool,
) -> Path:
    run_dir = output_root / "runs" / config.label / f"seed-{seed}"
    run_dir.mkdir(parents=True, exist_ok=True)
    if resume and run_is_complete(run_dir, smoke_seconds):
        print(f"跳过已完成 run: {config.label} seed={seed}", flush=True)
        return run_dir

    # 失败重跑前只清理本 run 的生成物，不碰用户已有的默认 output 和其它实验结果。
    for child in run_dir.iterdir():
        if child.is_file():
            child.unlink()
        elif child.is_dir():
            shutil.rmtree(child)

    command = java_command(
        config,
        seed,
        run_dir,
        java_xmx,
        smoke_seconds,
        iss_commit_blocks_epoch,
    )
    print(f"开始 {config.label} seed={seed}", flush=True)
    start = time.perf_counter()
    log_path = run_dir / "run.log"
    with log_path.open("w", encoding="utf-8", newline="") as log_file:
        process = subprocess.run(
            command,
            cwd=SIMULATOR_ROOT,
            stdout=log_file,
            stderr=subprocess.STDOUT,
            text=True,
        )
    wall_seconds = time.perf_counter() - start
    meta = {
        "label": config.label,
        "protocol": config.protocol,
        "parallelLeaders": config.parallel_leaders,
        "segmentSize": config.segment_size,
        "seed": seed,
        "wallClockSeconds": wall_seconds,
        "returnCode": process.returncode,
        "expectedStopTime": expected_stop_time(smoke_seconds),
        "issCommitBlocksEpoch": iss_commit_blocks_epoch,
    }
    (run_dir / "run_meta.json").write_text(
        json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8"
    )
    if process.returncode != 0 or not run_is_complete(run_dir, smoke_seconds):
        raise RuntimeError(f"实验失败: {config.label} seed={seed}，请查看 {log_path}")
    print(f"完成 {config.label} seed={seed}: {wall_seconds:.2f}s", flush=True)
    return run_dir


def read_csv(path: Path) -> List[Dict[str, str]]:
    with path.open("r", encoding="utf-8-sig", newline="") as csv_file:
        return list(csv.DictReader(csv_file))


def f(row: Dict[str, str], column: str) -> float:
    value = row.get(column, "")
    return float(value) if value not in (None, "") else 0.0


def mean_column(rows: Iterable[Dict[str, str]], column: str) -> float:
    values = [f(row, column) for row in rows]
    return statistics.fmean(values) if values else 0.0


def sum_column(rows: Iterable[Dict[str, str]], column: str) -> float:
    return sum(f(row, column) for row in rows)


def role_value(
    protocol: str,
    owner_rows: List[Dict[str, str]],
    replica_rows: List[Dict[str, str]],
    all_rows: List[Dict[str, str]],
    leader_column: str,
    replica_column: str,
    qc_column: str,
) -> float:
    if protocol == "ISS-HOTSTUFF":
        return (
            mean_column(owner_rows, leader_column)
            + mean_column(replica_rows, replica_column)
            + mean_column(owner_rows, qc_column)
        )
    return (
        sum_column(all_rows, leader_column)
        + mean_column(all_rows, replica_column)
        + sum_column(all_rows, qc_column)
    )


def lifecycle_value(protocol: str, owner_rows: List[Dict[str, str]], all_rows: List[Dict[str, str]], column: str) -> float:
    # 生命周期记录归 proposal broadcaster；ISS owner 固定，所以取 owner 平均；HotStuff leader 轮转，所以跨节点求和。
    return mean_column(owner_rows, column) if protocol == "ISS-HOTSTUFF" else sum_column(all_rows, column)


def count_value(protocol: str, owner_rows: List[Dict[str, str]], all_rows: List[Dict[str, str]], column: str) -> float:
    return mean_column(owner_rows, column) if protocol == "ISS-HOTSTUFF" else sum_column(all_rows, column)


def dummy_ratio_from_breakdown(run_dir: Path, protocol: str, parallel_leaders: int) -> Dict[int, float]:
    path = run_dir / "ConsensusTimeBreakdown1.csv"
    if not path.exists():
        return {}
    rows = read_csv(path)
    result: Dict[int, float] = {}
    for interval in range(10):
        interval_rows = [row for row in rows if int(row["IntervalIndex"]) == interval]
        if protocol == "ISS-HOTSTUFF":
            interval_rows = [row for row in interval_rows if 1 <= int(row["NodeId"]) <= parallel_leaders]
            result[interval] = mean_column(interval_rows, "DummyConsensusRatio")
        else:
            result[interval] = 0.0
    return result


def aggregate_run(config: ExperimentConfig, seed: int, run_dir: Path) -> List[Dict[str, float | int | str]]:
    diagnosis_path = run_dir / "ISSProcessingRatioDiagnosis1.csv"
    rows = read_csv(diagnosis_path)
    if not rows:
        raise ValueError(f"空诊断 CSV: {diagnosis_path}")
    protocol = rows[0]["Protocol"]
    dummy_ratios = dummy_ratio_from_breakdown(run_dir, protocol, config.parallel_leaders)
    aggregated: List[Dict[str, float | int | str]] = []
    for interval in range(10):
        interval_rows = [row for row in rows if int(row["IntervalIndex"]) == interval]
        owner_rows = [row for row in interval_rows if 1 <= int(row["NodeId"]) <= config.parallel_leaders]
        replica_rows = [row for row in interval_rows if int(row["NodeId"]) > config.parallel_leaders]
        if not interval_rows or not owner_rows:
            raise ValueError(f"{config.label} seed={seed} interval={interval} 缺少节点数据")
        if protocol == "ISS-HOTSTUFF" and not replica_rows:
            raise ValueError(f"{config.label} seed={seed} 缺少非 owner replica 数据")

        interval_duration = f(interval_rows[0], "IntervalEndTime") - f(interval_rows[0], "IntervalStartTime")
        interval_seconds = interval_duration / 1_000_000.0

        fixed_time = role_value(
            protocol, owner_rows, replica_rows, interval_rows,
            "LeaderBuildFixedTime", "ReplicaProposalFixedTime", "LeaderQcFixedTime",
        )
        per_tx_time = role_value(
            protocol, owner_rows, replica_rows, interval_rows,
            "LeaderBuildPerTransactionTime", "ReplicaProposalPerTransactionTime", "LeaderQcPerVoteTime",
        )
        # 上一行把 QC per-vote 临时放入第三项；为保持三类严格互斥，单独拆出并从 per-tx 中移除。
        per_vote_time = mean_column(owner_rows, "LeaderQcPerVoteTime") if protocol == "ISS-HOTSTUFF" else sum_column(interval_rows, "LeaderQcPerVoteTime")
        per_tx_time -= per_vote_time

        real_processing = role_value(
            protocol, owner_rows, replica_rows, interval_rows,
            "RealLeaderBuildTime", "RealReplicaProposalTime", "RealQcTime",
        )
        dummy_processing = role_value(
            protocol, owner_rows, replica_rows, interval_rows,
            "DummyLeaderBuildTime", "DummyReplicaProposalTime", "DummyQcTime",
        )
        placeholder_processing = role_value(
            protocol, owner_rows, replica_rows, interval_rows,
            "PlaceholderLeaderBuildTime", "PlaceholderReplicaProposalTime", "PlaceholderQcTime",
        )
        processing_time = fixed_time + per_tx_time + per_vote_time

        real_proposals = count_value(protocol, owner_rows, interval_rows, "RealProposalCount")
        real_transactions = count_value(protocol, owner_rows, interval_rows, "RealProposalTransactionCount")
        full_blocks = count_value(protocol, owner_rows, interval_rows, "FullRealBlockCount")
        dummy_proposals = count_value(protocol, owner_rows, interval_rows, "TailDummyProposalCount")
        dummy_qcs = count_value(protocol, owner_rows, interval_rows, "TailDummyQcCount")
        real_qcs = count_value(protocol, owner_rows, interval_rows, "RealQcCount")
        completed_segments = count_value(protocol, owner_rows, interval_rows, "CompletedSegmentCount")

        generated = f(interval_rows[0], "GeneratedTransactionCount")
        committed = f(interval_rows[0], "CommittedTransactionCount")
        pending = f(interval_rows[0], "AveragePendingTransactionCount")
        aggregated.append({
            "Label": config.label,
            "Protocol": protocol,
            "ParallelLeaders": config.parallel_leaders,
            "SegmentSize": config.segment_size,
            "Seed": seed,
            "IntervalIndex": interval,
            "IntervalStartTime": int(f(interval_rows[0], "IntervalStartTime")),
            "IntervalEndTime": int(f(interval_rows[0], "IntervalEndTime")),
            "FixedProcessingTime": fixed_time,
            "PerTransactionProcessingTime": per_tx_time,
            "PerVoteProcessingTime": per_vote_time,
            "ProcessingTime": processing_time,
            "ProcessingRatio": processing_time / interval_duration,
            "FixedProcessingRatio": fixed_time / interval_duration,
            "PerTransactionProcessingRatio": per_tx_time / interval_duration,
            "PerVoteProcessingRatio": per_vote_time / interval_duration,
            "RealBlockProcessingRatio": real_processing / interval_duration,
            "DummyProcessingRatio": dummy_processing / interval_duration,
            "TimeoutPlaceholderProcessingRatio": placeholder_processing / interval_duration,
            "RealProposalCount": real_proposals,
            "AverageRealBlockTransactionCount": real_transactions / real_proposals if real_proposals else 0.0,
            "FullRealBlockRatio": full_blocks / real_proposals if real_proposals else 0.0,
            "TailDummyProposalCount": dummy_proposals,
            "TailDummyQcCount": dummy_qcs,
            "RealQcCount": real_qcs,
            "CompletedSegmentCount": completed_segments,
            "DummyPerRealProposalRatio": dummy_proposals / real_proposals if real_proposals else 0.0,
            "RealQcRate": real_qcs / interval_seconds,
            "SegmentCompletionRate": completed_segments / interval_seconds,
            "GeneratedTps": generated / interval_seconds,
            "CommittedTps": committed / interval_seconds,
            "AveragePendingTransactionCount": pending,
            "ProposalBroadcastToQuorumRatio": lifecycle_value(protocol, owner_rows, interval_rows, "ProposalBroadcastToQuorumTime") / interval_duration,
            "QuorumToQcBuiltRatio": lifecycle_value(protocol, owner_rows, interval_rows, "QuorumToQcBuiltTime") / interval_duration,
            "RealProposalToQcRatio": lifecycle_value(protocol, owner_rows, interval_rows, "RealProposalToQcTime") / interval_duration,
            "SegmentConsensusRatio": lifecycle_value(protocol, owner_rows, interval_rows, "SegmentConsensusTime") / interval_duration,
            "TailQcToContiguousCommitRatio": lifecycle_value(protocol, owner_rows, interval_rows, "TailQcToContiguousCommitTime") / interval_duration,
            "EpochGateWaitRatio": lifecycle_value(protocol, owner_rows, interval_rows, "EpochGateWaitTime") / interval_duration,
            "DummyConsensusRatio": dummy_ratios.get(interval, 0.0),
        })
    return aggregated


def metric_columns(rows: Sequence[Dict[str, float | int | str]]) -> List[str]:
    excluded = {"Label", "Protocol", "ParallelLeaders", "SegmentSize", "Seed", "IntervalIndex", "IntervalStartTime", "IntervalEndTime"}
    return [key for key in rows[0].keys() if key not in excluded]


def confidence_interval(values: Sequence[float]) -> tuple[float, float, float]:
    mean_value = statistics.fmean(values) if values else 0.0
    if len(values) < 2:
        return mean_value, 0.0, 0.0
    standard_deviation = statistics.stdev(values)
    t_value = T_95_DF2 if len(values) == 3 else 1.96
    return mean_value, standard_deviation, t_value * standard_deviation / math.sqrt(len(values))


def summarize(runs: Sequence[Dict[str, float | int | str]]) -> List[Dict[str, float | int | str]]:
    summary: List[Dict[str, float | int | str]] = []
    labels = [config.label for config in MATRIX if any(row["Label"] == config.label for row in runs)]
    metrics = metric_columns(runs)
    for label in labels:
        for interval in range(10):
            rows = [row for row in runs if row["Label"] == label and int(row["IntervalIndex"]) == interval]
            if not rows:
                continue
            output: Dict[str, float | int | str] = {
                "Label": label,
                "Protocol": rows[0]["Protocol"],
                "ParallelLeaders": rows[0]["ParallelLeaders"],
                "SegmentSize": rows[0]["SegmentSize"],
                "IntervalIndex": interval,
                "IntervalStartTime": rows[0]["IntervalStartTime"],
                "IntervalEndTime": rows[0]["IntervalEndTime"],
                "SampleCount": len(rows),
            }
            for metric in metrics:
                values = [float(row[metric]) for row in rows]
                mean_value, std_value, ci_value = confidence_interval(values)
                output[f"{metric}Mean"] = mean_value
                output[f"{metric}Std"] = std_value
                output[f"{metric}Ci95"] = ci_value
            summary.append(output)
    return summary


def write_dict_rows(path: Path, rows: Sequence[Dict[str, object]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    if not rows:
        raise ValueError(f"没有可写数据: {path}")
    with path.open("w", encoding="utf-8-sig", newline="") as csv_file:
        writer = csv.DictWriter(csv_file, fieldnames=list(rows[0].keys()))
        writer.writeheader()
        writer.writerows(rows)


def rows_for_label(summary: Sequence[Dict[str, object]], label: str) -> List[Dict[str, object]]:
    return sorted(
        [row for row in summary if row["Label"] == label],
        key=lambda row: int(row["IntervalIndex"]),
    )


def interval_labels(rows: Sequence[Dict[str, object]]) -> List[str]:
    return [
        f"{float(row['IntervalStartTime']) / 60_000_000:.1f}-{float(row['IntervalEndTime']) / 60_000_000:.1f}"
        for row in rows
    ]


def plot_root_cause(summary: Sequence[Dict[str, object]], output_path: Path) -> None:
    labels = list(dict.fromkeys(str(row["Label"]) for row in summary))
    colors = dict(zip(labels, plt.cm.tab10(np.linspace(0, 1, max(1, len(labels))))))
    figure, axes = plt.subplots(2, 2, figsize=(18, 12), constrained_layout=True)

    first_rows = rows_for_label(summary, labels[0])
    x = np.arange(len(first_rows))
    x_labels = interval_labels(first_rows)

    for label in labels:
        rows = rows_for_label(summary, label)
        values = np.array([float(row["ProcessingRatioMean"]) for row in rows])
        ci = np.array([float(row["ProcessingRatioCi95"]) for row in rows])
        axes[0, 0].plot(x, values, marker="o", label=label, color=colors[label])
        axes[0, 0].fill_between(x, np.maximum(0, values - ci), values + ci, color=colors[label], alpha=0.12)
    axes[0, 0].set_title("ProcessingRatio mean and 95% CI")
    axes[0, 0].set_ylabel("Ratio of interval duration")
    axes[0, 0].legend(ncol=2, fontsize=9)

    tx_axis = axes[0, 1].twinx()
    for label in labels:
        rows = rows_for_label(summary, label)
        axes[0, 1].plot(x, [float(row["RealQcRateMean"]) for row in rows], color=colors[label], marker="o", label=f"{label} QC/s")
        tx_axis.plot(x, [float(row["AverageRealBlockTransactionCountMean"]) for row in rows], color=colors[label], linestyle=":", alpha=0.75)
    axes[0, 1].set_title("Real QC rate (solid) and average Tx/block (dotted)")
    axes[0, 1].set_ylabel("Real QC per second")
    tx_axis.set_ylabel("Average transactions per real block")

    for label in labels:
        rows = rows_for_label(summary, label)
        if str(rows[0]["Protocol"]) != "ISS-HOTSTUFF":
            continue
        axes[1, 0].plot(x, [float(row["DummyPerRealProposalRatioMean"]) for row in rows], color=colors[label], marker="o", label=f"{label} dummy/real")
        axes[1, 0].plot(x, [float(row["DummyConsensusRatioMean"]) for row in rows], color=colors[label], linestyle="--", label=f"{label} dummy span ratio")
    axes[1, 0].set_title("ISS dummy amortization and end-to-end dummy span")
    axes[1, 0].set_ylabel("Ratio")
    axes[1, 0].legend(ncol=2, fontsize=8)

    pending_axis = axes[1, 1].twinx()
    generated_drawn = False
    for label in labels:
        rows = rows_for_label(summary, label)
        if not generated_drawn:
            axes[1, 1].plot(x, [float(row["GeneratedTpsMean"]) for row in rows], color="#111111", linestyle="--", linewidth=2, label="Generated TPS")
            generated_drawn = True
        axes[1, 1].plot(x, [float(row["CommittedTpsMean"]) for row in rows], color=colors[label], marker="o", label=f"{label} committed TPS")
        pending_axis.plot(x, [float(row["AveragePendingTransactionCountMean"]) for row in rows], color=colors[label], linestyle=":", alpha=0.75)
    axes[1, 1].set_title("Offered/committed throughput (solid) and pending backlog (dotted)")
    axes[1, 1].set_ylabel("Transactions per second")
    pending_axis.set_ylabel("Average pending transactions")
    axes[1, 1].legend(ncol=2, fontsize=8)

    for axis in axes.flat:
        axis.set_xticks(x)
        axis.set_xticklabels(x_labels, rotation=35, ha="right")
        axis.grid(axis="y", alpha=0.22)
    figure.suptitle("HotStuff vs ISSHotStuff ProcessingRatio Root Cause Study", fontsize=17)
    output_path.parent.mkdir(parents=True, exist_ok=True)
    figure.savefig(output_path, dpi=180)
    plt.close(figure)


def plot_stage_decomposition(summary: Sequence[Dict[str, object]], output_path: Path) -> None:
    labels = list(dict.fromkeys(str(row["Label"]) for row in summary))
    colors = dict(zip(labels, plt.cm.tab10(np.linspace(0, 1, max(1, len(labels))))))
    figure, axes = plt.subplots(2, 2, figsize=(18, 12), constrained_layout=True)
    first_rows = rows_for_label(summary, labels[0])
    x = np.arange(len(first_rows))
    x_labels = interval_labels(first_rows)

    metric_panels = (
        ("FixedProcessingRatioMean", "Fixed processing ratio"),
        ("PerTransactionProcessingRatioMean", "Per-transaction processing ratio"),
    )
    for axis, (metric, title) in zip((axes[0, 0], axes[0, 1]), metric_panels):
        for label in labels:
            rows = rows_for_label(summary, label)
            axis.plot(x, [float(row[metric]) for row in rows], color=colors[label], marker="o", label=label)
        axis.set_title(title)
        axis.set_ylabel("Ratio of interval duration")
        axis.legend(ncol=2, fontsize=8)

    for label in labels:
        rows = rows_for_label(summary, label)
        axes[1, 0].plot(x, [float(row["RealBlockProcessingRatioMean"]) for row in rows], color=colors[label], marker="o", label=f"{label} real")
        if str(rows[0]["Protocol"]) == "ISS-HOTSTUFF":
            axes[1, 0].plot(x, [float(row["DummyProcessingRatioMean"]) for row in rows], color=colors[label], linestyle="--", label=f"{label} dummy")
    axes[1, 0].set_title("Real-block processing (solid) vs dummy processing (dashed)")
    axes[1, 0].set_ylabel("Ratio of interval duration")
    axes[1, 0].legend(ncol=2, fontsize=8)

    for label in labels:
        rows = rows_for_label(summary, label)
        if str(rows[0]["Protocol"]) != "ISS-HOTSTUFF":
            continue
        axes[1, 1].plot(x, [float(row["ProposalBroadcastToQuorumRatioMean"]) for row in rows], color=colors[label], marker="o", label=f"{label} broadcast→quorum")
        axes[1, 1].plot(x, [float(row["EpochGateWaitRatioMean"]) for row in rows], color=colors[label], linestyle="--", label=f"{label} epoch gate")
    axes[1, 1].set_title("ISS network/quorum span (solid) and epoch gate wait (dashed)")
    axes[1, 1].set_ylabel("Accumulated span / interval duration")
    axes[1, 1].legend(ncol=2, fontsize=8)

    for axis in axes.flat:
        axis.set_xticks(x)
        axis.set_xticklabels(x_labels, rotation=35, ha="right")
        axis.grid(axis="y", alpha=0.22)
    figure.suptitle("Processing Stage Decomposition", fontsize=17)
    output_path.parent.mkdir(parents=True, exist_ok=True)
    figure.savefig(output_path, dpi=180)
    plt.close(figure)


def average_metric(summary: Sequence[Dict[str, object]], label: str, intervals: Iterable[int], metric: str) -> float:
    interval_set = set(intervals)
    values = [
        float(row[f"{metric}Mean"])
        for row in summary
        if row["Label"] == label and int(row["IntervalIndex"]) in interval_set
    ]
    return statistics.fmean(values) if values else 0.0


def wall_clock_summary(output_root: Path, labels: Iterable[str]) -> Dict[str, float]:
    result: Dict[str, float] = {}
    for label in labels:
        values = []
        for meta_path in (output_root / "runs" / label).glob("seed-*/run_meta.json"):
            values.append(float(json.loads(meta_path.read_text(encoding="utf-8"))["wallClockSeconds"]))
        if values:
            result[label] = statistics.fmean(values)
    return result


def write_report(summary: Sequence[Dict[str, object]], output_root: Path) -> None:
    labels = list(dict.fromkeys(str(row["Label"]) for row in summary))
    peak = (4, 5)
    baseline = (0, 1)
    iss_baseline = "ISS-P1-S1"
    report: List[str] = [
        "# ISS ProcessingRatio 高峰反向变化诊断报告",
        "",
        "## 判定口径",
        "",
        "- 基线区间：0-0.6min；峰值区间：1.2-1.8min。",
        "- 所有表中数值为重复实验均值；完整标准差和 95% CI 见 `ISSProcessingRatioStudySummary.csv`。",
        "- DummyConsensusRatio 是重叠的端到端跨度，不与处理分解相加。",
        "",
        "## 核心结果",
        "",
    ]
    for label in labels:
        report.append(
            f"- `{label}`：峰值 ProcessingRatio={average_metric(summary, label, peak, 'ProcessingRatio'):.2%}，"
            f"RealQC={average_metric(summary, label, peak, 'RealQcRate'):.2f}/s，"
            f"Tx/block={average_metric(summary, label, peak, 'AverageRealBlockTransactionCount'):.1f}，"
            f"满块率={average_metric(summary, label, peak, 'FullRealBlockRatio'):.2%}，"
            f"提交 TPS={average_metric(summary, label, peak, 'CommittedTps'):.1f}，"
            f"平均 backlog={average_metric(summary, label, peak, 'AveragePendingTransactionCount'):.1f}。"
        )

    if iss_baseline in labels:
        low_qc = average_metric(summary, iss_baseline, baseline, "RealQcRate")
        peak_qc = average_metric(summary, iss_baseline, peak, "RealQcRate")
        peak_full = average_metric(summary, iss_baseline, peak, "FullRealBlockRatio")
        low_pending = average_metric(summary, iss_baseline, baseline, "AveragePendingTransactionCount")
        peak_pending = average_metric(summary, iss_baseline, peak, "AveragePendingTransactionCount")
        generated = average_metric(summary, iss_baseline, peak, "GeneratedTps")
        committed = average_metric(summary, iss_baseline, peak, "CommittedTps")
        report.extend(["", "## 自动归因", ""])
        if peak_full >= 0.8 and peak_qc < low_qc * 0.9 and peak_pending > max(100.0, low_pending * 1.5) and committed < generated * 0.95:
            report.append("- **确认块上限与 segment 周期正反馈**：高峰接近满块、backlog 增长，同时单位时间真实 QC 数下降。")
        else:
            report.append("- 块上限/轮次塌缩的四项联合条件未全部满足，需要结合下列等待跨度继续判断。")

        base_dummy = average_metric(summary, iss_baseline, peak, "DummyPerRealProposalRatio")
        s10_dummy = average_metric(summary, "ISS-P1-S10", peak, "DummyPerRealProposalRatio") if "ISS-P1-S10" in labels else base_dummy
        base_tps = average_metric(summary, iss_baseline, peak, "CommittedTps")
        s10_tps = average_metric(summary, "ISS-P1-S10", peak, "CommittedTps") if "ISS-P1-S10" in labels else base_tps
        if "ISS-P1-S10" in labels and s10_dummy < base_dummy * 0.5 and s10_tps > base_tps * 1.05:
            report.append("- **确认 tail dummy 摊薄不足是主因之一**：S=10 显著降低 dummy/real，并提高峰值提交吞吐。")
        else:
            report.append("- S=10 尚未同时满足“dummy/real 减半且吞吐提升 5%”的确认条件。")

        p4_tps = average_metric(summary, "ISS-P4-S1", peak, "CommittedTps") if "ISS-P4-S1" in labels else base_tps
        if "ISS-P4-S1" in labels and p4_tps > base_tps * 1.05:
            report.append("- **并行 owner 有明显收益**：P=4,S=1 的峰值提交 TPS 比 P=1,S=1 提升超过 5%。")
        else:
            report.append("- 单独增加 owner 并行度未达到 5% 峰值吞吐提升阈值。")

        gate = average_metric(summary, iss_baseline, peak, "EpochGateWaitRatio")
        quorum = average_metric(summary, iss_baseline, peak, "ProposalBroadcastToQuorumRatio")
        tail_commit = average_metric(summary, iss_baseline, peak, "TailQcToContiguousCommitRatio")
        report.append(f"- 峰值等待跨度：broadcast→quorum={quorum:.2%}，epoch gate={gate:.2%}，tailQC→contiguous commit={tail_commit:.2%}。")
        if tail_commit >= 0.2:
            report.append(
                "- **确认 commit 在 ISS epoch 边界形成间接阻塞**：commit 不会阻塞同一 segment 的下一 view，"
                "但 S=1 没有后续真实 slot，下一 epoch 又必须等待前一 epoch 本地连续提交；"
                "因此未计入 ProcessingRatio 的 commit 执行延长了 segment/epoch 周期，降低单位时间处理任务数。"
            )

        if "ISS-P1-S10" in labels:
            s10_qc = average_metric(summary, "ISS-P1-S10", peak, "RealQcRate")
            s10_pending = average_metric(summary, "ISS-P1-S10", peak, "AveragePendingTransactionCount")
            s10_tail_commit = average_metric(summary, "ISS-P1-S10", peak, "TailQcToContiguousCommitRatio")
            report.append(
                f"- `P1,S10` 对照把 RealQC 从 {peak_qc:.2f}/s 提高到 {s10_qc:.2f}/s，"
                f"平均 backlog 从 {peak_pending:.1f} 降到 {s10_pending:.1f}，"
                f"tailQC→commit 累计比从 {tail_commit:.2%} 降到 {s10_tail_commit:.2%}。"
            )

    iss_candidates = [label for label in labels if label.startswith("ISS-")]
    if iss_candidates:
        recommended = max(iss_candidates, key=lambda label: average_metric(summary, label, peak, "CommittedTps"))
        report.extend([
            "",
            "## 后续建议",
            "",
            f"- 在本轮只诊断、不修改默认协议的约束下，峰值提交 TPS 最高的候选是 `{recommended}`。",
            "- 该结果只作为下一轮修复候选；当前源码默认 `ISS_SEGMENT_SIZE=1`、`ISS_PARALLEL_LEADER_COUNT=1` 不会被脚本改写。",
        ])

    clocks = wall_clock_summary(output_root, labels)
    if clocks:
        report.extend(["", "## 平均墙钟时间", ""])
        for label, seconds in clocks.items():
            report.append(f"- `{label}`：{seconds:.2f}s/run")
    (output_root / "ISSProcessingRatioStudyReport.md").write_text("\n".join(report) + "\n", encoding="utf-8")


def main() -> None:
    args = parse_args()
    output_root = args.output_root.resolve()
    output_root.mkdir(parents=True, exist_ok=True)
    matrix = selected_matrix(args.configs)
    seeds = seeds_for(args.repetitions)

    if args.build and not args.analyze_only:
        build_install_dist()
    if not args.analyze_only and not INSTALL_LIB.exists():
        raise FileNotFoundError(f"未找到 installDist: {INSTALL_LIB}，请增加 --build")

    run_dirs: List[tuple[ExperimentConfig, int, Path]] = []
    for config in matrix:
        for seed in seeds:
            run_dir = output_root / "runs" / config.label / f"seed-{seed}"
            if not args.analyze_only:
                run_dir = run_experiment(
                    config,
                    seed,
                    output_root,
                    args.java_xmx,
                    args.smoke_seconds,
                    args.resume,
                    args.iss_commit_blocks_epoch,
                )
            if run_is_complete(run_dir, args.smoke_seconds):
                run_dirs.append((config, seed, run_dir))
            else:
                print(f"忽略未完成 run: {run_dir}", file=sys.stderr)

    if not run_dirs:
        raise RuntimeError("没有可分析的完整实验 run")
    aggregated_runs: List[Dict[str, float | int | str]] = []
    for config, seed, run_dir in run_dirs:
        aggregated_runs.extend(aggregate_run(config, seed, run_dir))
    summary = summarize(aggregated_runs)

    write_dict_rows(output_root / "ISSProcessingRatioStudyRuns.csv", aggregated_runs)
    write_dict_rows(output_root / "ISSProcessingRatioStudySummary.csv", summary)
    plot_root_cause(summary, output_root / "ISSProcessingRatioRootCause.png")
    plot_stage_decomposition(summary, output_root / "ISSProcessingStageDecomposition.png")
    write_report(summary, output_root)
    print(f"汇总完成: {output_root}", flush=True)


if __name__ == "__main__":
    main()
