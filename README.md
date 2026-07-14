# TSNBlock

TSNBlock 是一个面向“区块链节点 + 网络设备 + 调度机制”联合建模的仿真器。项目由 SimBlock 演化而来，但当前代码主线已经明显转向 `PBFT over deterministic network` 这一研究场景：一方面仿真 PBFT 节点侧的提案、投票、提交和上链过程，另一方面把交换网络建模为基础尽力而为网络或带 CQF 机制的确定性网络，并在其上叠加消息调度、启发式优化和强化学习接口。

当前仓库名称以 `TSNBlock` 为准。代码里仍保留了部分历史命名，例如 `PBFToverDN_Visualization`、`PBFToverDN.iml`、`gPRCDemo` 注释和 SimBlock 遗留说明，但这些都不再代表项目的正式名称。

## 项目定位

TSNBlock 主要做三件事：

1. 区块链节点仿真
   - 当前默认主线是 `PBFT`。
   - 关键类是 `TSNBlock.node.node.ElectEnd`、`TSNBlock.node.consensus.PBFT`、`TSNBlock.node.task.PBFT*`。
   - 代码中仍保留 `ProofOfWork`、`ProofOfWorkEth`、`SampleProofOfStake` 等分支，但默认配置和实验入口已经基本围绕 PBFT 组织，其他分支大多处于历史遗留或未完成状态。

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

- 默认共识算法当前已切到 `ISSHotStuff`，用于直接运行 100 节点、60 分钟截止的 WAN BFT 长实验。
  - `SimulationConfiguration.ALGO = "TSNBlock.node.consensus.ISSHotStuff"`
  - `SimulationConfiguration.ISS_PARALLEL_LEADER_COUNT = 4`
  - `100` 表示整网副本规模，`4` 表示每轮真正参与 ISS owner 提案的并行主节点数，这两个概念不是同一个维度
  - `BitcoinMode = false`
  - `PBFTMode = true`
- 共识终端节点已经分层为：
  - `ElectEnd`：共识类终端节点抽象基类
  - `PBFTEnd`：当前 PBFT 主实现
  - `HotStuffEnd`：Chain HotStuff 首版实现
- 默认网络拓扑和实验逻辑更偏向 PBFT + 调度 + 确定性网络的联合评估。
- `Main.main()` 当前默认执行的是 `ExperimentZero()`，也就是当前配置对应协议的 100 节点 BFT 长实验入口。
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
  - 当前默认实验入口，已经合并原先的 100 节点 HotStuff 长实验逻辑，并扩展为 HotStuff / ISSHotStuff 共用的 100 节点 BFT 长实验入口。
  - 只跑 1 个 epoch，不再弹出实时图表窗口，默认走命令行/日志路径。
  - 运行前会临时把节点数设置为 `100`，并把背景流量数、区块链交易流量数同步到 `100`；实验结束后再恢复原配置。
  - epoch 级重置现在会同时清空节点内区块/交易状态、传播观测缓存，以及 `Block` / `Transaction` 的静态编号计数器，因此后续若重新开启多 epoch，也会从 `Block:0`、`Txn:0` 真正重新开始。
- `ExperimentOne(int numNodes)`
  - 在固定节点数下比较 4 种模式的区块共识时间及预测值。
- `ExperimentTwo(int epochNodes)`
  - 随节点数增长比较不同调度模式的预测有效性。
- `ExperimentThree(int epochNodes)`
  - 随节点数增长比较不同模式下的重传率。
- `ExperimentFour(int numNodes)`
  - 以启发式调度/模拟退火为主的实验。

当前 `main()` 默认只打开了：

```java
ExperimentZero();
```

如果要切换实验，需要直接修改 `simulator/src/main/java/TSNBlock/simulator/Main.java` 中 `main()` 里注释/取消注释的入口。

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
  - 读取 `HotStuffCommitSummary*.csv`，输出可复用到 HotStuff / ISSHotStuff 的峰值响应诊断图：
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
  - 对 `ISSHotStuff` 默认只平均 owner leaders `1..ISS_PARALLEL_LEADER_COUNT`，不把其它 replica 混进图里。
  - `ReplicaProcessProposalTime` 在主图中取所有非 owner leader 副本的平均值；各副本使用同一处理公式，不把 99 个副本时间相加。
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

## PBFT / HotStuff / ISSHotStuff 出块策略

