# TSNBlock

TSNBlock 是一个面向“区块链节点 + 网络设备 + 调度机制”联合建模的仿真器。项目由 SimBlock 演化而来，但当前代码主线已经明显转向 `PBFT over deterministic network` 这一研究场景：一方面仿真 PBFT 节点侧的提案、投票、提交和上链过程，另一方面把交换网络建模为基础尽力而为网络或带 CQF 机制的确定性网络，并在其上叠加消息调度、启发式优化和强化学习接口。

当前仓库名称以 `TSNBlock` 为准。代码里仍保留了部分历史命名，例如 `PBFToverDN_Visualization`、`PBFToverDN.iml`、`gPRCDemo` 注释和 SimBlock 遗留说明，但这些都不再代表项目的正式名称。

## 项目定位

TSNBlock 主要做三件事：

1. 区块链节点仿真
   - 当前 BFT 主线同时包含 `PBFT`、`HotStuff`、`ISSHotStuff` 和 `OLGR-BFT`；不传 JVM 覆盖参数时默认运行 `HotStuff`。
   - 关键终端类是 `PBFTEnd`、`HotStuffEnd`、`ISSHotStuffEnd` 和 `OLGRBFTEnd`，协议适配类位于 `TSNBlock.node.consensus`。
   - 代码中仍保留 `ProofOfWork`、`ProofOfWorkEth`、`SampleProofOfStake` 等历史分支，但当前实验入口主要围绕上述 BFT 协议组织。

2. 网络仿真
   - `BENetDev`：基础尽力而为网络设备，重点模拟输入/输出队列、处理线程、拥塞和重传。
   - `DNNetDev`：确定性网络设备，在 `BENetDev` 基础上引入 CQF 双队列、周期性出队、串行化状态和更细粒度的发送控制。
   - 相关协议和路径机制分散在 `TSNBlock.network.protocol`、`TSNBlock.node.routing` 中，代码里还能看到 `TCP`、`MPTCP`、`MPLS` 等实验性设计。

3. 调度与优化
   - `TSNBlock.math.ScheduleAlgorithms` 中实现了多套调度器，当前核心是 `SMR3SchedulingNoQueue`，代码里还有 `SMR3SchedulingStable`、`SMR3SchedulingWithQueue`。
   - 调度状态通过 `End.messageScheduled` 贯穿节点发送、网络排队和共识传播。
   - 启发式算法包括模拟退火、遗传/退火混合、初始解生成等，位于 `TSNBlock.math.HeuristicAlgorithms`。
   - 强化学习接口已经接入 gRPC 和 Python 侧环境封装，但 PPO 主线尚未完成。

## 当前代码状态

- 默认协议由 `SimulationConfiguration.resolveStudyProtocol()` 解析；不传参数时为 `HotStuff`，可在 JVM 启动前使用 `-Dtsn.study.protocol=PBFT|HotStuff|ISSHotStuff|OLGRBFT` 覆盖。
- 默认实验档位是 `ExperimentB`：100 个共识节点、3 分钟仿真截止、背景流关闭，并使用当前高压交易流配置。
- 交易负载已经重新标定：旧 100x（`BLOCKCHAIN_TRANSACTION_RATE_RATIO=20.0`）从现在起称为新 1x；
  ExperimentB 默认使用新 2x（旧 200x，rateScale=40.0），可通过
  `-Dtsn.study.transactionLoadMultiplier=<x>` 临时覆盖。
- `ISSHotStuff` 当前源码默认是 `P=1`、`S=1`、每个 Segment 追加 3 个 tail dummy；实验参数可以通过 JVM system properties 覆盖。
- `OLGR-BFT` 当前固定 `YearSize=1`；NORMAL 稳态无 tail dummy，TS 的 Segment 0 在完成真实 Year 配额后可使用最多 3 个私有 quota dummy 加速自身 QC 链。默认从 `P=4`、`NORMAL` 路由启动，并允许在运行中按负载动态扩缩 Segment。可用 `-Dtsn.study.olgrMode=TS` 启用专用 TimeSensitive Segment，也可用 `-Dtsn.study.olgrDynamicMembershipEnabled=false` 运行固定 P 对照实验。
- 共识终端节点已经分层为：`ElectEnd -> HotStuffEnd -> ISSHotStuffEnd -> OLGRBFTEnd`；`PBFTEnd` 仍是独立的 PBFT 主实现。
- `Main.main()` 调用 `runSelectedExperimentProfile()`，由 `-Dtsn.study.experimentProfile=A|B|C` 选择实验档位；不传参数仍默认 `ExperimentB`。
- PPO / RL 接口代码已接入，但端到端流程尚未完全打通。

## 核心代码结构

- `simulator/src/main/java/TSNBlock/simulator`
  - 仿真入口、任务循环、实验流程、网络构建与日志输出。
- `simulator/src/main/java/TSNBlock/settings`
  - 仿真参数与网络参数，主要看 `SimulationConfiguration` 和 `NetworkConfiguration`。
- `simulator/src/main/java/TSNBlock/node`
  - 节点、网络设备、路由表、共识算法、区块/交易结构体、任务定义。
- `simulator/src/main/java/TSNBlock/math`
  - 调度算法、启发式算法、预测逻辑、图表与辅助数学工具。
- `simulator/src/main/java/com/yourcompany/rl`
  - Java 侧 gRPC 强化学习环境服务。
- `python-rl-agent`
  - Python 侧远程环境封装、RLlib 训练脚本、PPO 训练脚本、protobuf 生成代码。
- `PBFToverDN_Visualization`
  - 实验结果的离线分析与绘图脚本，重点包括 `P2E1.py`、`P2E2.py`、`P2E3.py` 等。

## 已实现的主要能力

### 1. PBFT 节点仿真

- `PBFTEnd` 封装了 PBFT 节点行为，包括创世块创建、提案、Prepare/Commit 传播、计票、接受区块和上链。
- `ElectEnd` 是共识终端抽象基类，统一承载 PBFT 和 HotStuff 的上链接口、候选节点标记和共识统计。
- `PBFTVoteBlockTask`、`LeaderRaisePBFTProposalTask` 等任务类把 PBFT 的阶段化过程放进统一的事件调度器中执行。
- `NodeConsensus`、`BlockConsensus`、`Retransmission` 等日志可以输出节点级和区块级统计结果。

### 1-b. Chain HotStuff 首版

- `HotStuffEnd` 实现了 Chain HotStuff 风格的链式提案、投票、QC 聚合和 3-chain commit。
- `HotStuffBlock` 和 `QuorumCertificate` 用于表示 HotStuff 区块和逻辑 QC。
- 当前版本采用固定轮转 leader 的简化 pacemaker。
- 当前版本不接入 PBFT 的 `MESSAGESCHEDULEDMODE`；若 `ALGO=HotStuff` 且开启该模式，会直接 fail-fast。

### 2. 基础网络与确定性网络

- `BENetDev` 用于尽力而为转发，重点模拟：
  - 输入队列/输出队列
  - 处理线程数
  - 拥塞与重传
  - 端口轮询
- `DNNetDev` 在 `BENetDev` 基础上引入：
  - CQF 奇偶周期双队列
  - 周期化发送和出队触发
  - 更严格的串行化控制
  - 针对确定性网络的重传/排队行为分析

#### 当前 TCP 传输模式

- 当前实验配置使用 `PeerMPTCPMode=false`，节点之间建立普通单路径 TCP 连接，不使用 TS/HBW/Basic 多子流选择。
- 当前配置同时使用 `ENABLE_TCP_SEND_WINDOW_CONSTRAINT=false`，因此 CWND、RWND 和 BytesInFlight 不会阻塞待发送分片。
- “关闭发送窗口约束”只取消端到端窗口节流，不代表取消网络时延。消息仍会经过 MSS/MTU 分片、1Gbps 发送端串行化、链路传播、交换机输入/输出队列、ACK 和 RTO 重传。
- 普通 TCP 没有 MPTCP 子流标签，发送时固定使用节点编号最小的基础物理接口；即使节点存在多个接口，也不会根据接口空闲时间动态切换路径。
- 若需要恢复窗口实验，可将 `ENABLE_TCP_SEND_WINDOW_CONSTRAINT` 改为 `true`；若需要恢复多路径实验，可单独将 `PeerMPTCPMode` 改为 `true`，两个开关彼此独立。

### 3. 调度、预测与启发式优化

- `SMR3SchedulingNoQueue` 是当前最核心的调度器，负责为 PBFT 消息流生成发送时刻和优先级。
- 代码里存在多种模式开关，例如：
  - `MESSAGESCHEDULEDMODE`
  - `SH_IteraTimeAssignMode`
  - `RPP`
  - `QSIMULATEDANNEALINGMODE`
- `SimulatedAnnealing` 会把“调度预测值 + 仿真统计值”作为优化目标，反复执行“调度 -> 仿真 -> 评分 -> 更新解”的过程。

### 4. 实验入口

`TSNBlock.simulator.Main` 中已经写了多组实验函数：

- `ExperimentZero()`
  - 兼容旧入口名，当前仅转调基线长实验 `ExperimentA()`，不再是 `main()` 的默认入口。
- `ExperimentA()`
  - 100 节点、60 分钟截止的基线长实验；背景流和交易流使用基线高斯时间窗，交易流为新 1x（旧 100x）。
- `ExperimentB()`
  - 当前默认实验入口；100 节点、3 分钟截止、背景流关闭，默认使用新 2x（旧 200x）短时高压交易流。
  - HotStuff、ISSHotStuff 与 OLGR-BFT 都通过同一个 BFT 实验骨架运行，协议必须在 JVM 类初始化前由 `-Dtsn.study.protocol=...` 选定。
- `ExperimentC()`
  - 用于 HotStuff、ISSHotStuff 和 OLGR-BFT 的阶梯加压吞吐量实验；PBFT 因没有本研究定义的周期语义而会 fail-fast。
  - 关闭背景流，固定 100 条区块链交易流。初始为 `1XBase=100 tx/s` 总理论到达率，即 `rateScale=20.0`、每 flow `1 tx/s`（基础率 `0.05`）的均匀泊松到达率；没有时间或高度截止。
  - 每完成 20 个协议周期，全局提高 `0.5XBase`：HotStuff 按 committed Height、ISS 按完整 Epoch、OLGR 按完整 Year。未来生成任务通过 generation token 重新采样，已生成交易不回滚。可用 `-Dtsn.study.experimentCLoadStepTenths=<n>` 和 `-Dtsn.study.experimentCCycleInterval=<n>` 覆盖步长与周期；默认 `5 / 20` 分别表示 `+0.5XBase / 20` 个周期。
  - 形成第 10 个 `TxnCount == MAX_TRANSACTIONS_PER_BLOCK` 的真实用户块 QC 时立即停止。ISS tail dummy/placeholder、OLGR genesis/join/drain/placeholder 均不计；最终写出 `ExperimentCThroughputSummary1.txt`，包含周期数、当前倍率、rateScale、每 flow 到达率、停止时刻以及观察到的 JVM 堆峰值。
  - 为支持无时间上限的阶梯加压，已提交交易不再以 `HashSet<Transaction>` 在每个副本长期保存：本地 committed membership 使用 transactionId 位图，`TxnSet`/RAW 观测只保留尚未 local finality 的交易；ExperimentC 也不保留不参与吞吐量判定的逐块逐副本 `NodeConsensus` 历史。
- `ExperimentOne(int numNodes)`
  - 在固定节点数下比较 4 种模式的区块共识时间及预测值。
- `ExperimentTwo(int epochNodes)`
  - 随节点数增长比较不同调度模式的预测有效性。
- `ExperimentThree(int epochNodes)`
  - 随节点数增长比较不同模式下的重传率。
- `ExperimentFour(int numNodes)`
  - 以启发式调度/模拟退火为主的实验。

当前 `main()` 统一调用：

```java
runSelectedExperimentProfile();
```

默认 `SELECTED_BFT_EXPERIMENT_PROFILE=B`。协议研究通常不需要修改入口代码，直接传入 `-Dtsn.study.protocol=...` 即可；例如：

```text
-Dtsn.study.experimentProfile=C
-Dtsn.study.protocol=HotStuff
```

可用 `-Dtsn.study.experimentCFullBlockQcTarget=<n>`、`-Dtsn.study.experimentCCycleInterval=<n>` 和
`-Dtsn.study.experimentCLoadStepTenths=<n>` 和 `-Dtsn.study.experimentCCycleInterval=<n>` 缩短 smoke；正式 ExperimentC 当前默认保持 `10 / 20 / 5`（满块 QC 数 / 周期间隔 / 十分之一 XBase 步长）。

## 输出文件与可视化

仿真过程中会输出多类日志文件，常见包括：

- `ROUTING*.txt`
- `DEBUGGER*.txt`
- `BlockConsensus*.txt`
- `NodeConsensus*.txt`
- `ConsensusPRE*.txt`
- `Retransmission*.txt` 或 `Retransmission.csv`
- `SIMULATED_ANNEALING.csv`
- `static*.json`
- `output*.json`

这些输出会被 `PBFToverDN_Visualization` 目录中的 Python 脚本做二次分析。当前较有代表性的脚本包括：

- `P2E1.py`
  - 读取实验 1 的真实共识时间和预测值，绘制直方图对比。
- `P2E2.py`
  - 处理实验 2 的节点规模变化结果，输出汇总表并绘图。
- `P2E3.py`
  - 处理实验 3 的重传率/损失值曲线。
- `BackgroundTrafficPoissonMean.py`
  - 读取 `SimulationConfiguration.java` 当前有效的背景流量配置，绘制背景流量泊松流均值 `lambda(t)` 的时间分布图。
- `TxnCountOverTime.py`
  - 读取 `HotStuffCommitSummary*.csv`，输出可复用到 HotStuff / ISSHotStuff / OLGR-BFT 的峰值响应诊断图：
  - 单块 `TxnCount` 散点
  - 10 个等宽时间区间的平均 `TxnCount`
  - 10 个等宽时间区间的出块速率 `blocks / second`
  - 10 个等宽时间区间里的理论交易到达速率与实际提交吞吐 `tx / second` 对比
  - 主入口已统一改为 `TxnCountOverTime.py`；`HotStuffTxnCountOverTime.py` 仍保留为兼容包装入口。
