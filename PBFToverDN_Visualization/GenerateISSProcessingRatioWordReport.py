#!/usr/bin/env python3
"""根据正式实验汇总 CSV 和两张 PNG 生成中文 Word 技术报告。"""

from __future__ import annotations

import csv
import json
import shutil
import statistics
from pathlib import Path

from docx import Document
from docx.enum.section import WD_ORIENT, WD_SECTION
from docx.enum.table import WD_CELL_VERTICAL_ALIGNMENT, WD_TABLE_ALIGNMENT
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.shared import Cm, Pt, RGBColor


REPO_ROOT = Path(__file__).resolve().parents[1]
STUDY_ROOT = Path(__file__).resolve().parent / "output" / "ISSProcessingRatioStudy"
SUMMARY_PATH = STUDY_ROOT / "ISSProcessingRatioStudySummary.csv"
ROOT_CAUSE_IMAGE = STUDY_ROOT / "ISSProcessingRatioRootCause.png"
STAGE_IMAGE = STUDY_ROOT / "ISSProcessingStageDecomposition.png"
OUTPUT_PATH = STUDY_ROOT / "HotStuff_ISSHotStuff_ProcessingRatio_Diagnosis_Report.docx"
CHINESE_OUTPUT_PATH = STUDY_ROOT / "HotStuff与ISSHotStuff高峰期ProcessingRatio根因诊断报告.docx"


def load_summary() -> list[dict[str, str]]:
    with SUMMARY_PATH.open(encoding="utf-8-sig", newline="") as csv_file:
        return list(csv.DictReader(csv_file))


def labels_in_order(rows: list[dict[str, str]]) -> list[str]:
    labels: list[str] = []
    for row in rows:
        if row["Label"] not in labels:
            labels.append(row["Label"])
    return labels


def peak_mean(rows: list[dict[str, str]], label: str, metric: str) -> float:
    values = [
        float(row[f"{metric}Mean"])
        for row in rows
        if row["Label"] == label and int(row["IntervalIndex"]) in (4, 5)
    ]
    return statistics.fmean(values) if values else 0.0


def wall_clock_values(label: str) -> list[float]:
    values: list[float] = []
    for meta_path in (STUDY_ROOT / "runs" / label).glob("seed-*/run_meta.json"):
        metadata = json.loads(meta_path.read_text(encoding="utf-8"))
        values.append(float(metadata["wallClockSeconds"]))
    return values


def set_font(run, size: float = 10.5, bold: bool = False, color: str | None = None) -> None:
    run.font.name = "Microsoft YaHei"
    run._element.get_or_add_rPr().rFonts.set(qn("w:eastAsia"), "Microsoft YaHei")
    run.font.size = Pt(size)
    run.bold = bold
    if color:
        run.font.color.rgb = RGBColor.from_string(color)


def shade_cell(cell, fill: str) -> None:
    properties = cell._tc.get_or_add_tcPr()
    shading = properties.find(qn("w:shd"))
    if shading is None:
        shading = OxmlElement("w:shd")
        properties.append(shading)
    shading.set(qn("w:fill"), fill)


def style_table(table, font_size: float = 8.8) -> None:
    table.alignment = WD_TABLE_ALIGNMENT.CENTER
    table.style = "Table Grid"
    header_properties = table.rows[0]._tr.get_or_add_trPr()
    repeat_header = OxmlElement("w:tblHeader")
    repeat_header.set(qn("w:val"), "true")
    header_properties.append(repeat_header)
    for row_index, row in enumerate(table.rows):
        for cell in row.cells:
            cell.vertical_alignment = WD_CELL_VERTICAL_ALIGNMENT.CENTER
            if row_index == 0:
                shade_cell(cell, "1F4E78")
            elif row_index % 2 == 0:
                shade_cell(cell, "DCE6F1")
            for paragraph in cell.paragraphs:
                paragraph.alignment = WD_ALIGN_PARAGRAPH.CENTER
                for run in paragraph.runs:
                    set_font(
                        run,
                        size=font_size,
                        bold=row_index == 0,
                        color="FFFFFF" if row_index == 0 else None,
                    )


def add_body(document: Document, text: str, *, indent: bool = True, bold: bool = False) -> None:
    paragraph = document.add_paragraph()
    paragraph.paragraph_format.line_spacing = 1.35
    paragraph.paragraph_format.space_after = Pt(5)
    if indent:
        paragraph.paragraph_format.first_line_indent = Cm(0.74)
    set_font(paragraph.add_run(text), bold=bold)


