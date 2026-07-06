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

- 默认共识算法是 `PBFT`。
  - `SimulationConfiguration.ALGO = "TSNBlock.node.consensus.PBFT"`
  - `BitcoinMode = false`
  - `PBFTMode = true`
- 共识终端节点已经分层为：
  - `ElectEnd`：共识类终端节点抽象基类
  - `PBFTEnd`：当前 PBFT 主实现
  - `HotStuffEnd`：Chain HotStuff 首版实现
- 默认网络拓扑和实验逻辑更偏向 PBFT + 调度 + 确定性网络的联合评估。
- `Main.main()` 当前默认执行的是 `ExperimentFour(30)`，也就是以 30 个节点为基础的模拟退火/调度实验，而不是最基础的整网传播实验。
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
  - 较老的主流程，包含多轮 epoch、日志输出以及早期 RL 集成尝试。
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
ExperimentFour(30);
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

这些脚本普遍假定你已经整理好了对应的实验输出目录，并且默认使用 `matplotlib` 的 `TkAgg` 后端。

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