- `ConsensusTimeBreakdownOverTime.py`
  - 读取 `ConsensusTimeBreakdown*.csv`，输出 60min / 10 区间的共识时间构成图：
  - 每个区间平均累计处理时间 `ProcessingTime`
  - 每个区间平均累计通信时间 `CommunicationTime`
  - 每个区间 `ProcessingRatio / CommunicationRatio / Uncounted`
  - 对 `ISSHotStuff` 默认平均其 owner leaders，并使用非 owner 副本的 proposal 处理平均值。
  - 对 `OLGR-BFT` 只测量第一个 owner leader（节点 1）：构块、QC 和 proposal 广播均取节点 1；proposal 处理取节点 2..100 对“节点 1 proposal”的专属处理时间平均。
  - `ReplicaCommitExecuteTime` 不计入当前处理时间口径，commit 继续在协议中异步执行。

这些脚本普遍假定你已经整理好了对应的实验输出目录，并且默认使用 `matplotlib` 的 `Agg` 后端直接保存图片，不依赖 `TkAgg` 弹窗。

## 环境要求

### Java / Gradle

- 建议 JDK 16
  - `simulator/build.gradle` 中使用的是 `JavaLanguageVersion.of(16)`
- Gradle Wrapper 已包含在仓库中
  - Windows：`simulator/gradlew.bat`
  - Linux/macOS：`simulator/gradlew`

### Python

仅在以下场景需要：

- 运行 `PBFToverDN_Visualization` 下的数据分析脚本
- 尝试 RL / PPO 接口

依赖定义在：

```text
python-rl-agent/requirements.txt
```

其中包括 `grpcio`、`gymnasium`、`ray`、`torch`、`matplotlib`、`pandas` 等。

## 构建命令

### Windows

```powershell
cd simulator
.\gradlew.bat build
```

### Linux / macOS

```bash
cd simulator
./gradlew build
```

如果只是生成完整运行目录，推荐：

### Windows

```powershell
cd simulator
.\gradlew.bat installDist
```

### Linux / macOS

```bash
cd simulator
./gradlew installDist
```

生成结果位于：

```text
simulator/build/install/simulator
```

## IntelliJ IDEA 运行工程

仓库的 `.idea/runConfigurations` 中预置了两个运行工程：

### 1. `Main`

- Main class: `TSNBlock.simulator.Main`
- Module: `simulator.main`
- VM options: `-Xms1024m -Xmx60000m`

这个配置对应主仿真入口，也是目前阅读/切换实验最重要的入口。

### 2. `RLEnvironmentServer`

- Main class: `com.yourcompany.rl.RLEnvironmentServer`
- Module: `simulator.main`

这个配置对应 Java 侧 gRPC 强化学习环境服务。

## 运行命令

下面给出与 `.idea` 运行工程对应的命令行写法。

### 1. 运行主仿真器 `TSNBlock.simulator.Main`

```powershell
cd simulator
.\gradlew.bat installDist
java -Xms1024m -Xmx60000m -cp "build\install\simulator\lib\*" TSNBlock.simulator.Main
```

Linux / macOS 对应写法：

```bash
cd simulator
./gradlew installDist
java -Xms1024m -Xmx60000m -cp "build/install/simulator/lib/*" TSNBlock.simulator.Main
```

### 2. 运行 Java 侧 RL 环境服务 `RLEnvironmentServer`

```powershell
cd simulator
.\gradlew.bat installDist
java -cp "build\install\simulator\lib\*" com.yourcompany.rl.RLEnvironmentServer
```

Linux / macOS 对应写法：

```bash
cd simulator
./gradlew installDist
java -cp "build/install/simulator/lib/*" com.yourcompany.rl.RLEnvironmentServer
```

### 3. 从仓库根目录运行背景流量泊松均值可视化脚本

在 Windows `cmd` 中，如果当前工作目录就是本工程根目录 `TSNBlock`，可以直接运行：

```cmd
python PBFToverDN_Visualization\BackgroundTrafficPoissonMean.py
```

该脚本会读取 `simulator/src/main/java/TSNBlock/settings/SimulationConfiguration.java` 当前生效的背景流量配置，
并把图片保存到：

```text
PBFToverDN_Visualization\output\BackgroundTrafficPoissonMean.png
```

不需要先 `cd PBFToverDN_Visualization`。如果本机没有把 `python` 加入 `PATH`，可改用：

```cmd
py -3 PBFToverDN_Visualization\BackgroundTrafficPoissonMean.py
```

### 4. 从仓库根目录运行 HotStuff / ISSHotStuff 峰值响应诊断图脚本

HotStuff 或 ISSHotStuff 仿真运行后，会额外输出一个 `HotStuffCommitSummary*.csv`，
其中只保留 `Height,Time,TxnCount` 三列，便于后处理。该脚本会在一张图里同时展示：

- 单块 `TxnCount` 散点
- 10 个等宽时间区间的平均 `TxnCount`
- 10 个等宽时间区间的出块速率
- 10 个等宽时间区间里的理论交易到达速率与实际提交吞吐对比

如果本轮实验像 `ExperimentZero()` 一样在运行时临时放大了节点数和交易流数量，
脚本会优先结合同轮 `static*.json` / `DEBUGGER*.txt` 输出恢复“有效实验规模”，
避免只按源码默认值估算理论交易到达速率，并会自动识别本轮协议是 HotStuff 还是 ISSHotStuff。

对于 ISSHotStuff，这里的 `Height` 列语义不是 segment 局部链高，而是“连续交付到全局日志前缀的 sequence number”，
这样可以和 HotStuff 的单链提交高度保持尽量一致的后处理语义。

如果当前工作目录就是本工程根目录 `TSNBlock`，可以直接运行：

```cmd
python PBFToverDN_Visualization\TxnCountOverTime.py
```

该脚本会自动搜索仓库里最新的 `HotStuffCommitSummary*.csv`，并把图片保存到：

```text
PBFToverDN_Visualization\output\TxnCountOverTime.png
```

如果你想显式指定输入文件，也可以这样运行：

```cmd
python PBFToverDN_Visualization\TxnCountOverTime.py simulator\build\classes\java\main\HotStuffCommitSummary1.csv
```

### 5. 从仓库根目录运行共识时间构成统计图脚本

`HotStuff` / `ISSHotStuff` / `PBFT` 仿真在 stop/finally 时会额外导出：

```text
ConsensusTimeBreakdown*.csv
```

这份 CSV 记录的是固定 `60 min / 10` 个等宽区间里的平均时间构成，而不是逐条事件日志。当前统计口径固定为：

- `ProcessingTime`
  - 只统计本地处理时延框架显式模拟出来的处理阶段时间。
- `CommunicationTime`
  - 只统计共识广播消息的“发送端占用”时间。
  - 不是消息在接收端什么时候到达，也不包含 ACK、交易流量或其它背景流量。
- `Uncounted`
  - 图里用灰色剩余段显示，表示“区间总时长里没有被计入 Processing/Communication 的其它时间”。
  - `BEST_EFFORT_WAIT` 里纯粹等待交易足够的时间，正是留在这里，而不会被误算进处理或通信。

其中：

- `HotStuff / ISSHotStuff`
  - 只把 proposal / generic phase 广播记入通信时间。
- `PBFT`
  - 只把 `pre-prepare / prepare / commit` 三类广播记入通信时间。
- `ISSHotStuff`
  - 图上默认只对 owner leaders `1..ISS_PARALLEL_LEADER_COUNT` 取平均。

如果当前工作目录就是本工程根目录 `TSNBlock`，可以直接运行：

```cmd
python PBFToverDN_Visualization\ConsensusTimeBreakdownOverTime.py
```

该脚本会自动搜索仓库里最新的 `ConsensusTimeBreakdown*.csv`，并把图片保存到：

```text
PBFToverDN_Visualization\output\ConsensusTimeBreakdownOverTime.png
```

如果你想显式指定输入文件和输出路径，也可以这样运行：

```cmd
python PBFToverDN_Visualization\ConsensusTimeBreakdownOverTime.py simulator\build\install\simulator\lib\output\ConsensusTimeBreakdown1.csv --output PBFToverDN_Visualization\output\ConsensusTimeBreakdownOverTime.png
```

## PBFT / HotStuff / ISSHotStuff / OLGR-BFT 出块策略

当前工程必须区分“已经形成 QC”“达到 Three-Chain logical commit”和“后台 commit/execute 完成”。
它们不是同一个时刻，也不能把所有协议统一解释为“等待上一块执行完毕后才出下一块”。

- `proposal`：leader 构造并广播候选区块。
- `vote`：副本完成 proposal 安全检查和本地处理后返回投票。
- `QC`：leader 收到 quorum 投票并完成聚合后形成的法定人数证书。
- `QC-ready / 能继续累积 Three-Chain`：当前区块已经有 QC，可以成为后续 proposal 的认证 parent；这不表示当前区块已经 actual logical commit。
- `logical commit`：后续认证链已经达到 `findThreeChainCommittedBlock(...)` 要求的深度，协议立即登记该祖先区块及其交易。
- `commit/execute`：按 `Tcommit(n)` 模拟的本地执行任务。当前 HotStuff、NonBlock ISSHotStuff 与 OLGR-BFT 都允许它在后台运行，不把它作为下一 view/Epoch/Year 的阻塞条件。

特别注意：本项目 OLGR-BFT 语境中的“区块能 commit”只表示区块已经形成 QC、能够继续向后累积 Three-Chain；它不表示该区块此刻已经 actual logical commit。

`Block_Consensus_Mode` 主要控制“协议已经具备提出下一块的共识条件后，是否还要等待交易门槛”。
PBFT 以本地提交完成为边界，HotStuff 以 QC 完成为 view 边界，ISSHotStuff 以当前 Epoch 的真实块 logical commit
并进入连续 sequence 前缀为 Epoch 边界；OLGR-BFT 则以当前 Year 的全部并行 Segment QC 为 Year 边界。

- `BEST_EFFORT`
  - 协议满足自己的下一轮推进条件后，只要至少有 `1` 笔可打包交易就立即尝试出块。
- `BEST_EFFORT_WAIT`
  - 协议满足自己的下一轮推进条件后，还要等待“交易门槛命中”或超时兜底，再推进下一轮出块。

相关配置位于：

```text
simulator/src/main/java/TSNBlock/settings/SimulationConfiguration.java
```

当前和这套策略直接相关的字段包括：

- `Block_Consensus_Mode`
- `BEST_EFFORT_GST_TIME`
- `BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME`
- `BEST_EFFORT_WAIT_MIN_TRANSACTIONS`
- `ISS_PARALLEL_LEADER_COUNT`
- `ISS_SEGMENT_SIZE`
- `ISS_COMMIT_EXECUTION_BLOCKS_EPOCH`
- `OLGR_PARALLEL_LEADER_COUNT`
- `OLGR_MODE`
- `OLGR_YEAR_SIZE`
- `OLGR_TAIL_DUMMY_LENGTH`

四种协议的具体语义如下。

### 1. PBFT

- `BEST_EFFORT`
  - 本地主节点在本地完成当前块 commit 后，立即尝试出下一块。
- `BEST_EFFORT_WAIT`
  - 本地主节点在本地完成当前块 commit 后，等待以下三个条件中的任意一个满足，再出下一块：
  - 等待时长达到 `BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME`，也就是当前默认的 `GST-10s`
  - 可打包普通交易数达到 `BEST_EFFORT_WAIT_MIN_TRANSACTIONS`，当前默认是 `10`
  - 出现至少 `1` 笔时间敏感交易

### 2. HotStuff

- HotStuff 的下一 view 由 QC 驱动，不由本地 commit/执行任务驱动。
- replica 完成 proposal 处理后，会先调用 `tryCommit(...)` 识别并异步安排可能存在的
  `REPLICA_COMMIT_EXECUTE`，然后立即继续发送当前 proposal 的 vote；这里不等待 commit task 完成。
- 下一 view leader 收齐 quorum vote 并完成 `LEADER_BUILD_QC` 后，立即把 `currentView` 推到下一 view，
  再执行当前 `BEST_EFFORT / BEST_EFFORT_WAIT` 交易门槛。该路径不检查 `commitExecutionScheduledBlockIds`，
  也不等待 `onCommittedBlockFinalized(...)`。
- 因此普通 HotStuff 的实际时序是：

```text
proposal processing -> trigger commit task asynchronously -> send vote
quorum votes -> build QC -> next-view transaction gate -> next proposal
                         \
                          commit/execute -> local finality / committed IDs / commit log
```

- QC 形成时只把区块标记为 certified，不删除任何节点本地 `TxnPool`；块内交易仍由本地锁和全局
  proposal claim 排除，不能被后续 leader 重复选择。`Tcommit(n)` 仍然真实生效，但只延迟该块的
  本地 finality、本地交易移除和 commit 统计；
  它可以与后续 view 的 vote、QC、构块和广播并行，不是 view barrier。
- `BEST_EFFORT`
  - QC 完成后，下一 view leader 只要至少有 `1` 笔可打包交易，就立即提出下一 view proposal。
- `BEST_EFFORT_WAIT`
  - QC 完成后，下一 view leader 等待以下三个条件中的任意一个满足，再提出下一 view proposal：
  - 等待时长达到 `BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME`
  - 可打包普通交易数达到 `BEST_EFFORT_WAIT_MIN_TRANSACTIONS`
  - 出现至少 `1` 笔时间敏感交易

### 3. ISSHotStuff

- 一个 ISS Epoch 包含 `P=ISS_PARALLEL_LEADER_COUNT` 个并行 Segment；每个 Segment 包含
  `S=ISS_SEGMENT_SIZE` 个真实 slot，随后固定追加 `ISS_DUMMY_TAIL_LENGTH=3` 个 tail dummy。
- Segment 是一个具有独立 parent 链、view、highQC、lockedQC、投票与 QC 状态的 HotStuff 实例。
  理论上 Segment leader 可以变化；当前实现由固定 owner leader 负责正常 proposal 和 QC，rescue leader
  只在 progress timeout 后负责 timeout placeholder。
- ISS 的 Segment 链状态按 `epoch:segmentId` 建立，因此链作用域局限在当前 Epoch；tail dummy 的目的就是
  在 Epoch 内补足 Three-Chain 深度，使最后一个真实 slot 也能达到 logical commit。
- tail dummy 不占用真实全局 sequence number；timeout placeholder 也不是普通交易块。
- `ISSHotStuff` 不是由 `node1` 集中触发下一 Epoch。每个 owner leader 都维护确定性的本地 Epoch manager，
  独立观察当前 Epoch 的真实 sequence 是否已经 logical commit 并进入连续提交前缀，再决定自己负责的下一 Epoch Segment 何时启动。
- 因为 owner 集、Epoch/Segment 映射、bucket 分配和连续 sequence 规则都是确定性的，正常节点最终按一致的 Epoch 顺序推进。

#### 当前 NonBlock commit / epoch 语义

