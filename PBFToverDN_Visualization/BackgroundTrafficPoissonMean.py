#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
可视化当前 TSNBlock 背景流量泊松流均值 lambda(t) 的时间分布。

设计目标：
1. 必须能从仓库根目录直接运行，不要求先 cd 到 PBFToverDN_Visualization。
2. 不改动 Java 仿真器逻辑，只读取 SimulationConfiguration.java 当前生效的配置。
3. 复现 Java 中 PoissonTrafficProfile.lambdaAt(...) 使用的“均匀基础流量 + 单高斯峰值”模型。
4. 默认保存 PNG 图片，不依赖 TkAgg 弹窗，便于在 Windows cmd / PowerShell 中直接执行。
"""

from __future__ import annotations

import math
from typing import Dict, List

import matplotlib

# 使用无界面的 Agg 后端，这样脚本可以在没有 GUI 的终端环境下直接生成图片。
matplotlib.use("Agg")

import matplotlib.pyplot as plt
from simulation_config_utils import (
    CONFIG_PATH,
    SCRIPT_DIR,
    build_time_points,
    microseconds_to_minutes,
    resolve_required_constants,
    simulation_second_microseconds,
)


OUTPUT_DIR = SCRIPT_DIR / "output"
OUTPUT_PATH = OUTPUT_DIR / "BackgroundTrafficPoissonMean.png"

# 本图只关心这些背景流量配置常量。
REQUIRED_CONSTANTS = [
    "TIMECONSTANT",
    "BACKGROUND_TRAFFIC_START_TIME",
    "BACKGROUND_TRAFFIC_STABLE_TIME",
    "BACKGROUND_TRAFFIC_PEAK_TIME",
    "BACKGROUND_TRAFFIC_RETURN_TIME",
    "BACKGROUND_TRAFFIC_END_TIME",
    "BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW",
    "BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW",
    "BACKGROUND_TRAFFIC_GAUSSIAN_SIGMA_TIME",
    "BACKGROUND_TRAFFIC_FLOW_COUNT",
    "NUM_OF_NODES",
]


def lambda_at(time_microseconds: int, config: Dict[str, float]) -> float:
    """
    复现 Java 版 PoissonTrafficProfile.lambdaAt(time, 1.0)。

    Java 逻辑：
        positiveTime = max(0, time)
        gaussian = exp(-0.5 * ((time - peakTime) / sigma)^2)
        lambda = base + peak * gaussian
    """

    positive_time = max(0, int(time_microseconds))
    distance_to_peak = positive_time - float(config["BACKGROUND_TRAFFIC_PEAK_TIME"])
    sigma = max(1.0, float(config["BACKGROUND_TRAFFIC_GAUSSIAN_SIGMA_TIME"]))
    gaussian = math.exp(-0.5 * ((distance_to_peak / sigma) ** 2))
    return float(config["BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW"]) + (
        float(config["BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW"]) * gaussian
    )
def annotate_reference_lines(axis, reference_points: List[tuple[str, float]]):
    """
    给图上增加关键时间参考线。

    使用轴坐标注释，而不是写死 y 值，能避免不同数据范围时标注位置跑偏。
    """

    for label, minute_value in reference_points:
        axis.axvline(minute_value, color="gray", linestyle="--", linewidth=1.0, alpha=0.8)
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


def plot_background_traffic_mean(config: Dict[str, float]) -> Path:
    """绘制单流与总流量的泊松均值时间分布图，并保存 PNG。"""

    start_time = int(config["BACKGROUND_TRAFFIC_START_TIME"])
    end_time = int(config["BACKGROUND_TRAFFIC_END_TIME"])
    flow_count = int(config["BACKGROUND_TRAFFIC_FLOW_COUNT"])
    simulation_second = simulation_second_microseconds(config)

    time_points = build_time_points(start_time, end_time, simulation_second)
    x_minutes = [microseconds_to_minutes(time_point) for time_point in time_points]
    # single_flow_lambda 表示“单条背景流”的泊松到达均值 lambda(t)。
    # 也就是说，如果只观察 1 条 source->destination 的独立背景流，
    # 在每个仿真秒里它平均会产生多少个请求，就由这条曲线给出。
    single_flow_lambda = [lambda_at(time_point, config) for time_point in time_points]
    # total_flow_lambda 表示“所有背景流叠加后的总期望到达率”。
    # 当前实现里所有背景流共用同一条时间强度曲线，只是彼此独立采样，
    # 因此总均值 = 单流均值 * 流数量。
    #
    # 这也解释了为什么上下两张图“看起来一样”：
    # 它们的时间走势完全相同，区别只在纵轴尺度。
    # 上图是单流的均值，下图是把上图整体乘以 flow_count 后的结果，
    # 所以下图只是更高，但峰值位置、上升/回落形状都不会变化。
    total_flow_lambda = [flow_count * value for value in single_flow_lambda]

    peak_single_flow = max(single_flow_lambda)
    peak_total_flow = max(total_flow_lambda)

    stable_minute = microseconds_to_minutes(float(config["BACKGROUND_TRAFFIC_STABLE_TIME"]))
    peak_minute = microseconds_to_minutes(float(config["BACKGROUND_TRAFFIC_PEAK_TIME"]))
    return_minute = microseconds_to_minutes(float(config["BACKGROUND_TRAFFIC_RETURN_TIME"]))
    end_minute = microseconds_to_minutes(float(config["BACKGROUND_TRAFFIC_END_TIME"]))

    figure, axes = plt.subplots(2, 1, figsize=(12, 9), sharex=True, constrained_layout=True)
    reference_points = [
        ("Stable ~10 min", stable_minute),
        ("Peak 30 min", peak_minute),
        ("Return ~50 min", return_minute),
        ("End 60 min", end_minute),
    ]

    axes[0].plot(x_minutes, single_flow_lambda, color="#1f77b4", linewidth=2.2)
    # 上图：每条背景流自己的泊松均值曲线。
    axes[0].set_title("Background Traffic Mean Arrival Rate per Flow (Single Flow)", fontsize=14)
    axes[0].set_ylabel("requests / simulated second")
    axes[0].grid(True, linestyle="--", alpha=0.35)
    annotate_reference_lines(axes[0], reference_points)

    axes[1].plot(x_minutes, total_flow_lambda, color="#d62728", linewidth=2.2)
    # 下图：把所有背景流的期望到达率加总后的结果。
    # 因为这里是“单流均值 * 固定流数量”，所以形状会与上图完全一致，只是纵轴数值被放大。
    axes[1].set_title(
        "Expected Aggregate Arrival Rate of All Background Flows (= per-flow rate * flow count)",
        fontsize=14,
    )
    axes[1].set_xlabel("Simulation Time (minutes)")
    axes[1].set_ylabel("requests / simulated second")
    axes[1].grid(True, linestyle="--", alpha=0.35)
    annotate_reference_lines(axes[1], reference_points)

    figure.suptitle("TSNBlock Background Traffic Poisson Mean Over Time", fontsize=16)

    OUTPUT_DIR.mkdir(parents=True, exist_ok=True)
    figure.savefig(OUTPUT_PATH, dpi=160)
    plt.close(figure)

    print("已生成背景流量泊松均值时间分布图。")
    print(f"配置文件: {CONFIG_PATH}")
    print(f"输出图片: {OUTPUT_PATH.resolve()}")
    print(f"TIMECONSTANT = {int(config['TIMECONSTANT'])}")
    print(f"NUM_OF_NODES = {int(config['NUM_OF_NODES'])}")
    print(f"BACKGROUND_TRAFFIC_FLOW_COUNT = {flow_count}")
    print(f"BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW = {float(config['BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW']):.6f}")
    print(
        "BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW = "
        f"{float(config['BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW']):.6f}"
    )
    print(f"单条背景流峰值均值 = {peak_single_flow:.6f} requests / simulated second")
    print(f"总背景流峰值均值 = {peak_total_flow:.6f} requests / simulated second")

    return OUTPUT_PATH


def main():
    """脚本入口。"""

    if not CONFIG_PATH.exists():
        raise FileNotFoundError(f"Cannot find SimulationConfiguration.java: {CONFIG_PATH}")

    config = resolve_required_constants(CONFIG_PATH, REQUIRED_CONSTANTS)
    plot_background_traffic_mean(config)


if __name__ == "__main__":
    main()
