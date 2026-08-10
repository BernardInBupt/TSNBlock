#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
读取 ConsensusTimeBreakdown*.csv，绘制 60min / 10 区间的共识时间构成图。

当前这张图的设计目标非常明确：
1. 直接回答“每个时间区间里，被测主节点平均花了多少时间在本地共识处理上，多少时间在共识广播发送上”；
2. 明确把“等待交易足够”的空转时间排除在统计口径外；
3. 用第二个子图展示非 dummy Processing、非 dummy Communication、Dummy consensus 与 Uncounted，
   避免把“没被计到的剩余时间”误读成处理或通信。

特别注意：
- 这里的 Communication 采用“发送端占用”口径，不是端到端到达时延；
- ISS tail dummy 的处理和 proposal 广播不进入整体 Processing / Communication，只进入独立 DummyConsensus；
- 对 ISS-HOTSTUFF，构块、QC 和通信对 owner leaders 1..ISS_PARALLEL_LEADER_COUNT 取平均；
- 对 OLGR-BFT，TS 模式默认测量 owner leader 2，NORMAL 模式默认测量 owner leader 1；
  也可用 --olgr-leader-id 显式覆盖；
  现有 CSV 对 leader 1 有专属列，P=2 时 leader 2 可由“全部 proposal 处理 - leader 1”精确得到；
- ISS 的 ReplicaProcessProposalTime 对其它非主节点副本取平均，因为所有副本使用同一公式，
  这样既反映 replica 角色，又不会把 99 个副本的时间错误相加。