- 当前默认 `ISS_COMMIT_EXECUTION_BLOCKS_EPOCH=false`，也就是 commit/执行不阻塞 epoch。
- 当处理新 proposal 时，若共用的 Three-Chain 规则识别出真实块 `A` 已经 logical commit，则当前仿真时刻立即：
  - 调用 `receiveBlock(A)` 登记本地 finality；
  - 从本节点 `TxnPool` 移除 `A` 的交易并登记本地 committed ID；若本节点正是 `A` 的原 proposer，
    还会把交易写入 `BlockchainTransactionPool` 全局档案并释放 proposal claim；
  - 把 `A` 放入 ISS committed log，并通过 `advanceContiguousCommit()` 单调推进全局 sequence 前缀；
  - 连续前缀跨过当前 Epoch 的最后一个真实 sequence 后，立即让下一 Epoch 进入交易开闸逻辑。
- 原公式 `Tcommit(n) = n == 0 ? 0 : base + per_tx * n` 不会被删除；同一个块仍会创建
  `REPLICA_COMMIT_EXECUTE` 后台任务，但该任务结束时只释放 in-flight guard，不会再次登记交易、
  重复提交 sequence 或再次调度 Epoch。
- 因此默认 ISS 时序是：

```text
Real
-> Dummy1 QC
-> Dummy2 QC
-> Dummy3 proposal processing
-> Real logical commit
-> contiguous Epoch prefix advances
-> next Epoch gate

Tcommit(Real) runs in background and does not block the Epoch
```

- 仅做受控对照实验时，可以传入 `-Dtsn.study.issCommitBlocksEpoch=true` 恢复旧阻塞语义；
  此时必须等 `Tcommit(n)` 完成后才登记 finality 和推进连续 sequence / 下一 epoch。

#### ISS 出块策略速查（浓缩版）

两种模式都必须先等前一 Epoch 的全部真实 sequence 达到 logical commit 并进入连续提交前缀；
默认不等待后台 `Tcommit(n)`。

- `BEST_EFFORT`
  - 前一 Epoch 就绪后立即启动下一 Epoch。
  - Epoch 启动后，每个 Segment 的 owned buckets 只要至少有 `1` 笔可打包交易，就立即提出真实 batch。
  - Segment bucket 一直为空时，不提零交易真实块；等待 `ISS_SEGMENT_PROGRESS_TIMEOUT`（当前 10 秒）后，由 rescue leader 提出 timeout placeholder。
- `BEST_EFFORT_WAIT`
  - 前一 Epoch 就绪后，满足以下三个条件中的任意一个，才启动下一 Epoch：
    1. 等待时长达到 `BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME`（当前 50 秒）。
    2. Epoch gate 累计总交易数达到 `ISS_PARALLEL_LEADER_COUNT * BEST_EFFORT_WAIT_MIN_TRANSACTIONS`（当前每个并行 leader 按 10 笔计算）。
    3. Epoch gate 累计时间敏感交易数达到 `ISS_PARALLEL_LEADER_COUNT`。
  - Epoch 启动后不再使用 10 笔门槛；每个 Segment 仍只要求 owned buckets 至少有 `1` 笔可打包交易，否则等待 10 秒后走 timeout placeholder。

#### ISS 出块策略的两层结构（完整说明）

ISSHotStuff 的 `BEST_EFFORT` 与 `BEST_EFFORT_WAIT` 不能只理解成“1 笔出块”和“10 笔出块”。
当前实现把出块判断明确拆成两层：

```text
第一层：Epoch gate
决定下一 Epoch 什么时候允许启动

第二层：Segment real-slot gate
Epoch 已经启动后，决定每个 Segment 的当前真实 slot 什么时候真正提出 proposal
```

两种模式只在第一层不同；第二层完全相同。

共同的 Epoch 前置条件是：

```text
本 owner leader 已经在本地观察到前一 Epoch 的全部真实 sequence
达到 Three-Chain logical commit，并进入全局连续提交前缀
```

在默认 `ISS_COMMIT_EXECUTION_BLOCKS_EPOCH=false` 下，这个条件不等待后台 `Tcommit(n)`。
Epoch 0 没有前一 Epoch，因此该前置条件直接视为满足。

#### `BEST_EFFORT`：前一 Epoch 就绪后立即开闸

`BEST_EFFORT` 不设置 Epoch 级交易数量门槛。某个 owner leader 一旦满足前一 Epoch 的本地连续提交条件，就立即：

```text
startEpoch(E)
-> launchEpoch(E, "LOCAL_COMMIT_READY")
-> 启动该 owner 负责的 Segment
```

这里的“立即启动 Epoch”不等于“无交易时立即提出零交易真实块”。Epoch 开闸后仍进入统一的
Segment real-slot 规则：

```text
当前 Segment 拥有的 bucket 中至少有 1 笔可打包交易
-> owner 立即构造真实 batch

当前 Segment bucket 中没有可打包交易
-> 不构造零交易真实块
-> 为当前 head slot 启动 ISS_SEGMENT_PROGRESS_TIMEOUT
-> 等待属于该 Segment bucket 的新交易
```

等待期间，如果一笔属于当前 Segment owned buckets、尚未在本 Epoch 被其它 proposal 占用、
且未被本地/全局 claim 锁住的交易到达，owner 会立即重新检查并提出真实 batch。

如果一直没有等到可打包交易，经过：

```text
ISS_SEGMENT_PROGRESS_TIMEOUT
= 10 * PBFTBLOCKINTERVAL
= 当前默认 10 秒仿真时间
```

当前 slot 会被标记为 timed out，并由确定性的 rescue leader 提出 timeout placeholder `⊥`。
这个 placeholder 占用原真实 slot 的 sequence number，但不携带交易；它不是 tail dummy，也不是普通零交易真实块。

因此 `BEST_EFFORT` 的准确时序是：

```text
previous Epoch contiguous logical commit
-> next Epoch immediately opens
-> each owner Segment checks its owned buckets
-> at least 1 packable transaction: real proposal
-> otherwise: wait up to segment progress timeout
-> rescue leader proposes timeout placeholder
```

#### `BEST_EFFORT_WAIT`：前一 Epoch 就绪后增加 Epoch 级等待门槛

`BEST_EFFORT_WAIT` 使用与 `BEST_EFFORT` 相同的前一 Epoch logical commit 条件，但不会立即启动下一 Epoch。
owner leader 会先建立本地 `EpochLaunchState`，记录：

```text
waitStartTime
epochGateTxnIds
epochGateTimeSensitiveTxnIds
launchTriggered
nextScheduledCheckTime
```

Epoch gate 的交易计数采用“前一 Epoch 结束快照 + 等待期新增交易”的语义：

```text
1. 本地确认前一 Epoch 连续提交完成时，拍摄净待处理交易快照；
2. 在当前 owner 真正启动下一 Epoch 前，后续新收到的真实交易继续加入同一集合；
3. 同一下一 Epoch 中，其他 owner 更早 proposal、lock 或 claim，不会从该 gate 集合中扣除交易；
4. 仅因处理别人 proposal 而被动导入本地池的交易不计入 gate；
5. 已经本地或全局最终提交的交易不进入 gate。
```

这里的“净待处理交易”必须同时满足：

```text
仍在本节点 TxnPool
尚未本地 committed、未被本地锁或全局 claim 占用
尚未进入 BlockchainTransactionPool 全局档案
本节点来源台账为正常交易广播 RAW_ARRIVAL
```

每个 owner leader 独立维护自己的本地 Epoch gate，不由节点 1 集中协调。由于交易广播和前一 Epoch
连续提交到达时间可能略有差异，不同 owner 的实际开闸时刻也可以略有不同。

满足以下三个条件中的任意一个，本 owner 才启动自己负责的下一 Epoch Segment：

```text
总交易门槛（普通交易和时间敏感交易都计入总数）：
EpochGateTxnCount >= P * BEST_EFFORT_WAIT_MIN_TRANSACTIONS

时间敏感交易门槛：
EpochGateTimeSensitiveTxnCount >= P

等待超时门槛：
CurrentTime - waitStartTime >= BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME
```

其中：

```text
P = ISS_PARALLEL_LEADER_COUNT
BEST_EFFORT_WAIT_MIN_TRANSACTIONS = 当前默认 10
BEST_EFFORT_GST_TIME = 当前默认 60 秒
BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME = GST - 10 秒 = 当前默认 50 秒
```

例如：

```text
P=1 -> 总交易阈值 10，时间敏感交易阈值 1
P=4 -> 总交易阈值 40，时间敏感交易阈值 4
```

对应的 Epoch 启动日志原因分别是：

```text
TRANSACTION_THRESHOLD_READY
TIME_SENSITIVE_THRESHOLD_READY
GST_MINUS_10S_TIMEOUT_READY
```

#### `BEST_EFFORT_WAIT` 开闸后仍不保证每个 Segment 有交易

Epoch gate 统计的是本 owner 在等待窗口里看到的全局净待处理交易总量，不按当前 Segment bucket、
proposal ownership 或 claim 状态过滤。因此：

```text
EpochGateTxnCount >= P * 10
```

只说明整轮已经积累了足够多的候选交易，不保证它们均匀分布到 `P` 个 Segment，也不保证当前 owner
此刻仍能实际打包其中的全部交易。

Epoch 一旦开闸，`BEST_EFFORT_WAIT` 和 `BEST_EFFORT` 会进入完全相同的 Segment real-slot 规则：

```text
当前 Segment owned buckets 至少有 1 笔可打包交易
-> 立即提出真实 batch

当前 Segment owned buckets 为 0
-> 等待属于本 Segment 的新交易
-> 10 秒 progress timeout 后由 rescue leader 提出 timeout placeholder
```

特别注意：50 秒 `BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME` 只是“允许 Epoch 开闸”的兜底，不会直接创建一个
零交易真实块。Epoch 因 50 秒超时开闸后，如果某个 Segment bucket 仍为空，该 Segment 还会进入自己的
10 秒 progress timeout，最终由 rescue leader 用 placeholder 收口。

#### 真实 slot 完成后的共同流程

无论使用 `BEST_EFFORT` 还是 `BEST_EFFORT_WAIT`，每个 Segment 的后续流程都相同：

```text
1. 依次处理 S=ISS_SEGMENT_SIZE 个真实 slot；
2. 每个真实 slot 有交易时提出真实 batch，无交易超时时提出 placeholder；
3. 所有真实 slot 都至少形成 proposal 后，固定追加 3 个 tail dummy；
4. tail dummy 不占真实 sequence number，只负责补足 Three-Chain 深度；
5. 真实块或 placeholder 达到 logical commit 后立即登记并推进连续 sequence；
6. 当前 Epoch 的最后一个真实 sequence 进入连续前缀后，下一 Epoch 才获得开闸资格；
7. 后台 Tcommit(n) 默认不阻塞上述流程。
```

#### 两种模式对照

| 项目 | `BEST_EFFORT` | `BEST_EFFORT_WAIT` |
|---|---|---|
| 前一 Epoch 要求 | 前一 Epoch 真实 sequence logical commit 并进入连续前缀 | 相同 |
| 是否等待后台 `Tcommit(n)` | 默认不等待 | 默认不等待 |
| Epoch 级交易门槛 | 无，前一 Epoch 就绪后立即开闸 | `P*10` 总交易、`P` 笔时间敏感交易或 50 秒超时 |
| Epoch gate 交易来源 | 不建立 gate snapshot | 只统计正常广播到达的净待处理交易 |
| Proposal imported 交易是否推动 Epoch gate | 不适用 | 否 |
| Epoch 开闸后真实 slot 门槛 | 本 Segment owned buckets 至少 1 笔 | 相同，不再重复使用 10 笔门槛 |
| Segment bucket 为空 | 等待交易，10 秒后 placeholder | 相同 |
| 50 秒超时是否直接产生空真实块 | 不适用 | 否，只负责 Epoch 开闸 |
| Tail dummy | 每个 Segment 固定 3 个 | 相同 |
| 下一 Epoch 的最终资格 | 当前 Epoch 真实 sequence logical commit 并连续交付 | 相同 |

- `ISS_PARALLEL_LEADER_COUNT`
  - 当前源码默认值为 `1`，实验脚本可以通过 `-Dtsn.study.issParallelLeaders=<P>` 临时覆盖。
  - 表示每轮并行 owner leader 的固定数量，也就是 README 里说的“多主节点数”。
  - 它不等于 `NUM_OF_NODES`；当前默认实验是“100 个共识节点，其中 1 个 ISS owner leader、99 个非 owner replica”。
  - 它同时决定：
  - 每轮有多少个 owner segment 并行启动
  - `BEST_EFFORT_WAIT` 下 ISS 的 epoch 级总交易门槛
  - `BEST_EFFORT_WAIT` 下 ISS 的 epoch 级时间敏感交易门槛
  - `leaderIds()`、epoch 长度、sequence 编号和 bucket owner 计算

#### `ISS_SEGMENT_SIZE` 与 Tail Dummy 的含义

- 当前代码里的 `ISS_SEGMENT_SIZE` 对应论文中的 `segment size / segment length`。
- 但这里的含义必须明确为：“一个 segment 内真实 sequence number 的数量”，也就是 `real slot / real batch` 的个数。
- 它不包含 HotStuff 为了把链式流水线真正冲刷到可提交深度、而额外补在 segment 尾部的 `3` 个 `tail dummy`。
- 因此，若当前配置是 `ISS_SEGMENT_SIZE = 1`、`ISS_DUMMY_TAIL_LENGTH = 3`，则它表示的是：
  - 每个 segment 先处理 `1` 个真实日志槽位；
  - 然后再额外补 `3` 个只用于满足 `3-chain commit` 深度的 `tail dummy`；
  - 这 `3` 个 `tail dummy` 不属于论文里所说的 `segment size`，也不计入真实 ISS 日志长度。

补充说明：

- `ISSHotStuff` 在“epoch 是否开闸”这一层使用上面的 epoch 级策略。
- epoch 一旦开闸，后续单个 segment 的 real slot 推进不再复用 `10` 笔门槛，而是：
  - 只要本 segment 当前拥有的 bucket 中出现至少 `1` 笔可打包交易，就立即提出真实 batch
  - 如果一直没有等到交易，则继续依赖已有的 `ISS_SEGMENT_PROGRESS_TIMEOUT -> rescue leader -> ⊥` 机制推进空 slot

#### `ISSEpochLaunchSummary*.csv` 字段语义

- `TxnPoolTxnCount`
  - 列名为兼容旧 CSV 保留；当前表示本节点 `TxnPool` 中、且被本 owner 以 RAW 路径观察到的“净待处理交易数”。
  - 这里只统计真实通过正常交易广播路径到达、且尚未最终提交的交易。
- `EpochGateTxnCount`
  - 表示当前 epoch 的开闸门槛计数。
  - 它基于上一轮 commit 后的净待处理快照，再加上启动前新增的真实交易。