当前工程里 `Block_Consensus_Mode` 主要控制“协议已经具备提出下一块的共识条件后，是否还要等待交易门槛”。
它不能统一解释成“所有协议都必须等上一块本地 commit 完成”，因为 PBFT、HotStuff 和 ISSHotStuff
推进下一轮的因果边界不同：PBFT 以本地提交完成为边界，HotStuff 以 QC 完成为 view 边界，
ISSHotStuff 默认以 3-chain 逻辑提交和连续 sequence 推进为 epoch 边界。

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

三种协议的具体语义如下。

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
                          commit/execute -> local finality / TxnPool cleanup / commit log
```

- `Tcommit(n)` 仍然真实生效，但只延迟该 committed block 的本地 finality、TxnPool 清理和 commit 统计；
  它可以与后续 view 的 vote、QC、构块和广播并行，不是 view barrier。
- `BEST_EFFORT`
  - QC 完成后，下一 view leader 只要至少有 `1` 笔可打包交易，就立即提出下一 view proposal。
- `BEST_EFFORT_WAIT`
  - QC 完成后，下一 view leader 等待以下三个条件中的任意一个满足，再提出下一 view proposal：
  - 等待时长达到 `BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME`
  - 可打包普通交易数达到 `BEST_EFFORT_WAIT_MIN_TRANSACTIONS`
  - 出现至少 `1` 笔时间敏感交易

### 3. ISSHotStuff

- `ISSHotStuff` 不是“`node1` 全局统一触发下一轮 epoch”。
- 当前实现采用“分布式、确定性的本地 epoch manager”语义：
  - 每个 owner leader 都会独立判断“前一轮 epoch 是否已经在本地连续交付完成”
  - 一旦本地判断成立，就由该 owner leader 决定自己负责的下一轮 segment 何时启动
  - 因为 leader 集、epoch/segment 映射、bucket 分配和 commit 前缀推进规则都是确定性的，所以不同节点会收敛到一致的启动顺序

#### 当前 NonBlock commit / epoch 语义

- 当前默认 `ISS_COMMIT_EXECUTION_BLOCKS_EPOCH=false`，也就是 commit/执行不阻塞 epoch。
- 当处理新 proposal 时，若共享 3-chain 规则识别出真实块 `A` 已经逻辑提交，则当前仿真时刻立即：
  - 调用 `receiveBlock(A)` 登记本地 finality；
  - 登记 `A` 携带的 committed transactions，清理 TxnPool 和交易锁；
  - 把 `A` 放入 ISS committed log，并通过 `advanceContiguousCommit()` 单调推进全局 sequence 前缀；
  - 连续前缀跨过 epoch 边界后，立即让下一 epoch 进入 `BEST_EFFORT / BEST_EFFORT_WAIT` 开闸逻辑。
- 原公式 `Tcommit(n) = n == 0 ? 0 : base + per_tx * n` 不会被删除；同一个块仍会创建
  `REPLICA_COMMIT_EXECUTE` 后台任务，但该任务结束时只释放 in-flight guard，不会再次登记交易、
  重复提交 sequence 或再次调度 epoch。
- 因此默认 ISS 时序是：

```text
3-chain commit(A) -> immediate logical finality / contiguous commit -> next-epoch gate
                 \
                  Tcommit(A) runs in background and does not block the epoch