def add_bullet(document: Document, text: str) -> None:
    paragraph = document.add_paragraph(style="List Bullet")
    paragraph.paragraph_format.line_spacing = 1.25
    paragraph.paragraph_format.space_after = Pt(3)
    set_font(paragraph.add_run(text))


def add_callout(document: Document, title: str, text: str, fill: str = "EAF2F8") -> None:
    table = document.add_table(rows=1, cols=1)
    table.alignment = WD_TABLE_ALIGNMENT.CENTER
    cell = table.cell(0, 0)
    shade_cell(cell, fill)
    title_run = cell.paragraphs[0].add_run(title)
    set_font(title_run, size=11, bold=True, color="1F4E78")
    paragraph = cell.add_paragraph()
    paragraph.paragraph_format.line_spacing = 1.3
    set_font(paragraph.add_run(text))
    document.add_paragraph()


def add_caption(document: Document, text: str) -> None:
    paragraph = document.add_paragraph()
    paragraph.alignment = WD_ALIGN_PARAGRAPH.CENTER
    paragraph.paragraph_format.space_after = Pt(8)
    set_font(paragraph.add_run(text), size=9, bold=True, color="595959")


def add_page_number(paragraph) -> None:
    paragraph.add_run("第 ")
    run = paragraph.add_run()
    start = OxmlElement("w:fldChar")
    start.set(qn("w:fldCharType"), "begin")
    instruction = OxmlElement("w:instrText")
    instruction.set(qn("xml:space"), "preserve")
    instruction.text = " PAGE "
    end = OxmlElement("w:fldChar")
    end.set(qn("w:fldCharType"), "end")
    run._r.extend([start, instruction, end])
    paragraph.add_run(" 页")


def configure_document(document: Document) -> None:
    section = document.sections[0]
    section.page_width = Cm(21)
    section.page_height = Cm(29.7)
    section.top_margin = Cm(2.0)
    section.bottom_margin = Cm(1.8)
    section.left_margin = Cm(2.2)
    section.right_margin = Cm(2.2)

    normal = document.styles["Normal"]
    normal.font.name = "Microsoft YaHei"
    normal._element.get_or_add_rPr().rFonts.set(qn("w:eastAsia"), "Microsoft YaHei")
    normal.font.size = Pt(10.5)
    for name, size, color in (
        ("Title", 25, "17365D"),
        ("Heading 1", 16, "1F4E78"),
        ("Heading 2", 13, "2F75B5"),
        ("Heading 3", 11, "5B9BD5"),
    ):
        style = document.styles[name]
        style.font.name = "Microsoft YaHei"
        style._element.get_or_add_rPr().rFonts.set(qn("w:eastAsia"), "Microsoft YaHei")
        style.font.size = Pt(size)
        style.font.bold = True
        style.font.color.rgb = RGBColor.from_string(color)

    footer = section.footer.paragraphs[0]
    footer.alignment = WD_ALIGN_PARAGRAPH.RIGHT
    set_font(footer.add_run("OBFTBlock ProcessingRatio 根因诊断 | "), size=8, color="7F7F7F")
    add_page_number(footer)


def add_cover(document: Document) -> None:
    title = document.add_paragraph()
    title.alignment = WD_ALIGN_PARAGRAPH.CENTER
    title.paragraph_format.space_before = Pt(80)
    set_font(
        title.add_run("HotStuff 与 ISSHotStuff\n高峰期 ProcessingRatio 根因诊断报告"),
        size=25,
        bold=True,
        color="17365D",
    )
    subtitle = document.add_paragraph()
    subtitle.alignment = WD_ALIGN_PARAGRAPH.CENTER
    subtitle.paragraph_format.space_before = Pt(18)
    set_font(
        subtitle.add_run("6 组配置 × 3 个随机种子，100 节点、3 分钟高压仿真实验"),
        size=13,
        color="2F75B5",
    )
    metadata = document.add_paragraph()
    metadata.alignment = WD_ALIGN_PARAGRAPH.CENTER
    metadata.paragraph_format.space_before = Pt(90)
    for line in (
        "项目：OBFTBlock / TSNBlock Simulator",
        "实验：ExperimentB，交易强度为 ExperimentA 基线的 100 倍",
        "网络：单路径 TCP，关闭 CWND/RWND 节流，保留物理带宽与队列",
        "报告日期：2026-07-12",
    ):
        set_font(metadata.add_run(line + "\n"), size=11, color="595959")
    add_callout(
        document,
        "一句话结论",
        "ISSHotStuff 在 P=1、S=1 时，高峰真实块接近 1024 笔上限，每个真实块还固定支付 3 轮 tail dummy。"
        "commit 虽不阻塞同一 segment 内下一 view，但 S=1 没有下一真实 slot，下一 epoch 必须等待本地连续提交，"
        "因此未计入 ProcessingRatio 的 commit 执行延长了 epoch 周期，使单位时间处理任务数下降。",
        fill="FFF2CC",
    )
    document.add_page_break()