- `CurrentPackableTxnCount`
  - 表示此刻当前 owner segment 真正还能立即 proposal 的交易数。
  - 它会受到 bucket ownership、proposal ownership、本地锁和全局 claim 的共同影响。
- `GlobalLockedTxnCount`
  - 表示当前全局 claim 锁住的唯一交易数。
- `ProposalImportedTxnCount`
  - 表示当前仅通过 proposal / proposal-chain 导入本地池、尚未经正常交易广播确认的交易数。

### 4. OLGR-BFT

OLGR-BFT 在类型上继承 `ISSHotStuff`，保留多 owner、多 Segment 和可配置的 bucket 路由，
但把 ISS 的“Epoch 内真实 slot + tail dummy”改成“同一 Segment 跨 Year 连续的真实 HotStuff 链”。

#### OLGR-BFT 核心算法（浓缩版）

OLGR-BFT 继承 ISSHotStuff 的多 Segment 并行结构，移除 ISS 那种占用 Year slot 的常规 tail dummy，并让每个 Segment 的
HotStuff 链跨 Year 连续。每个 Year 中，当前 `P` 个 owner 各提出 1 个真实块；每个 owner
本地收齐当前 Year 的全部 `P` 个 Segment QC 后，才获得进入下一 Year 出块策略的资格。
后续真实 Year 为同一 Segment 持续累积 Three-Chain；在成员稳定且该 Segment 连续活动时，处理
`B(S,Y)` 会使 `B(S,Y-3)` 达到 logical commit。成员 lifecycle 则统一按链内高度判断提交，
例如 fresh join 的 D3 提交 Segment Genesis。logical commit 立即登记区块和交易，后台
`Tcommit(n)` 不阻塞 vote、QC、Year 屏障或下一 Year。

- `P` 个 Segment 独立维护 parent、view、highQC、lockedQC、投票和 QC，但共享同一个 Year。
- 每个 Segment 每个 Year 只产生 1 个真实块，链跨 Year 延续，常规 Year-slot tail dummy 数量为 0；
  TS Segment 0 的 quota dummy 是不占 Year slot/SN 的私有链后继，见后文专节。
- `Y0-Y2` 用于建立跨 Year Three-Chain；从 `Y3` 开始使用正式交易 gate。
- 全 Year QC 屏障只要求本地收齐完整 barrier QC（稳态为 `P/P`），不等待当前 Year 自身 logical commit，也不等待后台执行。
- `Y3+` 空 bucket 时不提普通零交易块，等待 10 秒后由原 owner 提 timeout placeholder。
- `P` 可以在共识运行中变化；已经开始的 Year 使用不可变成员快照，扩缩容只影响安全边界后的新 Year。

```text
本地收齐 All P QCs of Year Y -> 获得启动 Year Y+1 的资格
稳态处理 B(S,Y)             -> logical commit B(S,Y-3)
```

#### 可变多主节点机制（浓缩版）

`olgrParallelLeaders` 现在表示启动默认 P、最小 P 和缩容下限。正常 validator 完整验证一个
256 笔、参与负载评估的 `REAL` proposal 后会立即请求增加一个 Segment；实际 P 高于默认值时，
只有连续 5 个完整 Year 都同时满足“所有普通 `REAL` 块交易数严格小于 20”和“该 Year 全部
真实 Segment 的出块交易总数严格小于 `P*20`”，才请求减少一个 Segment。NORMAL 模式的所有 Segment
都是普通 Segment；TS 模式下 Segment 0 的交易数只计入 Year 总量，不参加普通块 `<20` 检查，也不能触发扩容。

动态成员机制默认开启，可通过以下 JVM 参数为固定 P 对照实验关闭：

```text
-Dtsn.study.olgrDynamicMembershipEnabled=false
```

关闭后，`olgrParallelLeaders` 就是整轮实验固定的 P。成员 manager 仍生成相同的 YearLayout、bucket、
sequence 和 QC barrier，但不会观察满块或低负载条件，不会创建 JOIN/SHRINK/cooldown，也不会发送成员
notice/ACK。即使出现 256 笔满块也只按普通真实块提交，不扩容、不触发容量耗尽；低负载 Year 不累计
缩容 streak。运行摘要会输出 `OLGR_DYNAMIC_MEMBERSHIP_ENABLED=false`，成员事件 CSV 只有表头。

- 扩缩容及其后续 `COOLDOWN` 共用一把全局成员锁；锁期内的满块或低负载触发只记录、不排队，
  也不能触发反方向变更。
- fresh 扩容创建独立 `Segment Genesis -> Join D1 -> D2 -> D3` QC 链；四个块与触发 Year 相同，
  不占全局 sequence。D3 proposal 处理提交 Genesis，D3 QC 后新 Segment 加入下一 Year。
- 已有 dormant Segment 恢复时不重做 Genesis/dummy，直接延续原 highQC/lockedQC 和链内高度。
- 扩容在新 Segment 第一个正常 Year `N` 的完整 QC 屏障结束后进入 cooldown；`N` 不计数，
  后续 `N+1..N+10` 十个完整 Year 都禁止再次扩缩容，在 `N+10` 完整屏障后释放锁。
- 缩容先向全部 validator 发送真实网络 notice 并收齐 ACK；退出 Segment 从下一 Year 起停止打包，
  连续三个 Year 各提出一个不占 sequence、但参加屏障的 drain dummy。D3 QC 后进入 dormant，并从 D3 所在
  Year 的下一 Year 起再锁定十个完整 Year。
- cooldown 只禁止成员变化；正常 proposal、QC、Three-Chain commit、Year gate、Year 屏障和后台
  `Tcommit(n)` 都继续推进。锁期触发统一记录为 `SUPPRESSED_DURING_COOLDOWN`，解锁后不重放旧触发。
- drain D1-D3 不使用 QC 即提交特例，也不进入用户可见全局 sequence。它们可以留在退出 Segment 的
  私有 QC 链上等待未来恢复后的 Three-Chain，但不会阻塞其它 Segment 的连续提交前缀。

```text
NORMAL: 任一 REAL TxnCount == 256              -> P = P + 1
TS: 任一普通 Segment REAL TxnCount == 256      -> P = P + 1
P > DefaultP 且连续 5 个完整 Year 均满足：
  所有普通 REAL TxnCount < 20
  且 YearTotalTxnCount < P * 20                -> P = P - 1
普通 placeholder                                -> 当前 Year 不合格并清零连续计数
```

动态 owner 顺序可用 `-Dtsn.study.olgrDynamicLeaderIds=5,6,...` 指定；未配置时使用
`DefaultP+1..NUM_OF_NODES`。恢复 dormant 实例优先于新建实例；候选耗尽后再次遇到满块会 fail-fast。
TS 模式下 Segment 0 永远保留，所有动态 Segment 都是普通 Segment。
此外，TS Segment 0 不参与 256 扩容触发，也不接受“普通 REAL 小于 20”的逐块约束；但其实际出块交易数
仍计入 `YearTotalTxnCount`。任一普通 Segment 提出 placeholder 时，该 Year 不合格并清零连续低负载计数。

#### 每节点本地交易池与区块链交易池（浓缩版）

PBFT、HotStuff、ISSHotStuff 和 OLGR-BFT 的每个 `End` 都独立维护自己的 `TxnPool`。RAW 交易按真实
TCP/MPTCP 到达时刻分别入各节点本地池；proposal 比 RAW 更早到达时，交易只会导入当前接收副本的本地池。
同一个不可变 `Transaction` 对象可以被网络任务引用，但各节点的池成员、锁和清理状态彼此独立。

- proposal 和 QC 都不从本地池删交易；本地锁及全局 `transactionId` claim 负责阻止重复打包。
- 每个节点达到 local logical finality 时，只清理自己的 `TxnPool`、本地锁和来源台账，不远程修改其它节点。
- 只有区块原 proposer 本地 commit 时，才把交易写入全局 `BlockchainTransactionPool` 档案并释放全局 claim。
- `BlockchainTransactionPool` 只记录 leader-committed 交易，用于全局防重和诊断，不参与选交易、gate 或 pending 同步。
- 新 OLGR owner 晋升前已作为 validator 独立接收交易，晋升后直接读取自己的本地池，不从 leader1 同步。
- 一个 batch 的网络任务可共享不可变 payload 引用，但每条路径的发送占用、分片、ACK 和传播时延仍分别模拟。

#### 动态成员状态机（完整说明）

`-Dtsn.study.olgrParallelLeaders=<P>` 现在定义启动默认 P、最小 P 和缩容下限；实际 P 是当前
`realMembers.size()`。每个已经开始的 Year 都绑定不可变 `OLGRMembershipView`，其中分别保存
`realMembers`、`barrierMembers`、`sequenceMembers`、成员版本、owner 映射、sequence base 和 bucket
布局。扩缩容只能创建后续 Year 的新布局，绝不回写已经开始的 Year。

扩容状态机固定为：

```text
validator 完整验证 REAL(256 tx)
-> 取得全局 JOINING 锁，冻结触发 Year 之后的推进
-> 优先恢复最近 dormant Segment；否则按候选 owner 创建 fresh Segment
-> fresh: Segment Genesis -> Join D1 -> Join D2 -> Join D3，全部正常广播/投票/QC
-> 旧 Year barrier 完整且 D3 QC 形成
-> 在下一 Year 激活新 real member
-> 新 Segment 第一个正常 Year N 的完整 barrier 结束
-> 进入 COOLDOWN，正常推进 N+1..N+10
-> N+10 完整 barrier 结束后释放全局成员锁
```

fresh Genesis/D1-D3 与触发 Year 相同、交易数为 0，不属于 real/barrier/sequence members，也不占全局
SN。D3 proposal 处理通过 Three-Chain 提交 Segment Genesis。恢复 dormant Segment 时不重建 Genesis，
而是延续其原 highQC、lockedQC 和 `segmentChainHeight`；恢复后的第一个真实块允许 Year 跳跃，但 parent、
justifyQC 和链高度必须连续。

缩容状态机固定为：

```text
CurrentP > DefaultP
且连续 5 个完整 Year 都满足：
  1. 所有普通 Segment 都提出 REAL、TxnCount < 20
  2. 全部 realMembers 的实际出块交易总数 < CurrentP * 20
-> 取得全局 SHRINKING 锁，选择最近激活的动态 Segment
-> 通过真实网络向全部 validator 发送 notice 并收齐 ACK
-> 下一 Year 起移除其 real-member/bucket 职责
-> 后续三个 Year 分别提出 Drain D1 / D2 / D3
-> D3 QC 后 Segment dormant；设 D3 所在 Year 为 N
-> 进入 COOLDOWN，正常推进 N+1..N+10
-> N+10 完整 barrier 结束后释放全局成员锁
```

缩容负载按不可变 `OLGRMembershipView` 逐 Year 汇总，必须收齐该 Year 全部 `realMembers` proposal 后
才能评价。每个普通块的严格边界为 `0..19` 笔满足、`20` 笔不满足；任一普通块达到 20 就否决该 Year。
Year 总量等于 `P*20` 时同样不满足。TS 模式下 Segment 0 的交易数计入 Year 总量，但不参与普通块 `<20` 检查。
普通 Segment 出现 timeout placeholder 会使该 Year 不合格并清零 streak；TS placeholder 按 0 笔进入
Year 总量，但不能提供普通低负载条件。Year 不连续、成员版本变化或回到默认 P 同样清零。

drain Segment 不再打包交易；D1-D3 仍属于对应 Year 的 `barrierMembers`，所以其它 Segment 无需冻结，
Year 屏障却必须等待 drain QC。它们不属于 `sequenceMembers`，sequence 固定为 `-1`，不写入全局提交摘要
或 `BlockchainTransactionPool`。D1-D3 不采用“QC 即提交”；该 Segment 以后恢复时仍延续私有 parent/QC 链，
但 drain lifecycle 的提交状态不会占住用户可见的连续 SN。

`JOINING/SHRINKING/COOLDOWN` 共用一把锁。生命周期锁期分别写
`SUPPRESSED_DURING_JOINING/SHRINKING`，后续十个 Year 写 `SUPPRESSED_DURING_COOLDOWN`；触发均不排队，
锁期内不累计缩容 streak，释放后必须重新连续满足 5 个完整 Year。cooldown 的一个完整 Year固定定义为 manager 收齐当前
全部 real owner 的 barrier-complete 报告，不以某个 owner 最先进入下一 Year 为准。
候选 owner 可用 `-Dtsn.study.olgrDynamicLeaderIds=5,6,...` 指定；重复、越界或占用默认 owner 会启动
fail-fast，候选耗尽后再次出现满块同样 fail-fast。TS Segment 0 与默认启动 Segment 永不缩容。
TS 模式的负载参与集合只包含普通 Segment `1..P-1`；Segment 0 仍正常参加 proposal、QC、Year barrier
和 Three-Chain。Segment 0 的满块不扩容、低块不满足普通低负载条件，但其交易数仍参与 Year 总量上限。

#### 每节点本地交易池与 `BlockchainTransactionPool`（完整说明）

每个 `End` 复用已有的 `TxnPool`、`TxnSet`、本地 committed ID 索引、`lockedTxnPool` 和
`blockLockedTransactions`，独立维护自己的交易生命周期。真实交易仍通过 TCP/MPTCP 广播，所以不同节点
看到同一 RAW 的仿真时刻可以不同；任一节点的 commit 或删池都不会直接改变其它节点的本地集合。

- RAW 首次到达时加入接收节点自己的 `TxnSet/TxnPool` 并标记为 `RAW_ARRIVAL`。若副本先收到 proposal，
  proposal 中的交易只导入该副本本地池并标记为 `PROPOSAL_IMPORTED`；后续 RAW 到达只升级来源，不产生重复项。
- 交易进入 proposal 后仍保留在本地 `TxnPool`，同时进入本地锁和全局 `blockId/transactionId` claim。
  构块会排除本地 committed、本地锁、全局 claim 以及已经进入 `BlockchainTransactionPool` 的交易。
- HotStuff/ISS/OLGR 的 QC 和 PBFT commit-phase `2f` quorum 只标记区块 certified，不删除任何节点本地交易。
  每个节点仅在自己达到该块 logical finality 时，才从自己的池删除交易、清理本地锁并登记本地 committed ID；
  同时从仅用于 pending 幂等的 `TxnSet` 和 RAW observation ID 集合移除该交易。已提交 ID 使用紧凑位图，
  因此晚到 RAW 仍被拒绝，但 100 个副本不会永久复制大量 HashSet 条目。