```

- 仅做受控对照实验时，可以传入 `-Dtsn.study.issCommitBlocksEpoch=true` 恢复旧阻塞语义；
  此时必须等 `Tcommit(n)` 完成后才登记 finality 和推进连续 sequence / 下一 epoch。

- `BEST_EFFORT`
  - 若某个 `A+1` 轮 owner leader 在本地确认 `A` 轮 epoch 已经全部 commit，则立即启动自己负责的 `A+1` 轮 segment。

- `BEST_EFFORT_WAIT`
  - 若某个 `A+1` 轮 owner leader 在本地确认 `A` 轮 epoch 已经全部 commit，则先进入“下一轮 epoch 开闸等待”。
  - 这一层等待是 epoch 级门槛，不是单个 segment 各自单独凑够就启动。
  - 开闸计数采用“`A` 轮结束快照 + 启动前新增交易”的语义：
  - 先记录本地确认 `A` 轮全部 commit 时，本节点已经真实收到、且尚未最终提交的净待处理交易总数；
  - 之后直到本节点真正启动 `A+1` 前，新收到的真实交易继续累计进同一份计数；
  - 同一 `A+1` 轮里，其他 owner leader 更早 proposal / lock / claim 的交易，不会再把这个开闸计数扣掉；
  - 仅因为收到 proposal 而被动导入本地 `TxnPool` 的交易，不计入这份开闸计数；
  - 但等到 segment 真正 proposal 时，实际能打哪些交易仍然由 bucket / ownership / claim 规则决定，因此“开闸计数”和“真实单块打包数”不是同一个概念。
  - 满足以下三个条件中的任意一个后，该 owner leader 启动自己负责的 `A+1` 轮 segment：
  - 等待时长达到 `BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME`
  - 下一轮 epoch 的A轮结束时尚未进入本轮出块的交易总数达到 `ISS_PARALLEL_LEADER_COUNT * BEST_EFFORT_WAIT_MIN_TRANSACTIONS`
  - 下一轮 epoch 的A轮结束时尚未进入本轮出块的时间敏感交易总数达到 `ISS_PARALLEL_LEADER_COUNT`

- `ISS_PARALLEL_LEADER_COUNT`
  - 当前源码默认值为 `1`，实验脚本可以通过 `-Dtsn.study.issParallelLeaders=<P>` 临时覆盖。
  - 表示每轮并行 owner leader 的固定数量，也就是 README 里说的“多主节点数”。
  - 它不等于 `NUM_OF_NODES`；当前默认实验是“100 个共识节点，其中 1 个 ISS owner leader、99 个非 owner replica”。
  - 它同时决定：
  - 每轮有多少个 owner segment 并行启动
  - `BEST_EFFORT_WAIT` 下 ISS 的 epoch 级普通交易门槛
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
  - 表示当前 owner leader 启动这一轮 epoch 时，本节点“净待处理交易数”。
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

## HotStuff / ISSHotStuff / PBFT 本地处理时延模拟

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
Protocol,NodeId,IntervalIndex,IntervalStartTime,IntervalEndTime,LeaderBuildBlockTime,ReplicaProcessProposalTime,LeaderBuildQcTime,ReplicaCommitExecuteTime,PbftReplicaProcessVoteTime,ProcessingTime,ProposalBroadcastTime,PbftPrePrepareBroadcastTime,PbftPrepareBroadcastTime,PbftCommitBroadcastTime,CommunicationTime,DummyConsensusTime,DummyConsensusCount,ProcessingRatio,CommunicationRatio,DummyConsensusRatio
```

字段语义如下：

- `LeaderBuildBlockTime`
  - 本区间里 leader 构块阶段累计时间。
- `ReplicaProcessProposalTime`
  - 原始 CSV 中表示对应节点处理 proposal / pre-prepare 的累计时间。
  - ISS 主图使用所有非 owner leader 副本在该区间的平均值，不再使用主节点 self proposal 处理时间。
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
  - 仅 ISS tail dummy 使用：从 owner leader 开始广播 dummy proposal，到该 dummy QC 聚合完成的端到端累计跨度。
  - 包含 dummy proposal 发送、网络传播、副本处理、dummy vote 返回、quorum 等待和 QC 聚合。
- `DummyConsensusCount`
  - dummy QC 在本区间完成的次数；正常 `ISS_DUMMY_TAIL_LENGTH=3` 时，每个完整 segment 应完成 3 次。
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
- 因此 ISS 图上的 `Uncounted = max(0, 1 - ProcessingRatio - CommunicationRatio - DummyConsensusRatio)`
  是一个刻意保留的剩余量，而不是统计缺失错误；非 ISS 协议的 `DummyConsensusRatio` 为 `0`。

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
- `BFT_STOP_TIME`
  - 时间截止值，单位与仿真器一致，当前默认 `60L * 60 * 1000 * 1000`，也就是 60 分钟的微秒级仿真时间。
- `BLOCK_STOP_HEIGHT`
  - 统一的区块高度截止值，当前默认 `1000`。

三种合法组合如下：

- `ENABLE_BFT_STOP_BY_TIME = true` 且 `ENABLE_BFT_STOP_BY_HEIGHT = true`
  - 表示“时间或高度任一满足就停止”。
- `ENABLE_BFT_STOP_BY_TIME = true` 且 `ENABLE_BFT_STOP_BY_HEIGHT = false`
  - 表示只按时间停止。
- `ENABLE_BFT_STOP_BY_TIME = false` 且 `ENABLE_BFT_STOP_BY_HEIGHT = true`
  - 表示只按高度停止。

下面这种组合是非法的：

- `ENABLE_BFT_STOP_BY_TIME = false` 且 `ENABLE_BFT_STOP_BY_HEIGHT = false`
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
-Dtsn.study.protocol=HotStuff|ISSHotStuff
-Dtsn.study.issSegmentSize=1|4|8|10
-Dtsn.study.issParallelLeaders=1|4
-Dtsn.study.issCommitBlocksEpoch=true|false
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