def add_peak_table(document: Document, rows: list[dict[str, str]], labels: list[str]) -> None:
    table = document.add_table(rows=1, cols=8)
    for index, value in enumerate(
        ["配置", "ProcessingRatio", "Real QC/s", "Tx/block", "满块率", "提交 TPS", "平均 backlog", "dummy/real"]
    ):
        table.rows[0].cells[index].text = value
    for label in labels:
        values = [
            label,
            f"{peak_mean(rows, label, 'ProcessingRatio'):.2%}",
            f"{peak_mean(rows, label, 'RealQcRate'):.2f}",
            f"{peak_mean(rows, label, 'AverageRealBlockTransactionCount'):.1f}",
            f"{peak_mean(rows, label, 'FullRealBlockRatio'):.2%}",
            f"{peak_mean(rows, label, 'CommittedTps'):.1f}",
            f"{peak_mean(rows, label, 'AveragePendingTransactionCount'):.1f}",
            "—" if label == "HS" else f"{peak_mean(rows, label, 'DummyPerRealProposalRatio'):.3f}",
        ]
        cells = table.add_row().cells
        for index, value in enumerate(values):
            cells[index].text = value
    style_table(table, font_size=8.2)
    add_caption(document, "表 1  1.2–1.8 分钟峰值窗口三次重复均值")


def add_figures(document: Document) -> None:
    section = document.add_section(WD_SECTION.NEW_PAGE)
    section.orientation = WD_ORIENT.LANDSCAPE
    section.page_width = Cm(29.7)
    section.page_height = Cm(21)
    section.top_margin = Cm(1.1)
    section.bottom_margin = Cm(1.1)
    section.left_margin = Cm(1.2)
    section.right_margin = Cm(1.2)
    paragraph = document.add_paragraph()
    paragraph.alignment = WD_ALIGN_PARAGRAPH.CENTER
    paragraph.add_run().add_picture(str(ROOT_CAUSE_IMAGE), width=Cm(26.8))
    add_caption(document, "图 1  HotStuff 与 ISSHotStuff ProcessingRatio 根因综合图")
    paragraph = document.add_paragraph()
    paragraph.alignment = WD_ALIGN_PARAGRAPH.CENTER
    paragraph.add_run().add_picture(str(STAGE_IMAGE), width=Cm(26.8))
    add_caption(document, "图 2  处理阶段分解与 ISS 等待跨度")
    portrait = document.add_section(WD_SECTION.NEW_PAGE)
    portrait.orientation = WD_ORIENT.PORTRAIT
    portrait.page_width = Cm(21)
    portrait.page_height = Cm(29.7)
    portrait.top_margin = Cm(2.0)
    portrait.bottom_margin = Cm(1.8)
    portrait.left_margin = Cm(2.2)
    portrait.right_margin = Cm(2.2)