- 如果本地 commit 节点就是 `block.getProposer()`，该节点还会把 `transactionId -> blockId`
  幂等写入全局 `BlockchainTransactionPool`，然后释放该 block 的全局 claim。全局档案使用紧凑的 primitive
  transactionId 索引，不保留第二份 Transaction 对象引用。普通副本先 commit 时不会写档案，
  也不会提前释放 claim；其它节点已有副本一直保留到它们各自 commit，但从 leader 归档后就不再可打包。
- `BlockchainTransactionPool` 不是 mempool。它不参与交易选择、Year/Epoch gate、bucket ownership 或动态 owner
  pending 同步；若同一 transactionId 被两个不同 committed block 归档，仿真器立即 fail-fast。
- 未 certified proposal 只有在协议显式调用 `abandonProposal(blockId)` 后才解开本地锁和全局 claim；certified
  proposal 禁止 abandon。`TRANSACTION_LOCK_TIMEOUT` 不再自动释放 claim，单纯等待超过 3 秒也不会让交易重入候选集。
- ISS/OLGR gate 从当前 owner 的本地池建立 RAW transactionId 快照。快照建立后，即使其它 owner claim 或某节点
  commit，同一 gate 集合也不倒扣；proposal-imported 交易不计入 RAW gate。
- late RAW 或旧 proposal 无法把已经归档的交易重新变成可打包交易。实验 reset 会同时清空所有节点本地池、
  本地 committed/lock/source 状态、全局 claim、certified block ID、gate 和 `BlockchainTransactionPool`。
- 一个 ingress batch 仍只创建一份不可变交易引用列表供多个网络任务使用。这只是 payload 内存优化，
  不共享目的节点的 `TxnPool` 状态，也不省略逐路径网络建模。

#### TimeSensitive 交易时间累计值

TimeSensitive 交易额外输出端到端“时间累计值”统计，但这项统计不会参与提案、投票、QC、Three-Chain、
交易池清理或 Year/Epoch 推进。它严格区分三个共识时间点：QC-ready、logical commit 与后台
`REPLICA_COMMIT_EXECUTE` 完成；本指标只采用最后一个事件。

- 起始时间是交易在 `BlockchainTransactionManager.emit(...)` 生成时的仿真时间。
- 上链时间是该交易所在区块由任一副本最先完成后台 `REPLICA_COMMIT_EXECUTE` 的时刻。后续副本完成同一
  区块不会重复计数；因此它不是 QC 时间、Three-Chain logical commit 时间、proposer 完成时间或全副本完成时间。
- 预计上链间隔由 `-Dtsn.study.timeSensitiveExpectedOnChainIntervalUs=<us>` 指定，默认严格阈值为
  `300,000 us`（300 ms）。实际延迟恰好 `300 ms` 贡献 `0`；只有 `latency > 300 ms` 时，才贡献该笔的
  **完整实际延迟**，不是只累计超额部分。
- 实验结束时，完成记录写入 `TimeSensitiveTransactionLatencySummary1.csv`；默认三十个等宽时间区间汇总写入
  `TimeSensitiveTransactionTimeCumulativeSummary1.csv`。每笔贡献按**生成时刻**而不是完成时刻归属区间；
  可通过 `-Dtsn.study.timeSensitiveLatencyIntervalCount=<n>` 覆盖区间数以重绘历史实验。
  实验停止前尚未完成后台执行的 TS 交易不贡献 `0`，而是单独记为 `UncommittedTimeSensitiveTxnCount`。
- `TimeSensitiveTransactionTimeCumulativeOverTime.py` 读取区间汇总并绘制柱状图，柱顶显示超时交易数；
  该图的纵轴是按生成区间累加的完整超时延迟值（ms），不是平均延迟或提交吞吐量。

当前已完成一轮 OLGR-BFT `NORMAL`、静态 `P=2` 的 100 节点 ExperimentB 基准运行（180 秒、交易流 2x、
最大块 256、处理 1x、seed `20260706`）：

```text
PBFToverDN_Visualization/output/
OLGRBFTNormalStaticP2BestEffortWaitLoad2xMaxBlock256Proc1xTimeSensitiveLatency500ms/
```

该运行以 `STOP_BY_TIME_180000000` 结束，记录 `19,227` 笔 TS 生成、`19,221` 笔首副本后台完成、
`6` 笔尾部未完成；`8,547` 笔严格超过 500 ms，完整延迟累计为 `14,692,222,298 us`。同目录包含新图
`OLGRBFT_NORMAL_StaticP2_TimeSensitiveTransactionTimeCumulativeOverTime.png`，以及配套的交易数量和
leader 1 共识时间分解图。

#### 四模式 TimeSensitive 超时累计值对比

为比较类型隔离与动态成员机制，已独立重跑一组统一 ExperimentB：初始 `P=2`、100 节点、180 秒、
`BEST_EFFORT_WAIT`、2x（`rateScale=40`）、最大块 `256`、处理 `1x`、seed `20260706`。所有新运行使用
30 个生成时刻区间（每段 6 秒）、500 ms 严格阈值、最早副本后台执行完成与完整延迟累计口径。该批次是
更改默认阈值前的历史结果；当前源码默认阈值已调整为 300 ms。

| 模式 | TS 超时笔数 | TS 时间累计值 | 动态成员结果 |
| --- | ---: | ---: | --- |
| Normal Static | 8,527 | 14,992,622,491 us | 固定 P=2 |
| Normal Dynamic | 131 | 72,045,720 us | 2→3→2 |
| TS Static | 0 | 0 us | 固定 P=2 |
| TS Dynamic | 0 | 0 us | 2→3→4→3→2 |

统一比较图、4 行实验总表和 120 行（4 模式 × 30 区间）复用明细位于：

```text
PBFToverDN_Visualization/output/
OLGRBFTTimeSensitiveLatencyComparisonP2Load2xMaxBlock256Proc1xIntervals30/
```

其中 `OLGRBFT_TimeSensitiveLatencyModeExperimentSummary.csv` 记录配置与每组总计数，
`OLGRBFT_TimeSensitiveLatencyModeIntervalSummary.csv` 保留每个 6 秒区间的原始聚合值，
`OLGRBFT_TimeSensitiveTimeoutCumulativeValue_Comparison.png` 以相同纵轴给出四面板比较。

TS quota dummy 链启用后，TS Static 与 TS Dynamic 已从独立目录重新运行；四模式图沿用已验证的 NORMAL
Static/Dynamic `Rerun2` 原始数据，并只替换为新机制的两组 TS 数据。新的可复用汇总目录为：

```text
PBFToverDN_Visualization/output/
OLGRBFTTimeSensitiveLatencyComparisonP2Load2xMaxBlock256Proc1xLatency300msTsQuotaDummyIntervals30Rerun2/
```

其四面板图 `OLGRBFT_TimeSensitiveTimeoutCumulativeValue_Comparison.png` 使用统一纵轴和 300 ms 严格阈值。
新 TS Static 完成 `19,222/19,227` 笔 TS 交易、TS Dynamic 完成 `19,223/19,227` 笔；两者严格超时数和
累计值均为 `0`。图的两组 NORMAL 面板分别保留 `9,720 / 15,229,687,309 us` 与
`1,369 / 504,539,102 us` 的历史 `Rerun2` 数据，便于在同一图中观察 quota dummy 后的 TS 差异。

#### TS 模式设计核心（浓缩版）

TS 模式在 OLGR-BFT 的并行 Segment 中划出一条 TimeSensitive 专用共识链：`Segment 0 / node 1`
只处理 TimeSensitive，其他 Segment 只处理普通交易。它的目标是隔离两类交易的打包竞争，
但不改变 OLGR-BFT 原有的跨 Year HotStuff 共识、全 Year QC 屏障和提交安全规则。

- TS 模式要求 `P>=2`；`Segment 0` 是唯一 TS Segment，`Segment 1..P-1` 是普通 Segment。
- bucket 0 是 TimeSensitive 专用桶，固定属于 Segment 0，不参与 rotation；普通 bucket 只在普通 Segment 间轮转。
- TS Segment 每个 Year 最多打包 `MAX_TRANSACTIONS_PER_BLOCK`（当前 256）笔；装不下的 TS 交易继续保留在专用桶，由后续 Year 的 TS Segment 继续打包，不丢弃，也不转给普通 Segment。
- `Y0-Y2` 仍用于建立跨 Year Three-Chain，并允许零交易 bootstrap；`Y3+` 某类 Segment 没有本类型交易时，等待 10 秒后由原 owner 提 timeout placeholder。
- 所有 Segment 仍共享同一个 Year；本地收齐当前 Year 的完整 barrier QC（稳态为 `P/P`）后，才获得进入下一 Year 出块策略的资格。
- TS 模式只改变交易分类和 bucket ownership，不改变 sequence、跨 Year parent/QC、`Y-3` logical commit、Year gate 阈值或 NonBlock `Tcommit(n)`。

```text
TimeSensitive -> 专用 bucket 0 -> Segment 0 -> 跨 Year 持续处理
普通交易      -> 普通 buckets  -> Segment 1..P-1
```

#### NORMAL / TS 交易路由模式

运行参数 `-Dtsn.study.olgrMode=NORMAL|TS` 在 JVM 启动时固定模式，默认是 `NORMAL`：

- `NORMAL`：所有 Segment 都是普通 Segment，完整保留原有 transaction-id bucket rotation。
- `TS`：要求 `P>=2`；`Segment 0 / node 1` 是唯一 TS Segment，只打包 TimeSensitive，
  `Segment 1..P-1` 只打包普通交易。
- TS 模式的 bucket 0 是 TimeSensitive 专用桶，固定属于 Segment 0，不参与 Year rotation。
- 普通交易只进入 bucket `1..P-1`，这些 bucket 只在普通 Segment `1..P-1` 间随 Year 轮转，
  永远不会进入 Segment 0。

```text
NORMAL:
bucket = transactionId mod P
ownerSegment = (bucket + year) mod P

TS:
TimeSensitive -> bucket 0 -> Segment 0
normal bucket = 1 + (transactionId mod (P - 1))
normal ownerSegment = 1 + ((bucket - 1 + year) mod (P - 1))
```

`P=2` 的 TS 映射因此固定为 `bucket 0 / Segment 0 = TimeSensitive`、
`bucket 1 / Segment 1 = normal`。`Y0-Y2` 仍允许零交易 bootstrap 块，但只要块中携带交易，
就必须遵守类型隔离；`Y3+` 某类 Segment 没有自己的交易时，继续等待 10 秒并由原 owner 提
timeout placeholder。leader 选交易、交易到达唤醒和 replica proposal 验证共用同一个路由器；
错误类型、错误 bucket 或越权 Segment proposal 都会被拒绝。

TS 模式不修改 Year gate：`BEST_EFFORT_WAIT` 仍按全局 RAW pending 统计 `P*10` 笔总交易、
`P` 笔 TimeSensitive 或 50 秒超时。它也不修改 sequence、跨 Year parent/QC、`Y-3`
Three-Chain、全 Year barrier QC 屏障和 NonBlock `Tcommit(n)`。

#### TS 配额完成后的私有 Dummy 链

从 `Y3` 起，TS `Segment 0 / leader 1` 的当年 `REAL` 区块一旦收到 quorum vote 并形成 QC，
该 QC 时刻就是 **TS Year quota completion time**。若下一 Year 的 `BEST_EFFORT_WAIT` gate 此时还未打开，
Segment 0 可以在自己的 HotStuff/QC 链上依次提出最多三枚 `TS_QUOTA_DUMMY`（D1-D3）：

- 每枚 dummy 都是同 Year、同 Segment 0 的空交易 proposal，正常广播、验证、投票和形成 QC；
  `sequenceNumber=-1`、`bucketId=-1`，并连续延伸上一枚已认证块的 `parent/QC/segmentChainHeight`。
- 它们只是私有 Three-Chain 后继，因而可以自然促进此前 TS `REAL` 的 logical commit；不是新的 Year
  配额、不是用户交易块，也不改变 `BEST_EFFORT_WAIT` 门槛。
- `TS_QUOTA_DUMMY` 不登记 Year QC，不属于 `realMembers`、`barrierMembers` 或 `sequenceMembers`，不占全局
  SN，不写 `HotStuffCommitSummary`、不写 `OLGRYearLaunchSummary`，也不参与交易 claim/lock、区块链交易池、
  满块计数或动态扩缩容负载判断。
- 下一 Year gate 在 D1-D3 中途打开时，不再提出后续 dummy；已广播的 in-flight dummy 仍须正常形成 QC，
  下一 Year 的 TS `REAL` 随后以最后认证 dummy 为 parent。gate 在下一枚 build-delay 期间打开时会释放该 dummy
  预留的 view，防止下一 Year `REAL` 因 view 重复而停滞。
- `Y0-Y2` bootstrap、NORMAL 模式、timeout placeholder、join dummy 和 drain dummy 都不会触发该机制。

每次 quota completion、dummy proposal/QC、gate 打开及停止原因均写入
`OLGRTSQuotaDummySummary1.csv`。`static1.json` 与 OLGR stop-state summary 还会记录启用状态、上限以及累计次数。

#### OLGR 出块策略速查（浓缩版）

- `BEST_EFFORT`
  - `Y0–Y2` 在前一 Year 全 QC 后直接提出真实块，允许零交易块；`Y0` 由 Genesis 直接启动。
  - `Y3` 起在本地收齐前一 Year 全部 `P` 个 QC 后立即打开下一 Year。
  - Year 打开后，每个 Segment owned buckets 至少有 `1` 笔可打包交易才提真实块。
  - bucket 为空时等待 `OLGR_SEGMENT_PROGRESS_TIMEOUT`（当前 10 秒），再由原 owner 自救并提出 timeout placeholder。
- `BEST_EFFORT_WAIT`
  - `Y0–Y2` 与 `BEST_EFFORT` 相同，绕过交易门槛并允许零交易真实块。
  - `Y3` 起在本地收齐前一 Year 全部 QC 后，等待总交易达到 `P*10`、时间敏感交易达到 `P`，或等待 50 秒。
  - Year 打开后不再使用 10 笔门槛；每个 Segment owned buckets 至少有 `1` 笔即可提真实块。
  - bucket 为空时等待 10 秒，再由原 owner 提 timeout placeholder。

两种模式都只把“前一 Year 全部 QC”作为同步前置条件，不等待前一 Year 自身 logical commit，
也不等待后台 `Tcommit(n)`。

#### OLGR 出块策略的两层结构（完整说明）

OLGR 把出块判断拆成两层：

```text
第一层：Year gate
决定本 owner 什么时候允许启动下一 Year

第二层：Segment proposal gate
Year 已打开后，决定本 owner Segment 什么时候真正提出 proposal
```

