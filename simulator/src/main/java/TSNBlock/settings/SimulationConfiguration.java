/*
 * Copyright 2019 Distributed Systems Group
 *
 * <p>Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package TSNBlock.settings;

import TSNBlock.node.node.protocol.OLGRBFTMode;

import java.io.*;

import static TSNBlock.simulator.Main.OUT_FILE_URI;
import static TSNBlock.simulator.Main.SimulationEpoch;

/**
 * The type Simulation configuration allows for specific simulation instance configuration.
 */
public class SimulationConfiguration {

    // TODO 共识模式。暂时只影响初始化和打印。
    public static final boolean BitcoinMode = false;
    public static final boolean PBFTMode = true;

    public static final int TIMECONSTANT = 1000;// 时间基数，注意该常数是个冗余设计，在当前时间基数下1表示microsecond // ns级仿真
    public static final int MAKEVOTEPROCESSDURATION = 0;// 终端序列化前的处理时延
    public static final int PROCESSVOTETRADEOFF = MAKEVOTEPROCESSDURATION;// 验证开销
    /**
     * 是否开启“共识节点本地处理时延”模拟。
     *
     * 这里强调的是“节点 CPU / 本地执行”的额外消耗，而不是网络传输或交换机排队：
     * 1. leader 构造区块；
     * 2. replica 处理 proposal；
     * 3. HotStuff / ISSHotStuff 的 leader 聚合 QC；
     * 4. replica commit/执行区块。
     *
     * 关闭后会回退到当前旧语义：
     * - 上述四类动作在业务层视角上都视为“立即完成”；
     * - 只保留现有的网络传播、交换机排队、ACK/RTO、共识状态机时序。
     */
    public static final boolean ENABLE_CONSENSUS_PROCESSING_SIMULATION = true;
    /**
     * 是否额外开启 PBFT 的“验票处理时延”模拟。
     *
     * 这个开关只控制 PBFT replica 处理 prepare / commit 投票本身的本地 CPU 开销；
     * 不影响 leader 构块、pre-prepare/proposal 处理、commit/执行区块这些公共阶段。
     *
     * 之所以拆成独立开关，是因为：
     * 1. HotStuff / ISSHotStuff 没有这一步；
     * 2. PBFT 有时只想补 leader/proposal/commit 的处理时延，不想再把 phase 2/3 的验票也打开。
     */
    public static final boolean ENABLE_PBFT_VOTE_PROCESSING_SIMULATION = true;

    /**
     * 当前本地处理时延被重新定义为新的“处理 1x”基准。
     *
     * 为保留实验可追溯性，下面两个 scale 仍记录它相对最初历史基准的换算值：
     * 线性项为历史 20 倍、常数项为历史 40 倍。但从本轮之后，用户所说的处理 1x
     * 就是这些实际数值；未来处理 2x/0.5x 都应相对此处的新 1x 计算，不再相对旧基准。
     */
    public static final String CONSENSUS_PROCESSING_BASELINE_LABEL = "1x";
    public static final long CONSENSUS_PROCESSING_LINEAR_SCALE = 20L;
    public static final long CONSENSUS_PROCESSING_CONSTANT_SCALE = 40L;
    /**
     * leader 构造区块的固定处理时延。
     *
     * 语义：每次 leader 真正开始“从交易池选交易、打包、计算 Merkle root/哈希并形成区块对象”时，
     * 至少要先消耗这段固定时间，然后再叠加按交易数线性增长的部分。
     *
     * 公式：
     * leader build block delay = BASE + PER_TX * n
     * 其中 n 是区块实际携带的交易数。
     */
    public static final long CONSENSUS_LEADER_BUILD_BLOCK_BASE_TIME = 100L * CONSENSUS_PROCESSING_CONSTANT_SCALE;
    /**
     * leader 构造区块时，每笔交易额外增加的线性处理时延。
     * 它与 BASE 一起构成 O(n) 的 leader 构块成本。
     */
    public static final long CONSENSUS_LEADER_BUILD_BLOCK_PER_TX_TIME = 10L * CONSENSUS_PROCESSING_LINEAR_SCALE;
    /**
     * replica 处理 proposal 的固定处理时延。
     *
     * 语义：proposal 消息到达后，replica 不会立刻投票；
     * 必须先完成“解析 proposal、检查元数据、准备执行 safeNode / QC 验证”等本地前置步骤。
     *
     * 公式：
     * replica process proposal delay = BASE + PER_TX * n
     */
    public static final long CONSENSUS_REPLICA_PROCESS_PROPOSAL_BASE_TIME = 60L * CONSENSUS_PROCESSING_CONSTANT_SCALE;
    /**
     * replica 处理 proposal 时，每笔交易额外增加的线性处理时延。
     * 它用于表达“验证交易合法性 / 哈希 / 业务规则”等 O(n) 成本。
     */
    public static final long CONSENSUS_REPLICA_PROCESS_PROPOSAL_PER_TX_TIME = 6L * CONSENSUS_PROCESSING_LINEAR_SCALE;
    /**
     * HotStuff / ISSHotStuff leader 聚合 QC 的固定处理时延。
     *
     * 语义：下一 view / 下一 slot 的 leader 在收齐阈值投票后，
     * 不能立刻推进后续 proposal，而是先消耗一段本地聚合开销。
     *
     * 公式：
     * leader build QC delay = BASE + PER_VOTE * q
     * 其中 q 固定取协议阈值票数 quorumSize()，不随迟到冗余 vote 继续增加。
     */
    public static final long CONSENSUS_LEADER_BUILD_QC_BASE_TIME = 20L * CONSENSUS_PROCESSING_CONSTANT_SCALE;
    /**
     * HotStuff / ISSHotStuff leader 聚合 QC 时，每张阈值投票额外增加的线性处理时延。
     */
    public static final long CONSENSUS_LEADER_BUILD_QC_PER_VOTE_TIME = 2L * CONSENSUS_PROCESSING_LINEAR_SCALE;
    /**
     * replica commit/执行区块的固定处理时延。
     *
     * 语义分协议解释：
     * - 普通 HotStuff 与 PBFT：达到提交条件后，先完成本地执行，再登记 finality、清理 TxnPool 和输出统计；
     * - ISSHotStuff：3-chain 已证明逻辑提交时立即登记交易并推进连续 sequence / 下一 epoch，
     *   本参数对应的执行耗时仍作为后台任务保留，但不再成为 epoch 周期的因果前置条件。
     *
     * 公式：
     * replica commit execute delay = (n == 0 ? 0 : BASE + PER_TX * n)
     *
     * 这里对零交易块特判为 0，是为了匹配当前实验要求：
     * - 空块 / dummy / timeout-placeholder 仍有构块、proposal、QC 的固定开销；
     * - 但“执行交易”这一步对零交易块来说不应再额外付费。
     */
    public static final long CONSENSUS_REPLICA_COMMIT_EXECUTE_BASE_TIME = 200L * CONSENSUS_PROCESSING_CONSTANT_SCALE;
    /**
     * replica commit/执行区块时，每笔交易额外增加的线性处理时延。
     * 这通常应显著大于 proposal 阶段的“验证交易”成本，用来表达执行比验证更重。
     */
    public static final long CONSENSUS_REPLICA_COMMIT_EXECUTE_PER_TX_TIME = 30L * CONSENSUS_PROCESSING_LINEAR_SCALE;
    /**
     * PBFT replica 处理 prepare / commit 投票的固定处理时延。
     *
     * 这里按当前需求只建模 O(1) 验票/更新本地计票状态的成本；
     * 不再引入 HotStuff 风格的 QC 聚合阶段。
     */
    public static final long PBFT_REPLICA_PROCESS_VOTE_BASE_TIME = 25L * CONSENSUS_PROCESSING_CONSTANT_SCALE;
    // 5000000pps中端企业级交换机/路由器=100000*50
    // 服务时间
    public static final int NETDEVPROCESSDURATION = 10;// TODO 仿真的服务时间不是多服务员模型 服务员应是进入时-1，完成时+1
    // 处理线程数
    public static final int NETDEVPROCESSTHREAD = 50;
    public static final double ToleranceProcessFactor = 0.5;//调度是处理余量
    public static final int INF = 999999 * TIMECONSTANT;// 无穷的常数
    public static int CYCLE = 150;// CQF Cycle
    public static int QueueProcessGuardTime_S = 0;//4 * NETDEVPROCESSDURATION;// 调度中处理时延的保护时间 平均值加上标准差NETDEVPROCESSDURATION
    public static final int RTT = CYCLE * 10;// 拥塞重传时间 应当是3条X2=6CYCLE，但是由于排队延长设为10个
    public static final double RTT_SAMPLE_NUM = 100;// CD系数 CD loss 会乘以这个值
	public static int RTO_RTTFactor = 5;// Should Be 3

    /**
     * The expected value of block generation interval. The difficulty of mining is automatically
     * adjusted by this value and the sum of mining power. (unit: depend on TIMECONSTANT)
     */
    public static final long INTERVAL = 1000 * 60 * TIMECONSTANT;// PoW出块间隔 1000*60;//1000*30*5;//1000*60*10;
    public static final int  PBFTBLOCKINTERVAL = 1000 * TIMECONSTANT;// PBFT出块间隔


    /**
     * MESSAGESCHEDULEDMODE     MESSAGESCHEDULEDMODE = true 代表启动应用层调度。
     */
    public static boolean MESSAGESCHEDULEDMODE = false;//  启动后，广播前会执行STA调度算法
    public static final boolean QUEUEPREDICTMODE = false;// 弃用 启动后，执行STA调度算法前会预测排队时间分布，并基于该时间分布进行调度
	public static boolean QSIMULATEDANNEALINGMODE = false;//启动后，会执行模拟退火算法
	public static boolean RPP = false;//启动后，会执行RPP-PBFT算法
	public static boolean SH_IteraTimeAssignMode = false;//启动后，采用单跳预测
    public static final String QUEUENETDEVMODE = "SINGLE";// 网络设备队列模式，"SINGLE"单队列，所有端口共用一个队列"PRIVATE"端口配备私有的队列
    public static final String MULTIQUEUENETDEV_SCHDECULE_MODE = "POLL";// 网络设备队列调度模式，"POLL"
	public static boolean ROUTING_TEXT_FILE_FLAG = false;
	public static boolean DEBUGGER_TEXT_FILE_FLAG = false;
	public static boolean NODE_CONSENSUS_TEXT_FILE_FLAG = false;
	public static boolean BLOCK_CONSENSUS_TEXT_FILE_FLAG = false;
	public static boolean RETRANSMISSION_TEXT_FILE_FLAG = false;
	public static boolean CONSENSUS_PRE_TEXT_FILE_FLAG = false;
	public static boolean OUT_JSON_FILE_FLAG = false;
	public static boolean STATIC_JSON_FILE_FLAG = false;
	public static boolean AGENT_TEXT_FILE_FLAG = false;