"""

from __future__ import annotations

import argparse
import csv
import re
from collections import defaultdict
from pathlib import Path
from statistics import mean
from typing import Dict, Iterable, List, Tuple

import matplotlib

matplotlib.use("Agg")

import matplotlib.pyplot as plt
import numpy as np

from simulation_config_utils import (
    CONFIG_PATH,
    REPO_ROOT,
    SCRIPT_DIR,
    microseconds_to_minutes,
    resolve_required_constants,
)


DEFAULT_OUTPUT_DIR = SCRIPT_DIR / "output"
DEFAULT_OUTPUT_PATH = DEFAULT_OUTPUT_DIR / "ConsensusTimeBreakdownOverTime.png"

REQUIRED_CONSTANTS = [
    "BFT_STOP_TIME",
    "ISS_PARALLEL_LEADER_COUNT",
]


def parse_arguments() -> argparse.Namespace:
    """解析命令行参数。"""

    parser = argparse.ArgumentParser(
        description="Plot consensus processing/communication time breakdown from ConsensusTimeBreakdown*.csv"
    )
    parser.add_argument(
        "csv_path",
        nargs="?",
        help="可选：显式指定 ConsensusTimeBreakdown*.csv；不传时自动搜索最新文件。",
    )
    parser.add_argument(
        "--output",
        default=str(DEFAULT_OUTPUT_PATH),
        help="输出 PNG 路径，默认保存到 PBFToverDN_Visualization/output/ConsensusTimeBreakdownOverTime.png",
    )
    parser.add_argument(
        "--olgr-leader-id",
        type=int,
        default=None,
        help=(
            "显式覆盖 OLGR-BFT 要测量的 owner leader；未传时 TS 模式自动选择 leader 2，"
            "NORMAL 模式选择 leader 1。leader 2 专属处理时间要求实验 P=2。"
        ),
    )
    return parser.parse_args()


def find_latest_breakdown_csv() -> Path:
    """
    自动搜索最新的共识时间构成 CSV。

    保持和其它可视化脚本一致：优先按文件修改时间选最新结果，
    这样 rerun 完一轮后无需手动再找文件名。
    """

    candidates = sorted(
        REPO_ROOT.rglob("*ConsensusTimeBreakdown*.csv"),
        key=lambda path: path.stat().st_mtime,
        reverse=True,
    )
    if not candidates:
        raise FileNotFoundError(
            "未找到 *ConsensusTimeBreakdown*.csv。请先运行仿真，或在命令行中显式传入 CSV 路径。"
        )
    return candidates[0]


def load_breakdown_rows(csv_path: Path) -> List[Dict[str, float | int | str]]:
    """
    读取原始 CSV 行。

    这里只做轻量类型转换，并按当前统计口径重新计算 ProcessingTime：
    - protocol 保留字符串；
    - node / interval / time 列转成整数；
    - commit/执行时延不属于当前要测量的“推进共识处理时间”，因此明确排除；
    - 不直接相信旧 CSV 中的 ProcessingTime/ProcessingRatio，保证历史文件也按新口径绘图。
    """

    rows: List[Dict[str, float | int | str]] = []
    with csv_path.open("r", encoding="utf-8", newline="") as csv_file:
        reader = csv.DictReader(csv_file)
        for row in reader:
            leader_build_block_time = float(row["LeaderBuildBlockTime"])
            replica_process_proposal_time = float(row["ReplicaProcessProposalTime"])
            first_leader_replica_process_proposal_text = row.get(
                "FirstLeaderReplicaProcessProposalTime"
            )
            first_leader_replica_process_proposal_time = (
                None
                if first_leader_replica_process_proposal_text in (None, "")
                else float(first_leader_replica_process_proposal_text)
            )
            second_leader_replica_process_proposal_text = row.get(
                "SecondLeaderReplicaProcessProposalTime"
            )
            second_leader_replica_process_proposal_time = (
                None
                if second_leader_replica_process_proposal_text in (None, "")
                else float(second_leader_replica_process_proposal_text)
            )
            leader_build_qc_time = float(row["LeaderBuildQcTime"])
            pbft_replica_process_vote_time = float(row["PbftReplicaProcessVoteTime"])
            processing_time = (
                leader_build_block_time
                + replica_process_proposal_time
                + leader_build_qc_time
                + pbft_replica_process_vote_time
            )
            interval_duration = max(
                1,
                int(row["IntervalEndTime"]) - int(row["IntervalStartTime"]),
            )
            rows.append(
                {
                    "Protocol": row["Protocol"],
                    "NodeId": int(row["NodeId"]),
                    "IntervalIndex": int(row["IntervalIndex"]),
                    "IntervalStartTime": int(row["IntervalStartTime"]),
                    "IntervalEndTime": int(row["IntervalEndTime"]),
                    "LeaderBuildBlockTime": leader_build_block_time,
                    "ReplicaProcessProposalTime": replica_process_proposal_time,
                    "FirstLeaderReplicaProcessProposalTime": first_leader_replica_process_proposal_time,
                    "SecondLeaderReplicaProcessProposalTime": second_leader_replica_process_proposal_time,
                    "LeaderBuildQcTime": leader_build_qc_time,
                    "PbftReplicaProcessVoteTime": pbft_replica_process_vote_time,
                    "ProcessingTime": processing_time,
                    "CommunicationTime": float(row["CommunicationTime"]),
                    "DummyConsensusTime": float(row.get("DummyConsensusTime", 0.0) or 0.0),
                    "DummyConsensusCount": float(row.get("DummyConsensusCount", 0.0) or 0.0),
                    "ProcessingRatio": processing_time / interval_duration,
                    "CommunicationRatio": float(row["CommunicationRatio"]),
                }
            )
    if not rows:
        raise ValueError(f"CSV 中没有可视化数据: {csv_path}")
    return rows


def resolve_protocol(rows: List[Dict[str, float | int | str]]) -> str:
    """
    识别当前 CSV 对应的协议标签。

    当前运行输出默认是一轮实验只写一个协议，因此这里若发现多个协议名，
    会直接报错，避免把不同协议混在同一张图里做错误平均。
    """

    protocols = sorted({str(row["Protocol"]) for row in rows})
    if len(protocols) != 1:
        raise ValueError(f"CSV 中包含多个协议标签，无法直接绘图: {protocols}")
    return protocols[0]


def resolve_runtime_olgr_mode(csv_path: Path) -> str:
    """从实验目录的 static 元数据恢复 OLGR 模式；旧数据按 NORMAL 兼容。"""

    static_candidates = sorted(
        csv_path.parent.glob("static*.json"),
        key=lambda path: path.stat().st_mtime,
        reverse=True,
    )
    if not static_candidates:
        return "NORMAL"
    static_text = static_candidates[0].read_text(encoding="utf-8", errors="ignore")
    match = re.search(r'"OLGR_MODE"\s*:\s*"([^"\r\n]+)"', static_text)
    return match.group(1).strip().upper() if match else "NORMAL"


def resolve_runtime_parallel_leader_count(
    csv_path: Path,
    protocol: str,
    fallback: int,
) -> int:
    """优先从本轮 static 快照恢复 ISS/OLGR 的真实运行期 P。"""

    key = {
        "ISS-HOTSTUFF": "ISS_PARALLEL_LEADER_COUNT",
        "OLGR-BFT": "OLGR_PARALLEL_LEADER_COUNT",
    }.get(protocol)
    if key is None:
        return fallback
    static_candidates = sorted(
        csv_path.parent.glob("static*.json"),
        key=lambda path: path.stat().st_mtime,
        reverse=True,
    )
    if not static_candidates:
        return fallback
    static_text = static_candidates[0].read_text(encoding="utf-8", errors="ignore")
    match = re.search(rf'"{re.escape(key)}"\s*:\s*(\d+)', static_text)
    return int(match.group(1)) if match else fallback


def select_node_ids(
    protocol: str,
    rows: List[Dict[str, float | int | str]],
    iss_parallel_leader_count: int,
    olgr_leader_id: int = 1,
) -> List[int]:
    """
    根据协议选择参与平均的节点集合。

    ISS-HOTSTUFF 的验收口径已经锁定为：
    - 只看 owner leaders 1..ISS_PARALLEL_LEADER_COUNT。

    HotStuff 的 leader 按 view 轮转，因此先选择全部节点，后续再按角色把 leader 专属阶段
    跨节点求和、replica proposal 阶段跨节点求平均。其它协议默认对全部节点求平均。
    """

    available_node_ids = sorted({int(row["NodeId"]) for row in rows})
    if protocol == "OLGR-BFT":
        if not 1 <= olgr_leader_id <= iss_parallel_leader_count:
            raise ValueError(
                f"OLGR leader {olgr_leader_id} 不在本轮 owner 范围 1..{iss_parallel_leader_count} 内。"
            )
        if olgr_leader_id not in available_node_ids:
            raise ValueError(f"ConsensusTimeBreakdown CSV 中不存在 OLGR leader {olgr_leader_id}。")
        return [olgr_leader_id]
    if protocol == "ISS-HOTSTUFF":
        return [node_id for node_id in available_node_ids if 1 <= node_id <= iss_parallel_leader_count]
    return available_node_ids


def select_non_leader_replica_node_ids(
    protocol: str,
    rows: List[Dict[str, float | int | str]],
    owner_leader_node_ids: Iterable[int],
) -> List[int]:
    """选择用于计算 proposal 处理平均值的非主节点副本。"""

    if protocol not in ("ISS-HOTSTUFF", "OLGR-BFT"):
        return []
    owner_leader_node_id_set = set(owner_leader_node_ids)
    return sorted(
        node_id
        for node_id in {int(row["NodeId"]) for row in rows}
        if node_id not in owner_leader_node_id_set
    )


def average_rows_by_interval(
    rows: List[Dict[str, float | int | str]],
    selected_node_ids: Iterable[int],
    non_leader_replica_node_ids: Iterable[int],
    protocol: str,
    olgr_parallel_leader_count: int = 1,
) -> List[Dict[str, float | int]]:
    """
    按区间聚合并对节点取平均。

    这里保留“先按节点各自统计，再在可视化阶段做平均”的结构，原因有两点：
    1. 原始 CSV 可以继续服务更细的逐节点排查；
    2. 不把“只平均 owner leader”这种当前特定口径硬编码进运行时输出。
    """

    selected_node_id_set = set(selected_node_ids)
    non_leader_replica_node_id_set = set(non_leader_replica_node_ids)
    grouped_rows: Dict[int, List[Dict[str, float | int | str]]] = defaultdict(list)
    for row in rows:
        node_id = int(row["NodeId"])
        if node_id not in selected_node_id_set and node_id not in non_leader_replica_node_id_set:
            continue
        grouped_rows[int(row["IntervalIndex"])].append(row)

    if not grouped_rows:
        raise ValueError("筛选后的节点集合没有对应区间数据，无法生成平均图。")

    averaged_rows: List[Dict[str, float | int]] = []
    for interval_index in sorted(grouped_rows):
        interval_rows = grouped_rows[interval_index]
        interval_duration = max(
            1,
            int(interval_rows[0]["IntervalEndTime"]) - int(interval_rows[0]["IntervalStartTime"]),
        )
        if protocol in ("ISS-HOTSTUFF", "OLGR-BFT"):
            owner_rows = [
                row for row in interval_rows if int(row["NodeId"]) in selected_node_id_set
            ]
            replica_rows = [
                row
                for row in interval_rows
                if int(row["NodeId"]) in non_leader_replica_node_id_set
            ]
            if not owner_rows or not replica_rows:
                raise ValueError(
                    "ISS/OLGR 时间构成需要同时包含 owner leader 与非主节点 replica 数据；"
                    "请使用修改 collector 后重新运行生成的 CSV。"
                )
            leader_build_block_time = mean(float(row["LeaderBuildBlockTime"]) for row in owner_rows)
            if protocol == "OLGR-BFT":
                measured_leader_id = next(iter(selected_node_id_set))
                if measured_leader_id == 1:
                    if any(row["FirstLeaderReplicaProcessProposalTime"] is None for row in replica_rows):
                        raise ValueError(
                            "当前 OLGR CSV 缺少 FirstLeaderReplicaProcessProposalTime；"
                            "无法恢复 leader 1 的副本处理时间。"
                        )
                    replica_process_proposal_time = mean(
                        float(row["FirstLeaderReplicaProcessProposalTime"]) for row in replica_rows
                    )
                elif measured_leader_id == 2:
                    if all(row["SecondLeaderReplicaProcessProposalTime"] is not None for row in replica_rows):
                        # 新 collector 直接按 proposer=2 记录，动态扩容到 P>2 时仍保持精确。
                        replica_process_proposal_time = mean(
                            float(row["SecondLeaderReplicaProcessProposalTime"])
                            for row in replica_rows
                        )
                    elif olgr_parallel_leader_count == 2:
                        # 兼容旧的固定 P=2 CSV：总量中只有 leader 1/2 两条 proposal 流，可安全做差。
                        if any(row["FirstLeaderReplicaProcessProposalTime"] is None for row in replica_rows):
                            raise ValueError("旧 OLGR CSV 缺少 leader 1 专属列，无法恢复 leader 2。")
                        leader_two_times = [
                            float(row["ReplicaProcessProposalTime"])
                            - float(row["FirstLeaderReplicaProcessProposalTime"])
                            for row in replica_rows
                        ]
                        if any(value < -1e-9 for value in leader_two_times):
                            raise ValueError("OLGR leader 2 proposal 处理差分出现负值，CSV 统计口径不一致。")
                        replica_process_proposal_time = mean(max(0.0, value) for value in leader_two_times)
                    else:
                        raise ValueError(
                            "动态/多 leader OLGR CSV 缺少 SecondLeaderReplicaProcessProposalTime；"
                            "请使用新 collector 重新运行实验。"
                        )
                else:
                    raise ValueError(
                        "当前 CSV 只提供 leader 1/2 专属处理列；更多 leader 需要 collector 增加对应专属列。"
                    )
            else:
                replica_process_proposal_time = mean(
                    float(row["ReplicaProcessProposalTime"]) for row in replica_rows
                )
            leader_build_qc_time = mean(float(row["LeaderBuildQcTime"]) for row in owner_rows)
            pbft_replica_process_vote_time = 0.0
            processing_time = (
                leader_build_block_time
                + replica_process_proposal_time
                + leader_build_qc_time
                + pbft_replica_process_vote_time
            )
            communication_time = mean(float(row["CommunicationTime"]) for row in owner_rows)
            dummy_consensus_time = mean(float(row["DummyConsensusTime"]) for row in owner_rows)
            dummy_consensus_count = mean(float(row["DummyConsensusCount"]) for row in owner_rows)
        elif protocol == "HOTSTUFF":
            # HotStuff 的 leader 会随 view 在所有节点之间轮转，不能把每个节点整行直接平均：
            # leader 构块、形成 QC 和 proposal 广播只发生在当轮 leader 上，若再除以 100，
            # 会把真正的 leader 角色累计时间错误稀释约 100 倍。
            #
            # 因此按“角色”组合：
            # - leader 专属阶段跨节点求和，得到该区间轮转 leader 角色的累计时间；
            # - proposal 处理对全部副本求平均。各节点使用同一公式，所以该平均值也代表
            #   非主节点副本的典型处理时间，不把 99 个副本时间相加。
            leader_build_block_time = sum(
                float(row["LeaderBuildBlockTime"]) for row in interval_rows
            )
            replica_process_proposal_time = mean(
                float(row["ReplicaProcessProposalTime"]) for row in interval_rows
            )
            leader_build_qc_time = sum(float(row["LeaderBuildQcTime"]) for row in interval_rows)
            processing_time = (
                leader_build_block_time
                + replica_process_proposal_time
                + leader_build_qc_time
            )
            communication_time = sum(float(row["CommunicationTime"]) for row in interval_rows)
            dummy_consensus_time = 0.0
            dummy_consensus_count = 0.0
        else:
            processing_time = mean(float(row["ProcessingTime"]) for row in interval_rows)
            communication_time = mean(float(row["CommunicationTime"]) for row in interval_rows)
            dummy_consensus_time = mean(float(row["DummyConsensusTime"]) for row in interval_rows)
            dummy_consensus_count = mean(float(row["DummyConsensusCount"]) for row in interval_rows)
        averaged_rows.append(
            {
                "IntervalIndex": interval_index,
                "IntervalStartTime": int(interval_rows[0]["IntervalStartTime"]),
                "IntervalEndTime": int(interval_rows[0]["IntervalEndTime"]),
                "ProcessingTime": processing_time,
                "CommunicationTime": communication_time,
                "ProcessingRatio": processing_time / interval_duration,
                "CommunicationRatio": communication_time / interval_duration,
                "DummyConsensusTime": dummy_consensus_time,
                "DummyConsensusCount": dummy_consensus_count,
                "DummyConsensusRatio": dummy_consensus_time / interval_duration,
                "NodeSampleCount": len(selected_node_id_set),
                "ReplicaSampleCount": len(non_leader_replica_node_id_set),
            }
        )
    return averaged_rows


def build_interval_labels(averaged_rows: List[Dict[str, float | int]]) -> List[str]:
    """把区间边界从微秒换成更直观的分钟标签。"""

    labels: List[str] = []
    for row in averaged_rows:
        start_minute = microseconds_to_minutes(float(row["IntervalStartTime"]))
        end_minute = microseconds_to_minutes(float(row["IntervalEndTime"]))
        labels.append(f"{start_minute:g}-{end_minute:g} min")
    return labels


def plot_breakdown(
    protocol: str,
    averaged_rows: List[Dict[str, float | int]],
    selected_node_ids: List[int],
    non_leader_replica_node_ids: List[int],
    output_path: Path,
    olgr_mode: str = "NORMAL",
) -> Path:
    """
    生成两层表达的时间构成图。

    子图 1：
    - 每个区间平均累计 ProcessingTime / CommunicationTime，单位秒；
    - ISS 的 DummyConsensusTime 作为第三个独立色块并列展示；整体处理与通信已排除 tail dummy。

    子图 2：
    - 每个区间依次堆叠 ProcessingRatio / CommunicationRatio / DummyConsensusRatio；
    - 再补一段 Uncounted = max(0, 1 - 前三者之和)；
    - 三类累计 span 仍可能因不同节点和残留发送事件并行而重叠；若超过 100%，保留真实柱高。

    这里故意不把 Uncounted 藏起来，因为用户已经明确要求“等待交易足够的时间不算”。
    既然不算，就应该在图上有一个明确剩余量，避免误以为所有区间时间都已经被完全解释完了。
    """

    output_path.parent.mkdir(parents=True, exist_ok=True)

    interval_labels = build_interval_labels(averaged_rows)
    x_positions = np.arange(len(averaged_rows))

    processing_seconds = [float(row["ProcessingTime"]) / 1_000_000.0 for row in averaged_rows]
    communication_seconds = [float(row["CommunicationTime"]) / 1_000_000.0 for row in averaged_rows]
    processing_ratios = [float(row["ProcessingRatio"]) for row in averaged_rows]
    communication_ratios = [float(row["CommunicationRatio"]) for row in averaged_rows]
    dummy_consensus_seconds = [
        float(row["DummyConsensusTime"]) / 1_000_000.0 for row in averaged_rows
    ]
    dummy_consensus_ratios = [float(row["DummyConsensusRatio"]) for row in averaged_rows]
    uncounted_ratios = [
        max(0.0, 1.0 - processing_ratio - communication_ratio - dummy_consensus_ratio)
        for processing_ratio, communication_ratio, dummy_consensus_ratio in zip(
            processing_ratios,
            communication_ratios,
            dummy_consensus_ratios,
        )
    ]

    figure, axes = plt.subplots(2, 1, figsize=(15, 10), constrained_layout=True)

    if protocol == "ISS-HOTSTUFF":
        upper_bar_width = 0.24
        processing_upper_positions = x_positions - upper_bar_width
        communication_upper_positions = x_positions
        dummy_upper_positions = x_positions + upper_bar_width
    else:
        upper_bar_width = 0.36
        processing_upper_positions = x_positions - upper_bar_width / 2.0
        communication_upper_positions = x_positions + upper_bar_width / 2.0
        dummy_upper_positions = x_positions

    axes[0].bar(
        processing_upper_positions,
        processing_seconds,
        width=upper_bar_width,
        color="#1f77b4",
        alpha=0.88,
        label="Non-dummy leader + avg replica processing time",
    )
    axes[0].bar(
        communication_upper_positions,
        communication_seconds,
        width=upper_bar_width,
        color="#ff7f0e",
        alpha=0.84,
        label="Non-dummy communication time",
    )
    if protocol == "ISS-HOTSTUFF":
        axes[0].bar(
            dummy_upper_positions,
            dummy_consensus_seconds,
            width=upper_bar_width,
            color="#d62728",
            edgecolor="#8c1717",
            hatch="//",
            alpha=0.80,
            label="Dummy consensus time (broadcast to QC)",
        )
    axes[0].set_title("Average accumulated consensus time per interval", fontsize=14)
    axes[0].set_ylabel("Seconds")
    axes[0].set_xticks(x_positions)
    axes[0].set_xticklabels(interval_labels, rotation=20, ha="right")
    axes[0].grid(True, axis="y", linestyle="--", alpha=0.35)
    axes[0].legend(loc="upper left")

    composition_positions = x_positions
    composition_width = 0.62
    axes[1].bar(
        composition_positions,
        processing_ratios,
        width=composition_width,
        color="#1f77b4",
        alpha=0.88,
        label="Non-dummy leader + avg replica processing ratio",
    )
    axes[1].bar(
        composition_positions,
        communication_ratios,
        width=composition_width,
        bottom=processing_ratios,
        color="#ff7f0e",
        alpha=0.84,
        label="Non-dummy communication ratio",
    )
    if protocol == "ISS-HOTSTUFF":
        axes[1].bar(
            composition_positions,
            dummy_consensus_ratios,
            width=composition_width,
            bottom=np.array(processing_ratios) + np.array(communication_ratios),
            color="#d62728",
            edgecolor="#8c1717",
            hatch="//",
            alpha=0.80,
            label="Dummy consensus ratio",
        )
    axes[1].bar(
        composition_positions,
        uncounted_ratios,
        width=composition_width,
        bottom=(
            np.array(processing_ratios)
            + np.array(communication_ratios)
            + np.array(dummy_consensus_ratios)
        ),
        color="#c7c7c7",
        alpha=0.92,
        label="Uncounted",
    )
    axes[1].set_title("Average ratio within interval duration", fontsize=14)
    axes[1].set_ylabel("Ratio of interval duration")
    axes[1].set_xlabel("Simulation interval")
    stacked_tops = (
        np.array(processing_ratios)
        + np.array(communication_ratios)
        + np.array(dummy_consensus_ratios)
        + np.array(uncounted_ratios)
    )
    visible_max = max(
        1.0,
        float(np.max(stacked_tops)) if len(stacked_tops) else 1.0,
    )
    axes[1].set_ylim(0.0, visible_max * 1.08)
    axes[1].axhline(1.0, color="#555555", linestyle=":", linewidth=1.0, alpha=0.7)
    axes[1].set_xticks(x_positions)
    axes[1].set_xticklabels(interval_labels, rotation=20, ha="right")
    axes[1].grid(True, axis="y", linestyle="--", alpha=0.35)
    axes[1].legend(loc="upper left")

    if protocol in ("ISS-HOTSTUFF", "OLGR-BFT"):
        if protocol == "OLGR-BFT":
            if olgr_mode == "TS" and selected_node_ids[0] == 1:
                measured_leader = "TS Segment 0 / leader 1"
            elif olgr_mode == "TS":
                measured_leader = (
                    f"Normal Segment {selected_node_ids[0] - 1} / leader {selected_node_ids[0]}"
                )
            else:
                measured_leader = f"Segment {selected_node_ids[0] - 1} / leader {selected_node_ids[0]}"
            title_suffix = (
                f"{measured_leader}; "
                f"its proposal processing averaged across {len(non_leader_replica_node_ids)} replicas; "
                "Global Year QC barrier"
            )
        else:
            title_suffix = (
                f"owner leaders {selected_node_ids[0]}-{selected_node_ids[-1]}; "
                f"avg proposal processing across {len(non_leader_replica_node_ids)} non-leader replicas"
            )
    elif protocol == "HOTSTUFF":
        title_suffix = (
            f"rotating leader role across {len(selected_node_ids)} nodes; "
            "avg replica proposal processing"
        )
    else:
        title_suffix = f"Avg across {len(selected_node_ids)} nodes"
    # owner/replica/barrier 说明较长，单行标题在高 DPI 输出中会被左右裁切；
    # 拆成两行既保留完整统计口径，也让最终 PNG 在常见屏幕宽度下可读。
    display_protocol = f"{protocol} {olgr_mode}" if protocol == "OLGR-BFT" else protocol
    figure.suptitle(
        f"{display_protocol} Consensus Time Breakdown Over Time\n({title_suffix})",
        fontsize=14,
    )

    figure.savefig(output_path, dpi=160)
    plt.close(figure)
    return output_path


def print_summary(
    csv_path: Path,
    output_path: Path,
    protocol: str,
    selected_node_ids: List[int],
    non_leader_replica_node_ids: List[int],
    averaged_rows: List[Dict[str, float | int]],
    olgr_mode: str = "NORMAL",
) -> None:
    """在控制台打印简要摘要，便于不打开图也能快速核对结果。"""

    print(f"输入 CSV: {csv_path.resolve()}")
    print(f"配置文件: {CONFIG_PATH}")
    print(f"输出图片: {output_path.resolve()}")
    print(f"协议标签: {protocol}")
    if protocol in ("ISS-HOTSTUFF", "OLGR-BFT"):
        if protocol == "OLGR-BFT":
            print(f"OLGR 模式: {olgr_mode}")
            if olgr_mode == "TS" and selected_node_ids[0] == 1:
                measured_segment = "TS Segment 0"
            elif olgr_mode == "TS":
                measured_segment = f"Normal Segment {selected_node_ids[0] - 1}"
            else:
                measured_segment = f"Segment {selected_node_ids[0] - 1}"
            print(f"测量对象: {measured_segment} / owner leader {selected_node_ids[0]}")
            print(f"只处理该 leader proposal 的副本平均节点数: {len(non_leader_replica_node_ids)}")
        else:
            print(f"owner leader 节点: {selected_node_ids}")
            print(f"proposal 处理平均的非主节点副本数: {len(non_leader_replica_node_ids)}")
    elif protocol == "HOTSTUFF":
        print(f"轮转 leader / replica 节点数: {len(selected_node_ids)}")
    else:
        print(f"参与平均的节点: {selected_node_ids}")
    print(f"区间数量: {len(averaged_rows)}")
    print()
    print(
        f"{'Interval':<12}"
        f"{'Proc(s)':>12}"
        f"{'Comm(s)':>12}"
        f"{'ProcRatio':>12}"
        f"{'CommRatio':>12}"
        f"{'DummyRatio':>12}"
        f"{'DummyCnt':>10}"
        f"{'Uncounted':>12}"
    )
    for row in averaged_rows:
        processing_ratio = float(row["ProcessingRatio"])
        communication_ratio = float(row["CommunicationRatio"])
        dummy_consensus_ratio = float(row["DummyConsensusRatio"])
        uncounted_ratio = max(
            0.0,
            1.0 - processing_ratio - communication_ratio - dummy_consensus_ratio,
        )
        start_minute = microseconds_to_minutes(float(row["IntervalStartTime"]))
        end_minute = microseconds_to_minutes(float(row["IntervalEndTime"]))
        print(
            f"{start_minute:g}-{end_minute:g} min".ljust(12)
            + f"{float(row['ProcessingTime']) / 1_000_000.0:>12.3f}"
            + f"{float(row['CommunicationTime']) / 1_000_000.0:>12.3f}"
            + f"{processing_ratio:>12.4f}"
            + f"{communication_ratio:>12.4f}"
            + f"{float(row['DummyConsensusRatio']):>12.4f}"
            + f"{float(row['DummyConsensusCount']):>10.1f}"
            + f"{uncounted_ratio:>12.4f}"
        )


def main() -> None:
    """脚本入口。"""

    arguments = parse_arguments()
    csv_path = Path(arguments.csv_path).resolve() if arguments.csv_path else find_latest_breakdown_csv()
    if not csv_path.exists():
        raise FileNotFoundError(f"找不到指定的 CSV 文件: {csv_path}")

    config = resolve_required_constants(CONFIG_PATH, REQUIRED_CONSTANTS)
    rows = load_breakdown_rows(csv_path)
    protocol = resolve_protocol(rows)
    olgr_mode = resolve_runtime_olgr_mode(csv_path) if protocol == "OLGR-BFT" else "NORMAL"
    # ISS 和 OLGR 的 P 都可由 JVM 属性覆盖。可视化必须读取本轮 static 快照，不能把
    # SimulationConfiguration.java 中的源码默认值误当成正式实验的实际 owner 数。
    fallback_parallel_leaders = 4 if protocol == "OLGR-BFT" else int(
        config["ISS_PARALLEL_LEADER_COUNT"]
    )
    parallel_leader_count = resolve_runtime_parallel_leader_count(
        csv_path,
        protocol,
        fallback_parallel_leaders,
    )
    # 用户确认的 OLGR 默认口径：TS 测 leader 2，其它 OLGR 模式测 leader 1。
    # 非 OLGR 协议继续沿用各自既有的 owner/角色聚合规则。
    # CLI 显式参数优先，便于诊断旧实验或手工选择 leader 1 对照。
    olgr_leader_id = arguments.olgr_leader_id
    if olgr_leader_id is None:
        olgr_leader_id = 2 if protocol == "OLGR-BFT" and olgr_mode == "TS" else 1
    selected_node_ids = select_node_ids(
        protocol,
        rows,
        parallel_leader_count,
        olgr_leader_id,
    )
    non_leader_replica_node_ids = select_non_leader_replica_node_ids(
        protocol,
        rows,
        selected_node_ids,
    )
    averaged_rows = average_rows_by_interval(
        rows,
        selected_node_ids,
        non_leader_replica_node_ids,
        protocol,
        parallel_leader_count,
    )
    output_path = plot_breakdown(
        protocol,
        averaged_rows,
        selected_node_ids,
        non_leader_replica_node_ids,
        Path(arguments.output),
        olgr_mode,
    )
    print_summary(
        csv_path,
        output_path,
        protocol,
        selected_node_ids,
        non_leader_replica_node_ids,
        averaged_rows,
        olgr_mode,
    )


if __name__ == "__main__":
    main()