`Y0、Y1、Y2` 是建立跨 Year Three-Chain 的 bootstrap：`Y0` 由 Genesis 启动，`Y1/Y2`
分别等待前一 Year 全 QC，但三者都绕过交易门槛，bucket 为空时仍提出零交易真实块。

从 `Y3` 开始，`BEST_EFFORT` 在本地收齐前一 Year 全 QC 后立即打开 Year gate；
`BEST_EFFORT_WAIT` 则建立“全 QC 时 RAW 净待处理快照 + 等待期新增交易”的本地 Year gate：

```text
YearGateTxnCount >= CurrentP * BEST_EFFORT_WAIT_MIN_TRANSACTIONS
或 YearGateTimeSensitiveTxnCount >= CurrentP
或等待达到 BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME
```

proposal 被动导入的交易不计入 Year gate；其他 owner 更早执行 proposal、lock 或 claim，也不会从
已经建立的 gate 集合中扣除交易。每个 owner 独立维护自己的 gate，因此允许因交易和 QC 通告传播
产生短暂的 Year 打开时间差，不存在 node1 中央协调器。

Year gate 打开后，两种模式都使用相同的 Segment proposal gate：owned buckets 至少有 1 笔可打包交易
就立即提出真实块；bucket 为空时不提普通零交易块，而是等待当前默认 10 秒。超时后仍由该 Segment
固定 owner 自救，提出同 Year、同 Segment、同 sequence 的 timeout placeholder。placeholder 不携带交易，
但会正常广播、投票、形成 QC、参加全 Year QC 屏障和跨 Year Three-Chain。

```text
前一 Year 全 QC
!= 前一 Year 自身已经 logical commit

处理 Year Y proposal
-> 同 Segment Year Y-3 logical commit
```

因此等待前一 Year 自身 logical commit 会造成循环依赖，当前实现明确不增加该条件。

#### Segment、Year 与动态 owner

- 一个 Year 的正常打包者是该 YearLayout 中当前 `P=realMembers.size()` 个真实 Segment；
  `OLGR_PARALLEL_LEADER_COUNT` 只表示启动默认值和缩容下限。drain 期间 barrier 成员数会暂时为 `P+1`，
  sequence 成员数仍为 `P`。
- 每个真实 Segment 每个 Year 只产生 1 个正常块，即 `OLGR_YEAR_SIZE=1`；`OLGR_TAIL_DUMMY_LENGTH=0`，
  稳态不追加 ISS 式 tail dummy，join/drain lifecycle block 只在成员变化时出现。
- 不同 Segment 拥有独立 parent 链、view、highQC、lockedQC、投票收集器和 QC 状态，但共享同一个全局 Year 编号和 Year QC 屏障。
- 同一 Segment 的链状态不会在 Year 边界重建，而是跨 Year 持续存在。每次激活期间 owner 固定，
  manager 可在 Year 边界任命新 owner/Segment 或挂起动态 Segment。
- 默认 `P=4` 时，初始 `Segment 0..3` 分别由节点 `1..4` 负责；动态 Segment 使用稳定 segmentId 与独立 owner 映射。

成员从启动到当前 Year 都未变化时，动态 sequence 退化为原公式：

```text
sequenceNumber = year * P + segmentIndex + 1

P=4:
Year 0: SN 1, 2, 3, 4
Year 1: SN 5, 6, 7, 8
Year 2: SN 9, 10, 11, 12

Segment 0: 1 -> 5 -> 9 -> 13 -> ...
Segment 1: 2 -> 6 -> 10 -> 14 -> ...
```

成员变化后使用不可变 YearLayout：

```text
sequenceNumber = sequenceBase(Year) + sequenceMembers 中的索引 + 1
sequenceBase(Y+1) = sequenceBase(Y) + sequenceMembers(Y).size
```

`realMembers` 负责打包，`barrierMembers` 决定 Year QC 屏障，`sequenceMembers` 决定日志位置。
draining Segment 只属于 `barrierMembers`；fresh join Genesis/D1-D3 不属于三个集合。两类 lifecycle block
都不占全局 SN。

#### 跨 Year 链与 Y-3 logical commit

每个 OLGR 真实区块必须满足：

```text
block.segmentId == parent.segmentId
block.segmentChainHeight == parent.segmentChainHeight + 1
block.justifyQC.certifiedBlock == parent
```

正常连续活动 Segment 的 Year 必须递增 1；fresh join dummy 可与 Segment Genesis 同 Year，dormant
恢复的第一个真实块允许 Year 跳跃，但 parent/QC 和链内高度必须连续。实现会拒绝跨 Segment parent/QC、
错误成员版本、错误动态 SN、justifyQC 未认证 parent，以及稳态 OLGR tail dummy。Year 0 的特殊 parent 是共享 Genesis。

稳态、连续活动 Segment 中，当前 `findThreeChainCommittedBlock(...)` 的认证链是：

```text
B(S,Y)
  -> QC(B(S,Y-1))
  -> QC(B(S,Y-2))
  -> QC(B(S,Y-3))
```

因此稳态处理 Year `Y` proposal 时，同一 Segment 的 `Y-3` 区块达到 logical commit：

```text
Year 0 proposal -> 暂无可提交祖先
Year 1 proposal -> 暂无可提交祖先
Year 2 proposal -> commit Genesis
Year 3 proposal -> commit Year 0
Year 4 proposal -> commit Year 1
Year 5 proposal -> commit Year 2
```

这里的深度必须与代码保持同步。如果未来修改 `findThreeChainCommittedBlock(...)`，不能只修改文档中的
`Y-3` 公式。join/drain/resume 也使用同一个 Three-Chain 函数，但按 `segmentChainHeight` 数祖先：fresh D3
提交 Segment Genesis，dormant 恢复后的后继真实块逐步提交 drain dummy，不能强行套用 calendar Year 差值。

#### 分布式全 Year QC 屏障

OLGR 不设置节点 1 中央 Year 协调器，也不额外构造、签名或广播一张“全局 YearQC”。每个 Segment owner
先按正常 HotStuff 流程向全部 validator 广播 proposal、收齐 `2f+1` vote 并形成**自己的 Segment QC**；该 QC
形成的同一回调中，owner 先登记本地 QC，再通过 `OLGRBFTYearQcAnnouncementTask` 向该 Year 的全部其它
barrier owner 逐点通告。每个 owner 独立维护：

```text
Map<Year, Map<SegmentId, QC>>
```

因此这里通常口头所称的“YearQC”实际是**本地 Year barrier 已收齐**，而不是一份新的全局证书。设当前
`barrierMembers` 数为 `B`，每个 owner 将自己的 QC 发给其它 `B-1` 个 owner，稳态每 Year 共有
`B*(B-1)` 条跨 owner QC 通告；例如 `P=2` 时为 node 1 -> node 2 与 node 2 -> node 1 各一条。

`year-qc` 不是内存直传：它先经 `selectConsensusRoute(...)` 选 TCP/MPTCP 路径，再由
`dispatchConsensusTask(...) -> sendDataFragment(...)` 进入分片、路由、端口排队和传播仿真；到达目的 owner
后才进入 `handleYearQcAnnouncement(...)` 登记。当前该控制消息在网络层固定建模为
`DATA_SIZE_C=1024 bytes`；`QuorumCertificate` 作为任务内对象引用提供协议字段校验，但不按实际签名集合长度
序列化，也没有额外模拟逐签名验签/反序列化 CPU 成本。owner 对自己形成的 QC 只本地登记，不发送自环消息。

收到通告时会校验 certified block 类型、Year、Segment、sequence、owner、view、quorum voter 数量和链结构；
同一 Year/Segment 若出现认证不同区块的冲突 QC，会立即 fail-fast。

下一 Year 的必要同步前置条件是：

```text
当前 owner 本地已经获得 Year Y 的全部 barrier member QC
-> 当前 owner 才能进入 Year Y+1 的出块策略检查
```

该同步条件不检查 Year `Y` 是否 actual logical commit，不检查全局连续 commit sequence 是否跨过 Year `Y`，
也不等待 Year `Y-3` 的后台 `Tcommit(n)`。`Y0–Y2` 满足全 QC 后直接 bootstrap 出块；从 `Y3`
开始，还要根据 `BEST_EFFORT` 或 `BEST_EFFORT_WAIT` 执行 Year gate/Segment gate。稳态全部 Year `Y` QC
意味着所有 Segment 的 Year `Y` proposal 都已完成处理与 quorum vote，并且连续活动 Segment 的 `Y-3`
祖先都已具备 logical commit 证明；成员 lifecycle 块则按链内高度解释提交对象。

Year QC 通告占用真实网络资源，但当前不单独计入 `ConsensusTimeBreakdown` 的 `CommunicationTime`；等待它
到达的时间显示在图中的 `Uncounted`。本地 barrier 收齐后只在当前仿真时刻安排
`OLGRBFTStartYearTask(Y+1)`，表示 owner 获得进入下一 Year 策略检查的资格；它仍可能因
`BEST_EFFORT_WAIT` 的 Year gate 或本 Segment bucket 无可打包交易而暂不提出真实块。

“不同 Segment 处于相同 Year”的精确定义是：

- 没有任何 owner 可以在本地 Year `Y` barrier QC 集合不完整时启动 `Y+1`。
- Segment 不允许跳过 Year；`Y+2` 必须等待全部 Segment 的 `Y+1` QC。
- 所有正常 owner 最终按相同 Year 顺序推进，较快 Segment 不能长期领先。
- 允许 QC 通告网络传播造成短暂的 proposal 启动时间差，不要求四个 proposal 在同一微秒产生。

```text
Segment 0 QC(Y) --\
Segment 1 QC(Y) ---\
Segment 2 QC(Y) ----> each owner locally receives all P QCs -> evaluate local Y+1 policy
Segment 3 QC(Y) ---/
```

全 QC 屏障从 Year 0 开始始终生效，但交易策略在 bootstrap 与正式阶段之间切换：

```text
Genesis -> 直接开 Y0
全部 Y0 QC -> bootstrap Y1
全部 Y1 QC -> bootstrap Y2
处理 Y2 proposal -> Genesis logical commit
全部 Y2 QC -> Y3 起进入 BEST_EFFORT / BEST_EFFORT_WAIT
处理 Y3 proposal -> Y0 logical commit
```

#### Bootstrap、空 bucket 与 NonBlock commit

- `Y0-Y2` 是唯一允许普通零交易真实块的阶段。它们不使用 `BEST_EFFORT_WAIT` 的 Year 交易门槛，也不使用
  Segment 的 1 笔交易门槛；本地满足 Genesis/前一 Year 全 QC 条件后，owner 立即按 rotating bucket 选择最多
  `MAX_TRANSACTIONS_PER_BLOCK` 笔交易并构块，bucket 为空时构造零交易真实块。该块不是 dummy，也不是
  timeout placeholder，仍拥有正常 Year、sequence、proposal、vote 和 QC，并参与跨 Year Three-Chain。
- 从 `Y3` 开始，`BEST_EFFORT` 在前一 Year 全 QC 后立即开 Year gate；`BEST_EFFORT_WAIT` 还要等待
  `P*10` 笔总交易、`P` 笔时间敏感交易或 50 秒超时中的任一条件。Year gate 打开不等于立即产生 proposal：
  当前 Segment 的 owned buckets 至少有 1 笔可打包交易时，才构造普通真实块。
- `Y3+` 的 bucket 为空时不允许普通零交易真实块。原 owner 启动 `OLGR_SEGMENT_PROGRESS_TIMEOUT`
  （当前 10 秒）；若交易先到，则锁定 round 并构造真实块，若 timeout 先锁定 round，则由原 owner 提出
  `timeoutPlaceholder`。同一 Year/Segment 只能有一个胜出的 proposal。
- timeout placeholder 使用该真实 slot 原有的 Year、Segment 和 sequence，正常广播、投票、形成 QC、参加
  全 Year QC 屏障及跨 Year Three-Chain；它与 `Y0-Y2` 的零交易真实块通过 CSV 字段明确区分。
- NORMAL 模式按当前 YearLayout 执行 rotating bucket；TS 模式固定 bucket 0 给 Segment 0，其余 bucket
  只在当前普通 real members 间轮转。P 变化后的首个新布局会重新计算 pending 交易归属，不移动或复制 Transaction 对象。
- 同一 Year 中一个 bucket 只属于一个真实 Segment，同时继续使用 Year proposal ownership、global transaction
  claim 和 `BlockchainTransactionPool` leader-commit 档案防止重复交易。
- 交易 claim 不会在区块形成 QC 或等待超过 3 秒时释放。它只在原 proposer 本地 logical commit 并完成全局归档，
  或协议对尚未 certified 的 proposal 显式调用 `abandonProposal(blockId)` 时释放；当前 placeholder 在真实 proposal
  产生前参与 round 竞争，不会依赖自动超时释放一个已提出区块的 claim。
- proposal 处理仍按 `safeNode -> process justifyQC -> tryCommit -> send vote` 执行。一旦识别出 `B(S,Y-3)` logical commit，
  立即登记区块与交易、清理池和锁、写入 committed log 并推进连续 sequence；`REPLICA_COMMIT_EXECUTE`
  仍在后台模拟 `Tcommit(n)`，但不阻塞 vote、QC、Year 屏障或下一 Year，也不得在完成时重复登记 commit。

OLGR 的完整 Year 时序是：

```text
All P proposals of Year Y
-> all P quorum votes
-> all P QCs
-> distributed owners observe complete Year-QC set
-> if Y+1 is Y0-Y2 bootstrap: launch immediately
-> if Y+1 >= Y3 and BEST_EFFORT: open Year gate immediately
-> if Y+1 >= Y3 and BEST_EFFORT_WAIT: wait for P*10 / P time-sensitive / 50s
-> each owner waits for 1 owned-bucket transaction
-> real proposal, or owner timeout placeholder after 10s

During processing Year Y proposals:
Year Y-3 logical commit is triggered

Tcommit(Year Y-3) runs in background
and never blocks Year Y+1
```

#### OLGR 输出与统计口径

- `HotStuffCommitSummary*.csv` 的 OLGR 表头为：

```text
Height,Time,TxnCount,Year,SegmentId,SegmentType,BucketId,
TimeSensitiveTxnCount,NormalTxnCount,OLGRMode,MembershipVersion,
SegmentChainHeight,BlockKind,LifecycleEventId,RealP,BarrierCount
```

其中 Height 是全局连续 sequence；`BlockKind` 区分真实块、placeholder 和 lifecycle dummy，
`RealP/BarrierCount` 用于识别 drain 期间两类成员数不同的情况。
- `OLGRYearLaunchSummary*.csv` 的完整表头为：

