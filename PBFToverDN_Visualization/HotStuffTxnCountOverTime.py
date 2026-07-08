#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
旧入口兼容壳子。

主实现已经泛化并迁移到 `TxnCountOverTime.py`，但这里保留同名脚本，
是为了避免你以前写在 README、批处理或实验记录里的命令立刻失效。
现在无论执行旧名字还是新名字，最终都会走同一套通用实现。
"""

from TxnCountOverTime import main


if __name__ == "__main__":
    main()
