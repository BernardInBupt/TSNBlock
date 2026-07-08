#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
读取 HotStuff / ISSHotStuff commit 摘要 CSV，输出对应协议对交易峰值的响应诊断图。

图中会同时展示：
1. 单个已提交区块的 TxnCount 散点，以及 10 个等宽时间区间的平均 TxnCount 柱状图；
2. 10 个等宽时间区间的出块速率 blocks / second；
3. 10 个等宽时间区间内“实际已提交交易吞吐 tx / second”与“理论交易到达速率 tx / second”的对比。

这份脚本是从旧的 HotStuff 专用脚本抽出来的通用版本，目标是：
1. 尽可能复用原有分析逻辑，不额外引入第二套画图口径；
2. 既能读取当前目录里的 `HotStuffCommitSummary*.csv`，
   也能读取带协议前缀/时间戳的备份文件，例如
   `ISSHotStuff_HotStuffCommitSummary1_20260708_075909.csv`；
3. 默认使用 Agg 后端直接保存 PNG，避免依赖 TkAgg 弹窗环境。
"""

from __future__ import annotations

import argparse
import csv
import math
from pathlib import Path
import re
from typing import Dict, List, Tuple

import matplotlib

matplotlib.use("Agg")

import matplotlib.pyplot as plt

from simulation_config_utils import (
    CONFIG_PATH,
    REPO_ROOT,
    SCRIPT_DIR,
    build_time_points,
    microseconds_to_minutes,
    resolve_required_constants,
    simulation_second_microseconds,
)


DEFAULT_OUTPUT_DIR = SCRIPT_DIR / "output"
DEFAULT_OUTPUT_PATH = DEFAULT_OUTPUT_DIR / "TxnCountOverTime.png"
INTERVAL_BUCKET_COUNT = 10

# 这张诊断图只需要这些 Java 配置常量。
REQUIRED_CONSTANTS = [
    "TIMECONSTANT",
    "NUM_OF_NODES",
    "BACKGROUND_TRAFFIC_START_TIME",
    "BACKGROUND_TRAFFIC_STABLE_TIME",
    "BACKGROUND_TRAFFIC_PEAK_TIME",
    "BACKGROUND_TRAFFIC_RETURN_TIME",
    "BACKGROUND_TRAFFIC_END_TIME",
    "BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW",
    "BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW",
    "BACKGROUND_TRAFFIC_GAUSSIAN_SIGMA_TIME",
    "BLOCKCHAIN_TRANSACTION_RATE_RATIO",
    "BLOCKCHAIN_TRANSACTION_FLOW_COUNT",
]


def parse_arguments() -> argparse.Namespace:
    """解析命令行参数。"""

    parser = argparse.ArgumentParser(
        description="Plot a HotStuff/ISSHotStuff TxnCount-over-time diagnosis chart from HotStuffCommitSummary*.csv"
    )
    parser.add_argument(
        "csv_path",
        nargs="?",
        help="可选：显式指定 HotStuffCommitSummary*.csv 的路径；不传时自动搜索最新文件。",
    )
    parser.add_argument(
        "--output",
        default=str(DEFAULT_OUTPUT_PATH),
        help="输出 PNG 路径，默认保存到 PBFToverDN_Visualization/output/TxnCountOverTime.png",
    )
    return parser.parse_args()


def find_latest_summary_csv() -> Path:
    """
    自动搜索最新的 HotStuff / ISSHotStuff commit 摘要 CSV。

    这里使用 `*HotStuffCommitSummary*.csv` 而不是旧脚本里的前缀精确匹配，
    是因为 ISS 历史备份文件会带协议前缀和时间戳，例如：
    `ISSHotStuff_HotStuffCommitSummary1_20260708_075909.csv`
    如果还坚持旧的 `HotStuffCommitSummary*.csv`，这些备份文件就会被漏掉。
    """

    candidates = sorted(
        REPO_ROOT.rglob("*HotStuffCommitSummary*.csv"),
        key=lambda path: path.stat().st_mtime,
        reverse=True,
    )
    if not candidates:
        raise FileNotFoundError(
            "未找到 *HotStuffCommitSummary*.csv。请先运行 HotStuff 或 ISSHotStuff 仿真，或在命令行中显式传入 CSV 路径。"
        )
    return candidates[0]


def load_summary(csv_path: Path) -> Tuple[List[int], List[int], List[int]]:
    """
    读取 Height / Time / TxnCount 三列。

    Time 保持使用仿真器的原始微秒级时间单位，后续统一在绘图层换算成分钟显示。
    """

    heights: List[int] = []
    times: List[int] = []
    txn_counts: List[int] = []

    with csv_path.open("r", encoding="utf-8", newline="") as csv_file:
        reader = csv.DictReader(csv_file)
        for row in reader:
            heights.append(int(row["Height"]))
            times.append(int(row["Time"]))
            txn_counts.append(int(row["TxnCount"]))

    if not times:
        raise ValueError(f"CSV 中没有 commit 数据: {csv_path}")

    return heights, times, txn_counts


def try_extract_first_integer(file_path: Path, pattern: str) -> int | None:
    """从文本文件里按正则提取第一个整数。文件不存在时返回 None。"""

    if not file_path.exists():
        return None
    match = re.search(pattern, file_path.read_text(encoding="utf-8", errors="ignore"))
    if match is None:
        return None
    return int(match.group(1))


def try_extract_first_text(file_path: Path, pattern: str) -> str | None:
    """从文本文件里按正则提取第一个文本片段。文件不存在时返回 None。"""

    if not file_path.exists():
        return None
    match = re.search(pattern, file_path.read_text(encoding="utf-8", errors="ignore"))
    if match is None:
        return None
    return match.group(1).strip().strip('"')


def extract_summary_name_parts(csv_path: Path) -> Tuple[str, str, str] | None:
    """
    从摘要文件名中拆出 `prefix / epoch / suffix`。

    例如：
    - `HotStuffCommitSummary1.csv`
      -> prefix="", epoch="1", suffix=""
    - `ISSHotStuff_HotStuffCommitSummary1_20260708_075909.csv`
      -> prefix="ISSHotStuff_", epoch="1", suffix="_20260708_075909"

    这样做的原因是：备份文件的配套 `static/DEBUGGER/ROUTING` 也带着相同前后缀。
    只有先把这三段拆出来，我们才能优先找到“同一轮实验”的伴随元数据文件，
    避免把别的运行目录里的 `static1.json` 错当成当前 CSV 的运行时配置。
    """

    match = re.match(r"^(?P<prefix>.*)HotStuffCommitSummary(?P<epoch>\d+)(?P<suffix>.*)\.csv$", csv_path.name)
    if match is None:
        return None
    return match.group("prefix"), match.group("epoch"), match.group("suffix")


def find_companion_file(csv_path: Path, stem_keyword: str, extension: str) -> Path | None:
    """
    为当前摘要 CSV 寻找同轮实验的配套元数据文件。

    查找优先级：
    1. 完整匹配同样的 `prefix + epoch + suffix`，优先锁定同一轮备份；
    2. 兼容普通运行目录里的 `static1.json / DEBUGGER1.txt / ROUTING1.txt`；
    3. 最后再做同目录模糊匹配，作为兜底。
    """

    name_parts = extract_summary_name_parts(csv_path)
    if name_parts is None:
        return None

    prefix, epoch_suffix, suffix = name_parts
    exact_backup_name = csv_path.with_name(f"{prefix}{stem_keyword}{epoch_suffix}{suffix}.{extension}")
    if exact_backup_name.exists():
        return exact_backup_name

    exact_plain_name = csv_path.with_name(f"{stem_keyword}{epoch_suffix}.{extension}")
    if exact_plain_name.exists():
        return exact_plain_name

    candidates = sorted(
        csv_path.parent.glob(f"*{stem_keyword}{epoch_suffix}*.{extension}"),
        key=lambda path: (path.name != exact_backup_name.name, path.name != exact_plain_name.name, len(path.name), path.name),
    )
    return candidates[0] if candidates else None


def resolve_effective_runtime_configuration(csv_path: Path, config: Dict[str, float]) -> Dict[str, float]:
    """
    根据同轮实验输出补齐“运行时有效配置”。

    这里只修正当前诊断最关键的运行时覆写项：
    ExperimentZero() 会在运行时把 `NUM_OF_NODES` 和
    `BLOCKCHAIN_TRANSACTION_FLOW_COUNT` 临时改成 100，但实验结束后
    `SimulationConfiguration.java` 里的静态值可能已经恢复成别的数字。

    如果这里只读源码配置，就会把理论交易到达速率低估，因此这里优先从
    同轮 `static*.json / DEBUGGER*.txt / ROUTING*.txt` 中恢复本轮真正的节点数。
    """

    effective_config = dict(config)
    static_file = find_companion_file(csv_path, "static", "json")
    debugger_file = find_companion_file(csv_path, "DEBUGGER", "txt")
    routing_file = find_companion_file(csv_path, "ROUTING", "txt")

    runtime_num_nodes = (
        try_extract_first_integer(static_file, r'"NUM_OF_NODES"\s*:\s*(\d+)') if static_file else None
    ) or (
        try_extract_first_integer(debugger_file, r"NodeNumber:\s*(\d+)") if debugger_file else None
    ) or (
        try_extract_first_integer(routing_file, r"NodeNumber:\s*(\d+)") if routing_file else None
    )

    if runtime_num_nodes is None:
        return effective_config

    source_num_nodes = int(config["NUM_OF_NODES"])
    source_flow_count = int(config["BLOCKCHAIN_TRANSACTION_FLOW_COUNT"])
    effective_config["NUM_OF_NODES"] = runtime_num_nodes

    # 当前工程默认把区块链交易流数量与节点数绑定；只有在源码里这两个值原本相等时，
    # 才按同一规则把运行时的交易流数量也同步覆写到真实节点数。
    if source_flow_count == source_num_nodes:
        effective_config["BLOCKCHAIN_TRANSACTION_FLOW_COUNT"] = runtime_num_nodes
    return effective_config


def resolve_runtime_protocol_label(csv_path: Path, default_label: str = "HotStuff") -> str:
    """
    结合本轮实验输出恢复真正运行的协议标签。

    这一步之所以单独做，是因为我们现在复用同一套摘要文件格式给
    HotStuff 和 ISSHotStuff 使用；如果标题还写死成 HotStuff，
    那么拿 ISS 的历史 CSV 出图时就会误导读图者。
    """

    static_file = find_companion_file(csv_path, "static", "json")
    debugger_file = find_companion_file(csv_path, "DEBUGGER", "txt")
    routing_file = find_companion_file(csv_path, "ROUTING", "txt")

    algo_name = (
        try_extract_first_text(static_file, r'"ALGO"\s*:\s*([^,\r\n]+)') if static_file else None
    ) or (
        try_extract_first_text(debugger_file, r"ALGO:\s*([^\s]+)") if debugger_file else None
    ) or (
        try_extract_first_text(routing_file, r"ALGO:\s*([^\s]+)") if routing_file else None
    )
    if algo_name:
        return algo_name.split(".")[-1]

    filename_lower = csv_path.name.lower()
    if "isshotstuff" in filename_lower:
        return "ISSHotStuff"
    if "hotstuff" in filename_lower:
        return "HotStuff"
    return default_label


def expected_blockchain_arrival_rate_at(time_microseconds: int, config: Dict[str, float]) -> float:
    """
    复现区块链交易流的理论总到达速率。

    Java 侧语义是：
    - 单条背景流强度：base + gaussian_peak * gaussian
    - 区块链交易流强度：单条背景流强度 * BLOCKCHAIN_TRANSACTION_RATE_RATIO
    - 总交易到达速率：区块链交易流强度 * BLOCKCHAIN_TRANSACTION_FLOW_COUNT
    """

    positive_time = max(0, int(time_microseconds))
    distance_to_peak = positive_time - float(config["BACKGROUND_TRAFFIC_PEAK_TIME"])
    sigma = max(1.0, float(config["BACKGROUND_TRAFFIC_GAUSSIAN_SIGMA_TIME"]))
    gaussian = math.exp(-0.5 * ((distance_to_peak / sigma) ** 2))
    per_flow_rate = float(config["BLOCKCHAIN_TRANSACTION_RATE_RATIO"]) * (
        float(config["BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW"])
        + float(config["BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW"]) * gaussian
    )
    return int(config["BLOCKCHAIN_TRANSACTION_FLOW_COUNT"]) * per_flow_rate


def build_fixed_interval_buckets(config: Dict[str, float]) -> List[Dict[str, float]]:
    """
    构造全时段等宽的 10 个时间桶。

    这里按整段实验时间等宽切分，而不是固定写死“每桶 10 分钟”。
    对当前 60 分钟实验来说，会自然得到 10 个、每个约 6 分钟的区间；
    如果后续实验总时长变化，脚本也能自动保持“总共 10 桶”的展示密度。
    """

    start_time = int(config["BACKGROUND_TRAFFIC_START_TIME"])
    end_time = int(config["BACKGROUND_TRAFFIC_END_TIME"])
    buckets: List[Dict[str, float]] = []
    total_duration = max(1, end_time - start_time)
    interval_duration_microseconds = total_duration / INTERVAL_BUCKET_COUNT

    for bucket_index in range(INTERVAL_BUCKET_COUNT):
        current_start = int(round(start_time + bucket_index * interval_duration_microseconds))
        current_end = int(round(start_time + (bucket_index + 1) * interval_duration_microseconds))
        if bucket_index == INTERVAL_BUCKET_COUNT - 1:
            current_end = end_time
        start_minute = microseconds_to_minutes(current_start)
        end_minute = microseconds_to_minutes(current_end)
        center_minute = microseconds_to_minutes((current_start + current_end) / 2.0)
        buckets.append(
            {
                "start_time": current_start,
                "end_time": current_end,
                "start_minute": start_minute,
                "end_minute": end_minute,
                "center_minute": center_minute,
                "duration_minutes": max(1e-9, end_minute - start_minute),
                "duration_seconds": (current_end - current_start) / 1_000_000.0,
                "label": f"{start_minute:g}-{end_minute:g} min",
            }
        )

    return buckets


def compute_interval_statistics(
    times: List[int], txn_counts: List[int], buckets: List[Dict[str, float]], config: Dict[str, float]
) -> List[Dict[str, float]]:
    """
    计算每个等宽时间区间内的核心统计指标。

    指标定义：
    - avg_txn_count_per_block：该区间每个已提交区块平均包含多少交易
    - block_rate_per_second：该区间每秒提交多少个区块
    - avg_inter_block_interval_seconds：用“区间时长 / 区块数”近似平均块间隔
    - committed_tx_per_second：该区间每秒真正提交了多少笔交易
    - expected_arrival_tx_per_second：按当前泊松模型估算的理论平均到达速率
    """

    simulation_second = simulation_second_microseconds(config)
    interval_statistics: List[Dict[str, float]] = []

    for bucket in buckets:
        start_time = int(bucket["start_time"])
        end_time = int(bucket["end_time"])
        # 最后一个桶把 end_time 作为闭区间纳入，避免恰好落在实验终点的 commit 漏掉。
        indices = [
            index
            for index, time_value in enumerate(times)
            if (start_time <= time_value < end_time)
            or (time_value == end_time and end_time == int(config["BACKGROUND_TRAFFIC_END_TIME"]))
        ]
        bucket_txn_counts = [txn_counts[index] for index in indices]
        block_count = len(indices)
        txn_sum = sum(bucket_txn_counts)
        duration_seconds = float(bucket["duration_seconds"])

        avg_txn_count_per_block = txn_sum / block_count if block_count > 0 else 0.0
        block_rate_per_second = block_count / duration_seconds if duration_seconds > 0 else 0.0
        avg_inter_block_interval_seconds = duration_seconds / block_count if block_count > 0 else float("inf")
        committed_tx_per_second = txn_sum / duration_seconds if duration_seconds > 0 else 0.0

        sample_points = build_time_points(start_time, end_time, simulation_second)
        expected_arrival_tx_per_second = sum(
            expected_blockchain_arrival_rate_at(sample_time, config) for sample_time in sample_points
        ) / len(sample_points)

        interval_statistics.append(
            {
                **bucket,
                "block_count": block_count,
                "avg_txn_count_per_block": avg_txn_count_per_block,
                "block_rate_per_second": block_rate_per_second,
                "avg_inter_block_interval_seconds": avg_inter_block_interval_seconds,
                "committed_tx_per_second": committed_tx_per_second,
                "expected_arrival_tx_per_second": expected_arrival_tx_per_second,
            }
        )

    return interval_statistics


def annotate_reference_lines(axis, reference_points: List[tuple[str, float]], with_labels: bool = False):
    """
    在图上增加关键时间参考线。

    三个子图都画同一套垂线，确保时间语义一致；
    文本标签只放在最下面的子图，避免三联图每一层都写字造成拥挤。
    """

    for label, minute_value in reference_points:
        axis.axvline(minute_value, color="gray", linestyle="--", linewidth=1.0, alpha=0.8)
        if with_labels:
            axis.annotate(
                label,
                xy=(minute_value, 1.0),
                xycoords=("data", "axes fraction"),
                xytext=(4, -18),
                textcoords="offset points",
                rotation=90,
                va="top",
                ha="left",
                fontsize=9,
                color="dimgray",
            )


def print_interval_summary(interval_statistics: List[Dict[str, float]]):
    """打印 10 个等宽时间桶摘要，方便不用看图时也能判断高峰响应。"""

    print(f"\n{INTERVAL_BUCKET_COUNT}-interval summary:")
    print(
        f"{'Interval':<12}"
        f"{'Blocks':>8}"
        f"{'AvgTxn':>10}"
        f"{'Block/s':>10}"
        f"{'AvgInt(s)':>12}"
        f"{'CommitTx/s':>12}"
        f"{'ExpectTx/s':>12}"
    )
    for bucket in interval_statistics:
        avg_interval_text = (
            "N/A"
            if math.isinf(bucket["avg_inter_block_interval_seconds"])
            else f"{bucket['avg_inter_block_interval_seconds']:.3f}"
        )
        print(
            f"{bucket['label']:<12}"
            f"{int(bucket['block_count']):>8}"
            f"{bucket['avg_txn_count_per_block']:>10.2f}"
            f"{bucket['block_rate_per_second']:>10.2f}"
            f"{avg_interval_text:>12}"
            f"{bucket['committed_tx_per_second']:>12.2f}"
            f"{bucket['expected_arrival_tx_per_second']:>12.2f}"
        )

    stable_bucket = interval_statistics[0]
    peak_bucket = max(interval_statistics, key=lambda item: item["expected_arrival_tx_per_second"])
    print(
        "\nPeak diagnosis:"
        f"\n- 理论交易峰值区间: {peak_bucket['label']}, expected_arrival_tx/s={peak_bucket['expected_arrival_tx_per_second']:.2f}"
        f"\n- 稳定段 block/s: {stable_bucket['block_rate_per_second']:.2f}, 峰值段 block/s: {peak_bucket['block_rate_per_second']:.2f}"
        f"\n- 峰值段 committed_tx/s: {peak_bucket['committed_tx_per_second']:.2f}, 理论到达 tx/s: {peak_bucket['expected_arrival_tx_per_second']:.2f}"
    )


def plot_txn_count_over_time_diagnosis(csv_path: Path, output_path: Path) -> Path:
    """绘制 HotStuff / ISSHotStuff 的 TxnCountOverTime 三联诊断图，并保存 PNG。"""

    heights, times, txn_counts = load_summary(csv_path)
    config = resolve_effective_runtime_configuration(
        csv_path,
        resolve_required_constants(CONFIG_PATH, REQUIRED_CONSTANTS),
    )
    protocol_label = resolve_runtime_protocol_label(csv_path)
    interval_statistics = compute_interval_statistics(
        times,
        txn_counts,
        build_fixed_interval_buckets(config),
        config,
    )

    x_minutes = [microseconds_to_minutes(time_value) for time_value in times]
    bar_centers = [bucket["center_minute"] for bucket in interval_statistics]
    avg_txn_per_block = [bucket["avg_txn_count_per_block"] for bucket in interval_statistics]
    block_rates = [bucket["block_rate_per_second"] for bucket in interval_statistics]
    committed_tx_rates = [bucket["committed_tx_per_second"] for bucket in interval_statistics]
    expected_arrival_rates = [bucket["expected_arrival_tx_per_second"] for bucket in interval_statistics]
    interval_width_minutes = interval_statistics[0]["duration_minutes"] if interval_statistics else 1.0

    reference_points = [
        ("Stable ~10 min", microseconds_to_minutes(float(config["BACKGROUND_TRAFFIC_STABLE_TIME"]))),
        ("Peak 30 min", microseconds_to_minutes(float(config["BACKGROUND_TRAFFIC_PEAK_TIME"]))),
        ("Return ~50 min", microseconds_to_minutes(float(config["BACKGROUND_TRAFFIC_RETURN_TIME"]))),
        ("End 60 min", microseconds_to_minutes(float(config["BACKGROUND_TRAFFIC_END_TIME"]))),
    ]

    output_path = Path(output_path).resolve()
    output_path.parent.mkdir(parents=True, exist_ok=True)

    figure, axes = plt.subplots(3, 1, figsize=(14, 12), sharex=True, constrained_layout=True)

    # 子图 1：单块交易数散点 + 等宽区间平均交易数。
    axes[0].bar(
        bar_centers,
        avg_txn_per_block,
        width=interval_width_minutes * 0.9,
        color="#ff7f0e",
        alpha=0.28,
        edgecolor="none",
        label=f"Interval average TxnCount ({INTERVAL_BUCKET_COUNT} equal-width buckets)",
        zorder=1,
    )
    axes[0].scatter(
        x_minutes,
        txn_counts,
        color="#1f77b4",
        s=16,
        alpha=0.75,
        label="Committed block TxnCount",
        zorder=2,
    )
    axes[0].set_title(
        f"{protocol_label} Per-block TxnCount with {INTERVAL_BUCKET_COUNT} Equal-width Interval Averages",
        fontsize=14,
    )
    axes[0].set_ylabel("TxnCount per committed block")
    axes[0].grid(True, linestyle="--", alpha=0.35)
    axes[0].legend(loc="upper left")
    axes[0].annotate(
        f"Start H={heights[0]}",
        xy=(x_minutes[0], txn_counts[0]),
        xytext=(8, 8),
        textcoords="offset points",
        fontsize=9,
    )
    axes[0].annotate(
        f"End H={heights[-1]}",
        xy=(x_minutes[-1], txn_counts[-1]),
        xytext=(8, -14),
        textcoords="offset points",
        fontsize=9,
    )

    # 子图 2：每个时间区间的出块速率，直接回答“高峰期出块有没有更快”。
    axes[1].bar(
        bar_centers,
        block_rates,
        width=interval_width_minutes * 0.72,
        color="#2ca02c",
        alpha=0.8,
    )
    axes[1].set_title(
        f"{protocol_label} Committed Block Rate by {INTERVAL_BUCKET_COUNT} Equal-width Intervals",
        fontsize=14,
    )
    axes[1].set_ylabel("blocks / second")
    axes[1].grid(True, linestyle="--", alpha=0.35)

    # 子图 3：把实际提交吞吐与理论交易到达速率放在同一尺度下比较。
    throughput_bar_width = interval_width_minutes * 0.34
    throughput_offset = interval_width_minutes * 0.18
    axes[2].bar(
        [center - throughput_offset for center in bar_centers],
        committed_tx_rates,
        width=throughput_bar_width,
        color="#1f77b4",
        alpha=0.82,
        label="Committed tx throughput",
    )
    axes[2].bar(
        [center + throughput_offset for center in bar_centers],
        expected_arrival_rates,
        width=throughput_bar_width,
        color="#d62728",
        alpha=0.55,
        label="Expected transaction arrival rate",
    )
    axes[2].set_title(
        f"{protocol_label} Committed Throughput vs Expected Transaction Arrival Rate",
        fontsize=14,
    )
    axes[2].set_xlabel("Simulation Time (minutes)")
    axes[2].set_ylabel("tx / second")
    axes[2].grid(True, linestyle="--", alpha=0.35)
    axes[2].legend(loc="upper left")

    for axis in axes[:-1]:
        annotate_reference_lines(axis, reference_points, with_labels=False)
    annotate_reference_lines(axes[-1], reference_points, with_labels=True)
    axes[-1].set_xlim(0, microseconds_to_minutes(float(config["BACKGROUND_TRAFFIC_END_TIME"])))

    figure.suptitle(f"{protocol_label} TxnCount Over Time Diagnosis", fontsize=16)
    figure.savefig(output_path, dpi=160)
    plt.close(figure)

    print(f"输入 CSV: {csv_path.resolve()}")
    print(f"配置文件: {CONFIG_PATH}")
    print(f"输出图片: {output_path}")
    print(f"协议标签: {protocol_label}")
    print(f"数据点数量: {len(times)}")
    print(
        f"有效 NUM_OF_NODES / BLOCKCHAIN_TRANSACTION_FLOW_COUNT: "
        f"{int(config['NUM_OF_NODES'])} / {int(config['BLOCKCHAIN_TRANSACTION_FLOW_COUNT'])}"
    )
    print(
        f"Time 范围: {times[0]} -> {times[-1]} "
        f"(≈ {microseconds_to_minutes(times[0]):.2f} -> {microseconds_to_minutes(times[-1]):.2f} min)"
    )
    print(f"TxnCount 范围: {min(txn_counts)} -> {max(txn_counts)}")
    print_interval_summary(interval_statistics)
    return output_path


def main():
    """脚本入口。"""

    arguments = parse_arguments()
    csv_path = Path(arguments.csv_path).resolve() if arguments.csv_path else find_latest_summary_csv()
    if not csv_path.exists():
        raise FileNotFoundError(f"找不到指定的 CSV 文件: {csv_path}")
    plot_txn_count_over_time_diagnosis(csv_path, Path(arguments.output))


if __name__ == "__main__":
    main()