    /** 以下为PoW部分 暂时没用
     * PRINTOUT       Maybe flow-block
     * PRINTADDBLOCK  add-block  node's add-block event.Not for Network
     * PRINTGRAPH     Graph from nodes Network ,print to visualize,false can save storage
     * VERBOSE        every addOnChain tell in console
     * QUIET          margin of console.log come into quiet
     * MEMORYSAVEMODE maybe some memorysave operation
     * NOEXTRA        stop single Node Random Event ,to save some memory
     */
    public static final boolean PRINTOUT = false;
    public static final boolean PRINTADDBLOCK = false;
    public static final boolean PRINTGRAPH = false;
    public static final boolean ANALYSEWHOLEPROPAGATION = true;//false as default,case not ROM memory needed
    public static final boolean VERBOSE = true;//false as default,case not chaos
    public static final boolean QUIET = true;//true as default,case not chaos  well,it can't silent all
    public static final boolean MEMORYSAVEMODE = true;
    public static final boolean NOBANDWITTHREDUCTION = true;//true as default,not bandwidth reduction
    public static final boolean NOEXTRA = true;//true as default,not random crash
    public static final boolean INSISTMODE = true;
    public static final boolean VALIDBOOST = true;
    public static final boolean GIVEINNOTCOMPLAIN = true;//true as default,case not chaos
    public static final boolean INSISTNOTPROUD = true;//true as default,case not chaos
	public static final boolean HEIGHTEVERYNODE = false;//true as default,case not chaos

    //TODO adopt AllUncle
    public static final boolean GHOSTRELAYINV = false;//false as default,RELAY cost more resource

    /** 以下调试信息打印情况，设为true则打印信息
     *
     */
	public static final boolean ENABLE_DEBBUGER_LOG = false;//DEBBUGER_LOG 全局 debbuger日志
	public static final boolean ENABLE_HOTSTUFF_LOG = true;// HotStuff leader commit height log
    // ISS-HotStuff 把日志拆成“commit 摘要 / epoch 事件 / slot 细节”三层：
    // - commit 摘要继续复用 ENABLE_HOTSTUFF_LOG；
    // - epoch 事件默认保留，便于观察 owner leader 何时开闸下一轮；
    // - slot 细节默认关闭，避免 100 节点 60min 长跑时刷出海量逐 slot 日志。
    public static final boolean ENABLE_ISS_EPOCH_LOG = true;
    public static final boolean ENABLE_ISS_SLOT_LOG = false;
    // 网络启动期的 Connection / End ID / NetDev Spare 打印默认关闭；
    // 它们对 100 节点 ISS 长跑定位价值很低，但 stdout 成本很高。
    public static final boolean ENABLE_NETWORK_CONNECTION_LOG = false;
	public static final boolean ENABLE_CRWND_LOG = false;//停止CRWND更新
    public static boolean ENABLE_CONGESTION_WARNING = false;// 拥塞警告
    public static boolean ENABLE_RUNTASK_DEBUGGERLOG = false;// 执行任务
    public static boolean ENABLE_PUTTASK_DEBUGGERLOG = false;// 提起任务
    public static boolean ENABLE_CQF_DEBUGGERLOG = false;// CQF测试信息
    public static boolean ENABLE_CQF_QUEUE_DEBUGGERLOG = false;// CQF输入输出转移时的队列信息
    public static boolean ENABLE_CQF_WARNING = false;// 提起任务
    public static boolean ENABLE_HOP_MEASURE = false;// 比较调度和实际时间
    public static boolean ENABLE_End_Scheduling = false;// 节点实际发送时间
    public static boolean DeBug_SET = false;
    // SMR3Scheduling
    public static boolean ENABLE_SCHEDULED_PHASE_Debugger = false;// 调试调度的起始时间
    public static boolean ENABLE_preDDL_Alert = false;// CQF无法在一个周期内完成传输的超时提醒
    public static boolean ENABLE_TimePoint = false;// TimePoint计时
    public static boolean ENABLE_SCHEDULED_RESULT= false;// 打印调度结果
    public static boolean ENABLE_SCHEDULED_PRIORITY= false;// 打印调度优先级

    // QueueingLengthPrediction
    public static boolean ENABLE_PREDICTION_MEMORYUSED = false;// 预测时间的内存估计
    public static boolean ENABLE_PREDICTION_CONFIDENCE = false;// 预测时间的概率估计
    public static boolean ENABLE_PREDICTION_CQFQUEUE = false;// 预测时间的调试CQF队列
    public static boolean ENABLE_PREDICTION_MESSAGESHOW = false;// 预测时间的消息追踪

    // Agent
    public static boolean ENABLE_AGENT_OUTPUT = false;// 打印强化学习的Agent信息
    public static boolean ENABLE_Server_OUTPUT = false;// 打印JavaServer的信息

