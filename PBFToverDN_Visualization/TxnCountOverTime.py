#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
读取 HotStuff / ISSHotStuff / OLGR-BFT commit 摘要 CSV，输出对应协议对交易峰值的响应诊断图。

图中会同时展示：
1. 单个已提交区块的 TxnCount 散点，以及 10 个等宽时间区间的平均 TxnCount 柱状图；
   对 ISSHotStuff / OLGR-BFT，如果摘要里带有 Epoch / Year 信息，还会叠加每轮总交易数散点图；
2. 10 个等宽时间区间的出块速率 blocks / second；
3. 10 个等宽时间区间内“实际已提交交易吞吐 tx / second”与“理论交易到达速率 tx / second”的对比。

此外，ISSHotStuff 还支持按需额外输出两张独立图：
- `EpochTxnCountOverTime.png`
- `EpochFirstWaveTxnCountOverTime.png`

但根据当前实验偏好，脚本默认只生成主诊断图；
只有在命令行显式打开辅助图开关时，才会额外输出这两张 epoch 级图片。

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


def build_epoch_output_path(output_path: Path) -> Path:
    """为独立的 epoch 总交易数散点图生成输出路径。"""

    return output_path.with_name(f"{output_path.stem}_EpochTxnCount{output_path.suffix}")


def build_epoch_first_wave_output_path(output_path: Path) -> Path:
    """为“每个 epoch 首批 owner blocks 总交易数”散点图生成输出路径。"""

    return output_path.with_name(f"{output_path.stem}_EpochFirstWaveTxnCount{output_path.suffix}")