```text
Year,Time,OwnerLeader,OwnerSegment,QcCount,RequiredQcCount,
CommittedAncestorYear,YearGateTxnCount,YearGateTimeSensitiveTxnCount,
CurrentPackableTxnCount,SelectedTxnCount,EmptyRealBlock,
TimeoutPlaceholder,GateReason,ProposalReason,OLGRMode,SegmentType,
AssignedBucketId,SelectedTimeSensitiveTxnCount,SelectedNormalTxnCount,
MembershipVersion,RealP,BarrierCount,SequenceBase,BlockKind,LifecycleEventId
```

- `CommittedAncestorYear` 在 Year 0、1 为空，Year 2 写为 `Genesis`，Year 3 起写入真实的 `Year-3`。
- `YearGateTxnCount` 和 `YearGateTimeSensitiveTxnCount` 记录 Year gate 打开时冻结的计数；
  `CurrentPackableTxnCount` 记录实际开始构块时当前 Segment 可打包的交易数。
- `EmptyRealBlock=true` 只表示 `Y0-Y2` 的零交易 `REAL` 块；timeout placeholder 和 drain dummy
  分别由 `TimeoutPlaceholder`、`BlockKind` 表示，不会伪装成普通空真实块。
- `GateReason` 使用 `GENESIS_BOOTSTRAP`、`FIRST_THREE_YEARS_ALL_QC`、`BEST_EFFORT_ALL_QC`、
  `TRANSACTION_THRESHOLD_READY`、`TIME_SENSITIVE_THRESHOLD_READY` 或 `GST_MINUS_10S_TIMEOUT_READY`。
- `ProposalReason` 使用 `BOOTSTRAP_DIRECT`、`SEGMENT_TRANSACTION_READY` 或
  `SEGMENT_PROGRESS_TIMEOUT_PLACEHOLDER`。除 Year 0 的 Genesis 启动外，Year 启动前必须在本地收齐前一 Year
  的完整 barrier QC；稳态为 `P/P`，drain 期间为 `(P+1)/(P+1)`。
- `OLGRMembershipEventSummary*.csv` 的表头为：

```text
EventId,Time,EventType,Phase,TriggerYear,TriggerSegmentId,TriggerBlockId,
TriggerTxnCount,OldP,NewP,MembershipVersion,ChangedSegmentId,OwnerNodeId,
LockState,Reason,AckCount,RequiredAckCount,YearReportCount,RequiredYearReportCount,
CooldownOrigin,CooldownBaselineYear,CooldownFirstProtectedYear,CooldownReleaseYear,
CooldownCompletedYears,CooldownRemainingYears,ShrinkStreak,RequiredShrinkYears,
LowNormalBlockThresholdExclusive,YearTotalTxnCount,YearTxnThreshold
```

该文件逐阶段记录锁取得、旧 Year 报告、notice/ACK、lifecycle QC、成员激活、`COOLDOWN_STARTED`、
十条 `COOLDOWN_YEAR_COMPLETED`、缩容 streak 的增加/重置、最终 `LOCK_RELEASED`、锁期抑制和容量耗尽前的诊断。
新增缩容诊断列追加在旧表头末尾，旧列顺序保持不变。
- `OLGRSequenceGapSummary*.csv` 的表头为：

```text
Time,MembershipVersion,Year,LastContiguousSequence,SmallestBufferedSequence,
BufferedCount,BlockingSegmentId,BlockingBlockKind,Reason
```

该文件记录正常 REAL/placeholder 全局序列中的最小阻塞 SN 和已缓冲提交。drain dummy 不占 SN，
因此不得再成为 dormant 后的永久序列缺口。
- `ISSProcessingRatioDiagnosis*.csv` 在旧列末尾追加默认/当前 P、当前 barrier 数、membershipVersion、
  join/shrink started/completed 次数和锁期 suppressed 次数，旧列位置不变。
- `static*.json` 输出启动快照，包括默认 P、启动时真实 P/barrier 数、初始 membershipVersion/event count、
  owner 候选配置、最大块交易数 `256`、扩容阈值 `256`、严格缩容普通块上界 `20`、缩容 Year 总量倍数 `20`、
  连续缩容 Year 数 `5` 和固定
  `OLGR_MEMBERSHIP_COOLDOWN_YEARS=10`；运行中的变化以成员事件、
  Year launch、commit 和诊断 CSV 为准。
- `ConsensusTimeBreakdown*.csv` 中协议名为 `OLGR-BFT`。NORMAL 稳态没有 tail dummy；fresh join Genesis/dummy
  和 drain dummy 出现时，会按 proposal 广播到 QC 的跨度进入 Dummy。TS quota dummy 是私有加速链，既不进入用户
  commit summary，也不混入这项 Year-slot dummy 统计。
- Year QC 通告不是区块 proposal/vote 广播，当前不计入 `CommunicationTime`；它造成的屏障传播等待自然进入图中的 `Uncounted`。
- `TxnCountOverTime.py` 按全局 Year 汇总 `P` 个 Segment；TS 模式还会在第一子图用不同颜色区分 TS Segment 0 与普通 Segment。
  OLGR 第一子图还会读取同轮 `OLGRMembershipEventSummary*.csv`，在每个 JOIN/SHRINK 的
  `LOCK_ACQUIRED` 时刻画扩容/缩容竖线，并标注 `P old->new` 和触发 Year。
  第三子图左轴比较 committed throughput 与全部交易流的 aggregate expected arrival rate；右轴叠加
  `Transaction arrival rate per flow` 紫色虚线，复现与 `BackgroundTrafficPoissonMean` 相同的基础值加高斯峰值模型。
- `ConsensusTimeBreakdownOverTime.py` 在 OLGR 可视化中只有 TS 模式默认测量 leader 2，其它 OLGR 模式默认测量 leader 1；非 OLGR 协议继续沿用既有角色聚合规则。
  新 CSV 直接使用 `SecondLeaderReplicaProcessProposalTime`，因此运行中动态扩容到 P>2 仍能精确测量 leader 2；
  旧的固定 P=2 CSV 才回退为总 proposal 处理减 leader 1 专属列。`--olgr-leader-id` 可显式覆盖默认值，
  TS 图标题会标明普通 Segment 1 / leader 2。

### ISSHotStuff 与 OLGR-BFT 对照

| 项目 | ISSHotStuff | OLGR-BFT |
|---|---|---|
| 并行单元 | Segment | Segment |
| 交易路由模式 | rotating buckets | `NORMAL` rotating buckets，或 `TS` 专用 Segment/bucket 0 |
| 正常 leader | 固定 owner | 每次激活期间固定 owner，P 可动态增减 |
| 轮次名称 | Epoch | Year |
| 每 Segment 真实 slot | 可配置 `ISS_SEGMENT_SIZE` | 固定 1 |
| Tail dummy | 固定 3 | 稳态为 0；成员变更使用 join/drain lifecycle dummy |
| 链作用域 | Epoch 内 Segment 链 | 同一 Segment 跨 Year 链 |
| 下一轮共识门槛 | 当前 Epoch 真实块 logical commit 并进入连续前缀 | 前一 Year 全部 `P` 个 QC；`Y3+` 再按模式打开 Year gate |
| 是否等待 actual logical commit | 等待前一 Epoch 真实块达到 logical commit | 不等待当前 Year actual logical commit |
| 是否等待 `Tcommit(n)` | 默认不等待 | 不等待 |
| 是否等待其它 Segment | 等全局 Epoch 连续前缀 | 等全部 Segment QC |
| 是否中央协调 | 否 | 否 |
| Bootstrap | 无 OLGR 式 bootstrap | `Y0-Y2` 绕过交易门槛，允许零交易真实块 |
| Year/Epoch 交易 gate | `BEST_EFFORT` 直接开；`BEST_EFFORT_WAIT` 等 `P*10`、`P` 笔时间敏感交易或 50 秒 | `Y3+` 使用相同三类门槛，P 取当前 YearLayout 的 real member 数 |
| 空 bucket | 等 progress timeout 后由 rescue leader 提 placeholder | `Y3+` 等 10 秒后由原 owner 提 placeholder |
| Three-Chain 补深 | 3 个 tail dummy | 后续真实 Year |
| 当前轮确认对象 | Epoch 内较早真实块 | 同 Segment `Y-3` |
| Segment 是否可长期领先 | Epoch 边界限制 | 全 Year QC 屏障限制 |
| 运行中扩缩容 | 不支持 | 普通 Segment 满 256 扩 1；连续 5 个 Year 均为全部普通 REAL `<20` 且 Year 总量 `<P*20` 时缩 1 |

## HotStuff / ISSHotStuff / OLGR-BFT / PBFT 本地处理时延模拟

这套模拟和网络传输时延是两层不同语义：

- 网络侧时延
  - 继续由当前的消息任务、链路带宽、路由和调度器决定。
- 本地处理时延
  - 额外模拟节点自己在 CPU / 本地执行层面消耗的时间。
  - 它不会替代网络传播，只会把“下一步协议动作”延后到本地处理完成之后。

当前统一采用“仅因果阻塞”语义：

- leader 必须先完成本地构块，才能广播 proposal / pre-prepare。
- replica 必须先完成本地 proposal 处理，才能发送 vote / prepare。
- HotStuff / ISSHotStuff 的下一轮 leader 必须先完成 QC 聚合，才能推进下一轮 proposal。
- 普通 HotStuff / PBFT 必须先完成本地 commit/执行，块才进入 finality、TxnPool 清理和统计输出。
- ISSHotStuff 在 3-chain 证明逻辑提交时立即登记交易并推进连续 sequence / 下一 epoch；commit/执行耗时仍在后台模拟，但不阻塞 epoch 周期。
- 对照实验可传 `-Dtsn.study.issCommitBlocksEpoch=true`，临时恢复“等待 commit/执行完成后才推进 epoch”的旧阻塞语义；默认值为 `false`。
- 这里不额外实现“同一节点所有共识事件共享一条 CPU 串行队列”。

相关配置全部集中在：

```text
simulator/src/main/java/TSNBlock/settings/SimulationConfiguration.java
```

关键开关和参数如下：

- `ENABLE_CONSENSUS_PROCESSING_SIMULATION`
  - 总开关，默认开启。
  - 关闭后，HotStuff / ISSHotStuff / PBFT 都回退到原先“本地处理时延视为 0”的旧语义。
- `ENABLE_PBFT_VOTE_PROCESSING_SIMULATION`
  - 只控制 PBFT `prepare/commit` 验票这类 `O(1)` 本地处理时延。
  - 即使它关闭，只要总开关开启，PBFT 的构块 / proposal 处理 / commit execute 仍然会继续生效。

统一阶段与公式如下：

- `LEADER_BUILD_BLOCK`
  - `base + per_tx * n`
  - 对应 leader 选交易、打包、计算哈希/Merkle root 等工作。
- `REPLICA_PROCESS_PROPOSAL`
  - `base + per_tx * n`
  - 对应 replica 验证 proposal、验证交易和相关证明。
- `LEADER_BUILD_QC`
  - `base + per_vote * q`
  - 只用于 HotStuff / ISSHotStuff。
  - `q` 固定取协议阈值票数 `quorumSize()`。
- `REPLICA_COMMIT_EXECUTE`
  - `n == 0 ? 0 : base + per_tx * n`
  - 对应 replica 本地执行/提交区块交易。
- `PBFT_REPLICA_PROCESS_VOTE`
  - 固定 `base`
  - 对应 PBFT replica 对 `prepare/commit` 投票做本地验票处理。

当前以下实际处理时延已被重新定义为新的“处理 `1x`”基准。历史换算上，它等于最初基准的
线性项 20 倍、常数项 40 倍；但今后提到处理 `2x`、`0.5x` 等倍率时，都以这里的新 `1x` 为基准，
不再回到最初历史参数计算：

```text
Leader build block:       4000 + 200 * n us
Replica process proposal: 2400 + 120 * n us
Leader build QC:           800 +  40 * q us
Replica commit/execute:   8000 + 600 * n us，n=0 时仍为 0
PBFT process vote:        1000 us
```

`static*.json` 会输出 `CONSENSUS_PROCESSING_BASELINE_LABEL="1x"`、`CONSENSUS_PROCESSING_LINEAR_SCALE=20`、
`CONSENSUS_PROCESSING_CONSTANT_SCALE=40` 以及上述各阶段的实际常数，方便确认实验运行口径。

协议差异如下：

- `HotStuff`
  - 模拟 leader 构块、replica 处理 proposal、next leader 聚合 QC、replica commit/执行四个阶段。
- `ISSHotStuff`
  - 继续自己维护 epoch/segment/slot/bucket 编排。
  - 但四个处理阶段全部复用 `HotStuffEnd` / `ElectEnd` 的共享时延框架，不单独复制第二套公式。
  - 识别 3-chain commit 后立即完成逻辑 finality、交易登记和连续提交推进；`REPLICA_COMMIT_EXECUTE` 继续作为后台任务运行，不再延迟下一 epoch。
- `PBFT`
  - 模拟 leader 构块、replica 处理 pre-prepare、replica 处理 prepare/commit 验票、replica commit/执行区块。
  - 不模拟 HotStuff 风格的 QC 聚合阶段。

零交易块规则固定为：

- 空块 / ISS tail dummy / timeout placeholder 的构块、proposal 处理、QC 聚合仍保留固定开销。
- 与交易数相关的线性项按 `0`。
- 零交易块的 `commit/执行` 开销固定为 `0`。

## ConsensusTimeBreakdown 统计口径

运行期会新增输出：

```text
ConsensusTimeBreakdown1.csv
```

表头固定为：

```text
Protocol,NodeId,IntervalIndex,IntervalStartTime,IntervalEndTime,LeaderBuildBlockTime,ReplicaProcessProposalTime,FirstLeaderReplicaProcessProposalTime,LeaderBuildQcTime,ReplicaCommitExecuteTime,PbftReplicaProcessVoteTime,ProcessingTime,ProposalBroadcastTime,PbftPrePrepareBroadcastTime,PbftPrepareBroadcastTime,PbftCommitBroadcastTime,CommunicationTime,DummyConsensusTime,DummyConsensusCount,ProcessingRatio,CommunicationRatio,DummyConsensusRatio,SecondLeaderReplicaProcessProposalTime
```

字段语义如下：

- `LeaderBuildBlockTime`
  - 本区间里 leader 构块阶段累计时间。
- `ReplicaProcessProposalTime`
  - 原始 CSV 中表示对应节点处理 proposal / pre-prepare 的累计时间。
  - ISS 主图使用所有非 owner leader 副本在该区间的平均值，不再使用主节点 self proposal 处理时间。