def build_report() -> Path:
    rows = load_summary()
    labels = labels_in_order(rows)
    walls = {label: statistics.fmean(wall_clock_values(label)) for label in labels}
    document = Document()
    configure_document(document)
    add_cover(document)

    document.add_heading("1. 执行摘要", level=1)
    add_body(
        document,
        "研究已经完成 18 轮正式运行，全部达到 STOP_BY_TIME_180000000。结果确认：ISS-P1-S1 的处理公式没有失效，"
        "而是高峰大块、每真实块 3 个 dummy 和 epoch 连续提交门槛共同拉长了 segment/epoch 周期。"
        "单位时间处理任务数量下降得比单任务 O(n) 成本增长更快，所以 ProcessingRatio 反而下降。",
    )
    add_callout(
        document,
        "推荐候选：ISS P=1、S=10",
        "P1/S10 将 RealQC 从 2.01/s 提升到 69.15/s，提交 TPS 提升到 2519.1，平均 backlog 从 11625.7 降到 676.2，"
        "tailQC→contiguous commit 累计占比从 58.09% 降到 5.67%。",
    )

    document.add_heading("2. 问题与实验设计", level=1)
    add_body(
        document,
        "需要解释的现象是：HotStuff 在 1.2–1.8 分钟交易高峰时 ProcessingRatio 上升到约 70%，"
        "而当前 ISS-P1-S1 从低负载约 47% 降到约 34%。",
    )
    for item in (
        "100 个共识节点，ExperimentB 运行 3 分钟，交易强度为 ExperimentA 基线的 100 倍。",
        "背景流关闭，500ms 交易聚合广播开启。",
        "单路径 TCP，关闭 CWND/RWND 发送窗口约束，保留 1Gbps 发送带宽、网络传播和设备队列。",
        "配置矩阵：HS、ISS-P1-S1、ISS-P1-S4、ISS-P1-S10、ISS-P4-S1、ISS-P4-S10。",
        "每个组合使用 20260706、20260713、20260720 三个种子，并计算 Student-t 95% CI。",
    ):
        add_bullet(document, item)

    document.add_heading("3. 处理时间模型与统计口径", level=1)
    formula = document.add_table(rows=1, cols=3)
    for index, value in enumerate(["阶段", "公式（μs）", "复杂度"]):
        formula.rows[0].cells[index].text = value
    for values in (
        ("leader 构造区块", "1000 + 100n", "O(n)"),
        ("replica 处理 proposal", "600 + 60n", "O(n)+O(1)"),
        ("leader 聚合 QC", "200 + 20q", "O(q)"),
        ("replica commit/执行", "n=0 时 0；否则 2000 + 300n", "O(n)"),
    ):
        cells = formula.add_row().cells
        for index, value in enumerate(values):
            cells[index].text = value
    style_table(formula)
    add_caption(document, "表 1  当前本地处理时延模型")
    add_body(
        document,
        "ProcessingRatio 排除 commit，只包含构块、proposal 处理和 QC 聚合。诊断分解严格满足："
        "ProcessingTime = FixedProcessingTime + PerTransactionProcessingTime + PerVoteProcessingTime。"
        "跨区间任务按真实 overlap 分摊。",
    )
    add_body(
        document,
        "HotStuff leader 随 view 轮转，因此构块/QC 跨节点求和、replica proposal 处理跨节点平均；"
        "ISS 构块/QC 对 owner leader 平均，proposal 处理对非 owner replica 平均。",
    )

    document.add_heading("4. 峰值结果", level=1)
    add_peak_table(document, rows, labels)

    document.add_heading("5. 根因分析", level=1)
    document.add_heading("5.1 大块与 RealQC 频率塌缩", level=2)
    add_body(
        document,
        f"ISS-P1-S1 峰值真实块平均 {peak_mean(rows, 'ISS-P1-S1', 'AverageRealBlockTransactionCount'):.1f} 笔，"
        f"满块率 {peak_mean(rows, 'ISS-P1-S1', 'FullRealBlockRatio'):.2%}，但 RealQC 仅 "
        f"{peak_mean(rows, 'ISS-P1-S1', 'RealQcRate'):.2f}/s。单任务成本变大，但单位时间任务数量下降更快。",
    )
    document.add_heading("5.2 tail dummy 无法摊薄", level=2)
    add_body(
        document,
        f"S=1 的 dummy/real 为 {peak_mean(rows, 'ISS-P1-S1', 'DummyPerRealProposalRatio'):.3f}，基本等于 3；"
        f"S=10 后降为 {peak_mean(rows, 'ISS-P1-S10', 'DummyPerRealProposalRatio'):.3f}，接近理论值 3/10。"
        "高峰 S=1 的 dummy 端到端占比反而下降，不是 dummy 变快，而是单位时间完成的 segment 和 dummy 数量塌缩。",
    )
    document.add_heading("5.3 commit 在 epoch 边界形成间接阻塞", level=2)
    add_callout(
        document,
        "关键语义",
        "commit 不阻塞同一 segment 内下一 view；但 S=1 没有后续真实 slot，下一 epoch 又必须等待前一 epoch 本地连续提交。"
        "因此 commit 延迟虽然不计入 ProcessingRatio，却会降低下一 epoch 的启动频率。",
        fill="FCE4D6",
    )
    add_body(
        document,
        f"P1/S1 峰值 tailQC→contiguous commit 累计占比为 "
        f"{peak_mean(rows, 'ISS-P1-S1', 'TailQcToContiguousCommitRatio'):.2%}，epoch gate 等待约为 "
        f"{peak_mean(rows, 'ISS-P1-S1', 'EpochGateWaitRatio'):.2%}。这说明主要不是等待交易开闸，而是等待本地执行和连续提交。",
    )
    add_body(
        document,
        "按 n≈973、q=67 粗略代入：构块约 98.3ms，单副本 proposal 处理约 59.0ms，QC 聚合约 1.54ms，"
        "commit 执行约 293.9ms。commit 是最大单项，但被排除在 ProcessingRatio 外，因此形成隐藏瓶颈。",
    )

    document.add_heading("6. 可视化结果", level=1)
    add_body(
        document,
        "综合图展示 ProcessingRatio、RealQC、块交易数、dummy 摊薄、提交吞吐和 backlog；"
        "阶段图展示 fixed/per-tx 分解、真实块与 dummy 处理、broadcast→quorum 和 epoch gate。",
        indent=False,
    )
    add_figures(document)

    document.add_heading("7. 方案比较与建议", level=1)
    recommendation = document.add_table(rows=1, cols=5)
    for index, value in enumerate(["候选", "峰值 TPS", "ProcessingRatio", "平均墙钟", "评价"]):
        recommendation.rows[0].cells[index].text = value
    comments = {
        "ISS-P1-S4": "吞吐恢复，dummy 摊薄有限",
        "ISS-P1-S10": "推荐：吞吐完整、backlog 低、单 owner、墙钟适中",
        "ISS-P4-S1": "吞吐完整，但固定工作和墙钟显著增加",
        "ISS-P4-S10": "RealQC 最高，但没有额外提交吞吐，墙钟最高",
    }
    for label in comments:
        values = [
            label,
            f"{peak_mean(rows, label, 'CommittedTps'):.1f}",
            f"{peak_mean(rows, label, 'ProcessingRatio'):.2%}",
            f"{walls[label]:.2f}s",
            comments[label],
        ]
        cells = recommendation.add_row().cells
        for index, value in enumerate(values):
            cells[index].text = value
    style_table(recommendation, font_size=8.4)
    add_caption(document, "表 2  ISS 候选配置权衡")
    add_callout(
        document,
        "推荐顺序",
        "第一候选 P=1、S=10；第二候选 P=1、S=4。只有在明确需要更高并行 RealQC，且能接受更高事件规模和墙钟成本时，才考虑 P=4。",
    )
    add_body(
        document,
        "本轮遵守只诊断、不修改默认协议的约束，源码默认仍是 P=1、S=1。若下一轮写回默认值，必须补做 60 分钟长跑、"
        "timeout placeholder、连续交付、重复交易提交和 OOM 回归。",
    )

    document.add_heading("8. 正确性与可复现性", level=1)
    for item in (
        "gradlew test build installDist 全部通过。",
        "18/18 正式 run 均输出 STOP_BY_TIME_180000000。",
        "每轮诊断 CSV 为 100 节点 × 10 区间 = 1000 行。",
        "所有行的处理时间恒等式最大误差为 0μs。",
        "新诊断与旧 ConsensusTimeBreakdown ProcessingRatio 最大差异为 1.11×10⁻¹⁶。",
        "相同配置和种子的四类 CSV SHA-256 完全一致；不同种子的交易生成轨迹不同。",
        "默认不传协议/P/S 覆盖时，smoke 仍运行 HotStuff、P=1、S=1。",
    ):
        add_bullet(document, item)

    document.add_heading("9. 墙钟成本", level=1)
    wall_table = document.add_table(rows=1, cols=4)
    for index, value in enumerate(["配置", "平均墙钟", "最短/最长", "相对 P1/S1"]):
        wall_table.rows[0].cells[index].text = value
    total_wall = 0.0
    for label in labels:
        values = wall_clock_values(label)
        total_wall += sum(values)
        cells = wall_table.add_row().cells
        columns = [
            label,
            f"{statistics.fmean(values):.2f}s",
            f"{min(values):.2f}s / {max(values):.2f}s",
            f"{statistics.fmean(values) / walls['ISS-P1-S1']:.2f}×",
        ]
        for index, value in enumerate(columns):
            cells[index].text = value
    style_table(wall_table)
    add_caption(document, "表 3  三次重复的模拟器墙钟成本")
    add_body(
        document,
        f"18 轮累计墙钟为 {total_wall:.2f}s，约 {total_wall / 60:.1f} 分钟。P4/S10 平均墙钟约为 P1/S1 的 "
        f"{walls['ISS-P4-S10'] / walls['ISS-P1-S1']:.2f} 倍，但峰值提交 TPS 没有额外提升。",
    )

    document.add_heading("10. 实现与输出位置", level=1)
    for item in (
        "诊断 collector：simulator/src/main/java/TSNBlock/simulator/ISSProcessingRatioDiagnosisCollector.java",
        "处理分类：simulator/src/main/java/TSNBlock/node/task/ConsensusProcessingSubject.java",
        "运行期配置：simulator/src/main/java/TSNBlock/settings/SimulationConfiguration.java",
        "自动实验脚本：PBFToverDN_Visualization/ISSProcessingRatioStudy.py",
        "汇总 CSV：PBFToverDN_Visualization/output/ISSProcessingRatioStudy/ISSProcessingRatioStudySummary.csv",
        "实验原始目录：PBFToverDN_Visualization/output/ISSProcessingRatioStudy/runs/",
    ):
        add_bullet(document, item)
    add_body(
        document,
        "完整复现命令：python PBFToverDN_Visualization\\ISSProcessingRatioStudy.py --build --repetitions 3 --resume",
        indent=False,
        bold=True,
    )

    document.add_heading("附录：关键指标解释", level=1)
    metric_table = document.add_table(rows=1, cols=2)
    metric_table.rows[0].cells[0].text = "指标"
    metric_table.rows[0].cells[1].text = "含义"
    for metric, meaning in (
        ("ProcessingRatio", "构块、proposal 处理和 QC 聚合的角色组合累计时间 / 区间时长，不含 commit。"),
        ("RealQcRate", "单位仿真秒完成的真实 proposal QC 数。"),
        ("DummyPerRealProposalRatio", "tail dummy proposal 数 / 真实 proposal 数；完整 segment 理论约为 3/S。"),
        ("ProposalBroadcastToQuorumRatio", "proposal 广播到阈值票满足的累计跨度 / 区间时长。"),
        ("TailQcToContiguousCommitRatio", "final dummy QC 到本地连续提交跨过 segment 尾部的累计跨度 / 区间时长。"),
        ("EpochGateWaitRatio", "前一 epoch 本地提交完成到下一 epoch 启动的累计等待 / 区间时长。"),
        ("AveragePendingTransactionCount", "全局生成但尚未首次 finality 的交易数对时间积分后除以区间时长。"),
        ("DummyConsensusRatio", "广播 dummy 到 dummy QC 的重叠端到端跨度，不能与互斥处理分解直接相加。"),
    ):
        cells = metric_table.add_row().cells
        cells[0].text = metric
        cells[1].text = meaning
    style_table(metric_table, font_size=8.5)

    properties = document.core_properties
    properties.title = "HotStuff 与 ISSHotStuff 高峰期 ProcessingRatio 根因诊断报告"
    properties.subject = "OBFTBlock 共识仿真实验诊断"
    properties.author = "Codex / OBFTBlock"
    properties.keywords = "HotStuff, ISSHotStuff, ProcessingRatio, dummy, commit, segment, epoch"
    properties.comments = "数据来自 2026-07-12 完成的 18 轮正式实验。"

    document.save(OUTPUT_PATH)
    # 同时保留 ASCII 文件名和中文文件名：前者适合命令行/脚本，后者便于人工查找。
    shutil.copy2(OUTPUT_PATH, CHINESE_OUTPUT_PATH)
    return CHINESE_OUTPUT_PATH


if __name__ == "__main__":
    output = build_report()
    print(output)
    print(f"size_bytes={output.stat().st_size}")