# 这张诊断图只需要这些 Java 配置常量。
REQUIRED_CONSTANTS = [
    "TIMECONSTANT",
    "NUM_OF_NODES",
    "ISS_PARALLEL_LEADER_COUNT",
    "ISS_SEGMENT_SIZE",
    "BEST_EFFORT_WAIT_MIN_TRANSACTIONS",
    "BFT_STOP_TIME",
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
        description="Plot a HotStuff/ISSHotStuff/OLGR-BFT TxnCount-over-time diagnosis chart from HotStuffCommitSummary*.csv"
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
    parser.add_argument(
        "--epoch-only",
        action="store_true",
        help="只输出 Txn per Epoch/Year 散点图，不再额外生成三联诊断图。",
    )
    parser.add_argument(
        "--with-epoch-side-plots",
        action="store_true",
        help="额外输出 EpochTxnCount 和 EpochFirstWaveTxnCount 两张辅助图；默认关闭，只生成主图。",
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


def load_summary(
    csv_path: Path,
) -> Tuple[
    List[int],
    List[int],
    List[int],
    List[int | None],
    List[int | None],
    List[str | None],
    List[int | None],
    List[int | None],
]:
    """
    读取 Height / Time / TxnCount，并兼容 ISS 的 Epoch 列和 OLGR-BFT 的 Year 列。

    Time 保持使用仿真器的原始微秒级时间单位，后续统一在绘图层换算成分钟显示。
    """

    heights: List[int] = []
    times: List[int] = []
    txn_counts: List[int] = []
    epochs: List[int | None] = []
    segment_ids: List[int | None] = []
    segment_types: List[str | None] = []
    time_sensitive_txn_counts: List[int | None] = []
    normal_txn_counts: List[int | None] = []

    with csv_path.open("r", encoding="utf-8", newline="") as csv_file:
        reader = csv.DictReader(csv_file)
        for row in reader:
            heights.append(int(row["Height"]))
            times.append(int(row["Time"]))
            txn_counts.append(int(row["TxnCount"]))
            epoch_text = row.get("Year") if row.get("Year") not in (None, "") else row.get("Epoch")
            epochs.append(int(epoch_text) if epoch_text not in (None, "") else None)
            segment_id_text = row.get("SegmentId")
            segment_ids.append(int(segment_id_text) if segment_id_text not in (None, "") else None)
            segment_type_text = row.get("SegmentType")
            segment_types.append(segment_type_text if segment_type_text not in (None, "") else None)
            ts_count_text = row.get("TimeSensitiveTxnCount")
            time_sensitive_txn_counts.append(
                int(ts_count_text) if ts_count_text not in (None, "") else None
            )
            normal_count_text = row.get("NormalTxnCount")
            normal_txn_counts.append(
                int(normal_count_text) if normal_count_text not in (None, "") else None
            )

    if not times:
        raise ValueError(f"CSV 中没有 commit 数据: {csv_path}")

    return (
        heights,
        times,
        txn_counts,
        epochs,
        segment_ids,
        segment_types,
        time_sensitive_txn_counts,
        normal_txn_counts,
    )


def resolve_epoch_values(
    protocol_label: str,
    heights: List[int],
    epochs_from_csv: List[int | None],
    config: Dict[str, float],
) -> List[int] | None:
    """
    为摘要数据恢复“每个提交点属于哪个 epoch”。

    优先级：
    1. 如果 CSV 已经显式带了 Epoch 列，则直接使用；
    2. 如果是历史 ISS CSV 还没有 Epoch 列，则按当前 ISS 高度布局公式回推；
    3. HotStuff 没有 epoch 语义，返回 None。
    """

    if any(epoch is not None for epoch in epochs_from_csv):
        leader_count = max(1, int(config["ISS_PARALLEL_LEADER_COUNT"]))
        segment_length = max(1, int(config["ISS_SEGMENT_SIZE"]))
        epoch_size = leader_count * segment_length
        resolved_epochs: List[int] = []
        for height, epoch in zip(heights, epochs_from_csv):
            if epoch is not None:
                resolved_epochs.append(epoch)
            else:
                resolved_epochs.append(max(0, int((height - 1) / epoch_size)))
        return resolved_epochs

    if protocol_label not in ("ISSHotStuff", "OLGRBFT"):
        return None

    if protocol_label == "OLGRBFT":
        leader_count = max(1, int(config.get("OLGR_PARALLEL_LEADER_COUNT", 4)))
        segment_length = 1
    else:
        leader_count = max(1, int(config["ISS_PARALLEL_LEADER_COUNT"]))
        segment_length = max(1, int(config["ISS_SEGMENT_SIZE"]))
    epoch_size = leader_count * segment_length
    return [max(0, int((height - 1) / epoch_size)) for height in heights]


def compute_epoch_txn_statistics(
    times: List[int], txn_counts: List[int], epochs: List[int] | None
) -> List[Dict[str, float]]:
    """
    计算每个 epoch 的总交易数，并用“该 epoch 最后一个 commit 时间”作为散点横坐标。

    这样散点表达的是：
    - 这个 epoch 到真正交付完成时，一共带来了多少笔交易；
    - 与每个单块 TxnCount 散点共用同一条时间轴，便于比较“单块大小”和“整轮 epoch 总量”。
    """

    if epochs is None:
        return []

    per_epoch: Dict[int, Dict[str, float]] = {}
    for time_value, txn_count, epoch in zip(times, txn_counts, epochs):
        epoch_entry = per_epoch.setdefault(
            epoch,
            {
                "epoch": epoch,
                "txn_total": 0,
                "end_time": time_value,
            },
        )
        epoch_entry["txn_total"] += txn_count
        epoch_entry["end_time"] = max(epoch_entry["end_time"], time_value)

    return [per_epoch[epoch] for epoch in sorted(per_epoch)]


def compute_epoch_first_wave_statistics(
    times: List[int],
    txn_counts: List[int],
    epochs: List[int] | None,
    first_wave_block_count: int,
) -> List[Dict[str, float]]:
    """
    统计每个 epoch 首批 owner blocks 的总交易数。

    对当前 4 主节点 ISS 配置，这个指标正好等价于“每个 epoch 首批 4 个块总交易数”。
    之所以单独画它，是为了把“epoch 开闸门槛 4*10=40”与“整轮 epoch 最终总交易数”
    区分开来，避免把 16 个真实块累计后的总量误当成“第一波出块总量”。
    """

    if epochs is None:
        return []

    per_epoch: Dict[int, Dict[str, float]] = {}
    for time_value, txn_count, epoch in zip(times, txn_counts, epochs):
        epoch_entry = per_epoch.setdefault(
            epoch,
            {
                "epoch": epoch,
                "txn_total": 0,
                "end_time": time_value,
                "block_count": 0,
            },
        )
        if epoch_entry["block_count"] >= first_wave_block_count:
            continue
        epoch_entry["txn_total"] += txn_count
        epoch_entry["block_count"] += 1
        epoch_entry["end_time"] = max(epoch_entry["end_time"], time_value)

    return [per_epoch[epoch] for epoch in sorted(per_epoch) if per_epoch[epoch]["block_count"] > 0]


def try_extract_first_integer(file_path: Path, pattern: str) -> int | None:
    """从文本文件里按正则提取第一个整数。文件不存在时返回 None。"""

    if not file_path.exists():
        return None
    match = re.search(pattern, file_path.read_text(encoding="utf-8", errors="ignore"))
    if match is None:
        return None
    return int(match.group(1))


def try_extract_first_number(file_path: Path, pattern: str) -> float | None:
    """从文本文件里按正则提取第一个数值，兼容整数和浮点数。文件不存在时返回 None。"""

    if not file_path.exists():
        return None
    match = re.search(pattern, file_path.read_text(encoding="utf-8", errors="ignore"))
    if match is None:
        return None
    return float(match.group(1))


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


def load_membership_lock_events(csv_path: Path) -> List[Dict[str, int | str]]:
    """读取同轮 OLGR 扩缩容取得全局锁的时刻，避免把 lifecycle/cooldown 重复画成事件。"""

    event_path = find_companion_file(csv_path, "OLGRMembershipEventSummary", "csv")
    if event_path is None:
        return []

    events: List[Dict[str, int | str]] = []
    with event_path.open("r", encoding="utf-8", newline="") as csv_file:
        reader = csv.DictReader(csv_file)
        for row in reader:
            if row.get("Phase") != "LOCK_ACQUIRED":
                continue
            event_type = row.get("EventType", "")
            if event_type not in {"JOIN", "SHRINK"}:
                continue
            events.append(
                {
                    "time": int(row["Time"]),
                    "event_type": event_type,
                    "trigger_year": int(row.get("TriggerYear", -1)),
                    "old_p": int(row.get("OldP", -1)),
                    "new_p": int(row.get("NewP", -1)),
                }
            )
    return sorted(events, key=lambda event: int(event["time"]))


def resolve_effective_runtime_configuration(csv_path: Path, config: Dict[str, float]) -> Dict[str, float]:
    """
    根据同轮实验输出补齐“运行时有效配置”。

    现在恢复的不只是节点数，而是整套会被 ExperimentA / ExperimentB
    在运行前临时改写的关键参数：
    - 节点数 / 流条数
    - BFT 截止时间
    - 背景流高斯时间窗
    - 背景流 base / peak 强度
    - 区块链交易流倍率

    这样脚本在读取历史 CSV 时，参考线和理论到达率都会按“那一轮实验实际生效的运行时配置”还原，
    而不是被当前源码里的默认值覆盖。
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

    if runtime_num_nodes is not None:
        effective_config["NUM_OF_NODES"] = runtime_num_nodes

    # static*.json 现在会记录运行时真正生效的动态实验参数；
    # 这里统一按“字段名 -> 正则 -> 类型”覆写，避免脚本继续沿用源码里的旧默认值。
    runtime_overrides: Dict[str, tuple[str, type]] = {
        "ISS_PARALLEL_LEADER_COUNT": (r'"ISS_PARALLEL_LEADER_COUNT"\s*:\s*(\d+)', int),
        "ISS_SEGMENT_SIZE": (r'"ISS_SEGMENT_SIZE"\s*:\s*(\d+)', int),
        "OLGR_PARALLEL_LEADER_COUNT": (r'"OLGR_PARALLEL_LEADER_COUNT"\s*:\s*(\d+)', int),
        "OLGR_YEAR_SIZE": (r'"OLGR_YEAR_SIZE"\s*:\s*(\d+)', int),
        "BEST_EFFORT_WAIT_MIN_TRANSACTIONS": (r'"BEST_EFFORT_WAIT_MIN_TRANSACTIONS"\s*:\s*(\d+)', int),
        "BFT_STOP_TIME": (r'"BFT_STOP_TIME"\s*:\s*([-+]?\d+(?:\.\d+)?)', int),
        "BACKGROUND_TRAFFIC_FLOW_COUNT": (r'"BACKGROUND_TRAFFIC_FLOW_COUNT"\s*:\s*(\d+)', int),
        "BLOCKCHAIN_TRANSACTION_FLOW_COUNT": (r'"BLOCKCHAIN_TRANSACTION_FLOW_COUNT"\s*:\s*(\d+)', int),
        "BACKGROUND_TRAFFIC_START_TIME": (r'"BACKGROUND_TRAFFIC_START_TIME"\s*:\s*([-+]?\d+(?:\.\d+)?)', int),
        "BACKGROUND_TRAFFIC_STABLE_TIME": (r'"BACKGROUND_TRAFFIC_STABLE_TIME"\s*:\s*([-+]?\d+(?:\.\d+)?)', int),
        "BACKGROUND_TRAFFIC_PEAK_TIME": (r'"BACKGROUND_TRAFFIC_PEAK_TIME"\s*:\s*([-+]?\d+(?:\.\d+)?)', int),
        "BACKGROUND_TRAFFIC_RETURN_TIME": (r'"BACKGROUND_TRAFFIC_RETURN_TIME"\s*:\s*([-+]?\d+(?:\.\d+)?)', int),
        "BACKGROUND_TRAFFIC_END_TIME": (r'"BACKGROUND_TRAFFIC_END_TIME"\s*:\s*([-+]?\d+(?:\.\d+)?)', int),
        "BACKGROUND_TRAFFIC_GAUSSIAN_SIGMA_TIME": (r'"BACKGROUND_TRAFFIC_GAUSSIAN_SIGMA_TIME"\s*:\s*([-+]?\d+(?:\.\d+)?)', int),
        "BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW": (
            r'"BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW"\s*:\s*([-+]?\d+(?:\.\d+)?)',
            float,
        ),
        "BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW": (
            r'"BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW"\s*:\s*([-+]?\d+(?:\.\d+)?)',
            float,
        ),
        "BLOCKCHAIN_TRANSACTION_RATE_RATIO": (
            r'"BLOCKCHAIN_TRANSACTION_RATE_RATIO"\s*:\s*([-+]?\d+(?:\.\d+)?)',
            float,
        ),
    }

    runtime_blockchain_flow_count = None
    if static_file is not None:
        for field_name, (pattern, caster) in runtime_overrides.items():
            numeric_value = try_extract_first_number(static_file, pattern)
            if numeric_value is None:
                continue
            casted_value = caster(numeric_value)
            effective_config[field_name] = casted_value
            if field_name == "BLOCKCHAIN_TRANSACTION_FLOW_COUNT":
                runtime_blockchain_flow_count = casted_value

    if runtime_num_nodes is not None and runtime_blockchain_flow_count is None:
        source_num_nodes = int(config["NUM_OF_NODES"])
        source_flow_count = int(config["BLOCKCHAIN_TRANSACTION_FLOW_COUNT"])
        # 保留旧兜底逻辑：如果旧源码里交易流数量就是跟节点数绑定的，
        # 而 static 又没写出这列，就仍按真实节点数同步恢复，避免把理论到达率低估到 10 节点。
        if source_flow_count == source_num_nodes:
            effective_config["BLOCKCHAIN_TRANSACTION_FLOW_COUNT"] = runtime_num_nodes
    return effective_config


def build_reference_points(config: Dict[str, float]) -> List[tuple[str, float]]:
    """
    基于当前有效运行时配置生成时间参考线。

    以前图里写死的是 `10 / 30 / 50 / 60 min`；
    现在 ExperimentB 已经改成 `1 / 3 / 5 / 6 min`，因此这里必须动态生成，
    否则图上的垂线和标题会继续误报旧时间窗。
    """

    stable_minute = microseconds_to_minutes(float(config["BACKGROUND_TRAFFIC_STABLE_TIME"]))
    peak_minute = microseconds_to_minutes(float(config["BACKGROUND_TRAFFIC_PEAK_TIME"]))
    return_minute = microseconds_to_minutes(float(config["BACKGROUND_TRAFFIC_RETURN_TIME"]))
    end_minute = microseconds_to_minutes(float(config["BACKGROUND_TRAFFIC_END_TIME"]))
    return [
        (f"Stable ~{stable_minute:g} min", stable_minute),
        (f"Peak {peak_minute:g} min", peak_minute),
        (f"Return ~{return_minute:g} min", return_minute),
        (f"End {end_minute:g} min", end_minute),
    ]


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
    if "olgrbft" in filename_lower or "olgr-bft" in filename_lower:
        return "OLGRBFT"
    if "isshotstuff" in filename_lower:
        return "ISSHotStuff"
    if "hotstuff" in filename_lower:
        return "HotStuff"
    return default_label


def resolve_runtime_olgr_mode(csv_path: Path) -> str:
    """从本轮 static 元数据恢复 OLGR 模式；旧输出没有该字段时按 NORMAL 兼容。"""

    static_file = find_companion_file(csv_path, "static", "json")
    if static_file is None:
        return "NORMAL"
    configured_mode = try_extract_first_text(
        static_file,
        r'"OLGR_MODE"\s*:\s*"([^"\r\n]+)"',
    )
    return configured_mode.upper() if configured_mode else "NORMAL"


def expected_blockchain_arrival_rate_per_flow_at(
    time_microseconds: int,
    config: Dict[str, float],
) -> float:
    """复现单条区块链交易流的时变泊松到达率。"""

    positive_time = max(0, int(time_microseconds))
    distance_to_peak = positive_time - float(config["BACKGROUND_TRAFFIC_PEAK_TIME"])
    sigma = max(1.0, float(config["BACKGROUND_TRAFFIC_GAUSSIAN_SIGMA_TIME"]))
    gaussian = math.exp(-0.5 * ((distance_to_peak / sigma) ** 2))
    return float(config["BLOCKCHAIN_TRANSACTION_RATE_RATIO"]) * (
        float(config["BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW"])
        + float(config["BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW"]) * gaussian
    )


def expected_blockchain_arrival_rate_at(time_microseconds: int, config: Dict[str, float]) -> float:
    """
    复现区块链交易流的理论总到达速率。

    Java 侧语义是：
    - 单条背景流强度：base + gaussian_peak * gaussian
    - 区块链交易流强度：单条背景流强度 * BLOCKCHAIN_TRANSACTION_RATE_RATIO
    - 总交易到达速率：区块链交易流强度 * BLOCKCHAIN_TRANSACTION_FLOW_COUNT
    """

    per_flow_rate = expected_blockchain_arrival_rate_per_flow_at(time_microseconds, config)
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


def plot_epoch_txn_scatter(
    protocol_label: str,
    epoch_statistics: List[Dict[str, float]],
    reference_points: List[tuple[str, float]],
    output_path: Path,
    end_time_minutes: float,
) -> Path:
    """
    绘制独立的 epoch 总交易数散点图。

    这张图故意把纵轴从 0 开始，避免在双轴图里“epoch 总交易数”只挤在高位一小段，
    让人不容易直接看出它在不同时间段的波动范围。
    """

    round_label = "Year" if protocol_label == "OLGRBFT" else "Epoch"
    round_label_lower = round_label.lower()
    x_minutes = [microseconds_to_minutes(item["end_time"]) for item in epoch_statistics]
    epoch_totals = [item["txn_total"] for item in epoch_statistics]
    epoch_ids = [int(item["epoch"]) for item in epoch_statistics]

    figure, axis = plt.subplots(figsize=(14, 5.5), constrained_layout=True)
    axis.scatter(
        x_minutes,
        epoch_totals,
        color="#9467bd",
        s=22,
        alpha=0.72,
        marker="^",
        label=f"{round_label} total TxnCount",
    )
    axis.set_title(f"{protocol_label} {round_label} Total TxnCount Over Time", fontsize=15)
    axis.set_xlabel("Simulation Time (minutes)")
    axis.set_ylabel(f"TxnCount per {round_label_lower}")
    axis.set_ylim(bottom=0)
    axis.set_xlim(0, end_time_minutes)
    axis.grid(True, linestyle="--", alpha=0.35)
    annotate_reference_lines(axis, reference_points, with_labels=True)
    axis.legend(loc="upper left")
    axis.annotate(
        f"Start {round_label}={epoch_ids[0]}",
        xy=(x_minutes[0], epoch_totals[0]),
        xytext=(8, 8),
        textcoords="offset points",
        fontsize=9,
    )
    axis.annotate(
        f"End {round_label}={epoch_ids[-1]}",
        xy=(x_minutes[-1], epoch_totals[-1]),
        xytext=(8, -14),
        textcoords="offset points",
        fontsize=9,
    )
    figure.savefig(output_path, dpi=160)
    plt.close(figure)
    return output_path


def plot_epoch_first_wave_txn_scatter(
    protocol_label: str,
    first_wave_statistics: List[Dict[str, float]],
    reference_points: List[tuple[str, float]],
    output_path: Path,
    end_time_minutes: float,
    first_wave_block_count: int,
    threshold_txn_count: int,
) -> Path:
    """
    绘制“每个 epoch 首批 owner blocks 总交易数”散点图。

    这张图的目标非常直接：
    - 如果点大多贴近门槛线，说明 epoch 启动后第一波真实出块基本是在“刚够阈值”时触发；
    - 如果点长期显著高于门槛线，说明开闸之后到 owner blocks 真正完成首波 commit 之间，
      还有不少后续到达交易被同一轮首波块继续吸收。
    """

    x_minutes = [microseconds_to_minutes(item["end_time"]) for item in first_wave_statistics]
    first_wave_totals = [item["txn_total"] for item in first_wave_statistics]
    epoch_ids = [int(item["epoch"]) for item in first_wave_statistics]

    figure, axis = plt.subplots(figsize=(14, 5.5), constrained_layout=True)
    axis.scatter(
        x_minutes,
        first_wave_totals,
        color="#17a398",
        s=22,
        alpha=0.74,
        marker="s",
        label=f"First {first_wave_block_count} blocks total TxnCount",
    )
    axis.axhline(
        y=threshold_txn_count,
        color="#d62728",
        linestyle="--",
        linewidth=1.4,
        alpha=0.85,
        label=f"Epoch launch threshold = {threshold_txn_count}",
    )
    axis.set_title(
        f"{protocol_label} Epoch First {first_wave_block_count} Blocks Total TxnCount",
        fontsize=15,
    )
    axis.set_xlabel("Simulation Time (minutes)")
    axis.set_ylabel(f"TxnCount in first {first_wave_block_count} committed blocks")
    axis.set_ylim(bottom=0)
    axis.set_xlim(0, end_time_minutes)
    axis.grid(True, linestyle="--", alpha=0.35)
    annotate_reference_lines(axis, reference_points, with_labels=True)
    axis.legend(loc="upper left")
    axis.annotate(
        f"Start Epoch={epoch_ids[0]}",
        xy=(x_minutes[0], first_wave_totals[0]),
        xytext=(8, 8),
        textcoords="offset points",
        fontsize=9,
    )
    axis.annotate(
        f"End Epoch={epoch_ids[-1]}",
        xy=(x_minutes[-1], first_wave_totals[-1]),
        xytext=(8, -14),
        textcoords="offset points",
        fontsize=9,
    )
    figure.savefig(output_path, dpi=160)
    plt.close(figure)
    return output_path


def plot_txn_count_over_time_diagnosis(
    csv_path: Path,
    output_path: Path,
    with_epoch_side_plots: bool = False,
) -> Path:
    """
    绘制 HotStuff / ISSHotStuff 的 TxnCountOverTime 三联诊断图，并保存 PNG。

    当前默认只输出这张主图。
    对 ISSHotStuff 而言，独立的 epoch 辅助图仍然保留，但需要显式传入
    `with_epoch_side_plots=True` 才会生成，避免每次 rerun 都自动多产出两张图。
    """

    (
        heights,
        times,
        txn_counts,
        epochs_from_csv,
        segment_ids,
        segment_types,
        time_sensitive_txn_counts,
        normal_txn_counts,
    ) = load_summary(csv_path)
    config = resolve_effective_runtime_configuration(
        csv_path,
        resolve_required_constants(CONFIG_PATH, REQUIRED_CONSTANTS),
    )
    protocol_label = resolve_runtime_protocol_label(csv_path)
    olgr_mode = resolve_runtime_olgr_mode(csv_path) if protocol_label == "OLGRBFT" else "NORMAL"
    display_protocol_label = (
        f"{protocol_label} {olgr_mode}" if protocol_label == "OLGRBFT" else protocol_label
    )
    membership_events = load_membership_lock_events(csv_path) if protocol_label == "OLGRBFT" else []
    round_label = "Year" if protocol_label == "OLGRBFT" else "Epoch"
    epoch_values = resolve_epoch_values(protocol_label, heights, epochs_from_csv, config)
    epoch_statistics = compute_epoch_txn_statistics(times, txn_counts, epoch_values)
    first_wave_block_count = max(
        1,
        int(
            config.get("OLGR_PARALLEL_LEADER_COUNT", 4)
            if protocol_label == "OLGRBFT"
            else config["ISS_PARALLEL_LEADER_COUNT"]
        ),
    )
    # OLGR 每个 Year 固定只有 P 个真实块，Year total 已经等价于 first wave；
    # 同时 OLGR 不使用交易开闸门槛，因此不生成会造成误解的 Epoch-threshold 辅助统计。
    first_wave_statistics = [] if protocol_label == "OLGRBFT" else compute_epoch_first_wave_statistics(
        times,
        txn_counts,
        epoch_values,
        first_wave_block_count,
    )
    epoch_launch_threshold = first_wave_block_count * int(config["BEST_EFFORT_WAIT_MIN_TRANSACTIONS"])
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

    reference_points = build_reference_points(config)
    arrival_curve_time_points = build_time_points(
        int(config["BACKGROUND_TRAFFIC_START_TIME"]),
        int(config["BACKGROUND_TRAFFIC_END_TIME"]),
        simulation_second_microseconds(config),
    )
    arrival_curve_x_minutes = [
        microseconds_to_minutes(time_point) for time_point in arrival_curve_time_points
    ]
    arrival_rate_per_flow = [
        expected_blockchain_arrival_rate_per_flow_at(time_point, config)
        for time_point in arrival_curve_time_points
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
    ts_mode_has_segment_metadata = (
        protocol_label == "OLGRBFT"
        and olgr_mode == "TS"
        and any(segment_id is not None for segment_id in segment_ids)
    )
    if ts_mode_has_segment_metadata:
        ts_indexes = [
            index
            for index, (segment_id, segment_type) in enumerate(zip(segment_ids, segment_types))
            if segment_type == "TS" or segment_id == 0
        ]
        ts_index_set = set(ts_indexes)
        normal_indexes = [
            index for index in range(len(times)) if index not in ts_index_set
        ]
        axes[0].scatter(
            [x_minutes[index] for index in ts_indexes],
            [txn_counts[index] for index in ts_indexes],
            color="#d95f02",
            s=19,
            alpha=0.78,
            marker="o",
            label="TS Segment 0 committed block TxnCount",
            zorder=2,
        )
        axes[0].scatter(
            [x_minutes[index] for index in normal_indexes],
            [txn_counts[index] for index in normal_indexes],
            color="#167d8d",
            s=19,
            alpha=0.72,
            marker="s",
            label="Normal Segment committed block TxnCount",
            zorder=2,
        )
    else:
        axes[0].scatter(
            x_minutes,
            txn_counts,
            color="#1f77b4",
            s=16,
            alpha=0.75,
            label="Committed block TxnCount",
            zorder=2,
        )
    epoch_axis = None
    if epoch_statistics:
        epoch_axis = axes[0].twinx()
        epoch_axis.scatter(
            [microseconds_to_minutes(item["end_time"]) for item in epoch_statistics],
            [item["txn_total"] for item in epoch_statistics],
            color="#9467bd",
            s=18,
            alpha=0.6,
            marker="^",
            label=f"{round_label} total TxnCount",
            zorder=3,
        )
        epoch_axis.set_ylabel(f"TxnCount per {round_label.lower()}", color="#9467bd")
        epoch_axis.tick_params(axis="y", labelcolor="#9467bd")
        epoch_axis.grid(False)

    labeled_membership_event_types: set[str] = set()
    for event in membership_events:
        event_type = str(event["event_type"])
        is_join = event_type == "JOIN"
        color = "#238b45" if is_join else "#cb181d"
        linestyle = "-." if is_join else ":"
        action_label = "Scale up" if is_join else "Scale down"
        event_minute = microseconds_to_minutes(int(event["time"]))
        legend_label = None
        if event_type not in labeled_membership_event_types:
            legend_label = f"{action_label} event"
            labeled_membership_event_types.add(event_type)
        axes[0].axvline(
            event_minute,
            color=color,
            linestyle=linestyle,
            linewidth=3.2,
            alpha=0.95,
            label=legend_label,
            zorder=8,
        )
        axes[0].scatter(
            [event_minute],
            [0.985],
            transform=axes[0].get_xaxis_transform(),
            marker="v",
            s=95,
            color=color,
            edgecolor="white",
            linewidth=1.2,
            clip_on=False,
            zorder=11,
        )
        axes[0].annotate(
            f"{action_label} P{event['old_p']}->{event['new_p']} / Y{event['trigger_year']}",
            xy=(event_minute, 0.94),
            xycoords=("data", "axes fraction"),
            xytext=(6, -4),
            textcoords="offset points",
            rotation=90,
            va="top",
            ha="left",
            fontsize=11,
            fontweight="bold",
            color=color,
            bbox={
                "boxstyle": "round,pad=0.25",
                "facecolor": "white",
                "edgecolor": color,
                "alpha": 0.95,
                "linewidth": 1.2,
            },
            zorder=10,
        )
    axes[0].set_title(
        (
            f"{display_protocol_label} Per-block TxnCount with {INTERVAL_BUCKET_COUNT} Equal-width Interval Averages"
            if not epoch_statistics
            else f"{display_protocol_label} Per-block TxnCount and Per-{round_label} Total TxnCount"
        ),
        fontsize=14,
    )
    axes[0].set_ylabel("TxnCount per committed block")
    axes[0].grid(True, linestyle="--", alpha=0.35)
    if epoch_axis is None:
        axes[0].legend(loc="upper left")
    else:
        left_handles, left_labels = axes[0].get_legend_handles_labels()
        right_handles, right_labels = epoch_axis.get_legend_handles_labels()
        axes[0].legend(left_handles + right_handles, left_labels + right_labels, loc="upper left")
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
        f"{display_protocol_label} Committed Block Rate by {INTERVAL_BUCKET_COUNT} Equal-width Intervals",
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
        label="Expected aggregate transaction arrival rate",
    )
    per_flow_axis = axes[2].twinx()
    per_flow_axis.plot(
        arrival_curve_x_minutes,
        arrival_rate_per_flow,
        color="#6a3d9a",
        linewidth=2.2,
        linestyle="--",
        label="Transaction arrival rate per flow",
        zorder=4,
    )
    per_flow_axis.set_ylabel("transaction arrival rate per flow (tx / second)", color="#6a3d9a")
    per_flow_axis.tick_params(axis="y", labelcolor="#6a3d9a")
    per_flow_axis.grid(False)
    axes[2].set_title(
        f"{display_protocol_label} Throughput, Aggregate Arrival Rate, and Per-flow Arrival Profile",
        fontsize=14,
    )
    axes[2].set_xlabel("Simulation Time (minutes)")
    axes[2].set_ylabel("tx / second")
    axes[2].grid(True, linestyle="--", alpha=0.35)
    left_handles, left_labels = axes[2].get_legend_handles_labels()
    right_handles, right_labels = per_flow_axis.get_legend_handles_labels()
    axes[2].legend(left_handles + right_handles, left_labels + right_labels, loc="upper left")

    for axis in axes[:-1]:
        annotate_reference_lines(axis, reference_points, with_labels=False)
    annotate_reference_lines(axes[-1], reference_points, with_labels=True)
    axes[-1].set_xlim(0, microseconds_to_minutes(float(config["BACKGROUND_TRAFFIC_END_TIME"])))

    figure.suptitle(f"{display_protocol_label} TxnCount Over Time Diagnosis", fontsize=16)
    figure.savefig(output_path, dpi=160)
    plt.close(figure)

    epoch_output_path = None
    epoch_first_wave_output_path = None
    if with_epoch_side_plots and epoch_statistics:
        epoch_output_path = plot_epoch_txn_scatter(
            protocol_label,
            epoch_statistics,
            reference_points,
            build_epoch_output_path(output_path),
            microseconds_to_minutes(float(config["BACKGROUND_TRAFFIC_END_TIME"])),
        )
    if with_epoch_side_plots and first_wave_statistics:
        epoch_first_wave_output_path = plot_epoch_first_wave_txn_scatter(
            protocol_label,
            first_wave_statistics,
            reference_points,
            build_epoch_first_wave_output_path(output_path),
            microseconds_to_minutes(float(config["BACKGROUND_TRAFFIC_END_TIME"])),
            first_wave_block_count,
            epoch_launch_threshold,
        )

    print(f"输入 CSV: {csv_path.resolve()}")
    print(f"配置文件: {CONFIG_PATH}")
    print(f"输出图片: {output_path}")
    if epoch_output_path is not None:
        print(f"{round_label} 散点图: {epoch_output_path}")
    if epoch_first_wave_output_path is not None:
        print(f"{round_label} 首批块散点图: {epoch_first_wave_output_path}")
    print(f"协议标签: {protocol_label}")
    if protocol_label == "OLGRBFT":
        print(f"OLGR 模式: {olgr_mode}")
    if any(value is not None for value in time_sensitive_txn_counts):
        print(
            "提交交易分类: "
            f"TimeSensitive={sum(value or 0 for value in time_sensitive_txn_counts)}, "
            f"Normal={sum(value or 0 for value in normal_txn_counts)}"
        )
    print(f"数据点数量: {len(times)}")
    print(
        f"有效 NUM_OF_NODES / BLOCKCHAIN_TRANSACTION_FLOW_COUNT: "
        f"{int(config['NUM_OF_NODES'])} / {int(config['BLOCKCHAIN_TRANSACTION_FLOW_COUNT'])}"
    )
    print(
        "Transaction arrival rate per flow 范围: "
        f"{min(arrival_rate_per_flow):.2f} -> {max(arrival_rate_per_flow):.2f} tx/s"
    )
    if membership_events:
        print("扩缩容事件纵线:")
        for event in membership_events:
            action_label = "Scale up" if event["event_type"] == "JOIN" else "Scale down"
            print(
                f"- {action_label}: time={event['time']}us "
                f"({microseconds_to_minutes(int(event['time'])):.4f}min), "
                f"P{event['old_p']}->{event['new_p']}, Year={event['trigger_year']}"
            )
    print(
        f"Time 范围: {times[0]} -> {times[-1]} "
        f"(≈ {microseconds_to_minutes(times[0]):.2f} -> {microseconds_to_minutes(times[-1]):.2f} min)"
    )
    print(f"TxnCount 范围: {min(txn_counts)} -> {max(txn_counts)}")
    if epoch_statistics:
        epoch_totals = [int(item["txn_total"]) for item in epoch_statistics]
        print(
            f"{round_label} 总交易数范围: {min(epoch_totals)} -> {max(epoch_totals)} "
            f"({round_label} {int(epoch_statistics[0]['epoch'])} -> {int(epoch_statistics[-1]['epoch'])})"
        )
    if first_wave_statistics:
        first_wave_totals = [int(item["txn_total"]) for item in first_wave_statistics]
        threshold_or_above_epochs = sum(
            1 for total in first_wave_totals if total >= epoch_launch_threshold
        )
        print(
            f"{round_label} 首批 {first_wave_block_count} 块总交易数范围: "
            f"{min(first_wave_totals)} -> {max(first_wave_totals)} "
            f"(threshold={epoch_launch_threshold}, "
            f">=threshold epochs={threshold_or_above_epochs}/{len(first_wave_totals)})"
        )
    print_interval_summary(interval_statistics)
    return output_path


def plot_epoch_txn_only(csv_path: Path, output_path: Path) -> Path:
    """
    只绘制“Txn per Epoch”散点图。

    这个入口专门给“只关心 epoch 级总交易数”的场景使用：
    - 仍然沿用同一份 CSV、协议识别和 epoch 恢复逻辑；
    - 但不再额外生成三联诊断图，避免产出多余图片。
    """

    (
        heights,
        times,
        txn_counts,
        epochs_from_csv,
        _segment_ids,
        _segment_types,
        _time_sensitive_txn_counts,
        _normal_txn_counts,
    ) = load_summary(csv_path)
    config = resolve_effective_runtime_configuration(
        csv_path,
        resolve_required_constants(CONFIG_PATH, REQUIRED_CONSTANTS),
    )
    protocol_label = resolve_runtime_protocol_label(csv_path)
    round_label = "Year" if protocol_label == "OLGRBFT" else "Epoch"
    epoch_values = resolve_epoch_values(protocol_label, heights, epochs_from_csv, config)
    epoch_statistics = compute_epoch_txn_statistics(times, txn_counts, epoch_values)
    if not epoch_statistics:
        raise ValueError(
            "当前 CSV 无法恢复 Epoch/Year 统计结果；只有 ISSHotStuff 或 OLGR-BFT 摘要支持该图。"
        )

    reference_points = build_reference_points(config)
    output_path = Path(output_path).resolve()
    output_path.parent.mkdir(parents=True, exist_ok=True)
    plot_epoch_txn_scatter(
        protocol_label,
        epoch_statistics,
        reference_points,
        output_path,
        microseconds_to_minutes(float(config["BACKGROUND_TRAFFIC_END_TIME"])),
    )

    epoch_totals = [int(item["txn_total"]) for item in epoch_statistics]
    print(f"输入 CSV: {csv_path.resolve()}")
    print(f"配置文件: {CONFIG_PATH}")
    print(f"输出图片: {output_path}")
    print(f"协议标签: {protocol_label}")
    print(
        f"{round_label} 总交易数范围: {min(epoch_totals)} -> {max(epoch_totals)} "
        f"({round_label} {int(epoch_statistics[0]['epoch'])} -> {int(epoch_statistics[-1]['epoch'])})"
    )
    return output_path


def main():
    """脚本入口。"""

    arguments = parse_arguments()
    csv_path = Path(arguments.csv_path).resolve() if arguments.csv_path else find_latest_summary_csv()
    if not csv_path.exists():
        raise FileNotFoundError(f"找不到指定的 CSV 文件: {csv_path}")
    if arguments.epoch_only:
        plot_epoch_txn_only(csv_path, Path(arguments.output))
    else:
        plot_txn_count_over_time_diagnosis(
            csv_path,
            Path(arguments.output),
            with_epoch_side_plots=arguments.with_epoch_side_plots,
        )


if __name__ == "__main__":
    main()