    /**
     * The constant HOPMEASURE_TEXT_FILE for 比较调度和实际时间.
     */
    public static PrintWriter HOPMEASURE_TEXT_FILE;
    static {
        if(ENABLE_DEBBUGER_LOG == false){
            ENABLE_CONGESTION_WARNING = false;// 拥塞警告
            ENABLE_RUNTASK_DEBUGGERLOG = false;// 执行任务
            ENABLE_PUTTASK_DEBUGGERLOG = false;// 提起任务
            ENABLE_CQF_DEBUGGERLOG = false;// CQF测试信息
            ENABLE_CQF_QUEUE_DEBUGGERLOG = false;// CQF测试信息
            ENABLE_CQF_WARNING = false;// 提起任务
            ENABLE_HOP_MEASURE = false;// 比较调度和实际时间
            ENABLE_End_Scheduling = false;// 节点实际发送时间
            DeBug_SET = false;
            // SMR3Scheduling
            ENABLE_SCHEDULED_PHASE_Debugger = false;// 调试调度的起始时间
            ENABLE_preDDL_Alert = false;// CQF无法在一个周期内完成传输的超时提醒
            ENABLE_TimePoint = false;// TimePoint计时
            ENABLE_SCHEDULED_RESULT= false;// 打印调度结果
            ENABLE_SCHEDULED_PRIORITY= false;// 打印调度优先级


            // QueueingLengthPrediction
            ENABLE_PREDICTION_MEMORYUSED = false;// 预测时间的内存估计
            ENABLE_PREDICTION_CONFIDENCE = false;// 预测时间的概率估计
            ENABLE_PREDICTION_CQFQUEUE = false;// 预测时间的调试CQF队列
            ENABLE_PREDICTION_MESSAGESHOW = false;// 预测时间的消息追踪

            // Agent
            ENABLE_AGENT_OUTPUT = false;// 打印强化学习的Agent信息
            ENABLE_Server_OUTPUT = false;// 打印JavaServer的信息
        }
        if(ENABLE_HOP_MEASURE){
			try {
				HOPMEASURE_TEXT_FILE = new PrintWriter(
						new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./MEASURE%d.txt",SimulationEpoch))))));
			} catch (IOException e) {
				throw new RuntimeException(e);
			}
		}
    }





    /**
     * The kind of routing table.
     */
    public static final String TABLE;
    /**
     * The consensus algorithm to be used.
     */
    // public static final String ALGO = "TSNBlock.node.consensus.ProofOfWork";
    // public static final String ALGO = "TSNBlock.node.consensus.ProofOfWorkEth";
    // public static final String ALGO = "TSNBlock.node.consensus.PBFT";
    /**
     * 默认协议仍是 HotStuff，但诊断脚本可以通过 -Dtsn.study.protocol=HotStuff|ISSHotStuff
     * 在“启动 JVM 之前”覆盖它。这里使用 system property 而不是运行中修改 ALGO，原因是：
     * 路由表、genesis 类型和节点反射构造都在类初始化阶段读取 ALGO；只有在 JVM 启动参数中
     * 提前确定协议，才能保证整轮实验从第一个对象开始就使用同一协议。
     */
    public static final String ALGO = resolveStudyProtocol();

    /**
     * 一轮诊断实验的统一随机种子。
     * 默认 20260706 与当前交易流基线一致；拓扑和 Main 中其它随机源从它加固定偏移派生。
     */
    public static final long EXPERIMENT_RUN_SEED = Long.getLong("tsn.study.seed", 20260706L);
    /** 当前 run 的人类可读标签，只进入日志/CSV/输出目录，不参与协议行为。 */
    public static final String STUDY_RUN_TAG = System.getProperty("tsn.study.runTag", "default");
    /** 可选独立输出目录；为空时继续写入 installDist/lib/output 等旧位置。 */
    public static final String STUDY_OUTPUT_DIR = System.getProperty("tsn.study.outputDir", "").trim();
    /** 仅供 smoke test 缩短仿真时间；未设置时固定为 -1，不覆盖 ExperimentA/B/C。 */
    public static final long STUDY_STOP_TIME_OVERRIDE = Long.getLong("tsn.study.stopTime", -1L);
    /** 受控高压 smoke 可提前停止新增交易，让已触发的成员生命周期在无新流量下排空。 */
    public static final long STUDY_TRANSACTION_TRAFFIC_END_TIME_OVERRIDE =
            Long.getLong("tsn.study.transactionTrafficEndTime", -1L);

    /**
     * ISS commit/执行是否重新成为下一 epoch 的阻塞前置条件。
     *
     * 默认 false 使用当前修复后的语义：3-chain 一旦证明逻辑提交，就立即登记交易、清理 TxnPool、
     * 推进连续 sequence number，并让下一 epoch 获得启动资格；Tcommit(n) 只在后台继续模拟。
     *
     * 仅在受控对照实验中通过 `-Dtsn.study.issCommitBlocksEpoch=true` 开启旧语义：
     * 必须等 REPLICA_COMMIT_EXECUTE 完成后才执行 finality 和 epoch 推进。该开关不改变 Tcommit(n)
     * 公式、交易负载、dummy 数量或网络模型，因此可用于单独测量 commit 阻塞造成的差异。
     */
    public static final boolean ISS_COMMIT_EXECUTION_BLOCKS_EPOCH = Boolean.parseBoolean(
            System.getProperty("tsn.study.issCommitBlocksEpoch", "false")
    );

    // ISS-HotStuff 最小版配置：每个 epoch 拆成多个 segment，并由固定数量的并行主节点并发推进。
    // 这里把字段名从 LENGTH 收口为 SIZE，是为了和论文里的 "segment size" 表述保持一致。
    // 当前按你的试验要求临时设为 1，表示“每个 segment 只有 1 个真实 slot”，
    // 后面再额外补 3 个 tail dummy 来满足 chained HotStuff 的提交深度。
    public static final int ISS_SEGMENT_SIZE = Integer.getInteger("tsn.study.issSegmentSize", 1);
    // 对当前这版 3-chain commit 实现，segment 最后一个真实 slot 想真正进入 commit，
    // 需要它后面再跟上 3 个连续提案：
    // real(last) <- dummy1 <- dummy2 <- dummy3
    // 这样在 dummy3 到达时，findThreeChainCommittedBlock(...) 才能把 real(last) 识别成可提交块。
    // 如果这里只给 2，则每个 segment 会稳定停在“最后一个真实 slot 尚未最终提交”，
    // 下一 epoch 也就永远无法按“前一 epoch 已完成”这一条件开闸。
    public static final int ISS_DUMMY_TAIL_LENGTH = 3;
    // ISS 每一轮并行参与真实请求提案的主节点数。
    // 当前按你的实验要求固定为 4，而不是运行期临时从“当前节点数”推导出来；
    // 这样 100 节点实验也会始终保持“4 个 owner leader + 其余节点做副本”的稳定语义。
    // 当前这轮实验临时切到 1，表示 ISS 只保留 1 个 owner leader / 1 个 owner segment。
    // 这样可以直接观察“取消并行 segment”后，对运行时间、TxnOverTime 和共识时间构成的影响。
    public static int ISS_PARALLEL_LEADER_COUNT = Integer.getInteger("tsn.study.issParallelLeaders", 1);
    // rotating bucketization 的 request-space bucket 数。
    // 默认仍取 ISS_PARALLEL_LEADER_COUNT，使“一个 owner segment 对一个主 bucket”的语义最直观；
    // 当未来 bucket 数大于 segment 数时，一个 segment 也能同时负责多个 bucket。
    public static int ISS_BUCKET_COUNT = ISS_PARALLEL_LEADER_COUNT;
    // ISS segment 在存在可处理请求却迟迟没有把当前 real slot 推进到链上时，触发救援 ⊥ 提案的超时时间。
    // 当前仿真器没有完整 new-view certificate，因此这里实现的是“轻量级 segment rescue timeout”。
    public static final long ISS_SEGMENT_PROGRESS_TIMEOUT = 10L * PBFTBLOCKINTERVAL;
    public static final String ISS_HOTSTUFF_LOG_PREFIX = "ISS-HotStuff";

    /**
     * OLGR-BFT 的 Year 与启动成员配置。
     *
     * OLGR_PARALLEL_LEADER_COUNT 是默认 P、最小 P 和缩容下限；运行时实际 P 由动态成员管理器维护。
     * 稳态没有 ISS tail dummy，但 fresh join/drain 会使用显式 lifecycle dummy，它们不改变
     * OLGR_TAIL_DUMMY_LENGTH=0 的“正常 Year 不补尾块”语义。
     */
    public static final int OLGR_YEAR_SIZE = 1;
    public static final int OLGR_TAIL_DUMMY_LENGTH = 0;
    public static final int OLGR_PARALLEL_LEADER_COUNT =
            Integer.getInteger("tsn.study.olgrParallelLeaders", 4);
    /**
     * 是否允许 OLGR 根据负载动态创建或挂起 Segment。
     *
     * 默认 true 保持现有动态成员行为。对照实验可在 JVM 启动时设置为 false；此时成员
     * manager 仍负责固定 YearLayout、sequence 和 barrier，但不会观察扩缩容触发条件。
     */
    public static final boolean OLGR_DYNAMIC_MEMBERSHIP_ENABLED = Boolean.parseBoolean(
            System.getProperty("tsn.study.olgrDynamicMembershipEnabled", "true")
    );
    /** 可选的动态 owner 任命顺序；空值由 manager 自动展开为 defaultP+1..NUM_OF_NODES。 */
    public static final String OLGR_DYNAMIC_LEADER_IDS =
            System.getProperty("tsn.study.olgrDynamicLeaderIds", "").trim();
    /** OLGR transaction routing mode is immutable for the lifetime of this JVM. */
    public static final OLGRBFTMode OLGR_MODE = OLGRBFTMode.parse(
            System.getProperty("tsn.study.olgrMode", "NORMAL")
    );
    public static final int OLGR_BUCKET_COUNT = OLGR_PARALLEL_LEADER_COUNT;
    /** TS mode reserves bucket 0, so only P-1 buckets carry normal transactions. */
    public static final int OLGR_TS_BUCKET_ID = 0;
    public static final int OLGR_NORMAL_BUCKET_COUNT =
            OLGR_MODE == OLGRBFTMode.TS ? OLGR_PARALLEL_LEADER_COUNT - 1 : OLGR_PARALLEL_LEADER_COUNT;
    /**
     * TS Segment 0 may append at most this many same-Year private dummy blocks after its REAL QC.
     * These blocks are deliberately not Year slots, barriers, or global sequence numbers.
     */
    public static final int OLGR_TS_QUOTA_DUMMY_MAX_COUNT = 3;
    /**
     * OLGR 在 Y>=3 的真实 Segment slot 等不到 owned-bucket 交易时使用的 owner 自救超时。
     * 默认与 ISS 一样为 10 秒；JVM 覆盖只用于受控实验和快速 smoke，不改变正式默认值。
     */
    public static final long OLGR_SEGMENT_PROGRESS_TIMEOUT = Long.getLong(
            "tsn.study.olgrSegmentProgressTimeout",
            ISS_SEGMENT_PROGRESS_TIMEOUT
    );
    public static final String OLGR_BFT_LOG_PREFIX = "OLGR-BFT";

    /**
     * 当前默认启用的 BFT 实验档位。
     *
     * 这里的设计目标不是“让 main 写死去跑哪个函数”，而是把实验入口选择也收口到配置里：
     * - `A`：基线长实验，10/30/50 分钟高斯窗口，60 分钟截止；
     * - `B`：短时高压实验，0.5/1.5/2.5 分钟高斯窗口，3 分钟截止，背景流关闭，默认使用新基准 2x。
     *
     * 当前按你的要求，默认实验配置固定为 `B`。
     */
    public static final String EXPERIMENT_PROFILE_A = "A";
    public static final String EXPERIMENT_PROFILE_B = "B";
    public static final String EXPERIMENT_PROFILE_C = "C";
    /** JVM-selectable profile; keeping B as the default preserves all existing runs. */
    public static final String SELECTED_BFT_EXPERIMENT_PROFILE = System.getProperty(
            "tsn.study.experimentProfile", EXPERIMENT_PROFILE_B
    ).trim().toUpperCase(java.util.Locale.ROOT);

    /**
     * 下面这组 DEFAULT_* 常量表示“ExperimentA 的新 1x 基线值”，也就是：
     * - 交易流采用旧 100x（rateScale=20.0），从现在起把它重新定义为新 1x；
     * - 背景流开启；
     * - 时间窗是 10min 稳态 / 30min 峰值 / 50min 回落 / 60min 结束。
     *
     * 之所以额外保留这一组默认值，而不是只保留当前可变字段，是为了：
     * 1. `ExperimentA` / `ExperimentB` / `ExperimentC` 的 profile 应用逻辑更清楚；
     * 2. finally 恢复配置时不需要依赖“上一次跑完时内存里碰巧是什么值”；
     * 3. 后续要新增 `ExperimentC` 时，也能明确知道“基线”到底是什么。
     */
    public static final boolean DEFAULT_ENABLE_BACKGROUND_TRAFFIC = true;
    public static final long DEFAULT_BACKGROUND_TRAFFIC_START_TIME = 0L;
    public static final long DEFAULT_BACKGROUND_TRAFFIC_STABLE_TIME = 10L * 60 * 1000 * 1000;
    public static final long DEFAULT_BACKGROUND_TRAFFIC_PEAK_TIME = 30L * 60 * 1000 * 1000;
    public static final long DEFAULT_BACKGROUND_TRAFFIC_RETURN_TIME = 50L * 60 * 1000 * 1000;
    public static final long DEFAULT_BACKGROUND_TRAFFIC_END_TIME = 60L * 60 * 1000 * 1000;
    public static final long DEFAULT_BFT_STOP_TIME = 60L * 60 * 1000 * 1000;
    public static final double DEFAULT_BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW = 0.2;
    public static final double DEFAULT_BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW = 1.2;
    /** 历史最初的 1x，仅用于记录新旧倍率换算，不再作为当前实验基准。 */
    public static final double LEGACY_BLOCKCHAIN_TRANSACTION_RATE_RATIO = 0.2;
    /** 新 1x 基准：等于历史 100x，即运行期 rateScale=20.0。 */
    public static final double TRANSACTION_LOAD_BASELINE_RATE_RATIO =
            LEGACY_BLOCKCHAIN_TRANSACTION_RATE_RATIO * 100.0;
    public static final double DEFAULT_BLOCKCHAIN_TRANSACTION_RATE_RATIO =
            TRANSACTION_LOAD_BASELINE_RATE_RATIO;

    /**
     * `ExperimentB` 的固定实验参数。
     *
     * 语义已经在需求里锁死：
     * - 背景流关闭；
     * - 0.5min 稳态 / 1.5min 峰值 / 2.5min 回落 / 3min 结束；
     * - 截止时间 3min；
     * - 旧 100x 已重新定义为新 1x；
     * - ExperimentB 默认使用新 2x，也就是旧 200x、运行期 rateScale=40.0；
     * - 倍率通过“每条交易流强度放大”实现，不增加交易流条数；
     * - `-Dtsn.study.transactionLoadMultiplier=<x>` 可覆盖 ExperimentB 的新基准倍率。
     */
    public static final boolean EXPERIMENT_B_ENABLE_BACKGROUND_TRAFFIC = false;
    public static final long EXPERIMENT_B_BACKGROUND_TRAFFIC_START_TIME = 0L;
    // 这里统一保留“分钟 * 60 * 1000 * 1000”的写法，便于直接从实验描述映射到仿真时间。
    // 例如 0.5min = 30s = 30 * 1000 * 1000us。
    public static final long EXPERIMENT_B_BACKGROUND_TRAFFIC_STABLE_TIME = 30L * 1000 * 1000;
    public static final long EXPERIMENT_B_BACKGROUND_TRAFFIC_PEAK_TIME = 90L * 1000 * 1000;
    public static final long EXPERIMENT_B_BACKGROUND_TRAFFIC_RETURN_TIME = 150L * 1000 * 1000;
    public static final long EXPERIMENT_B_BACKGROUND_TRAFFIC_END_TIME = 180L * 1000 * 1000;
    public static final long EXPERIMENT_B_BFT_STOP_TIME = 180L * 1000 * 1000;
    public static final double EXPERIMENT_B_BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW =
            DEFAULT_BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW;
    public static final double EXPERIMENT_B_BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW =
            DEFAULT_BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW;
    public static final double EXPERIMENT_B_TRANSACTION_LOAD_MULTIPLIER =
            positiveDoubleSystemProperty("tsn.study.transactionLoadMultiplier", 2.0);
    public static final double EXPERIMENT_B_BLOCKCHAIN_TRANSACTION_RATE_RATIO =
            TRANSACTION_LOAD_BASELINE_RATE_RATIO * EXPERIMENT_B_TRANSACTION_LOAD_MULTIPLIER;

    /**
     * ExperimentC: uniform 1XBase start, then +0.5XBase every 20 committed protocol cycles.
     * C always creates 100 blockchain transaction flows. The study's new base is therefore a total
     * offered load of 100 tx/s: rateScale 20.0 multiplied by 0.05 tx/s/flow gives 1 tx/s/flow.
     */
    public static final double EXPERIMENT_C_BASE_RATE_SCALE = TRANSACTION_LOAD_BASELINE_RATE_RATIO;
    public static final int EXPERIMENT_C_TRANSACTION_FLOW_COUNT = 100;
    public static final double EXPERIMENT_C_BASE_TOTAL_TX_PER_SEC = 100.0d;
    /** Poisson profile input before rateScale is applied. */
    public static final double EXPERIMENT_C_BASE_RATE_PER_FLOW_BEFORE_SCALE =
            EXPERIMENT_C_BASE_TOTAL_TX_PER_SEC
                    / EXPERIMENT_C_TRANSACTION_FLOW_COUNT
                    / EXPERIMENT_C_BASE_RATE_SCALE;
    /** Actual 1XBase arrival rate after rateScale is applied. */
    public static final double EXPERIMENT_C_UNIFORM_RATE_PER_FLOW_TX_PER_SEC =
            EXPERIMENT_C_BASE_TOTAL_TX_PER_SEC / EXPERIMENT_C_TRANSACTION_FLOW_COUNT;
    public static final int EXPERIMENT_C_FULL_BLOCK_QC_TARGET = positiveIntSystemProperty(
            "tsn.study.experimentCFullBlockQcTarget", 10
    );
    public static final int EXPERIMENT_C_CYCLE_INTERVAL = positiveIntSystemProperty(
            "tsn.study.experimentCCycleInterval", 20
    );
    public static final int EXPERIMENT_C_LOAD_STEP_TENTHS = positiveIntSystemProperty(
            "tsn.study.experimentCLoadStepTenths", 5
    );

    // 时变泊松背景流量。当前默认 profile 会在实验入口启动前显式应用，因此这里的字段设计成“可运行时覆写”。
	// 逐条日志默认关闭，避免大规模实验中 Background traffic emit / OuterEnd received 等调试输出刷屏。
	// 按同一个“均匀基础 + 单高斯峰值”的泊松模型生成。
    public static boolean ENABLE_BACKGROUND_TRAFFIC = DEFAULT_ENABLE_BACKGROUND_TRAFFIC;
    public static final boolean ENABLE_BACKGROUND_TRAFFIC_LOG = false;
    public static final double BACKGROUND_TRAFFIC_OUTER_FLOW_RATIO = 0.3;
    public static final int BACKGROUND_TRAFFIC_OUTER_END_COUNT = 1;
    public static long BACKGROUND_TRAFFIC_START_TIME = DEFAULT_BACKGROUND_TRAFFIC_START_TIME;
    public static long BACKGROUND_TRAFFIC_STABLE_TIME = DEFAULT_BACKGROUND_TRAFFIC_STABLE_TIME;
    public static long BACKGROUND_TRAFFIC_PEAK_TIME = DEFAULT_BACKGROUND_TRAFFIC_PEAK_TIME;
    public static long BACKGROUND_TRAFFIC_RETURN_TIME = DEFAULT_BACKGROUND_TRAFFIC_RETURN_TIME;
    public static long BACKGROUND_TRAFFIC_GAUSSIAN_SIGMA_TIME =
            (BACKGROUND_TRAFFIC_RETURN_TIME - BACKGROUND_TRAFFIC_PEAK_TIME) / 3;
    public static long BACKGROUND_TRAFFIC_END_TIME = DEFAULT_BACKGROUND_TRAFFIC_END_TIME;
    // BFT 实验的可配置截止条件：
    // 1. ENABLE_BFT_STOP_BY_TIME=true 时，达到 BFT_STOP_TIME 就停止；
    // 2. ENABLE_BFT_STOP_BY_HEIGHT=true 时，达到 BLOCK_STOP_HEIGHT 就停止；
    // 3. 两个都开时按 OR 语义处理，任一满足即停止；
    // 4. 两个都关会在实验启动前 fail-fast，避免长实验无限跑下去。
    public static boolean ENABLE_BFT_STOP_BY_TIME = true;
    public static boolean ENABLE_BFT_STOP_BY_HEIGHT = false;
    /** ExperimentC enables this third stop condition while deliberately disabling time and height. */
    public static boolean ENABLE_BFT_STOP_BY_FULL_BLOCK_QC_COUNT = false;
    public static long BFT_STOP_TIME = DEFAULT_BFT_STOP_TIME;
    public static int BLOCK_STOP_HEIGHT = 1000;
    // 注意：背景流的 base / gaussian peak 也必须做成可变字段。
    // 原因是 ExperimentB 虽然关闭背景流，但区块链交易流仍然复用同一套高斯时间窗；
    // 因此 profile 切换后，理论交易到达率曲线也必须同步变化。
    public static double BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW = DEFAULT_BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW;
    public static double BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW = DEFAULT_BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW;
    public static final int BACKGROUND_TRAFFIC_PAYLOAD_MEDIAN_BYTES = 8 * 1024;
    public static final int BACKGROUND_TRAFFIC_PAYLOAD_MIN_BYTES = 512;
    public static final int BACKGROUND_TRAFFIC_PAYLOAD_MAX_BYTES = 256 * 1024;
    public static final double BACKGROUND_TRAFFIC_PAYLOAD_LOGNORMAL_SIGMA = 1.0;
    public static final long BACKGROUND_TRAFFIC_RANDOM_SEED = EXPERIMENT_RUN_SEED;
    public static final boolean ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC = Boolean.parseBoolean(
            System.getProperty("tsn.study.enableBlockchainTransactionTraffic", "true")
    );
    public static final boolean ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC_LOG = false;
    public static double BLOCKCHAIN_TRANSACTION_RATE_RATIO = DEFAULT_BLOCKCHAIN_TRANSACTION_RATE_RATIO;
    public static final int BLOCKCHAIN_TRANSACTION_PAYLOAD_BYTES = 512;
    /**
     * 区块链交易流的批量广播窗口。
     *
     * 单位仍然沿用当前工程的“微秒级仿真时间”，因此 500ms = 500 * 1000。
     *
     * 语义固定为：
     * 1. 普通交易不会再“到 1 笔就立刻向所有节点广播”，而是先在 ingress 本地累计；
     * 2. 若窗口内出现时间敏感交易，则会立刻 flush 当前批次；
     * 3. 时间敏感 flush 完成后，下一轮窗口从“flush 时刻”重新开始计时；
     * 4. 若该值 <= 0，则回退为旧语义：普通交易逐笔立即广播。
     *
     * 之所以把它集中放在 SimulationConfiguration，而不是写死在 Manager 里，
     * 是因为接下来我们需要直接对照：
     * - 0ms：旧逐笔广播基线；
     * - 500ms：首个批量广播版本；
     * - 更大的窗口：进一步压缩任务数时的性能收益。
     */
    public static final long BLOCKCHAIN_TRANSACTION_BATCH_BROADCAST_INTERVAL = 500L * 1000L;

	public static final String OUTER_END_ROUTING_TABLE = "TSNBlock.node.routing.EndCoreTable";


    static {
        if(ALGO.equals("TSNBlock.node.consensus.PBFT")
                || ALGO.equals("TSNBlock.node.consensus.HotStuff")
                || ALGO.equals("TSNBlock.node.consensus.ISSHotStuff")
                || ALGO.equals("TSNBlock.node.consensus.OLGRBFT")) {
            TABLE = "TSNBlock.node.routing.EndCoreTable";
        }
        else{
            TABLE = "TSNBlock.node.routing.BitcoinCoreTable";
        }
    }
    /**
     * The kind of routing table.
     */
    // public static final String HOPTABLE;//为什么TABLE变量可以这么使用？
    /**
     * 是否为节点之间的连接启用 MPTCP 多子流。
     *
     * false 表示当前实验使用普通单路径 TCP：每个对端只创建一个 TCP 连接，
     * 不再根据 TS/HBW/Basic 子流的空闲程度切换发送路径。需要特别注意，关闭
     * MPTCP 只改变“使用几条传输路径”，不会取消 MTU 分片、1Gbps 发送端串行化、
     * 链路传播、交换机排队、ACK 或 RTO 重传。
     */
    public static final boolean PeerMPTCPMode = false;

    /**
     * 是否让 CWND、RWND 与 BytesInFlight 限制 TCP/MPTCP 的发送。
     *
     * false（当前实验默认）：发送分片不再因为端到端发送窗口不足而等待，ACK 仍用于
     * 取消 RTO，丢包仍可触发重传；物理接口带宽、发送时隙和网络设备队列仍然生效。
     * true：恢复发送前的有效窗口检查，并在发送/ACK 时维护 BytesInFlight。
     *
     * 该开关和 PeerMPTCPMode 相互独立：前者控制“窗口是否节流”，后者控制“是否多路径”。
     */
    public static final boolean ENABLE_TCP_SEND_WINDOW_CONSTRAINT = false;
    public static final int Basic_LSP_ReceiverPort = 8080;// Best Effort路径
    public static final int TS_LSP_ReceiverPort = 8081;// 低时延路径的接收端口过滤规则
    public static final int HBW_LSP_ReceiverPort = 8082;// 高带宽路径的接收端口过滤规则
    public static final int CWND_DEFAULT = 100;// 高带宽路径的接收端口过滤规则
    // public static final String Network_Topology = "Dense";// 初始交换机之间直接构成普通网络
    // public static final String Network_Topology = "MPLS";// MPLS分层网络
    public static final String Network_Topology = "WAN";// WAN是与Dense/MPLS同级的广域网拓扑，不复用Dense直连逻辑
	// “Network_Topology="WAN"”的逻辑，每初始的交换机直连一个End，而不是一个交换机有多个End，每初始的交换机随机连接到几个边缘路由器上，这些边缘路由器可以连接多个初始的交换机
    // WAN默认按“多个初始交换机挂到少量边缘路由器，再汇聚到Gateway”的层次构网。
    public static final int WAN_EDGE_ROUTER_COUNT = 3;
    public static final int WAN_EDGE_ATTACHMENTS_PER_SWITCH = 1;
    public static final int WAN_EDGE_EXTRA_RANDOM_LINKS = 1;
    // 100节点实验中初始交换机数量可能增多，按该上限自动扩展边缘路由器，避免16端口交换机被随机挂满。
    public static final int WAN_EDGE_MAX_INITIAL_SWITCHES_PER_EDGE = 12;
    public static final long WAN_TOPOLOGY_RANDOM_SEED = EXPERIMENT_RUN_SEED + 1L;
    public static final int MPTCP_Start_Port = 8080;// 8080-1 8081-2 Port-Priority

    public static final String DNNETDEV = "TSNBlock.node.node.DNNetDev";// DNNetDev
	public static final String BENETDEV = "TSNBlock.node.node.BENetDev";// DNNetDev
	public static final String DNNETDEVTABLE = "TSNBlock.node.routing.DNNetDevCoreTable";// 别再配置文档外修改！
	public static final String BENETDEVTABLE = "TSNBlock.node.routing.BENetDevCoreTable";// 别再配置文档外修改！

    public static final int BANDWIDTH = 1000 * 1000000 / 8;//千兆带宽 最小帧长度64字节
    public static final int SENDVOTEBANDWIDTH = 1000 * 1000000 / 8;// 终端发送带宽
    public static final int PORTQUEUESIZE = 16;// 参考H3C H3C IE4320-10S L2工业以太网交换机主机 8
    public static final int PORTQUEUELENGTHLIMIT = INF;// 没有参考
    public static final boolean ENABLE_OUTPUTPORT_CONGESTION = false;// 是否考虑输出队列拥塞
    public static final boolean ENABLE_INPUTPORT_CONGESTION = true;// 是否考虑输入队列拥塞
    public static final int MTU = 1500 ;//1500字节 https://info.support.huawei.com/info-finder/encyclopedia/zh/MTU.html
    public static final int MSS = MTU-40 ;//1500字节 https://info.support.huawei.com/info-finder/encyclopedia/zh/MTU.html
    public static final boolean MTUMode = true ;// 是否考虑MTU
    public static final int MPLS_Delay = 10;//2公里的线
	public static final int MPLS_HBW_Delay = 25;//5公里的线
    public static final int Internetwork_Delay = 100;//20公里的线
    public static final int MTU_TRANSMISSION_1Gpbs = 12;// 12
    public static final int MTU_TRANSMISSION_10Gpbs = 2;// 1.2
    public static final int MTU_TRANSMISSION_40Gpbs = 1;// 0.3
    public static final int MTU_TRANSMISSION_100Gpbs = 0;// 0.12
    // public static final String Block_Consensus_Mode = "FIXED_SIZE";// TODO累积大小出块
    // public static final String Block_Consensus_Mode = "BEST_EFFORT";// 达成共识后如果有可以打包的一笔交易才出块，否则会一直等，等待到GST-10s时出一个空快，GST暂定60s。
    public static final String Block_Consensus_Mode = resolveBlockConsensusMode();// 默认 BEST_EFFORT_WAIT，可由 JVM 属性覆盖。
	// public static final String Block_Consensus_Mode = "FIXED_INTERVAL";// 周期出块
    // BEST_EFFORT/BEST_EFFORT_WAIT 的交易驱动等待窗口：GST 暂定 60s，空块兜底时间为 GST-10s = 50s，时间单位按微秒级仿真换算。
    public static final long BEST_EFFORT_GST_TIME = 60L * 1000 * 1000;
    public static final long BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME = Long.getLong(
            "tsn.study.bestEffortEmptyBlockWaitTime",
            BEST_EFFORT_GST_TIME - 10L * 1000 * 1000
    );
    // BEST_EFFORT_WAIT 的批量阈值：普通交易累计到 X 笔才提案；TimeSensitive 交易不受该阈值限制。
    public static final int BEST_EFFORT_WAIT_MIN_TRANSACTIONS = 10;
    // 区块链交易流中 TimeSensitive 交易的默认比例，只影响出块等待，不改变网络路由优先级。
    // 这里恢复到关闭前的实验比例 0.05，便于直接观察“普通流 + 时间敏感流”共同作用下的开闸行为。
    public static final double TIME_SENSITIVE_TRANSACTION_RATIO = 0.05;
    /**
     * TimeSensitive 交易从生成到首次副本完成 commit/execute 的预计上链间隔。
     * 默认 300 ms；延迟严格大于该值时，时间累计值才计入完整实际延迟；单位为仿真微秒。
     */
    public static final long TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US = Long.getLong(
            "tsn.study.timeSensitiveExpectedOnChainIntervalUs", 300L * 1000L
    );
    /**
     * TimeSensitive 延迟图与汇总使用的等宽生成时刻区间数。
     * 默认 30 个区间可把 3 分钟 ExperimentB 细分为每段 6 秒；保留 JVM 覆盖以便历史
     * 10 区间结果仍可按其原始口径重绘，而不会把旧 CSV 和新实验数据混在一起。
     */
    public static final int TIME_SENSITIVE_LATENCY_INTERVAL_COUNT = Integer.getInteger(
            "tsn.study.timeSensitiveLatencyIntervalCount", 30
    );
    public static final int EndMTUTransmissionDelay = MTU_TRANSMISSION_1Gpbs;
    public static final int NetDevMTUTransmissionDelay = MTU_TRANSMISSION_10Gpbs;
    public static final int MPLS_OutBound_NetDevMTUTransmissionDelay = MTU_TRANSMISSION_40Gpbs;// MPLS外接带宽
    public static final int MPLS_InBound_NetDevMTUTransmissionDelay = MTU_TRANSMISSION_40Gpbs;// MPLS内网带宽



    /**
     * The number of nodes participating in the blockchain network.
     */
    //TODO revert
    public static int NUM_OF_NODES = 10;//00;//600;//800;//6000;
    // ISS 的并行主节点数当前固定为 4，不再默认跟随 NUM_OF_NODES。
    // 这里只保留 bucket 默认值与并行主节点数对齐，避免未来改主节点数时忘记同步默认 bucket 数。
    static {
        ISS_BUCKET_COUNT = ISS_PARALLEL_LEADER_COUNT;
    }
    public static int BACKGROUND_TRAFFIC_FLOW_COUNT = NUM_OF_NODES;
    public static int BLOCKCHAIN_TRANSACTION_FLOW_COUNT = NUM_OF_NODES;
    public static int L = 1;//主节点序号
    public static int NUM_OF_CANDIDATE = 8;//候选节点数
    public static int NUM_OF_MPLS_DEV = 4;//3LER+1CORE

    /**
     * 捕获“当前实验 profile 可能改写的动态配置”快照。
     *
     * 这里不把 NUM_OF_NODES / FLOW_COUNT 这些也塞进来，是因为它们属于 `Main` 实验入口本身的运行期覆写；
     * 而本快照只负责恢复“ExperimentA / ExperimentB / ExperimentC` 这类 traffic/time profile 字段。
     */
    public static final class DynamicExperimentConfigurationSnapshot {
        public final boolean enableBackgroundTraffic;
        public final long backgroundTrafficStartTime;
        public final long backgroundTrafficStableTime;
        public final long backgroundTrafficPeakTime;
        public final long backgroundTrafficReturnTime;
        public final long backgroundTrafficGaussianSigmaTime;
        public final long backgroundTrafficEndTime;
        public final long bftStopTime;
        public final boolean enableBftStopByTime;
        public final boolean enableBftStopByHeight;
        public final boolean enableBftStopByFullBlockQcCount;
        public final int blockStopHeight;
        public final double backgroundTrafficBaseRatePerFlow;
        public final double backgroundTrafficGaussianPeakRatePerFlow;
        public final double blockchainTransactionRateRatio;

        private DynamicExperimentConfigurationSnapshot(
                boolean enableBackgroundTraffic,
                long backgroundTrafficStartTime,
                long backgroundTrafficStableTime,
                long backgroundTrafficPeakTime,
                long backgroundTrafficReturnTime,
                long backgroundTrafficGaussianSigmaTime,
                long backgroundTrafficEndTime,
                long bftStopTime,
                boolean enableBftStopByTime,
                boolean enableBftStopByHeight,
                boolean enableBftStopByFullBlockQcCount,
                int blockStopHeight,
                double backgroundTrafficBaseRatePerFlow,
                double backgroundTrafficGaussianPeakRatePerFlow,
                double blockchainTransactionRateRatio
        ) {
            this.enableBackgroundTraffic = enableBackgroundTraffic;
            this.backgroundTrafficStartTime = backgroundTrafficStartTime;
            this.backgroundTrafficStableTime = backgroundTrafficStableTime;
            this.backgroundTrafficPeakTime = backgroundTrafficPeakTime;
            this.backgroundTrafficReturnTime = backgroundTrafficReturnTime;
            this.backgroundTrafficGaussianSigmaTime = backgroundTrafficGaussianSigmaTime;
            this.backgroundTrafficEndTime = backgroundTrafficEndTime;
            this.bftStopTime = bftStopTime;
            this.enableBftStopByTime = enableBftStopByTime;
            this.enableBftStopByHeight = enableBftStopByHeight;
            this.enableBftStopByFullBlockQcCount = enableBftStopByFullBlockQcCount;
            this.blockStopHeight = blockStopHeight;
            this.backgroundTrafficBaseRatePerFlow = backgroundTrafficBaseRatePerFlow;
            this.backgroundTrafficGaussianPeakRatePerFlow = backgroundTrafficGaussianPeakRatePerFlow;
            this.blockchainTransactionRateRatio = blockchainTransactionRateRatio;
        }
    }

    /**
     * 记录当前动态实验配置，供实验入口在 finally 中恢复。
     */
    public static DynamicExperimentConfigurationSnapshot captureCurrentDynamicExperimentConfiguration() {
        return new DynamicExperimentConfigurationSnapshot(
                ENABLE_BACKGROUND_TRAFFIC,
                BACKGROUND_TRAFFIC_START_TIME,
                BACKGROUND_TRAFFIC_STABLE_TIME,
                BACKGROUND_TRAFFIC_PEAK_TIME,
                BACKGROUND_TRAFFIC_RETURN_TIME,
                BACKGROUND_TRAFFIC_GAUSSIAN_SIGMA_TIME,
                BACKGROUND_TRAFFIC_END_TIME,
                BFT_STOP_TIME,
                ENABLE_BFT_STOP_BY_TIME,
                ENABLE_BFT_STOP_BY_HEIGHT,
                ENABLE_BFT_STOP_BY_FULL_BLOCK_QC_COUNT,
                BLOCK_STOP_HEIGHT,
                BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW,
                BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW,
                BLOCKCHAIN_TRANSACTION_RATE_RATIO
        );
    }

    /**
     * 恢复先前快照下的动态实验配置。
     *
     * 这样 `ExperimentA()` / `ExperimentB()` / `ExperimentC()` 即使未来要在同一 JVM 内连续跑多轮，
     * 也不会把上一个实验 profile 的流量窗口和强度泄漏到下一轮。
     */
    public static void restoreDynamicExperimentConfiguration(DynamicExperimentConfigurationSnapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        ENABLE_BACKGROUND_TRAFFIC = snapshot.enableBackgroundTraffic;
        BACKGROUND_TRAFFIC_START_TIME = snapshot.backgroundTrafficStartTime;
        BACKGROUND_TRAFFIC_STABLE_TIME = snapshot.backgroundTrafficStableTime;
        BACKGROUND_TRAFFIC_PEAK_TIME = snapshot.backgroundTrafficPeakTime;
        BACKGROUND_TRAFFIC_RETURN_TIME = snapshot.backgroundTrafficReturnTime;
        BACKGROUND_TRAFFIC_GAUSSIAN_SIGMA_TIME = snapshot.backgroundTrafficGaussianSigmaTime;
        BACKGROUND_TRAFFIC_END_TIME = snapshot.backgroundTrafficEndTime;
        BFT_STOP_TIME = snapshot.bftStopTime;
        ENABLE_BFT_STOP_BY_TIME = snapshot.enableBftStopByTime;
        ENABLE_BFT_STOP_BY_HEIGHT = snapshot.enableBftStopByHeight;
        ENABLE_BFT_STOP_BY_FULL_BLOCK_QC_COUNT = snapshot.enableBftStopByFullBlockQcCount;
        BLOCK_STOP_HEIGHT = snapshot.blockStopHeight;
        BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW = snapshot.backgroundTrafficBaseRatePerFlow;
        BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW = snapshot.backgroundTrafficGaussianPeakRatePerFlow;
        BLOCKCHAIN_TRANSACTION_RATE_RATIO = snapshot.blockchainTransactionRateRatio;
    }

    /**
     * 返回当前配置选择的实验标签，供 `main()`、日志和 static 配置快照统一复用。
     */
    public static String currentSelectedExperimentLabel() {
        validateSelectedExperimentProfile();
        if (EXPERIMENT_PROFILE_A.equals(SELECTED_BFT_EXPERIMENT_PROFILE)) {
            return "ExperimentA";
        }
        return EXPERIMENT_PROFILE_B.equals(SELECTED_BFT_EXPERIMENT_PROFILE) ? "ExperimentB" : "ExperimentC";
    }

    /**
     * 校验当前实验档位是否合法。
     */
    public static void validateSelectedExperimentProfile() {
        if (!EXPERIMENT_PROFILE_A.equals(SELECTED_BFT_EXPERIMENT_PROFILE)
                && !EXPERIMENT_PROFILE_B.equals(SELECTED_BFT_EXPERIMENT_PROFILE)
                && !EXPERIMENT_PROFILE_C.equals(SELECTED_BFT_EXPERIMENT_PROFILE)) {
            throw new IllegalStateException(
                    "Invalid experiment profile selection: "
                            + SELECTED_BFT_EXPERIMENT_PROFILE
                            + ", supported values are " + EXPERIMENT_PROFILE_A + ", "
                            + EXPERIMENT_PROFILE_B + " or " + EXPERIMENT_PROFILE_C
            );
        }
    }

    /**
     * 按当前选择的实验档位应用运行期 profile。
     *
     * 注意这一步必须发生在：
     * 1. `OutFileInitial(...)` 之前，因为 static/debugger 输出需要记录“实际生效参数”；
     * 2. `constructPBFTNetworkWithAllNodes(...)` 之前，因为背景流/交易流生成器会读取这些字段。
     */
    public static void applySelectedExperimentProfile() {
        validateSelectedExperimentProfile();
        if (EXPERIMENT_PROFILE_A.equals(SELECTED_BFT_EXPERIMENT_PROFILE)) {
            applyExperimentAProfile();
        } else if (EXPERIMENT_PROFILE_B.equals(SELECTED_BFT_EXPERIMENT_PROFILE)) {
            applyExperimentBProfile();
        } else {
            applyExperimentCProfile();
        }
    }

    /**
     * 应用 ExperimentA 的基线 profile。
     *
     * 语义固定为：
     * - 背景流开启；
     * - 10/30/50 分钟高斯窗口；
     * - 60 分钟截止；
     * - 使用重新定义后的新 1x，即旧 100x、rateScale=20.0。
     */
    public static void applyExperimentAProfile() {
        ENABLE_BACKGROUND_TRAFFIC = DEFAULT_ENABLE_BACKGROUND_TRAFFIC;
        BACKGROUND_TRAFFIC_START_TIME = DEFAULT_BACKGROUND_TRAFFIC_START_TIME;
        BACKGROUND_TRAFFIC_STABLE_TIME = DEFAULT_BACKGROUND_TRAFFIC_STABLE_TIME;
        BACKGROUND_TRAFFIC_PEAK_TIME = DEFAULT_BACKGROUND_TRAFFIC_PEAK_TIME;
        BACKGROUND_TRAFFIC_RETURN_TIME = DEFAULT_BACKGROUND_TRAFFIC_RETURN_TIME;
        BACKGROUND_TRAFFIC_END_TIME = DEFAULT_BACKGROUND_TRAFFIC_END_TIME;
        if (STUDY_TRANSACTION_TRAFFIC_END_TIME_OVERRIDE >= 0L) {
            BACKGROUND_TRAFFIC_END_TIME = STUDY_TRANSACTION_TRAFFIC_END_TIME_OVERRIDE;
        }
        BACKGROUND_TRAFFIC_GAUSSIAN_SIGMA_TIME =
                Math.max(1L, (BACKGROUND_TRAFFIC_RETURN_TIME - BACKGROUND_TRAFFIC_PEAK_TIME) / 3L);
        BFT_STOP_TIME = STUDY_STOP_TIME_OVERRIDE > 0L
                ? STUDY_STOP_TIME_OVERRIDE
                : DEFAULT_BFT_STOP_TIME;
        BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW = DEFAULT_BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW;
        BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW = DEFAULT_BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW;
        BLOCKCHAIN_TRANSACTION_RATE_RATIO = DEFAULT_BLOCKCHAIN_TRANSACTION_RATE_RATIO;
    }

    /**
     * 应用 ExperimentB 的短时高压 profile。
     *
     * 语义固定为：
     * - 背景流关闭；
     * - 0.5min 稳态 / 1.5min 峰值 / 2.5min 回落 / 3min 结束；
     * - BFT 截止时间 3min；
     * - 默认交易流为新 2x，即旧 200x、rateScale=40.0；
     * - 新倍率通过“每条交易流强度”放大实现，不增加交易流条数。
     */
    public static void applyExperimentBProfile() {
        ENABLE_BACKGROUND_TRAFFIC = EXPERIMENT_B_ENABLE_BACKGROUND_TRAFFIC;
        BACKGROUND_TRAFFIC_START_TIME = EXPERIMENT_B_BACKGROUND_TRAFFIC_START_TIME;
        BACKGROUND_TRAFFIC_STABLE_TIME = EXPERIMENT_B_BACKGROUND_TRAFFIC_STABLE_TIME;
        BACKGROUND_TRAFFIC_PEAK_TIME = EXPERIMENT_B_BACKGROUND_TRAFFIC_PEAK_TIME;
        BACKGROUND_TRAFFIC_RETURN_TIME = EXPERIMENT_B_BACKGROUND_TRAFFIC_RETURN_TIME;
        BACKGROUND_TRAFFIC_END_TIME = EXPERIMENT_B_BACKGROUND_TRAFFIC_END_TIME;
        if (STUDY_TRANSACTION_TRAFFIC_END_TIME_OVERRIDE >= 0L) {
            BACKGROUND_TRAFFIC_END_TIME = STUDY_TRANSACTION_TRAFFIC_END_TIME_OVERRIDE;
        }
        BACKGROUND_TRAFFIC_GAUSSIAN_SIGMA_TIME =
                Math.max(1L, (BACKGROUND_TRAFFIC_RETURN_TIME - BACKGROUND_TRAFFIC_PEAK_TIME) / 3L);
        BFT_STOP_TIME = STUDY_STOP_TIME_OVERRIDE > 0L
                ? STUDY_STOP_TIME_OVERRIDE
                : EXPERIMENT_B_BFT_STOP_TIME;
        BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW = EXPERIMENT_B_BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW;
        BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW = EXPERIMENT_B_BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW;
        BLOCKCHAIN_TRANSACTION_RATE_RATIO = EXPERIMENT_B_BLOCKCHAIN_TRANSACTION_RATE_RATIO;
    }

    /**
     * Applies ExperimentC's permanent uniform stream. Its endpoint is intentionally unbounded because
     * the QC target, not simulated time, owns termination. The generator replaces future arrivals at
     * each load ramp through a generation token.
     */
    public static void applyExperimentCProfile() {
        if (!ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC) {
            throw new IllegalStateException("ExperimentC requires ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC=true.");
        }
        ENABLE_BACKGROUND_TRAFFIC = false;
        BACKGROUND_TRAFFIC_START_TIME = 0L;
        BACKGROUND_TRAFFIC_STABLE_TIME = 0L;
        BACKGROUND_TRAFFIC_PEAK_TIME = 0L;
        BACKGROUND_TRAFFIC_RETURN_TIME = 0L;
        BACKGROUND_TRAFFIC_GAUSSIAN_SIGMA_TIME = 1L;
        BACKGROUND_TRAFFIC_END_TIME = Long.MAX_VALUE;
        // Keep ExperimentC's 1XBase independent from A/B's historical 0.2 per-flow baseline.
        // With rateScale=20 this is 1 tx/s per flow and 100 tx/s over its fixed 100 flows.
        BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW = EXPERIMENT_C_BASE_RATE_PER_FLOW_BEFORE_SCALE;
        BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW = 0.0d;
        BLOCKCHAIN_TRANSACTION_RATE_RATIO = EXPERIMENT_C_BASE_RATE_SCALE;
        ENABLE_BFT_STOP_BY_TIME = false;
        ENABLE_BFT_STOP_BY_HEIGHT = false;
        ENABLE_BFT_STOP_BY_FULL_BLOCK_QC_COUNT = true;
    }

    /**
     * 校验 BFT 实验停止条件配置。
     * 三种停止条件至少必须启用一种；ExperimentC 合法地只启用满块 QC 截止。
     */
    public static void validateBftStopConfiguration() {
        validateSelectedExperimentProfile();
        if (!ENABLE_BFT_STOP_BY_TIME && !ENABLE_BFT_STOP_BY_HEIGHT && !ENABLE_BFT_STOP_BY_FULL_BLOCK_QC_COUNT) {
            throw new IllegalStateException(
                    "Invalid BFT stop configuration: time, height, and full-block-QC stop conditions cannot all be false."
            );
        }
        validateConsensusProcessingConfiguration();
        validateTimeSensitiveLatencyConfiguration();
        validateBlockConsensusModeConfiguration();
        validateIssHotStuffConfiguration();
        validateOlgrBftConfiguration();
    }

    /** The latency statistic has a strict SLA boundary, so a non-positive value is meaningless. */
    private static void validateTimeSensitiveLatencyConfiguration() {
        if (TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US <= 0L) {
            throw new IllegalStateException(
                    "Invalid TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US: must be > 0, current="
                            + TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US
            );
        }
        if (TIME_SENSITIVE_LATENCY_INTERVAL_COUNT <= 0) {
            throw new IllegalStateException(
                    "Invalid TIME_SENSITIVE_LATENCY_INTERVAL_COUNT: must be > 0, current="
                            + TIME_SENSITIVE_LATENCY_INTERVAL_COUNT
            );
        }
    }

    /** 统一校验运行期可覆盖的出块模式和等待时长，避免把任务安排到当前时刻之前。 */
    private static void validateBlockConsensusModeConfiguration() {
        if (BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME <= 0L) {
            throw new IllegalStateException(
                    "Invalid BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME: must be > 0, current="
                            + BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME
            );
        }
    }

    /**
     * 校验“共识本地处理时延”配置。
     *
     * 这里只做最基本的 fail-fast：
     * - 所有时延参数都必须是非负数；
     * - 否则任务调度会出现“把 continuation 安排到过去”的时间倒流问题。
     */
    public static void validateConsensusProcessingConfiguration() {
        validateNonNegativeDelay(
                "CONSENSUS_LEADER_BUILD_BLOCK_BASE_TIME",
                CONSENSUS_LEADER_BUILD_BLOCK_BASE_TIME
        );
        validateNonNegativeDelay(
                "CONSENSUS_LEADER_BUILD_BLOCK_PER_TX_TIME",
                CONSENSUS_LEADER_BUILD_BLOCK_PER_TX_TIME
        );
        validateNonNegativeDelay(
                "CONSENSUS_REPLICA_PROCESS_PROPOSAL_BASE_TIME",
                CONSENSUS_REPLICA_PROCESS_PROPOSAL_BASE_TIME
        );
        validateNonNegativeDelay(
                "CONSENSUS_REPLICA_PROCESS_PROPOSAL_PER_TX_TIME",
                CONSENSUS_REPLICA_PROCESS_PROPOSAL_PER_TX_TIME
        );
        validateNonNegativeDelay(
                "CONSENSUS_LEADER_BUILD_QC_BASE_TIME",
                CONSENSUS_LEADER_BUILD_QC_BASE_TIME
        );
        validateNonNegativeDelay(
                "CONSENSUS_LEADER_BUILD_QC_PER_VOTE_TIME",
                CONSENSUS_LEADER_BUILD_QC_PER_VOTE_TIME
        );
        validateNonNegativeDelay(
                "CONSENSUS_REPLICA_COMMIT_EXECUTE_BASE_TIME",
                CONSENSUS_REPLICA_COMMIT_EXECUTE_BASE_TIME
        );
        validateNonNegativeDelay(
                "CONSENSUS_REPLICA_COMMIT_EXECUTE_PER_TX_TIME",
                CONSENSUS_REPLICA_COMMIT_EXECUTE_PER_TX_TIME
        );
        validateNonNegativeDelay(
                "PBFT_REPLICA_PROCESS_VOTE_BASE_TIME",
                PBFT_REPLICA_PROCESS_VOTE_BASE_TIME
        );
    }

    private static void validateNonNegativeDelay(String fieldName, long value) {
        if (value < 0L) {
            throw new IllegalStateException(
                    "Invalid consensus processing configuration: "
                            + fieldName + " must be >= 0, current=" + value
            );
        }
    }

    /**
     * 校验 ISS-HotStuff 的并行主节点配置。
     * 这里必须显式 fail-fast：
     * 1. 并行主节点数至少为 1，否则 epoch/segment 映射没有定义；
     * 2. 并行主节点数不能超过当前共识节点数，否则 leader 集会引用不存在的节点。
     */
    public static void validateIssHotStuffConfiguration() {
        if (!ALGO.equals("TSNBlock.node.consensus.ISSHotStuff")) {
            return;
        }
        if (ISS_SEGMENT_SIZE < 1) {
            throw new IllegalStateException(
                    "Invalid ISS configuration: ISS_SEGMENT_SIZE must be >= 1, current=" + ISS_SEGMENT_SIZE
            );
        }
        if (ISS_PARALLEL_LEADER_COUNT < 1) {
            throw new IllegalStateException(
                    "Invalid ISS configuration: ISS_PARALLEL_LEADER_COUNT must be >= 1, current="
                            + ISS_PARALLEL_LEADER_COUNT
            );
        }
        if (ISS_PARALLEL_LEADER_COUNT > NUM_OF_NODES) {
            throw new IllegalStateException(
                    "Invalid ISS configuration: ISS_PARALLEL_LEADER_COUNT must be <= NUM_OF_NODES, current="
                            + ISS_PARALLEL_LEADER_COUNT + ", NUM_OF_NODES=" + NUM_OF_NODES
            );
        }
        if (ISS_BUCKET_COUNT < 1) {
            throw new IllegalStateException(
                    "Invalid ISS configuration: ISS_BUCKET_COUNT must be >= 1, current=" + ISS_BUCKET_COUNT
            );
        }
    }

    /**
     * 校验 OLGR-BFT 的固定 Year/Segment 配置。
     *
     * OLGR 的 Year 屏障需要每个 owner 都能被确定性映射到一个 Segment，因此 P 必须为正且
     * 不能超过当前共识节点数；YearSize 和 tail dummy 是协议定义，不允许被运行期误改。
     */
    public static void validateOlgrBftConfiguration() {
        if (!ALGO.equals("TSNBlock.node.consensus.OLGRBFT")) {
            return;
        }
        if (OLGR_YEAR_SIZE != 1) {
            throw new IllegalStateException("Invalid OLGR configuration: OLGR_YEAR_SIZE must be 1");
        }
        if (OLGR_TAIL_DUMMY_LENGTH != 0) {
            throw new IllegalStateException("Invalid OLGR configuration: OLGR_TAIL_DUMMY_LENGTH must be 0");
        }
        if (OLGR_PARALLEL_LEADER_COUNT < 1 || OLGR_PARALLEL_LEADER_COUNT > NUM_OF_NODES) {
            throw new IllegalStateException(
                    "Invalid OLGR configuration: OLGR_PARALLEL_LEADER_COUNT must be in [1, NUM_OF_NODES], current="
                            + OLGR_PARALLEL_LEADER_COUNT + ", nodes=" + NUM_OF_NODES
            );
        }
        if (OLGR_MODE == OLGRBFTMode.TS && OLGR_PARALLEL_LEADER_COUNT < 2) {
            throw new IllegalStateException(
                    "Invalid OLGR configuration: TS mode requires OLGR_PARALLEL_LEADER_COUNT >= 2"
            );
        }
        if (OLGR_BUCKET_COUNT != OLGR_PARALLEL_LEADER_COUNT) {
            throw new IllegalStateException(
                    "Invalid OLGR configuration: OLGR_BUCKET_COUNT must equal OLGR_PARALLEL_LEADER_COUNT"
            );
        }
        int expectedNormalBucketCount = OLGR_MODE == OLGRBFTMode.TS
                ? OLGR_PARALLEL_LEADER_COUNT - 1
                : OLGR_PARALLEL_LEADER_COUNT;
        if (OLGR_NORMAL_BUCKET_COUNT != expectedNormalBucketCount) {
            throw new IllegalStateException(
                    "Invalid OLGR configuration: OLGR_NORMAL_BUCKET_COUNT=" + OLGR_NORMAL_BUCKET_COUNT
                            + ", expected=" + expectedNormalBucketCount
            );
        }
        if (OLGR_SEGMENT_PROGRESS_TIMEOUT <= 0L) {
            throw new IllegalStateException(
                    "Invalid OLGR configuration: OLGR_SEGMENT_PROGRESS_TIMEOUT must be > 0, current="
                            + OLGR_SEGMENT_PROGRESS_TIMEOUT
            );
        }
    }

    /**
     * 解析实验运行期的出块模式。
     *
     * 返回值主动 intern，是为了兼容 PBFT 历史路径中仍存在的字符串 `==` 比较；新代码统一使用 equals。
     */
    private static String resolveBlockConsensusMode() {
        String configured = System.getProperty(
                "tsn.study.blockConsensusMode",
                "BEST_EFFORT_WAIT"
        ).trim().toUpperCase();
        return switch (configured) {
            case "BEST_EFFORT", "BEST_EFFORT_WAIT", "FIXED_SIZE", "FIXED_INTERVAL" -> configured.intern();
            default -> throw new IllegalArgumentException(
                    "Unsupported -Dtsn.study.blockConsensusMode=" + configured
                            + "; expected BEST_EFFORT, BEST_EFFORT_WAIT, FIXED_SIZE or FIXED_INTERVAL"
            );
        };
    }

    /** 解析必须为有限正数的 double JVM 属性，避免无效负载倍率让泊松流停止或产生 NaN。 */
    private static double positiveDoubleSystemProperty(String propertyName, double defaultValue) {
        String rawValue = System.getProperty(propertyName);
        double value = rawValue == null || rawValue.isBlank()
                ? defaultValue
                : Double.parseDouble(rawValue.trim());
        if (!Double.isFinite(value) || value <= 0.0) {
            throw new IllegalArgumentException(
                    "Invalid -D" + propertyName + "=" + rawValue + "; expected a finite value > 0"
            );
        }
        return value;
    }

    private static int positiveIntSystemProperty(String propertyName, int defaultValue) {
        String rawValue = System.getProperty(propertyName);
        if (rawValue == null || rawValue.isBlank()) {
            return defaultValue;
        }
        try {
            int value = Integer.parseInt(rawValue.trim());
            if (value <= 0) {
                throw new IllegalArgumentException(propertyName + " must be > 0, current=" + value);
            }
            return value;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(propertyName + " must be an integer, current=" + rawValue, exception);
        }
    }

    /**
     * 把实验脚本使用的短协议名转换成工程内部反射需要的完整类名。
     * 不传属性时保持当前 HotStuff 默认值，避免普通 IDE 运行发生行为变化。
     */
    private static String resolveStudyProtocol() {
        String configured = System.getProperty("tsn.study.protocol", "HotStuff").trim();
        return switch (configured) {
            case "PBFT", "TSNBlock.node.consensus.PBFT" -> "TSNBlock.node.consensus.PBFT";
            case "HotStuff", "TSNBlock.node.consensus.HotStuff" -> "TSNBlock.node.consensus.HotStuff";
            case "ISSHotStuff", "TSNBlock.node.consensus.ISSHotStuff" -> "TSNBlock.node.consensus.ISSHotStuff";
            case "OLGRBFT", "OLGR-BFT", "TSNBlock.node.consensus.OLGRBFT" -> "TSNBlock.node.consensus.OLGRBFT";
            default -> throw new IllegalArgumentException(
                    "Unsupported -Dtsn.study.protocol=" + configured
                            + "; expected PBFT, HotStuff, ISSHotStuff or OLGRBFT"
            );
        };
    }

    /**
     * 当实验入口临时改写 NUM_OF_NODES 时，同步刷新“显式想跟随节点数变化”的 ISS 配置。
     *
     * 这里仍保留“若字段等于旧节点数，就视为它想继续跟随节点数变化”的历史兼容逻辑：
     * - 例如手动把 ISS_PARALLEL_LEADER_COUNT 设成 old NUM_OF_NODES，用来模拟“所有节点都是 owner leader”；
     * - 此时实验入口把 NUM_OF_NODES 放大后，也会把这类显式跟随配置一起刷新。
     *
     * <p>但 JVM 参数 {@code -Dtsn.study.issParallelLeaders=P} 的语义是固定的实验自变量，优先级
     * 高于旧的数值猜测。例如 ExperimentC 的 {@code P=10} 恰好等于入口扩容前的默认 10 节点，
     * 不能因此被错误解释为“100 个节点都担任 owner”。显式参数存在时，本方法必须完全保留
     * leader 数和由其初始化出的 bucket 数。</p>
     */
    public static void refreshIssDefaultsForNodeCountChange(int previousNodeCount) {
        boolean parallelLeaderCountWasExplicitlyConfigured =
                System.getProperty("tsn.study.issParallelLeaders") != null;
        boolean followsNodeCount = !parallelLeaderCountWasExplicitlyConfigured
                && ISS_PARALLEL_LEADER_COUNT == previousNodeCount;
        if (followsNodeCount) {
            ISS_PARALLEL_LEADER_COUNT = NUM_OF_NODES;
        }
        if (followsNodeCount && ISS_BUCKET_COUNT == previousNodeCount) {
            ISS_BUCKET_COUNT = ISS_PARALLEL_LEADER_COUNT;
        }
    }

    /**
     * 返回 BFT 协议层应该使用的“有效区块高度上限”。
     * BLOCK_STOP_HEIGHT 现在是全工程统一的高度截止字段；当 BFT 的高度停止条件关闭时，
     * 协议层不能继续把这个值当硬上限，否则“只按时间停止”的实验会被旧高度门槛提前截断。
     */
    public static int getEffectiveBlockStopHeightLimit() {
        return ENABLE_BFT_STOP_BY_HEIGHT ? BLOCK_STOP_HEIGHT : Integer.MAX_VALUE;
    }

    /**
     * Block size. (unit: byte).
     */
    public static final long BLOCK_SIZE = 1048576;//535000;//6110;//8000;
    // 535000;//0.5MB  //10485760 10MB //1048576 1MB // 314573;//0.5MB
    // 区块交易打包模型：每笔交易在 Merkle 树中按 SHA256 哈希大小计入，不直接累加交易广播 payload。
    public static final int TRANSACTION_HASH_SIZE_BYTES = 32;
    public static final int BLOCK_HEADER_BASE_SIZE_BYTES = 256;
    /** 当前仿真区块最多容纳的交易数；扩容满块阈值和各协议装箱上限均引用此常量。 */
    public static final int MAX_TRANSACTIONS_PER_BLOCK = 256;
    public static final int OLGR_SCALE_UP_TRANSACTION_THRESHOLD = MAX_TRANSACTIONS_PER_BLOCK;
    /**
     * OLGR 缩容的普通 Segment 单块边界采用严格小于语义：0..19 笔满足，20 笔不满足。
     * 同一 Year 的全部普通真实块都必须满足，不能再由单个低负载 proposal 代表整轮。
     */
    public static final int OLGR_SCALE_DOWN_NORMAL_BLOCK_THRESHOLD_EXCLUSIVE = 20;
    /** OLGR 缩容 Year 总交易阈值为当前真实主节点数乘以该独立倍数。 */
    public static final int OLGR_SCALE_DOWN_YEAR_TRANSACTION_MULTIPLIER = 20;
    /** OLGR 必须连续满足低负载条件的完整 Year 数。 */
    public static final int OLGR_SCALE_DOWN_CONSECUTIVE_YEARS = 5;
    /**
     * 保留旧名称供历史诊断读取；值表示新的严格上界，不再表示“<= threshold”。
     */
    public static final int OLGR_SCALE_DOWN_TRANSACTION_THRESHOLD =
            OLGR_SCALE_DOWN_NORMAL_BLOCK_THRESHOLD_EXCLUSIVE;
    /** 扩容/缩容生命周期结束后，继续禁止成员变化的完整 Year 数；该值是协议固定规则。 */
    public static final int OLGR_MEMBERSHIP_COOLDOWN_YEARS = 10;
    // 保留旧配置常量供诊断兼容；proposal claim 已不再按时间自动释放。
    public static final long TRANSACTION_LOCK_TIMEOUT = 3L * PBFTBLOCKINTERVAL;
    // 终端层对“已完整接收并交付过的消息”做去重时，不能把消息对象永久留在内存里。
    // 否则 ACK / proposal / vote / retransmission task 会整轮实验都被 ReceivedTaskSet 持有，最终导致 OOM。
    // 这里保留一个远大于 RTT/RTO 的窗口，足够挡住短时重复到达，又允许旧消息对象在 60min 长跑中持续被 GC。
    // 1 个 PBFT block interval 在当前时间尺度下已经远大于 TCP RTO，足以覆盖重复包，又不会把短命消息积压 10s 以上。
    public static final long RECEIVED_TASK_DEDUP_TTL = 1L * PBFTBLOCKINTERVAL;
    public static final int MAX_DYNAMIC_BLOCK_PAYLOAD =
            BLOCK_HEADER_BASE_SIZE_BYTES + (2 * MAX_TRANSACTIONS_PER_BLOCK - 1) * TRANSACTION_HASH_SIZE_BYTES;
//    public static final int DATA_SIZE_PP = 1024*1024;//1MB
    public static final int DATA_SIZE_PP = MAX_DYNAMIC_BLOCK_PAYLOAD;// PBFT 调度阶段使用最大动态块大小做保守预算
    public static final int DATA_SIZE_P = 1*1024;//1KB
    public static final int DATA_SIZE_C = 1*1024;//1KB
    // 置信区间
    public static final double ConfidenceInterval = 0.9973;
    // 概率精度：置信水平，低于该概率的情况被忽略
    // Double.MAX_VALUE: 1.7976931348623157E308
    // Double.MIN_VALUE: 4.9E-324
    // 1/3 as double: 0.3333333333333333
    // Original number: 1.2345678901234567
    public static double ConfidenceLevel = 0.000000001; // 10e-9
    // 1/3 as double:                      0.3333333333333333
    public static final double CONFIDENCE_CD = 0.9;
    // 排队时间统计的置信概率，高于该值时记录排队时间// 3sigma 99.57%
    public static final double QueuingConfidenceLevel = 0.2;// 3sigma 99%
    // public static final double QueuingConfidenceLevel = 0.005;// 3sigma 99%

    public static final int SlotDuration = 5;// 时间段10mu
    // public static final double mu = 0.25;//服务率 5次10mu 10 Mpps 的包转发速率大约需要 100 纳秒处理时间。
    public static final double Lambda = 1.0/NETDEVPROCESSDURATION;//服务率
    public static final int  ScheduleConvergence = 100;
    public static final int SET_MAXITERATION = 1000;// 时间段10m

    public static double SHUFFLERATIO = 0.3;//模拟退火算法打乱的比例


    // 广播方式 暂时没用
    public static final String PROPAGATIONPROTOCAL = "Stream";
    // "Legacy"
    // "ValidBoost"
    // "Stream"
    // "CMPTStream"

    /**
     * The usage rate of compact block relay (CBR) protocol.
     */
    public static final float CBR_USAGE_RATE = 0.0f; // 0.964f
    /**
     * The rate of nodes that cause churn.
     */
    public static final float CHURN_NODE_RATE = 0.976f;
    /**
     * The rate of nodes that cause churn.
     */
    public static final float INSIST_NODE_RATE = 0.0f;


    /**
     * The average mining power of each node. Mining power corresponds to Hash Rate in Bitcoin, and
     * is the number of mining (hash calculation) executed per millisecond.
     */
    public static final int AVERAGE_MINING_POWER = 400000;

    /**
     * The mining power of each node is determined randomly according to the normal distribution
     * whose average is AVERAGE_MINING_POWER and standard deviation is STDEV_OF_MINING_POWER.
     */
    public static final int STDEV_OF_MINING_POWER = 100000;

    /**
     * The constant AVERAGE_COINS.
     */
    //TODO
    public static final int AVERAGE_COINS = 4000;
    /**
     * The constant STDEV_OF_COINS.
     */
    //TODO
    public static final int STDEV_OF_COINS = 2000;

    /**
     * The reward a PoS minter gets for staking.
     */
    public static final double STAKING_REWARD = 0.01;


    /**
     * The constant INSISTNUM. less mean fast to surrender.
     * 1 means NotINSIST
     */
    public static final int INSISTNUM = 2;


    /**
     * Compact block size. (unit: byte)
     */
    public static final long COMPACT_BLOCK_SIZE = 18 * 1000; // 18KB
    /**
     * CBR failure rate for a node that always connect network.
     */
    public static final float CBR_FAILURE_RATE_FOR_CONTROL_NODE = 0.13f;
    /**
     * CBR failure rate for a node that causes churn.
     */
    public static final float CBR_FAILURE_RATE_FOR_CHURN_NODE = 0.27f;

    /**
     * The distribution of data size that a control node receives when fails CBR.
     */
    public static final float[] CBR_FAILURE_BLOCK_SIZE_DISTRIBUTION_FOR_CONTROL_NODE = {
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f
    };
    /**
     * The distribution of data size that a churn node receives when fails CBR.
     */
    public static final float[] CBR_FAILURE_BLOCK_SIZE_DISTRIBUTION_FOR_CHURN_NODE = {
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,
            0.01f,0.01f,0.01f,0.01f,0.01f,0.01f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,
            0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,
            0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,
            0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,
            0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.02f,0.03f,0.03f,0.03f,
            0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,
            0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,
            0.03f,0.03f,0.03f,0.03f,0.03f,0.03f,0.04f,0.04f,0.04f,0.04f,0.04f,0.04f,0.04f,0.04f,0.04f,
            0.04f,0.04f,0.04f,0.04f,0.04f,0.04f,0.04f,0.04f,0.04f,0.04f,0.04f,0.04f,0.04f,0.04f,0.04f,
            0.04f,0.04f,0.04f,0.05f,0.05f,0.05f,0.05f,0.05f,0.05f,0.05f,0.05f,0.05f,0.05f,0.05f,0.05f,
            0.05f,0.05f,0.05f,0.05f,0.05f,0.05f,0.05f,0.05f,0.05f,0.06f,0.06f,0.06f,0.06f,0.06f,0.06f,
            0.06f,0.06f,0.06f,0.06f,0.06f,0.06f,0.06f,0.06f,0.06f,0.06f,0.06f,0.07f,0.07f,0.07f,0.07f,
            0.07f,0.07f,0.07f,0.07f,0.07f,0.07f,0.07f,0.07f,0.07f,0.07f,0.08f,0.08f,0.08f,0.08f,0.08f,
            0.08f,0.08f,0.08f,0.08f,0.08f,0.08f,0.08f,0.09f,0.09f,0.09f,0.09f,0.09f,0.09f,0.09f,0.09f,
            0.09f,0.09f,0.09f,0.1f,0.1f,0.1f,0.1f,0.1f,0.1f,0.1f,0.1f,0.1f,0.1f,0.11f,0.11f,0.11f,0.11f,
            0.11f,0.11f,0.11f,0.11f,0.11f,0.12f,0.12f,0.12f,0.12f,0.12f,0.12f,0.12f,0.12f,0.13f,0.13f,
            0.13f,0.13f,0.13f,0.13f,0.13f,0.14f,0.14f,0.14f,0.14f,0.14f,0.14f,0.14f,0.15f,0.15f,0.15f,
            0.15f,0.15f,0.15f,0.16f,0.16f,0.16f,0.16f,0.16f,0.16f,0.17f,0.17f,0.17f,0.17f,0.17f,0.18f,
            0.18f,0.18f,0.18f,0.18f,0.19f,0.19f,0.19f,0.19f,0.19f,0.2f,0.2f,0.2f,0.2f,0.21f,0.21f,0.21f,
            0.21f,0.22f,0.22f,0.22f,0.22f,0.23f,0.23f,0.23f,0.23f,0.24f,0.24f,0.24f,0.24f,0.25f,0.25f,
            0.25f,0.26f,0.26f,0.26f,0.27f,0.27f,0.27f,0.28f,0.28f,0.28f,0.29f,0.29f,0.29f,0.3f,0.3f,0.3f,
            0.31f,0.31f,0.31f,0.32f,0.32f,0.32f,0.33f,0.33f,0.34f,0.34f,0.35f,0.35f,0.36f,0.36f,0.37f,
            0.37f,0.38f,0.38f,0.39f,0.39f,0.4f,0.4f,0.41f,0.41f,0.42f,0.42f,0.43f,0.43f,0.44f,0.44f,0.45f,
            0.45f,0.46f,0.46f,0.47f,0.47f,0.48f,0.48f,0.49f,0.5f,0.51f,0.52f,0.53f,0.54f,0.55f,0.56f,
            0.57f,0.58f,0.59f,0.6f,0.61f,0.62f,0.63f,0.64f,0.65f,0.66f,0.67f,0.68f,0.69f,0.7f,0.71f,
            0.72f,0.73f,0.74f,0.75f,0.76f,0.77f,0.78f,0.79f,0.8f,0.81f,0.82f,0.83f,0.84f,0.85f,0.86f,
            0.87f,0.88f,0.89f,0.9f,0.91f,0.92f,0.93f,0.94f,0.95f,0.96f
    };
}