- `FirstLeaderReplicaProcessProposalTime`
  - 表示对应节点只处理“第一个 leader（节点 1）proposal”的累计时间，不包含另外三个 OLGR Segment 的 proposal。
  - OLGR 主图对节点 2..100 的该列取平均，准确表示针对第一个 leader 的 99 副本平均处理时间。
- `SecondLeaderReplicaProcessProposalTime`
  - 追加在旧 CSV 列末尾，表示对应节点只处理“第二个 leader（节点 2）proposal”的累计时间。
  - OLGR TS 主图对节点 1、3..100 的该列取平均；即使动态 P 临时大于 2，也不会混入其它动态 leader proposal。
- `LeaderBuildQcTime`
  - 本区间里 HotStuff / ISSHotStuff 下一轮 leader 聚合 QC 的累计时间。
- `ReplicaCommitExecuteTime`
  - 为兼容既有 CSV 表头而保留；当前统计口径下固定为 `0`。
  - commit/执行处理时延仍在协议仿真中真实生效，只是不计入 `ProcessingTime`；ISS 的该阶段还与 epoch 推进解耦。
- `PbftReplicaProcessVoteTime`
  - 本区间里 PBFT replica 处理 `prepare/commit` 验票的累计时间。
- `ProcessingTime`
  - `LeaderBuildBlockTime + ReplicaProcessProposalTime + LeaderBuildQcTime + PbftReplicaProcessVoteTime`。
  - 明确不包含 `ReplicaCommitExecuteTime`，因为 commit 不阻塞下一轮共识推进。
  - ISS tail dummy 的构块、proposal 处理和 QC 聚合也不计入；它们只进入独立 `DummyConsensusTime`。
  - ISS 主图中的 `LeaderBuildBlockTime`、`LeaderBuildQcTime` 取 owner leader 平均，`ReplicaProcessProposalTime` 取非主节点副本平均。
  - OLGR NORMAL 主图使用节点 1 的构块/QC/通信和其余 99 节点的 leader 1 proposal 处理平均；OLGR TS
    默认改用节点 2 的构块/QC/通信和其余 99 节点的 leader 2 proposal 处理平均。
  - 普通 HotStuff 的 leader 随 view 轮转：leader 构块、QC、proposal 广播跨所有节点求和，replica proposal 处理跨节点取平均，避免 leader 专属阶段被节点数稀释。
- `ProposalBroadcastTime`
  - HotStuff / ISSHotStuff proposal 广播的发送端占用时间。
  - ISS tail dummy proposal 广播不计入该列，避免与独立 `DummyConsensusTime` 重复归因。
- `PbftPrePrepareBroadcastTime`
  - PBFT `pre-prepare` 广播的发送端占用时间。
- `PbftPrepareBroadcastTime`
  - PBFT `prepare` 广播的发送端占用时间。
- `PbftCommitBroadcastTime`
  - PBFT `commit` 广播的发送端占用时间。
- `CommunicationTime`
  - 上面 4 类广播时间之和。
- `DummyConsensusTime`
  - ISS tail dummy，以及 OLGR fresh join Genesis/dummy、drain dummy 使用：从 owner leader 开始广播 lifecycle/dummy proposal，到该块 QC 聚合完成的端到端累计跨度。
  - 包含 dummy proposal 发送、网络传播、副本处理、dummy vote 返回、quorum 等待和 QC 聚合。
- `DummyConsensusCount`
  - dummy/lifecycle QC 在本区间完成的次数；正常 `ISS_DUMMY_TAIL_LENGTH=3` 时，每个完整 ISS Segment 应完成 3 次，OLGR 稳态则为 0。
- `ProcessingRatio`
  - `ProcessingTime / 当前区间总时长`
- `CommunicationRatio`
  - `CommunicationTime / 当前区间总时长`
- `DummyConsensusRatio`
  - `DummyConsensusTime / 当前区间总时长`。
  - 当前图按用户指定的阻塞因果口径，将它堆叠在 ProcessingRatio 和 CommunicationRatio 之后。
  - `Uncounted = max(0, 1 - ProcessingRatio - CommunicationRatio - DummyConsensusRatio)`；前三项超过 1 时保留超过 100% 的堆叠高度。

补充说明：

- 处理和通信 span 都会先裁剪到 `[0, BFT_STOP_TIME]`，再按和 10 个固定区间的 overlap 精确分摊。
- 这样跨区间的长处理任务或长广播发送，不会被粗暴地整段记进某一个桶。
- 等待交易足够的时间不会进入任何处理阶段列，也不会进入任何广播列。
- 因此图上的 `Uncounted = max(0, 1 - ProcessingRatio - CommunicationRatio - DummyConsensusRatio)`
  是一个刻意保留的剩余量，而不是统计缺失错误；OLGR 仅在动态 join/drain lifecycle 期间出现 Dummy，
  PBFT 和普通 HotStuff 的 `DummyConsensusRatio` 为 `0`。

## BFT 实验截止条件配置

当前 PBFT、HotStuff、ISSHotStuff 共用一套可配置的实验截止条件，配置位置在：

```text
simulator/src/main/java/TSNBlock/settings/SimulationConfiguration.java
```

相关字段如下：

- `ENABLE_BFT_STOP_BY_TIME`
  - 是否启用“按仿真时间停止”。
- `ENABLE_BFT_STOP_BY_HEIGHT`
  - 是否启用“按区块高度停止”。
- `ENABLE_BFT_STOP_BY_FULL_BLOCK_QC_COUNT`
  - 是否启用“累计形成满交易真实块 QC 后停止”；ExperimentC 专用。
- `BFT_STOP_TIME`
  - 时间截止值，单位与仿真器一致，当前默认 `60L * 60 * 1000 * 1000`，也就是 60 分钟的微秒级仿真时间。
- `BLOCK_STOP_HEIGHT`
  - 统一的区块高度截止值，当前默认 `1000`。

时间、高度和满块 QC 三个条件按 OR 组合，至少启用一个即合法。常用组合如下：

- `ENABLE_BFT_STOP_BY_TIME = true` 且 `ENABLE_BFT_STOP_BY_HEIGHT = true`
  - 表示“时间或高度任一满足就停止”。
- `ENABLE_BFT_STOP_BY_TIME = true` 且 `ENABLE_BFT_STOP_BY_HEIGHT = false`
  - 表示只按时间停止。
- `ENABLE_BFT_STOP_BY_TIME = false` 且 `ENABLE_BFT_STOP_BY_HEIGHT = true`
  - 表示只按高度停止。
- 时间和高度均为 `false`，`ENABLE_BFT_STOP_BY_FULL_BLOCK_QC_COUNT = true`
  - 表示只按满块 QC 数停止；这是 ExperimentC 的固定配置。

下面这种组合是非法的：

- 三个停止开关均为 `false`
  - 启动 BFT 实验时会直接报错并拒绝运行，避免实验没有明确上限。

说明：

- 这里的停止语义是 **OR**，不是 **AND**。
- “按高度停止”使用的是“任一共识节点本地已提交高度达到 `BLOCK_STOP_HEIGHT`”这一判定。
- 关闭“按高度停止”后，协议层也不会再继续把 `BLOCK_STOP_HEIGHT` 当作永远启用的硬编码提案上限，因此 HotStuff / PBFT / ISSHotStuff 可以真正只按时间运行。
- `BLOCK_STOP_HEIGHT` 已经安全合并了原先的 `END_BLOCK_HEIGHT` 和 `BFT_STOP_HEIGHT`：PoW 与 BFT 共用同一个高度字段，但只有 BFT 支持通过 `ENABLE_BFT_STOP_BY_HEIGHT` 关闭“按高度停止”。

## HotStuff / ISSHotStuff ProcessingRatio 根因实验

仓库新增了独立的高峰期根因诊断链路，目标是回答：为什么 HotStuff 在交易高峰时
`ProcessingRatio` 上升，而当前 `ISS_PARALLEL_LEADER_COUNT=1`、`ISS_SEGMENT_SIZE=1`
的 ISSHotStuff 反而下降。

运行命令：

```powershell
python PBFToverDN_Visualization\ISSProcessingRatioStudy.py --build --repetitions 3 --resume
```

脚本固定运行 `HS`、`ISS-P1-S1`、`ISS-P1-S4`、`ISS-P1-S10`、`ISS-P4-S1`、
`ISS-P4-S10` 六个组合，每个组合使用三个不同种子。每轮 JVM 都通过 system property
临时覆盖协议、segment size、并行 owner 数、种子和输出目录，不会改写源码里的默认配置。

可单独做短时 smoke：

```powershell
python PBFToverDN_Visualization\ISSProcessingRatioStudy.py --build --repetitions 1 --configs ISS-P1-S1 --smoke-seconds 30
```

运行期覆盖接口如下：

```text
-Dtsn.study.protocol=PBFT|HotStuff|ISSHotStuff|OLGRBFT
-Dtsn.study.issSegmentSize=1|4|8|10
-Dtsn.study.issParallelLeaders=1|4
-Dtsn.study.issCommitBlocksEpoch=true|false
-Dtsn.study.olgrParallelLeaders=<default/min P>
-Dtsn.study.olgrMode=NORMAL|TS
-Dtsn.study.olgrDynamicMembershipEnabled=true|false
-Dtsn.study.olgrDynamicLeaderIds=5,6,...
-Dtsn.study.blockConsensusMode=BEST_EFFORT|BEST_EFFORT_WAIT
-Dtsn.study.bestEffortEmptyBlockWaitTime=<microseconds>
-Dtsn.study.olgrSegmentProgressTimeout=<microseconds>
-Dtsn.study.enableBlockchainTransactionTraffic=true|false
-Dtsn.study.transactionTrafficEndTime=<microseconds, smoke only>
-Dtsn.study.transactionLoadMultiplier=<x>
-Dtsn.study.stopTime=<microseconds>
-Dtsn.study.seed=<long>
-Dtsn.study.outputDir=<path>
-Dtsn.study.runTag=<label>
```

每个 run 新增 `ISSProcessingRatioDiagnosis1.csv`。它不会改变旧的
`ConsensusTimeBreakdown1.csv`，而是补充：

- 固定处理成本、按交易线性成本、按票数线性成本。
- 真实 proposal、满块、tail dummy、真实 QC 和 segment 完成频率。
- proposal 广播到 quorum、quorum 到 QC、segment 尾链和 epoch gate 等待跨度。
- 全局唯一交易生成数、首次提交数和按时间积分得到的平均 pending backlog。

诊断处理时间严格满足：

```text
ProcessingTime = FixedProcessingTime
               + PerTransactionProcessingTime
               + PerVoteProcessingTime
```

所有时间任务跨区间时仍按 overlap 分摊。HotStuff 的 leader 构块/QC 跨轮转节点求和，
replica proposal 处理跨节点取平均；ISS 的构块/QC 对 owner leader 取平均，proposal
处理对非 owner replica 取平均。因此不会因简单除以 100 个节点而把 leader 工作错误稀释。

完整实验输出位于：

```text
PBFToverDN_Visualization/output/ISSProcessingRatioStudy/
```

主要结果包括：

```text
ISSProcessingRatioStudySummary.csv
ISSProcessingRatioRootCause.png
ISSProcessingStageDecomposition.png
ISSProcessingRatioStudyReport.md
```

其中 `DummyConsensusRatio` 是包含处理和通信的端到端重叠跨度。旧图仍按现有需求保留其
色块，新根因图只把它作为独立折线，不再与互斥的处理分解相加。

## 运行注意事项

这部分很重要，因为仓库里“任务名”和“真正启动的东西”并不完全一致。

### 1. `gradlew run` 默认不是主仿真器

`simulator/build.gradle` 里 `application.mainClass` 目前被设置成了：

```text
com.yourcompany.rl.RLEnvironmentServer
```

因此：

```powershell
.\gradlew.bat run
.\gradlew.bat runGrpcServer
```

默认都会启动 `RLEnvironmentServer`，而不是 `TSNBlock.simulator.Main`。

另外，`startSimulator` 这个 Gradle 任务当前只是依赖 `run`，所以它的名字虽然叫“startSimulator”，实际也不会启动 `TSNBlock.simulator.Main`。

### 2. Windows 命令行直接启动主仿真器

`Main.OUT_FILE_URI` 已经改为基于真实文件系统路径初始化，因此可以直接从 installDist 启动：

```powershell
java -Xmx16g "-Dfile.encoding=UTF-8" `
  -cp "simulator/build/install/simulator/lib/*" `
  TSNBlock.simulator.Main
```

需要独立输出目录时可以增加：

```text
-Dtsn.study.outputDir=<absolute path>
```

`RLEnvironmentServer` 仍是另一条独立入口；它依赖 RL 环境和调度解空间初始化，不能用来替代
`TSNBlock.simulator.Main` 运行本 README 中的 BFT 实验。

## RL / PPO 开发状态

当前 RL 代码链路包括：

- Java 侧
  - `RLEnvironmentServer`
  - `RLEnvironmentServiceImpl`
  - `MyJavaRLAlgorithm`
- Python 侧
  - `remote_env.py`
  - `train_agent.py`
  - `train_agent_PPO.py`

目前的状态可以概括为：

- gRPC 通信骨架已经写好
- `env.proto` 已定义
- Python 环境包装器已经存在
- 训练脚本已经开始分化为 RLlib 路线和 PPO 路线
- 但 PPO 主线尚未完成，Java 环境初始化和调度状态依赖也还没有完全处理好

如果你要继续补这部分，建议先把以下问题收敛：

1. `RLEnvironmentServer` 的初始化依赖
2. 调度解空间如何在没有完整仿真网络时安全构造
3. `train_agent_PPO.py` 与 `remote_env.py` 的观测/动作维度约定
4. Java 侧 reward/state 设计是否已经稳定

## 对读代码最有帮助的入口

建议按下面顺序阅读：

1. `TSNBlock.simulator.Main`
   - 看实验入口、构网逻辑、主循环和输出。
2. `TSNBlock.settings.SimulationConfiguration`
   - 看当前到底启用了哪些模式。
3. `TSNBlock.node.node.ElectEnd` / `PBFTEnd` / `HotStuffEnd`
   - 看共识终端抽象层，以及 PBFT / HotStuff 如何各自推进提案、投票和上链。
4. `TSNBlock.node.node.BENetDev` / `DNNetDev`
   - 看基础网络和 CQF 确定性网络的差异。
5. `TSNBlock.math.ScheduleAlgorithms.SMR3SchedulingNoQueue`
   - 看调度如何影响 PBFT 消息流。
6. `PBFToverDN_Visualization/P2E1.py`、`P2E2.py`、`P2E3.py`
   - 看实验结果最终是如何被整理和展示的。

## 许可证

本仓库保留了 SimBlock 演化而来的 Apache License 2.0 许可证文件，详见：

```text
LICENSE.txt
```
