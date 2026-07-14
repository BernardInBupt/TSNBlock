#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
PBFToverDN_Visualization 下多个分析脚本共享的配置解析与时间换算工具。

设计目标：
1. 统一读取 SimulationConfiguration.java 当前生效的 public static 常量，避免每个脚本各写一套轻量解析器。
2. 统一提供微秒级仿真时间与分钟、仿真秒之间的换算，减少不同图表脚本出现单位不一致的问题。
3. 只覆盖当前仓库已经实际使用到的 Java 表达式子集，不追求完整 Java 语法解析。
"""

from __future__ import annotations

import ast
import re
from pathlib import Path
from typing import Dict, Iterable, List


SCRIPT_DIR = Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parent
CONFIG_PATH = REPO_ROOT / "simulator" / "src" / "main" / "java" / "TSNBlock" / "settings" / "SimulationConfiguration.java"


class JavaNumericExpressionEvaluator(ast.NodeVisitor):
    """
    轻量 Java 数值表达式求值器。

    当前只支持仓库里 SimulationConfiguration.java 已经实际出现的表达式形态：
    - 整数 / 浮点字面量
    - 常量名引用
    - 一元正负号
    - + - * /
    - Integer.getInteger(property, default) / Long.getLong(property, default)

    特别处理：
    - `/` 两侧都是整数时，模拟 Java 的整数除法，采用朝 0 截断；
    - 任一侧为浮点数时，按普通浮点除法计算。
    """

    def __init__(self, resolve_name):
        self.resolve_name = resolve_name

    def visit_Expression(self, node: ast.Expression):
        return self.visit(node.body)

    def visit_Name(self, node: ast.Name):
        return self.resolve_name(node.id)

    def visit_Constant(self, node: ast.Constant):
        if isinstance(node.value, (int, float)):
            return node.value
        raise ValueError(f"Unsupported constant value: {node.value!r}")

    def visit_UnaryOp(self, node: ast.UnaryOp):
        value = self.visit(node.operand)
        if isinstance(node.op, ast.UAdd):
            return +value
        if isinstance(node.op, ast.USub):
            return -value
        raise ValueError(f"Unsupported unary operator: {ast.dump(node)}")

    def visit_BinOp(self, node: ast.BinOp):
        left = self.visit(node.left)
        right = self.visit(node.right)

        if isinstance(node.op, ast.Add):
            return left + right
        if isinstance(node.op, ast.Sub):
            return left - right
        if isinstance(node.op, ast.Mult):
            return left * right
        if isinstance(node.op, ast.Div):
            if isinstance(left, int) and isinstance(right, int):
                return int(left / right)
            return left / right
        raise ValueError(f"Unsupported binary operator: {ast.dump(node)}")

    def visit_Call(self, node: ast.Call):
        """
        解析 Java 配置中“允许 JVM property 覆盖，否则使用源码默认值”的数值写法。

        Python 可视化脚本是离线读取已生成 CSV，不运行 Java JVM，因此无法也不应该猜测某次运行时
        property 的真实覆盖值；实际运行配置应优先由同目录 static1.json / CSV 元数据表达。这里仅返回
        Java 调用的第二个 default 参数，使源码默认配置仍能被旧脚本读取，同时拒绝其它任意函数调用。
        """

        if not isinstance(node.func, ast.Attribute) or not isinstance(node.func.value, ast.Name):
            raise ValueError(f"Unsupported function call: {ast.dump(node)}")
        owner = node.func.value.id
        method = node.func.attr
        supported_call = (owner, method) in {
            ("Integer", "getInteger"),
            ("Long", "getLong"),
        }
        if not supported_call or len(node.args) != 2 or node.keywords:
            raise ValueError(f"Unsupported function call: {ast.dump(node)}")
        return self.visit(node.args[1])

    def generic_visit(self, node):
        raise ValueError(f"Unsupported expression node: {ast.dump(node)}")


def remove_java_comments(source: str) -> str:
    """
    删除 Java 源码注释。

    当前配置文件里不依赖复杂字符串字面量，因此先去掉块注释，再裁掉 `//` 行尾注释即可满足脚本需求。
    """

    source_without_block_comments = re.sub(r"/\*.*?\*/", "", source, flags=re.S)
    cleaned_lines: List[str] = []
    for line in source_without_block_comments.splitlines():
        cleaned_lines.append(line.split("//", 1)[0])
    return "\n".join(cleaned_lines)


def collect_public_static_declarations(source: str) -> Dict[str, str]:
    """
    收集 `public static` 声明。

    支持当前配置文件中常见的跨多行声明，例如：
        public static final long A =
                B / 3;
    """

    declarations: Dict[str, str] = {}
    buffer: List[str] = []
    collecting = False

    declaration_pattern = re.compile(
        r"public\s+static(?:\s+final)?\s+[\w<>\[\]]+\s+([A-Z0-9_]+)\s*=\s*(.+?)\s*;$"
    )

    for raw_line in source.splitlines():
        line = raw_line.strip()
        if not line:
            continue

        if not collecting and "public static" in line and "=" in line:
            buffer = [line]
            collecting = ";" not in line
            if not collecting:
                statement = " ".join(buffer)
                match = declaration_pattern.match(statement)
                if match:
                    declarations[match.group(1)] = match.group(2).strip()
            continue

        if collecting:
            buffer.append(line)
            if ";" in line:
                collecting = False
                statement = " ".join(buffer)
                match = declaration_pattern.match(statement)
                if match:
                    declarations[match.group(1)] = match.group(2).strip()

    return declarations


def normalize_java_expression(expression: str) -> str:
    """
    把 Java 数值表达式规整成 Python ast 可解析的形式。

    目前只移除数字字面量上的 Java 后缀，如 `L / F / D`。
    """

    return re.sub(r"(?<=\d)[LlFfDd]\b", "", expression)


def resolve_required_constants(config_path: Path, required_names: Iterable[str]) -> Dict[str, float]:
    """
    解析 SimulationConfiguration.java 里的当前有效常量值。

    这里只递归求值调用方显式声明需要的常量，避免做无意义的全文件“完整配置镜像”。
    """

    source = config_path.read_text(encoding="utf-8")
    cleaned_source = remove_java_comments(source)
    raw_declarations = collect_public_static_declarations(cleaned_source)

    cache: Dict[str, float] = {}
    resolving: List[str] = []

    def resolve_name(name: str):
        if name in cache:
            return cache[name]
        if name in resolving:
            raise ValueError(f"Detected circular reference while resolving {name}")
        if name not in raw_declarations:
            raise KeyError(f"Cannot find declaration for {name} in {config_path}")

        resolving.append(name)
        normalized_expression = normalize_java_expression(raw_declarations[name])
        tree = ast.parse(normalized_expression, mode="eval")
        evaluator = JavaNumericExpressionEvaluator(resolve_name)
        value = evaluator.visit(tree)
        resolving.pop()
        cache[name] = value
        return value

    return {name: resolve_name(name) for name in required_names}


def microseconds_to_minutes(time_microseconds: float) -> float:
    """把微秒级仿真时间换算成分钟。"""

    return time_microseconds / (60.0 * 1000.0 * 1000.0)


def simulation_second_microseconds(config: Dict[str, float]) -> int:
    """
    把 1 个仿真秒换算成微秒级仿真时间。

    Java 里 `PoissonTrafficProfile` 使用的语义是：
        1 simulated second = 1000 * TIMECONSTANT microseconds
    """

    return int(1000 * float(config["TIMECONSTANT"]))


def build_time_points(start_time: int, end_time: int, step_microseconds: int) -> List[int]:
    """
    根据固定步长生成采样时间点。

    末尾若不能被整除，也会强制补上 `end_time`，保证图上时间范围完整覆盖到实验结束时刻。
    """

    time_points = list(range(start_time, end_time + 1, step_microseconds))
    if not time_points or time_points[-1] != end_time:
        time_points.append(end_time)
    return time_points
