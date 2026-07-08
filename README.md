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

### 2. 当前 Windows 命令行验证到的已知问题

我在当前仓库状态下做过一次实际验证，发现：

- `TSNBlock.simulator.Main`
  - 通过命令行直接启动时，当前会在输出目录初始化阶段抛出 `URI is not absolute`。
  - 这和 `Main.OUT_FILE_URI` 的 Windows `file:` URI 构造方式有关。
- `RLEnvironmentServer`
  - 通过命令行直接启动时，当前会在静态初始化阶段抛出空指针异常。
  - 原因是 RL 相关调度/解空间对象依赖于已经初始化的网络状态，而 PPO / RL 主流程尚未完全收口。

这两个问题不影响你理解代码结构，但意味着 README 里的运行命令更接近“设计上的启动方式”和“当前工程入口映射”，而不是“所有入口都已经无条件可直接跑通”。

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
