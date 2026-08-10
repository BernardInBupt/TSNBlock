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
// 30节点稳定版本1.6·0 TODO只有局域网用Qch域
package TSNBlock.simulator;
import TSNBlock.math.RealTimeCwndChart;
import TSNBlock.math.RealTimeLossLineChart;
import TSNBlock.math.ExponentialProbablility;
import TSNBlock.math.ScheduleAlgorithms.SMR3SchedulingNoQueue;
import TSNBlock.node.node.*;
import TSNBlock.node.traffic.BackgroundTrafficManager;
import TSNBlock.node.traffic.BlockchainTransactionManager;
import TSNBlock.node.structure.Block;
import TSNBlock.node.structure.PoW_GHOSTBlock;
import TSNBlock.node.structure.Transaction;
import TSNBlock.node.task.AbstractMintingTask;
import TSNBlock.network.protocol.MPLS.NetDevPair;
import TSNBlock.network.protocol.MPLS.LSP;
import TSNBlock.node.structure.QueueTime;
import javax.swing.*;
import java.io.*;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import static TSNBlock.network.protocol.MPLS.*;
import static TSNBlock.node.node.DNNetDev.ConsumeTime;
import static TSNBlock.node.node.ElectEnd.*;
import static TSNBlock.node.node.End.messageScheduled;
import static TSNBlock.node.node.Node.NODE_MAP;
import static TSNBlock.node.routing.AbstractRoutingTable.*;
import static TSNBlock.node.task.Scheduled_End_RTT_ReTrans_Detect.*;
import static TSNBlock.settings.NetworkConfiguration.*;
import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.settings.BlockConfiguration.genesisSizeConf;
import static TSNBlock.simulator.Network.*;
import static TSNBlock.simulator.Simulator.*;
import static TSNBlock.simulator.Timer.*;
import org.openjdk.jol.info.GraphLayout;
import org.reflections.Reflections;
import org.reflections.scanners.Scanners;



/**
 * The type Main represents the entry point.
 */
public class Main {
    /**
     * The constant to be used as the simulation seed.
     */
    public static Random random = new Random(EXPERIMENT_RUN_SEED + 2L);
    public static Map<Integer,Map<Integer, Map<Integer, Map<Integer, QueueTime>>>> MESSAGEQUEUETIME = new HashMap<>();// 仿真的排队时间

    /**
     * The initial simulation time.
     */
    public static long simulationTime = 0;

    // 中断次数
    public static long RSTTimes = 0;//RSTTimes = BusyTimes + SpareLinkTimes
    // 无响应应答次数 for PoW
    public static long BusyTimes = 0;
    // 多余连接
    public static long SpareLinkTimes = 0;
    // 正在回传的中断
    public static long DelaySuccessRelayDenyTimes = 0;
    public static Map<Integer,Map<Integer,Set<Integer>>> DebugSetMap = new HashMap<>();//用于MTU Debug 接收到的总数
    /**
     * Whether you use GHOST protocol
     */
    public static final boolean GHOST_USE_MODE = ALGO=="TSNBlock.node.consensus.ProofOfWorkEth"?true:false;
    /**
     * GENESIS SIZE
     */
    public static final long GENESIS_SIZE = genesisSizeConf.get(ALGO);
    /**
     * The initial simulation time.
     */
    public static long simulationStamp = 0;

    /**
     * 旧版本曾用它控制多 epoch 循环；当前默认实验已经收敛为单 epoch，保留该字段只是为了兼容旧代码阅读语境。
     */
    public static final long TotalSimulationEpoch = 1;
    /**
     * The initial simulation time.
     */
    public static long SimulationEpoch = 1;
    /**
     * Path to config file.
     */
    public static URI CONF_FILE_URI;
    /**
     * Output path.
     */
    public static URI OUT_FILE_URI;
    //https://www.yiibai.com/java/lang/classloader_getsystemresource.html
    static {
        try {
            OUT_FILE_URI = initializeOutFileUri();
        } catch (Exception e) {
            e.printStackTrace();
            throw new ExceptionInInitializerError(e);
        }
    }

    /**
     * 统一计算实验输出目录，并强制把它落到一个真实存在的绝对路径上。
     *
     * 之前这里直接把 classloader resource path 拼成 "file:..." 字符串：
     * 1. 在 IDE 的 classes 目录下通常还能工作；
     * 2. 但切到 installDist/lib/* 这种启动方式后，resource 可能来自 jar 或带有平台相关前缀，
     *    再交给 new File(URI) 时就可能出现 "URI is not absolute"。
     *
     * 这里改成“先拿 Main.class 的代码来源，再基于真实文件系统路径生成 output 目录”，
     * 这样不管是从 classes 目录启动，还是从 installDist 下的 jar 启动，都能稳定得到可写目录。
     */
    private static URI initializeOutFileUri() throws Exception {
        try {
            // 批量诊断实验必须把每个 run 写进独立目录，否则默认的 *1.csv 会被下一轮覆盖。
            // 普通运行不传 -Dtsn.study.outputDir 时仍沿用原来的 installDist/lib/output 位置。
            if (!STUDY_OUTPUT_DIR.isBlank()) {
                Path explicitOutputPath = Paths.get(STUDY_OUTPUT_DIR).toAbsolutePath().normalize();
                Files.createDirectories(explicitOutputPath);
                return explicitOutputPath.toUri();
            }
            Path codeSourcePath = Paths.get(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            // classes 方式启动时 codeSourcePath 本身就是目录；
            // installDist 方式启动时它通常是 simulator.jar，因此需要退到 jar 所在目录再建 output。
            Path outputPath = Files.isDirectory(codeSourcePath)
                    ? codeSourcePath.resolve("output")
                    : codeSourcePath.getParent().resolve("output");
            outputPath = outputPath.toAbsolutePath().normalize();
            Files.createDirectories(outputPath);
            return outputPath.toUri();
        } catch (Exception primaryException) {
            // 兜底路径仍放在当前工程可预期的位置，避免输出初始化失败直接阻断实验排查。
            Path fallbackOutputPath = Paths.get(
                    System.getProperty("user.dir"),
                    "build",
                    "classes",
                    "java",
                    "main",
                    "output"
            ).toAbsolutePath().normalize();
            Files.createDirectories(fallbackOutputPath);
            return fallbackOutputPath.toUri();
        }
    }

    /**
     * The output writer.
     */
    public static PrintWriter OUT_JSON_FILE;
    public static PrintWriter DEBUGGER_TEXT_FILE;

    /**
     * The constant STATIC_JSON_FILE.
     */
    public static PrintWriter STATIC_JSON_FILE;

    /**
     * The constant AGENT_TEXT_FILE for RL agent output.
     */
    public static PrintWriter AGENT_TEXT_FILE;

    /**
     * The constant CUSTOM_TEXT_FILE.
     */
    public static PrintWriter CUSTOM_TEXT_FILE;

    /**
     * The constant PROPAGATION_TEXT_FILE.
     */
    public static PrintWriter PROPAGATION_TEXT_FILE;

    /**
    * The constant REWARD_TEXT_FILE.
    */
    public static PrintWriter REWARD_TEXT_FILE;
    /**
     * The constant BLOCK_TEXT_FILE.
     */
    public static PrintWriter BLOCK_TEXT_FILE;
    /**
     * The constant ROUTING_TEXT_FILE.路由邻接表
     */
    public static PrintWriter ROUTING_TEXT_FILE;
    /**
     * 节点的共识时间分布
     */
    public static PrintWriter NODE_CONSENSUS_TEXT_FILE;
    /**
     * 共识时间分布
     */
    public static PrintWriter BLOCK_CONSENSUS_TEXT_FILE;
    /**
     * HotStuff commit 摘要，专门记录 Height / Time / TxnCount，便于后续 Python 直接画交易数曲线。
     */
    public static PrintWriter HOTSTUFF_COMMIT_SUMMARY_FILE;
    /**
     * ISS epoch 启动摘要。
     *
     * 当前固定输出：
     * - TxnPoolTxnCount：净待处理交易数，只统计真实通过交易广播到达、且尚未最终提交的交易；
     * - EpochGateTxnCount：本地确认 A 轮全部 commit 后，到本节点真正启动 A+1 前累计看到的 gate 交易数；
     * - CurrentPackableTxnCount：此刻当前 owner segment 真正还能立即 proposal 的交易数；
     * - GlobalLockedTxnCount：当前全局 claim 锁住的唯一交易数；
     * - ProposalImportedTxnCount：仅通过 proposal 导入、尚未经正常交易广播确认的交易数。
     *
     * 这样后续分析“是阈值触发还是超时触发”“为什么 gate 很大但单块交易数却塌到 1”
     * 时，就不必再只靠 DEBUGGER 文本里的人类可读日志手工摘数。
     */
    public static PrintWriter ISS_EPOCH_LAUNCH_SUMMARY_FILE;
    /**
     * OLGR-BFT Year 启动摘要。每行记录某个 owner 在本地收齐上一 Year 全部 Segment QC 后，
     * 实际启动自己负责的下一 Year Segment 的时刻和空块情况。
     */
    public static PrintWriter OLGR_YEAR_LAUNCH_SUMMARY_FILE;
    /** OLGR 动态成员状态转换与被锁抑制的触发记录。 */
    public static PrintWriter OLGR_MEMBERSHIP_EVENT_SUMMARY_FILE;
    /** drain dummy 导致的连续 sequence gap 与恢复追平记录。 */
    public static PrintWriter OLGR_SEQUENCE_GAP_SUMMARY_FILE;
    /** TS Segment 0 quota-completion and same-Year private dummy-chain diagnostics. */
    public static PrintWriter OLGR_TS_QUOTA_DUMMY_SUMMARY_FILE;
    /**
     * 共识时间构成统计 CSV。
     *
     * 它和 HotStuffCommitSummary / ISSEpochLaunchSummary 不同：
     * - 那两份是“结果摘要”；
     * - 这份是“过程时间构成”，按固定 10 个区间累计处理时间和广播通信时间。
     */
    public static PrintWriter CONSENSUS_TIME_BREAKDOWN_FILE;
    /**
     * ProcessingRatio 根因诊断 CSV。它与旧时间构成 CSV 并行输出，避免改变既有可视化输入格式。
     */
    public static PrintWriter ISS_PROCESSING_RATIO_DIAGNOSIS_FILE;
    /** Per-TimeSensitive-transaction generation and first completed commit/execute latency. */
    public static PrintWriter TIME_SENSITIVE_TRANSACTION_LATENCY_SUMMARY_FILE;
    /** Generation-time-bucketed cumulative TimeSensitive latency summary. */
    public static PrintWriter TIME_SENSITIVE_TRANSACTION_TIME_CUMULATIVE_SUMMARY_FILE;
    /**
     * 重传信息
     */
    public static PrintWriter RETRANSMISSION_TEXT_FILE;
    /**
     * 调度信息
     */
    public static PrintWriter CONSENSUS_PRE_TEXT_FILE = null;
	public static final long STARTTIME = System.currentTimeMillis();


    // PoW 主循环使用的链高度计数器；各类实验最终都以统一的 BLOCK_STOP_HEIGHT 作为“高度上限字段”。
    public static int currentBlockHeight = 1;
    public static boolean IsMaxChain = false;
    public static final ExponentialProbablility ExponentialGenerator = new ExponentialProbablility();

    /**
     * 提交摘要 CSV 的表头。
     *
     * HotStuff 继续保留旧的三列格式，避免打破已有历史数据与外部分析脚本；
     * ISSHotStuff 额外补一列 Epoch，便于 Python 直接做 epoch 级聚合可视化。
     */
    private static String hotStuffCommitSummaryHeader() {
        if ("TSNBlock.node.consensus.ISSHotStuff".equals(ALGO)) {
            return "Height,Time,TxnCount,Epoch";
        }
        if ("TSNBlock.node.consensus.OLGRBFT".equals(ALGO)) {
            return "Height,Time,TxnCount,Year,SegmentId,SegmentType,BucketId,"
                    + "TimeSensitiveTxnCount,NormalTxnCount,OLGRMode,MembershipVersion,"
                    + "SegmentChainHeight,BlockKind,LifecycleEventId,RealP,BarrierCount";
        }
        return "Height,Time,TxnCount";
    }

    /**
     * ISS epoch 启动摘要 CSV 的表头。
     */
    private static String issEpochLaunchSummaryHeader() {
        return "Epoch,Time,OwnerLeader,OwnerSegment,TxnPoolTxnCount,EpochGateTxnCount,CurrentPackableTxnCount,GlobalLockedTxnCount,ProposalImportedTxnCount";
    }

    private static String olgrYearLaunchSummaryHeader() {
        return "Year,Time,OwnerLeader,OwnerSegment,QcCount,RequiredQcCount,CommittedAncestorYear,"
                + "YearGateTxnCount,YearGateTimeSensitiveTxnCount,CurrentPackableTxnCount,"
                + "SelectedTxnCount,EmptyRealBlock,TimeoutPlaceholder,GateReason,ProposalReason,"
                + "OLGRMode,SegmentType,AssignedBucketId,SelectedTimeSensitiveTxnCount,SelectedNormalTxnCount,"
                + "MembershipVersion,RealP,BarrierCount,SequenceBase,BlockKind,LifecycleEventId";
    }

    private static String olgrMembershipEventSummaryHeader() {
        return "EventId,Time,EventType,Phase,TriggerYear,TriggerSegmentId,TriggerBlockId,"
                + "TriggerTxnCount,OldP,NewP,MembershipVersion,ChangedSegmentId,OwnerNodeId,LockState,Reason,"
                + "AckCount,RequiredAckCount,YearReportCount,RequiredYearReportCount,"
                + "CooldownOrigin,CooldownBaselineYear,CooldownFirstProtectedYear,CooldownReleaseYear,"
                + "CooldownCompletedYears,CooldownRemainingYears,ShrinkStreak,RequiredShrinkYears,"
                + "LowNormalBlockThresholdExclusive,YearTotalTxnCount,YearTxnThreshold";
    }

    private static String olgrSequenceGapSummaryHeader() {
        return "Time,MembershipVersion,Year,LastContiguousSequence,SmallestBufferedSequence,"
                + "BufferedCount,BlockingSegmentId,BlockingBlockKind,Reason";
    }

    private static String olgrTsQuotaDummySummaryHeader() {
        return "Year,SegmentId,TriggerRealBlockId,QuotaCompletionTime,DummyIndex,Event,EventTime,"
                + "DummyBlockId,DummyChainHeight,NextYearGateOpened,NextYearGateOpenTime,"
                + "StopReason,DummyQcCount";
    }

    /**
     * 共识时间构成统计 CSV 的表头。
     *
     * 时间列继续沿用仿真器的原始微秒时间单位，便于和现有 Time 字段直接对齐。
     * 比例列是 unitless ratio。累计工作量或 dummy 端到端跨度允许与其它任务重叠，
     * 因此个别比例可能超过 1，不能把所有比例列直接相加解释成互斥时间分区。
     */
    private static String consensusTimeBreakdownHeader() {
        return "Protocol,NodeId,IntervalIndex,IntervalStartTime,IntervalEndTime,"
                + "LeaderBuildBlockTime,ReplicaProcessProposalTime,FirstLeaderReplicaProcessProposalTime,LeaderBuildQcTime,ReplicaCommitExecuteTime,PbftReplicaProcessVoteTime,ProcessingTime,"
                + "ProposalBroadcastTime,PbftPrePrepareBroadcastTime,PbftPrepareBroadcastTime,PbftCommitBroadcastTime,CommunicationTime,"
                + "DummyConsensusTime,DummyConsensusCount,ProcessingRatio,CommunicationRatio,DummyConsensusRatio,"
                + "SecondLeaderReplicaProcessProposalTime";
    }

    private static String issProcessingRatioDiagnosisHeader() {
        return ISSProcessingRatioDiagnosisCollector.csvHeader();
    }
    /**
     * How much is The unclePayment.
     *
     */
    public static float unclePaymentMult(int generationGap) {
      if(8>generationGap&&generationGap>0)
        return (float) ((float)(8.0-generationGap)/8.0);// 7 No Pay
      else
        return 0;
    }

    public static void OutFileInitial(boolean BitcoinMode){
        /*
          OUT FILE Initialization
         */
        ConsensusTimeBreakdownCollector.reset(BFT_STOP_TIME);
        ISSProcessingRatioDiagnosisCollector.reset(BFT_STOP_TIME);
        TimeSensitiveTransactionLatencyCollector.reset(BFT_STOP_TIME);
        try {
            ROUTING_TEXT_FILE = new PrintWriter(
                    new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./ROUTING%d.txt",SimulationEpoch))))));
            DEBUGGER_TEXT_FILE = new PrintWriter(
                    new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./DEBUGGER%d.txt",SimulationEpoch))))));
             /*
              BitcoinMode
             */
            if(BitcoinMode){
                REWARD_TEXT_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./reward%d.txt",SimulationEpoch))))));
                CUSTOM_TEXT_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./custom%d.txt",SimulationEpoch))))));
                PROPAGATION_TEXT_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./propagation%d.txt",SimulationEpoch))))));
                BLOCK_TEXT_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./block%d.txt",SimulationEpoch))))));
            }
            /*
              PBFTMode
             */
            else{
                NODE_CONSENSUS_TEXT_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./NodeConsensus%d.txt",SimulationEpoch))))));
                BLOCK_CONSENSUS_TEXT_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./BlockConsensus%d.txt",SimulationEpoch))))));
                HOTSTUFF_COMMIT_SUMMARY_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./HotStuffCommitSummary%d.csv",SimulationEpoch))))));
                CONSENSUS_TIME_BREAKDOWN_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./ConsensusTimeBreakdown%d.csv",SimulationEpoch))))));
                ISS_PROCESSING_RATIO_DIAGNOSIS_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./ISSProcessingRatioDiagnosis%d.csv",SimulationEpoch))))));
                TIME_SENSITIVE_TRANSACTION_LATENCY_SUMMARY_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./TimeSensitiveTransactionLatencySummary%d.csv",SimulationEpoch))))));
                TIME_SENSITIVE_TRANSACTION_TIME_CUMULATIVE_SUMMARY_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./TimeSensitiveTransactionTimeCumulativeSummary%d.csv",SimulationEpoch))))));
                if ("TSNBlock.node.consensus.ISSHotStuff".equals(ALGO)) {
                    ISS_EPOCH_LAUNCH_SUMMARY_FILE = new PrintWriter(
                            new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./ISSEpochLaunchSummary%d.csv",SimulationEpoch))))));
                }
                if ("TSNBlock.node.consensus.OLGRBFT".equals(ALGO)) {
                    OLGR_YEAR_LAUNCH_SUMMARY_FILE = new PrintWriter(
                            new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./OLGRYearLaunchSummary%d.csv",SimulationEpoch))))));
                    OLGR_MEMBERSHIP_EVENT_SUMMARY_FILE = new PrintWriter(
                            new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./OLGRMembershipEventSummary%d.csv",SimulationEpoch))))));
                    OLGR_SEQUENCE_GAP_SUMMARY_FILE = new PrintWriter(
                            new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./OLGRSequenceGapSummary%d.csv",SimulationEpoch))))));
                    OLGR_TS_QUOTA_DUMMY_SUMMARY_FILE = new PrintWriter(
                            new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./OLGRTSQuotaDummySummary%d.csv",SimulationEpoch))))));
                }
                RETRANSMISSION_TEXT_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./Retransmission%d.txt",SimulationEpoch))))));
                if(MESSAGESCHEDULEDMODE){
                    CONSENSUS_PRE_TEXT_FILE = new PrintWriter(
                            new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./ConsensusPRE%d.txt",SimulationEpoch))))));
                }
            }
            OUT_JSON_FILE = new PrintWriter(
                    new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./output%d.json",SimulationEpoch))))));
            STATIC_JSON_FILE = new PrintWriter(
                    new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./static%d.json",SimulationEpoch))))));
            AGENT_TEXT_FILE = new PrintWriter(
                    new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./Agent%d.txt",SimulationEpoch))))));
        } catch (IOException e) {
            e.printStackTrace();
        }
        if (HOTSTUFF_COMMIT_SUMMARY_FILE != null) {
            HOTSTUFF_COMMIT_SUMMARY_FILE.println(hotStuffCommitSummaryHeader());
            HOTSTUFF_COMMIT_SUMMARY_FILE.flush();
        }
        if (CONSENSUS_TIME_BREAKDOWN_FILE != null) {
            CONSENSUS_TIME_BREAKDOWN_FILE.println(consensusTimeBreakdownHeader());
            CONSENSUS_TIME_BREAKDOWN_FILE.flush();
        }
        if (ISS_PROCESSING_RATIO_DIAGNOSIS_FILE != null) {
            ISS_PROCESSING_RATIO_DIAGNOSIS_FILE.println(issProcessingRatioDiagnosisHeader());
            ISS_PROCESSING_RATIO_DIAGNOSIS_FILE.flush();
        }
        if (ISS_EPOCH_LAUNCH_SUMMARY_FILE != null) {
            ISS_EPOCH_LAUNCH_SUMMARY_FILE.println(issEpochLaunchSummaryHeader());
            ISS_EPOCH_LAUNCH_SUMMARY_FILE.flush();
        }
        if (OLGR_YEAR_LAUNCH_SUMMARY_FILE != null) {
            OLGR_YEAR_LAUNCH_SUMMARY_FILE.println(olgrYearLaunchSummaryHeader());
            OLGR_YEAR_LAUNCH_SUMMARY_FILE.flush();
        }
        if (OLGR_MEMBERSHIP_EVENT_SUMMARY_FILE != null) {
            OLGR_MEMBERSHIP_EVENT_SUMMARY_FILE.println(olgrMembershipEventSummaryHeader());
            OLGR_MEMBERSHIP_EVENT_SUMMARY_FILE.flush();
        }
        if (OLGR_SEQUENCE_GAP_SUMMARY_FILE != null) {
            OLGR_SEQUENCE_GAP_SUMMARY_FILE.println(olgrSequenceGapSummaryHeader());
            OLGR_SEQUENCE_GAP_SUMMARY_FILE.flush();
        }
        if (OLGR_TS_QUOTA_DUMMY_SUMMARY_FILE != null) {
            OLGR_TS_QUOTA_DUMMY_SUMMARY_FILE.println(olgrTsQuotaDummySummaryHeader());
            OLGR_TS_QUOTA_DUMMY_SUMMARY_FILE.flush();
        }
        printNetProtocolSetting();
		ROUTING_TEXT_FILE_FLAG = true;
		DEBUGGER_TEXT_FILE_FLAG = true;
		NODE_CONSENSUS_TEXT_FILE_FLAG = true;
		BLOCK_CONSENSUS_TEXT_FILE_FLAG = true;
		RETRANSMISSION_TEXT_FILE_FLAG = true;
		CONSENSUS_PRE_TEXT_FILE_FLAG = true;
		OUT_JSON_FILE_FLAG = true;
		STATIC_JSON_FILE_FLAG = true;
		AGENT_TEXT_FILE_FLAG = true;
    }

	public static void OutFileInitialOne(){
        ConsensusTimeBreakdownCollector.reset(BFT_STOP_TIME);
        ISSProcessingRatioDiagnosisCollector.reset(BFT_STOP_TIME);
		TimeSensitiveTransactionLatencyCollector.reset(BFT_STOP_TIME);
		try {
			ROUTING_TEXT_FILE = new PrintWriter(
					new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./ROUTING%d.txt",SimulationEpoch))))));
			DEBUGGER_TEXT_FILE = new PrintWriter(
					new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./DEBUGGER%d.txt",SimulationEpoch))))));
			BLOCK_CONSENSUS_TEXT_FILE = new PrintWriter(
					new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./BlockConsensus%d.txt",SimulationEpoch))))));
            HOTSTUFF_COMMIT_SUMMARY_FILE = new PrintWriter(
                    new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./HotStuffCommitSummary%d.csv",SimulationEpoch))))));
            CONSENSUS_TIME_BREAKDOWN_FILE = new PrintWriter(
                    new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./ConsensusTimeBreakdown%d.csv",SimulationEpoch))))));
            ISS_PROCESSING_RATIO_DIAGNOSIS_FILE = new PrintWriter(
                    new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./ISSProcessingRatioDiagnosis%d.csv",SimulationEpoch))))));
            TIME_SENSITIVE_TRANSACTION_LATENCY_SUMMARY_FILE = new PrintWriter(
                    new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./TimeSensitiveTransactionLatencySummary%d.csv",SimulationEpoch))))));
            TIME_SENSITIVE_TRANSACTION_TIME_CUMULATIVE_SUMMARY_FILE = new PrintWriter(
                    new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./TimeSensitiveTransactionTimeCumulativeSummary%d.csv",SimulationEpoch))))));
            if ("TSNBlock.node.consensus.ISSHotStuff".equals(ALGO)) {
                ISS_EPOCH_LAUNCH_SUMMARY_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./ISSEpochLaunchSummary%d.csv",SimulationEpoch))))));
            }
            if ("TSNBlock.node.consensus.OLGRBFT".equals(ALGO)) {
                OLGR_YEAR_LAUNCH_SUMMARY_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./OLGRYearLaunchSummary%d.csv",SimulationEpoch))))));
                OLGR_MEMBERSHIP_EVENT_SUMMARY_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./OLGRMembershipEventSummary%d.csv",SimulationEpoch))))));
                OLGR_SEQUENCE_GAP_SUMMARY_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./OLGRSequenceGapSummary%d.csv",SimulationEpoch))))));
                OLGR_TS_QUOTA_DUMMY_SUMMARY_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./OLGRTSQuotaDummySummary%d.csv",SimulationEpoch))))));
            }
			CONSENSUS_PRE_TEXT_FILE = new PrintWriter(
						new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./ConsensusPRE%d.txt",SimulationEpoch))))));
			STATIC_JSON_FILE = new PrintWriter(
					new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./static%d.json",SimulationEpoch))))));
		} catch (IOException e) {
			e.printStackTrace();
		}
        if (HOTSTUFF_COMMIT_SUMMARY_FILE != null) {
            HOTSTUFF_COMMIT_SUMMARY_FILE.println(hotStuffCommitSummaryHeader());
            HOTSTUFF_COMMIT_SUMMARY_FILE.flush();
        }
        if (CONSENSUS_TIME_BREAKDOWN_FILE != null) {
            CONSENSUS_TIME_BREAKDOWN_FILE.println(consensusTimeBreakdownHeader());
            CONSENSUS_TIME_BREAKDOWN_FILE.flush();
        }
        if (ISS_PROCESSING_RATIO_DIAGNOSIS_FILE != null) {
            ISS_PROCESSING_RATIO_DIAGNOSIS_FILE.println(issProcessingRatioDiagnosisHeader());
            ISS_PROCESSING_RATIO_DIAGNOSIS_FILE.flush();
        }
        if (ISS_EPOCH_LAUNCH_SUMMARY_FILE != null) {
            ISS_EPOCH_LAUNCH_SUMMARY_FILE.println(issEpochLaunchSummaryHeader());
            ISS_EPOCH_LAUNCH_SUMMARY_FILE.flush();
        }
        if (OLGR_YEAR_LAUNCH_SUMMARY_FILE != null) {
            OLGR_YEAR_LAUNCH_SUMMARY_FILE.println(olgrYearLaunchSummaryHeader());
            OLGR_YEAR_LAUNCH_SUMMARY_FILE.flush();
        }
        if (OLGR_MEMBERSHIP_EVENT_SUMMARY_FILE != null) {
            OLGR_MEMBERSHIP_EVENT_SUMMARY_FILE.println(olgrMembershipEventSummaryHeader());
            OLGR_MEMBERSHIP_EVENT_SUMMARY_FILE.flush();
        }
        if (OLGR_SEQUENCE_GAP_SUMMARY_FILE != null) {
            OLGR_SEQUENCE_GAP_SUMMARY_FILE.println(olgrSequenceGapSummaryHeader());
            OLGR_SEQUENCE_GAP_SUMMARY_FILE.flush();
        }
        if (OLGR_TS_QUOTA_DUMMY_SUMMARY_FILE != null) {
            OLGR_TS_QUOTA_DUMMY_SUMMARY_FILE.println(olgrTsQuotaDummySummaryHeader());
            OLGR_TS_QUOTA_DUMMY_SUMMARY_FILE.flush();
        }
		printNetProtocolSetting();
		ROUTING_TEXT_FILE_FLAG = true;
		DEBUGGER_TEXT_FILE_FLAG = true;
		NODE_CONSENSUS_TEXT_FILE_FLAG = false;
		BLOCK_CONSENSUS_TEXT_FILE_FLAG = true;
		RETRANSMISSION_TEXT_FILE_FLAG = false;
		CONSENSUS_PRE_TEXT_FILE_FLAG = true;
		OUT_JSON_FILE_FLAG = false;
		STATIC_JSON_FILE_FLAG = true;
		AGENT_TEXT_FILE_FLAG = false;
	}
	public static void OutFileInitialTwo(){
		OutFileInitialOne();
	}
	public static void OutFileInitialThree(){
		OutFileInitialOne();
		try {
			RETRANSMISSION_TEXT_FILE = new PrintWriter(
					new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve("./Retransmission.csv")))));
		} catch (IOException e) {
			throw new RuntimeException(e);
		}

	}
	/**
	 * The constant ROUTING_TEXT_FILE.路由邻接表
	 */
	public static PrintWriter SIMULATED_ANNEALING_FILE;
	public static void OutFileInitialFour(){
		OutFileInitialOne();
		try {
			SIMULATED_ANNEALING_FILE = new PrintWriter(
					new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve("./SIMULATED_ANNEALING.csv")))));
		} catch (IOException e) {
			e.printStackTrace();
		}
	}



    /**
     * The entry point.
     */
    public static void main(String[] args) throws IOException, InterruptedException {
        runSelectedExperimentProfile();
		// ExperimentOne(50);
		// ExperimentTwo(50);
		// PackageMemoryScanner.scanPackageMemory("TSNBlock");
		// ExperimentThree(50);
		// ExperimentFour(30);

	}

    /**
     * 根据当前配置选择 `ExperimentA`、`ExperimentB` 或 `ExperimentC`。
     *
     * 当前不再让 `main()` 直接写死某一个实验函数；
     * 这样只需要修改 `SimulationConfiguration.SELECTED_BFT_EXPERIMENT_PROFILE`，
     * 就能稳定切换默认实验，而不必再去改入口代码。
     */
    private static void runSelectedExperimentProfile() throws InterruptedException {
        validateSelectedExperimentProfile();
        if (EXPERIMENT_PROFILE_A.equals(SELECTED_BFT_EXPERIMENT_PROFILE)) {
            ExperimentA();
            return;
        }
        if (EXPERIMENT_PROFILE_B.equals(SELECTED_BFT_EXPERIMENT_PROFILE)) {
            ExperimentB();
            return;
        }
        if (EXPERIMENT_PROFILE_C.equals(SELECTED_BFT_EXPERIMENT_PROFILE)) {
            ExperimentC();
            return;
        }
        throw new IllegalStateException(
                "Unsupported experiment profile: " + SELECTED_BFT_EXPERIMENT_PROFILE
        );
    }

    /**
     * 初始化 MTU/分片调试映射。
     * 该结构不参与共识正确性，但如果 epoch 之间不清空，会把上一轮节点的分片接收痕迹残留到下一轮调试统计中。
     */
    private static void initializeDebugSetMap(int nodeCount) {
        DebugSetMap.clear();
        for (int phase = 1; phase <= 5; phase++) {
            Map<Integer, Set<Integer>> nodeFragmentMap = new HashMap<>();
            for (int nodeId = 1; nodeId <= nodeCount; nodeId++) {
                nodeFragmentMap.put(nodeId, new HashSet<>());
            }
            DebugSetMap.put(phase, nodeFragmentMap);
        }
    }

    private static void closeWriterQuietly(PrintWriter writer) {
        if (writer != null) {
            writer.close();
        }
    }

    private static void flushWriterQuietly(PrintWriter writer) {
        if (writer != null) {
            writer.flush();
        }
    }

    /**
     * 统一 flush 当前实验已经打开的输出文件。
     *
     * 这一步和 close 分开做，主要是为了在传播阶段中途抛异常时，
     * 先把 stop/abort 诊断落盘，再把异常继续抛给上层处理。
     */
    private static void flushExperimentOutputFiles() {
        dumpConsensusTimeBreakdownIfNeeded();
        dumpIssProcessingRatioDiagnosisIfNeeded();
        dumpTimeSensitiveTransactionLatencyIfNeeded();
        flushWriterQuietly(HOTSTUFF_COMMIT_SUMMARY_FILE);
        flushWriterQuietly(ISS_EPOCH_LAUNCH_SUMMARY_FILE);
        flushWriterQuietly(OLGR_YEAR_LAUNCH_SUMMARY_FILE);
        flushWriterQuietly(OLGR_MEMBERSHIP_EVENT_SUMMARY_FILE);
        flushWriterQuietly(OLGR_SEQUENCE_GAP_SUMMARY_FILE);
        flushWriterQuietly(OLGR_TS_QUOTA_DUMMY_SUMMARY_FILE);
        flushWriterQuietly(CONSENSUS_TIME_BREAKDOWN_FILE);
        flushWriterQuietly(ISS_PROCESSING_RATIO_DIAGNOSIS_FILE);
        flushWriterQuietly(TIME_SENSITIVE_TRANSACTION_LATENCY_SUMMARY_FILE);
        flushWriterQuietly(TIME_SENSITIVE_TRANSACTION_TIME_CUMULATIVE_SUMMARY_FILE);
        flushWriterQuietly(NODE_CONSENSUS_TEXT_FILE);
        flushWriterQuietly(BLOCK_CONSENSUS_TEXT_FILE);
        flushWriterQuietly(RETRANSMISSION_TEXT_FILE);
        flushWriterQuietly(CONSENSUS_PRE_TEXT_FILE);
        flushWriterQuietly(DEBUGGER_TEXT_FILE);
        flushWriterQuietly(ROUTING_TEXT_FILE);
        flushWriterQuietly(AGENT_TEXT_FILE);
        flushWriterQuietly(STATIC_JSON_FILE);
        flushWriterQuietly(OUT_JSON_FILE);
        flushWriterQuietly(REWARD_TEXT_FILE);
        flushWriterQuietly(CUSTOM_TEXT_FILE);
        flushWriterQuietly(PROPAGATION_TEXT_FILE);
        flushWriterQuietly(BLOCK_TEXT_FILE);
    }

    /**
     * 统一关闭本轮实验可能打开的输出文件。
     * 现在 ExperimentZero 采用 try/finally 收口，避免未来中途异常时遗留打开的文件句柄。
     */
    private static void closeExperimentOutputFiles() {
        if (OUT_JSON_FILE != null) {
            OUT_JSON_FILE.print("]");
            OUT_JSON_FILE.flush();
        }
        dumpConsensusTimeBreakdownIfNeeded();
        dumpIssProcessingRatioDiagnosisIfNeeded();
        dumpTimeSensitiveTransactionLatencyIfNeeded();
        closeWriterQuietly(HOTSTUFF_COMMIT_SUMMARY_FILE);
        closeWriterQuietly(ISS_EPOCH_LAUNCH_SUMMARY_FILE);
        closeWriterQuietly(OLGR_YEAR_LAUNCH_SUMMARY_FILE);
        closeWriterQuietly(OLGR_MEMBERSHIP_EVENT_SUMMARY_FILE);
        closeWriterQuietly(OLGR_SEQUENCE_GAP_SUMMARY_FILE);
        closeWriterQuietly(OLGR_TS_QUOTA_DUMMY_SUMMARY_FILE);
        closeWriterQuietly(CONSENSUS_TIME_BREAKDOWN_FILE);
        closeWriterQuietly(ISS_PROCESSING_RATIO_DIAGNOSIS_FILE);
        closeWriterQuietly(TIME_SENSITIVE_TRANSACTION_LATENCY_SUMMARY_FILE);
        closeWriterQuietly(TIME_SENSITIVE_TRANSACTION_TIME_CUMULATIVE_SUMMARY_FILE);
        closeWriterQuietly(NODE_CONSENSUS_TEXT_FILE);
        closeWriterQuietly(BLOCK_CONSENSUS_TEXT_FILE);
        closeWriterQuietly(RETRANSMISSION_TEXT_FILE);
        closeWriterQuietly(CONSENSUS_PRE_TEXT_FILE);
        closeWriterQuietly(DEBUGGER_TEXT_FILE);
        closeWriterQuietly(ROUTING_TEXT_FILE);
        closeWriterQuietly(AGENT_TEXT_FILE);
        closeWriterQuietly(STATIC_JSON_FILE);
        closeWriterQuietly(OUT_JSON_FILE);
        closeWriterQuietly(REWARD_TEXT_FILE);
        closeWriterQuietly(CUSTOM_TEXT_FILE);
        closeWriterQuietly(PROPAGATION_TEXT_FILE);
        closeWriterQuietly(BLOCK_TEXT_FILE);
    }

    /**
     * 共识时间构成 CSV 不是边跑边逐条写，而是在 stop/finally 时统一导出一次。
     *
     * 这样可以保证：
     * 1. 区间比例列只在最终知道区间边界后再计算；
     * 2. 运行期只维护很小的聚合状态，不会像逐事件日志那样膨胀；
     * 3. 中途异常时，只要走到 flush/finally，也能把当前已经累计到的统计完整落盘。
     */
    private static void dumpConsensusTimeBreakdownIfNeeded() {
        if (CONSENSUS_TIME_BREAKDOWN_FILE != null) {
            ConsensusTimeBreakdownCollector.dumpCsv(CONSENSUS_TIME_BREAKDOWN_FILE);
            CONSENSUS_TIME_BREAKDOWN_FILE.flush();
        }
    }

    private static void dumpIssProcessingRatioDiagnosisIfNeeded() {
        if (ISS_PROCESSING_RATIO_DIAGNOSIS_FILE != null) {
            ISSProcessingRatioDiagnosisCollector.dumpCsv(ISS_PROCESSING_RATIO_DIAGNOSIS_FILE);
            ISS_PROCESSING_RATIO_DIAGNOSIS_FILE.flush();
        }
    }

    /** Writes both TimeSensitive latency CSVs once, before simulator reset clears collector state. */
    private static void dumpTimeSensitiveTransactionLatencyIfNeeded() {
        if (TIME_SENSITIVE_TRANSACTION_LATENCY_SUMMARY_FILE != null) {
            TimeSensitiveTransactionLatencyCollector.dumpTransactionCsv(
                    TIME_SENSITIVE_TRANSACTION_LATENCY_SUMMARY_FILE, ALGO
            );
            TIME_SENSITIVE_TRANSACTION_LATENCY_SUMMARY_FILE.flush();
        }
        if (TIME_SENSITIVE_TRANSACTION_TIME_CUMULATIVE_SUMMARY_FILE != null) {
            TimeSensitiveTransactionLatencyCollector.dumpIntervalCsv(
                    TIME_SENSITIVE_TRANSACTION_TIME_CUMULATIVE_SUMMARY_FILE
            );
            TIME_SENSITIVE_TRANSACTION_TIME_CUMULATIVE_SUMMARY_FILE.flush();
        }
    }
	// 时间太久
	public class PackageMemoryScanner {

		/**
		 * 自动扫描指定包名下所有类的静态内存
		 */
		public static void scanPackageMemory(String packageName) {
			// 1. 使用 Reflections 扫描包下所有的类
			Reflections reflections = new Reflections(packageName, Scanners.SubTypes.filterResultsBy(s -> true));
			Set<Class<?>> classes = reflections.getSubTypesOf(Object.class);

			// 加上包内的接口、枚举等可能存在的类
			// 注意：Reflections 有时需要根据实际情况调整扫描器

			List<MemoryInfo> report = new ArrayList<>();
			long totalSize = 0;

			System.out.println("正在扫描包: " + packageName + " (共发现 " + classes.size() + " 个类)...");

			for (Class<?> clazz : classes) {
				try {
					Field[] fields = clazz.getDeclaredFields();
					for (Field field : fields) {
						if (Modifier.isStatic(field.getModifiers())) {
							field.setAccessible(true);
							Object value = field.get(null);

							if (value != null && !isPrimitiveOrWrapper(value)) {
								long size = GraphLayout.parseInstance(value).totalSize();
								if (size > 0) {
									report.add(new MemoryInfo(clazz.getSimpleName() + "." + field.getName(), size, value.getClass().getSimpleName()));
									totalSize += size;
								}
							}
						}
					}
				} catch (Throwable e) {
					// 忽略无法访问或加载失败的类
				}
			}

			// 排序并打印
			report.sort(Comparator.comparingLong(MemoryInfo::getSize).reversed());

			System.out.println("\n========== 包 [" + packageName + "] 内存深度扫描报告 ==========");
			for (MemoryInfo info : report) {
				// 只打印占用超过 1KB 的，防止刷屏
				if (info.size > 1024) {
					System.out.printf("变量: %-40s | 类型: %-15s | 占用: %,d bytes%n",
							info.name, info.type, info.size);
				}
			}
			System.out.println("-------------------------------------------------------");
			System.out.printf("该包下所有静态变量总计占用: %,d bytes (约 %.2f MB)%n",
					totalSize, totalSize / (1024.0 * 1024.0));
			System.out.println("=======================================================\n");
		}

		private static boolean isPrimitiveOrWrapper(Object obj) {
			return obj instanceof Number || obj instanceof Boolean || obj instanceof Character || obj instanceof String;
		}

		private static class MemoryInfo {
			String name; long size; String type;
			MemoryInfo(String name, long size, String type) { this.name = name; this.size = size; this.type = type; }
			public long getSize() { return size; }
		}
	}


    public static void PropagationMain() {
        if (isBftConsensusAlgorithm()) {
            PropagationMainForBFTConfiguredStop();
            return;
        }
        switch (ALGO){
            case "TSNBlock.node.consensus.ProofOfWork":((MiningEnd) getSimulatedEnds().get(0)).genesisBlock();break;
            case "TSNBlock.node.consensus.ProofOfWorkEth":((MiningEnd) getSimulatedEnds().get(0)).genesisBlock();break;
        }
        // Iterate over tasks and handler
        try {
            while (getTask() != null) {
                if (getTask() instanceof AbstractMintingTask) {
                    AbstractMintingTask task = (AbstractMintingTask) getTask();
                    if (task.getParent().getHeight() == currentBlockHeight) {
                        currentBlockHeight++;
                    }
                    if (currentBlockHeight % 3000 == 0) {
                        DEBUGGER_TEXT_FILE.println("currentBlockHeight:" + currentBlockHeight);
                    }
                    if (currentBlockHeight > BLOCK_STOP_HEIGHT) {
                        break;
                    }
                    // |Log| every 100 OnChainBlock and at the second block
                    // TODO use constants here

                    IsMaxChain = ((task.getParent().getHeight() + 1) == currentBlockHeight);
                    if (HEIGHTEVERYNODE) {
						System.out.println(IsMaxChain + "\tNowHeight:" + (task.getParent().getHeight() + 1) + "\tcurrentBlockHeight:" + currentBlockHeight + "\tParentBlock:" + task.getParent().getId());
                    }
                }
                // Execute task
                runTask();
            }
        } catch (OutOfMemoryError e) {// 内存不足
            DEBUGGER_TEXT_FILE.println("OutOfMemoryError...");
            e.printStackTrace();
        }
    };


    public static void PropagationMainForBFTConfiguredStop() {
        if (!isBftConsensusAlgorithm()) {
            throw new IllegalStateException("PropagationMainForBFTConfiguredStop requires a BFT algorithm, current=" + ALGO);
        }
        validateBftStopConfiguration();
        // BFT 主循环与 PoW 不同：真正的停止条件由“时间截止 / 高度截止 / 满块 QC”的可配置组合决定，
        // 不能继续把统一字段 BLOCK_STOP_HEIGHT 机械地当作“永远启用的硬编码终点”。
        ((ElectEnd) getSimulatedEnds().get(0)).genesisBlock();
        String stopReason = "STOP_BY_EMPTY_QUEUE";
        while (getTask() != null) {
            if (hasReachedConfiguredFullBlockQcTarget()) {
                stopReason = "STOP_BY_FULL_BLOCK_QC_COUNT_" + EXPERIMENT_C_FULL_BLOCK_QC_TARGET;
                break;
            }
            if (hasAnyConsensusNodeReachedConfiguredHeight()) {
                stopReason = "STOP_BY_HEIGHT_" + BLOCK_STOP_HEIGHT;
                break;
            }
            Long nextScheduledTime = getNextScheduledTime();
            if (ENABLE_BFT_STOP_BY_TIME && nextScheduledTime != null && nextScheduledTime >= BFT_STOP_TIME) {
                stopReason = "STOP_BY_TIME_" + BFT_STOP_TIME;
                break;
            }
            runTask();
            if (hasReachedConfiguredFullBlockQcTarget()) {
                stopReason = "STOP_BY_FULL_BLOCK_QC_COUNT_" + EXPERIMENT_C_FULL_BLOCK_QC_TARGET;
                break;
            }
            if (hasAnyConsensusNodeReachedConfiguredHeight()) {
                stopReason = "STOP_BY_HEIGHT_" + BLOCK_STOP_HEIGHT;
                break;
            }
            if (ENABLE_BFT_STOP_BY_TIME && getCurrentTime() >= BFT_STOP_TIME) {
                stopReason = "STOP_BY_TIME_" + BFT_STOP_TIME;
                break;
            }
        }
        long stoppedAt = getCurrentTime();
        Long nextScheduledTime = getNextScheduledTime();
        int taskQueueSize = getTaskQueueSize();
        int stoppedHeight = maxConsensusNodeProgressIndex();
        int node1Progress = consensusNodeProgressIndex(1);
        if (shouldTreatEmptyQueueAsEarlyAbort(stopReason, stoppedAt)) {
            stopReason = "STOP_BY_EMPTY_QUEUE_EARLY";
        }
        writeBftDiagnosticLine(
                buildBftStopSummary(stopReason, stoppedAt, nextScheduledTime, taskQueueSize, stoppedHeight, node1Progress)
        );
        writeExperimentCThroughputSummaryIfNeeded(stopReason, stoppedAt);
        dumpIssStateSummaryIfAvailable(stopReason);
        if ("STOP_BY_EMPTY_QUEUE_EARLY".equals(stopReason)) {
            flushExperimentOutputFiles();
            throw new IllegalStateException(
                    "BFT task queue drained before the configured time cutoff while background or transaction traffic was still enabled."
            );
        }
        if (!"STOP_BY_EMPTY_QUEUE".equals(stopReason)) {
            // 达到配置的截止条件后清空剩余事件，尤其是背景流量和交易流后续任务，避免实验目标达成后继续消耗资源。
            resetTask();
        }
    }

    private static boolean isBftConsensusAlgorithm() {
        return "TSNBlock.node.consensus.PBFT".equals(ALGO)
                || "TSNBlock.node.consensus.HotStuff".equals(ALGO)
                || "TSNBlock.node.consensus.ISSHotStuff".equals(ALGO)
                || "TSNBlock.node.consensus.OLGRBFT".equals(ALGO);
    }

    private static boolean hasAnyConsensusNodeReachedConfiguredHeight() {
        if (!ENABLE_BFT_STOP_BY_HEIGHT) {
            return false;
        }
        // 当前 BFT 截止语义保持和旧实现一致：任一共识节点本地进度达到阈值，就认为实验目标已满足。
        // 对 PBFT / HotStuff 这个进度就是链高；对 ISS-HotStuff 则是连续交付的全局 sequence number。
        for (End end : getSimulatedEnds()) {
            if (end instanceof ElectEnd && ((ElectEnd) end).getConsensusProgressIndex() >= BLOCK_STOP_HEIGHT) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasReachedConfiguredFullBlockQcTarget() {
        return ENABLE_BFT_STOP_BY_FULL_BLOCK_QC_COUNT && ExperimentCLoadController.isStopReached();
    }

    private static int maxConsensusNodeProgressIndex() {
        int maxHeight = -1;
        for (End end : getSimulatedEnds()) {
            if (end instanceof ElectEnd) {
                maxHeight = Math.max(maxHeight, ((ElectEnd) end).getConsensusProgressIndex());
            }
        }
        return maxHeight;
    }

    private static int consensusNodeProgressIndex(int nodeId) {
        for (End end : getSimulatedEnds()) {
            if (end instanceof ElectEnd && end.getNodeID() == nodeId) {
                return ((ElectEnd) end).getConsensusProgressIndex();
            }
        }
        return -1;
    }

    private static boolean shouldTreatEmptyQueueAsEarlyAbort(String stopReason, long stoppedAt) {
        if (!"STOP_BY_EMPTY_QUEUE".equals(stopReason)) {
            return false;
        }
        if (!ENABLE_BFT_STOP_BY_TIME) {
            return false;
        }
        if (!ENABLE_BACKGROUND_TRAFFIC && !ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC) {
            return false;
        }
        long expectedActivityCutoff = Math.min(BFT_STOP_TIME, BACKGROUND_TRAFFIC_END_TIME);
        return stoppedAt < expectedActivityCutoff;
    }

    private static String buildBftStopSummary(
            String stopReason,
            long simulationTime,
            Long nextScheduledTime,
            int taskQueueSize,
            int maxProgress,
            int node1Progress
    ) {
        TimeSensitiveTransactionLatencyCollector.Snapshot timeSensitiveLatency =
                TimeSensitiveTransactionLatencyCollector.snapshot();
        return "BFT StopReason:" + stopReason
                + " SimulationTime:" + simulationTime
                + " NextScheduledTime:" + (nextScheduledTime == null ? "NONE" : nextScheduledTime)
                + " TaskQueueSize:" + taskQueueSize
                + " MaxProgress:" + maxProgress
                + " Node1Progress:" + node1Progress
                + " ALGO:" + ALGO
                + " ENABLE_BACKGROUND_TRAFFIC:" + ENABLE_BACKGROUND_TRAFFIC
                + " ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC:" + ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC
                + " ExperimentCActive:" + ExperimentCLoadController.isActive()
                + " ExperimentCCompletedCycles:" + ExperimentCLoadController.completedCycles()
                + " ExperimentCFullBlockQcCount:" + ExperimentCLoadController.fullBlockQcCount()
                + " ExperimentCLoadMultiplierXBase:" + ExperimentCLoadController.formattedCurrentMultiplier()
                + " ExperimentCUniformRatePerFlowTxPerSec:" + ExperimentCLoadController.currentUniformRatePerFlowTxPerSec()
                + timeSensitiveLatencySummarySuffix(timeSensitiveLatency);
    }

    private static void writeExperimentCThroughputSummaryIfNeeded(String stopReason, long simulationTime) {
        if (!ExperimentCLoadController.isActive()) {
            return;
        }
        ExperimentCMemoryTracker.observe("STOP_" + stopReason, simulationTime);
        ExperimentCMemoryTracker.Snapshot memory = ExperimentCMemoryTracker.snapshot();
        File output = new File(OUT_FILE_URI.resolve(String.format("./ExperimentCThroughputSummary%d.txt", SimulationEpoch)));
        try (PrintWriter writer = new PrintWriter(new BufferedWriter(new FileWriter(output)))) {
            writer.println("ExperimentC StopReason: " + stopReason);
            writer.println("CompletedCycles: " + ExperimentCLoadController.completedCycles());
            writer.println("FullBlockQcCount: " + ExperimentCLoadController.fullBlockQcCount());
            writer.println("FinalLoadMultiplierXBase: " + ExperimentCLoadController.formattedCurrentMultiplier());
            writer.println("FinalRateScale: " + ExperimentCLoadController.currentRateScale());
            writer.println("FinalUniformRatePerFlowTxPerSec: "
                    + ExperimentCLoadController.currentUniformRatePerFlowTxPerSec());
            writer.println("SimulationTime: " + simulationTime);
            writer.println("Protocol: " + ALGO);
            writer.println("PeakJvmHeapUsedBytes: " + memory.peakHeapUsedBytes());
            writer.println("PeakJvmHeapCommittedBytes: " + memory.peakHeapCommittedBytes());
            writer.println("FinalJvmHeapUsedBytes: " + memory.finalHeapUsedBytes());
            writer.println("FinalJvmHeapCommittedBytes: " + memory.finalHeapCommittedBytes());
            writer.println("JvmHeapSampleCount: " + memory.sampleCount());
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to write ExperimentC throughput summary: " + output, exception);
        }
    }

    private static String buildBftAbortSummary(Throwable throwable) {
        TimeSensitiveTransactionLatencyCollector.Snapshot timeSensitiveLatency =
                TimeSensitiveTransactionLatencyCollector.snapshot();
        return "BFT AbortReason:ABORT_BY_EXCEPTION:"
                + throwable.getClass().getSimpleName()
                + ":" + sanitizeExceptionMessage(throwable)
                + " SimulationTime:" + getCurrentTime()
                + " NextScheduledTime:" + (getNextScheduledTime() == null ? "NONE" : getNextScheduledTime())
                + " TaskQueueSize:" + getTaskQueueSize()
                + " MaxProgress:" + maxConsensusNodeProgressIndex()
                + " Node1Progress:" + consensusNodeProgressIndex(1)
                + " ALGO:" + ALGO
                + timeSensitiveLatencySummarySuffix(timeSensitiveLatency);
    }

    private static String timeSensitiveLatencySummarySuffix(
            TimeSensitiveTransactionLatencyCollector.Snapshot snapshot
    ) {
        return " TimeSensitiveExpectedOnChainIntervalUs:" + TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US
                + " TimeSensitiveOnChainPolicy:FIRST_REPLICA_COMMIT_EXECUTE_COMPLETION"
                + " TimeSensitiveIntervalAttribution:GENERATION_TIME"
                + " TimeSensitiveCumulativePolicy:FULL_LATENCY_WHEN_STRICTLY_ABOVE_THRESHOLD"
                + " GeneratedTimeSensitiveTxnCount:" + snapshot.generatedTimeSensitiveTxnCount()
                + " CompletedTimeSensitiveTxnCount:" + snapshot.completedTimeSensitiveTxnCount()
                + " UncommittedTimeSensitiveTxnCount:" + snapshot.uncommittedTimeSensitiveTxnCount()
                + " ExceededTimeSensitiveTxnCount:" + snapshot.exceededTimeSensitiveTxnCount()
                + " TimeSensitiveTimeCumulativeValueUs:" + snapshot.timeCumulativeValueUs();
    }

    private static String sanitizeExceptionMessage(Throwable throwable) {
        if (throwable == null || throwable.getMessage() == null || throwable.getMessage().isBlank()) {
            return "<no-message>";
        }
        return throwable.getMessage().replace('\r', ' ').replace('\n', ' ').trim();
    }

    private static void writeBftDiagnosticLine(String line) {
        System.out.println(line);
        if (DEBUGGER_TEXT_FILE != null) {
            DEBUGGER_TEXT_FILE.println(line);
            DEBUGGER_TEXT_FILE.flush();
        }
    }

    private static void dumpIssStateSummaryIfAvailable(String reason) {
        for (End end : getSimulatedEnds()) {
            if (end instanceof OLGRBFTEnd && end.getNodeID() == 1) {
                ((OLGRBFTEnd) end).dumpOlgrStateSummary(reason);
                return;
            }
            if (end instanceof ISSHotStuffEnd && end.getNodeID() == 1) {
                ((ISSHotStuffEnd) end).dumpIssStateSummary(reason);
                return;
            }
        }
    }




    /**
     * Construct network with the provided number of nodes.
     * 建立交换网络
     * @param numNodes the num nodes
     */
    private static ElectEnd createElectEnd(int nodeID, int numConnection, int regionID, boolean candidateFlag) {
        // BFT 类算法统一从这里实例化终端节点，避免构网逻辑散落 PBFT/HotStuff 分支。
        if (ALGO.equals("TSNBlock.node.consensus.PBFT")) {
            return new PBFTEnd(nodeID, numConnection, regionID, TABLE, ALGO, candidateFlag);
        }
        if (ALGO.equals("TSNBlock.node.consensus.HotStuff")) {
            // 第一版 HotStuff 不复用 PBFT 的 phase 调度表，启动时直接 fail-fast。
            if (MESSAGESCHEDULEDMODE) {
                throw new IllegalStateException("HotStuff first version does not support MESSAGESCHEDULEDMODE");
            }
            // HotStuff 已移除候选节点设计，节点始终以全节点对等身份参与。
            return new HotStuffEnd(nodeID, numConnection, regionID, TABLE, ALGO);
        }
        if (ALGO.equals("TSNBlock.node.consensus.ISSHotStuff")) {
            // ISS-HotStuff 有多 segment 并行 proposal，不接入 PBFT 专用 messageScheduled 调度表。
            if (MESSAGESCHEDULEDMODE) {
                throw new IllegalStateException("ISS-HotStuff first version does not support MESSAGESCHEDULEDMODE");
            }
            // ISS-HotStuff 的 segment leader set 使用全节点，不再继承候选节点标记。
            return new ISSHotStuffEnd(nodeID, numConnection, regionID, TABLE, ALGO);
        }
        if (ALGO.equals("TSNBlock.node.consensus.OLGRBFT")) {
            if (MESSAGESCHEDULEDMODE) {
                throw new IllegalStateException("OLGR-BFT does not support MESSAGESCHEDULEDMODE");
            }
            return new OLGRBFTEnd(nodeID, numConnection, regionID, TABLE, ALGO);
        }
        throw new IllegalStateException("Unsupported elect-node consensus algorithm: " + ALGO);
    }

    public static void constructConsensusNetworkWithAllNodes(int numNodes) {
        int regionID = "WAN".equals(Network_Topology)
                ? constructWanAccessSwitchesWithOneEndPerSwitch(numNodes)
                : constructRegionAccessSwitches(numNodes);

        NetDev wanGateway = null;
        if("MPLS".equals(Network_Topology)){
            MPLS_Net_init(numNodes, regionID);
        }else if ("Dense".equals(Network_Topology)){
            Dense_Net_init();
        }else if ("WAN".equals(Network_Topology)){
            // WAN 与 Dense/MPLS 平级：不调用 Dense_Net_init，初始交换机通过边缘/汇聚/Gateway 层次互联。
            wanGateway = WAN_Net_init();
        }else {
            throw new IllegalStateException("Unsupported Network_Topology: " + Network_Topology);
        }
        if ("WAN".equals(Network_Topology)) {
            BackgroundTrafficManager.constructSingleOuterEndIfEnabled(wanGateway);
        } else {
            BackgroundTrafficManager.constructOuterEndsIfEnabled();
        }
        ROUTING_TEXT_FILE.println("{");
        ROUTING_TEXT_FILE.print("\"kind\":\"END\"");
        ROUTING_TEXT_FILE.println("}]");
        ROUTING_TEXT_FILE.println("}");
        // addlink时赋值MacMap
        initRoutingTable();
        // initial peers
        for (End AEnd : getSimulatedEnds()) {
            for (End BEnd : getSimulatedEnds()) {
                AEnd.buildContact(BEnd);
            }
        }
        BackgroundTrafficManager.startIfEnabled();
        BlockchainTransactionManager.startIfEnabled();

        ROUTING_TEXT_FILE.flush();
        // 初始化排队时间Map
        messageScheduled_reset(messageScheduled);

    }

    private static int constructRegionAccessSwitches(int numNodes) {
        // Dense/MPLS 保持旧的region接入语义：一个初始交换机可以挂多个End。
        int candidateRegionPrefix = ALGO.equals("TSNBlock.node.consensus.PBFT") ? NUM_OF_CANDIDATE : 0;
        List<Integer> regionSizeList = generateRegions(REGIONSIZE_DISTRIBUTION, numNodes, true, candidateRegionPrefix);
        int regionID = 1;
        NetDev newNetDev = createInitialSwitch(numNodes + regionID, regionID, true, regionSizeList.get(0));
        addHop(newNetDev);
        for (int id = 1; id <= numNodes; id++) {
            ElectEnd end = createElectNodeForAccess(id, numNodes, regionID);
            regionSizeList.set(0, regionSizeList.get(0)-1);
            addEnd(end);
            if(ALGO.equals("TSNBlock.node.consensus.PBFT") && newNetDev.getRegionID()==1){// PBFT 候选节点LAN
                newNetDev.buildLink(end, 0, EndMTUTransmissionDelay);
            }else{
                if(newNetDev.getNumConnection()==1){// 园区外网
                    newNetDev.buildLink(end, accessEndDelay(), EndMTUTransmissionDelay);
                }else {// 园区内网
                    newNetDev.buildLink(end, 1, EndMTUTransmissionDelay);
                }
            }
            newNetDev.buildLink( end, accessEndDelay(), EndMTUTransmissionDelay);
            print_rout_add(end, regionID);
            if(regionSizeList.get(0)<=0){// 下一个区域Region
                regionSizeList.remove(0);
                if(!regionSizeList.isEmpty()){
                    regionID++;
                    newNetDev = createInitialSwitch(numNodes + regionID, regionID, false, regionSizeList.get(0));
                    addHop(newNetDev);
                }
                else {// 完成节点生成
                    DEBUGGER_TEXT_FILE.println("NodeID:"+id+" RegionID:"+regionID+" RegionSize:"+getSimulatedHops().size()+" NodeNum:"+getSimulatedNodes().size());
                }
            }
        }
        return regionID;
    }

    private static int constructWanAccessSwitchesWithOneEndPerSwitch(int numNodes) {
        // WAN接入层和Dense/MPLS不同：每个End都有一个独立初始交换机，后续再由这些初始交换机接入WAN边缘路由器。
        int regionID = 0;
        for (int id = 1; id <= numNodes; id++) {
            regionID = id;
            ElectEnd end = createElectNodeForAccess(id, numNodes, regionID);
            NetDev accessSwitch = createInitialSwitch(numNodes + id, regionID, id == 1, 1);
            addEnd(end);
            addHop(accessSwitch);
            // WAN下一个初始交换机只服务一个End；不要像region模式那样把多个End挂到同一个交换机上。
            accessSwitch.buildLink(end, accessEndDelay(), EndMTUTransmissionDelay);
            print_rout_add(end, regionID);
        }
        DEBUGGER_TEXT_FILE.println("WAN one-end-per-initial-switch access built. SwitchNum:" + getSimulatedHops().size() + " NodeNum:" + getSimulatedNodes().size());
        return regionID;
    }

    private static ElectEnd createElectNodeForAccess(int id, int numNodes, int regionID) {
        boolean candidateFlag = ALGO.equals("TSNBlock.node.consensus.PBFT") && id <= NUM_OF_CANDIDATE;
        // createElectEnd 根据 ALGO 返回 PBFTEnd、HotStuffEnd 或 ISSHotStuffEnd，上层只依赖 ElectEnd 抽象。
        return createElectEnd(id, numNodes - 1, regionID, candidateFlag);
    }

    private static NetDev createInitialSwitch(int nodeId, int regionID, boolean firstSwitch, int numConnection) {
        String netDevName = firstSwitch ? DNNETDEV : BENETDEV;
        String tableName = firstSwitch ? DNNETDEVTABLE : BENETDEVTABLE;
        try {
            NetDev netDev = (NetDev) Class.forName(netDevName).getConstructor(
                    int.class, int.class, String.class, int.class).newInstance(
                    nodeId, regionID, tableName, numConnection);
            print_rout_add(netDev, regionID);
            return netDev;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to create initial switch: nodeId=" + nodeId + " regionID=" + regionID, e);
        }
    }

    private static int accessEndDelay() {
        return (int) (TERMINAL_DELAYBASELEVEL + generateLinkDelay(LINKDELAY_DISTRIBUTION) * TIMECONSTANT * DELAYCOEFFICIENT);
    }

    public static void constructPBFTNetworkWithAllNodes(int numNodes) {
        constructConsensusNetworkWithAllNodes(numNodes);
    }


    /**
     * 重置仿真器，但不重置网络
     *
     */
    public static void HotResetSimulator(){
        // epoch 级“从头开始”不仅要清 End/NetDev 的实例状态，还要同步清空全局缓存和静态编号，
        // 否则下一轮虽然 height 会从 0 重新开始，Block:id / Transaction:id 以及传播统计仍会继承上一轮。
        for (Node node : NODE_MAP.values()) {
            if(Objects.equals(node.identify(), "End")){
                ((End)node).reset();
            }else if(Objects.equals(node.identify(), "NetDev")){
                ((NetDev)node).reset();
            }
            else {
                System.out.println("Error");
            }
        }
		SendedMessages.clear();
        resetTask();
        resetObservedBlockState();
        Block.resetLatestIdCounter();
        Transaction.resetLatestIdCounter();
        End.clearGlobalTransactionClaimState();
        NodeConsensus.clear();
        BlockConsensus.clear();
        simulationTime = 0;
        simulationStamp = 0;
        currentBlockHeight = 1;
        IsMaxChain = false;
        RSTTimes = 0;
        BusyTimes = 0;
        SpareLinkTimes = 0;
        DelaySuccessRelayDenyTimes = 0;
        OverTimeTimes = 0;
        DNNetDev.MAXCQFQueueLength = 0;
        DNNetDev.MAXOutputQueueTime = 0;
        BENetDev.MAXInputQueueDelay = 0;
		resetSimulatedSendMesTimes();// 发送计数器
		resetSimulatedResendMesTimes();// 发送计数器
		BackgroundTrafficManager.reset();
		BlockchainTransactionManager.reset();
        if (NODE_MAP.isEmpty() || getSimulatedEnds().isEmpty()) {
            messageScheduled.clear();
            MESSAGEQUEUETIME.clear();
        } else {
		    messageScheduled_reset(messageScheduled);
            MESSAGEQUEUETIME_reset();
        }
        initializeDebugSetMap(NUM_OF_NODES);
		SendTimes = 0;//发送次数
		ReTransTimes = 0;//发送次数
		// System.gc();// 该行耗时过长
		MemoryMXBean memoryMXBean = ManagementFactory.getMemoryMXBean();
		MemoryUsage heapMemoryUsage;
		heapMemoryUsage = memoryMXBean.getHeapMemoryUsage();
		System.out.println("  Used: " + heapMemoryUsage.getUsed() / 1024 / 1024 + " MB");
		System.out.println("  Committed: " + heapMemoryUsage.getCommitted() / 1024 / 1024 + " MB");
		Runtime.getRuntime().gc();
		System.gc();
		heapMemoryUsage = memoryMXBean.getHeapMemoryUsage();
		System.out.println("  Used: " + heapMemoryUsage.getUsed() / 1024 / 1024 + " MB");
		System.out.println("  Committed: " + heapMemoryUsage.getCommitted() / 1024 / 1024 + " MB");
		int USED_MEMORY_MB = Math.toIntExact(heapMemoryUsage.getUsed() / 1024 / 1024);
		if(USED_MEMORY_MB>40000){
			Main.PackageMemoryScanner.scanPackageMemory("TSNBlock");
		}
    }
    /**
     * 重置仿真器环境并重置网络
     *
     */
    public static void ResetSimulator(){
		HotResetSimulator();
        clearNode();
        NetDevPairMap.clear();
		// System.gc();// 该行耗时过长
		// PackageMemoryScanner.scanPackageMemory("TSNBlock");

    }
    //* 分函数 *//
    /**
     * ExperimentA：基线长实验入口。
     *
     * 这里显式做两层事情：
     * 1. 先把“时变流量窗口 / BFT 截止时间 / 交易流倍率”切到 A 档；
     * 2. 再复用统一的 100 节点 BFT 实验主体。
     *
     * 用 try/finally 恢复 profile 的原因是：
     * - 这些字段不是 compile-time final，而是运行期可覆写字段；
     * - 如果实验中途异常而不恢复，下一次同 JVM rerun 会带着上一次的 profile 残留继续跑。
     */
    public static void ExperimentA() throws InterruptedException {
        DynamicExperimentConfigurationSnapshot profileSnapshot =
                captureCurrentDynamicExperimentConfiguration();
        try {
            applyExperimentAProfile();
            runSharedBftExperiment100("ExperimentA");
        } finally {
            restoreDynamicExperimentConfiguration(profileSnapshot);
        }
    }

    /**
     * ExperimentB：短时高压实验入口。
     *
     * 它和 ExperimentA 共用同一套网络构建、协议推进、输出落盘逻辑；
     * 差异只体现在：
     * - 背景流是否开启；
     * - 交易流高斯时间窗；
     * - BFT 截止时间；
     * - 区块链交易流强度倍率。
     *
     * 也正因为差异被压缩到 profile 层，所以这里不复制一份新的实验主体，
     * 只在入口切换 profile，再复用 runSharedBftExperiment100(...)。
     */
    public static void ExperimentB() throws InterruptedException {
        DynamicExperimentConfigurationSnapshot profileSnapshot =
                captureCurrentDynamicExperimentConfiguration();
        try {
            applyExperimentBProfile();
            runSharedBftExperiment100("ExperimentB");
        } finally {
            restoreDynamicExperimentConfiguration(profileSnapshot);
        }
    }

    /**
     * ExperimentC: protocol-throughput experiment with a permanent uniform transaction stream.
     * It is intentionally limited to protocols whose cycle meaning is defined by this study; PBFT
     * has no agreed cycle hook here and must fail before any output/network state is created.
     */
    public static void ExperimentC() throws InterruptedException {
        if (!"TSNBlock.node.consensus.HotStuff".equals(ALGO)
                && !"TSNBlock.node.consensus.ISSHotStuff".equals(ALGO)
                && !"TSNBlock.node.consensus.OLGRBFT".equals(ALGO)) {
            throw new IllegalStateException("ExperimentC only supports HotStuff, ISSHotStuff, and OLGRBFT; current=" + ALGO);
        }
        DynamicExperimentConfigurationSnapshot profileSnapshot =
                captureCurrentDynamicExperimentConfiguration();
        try {
            applyExperimentCProfile();
            ExperimentCLoadController.start();
            ExperimentCMemoryTracker.start();
            runSharedBftExperiment100("ExperimentC");
        } finally {
            ExperimentCLoadController.reset();
            ExperimentCMemoryTracker.reset();
            restoreDynamicExperimentConfiguration(profileSnapshot);
        }
    }

    /**
     * 兼容旧入口名 `ExperimentZero()`。
     *
     * 历史上外部文档、README、甚至部分人工操作习惯都还是用这个名字指代“默认基线实验”。
     * 当前把它固定委托给 ExperimentA，目的是：
     * - 继续兼容旧调用方；
     * - 同时把“默认 main 选哪个实验”与“旧入口名代表哪条基线”这两个概念分开。
     *
     * 也就是说：
     * - `main()` 当前按配置默认跑 B；
     * - 但谁手动调用 `ExperimentZero()`，得到的仍是旧语义上的基线长实验 A。
     */
    public static void ExperimentZero() throws InterruptedException {
        ExperimentA();
    }

    /**
     * 生成统一的实验运行摘要。
     *
     * 这里刻意把“协议、拓扑、节点数、流量窗口、流量强度、停止条件”压成一行，
     * 方便同时写到 stdout / DEBUGGER / ROUTING / static 输出旁边做人工排查。
     *
     * 这份摘要描述的是“本轮真正生效的运行期参数”，
     * 因此必须在 profile 已经 apply、NUM_OF_NODES / FLOW_COUNT 已经覆写完成之后再调用。
     */
    private static String buildBftExperimentRuntimeSummary(String experimentLabel) {
        return "ExperimentLabel:" + experimentLabel
                + " ALGO:" + ALGO
                + " Network_Topology:" + Network_Topology
                + " NUM_OF_NODES:" + NUM_OF_NODES
                + " ISS_PARALLEL_LEADER_COUNT:" + ISS_PARALLEL_LEADER_COUNT
                + " ISS_SEGMENT_SIZE:" + ISS_SEGMENT_SIZE
                + " ISS_BUCKET_COUNT:" + ISS_BUCKET_COUNT
                + " ISS_COMMIT_EXECUTION_BLOCKS_EPOCH:" + ISS_COMMIT_EXECUTION_BLOCKS_EPOCH
                + " OLGR_PARALLEL_LEADER_COUNT:" + OLGR_PARALLEL_LEADER_COUNT
                + " OLGR_YEAR_SIZE:" + OLGR_YEAR_SIZE
                + " OLGR_TAIL_DUMMY_LENGTH:" + OLGR_TAIL_DUMMY_LENGTH
                + " OLGR_BUCKET_COUNT:" + OLGR_BUCKET_COUNT
                + " OLGR_MODE:" + OLGR_MODE
                + " OLGR_TS_BUCKET_ID:" + OLGR_TS_BUCKET_ID
                + " OLGR_NORMAL_BUCKET_COUNT:" + OLGR_NORMAL_BUCKET_COUNT
                + " OLGR_TS_QUOTA_DUMMY_ENABLED:" + (OLGR_MODE == TSNBlock.node.node.protocol.OLGRBFTMode.TS)
                + " OLGR_TS_QUOTA_DUMMY_MAX_COUNT:" + OLGR_TS_QUOTA_DUMMY_MAX_COUNT
                + " OLGR_DYNAMIC_MEMBERSHIP_ENABLED:" + OLGR_DYNAMIC_MEMBERSHIP_ENABLED
                + " OLGR_DYNAMIC_LEADER_IDS:" + OLGR_DYNAMIC_LEADER_IDS
                + " CONSENSUS_PROCESSING_BASELINE_LABEL:" + CONSENSUS_PROCESSING_BASELINE_LABEL
                + " CONSENSUS_PROCESSING_LINEAR_SCALE:" + CONSENSUS_PROCESSING_LINEAR_SCALE
                + " CONSENSUS_PROCESSING_CONSTANT_SCALE:" + CONSENSUS_PROCESSING_CONSTANT_SCALE
                + " CONSENSUS_LEADER_BUILD_BLOCK_BASE_TIME:" + CONSENSUS_LEADER_BUILD_BLOCK_BASE_TIME
                + " CONSENSUS_LEADER_BUILD_BLOCK_PER_TX_TIME:" + CONSENSUS_LEADER_BUILD_BLOCK_PER_TX_TIME
                + " CONSENSUS_REPLICA_PROCESS_PROPOSAL_BASE_TIME:"
                + CONSENSUS_REPLICA_PROCESS_PROPOSAL_BASE_TIME
                + " CONSENSUS_REPLICA_PROCESS_PROPOSAL_PER_TX_TIME:"
                + CONSENSUS_REPLICA_PROCESS_PROPOSAL_PER_TX_TIME
                + " CONSENSUS_LEADER_BUILD_QC_BASE_TIME:" + CONSENSUS_LEADER_BUILD_QC_BASE_TIME
                + " CONSENSUS_LEADER_BUILD_QC_PER_VOTE_TIME:" + CONSENSUS_LEADER_BUILD_QC_PER_VOTE_TIME
                + " CONSENSUS_REPLICA_COMMIT_EXECUTE_BASE_TIME:"
                + CONSENSUS_REPLICA_COMMIT_EXECUTE_BASE_TIME
                + " CONSENSUS_REPLICA_COMMIT_EXECUTE_PER_TX_TIME:"
                + CONSENSUS_REPLICA_COMMIT_EXECUTE_PER_TX_TIME
                + " PBFT_REPLICA_PROCESS_VOTE_BASE_TIME:" + PBFT_REPLICA_PROCESS_VOTE_BASE_TIME
                + " MAX_TRANSACTIONS_PER_BLOCK:" + MAX_TRANSACTIONS_PER_BLOCK
                + " OLGR_SCALE_UP_TRANSACTION_THRESHOLD:" + OLGR_SCALE_UP_TRANSACTION_THRESHOLD
                + " OLGR_SCALE_DOWN_TRANSACTION_THRESHOLD:" + OLGR_SCALE_DOWN_TRANSACTION_THRESHOLD
                + " OLGR_SCALE_DOWN_NORMAL_BLOCK_THRESHOLD_EXCLUSIVE:"
                + OLGR_SCALE_DOWN_NORMAL_BLOCK_THRESHOLD_EXCLUSIVE
                + " OLGR_SCALE_DOWN_YEAR_TRANSACTION_MULTIPLIER:"
                + OLGR_SCALE_DOWN_YEAR_TRANSACTION_MULTIPLIER
                + " OLGR_SCALE_DOWN_CONSECUTIVE_YEARS:" + OLGR_SCALE_DOWN_CONSECUTIVE_YEARS
                + " OLGR_MEMBERSHIP_COOLDOWN_YEARS:" + OLGR_MEMBERSHIP_COOLDOWN_YEARS
                + " OLGR_SEGMENT_PROGRESS_TIMEOUT:" + OLGR_SEGMENT_PROGRESS_TIMEOUT
                + " EXPERIMENT_RUN_SEED:" + EXPERIMENT_RUN_SEED
                + " STUDY_RUN_TAG:" + STUDY_RUN_TAG
                + " STUDY_OUTPUT_DIR:" + STUDY_OUTPUT_DIR
                + " ENABLE_BACKGROUND_TRAFFIC:" + ENABLE_BACKGROUND_TRAFFIC
                + " ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC:" + ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC
                + " BACKGROUND_TRAFFIC_FLOW_COUNT:" + BACKGROUND_TRAFFIC_FLOW_COUNT
                + " BLOCKCHAIN_TRANSACTION_FLOW_COUNT:" + BLOCKCHAIN_TRANSACTION_FLOW_COUNT
                + " BACKGROUND_TRAFFIC_START_TIME:" + BACKGROUND_TRAFFIC_START_TIME
                + " BACKGROUND_TRAFFIC_STABLE_TIME:" + BACKGROUND_TRAFFIC_STABLE_TIME
                + " BACKGROUND_TRAFFIC_PEAK_TIME:" + BACKGROUND_TRAFFIC_PEAK_TIME
                + " BACKGROUND_TRAFFIC_RETURN_TIME:" + BACKGROUND_TRAFFIC_RETURN_TIME
                + " BACKGROUND_TRAFFIC_END_TIME:" + BACKGROUND_TRAFFIC_END_TIME
                + " BACKGROUND_TRAFFIC_GAUSSIAN_SIGMA_TIME:" + BACKGROUND_TRAFFIC_GAUSSIAN_SIGMA_TIME
                + " BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW:" + BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW
                + " BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW:" + BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW
                + " TRANSACTION_LOAD_BASELINE_RATE_RATIO:" + TRANSACTION_LOAD_BASELINE_RATE_RATIO
                + " EXPERIMENT_B_TRANSACTION_LOAD_MULTIPLIER:" + EXPERIMENT_B_TRANSACTION_LOAD_MULTIPLIER
                + " BLOCKCHAIN_TRANSACTION_RATE_RATIO:" + BLOCKCHAIN_TRANSACTION_RATE_RATIO
                + " TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US:" + TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US
                + " TIME_SENSITIVE_LATENCY_INTERVAL_COUNT:" + TIME_SENSITIVE_LATENCY_INTERVAL_COUNT
                + " TIME_SENSITIVE_ON_CHAIN_TIME_POLICY:FIRST_REPLICA_COMMIT_EXECUTE_COMPLETION"
                + " TIME_SENSITIVE_INTERVAL_ATTRIBUTION:GENERATION_TIME"
                + " TIME_SENSITIVE_CUMULATIVE_POLICY:FULL_LATENCY_WHEN_STRICTLY_ABOVE_THRESHOLD"
                + " ENABLE_BFT_STOP_BY_TIME:" + ENABLE_BFT_STOP_BY_TIME
                + " ENABLE_BFT_STOP_BY_HEIGHT:" + ENABLE_BFT_STOP_BY_HEIGHT
                + " ENABLE_BFT_STOP_BY_FULL_BLOCK_QC_COUNT:" + ENABLE_BFT_STOP_BY_FULL_BLOCK_QC_COUNT
                + " EXPERIMENT_C_FULL_BLOCK_QC_TARGET:" + EXPERIMENT_C_FULL_BLOCK_QC_TARGET
                + " EXPERIMENT_C_CYCLE_INTERVAL:" + EXPERIMENT_C_CYCLE_INTERVAL
                + " EXPERIMENT_C_LOAD_STEP_TENTHS:" + EXPERIMENT_C_LOAD_STEP_TENTHS
                + " EXPERIMENT_C_INITIAL_LOAD_MULTIPLIER:" + ExperimentCLoadController.formattedCurrentMultiplier()
                + " BFT_STOP_TIME:" + BFT_STOP_TIME
                + " BLOCK_STOP_HEIGHT:" + BLOCK_STOP_HEIGHT
                + " BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME:" + BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME
                + " Block_Consensus_Mode:" + Block_Consensus_Mode;
    }

	/**
     * 默认实验入口，当前已经合并了原先的 HotStuff100 长实验逻辑，
     * 并扩展为 PBFT / HotStuff / ISS-HotStuff / OLGR-BFT 共用的 100 节点 BFT 实验入口：
     * 只跑 1 个 epoch、默认走命令行/日志路径、不再打开实时图表窗口，并在 finally 中统一恢复全局配置。
	 *
	 */
    private static void runSharedBftExperiment100(String experimentLabel) throws InterruptedException {
        if (!"TSNBlock.node.consensus.PBFT".equals(ALGO)
                && !"TSNBlock.node.consensus.HotStuff".equals(ALGO)
                && !"TSNBlock.node.consensus.ISSHotStuff".equals(ALGO)
                && !"TSNBlock.node.consensus.OLGRBFT".equals(ALGO)) {
            throw new IllegalStateException(
                    experimentLabel + " 当前只支持 100 节点 PBFT / HotStuff / ISS-HotStuff / OLGR-BFT 实验，"
                            + "current=" + ALGO
            );
        }
        int oldNumOfNodes = NUM_OF_NODES;
        int oldIssParallelLeaderCount = ISS_PARALLEL_LEADER_COUNT;
        int oldIssBucketCount = ISS_BUCKET_COUNT;
        int oldBackgroundFlowCount = BACKGROUND_TRAFFIC_FLOW_COUNT;
        int oldBlockchainTxnFlowCount = BLOCKCHAIN_TRANSACTION_FLOW_COUNT;
        long oldSimulationEpoch = SimulationEpoch;

        try {
            // 每个 JVM 正常只运行一轮实验；这里仍显式重置 Main 随机源，保证未来同 JVM
            // 复用入口时，同一种子也能得到一致的拓扑辅助随机序列。
            random = new Random(EXPERIMENT_RUN_SEED + 2L);
            NUM_OF_NODES = 100;
            refreshIssDefaultsForNodeCountChange(oldNumOfNodes);
            validateBftStopConfiguration();
            BACKGROUND_TRAFFIC_FLOW_COUNT = NUM_OF_NODES;
            BLOCKCHAIN_TRANSACTION_FLOW_COUNT = NUM_OF_NODES;
            SimulationEpoch = 1;

            initializeDebugSetMap(NUM_OF_NODES);
            OutFileInitial(BitcoinMode);

            long start = System.currentTimeMillis();
            String runtimeSummary = buildBftExperimentRuntimeSummary(experimentLabel);
            System.out.println(experimentLabel + " start");
            System.out.println(runtimeSummary);
            DEBUGGER_TEXT_FILE.println(experimentLabel + " start");
            DEBUGGER_TEXT_FILE.println(runtimeSummary);
            ROUTING_TEXT_FILE.println(experimentLabel + " start");
            ROUTING_TEXT_FILE.println(runtimeSummary);
            ROUTING_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
            ROUTING_TEXT_FILE.println("{");
            ROUTING_TEXT_FILE.println("\"NodeNumber: " + NUM_OF_NODES + "Epoch: " + SimulationEpoch +"\":[");
            if(MESSAGESCHEDULEDMODE && CONSENSUS_PRE_TEXT_FILE != null){
                CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
                CONSENSUS_PRE_TEXT_FILE.println(runtimeSummary);
            }

            constructPBFTNetworkWithAllNodes(NUM_OF_NODES);
            long scheduleEnd = System.currentTimeMillis();
            System.out.println("NodeNumber: " + NUM_OF_NODES
                    + "The " + SimulationEpoch + " Epoch schedule finished,End timestamp:" + scheduleEnd
                    + " cost:" + (scheduleEnd - start));

            // 合并后的默认入口不再弹出实时图表窗口，避免 100 节点长实验被 Swing UI 拖慢或阻塞。
            if(MESSAGESCHEDULEDMODE){
                scheduleProcess(false);
            }
            try {
                PropagationMain();
            } catch (Throwable throwable) {
                writeBftDiagnosticLine(buildBftAbortSummary(throwable));
                dumpIssStateSummaryIfAvailable("ABORT_BY_EXCEPTION");
                flushExperimentOutputFiles();
                throw throwable;
            }

            if(BitcoinMode) {
                BitcoinLog(start, getCurrentTime());
            }
            else if(PBFTMode){
                PBFTLog();
            }
            // 动态成员 manager 与全局区块链交易档案会在 ResetSimulator() 中清空。所有依赖最终 P/version/event
            // 计数的 collector 必须先落盘；closeExperimentOutputFiles() 仍会幂等关闭 writer。
            flushExperimentOutputFiles();
            ResetSimulator();
            long end = System.currentTimeMillis();
            System.out.println("NodeNumber: " + NUM_OF_NODES
                    + "The " + SimulationEpoch + " Epoch finished,End timestamp:" + end
                    + " cost:" + (end - start));
            DEBUGGER_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + " Epoch finished,End timestamp:" + end + " cost:" + (end - start));
            DEBUGGER_TEXT_FILE.println("SimulationFinished");
        } finally {
            closeExperimentOutputFiles();
            NUM_OF_NODES = oldNumOfNodes;
            ISS_PARALLEL_LEADER_COUNT = oldIssParallelLeaderCount;
            ISS_BUCKET_COUNT = oldIssBucketCount;
            BACKGROUND_TRAFFIC_FLOW_COUNT = oldBackgroundFlowCount;
            BLOCKCHAIN_TRANSACTION_FLOW_COUNT = oldBlockchainTxnFlowCount;
            SimulationEpoch = oldSimulationEpoch;
        }
	}

    /**
     * 兼容旧入口。
     * 旧方法名虽然保留了 HotStuff100，但实际已经委托给统一的 ExperimentZero；
     * 当前真正运行哪个协议，取决于 SimulationConfiguration.ALGO，而不是这个方法名。
     */
    public static void ExperimentHotStuff100() throws InterruptedException {
        ExperimentZero();
    }

	/**
	 * 实验一 30个节点下 四种模式在相同网络下 共识时间的分布与预测时间对比
	 * 1000高度
	 *
	 * @param numNodes the num nodes const=30
	 */
	public static void ExperimentOne(int numNodes){
		BLOCK_STOP_HEIGHT = 1000;
		NUM_OF_NODES = numNodes;
		OutFileInitialOne();
		DEBUGGER_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		ROUTING_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		ROUTING_TEXT_FILE.println("{");
		ROUTING_TEXT_FILE.println("\"NodeNumber: " + NUM_OF_NODES + "Epoch: " + SimulationEpoch +"\":[");

		//************************************//
		//-       PropagationMain主函数       -//
		//************************************//
		// 运行模拟退火算法
		MESSAGESCHEDULEDMODE = false;
		SH_IteraTimeAssignMode = false;
		RPP = false;
		constructPBFTNetworkWithAllNodes(NUM_OF_NODES);
		PropagationMain();// 蒙特卡洛实验
		PBFTLog();// 打印实验信息

		MESSAGESCHEDULEDMODE = true;
		SH_IteraTimeAssignMode = true;
		RPP = false;
		HotResetSimulator();// 不刷新网络实验
		CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		scheduleProcess(false);
		PropagationMain();// 蒙特卡洛实验
		PBFTLog();// 打印实验信息

		MESSAGESCHEDULEDMODE = true;
		SH_IteraTimeAssignMode = false;
		RPP = true;
		HotResetSimulator();// 不刷新网络实验
		CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		scheduleProcess(false);
		PropagationMain();// 蒙特卡洛实验
		PBFTLog();// 打印实验信息

		MESSAGESCHEDULEDMODE = true;
		SH_IteraTimeAssignMode = true;
		RPP = true;
		HotResetSimulator();// 不刷新网络实验
		CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		scheduleProcess(false);
		PropagationMain();// 蒙特卡洛实验
		PBFTLog();// 打印实验信息

		DEBUGGER_TEXT_FILE.println("SimulationFinished");
	}
	/**
	 * 实验二 随节点增加 有单跳调度比无单跳调度的RRP模式更能保持预测有效性
	 * 100高度
	 *
	 * @param EpochNodes 从10到该目标节点数
	 */
	public static void ExperimentTwo(int EpochNodes){
		BLOCK_STOP_HEIGHT = 100;
		OutFileInitialTwo();
		DEBUGGER_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		ROUTING_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		ROUTING_TEXT_FILE.println("{");
		ROUTING_TEXT_FILE.println("\"NodeNumber: " + NUM_OF_NODES + "Epoch: " + SimulationEpoch +"\":[");

		//************************************//
		//-       PropagationMain主函数       -//
		//************************************//
		for(int numNodes = 10;numNodes<=EpochNodes;numNodes++){
			NUM_OF_NODES = numNodes;
			MESSAGESCHEDULEDMODE = true;
			SH_IteraTimeAssignMode = false;
			RPP = true;
			constructPBFTNetworkWithAllNodes(NUM_OF_NODES);
			CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
			scheduleProcess(false);
			PropagationMain();// 蒙特卡洛实验
			PBFTLog();// 打印实验信息

			MESSAGESCHEDULEDMODE = true;
			SH_IteraTimeAssignMode = true;
			RPP = true;
			HotResetSimulator();// 不刷新网络实验
			CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
			scheduleProcess(false);
			PropagationMain();// 蒙特卡洛实验
			PBFTLog();// 打印实验信息

			ResetSimulator();// 刷新网络实验
		}
		DEBUGGER_TEXT_FILE.println("SimulationFinished");
	}
	public static double Mode1ReTrans = 0;
	public static double Mode2ReTrans = 0;
	public static double Mode3ReTrans = 0;
	public static double Mode4ReTrans = 0;
	/**
	 * 实验三 随节点增加 四种模式的重传率对比
	 * 100高度
	 *
	 * @param EpochNodes 从10到该目标节点数
	 */
	public static void ExperimentThree(int EpochNodes){
		BLOCK_STOP_HEIGHT = 100;
		OutFileInitialThree();
		DEBUGGER_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		ROUTING_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		ROUTING_TEXT_FILE.println("{");
		ROUTING_TEXT_FILE.println("\"NodeNumber: " + NUM_OF_NODES + "Epoch: " + SimulationEpoch +"\":[");

		//************************************//
		//-       PropagationMain主函数       -//
		//************************************//
		RETRANSMISSION_TEXT_FILE.println("numNodes,Mode1,Mode2,Mode3,Mode4");
		for(int numNodes = 10;numNodes<=EpochNodes;numNodes++){
			NUM_OF_NODES = numNodes;
			RTO_RTTFactor = 4;
			MESSAGESCHEDULEDMODE = false;
			SH_IteraTimeAssignMode = false;
			RPP = false;
			constructPBFTNetworkWithAllNodes(NUM_OF_NODES);
			PropagationMain();// 蒙特卡洛实验
			PBFTLog();// 打印实验信息
			Mode1ReTrans = RetransRate();

			MESSAGESCHEDULEDMODE = true;
			SH_IteraTimeAssignMode = true;
			RPP = false;
			HotResetSimulator();// 不刷新网络实验
			CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
			scheduleProcess(false);
			PropagationMain();// 蒙特卡洛实验
			PBFTLog();// 打印实验信息
			Mode2ReTrans = RetransRate();

			MESSAGESCHEDULEDMODE = true;
			SH_IteraTimeAssignMode = false;
			RPP = true;
			HotResetSimulator();// 不刷新网络实验
			CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
			scheduleProcess(false);
			PropagationMain();// 蒙特卡洛实验
			PBFTLog();// 打印实验信息
			Mode3ReTrans = RetransRate();

			RTO_RTTFactor = 6;
			MESSAGESCHEDULEDMODE = true;
			SH_IteraTimeAssignMode = true;
			RPP = true;
			HotResetSimulator();// 不刷新网络实验
			CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
			scheduleProcess(false);
			PropagationMain();// 蒙特卡洛实验
			PBFTLog();// 打印实验信息
			Mode4ReTrans = RetransRate();

			RETRANSMISSION_TEXT_FILE.printf("%d,%.6f,%.6f,%.6f,%.6f%n", NUM_OF_NODES, Mode1ReTrans, Mode2ReTrans, Mode3ReTrans, Mode4ReTrans);
			RETRANSMISSION_TEXT_FILE.flush();

			ResetSimulator();// 刷新网络实验
		}
		DEBUGGER_TEXT_FILE.println("SimulationFinished");
	}
	/**
	 * 实验四 30个节点下 贪婪启发式解比模拟退火算法的效果整体更优
	 * 1000次迭代
	 *
	 * @param numNodes the num nodes
	 */
	public static void ExperimentFour(int numNodes){
		BLOCK_STOP_HEIGHT = 10;
		NUM_OF_NODES = numNodes;
		OutFileInitialFour();
		DEBUGGER_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		ROUTING_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		ROUTING_TEXT_FILE.println("{");
		ROUTING_TEXT_FILE.println("\"NodeNumber: " + NUM_OF_NODES + "Epoch: " + SimulationEpoch +"\":[");

		//************************************//
		//-       PropagationMain主函数       -//
		//************************************//
		// 运行模拟退火算法
		MESSAGESCHEDULEDMODE = true;
		SH_IteraTimeAssignMode = true;
		RPP = true;
		QSIMULATEDANNEALINGMODE = true;
		constructPBFTNetworkWithAllNodes(NUM_OF_NODES);
		CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		RealTimeLossLineChart AnnealExample = new RealTimeLossLineChart();
		AnnealExample.setSize(800, 600);
		AnnealExample.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
		// AnnealExample.setVisible(true);
		AnnealExample.Annealing();

		DEBUGGER_TEXT_FILE.println("SimulationFinished");
	}
    /**
     * Construct network with the provided number of nodes. PoW版本
     *
     * @param numNodes the num nodes
     */
    public static void constructPoWNetworkWithAllNodes(int numNodes) {

        // Random distribution of nodes per region
        double[] regionDistribution = getRegionDistribution();
        List<Integer> regionList = makeRandomListFollowDistribution(regionDistribution, false);

        // Random distribution of node degrees
        double[] degreeDistribution = getDegreeDistribution();
        List<Integer> degreeList = makeRandomListFollowDistribution(degreeDistribution, true);

        // List of nodes using compact block relay.
        List<Boolean> useCBRNodes = makeRandomList(CBR_USAGE_RATE);

        // List of churn nodes.
        List<Boolean> churnNodes = makeRandomList(CHURN_NODE_RATE);

        // List of churn nodes.
        List<Boolean> insistNodes = makeRandomList(INSIST_NODE_RATE);

        for (int id = 1; id <= numNodes; id++) {
            // Each node gets assigned a region, its degree, mining power, routing table and
            // consensus algorithm
            MiningEnd miningEnd = new MiningEnd(
                    id, degreeList.get(id - 1) + 1, regionList.get(id - 1), genMiningPower(), TABLE,
                    ALGO, useCBRNodes.get(id - 1), churnNodes.get(id - 1),insistNodes.get(id - 1)
            );
            // Add the node to the list of simulated nodes
            addEnd(miningEnd);

            OUT_JSON_FILE.print("{");
            OUT_JSON_FILE.print("\"kind\":\"add-node\",");
            OUT_JSON_FILE.print("\"content\":{");
            OUT_JSON_FILE.print("\"timestamp\":0,");
            OUT_JSON_FILE.print("\"node-id\":" + id + ",");
            OUT_JSON_FILE.print("\"region-id\":" + regionList.get(id - 1));
            OUT_JSON_FILE.print("}");
            OUT_JSON_FILE.print("},");
            OUT_JSON_FILE.flush();

        }

        // SimplexLink newly generated nodes
        for (End end : getSimulatedEnds()) {
            end.joinConsensus();
        }

        // Designates a random node (nodes in list are randomized) to mint the genesis block
    }
    // 仿真的排队时间重置
    public static void MESSAGEQUEUETIME_reset() {
        MESSAGEQUEUETIME.clear();
        MESSAGEQUEUETIME_init();
    }
    /**
     * 调度过程 OUTPUT:初始化messageScheduled
     *
     */
    public static void scheduleProcess(boolean StableFlag){
		long startSchduTime = System.currentTimeMillis();
		if(StableFlag){// 是否使用文档版本的调度
			// SMR3SchedulingStable.ScheduleMain((int) PBFTBLOCKINTERVAL, true);// 带有调度算法的共识时间预测
		}
		else{
			SMR3SchedulingNoQueue.ScheduleMain((int) PBFTBLOCKINTERVAL, true);// 带有调度算法的共识时间预测
		}
		long endSchedulingTime = System.currentTimeMillis();
		System.out.println("Total SMR3Scheduling time taken: " + (endSchedulingTime - startSchduTime));
        // Designates a random node (nodes in list are randomized) to mint the genesis block
    }
    // 构建网络拓扑平替Dense Net连接，由MPLS分层结构建立网络
    public static void MPLS_Net_init(int numNodes, int regionID){
        try {
            // MPLS Initial
            NetDev MPLS_Core_NetDev = (NetDev) Class.forName(BENETDEV).getConstructor(
                    int.class, int.class, String.class, int.class).newInstance(
                    numNodes + regionID + 1, 0 , BENETDEVTABLE, 0);
            // PBFT 候选主网；HotStuff/ISSHotStuff 不再使用候选节点设计，因此不会把节点区域接入这里。
            NetDev MPLS_Candidate_NetDev = (NetDev) Class.forName(BENETDEV).getConstructor(
                    int.class, int.class, String.class, int.class).newInstance(
                    numNodes + regionID + 2, 0 , BENETDEVTABLE, 0);
            // 园区内网
            NetDev MPLS_Internetwork_NetDev = (NetDev) Class.forName(BENETDEV).getConstructor(
                    int.class, int.class, String.class, int.class).newInstance(
                    numNodes + regionID + 3, 0 , BENETDEVTABLE, 0);
            // 园区外网
            NetDev MPLS_InterNet_NetDev = (NetDev) Class.forName(BENETDEV).getConstructor(
                    int.class, int.class, String.class, int.class).newInstance(
                    numNodes + regionID + 4, 0 , BENETDEVTABLE, 0);
            // 互联内网 非MPLS
            NetDev InternNet_NetDev = (NetDev) Class.forName(BENETDEV).getConstructor(
                    int.class, int.class, String.class, int.class).newInstance(
                    numNodes + regionID + 5, 0 , BENETDEVTABLE, 0);
            ROUTING_TEXT_FILE.print("{");
            ROUTING_TEXT_FILE.print("\"kind\":\"" + MPLS_Core_NetDev.identify() + "\",");
            ROUTING_TEXT_FILE.print("\"node-id\":" + MPLS_Core_NetDev.getNodeID() + ",");
            ROUTING_TEXT_FILE.print("\"region-id\":" + 0);
            ROUTING_TEXT_FILE.print("},");
            ROUTING_TEXT_FILE.print("{");
            ROUTING_TEXT_FILE.print("\"kind\":\"" + MPLS_Candidate_NetDev.identify() + "\",");
            ROUTING_TEXT_FILE.print("\"node-id\":" + MPLS_Candidate_NetDev.getNodeID() + ",");
            ROUTING_TEXT_FILE.print("\"region-id\":" + 0);
            ROUTING_TEXT_FILE.print("},");
            ROUTING_TEXT_FILE.print("{");
            ROUTING_TEXT_FILE.print("\"kind\":\"" + MPLS_Internetwork_NetDev.identify() + "\",");
            ROUTING_TEXT_FILE.print("\"node-id\":" + MPLS_Internetwork_NetDev.getNodeID() + ",");
            ROUTING_TEXT_FILE.print("\"region-id\":" + 0);
            ROUTING_TEXT_FILE.print("},");
            ROUTING_TEXT_FILE.print("{");
            ROUTING_TEXT_FILE.print("\"kind\":\"" + MPLS_InterNet_NetDev.identify() + "\",");
            ROUTING_TEXT_FILE.print("\"node-id\":" + MPLS_InterNet_NetDev.getNodeID() + ",");
            ROUTING_TEXT_FILE.print("\"region-id\":" + 0);
            ROUTING_TEXT_FILE.print("},");
            ROUTING_TEXT_FILE.print("{");
            ROUTING_TEXT_FILE.print("\"kind\":\"" + MPLS_Core_NetDev.identify() + "\",");
            ROUTING_TEXT_FILE.print("\"node-id\":" + MPLS_Core_NetDev.getNodeID() + ",");
            ROUTING_TEXT_FILE.print("\"region-id\":" + 0);
            ROUTING_TEXT_FILE.print("},");
            ROUTING_TEXT_FILE.print("{");
            ROUTING_TEXT_FILE.print("\"kind\":\"" + MPLS_Candidate_NetDev.identify() + "\",");
            ROUTING_TEXT_FILE.print("\"node-id\":" + MPLS_Candidate_NetDev.getNodeID() + ",");
            ROUTING_TEXT_FILE.print("\"region-id\":" + 0);
            ROUTING_TEXT_FILE.print("},");
            ROUTING_TEXT_FILE.print("{");
            ROUTING_TEXT_FILE.print("\"kind\":\"" + MPLS_Internetwork_NetDev.identify() + "\",");
            ROUTING_TEXT_FILE.print("\"node-id\":" + MPLS_Internetwork_NetDev.getNodeID() + ",");
            ROUTING_TEXT_FILE.print("\"region-id\":" + 0);
            ROUTING_TEXT_FILE.print("},");
            ROUTING_TEXT_FILE.print("{");
            ROUTING_TEXT_FILE.print("\"kind\":\"" + InternNet_NetDev.identify() + "\",");
            ROUTING_TEXT_FILE.print("\"node-id\":" + InternNet_NetDev.getNodeID() + ",");
            ROUTING_TEXT_FILE.print("\"region-id\":" + 0);
            ROUTING_TEXT_FILE.print("},");
            for(NetDev netdev:SIMULATED_NET_DEVS){
                netdev.buildLink(InternNet_NetDev, Internetwork_Delay, NetDevMTUTransmissionDelay);
                if(ALGO.equals("TSNBlock.node.consensus.PBFT") && netdev.getRegionID()==1){// PBFT 候选节点LAN
                    netdev.buildLink(MPLS_Candidate_NetDev, MPLS_Delay, MPLS_OutBound_NetDevMTUTransmissionDelay);
                    continue;
                }
                if(false){// 园区外网
                    netdev.buildLink(MPLS_InterNet_NetDev, MPLS_Delay, MPLS_OutBound_NetDevMTUTransmissionDelay);
                }else {// 园区内网
                    netdev.buildLink(MPLS_Internetwork_NetDev, MPLS_Delay, MPLS_OutBound_NetDevMTUTransmissionDelay);
                }
            }
            addHop(MPLS_Core_NetDev);
            System.out.println("MPLS_Core_NetDev:"+MPLS_Core_NetDev.getNodeID());
            addHop(MPLS_Candidate_NetDev);
            System.out.println("MPLS_Candidate_NetDev:"+MPLS_Candidate_NetDev.getNodeID());
            addHop(MPLS_InterNet_NetDev);
            System.out.println("MPLS_InterNet_NetDev:"+MPLS_InterNet_NetDev.getNodeID());
            addHop(MPLS_Internetwork_NetDev);
            System.out.println("MPLS_Internetwork_NetDev:"+MPLS_Internetwork_NetDev.getNodeID());
            addHop(InternNet_NetDev);
            System.out.println("InternNet_NetDev:"+InternNet_NetDev.getNodeID());
            // MPLS
            // 主干带宽大
            MPLS_Core_NetDev.buildLink(MPLS_Candidate_NetDev, MPLS_HBW_Delay, MPLS_InBound_NetDevMTUTransmissionDelay);
            MPLS_Core_NetDev.buildLink(MPLS_InterNet_NetDev, MPLS_HBW_Delay, MPLS_InBound_NetDevMTUTransmissionDelay);
            MPLS_Core_NetDev.buildLink(MPLS_Internetwork_NetDev, MPLS_HBW_Delay, MPLS_InBound_NetDevMTUTransmissionDelay);
            MPLS_Candidate_NetDev.buildLink(MPLS_InterNet_NetDev, MPLS_HBW_Delay,MPLS_InBound_NetDevMTUTransmissionDelay);
            MPLS_Candidate_NetDev.buildLink(MPLS_Internetwork_NetDev, MPLS_HBW_Delay,MPLS_InBound_NetDevMTUTransmissionDelay);
            MPLS_InterNet_NetDev.buildLink(MPLS_Internetwork_NetDev, MPLS_HBW_Delay,MPLS_InBound_NetDevMTUTransmissionDelay);
            // Internetwork
            InternNet_NetDev.buildLink(MPLS_Candidate_NetDev, Internetwork_Delay, MPLS_OutBound_NetDevMTUTransmissionDelay);
            InternNet_NetDev.buildLink(MPLS_Internetwork_NetDev, Internetwork_Delay, MPLS_OutBound_NetDevMTUTransmissionDelay);
            InternNet_NetDev.buildLink(MPLS_InterNet_NetDev, Internetwork_Delay, MPLS_OutBound_NetDevMTUTransmissionDelay);
            // 初始化MPLS的LSP
            // 候选网与内网
            NetDevPair KeyLAN_PairLAN = new NetDevPair(MPLS_Candidate_NetDev, MPLS_Internetwork_NetDev);
            NetDevPairMap.put(1,KeyLAN_PairLAN);
            LSP KeyLAN_PairLAN_TS_LSP = new LSP();
            KeyLAN_PairLAN_TS_LSP.LSP.add(KeyLAN_PairLAN.sender.getNodeID());
            KeyLAN_PairLAN_TS_LSP.LSP.add(KeyLAN_PairLAN.receiver.getNodeID());
            LSP_TS.put(1,KeyLAN_PairLAN_TS_LSP);
            LSP KeyLAN_PairLAN_HBW_LSP = new LSP();
            KeyLAN_PairLAN_HBW_LSP.LSP.add(KeyLAN_PairLAN.sender.getNodeID());
            KeyLAN_PairLAN_HBW_LSP.LSP.add(MPLS_Core_NetDev.getNodeID());
            KeyLAN_PairLAN_HBW_LSP.LSP.add(KeyLAN_PairLAN.receiver.getNodeID());
            LSP_HBW.put(1,KeyLAN_PairLAN_HBW_LSP);
            NetDevPair PairLAN_KeyLAN = new NetDevPair(MPLS_Internetwork_NetDev, MPLS_Candidate_NetDev);
            NetDevPairMap.put(2,PairLAN_KeyLAN);
            LSP PairLAN_KeyLAN_TS_LSP = new LSP();
            PairLAN_KeyLAN_TS_LSP.LSP.add(PairLAN_KeyLAN.sender.getNodeID());
            PairLAN_KeyLAN_TS_LSP.LSP.add(PairLAN_KeyLAN.receiver.getNodeID());
            LSP_TS.put(2,PairLAN_KeyLAN_TS_LSP);
            LSP PairLAN_KeyLAN_HBW_LSP = new LSP();
            PairLAN_KeyLAN_HBW_LSP.LSP.add(PairLAN_KeyLAN.sender.getNodeID());
            PairLAN_KeyLAN_HBW_LSP.LSP.add(MPLS_Core_NetDev.getNodeID());
            PairLAN_KeyLAN_HBW_LSP.LSP.add(PairLAN_KeyLAN.receiver.getNodeID());
            LSP_HBW.put(2,PairLAN_KeyLAN_HBW_LSP);
            // 候选网与外网
            NetDevPair KeyLAN_InterNet = new NetDevPair(MPLS_Candidate_NetDev, MPLS_InterNet_NetDev);
            NetDevPairMap.put(3,KeyLAN_InterNet);
            LSP KeyLAN_InterNet_TS_LSP = new LSP();
            KeyLAN_InterNet_TS_LSP.LSP.add(KeyLAN_InterNet.sender.getNodeID());
            KeyLAN_InterNet_TS_LSP.LSP.add(KeyLAN_InterNet.receiver.getNodeID());
            LSP_TS.put(3,KeyLAN_InterNet_TS_LSP);
            LSP KeyLAN_InterNet_HBW_LSP = new LSP();
            KeyLAN_InterNet_HBW_LSP.LSP.add(KeyLAN_InterNet.sender.getNodeID());
            KeyLAN_InterNet_HBW_LSP.LSP.add(MPLS_Core_NetDev.getNodeID());
            KeyLAN_InterNet_HBW_LSP.LSP.add(KeyLAN_InterNet.receiver.getNodeID());
            LSP_HBW.put(3,KeyLAN_InterNet_HBW_LSP);
            NetDevPair InterNet_KeyLAN = new NetDevPair(MPLS_InterNet_NetDev, MPLS_Candidate_NetDev);
            NetDevPairMap.put(4,InterNet_KeyLAN);
            LSP InterNet_KeyLAN_TS_LSP = new LSP();
            InterNet_KeyLAN_TS_LSP.LSP.add(InterNet_KeyLAN.sender.getNodeID());
            InterNet_KeyLAN_TS_LSP.LSP.add(InterNet_KeyLAN.receiver.getNodeID());
            LSP_TS.put(4,InterNet_KeyLAN_TS_LSP);
            LSP InterNet_KeyLAN_HBW_LSP = new LSP();
            InterNet_KeyLAN_HBW_LSP.LSP.add(InterNet_KeyLAN.sender.getNodeID());
            InterNet_KeyLAN_HBW_LSP.LSP.add(MPLS_Core_NetDev.getNodeID());
            InterNet_KeyLAN_HBW_LSP.LSP.add(InterNet_KeyLAN.receiver.getNodeID());
            LSP_HBW.put(4,InterNet_KeyLAN_HBW_LSP);
            // 内到外网
            NetDevPair PairLAN_InterNet = new NetDevPair(MPLS_Internetwork_NetDev, MPLS_InterNet_NetDev);
            NetDevPairMap.put(5,PairLAN_InterNet);
            LSP PairLAN_InterNet_TS_LSP = new LSP();
            PairLAN_InterNet_TS_LSP.LSP.add(PairLAN_InterNet.sender.getNodeID());
            PairLAN_InterNet_TS_LSP.LSP.add(PairLAN_InterNet.receiver.getNodeID());
            LSP_TS.put(5,PairLAN_InterNet_TS_LSP);
            LSP PairLAN_InterNet_HBW_LSP = new LSP();
            PairLAN_InterNet_HBW_LSP.LSP.add(PairLAN_InterNet.sender.getNodeID());
            PairLAN_InterNet_HBW_LSP.LSP.add(MPLS_Core_NetDev.getNodeID());
            PairLAN_InterNet_HBW_LSP.LSP.add(PairLAN_InterNet.receiver.getNodeID());
            LSP_HBW.put(5,PairLAN_InterNet_HBW_LSP);
            NetDevPair InterNet_PairLAN = new NetDevPair(MPLS_InterNet_NetDev, MPLS_Internetwork_NetDev);
            NetDevPairMap.put(6,InterNet_PairLAN);
            LSP InterNet_PairLAN_TS_LSP = new LSP();
            InterNet_PairLAN_TS_LSP.LSP.add(InterNet_PairLAN.sender.getNodeID());
            InterNet_PairLAN_TS_LSP.LSP.add(InterNet_PairLAN.receiver.getNodeID());
            LSP_TS.put(6,InterNet_PairLAN_TS_LSP);
            LSP InterNet_PairLAN_HBW_LSP = new LSP();
            InterNet_PairLAN_HBW_LSP.LSP.add(InterNet_PairLAN.sender.getNodeID());
            InterNet_PairLAN_HBW_LSP.LSP.add(MPLS_Core_NetDev.getNodeID());
            InterNet_PairLAN_HBW_LSP.LSP.add(InterNet_PairLAN.receiver.getNodeID());
            LSP_HBW.put(6,InterNet_PairLAN_HBW_LSP);
            printLSPMap(LSP_TS, "LSP_TS");
            printLSPMap(LSP_HBW, "LSP_HBW");
            printNetDevPairMap(NetDevPairMap, "NetDevPairMap");
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
    // 构建WAN拓扑。WAN与Dense/MPLS同级：初始交换机不互相直连，而是接入边缘、汇聚和Gateway层次。
    public static NetDev WAN_Net_init(){
        List<NetDev> initialSwitches = new ArrayList<>(getSimulatedHops());
        if (initialSwitches.isEmpty()) {
            throw new IllegalStateException("WAN topology requires at least one initial switch");
        }

        Random wanRandom = new Random(WAN_TOPOLOGY_RANDOM_SEED);
        // WAN_EDGE_ROUTER_COUNT 是小规模默认下限；100节点时初始交换机可能很多，因此按每个边缘可挂载上限自动扩展。
        int reservedEdgePorts = 1 + Math.max(2, WAN_EDGE_EXTRA_RANDOM_LINKS + 2);
        int safeInitialSwitchesPerEdge = Math.max(1,
                Math.min(WAN_EDGE_MAX_INITIAL_SWITCHES_PER_EDGE, PORTQUEUESIZE - reservedEdgePorts));
        int autoScaledEdgeCount = (int) Math.ceil(
                initialSwitches.size() * (double) WAN_EDGE_ATTACHMENTS_PER_SWITCH / safeInitialSwitchesPerEdge);
        int edgeRouterCount = Math.max(Math.max(1, WAN_EDGE_ROUTER_COUNT), autoScaledEdgeCount);
        System.out.println("WAN edge router count:" + edgeRouterCount + " initialSwitches:" + initialSwitches.size());
        List<NetDev> edgeRouters = new ArrayList<>();
        for (int index = 1; index <= edgeRouterCount; index++) {
            edgeRouters.add(createWanRouter("WAN_EDGE_" + index));
        }

        // 每个初始交换机随机选择若干个边缘路由器作为上联；默认1条上联，边缘路由器可以被多个初始交换机共享。
        int attachmentsPerSwitch = Math.max(1, Math.min(WAN_EDGE_ATTACHMENTS_PER_SWITCH, edgeRouters.size()));
        Map<NetDev, Integer> edgeInitialLoads = new HashMap<>();
        for (NetDev edgeRouter : edgeRouters) {
            edgeInitialLoads.put(edgeRouter, 0);
        }
        for (NetDev initialSwitch : initialSwitches) {
            List<NetDev> candidates = new ArrayList<>(edgeRouters);
            Collections.shuffle(candidates, wanRandom);
            // 先随机打乱再按负载排序：同负载时仍保留随机性，但整体避免少数边缘路由器被初始交换机挂满。
            candidates.sort(Comparator.comparingInt(edgeInitialLoads::get));
            for (int index = 0; index < attachmentsPerSwitch; index++) {
                NetDev edgeRouter = candidates.get(index);
                buildWanNetDevLink(initialSwitch, edgeRouter, wanNetDevDelay(), "initial-switch-to-edge");
                edgeInitialLoads.put(edgeRouter, edgeInitialLoads.get(edgeRouter) + 1);
            }
        }

        // 边缘层内部随机连接：先生成连通树保证所有边缘路由器可达，再追加少量随机边模拟WAN冗余链路。
        connectWanRoutersRandomly(edgeRouters, WAN_EDGE_EXTRA_RANDOM_LINKS, wanRandom);

        NetDev aggregationRouter = createWanRouter("WAN_AGGREGATION");
        for (NetDev edgeRouter : edgeRouters) {
            buildWanNetDevLink(edgeRouter, aggregationRouter, wanNetDevDelay(), "edge-to-aggregation");
        }

        NetDev gatewayRouter = createWanRouter("WAN_GATEWAY");
        buildWanNetDevLink(aggregationRouter, gatewayRouter, Internetwork_Delay, "aggregation-to-gateway");
        return gatewayRouter;
    }

    private static NetDev createWanRouter(String label) {
        try {
            NetDev router = (NetDev) Class.forName(BENETDEV).getConstructor(
                    int.class, int.class, String.class, int.class).newInstance(
                    nextAvailableNodeId(), 0, BENETDEVTABLE, PORTQUEUESIZE);
            print_rout_add(router, router.getRegionID());
            addHop(router);
            System.out.println(label + ":" + router.getNodeID());
            return router;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to create WAN router: " + label, e);
        }
    }

    private static int nextAvailableNodeId() {
        return NODE_MAP.keySet().stream().max(Integer::compareTo).orElse(0) + 1;
    }

    private static int wanNetDevDelay() {
        return (int) (TERMINAL_DELAYBASELEVEL
                + generateLinkDelay(NETDEV_LINKDELAY_DISTRIBUTION) * TIMECONSTANT * DELAYCOEFFICIENT);
    }

    private static void connectWanRoutersRandomly(List<NetDev> routers, int extraLinks, Random wanRandom) {
        if (routers.size() <= 1) {
            return;
        }
        Set<String> existingEdges = new HashSet<>();
        List<NetDev> shuffledRouters = new ArrayList<>(routers);
        Collections.shuffle(shuffledRouters, wanRandom);
        // 用随机顺序链路构成连通骨架，避免随机树退化成星型后把单个边缘路由器端口耗尽。
        for (int index = 1; index < shuffledRouters.size(); index++) {
            NetDev from = shuffledRouters.get(index - 1);
            NetDev to = shuffledRouters.get(index);
            existingEdges.add(wanEdgeKey(from, to));
            buildWanNetDevLink(from, to, wanNetDevDelay(), "edge-random-backbone");
        }

        int maxEdges = routers.size() * (routers.size() - 1) / 2;
        int targetEdges = Math.min(maxEdges, existingEdges.size() + Math.max(0, extraLinks));
        int attempts = 0;
        int maxAttempts = Math.max(routers.size() * routers.size() * 4, 16);
        while (existingEdges.size() < targetEdges && attempts++ < maxAttempts) {
            NetDev from = routers.get(wanRandom.nextInt(routers.size()));
            NetDev to = routers.get(wanRandom.nextInt(routers.size()));
            if (from == to || from.SpareInterfaces.size() <= 1 || to.SpareInterfaces.size() <= 1) {
                continue;
            }
            String key = wanEdgeKey(from, to);
            if (existingEdges.add(key)) {
                buildWanNetDevLink(from, to, wanNetDevDelay(), "edge-extra-random");
            }
        }
    }

    private static String wanEdgeKey(NetDev left, NetDev right) {
        int first = Math.min(left.getNodeID(), right.getNodeID());
        int second = Math.max(left.getNodeID(), right.getNodeID());
        return first + "-" + second;
    }

    private static void buildWanNetDevLink(NetDev from, NetDev to, int delay, String role) {
        if (from.getNeighbors().contains(to)) {
            return;
        }
        if (from.SpareInterfaces.isEmpty() || to.SpareInterfaces.isEmpty()) {
            throw new IllegalStateException("WAN port exhausted while building " + role
                    + ": from=" + from.getNodeID()
                    + " to=" + to.getNodeID());
        }
        from.buildLink(to, delay, NetDevMTUTransmissionDelay);
    }

    // 构建网络拓扑
    public static void Dense_Net_init(){
        // 子网连通
        if(SIMULATED_NET_DEVS.size() >= 4){// 大网络部分连接
            generateConnectedGraph(SIMULATED_NET_DEVS.size(),SIMULATED_NET_DEVS.size()+2);
        }
        else{// 小网络全连接
            for (NetDev netDevA : getSimulatedHops()) {
                ArrayList<NetDev> neighbors = new ArrayList<>(getSimulatedHops());
                neighbors.remove(netDevA);
                for (NetDev netDevB : neighbors) {
                    if(!netDevA.getNeighbors().contains(netDevB)){
                        netDevA.buildLink(netDevB, (int) (TERMINAL_DELAYBASELEVEL + generateLinkDelay(NETDEV_LINKDELAY_DISTRIBUTION) * TIMECONSTANT * DELAYCOEFFICIENT), NetDevMTUTransmissionDelay);
                    }else{
                        System.out.println("neighboring, Size:" + SIMULATED_NET_DEVS.size());
                    }
                }
            }
        }
    }
    //* 工具类 *//
    // 重置调度的消息安排的数据结构，按网络情况重置
    public static void messageScheduled_reset(Map<Integer,Map<Integer, Map<Integer, Map<Integer, Integer>>>> ToReset_messageScheduled){
        ToReset_messageScheduled.clear();
        messageScheduled_init(ToReset_messageScheduled);
    }
    public static void messageScheduled_init(Map<Integer,Map<Integer, Map<Integer, Map<Integer, Integer>>>> THEmessageScheduled){
        Map<Integer, Map<Integer, Map<Integer, Integer>>> hafromMap = new HashMap<Integer, Map<Integer, Map<Integer, Integer>>>();
        THEmessageScheduled.put(1,hafromMap);
        hafromMap = new HashMap<Integer, Map<Integer, Map<Integer, Integer>>>();
        THEmessageScheduled.put(2,hafromMap);
        hafromMap = new HashMap<Integer, Map<Integer, Map<Integer, Integer>>>();
        THEmessageScheduled.put(3,hafromMap);
		if(QSIMULATEDANNEALINGMODE||RPP){
			// for (Map.Entry<Integer, List<Integer>> TheEntry : currentSolution_ForSchedule.MessageList.entrySet()) {
			// 	int key = TheEntry.getKey();
			// 	Map<Integer, Map<Integer, Integer>> timeMap = new HashMap<Integer, Map<Integer, Integer>>();
			// 	if(TheEntry.getValue().size()>0){
			// 		for(int Nodeindex:TheEntry.getValue()){
			// 			Map<Integer, Integer> atimeMap = new HashMap<Integer, Integer>();
			// 			timeMap.put(Nodeindex, atimeMap);
			// 		}
			// 		THEmessageScheduled.get(1).put(key,timeMap);
			// 	}
			// }
			for (End from: SIMULATED_ENDS) {
				Map<Integer, Map<Integer, Integer>> timeMap = new HashMap<Integer, Map<Integer, Integer>>();
				for (End to: SIMULATED_ENDS) {
					Map<Integer, Integer> atimeMap = new HashMap<Integer, Integer>();
					timeMap.put(to.getNodeID(), atimeMap);
				}
				THEmessageScheduled.get(1).put(from.getNodeID(),timeMap);
			}
		}else{
			Map<Integer, Map<Integer, Integer>> timeMap = new HashMap<Integer, Map<Integer, Integer>>();
			for (End neighbor: NODE_MAP.get(1).getRoutingTable().getPeers()) {
				Map<Integer, Integer> atimeMap = new HashMap<Integer, Integer>();
				timeMap.put(neighbor.getNodeID(), atimeMap);
			}
			THEmessageScheduled.get(1).put(NODE_MAP.get(1).getNodeID(),timeMap);
		}
        for (End from: NODE_MAP.get(1).getRoutingTable().getPeers()) {
            Map<Integer, Map<Integer, Integer>> timeMap = new HashMap<Integer, Map<Integer, Integer>>();
            for (End to: SIMULATED_ENDS) {
                Map<Integer, Integer> atimeMap = new HashMap<Integer, Integer>();
                timeMap.put(to.getNodeID(), atimeMap);
            }
            THEmessageScheduled.get(2).put(from.getNodeID(),timeMap);
        }
        for (End from: SIMULATED_ENDS) {
            Map<Integer, Map<Integer, Integer>> timeMap = new HashMap<Integer, Map<Integer, Integer>>();
            for (End to: SIMULATED_ENDS) {
                Map<Integer, Integer> atimeMap = new HashMap<Integer, Integer>();
                timeMap.put(to.getNodeID(), atimeMap);
            }
            THEmessageScheduled.get(3).put(from.getNodeID(),timeMap);
        }
    }
    public static void MESSAGEQUEUETIME_init() {
        Map<Integer, Map<Integer, Map<Integer, QueueTime>>> hafromMap;
        hafromMap = new HashMap<Integer, Map<Integer, Map<Integer, QueueTime>>>();
        MESSAGEQUEUETIME.put(1,hafromMap);
        hafromMap = new HashMap<Integer, Map<Integer, Map<Integer, QueueTime>>>();
        MESSAGEQUEUETIME.put(2,hafromMap);
        hafromMap = new HashMap<Integer, Map<Integer, Map<Integer, QueueTime>>>();
        MESSAGEQUEUETIME.put(3,hafromMap);
        Map<Integer, Map<Integer, QueueTime>> ptimeMap;
        ptimeMap = new HashMap<Integer, Map<Integer, QueueTime>>();
        for (End neighbor: NODE_MAP.get(1).getRoutingTable().getPeers()) {
            Map<Integer, QueueTime> patimeMap = new HashMap<Integer, QueueTime>();
            ptimeMap.put(neighbor.getNodeID(), patimeMap);
        }
        MESSAGEQUEUETIME.get(1).put(NODE_MAP.get(1).getNodeID(),ptimeMap);
        for (End from: NODE_MAP.get(1).getRoutingTable().getPeers()) {
            Map<Integer, Map<Integer, QueueTime>> timeMap = new HashMap<Integer, Map<Integer, QueueTime>>();
            for (End to: SIMULATED_ENDS) {
                Map<Integer, QueueTime> atimeMap = new HashMap<Integer, QueueTime>();
                timeMap.put(to.getNodeID(), atimeMap);
            }
            MESSAGEQUEUETIME.get(2).put(from.getNodeID(),timeMap);
        }
        for (End from: SIMULATED_ENDS) {
            Map<Integer, Map<Integer, QueueTime>> timeMap = new HashMap<Integer, Map<Integer, QueueTime>>();
            for (End to: SIMULATED_ENDS) {
                Map<Integer, QueueTime> atimeMap = new HashMap<Integer, QueueTime>();
                timeMap.put(to.getNodeID(), atimeMap);
            }
            MESSAGEQUEUETIME.get(3).put(from.getNodeID(),timeMap);
        }
        MESSAGEQUEUETIME_initQueueTime();
    }

    // 初始化排队时间的对象 需要先初始化messageScheduled
    private static void MESSAGEQUEUETIME_initQueueTime() {
        for (Integer rootKey : messageScheduled.keySet()) {
            // 获取根节点的值，即 Map<Integer, Map<Integer, Map<Integer, Integer>>> Phase
            Map<Integer, Map<Integer, Map<Integer, Integer>>> level1Map = messageScheduled.get(rootKey);

            // 遍历第一层 Map From
            for (Integer level1Key : level1Map.keySet()) {
                // 获取第二层 Map 的值，即 Map<Integer, Map<Integer, Integer>>
                Map<Integer, Map<Integer, Integer>> level2Map = level1Map.get(level1Key);

                // 遍历第二层 Map To
                for (Integer level2Key : level2Map.keySet()) {
                    // 获取第三层 Map 的值，即 Map<Integer, Integer>
                    Map<Integer, Integer> level3Map = level2Map.get(level2Key);

                    // 遍历第三层 Map Node
                    for (Integer level3Key : level3Map.keySet()) {
                        // 获取最内层的 Integer 值
						System.out.println("rootKey:"+rootKey+"level1key:"+level1Key+"level2key:"+level2Key+"level3key:"+level3Key);
                        MESSAGEQUEUETIME.get(rootKey).get(level1Key).get(level2Key).put(level3Key,new QueueTime());
                    }
                }
            }
        }
    }
    // 建立半连通网络
    public static List<int[]> generateConnectedGraph(int N, int M) {
        Random random = new Random(EXPERIMENT_RUN_SEED + 3L);
        List<int[]> edges = new ArrayList<>();
        Set<String> existingEdges = new HashSet<>();

        // 1. 生成最小生成树，确保连通性
        List<Integer> connected = new ArrayList<>();
        List<Integer> remaining = new ArrayList<>();
        for (int i = 0; i < N; i++) {
            remaining.add(i);
        }

        // 随机选择第一个节点
        connected.add(remaining.remove(random.nextInt(remaining.size())));

        while (!remaining.isEmpty()) {
            int from = connected.get(random.nextInt(connected.size()));
            int to = remaining.remove(random.nextInt(remaining.size()));

            // 添加边到结果中
            edges.add(new int[]{from, to});
            existingEdges.add(edgeKey(from, to));
            connected.add(to);
        }

        // 2. 添加随机边，直到达到 M 条
        while (edges.size() < M) {
            int from = random.nextInt(N);
            int to = random.nextInt(N);

            // 确保无自环且无重复边
            if (from != to && !existingEdges.contains(edgeKey(from, to))) {
                edges.add(new int[]{from, to});
                existingEdges.add(edgeKey(from, to));
            }
        }

        // 3. buildConnection
        for(int[] edge : edges) {
             Node NetDevA = NODE_MAP.get(NUM_OF_NODES + edge[0]+1);
             Node NetDevB = NODE_MAP.get(NUM_OF_NODES + edge[1]+1);
             if(NetDevA.identify()=="NetDev"&&NetDevB.identify()=="NetDev"){
                 // ((NetDev)NetDevA).buildConnection(NetDevB, (int) (generateLinkDelay(NETDEV_LINKDELAY_DISTRIBUTION) * TIMECONSTANT * DELAYCOEFFICIENT * NETDELAYCOEFFICIENT));
                 // TODO 区分内外网
                 ((NetDev)NetDevA).buildLink(NetDevB, 1 , NetDevMTUTransmissionDelay);
             }else {
                 System.out.println("Error Not NetDev");
             }
        }
        return edges;
    }
    public static int mapToCDF(double randomValue, double[] cdf) {
        for (int i = 0; i < cdf.length; i++) {
            if (randomValue <= cdf[i]) {
                return i+1; // 返回对应的值
            }
        }
        return -1; // 如果未匹配，返回默认值
    }
    public static int generateLinkDelay(double[] distribution){
        double rand = random.nextDouble(); // 生成0到1之间的随机数
        return mapToCDF(rand, distribution); // 根据CDF映射随机值
    }
    /**
     * Populate the list using the distribution.
     *
     * @param distribution the distribution
     * @param facum        whether the distribution is cumulative distribution 真是累积分布函数，非是概率密度函数
     * @return array list
     */
    public static ArrayList<Integer> generateRegions(double[] distribution, int nodenum, boolean facum) {
        return generateRegions(distribution, nodenum, facum, NUM_OF_CANDIDATE);
    }

    public static ArrayList<Integer> generateRegions(double[] distribution, int nodenum, boolean facum, int candidatePrefixSize) {
        ArrayList<Integer> list = new ArrayList<>();
        int boundedCandidatePrefixSize = Math.max(0, Math.min(candidatePrefixSize, nodenum));
        nodenum = nodenum - boundedCandidatePrefixSize;
        int index = 0;
        Random random = new Random(EXPERIMENT_RUN_SEED + 4L);
        if (facum) {
            while (nodenum>0) {
                double rand = random.nextDouble(); // 生成0到1之间的随机数
                int mappedValue = mapToCDF(rand, distribution); // 根据CDF映射随机值
                if( mappedValue >= PORTQUEUESIZE){
                    mappedValue = PORTQUEUESIZE - 1;// 保护至少留一个端口外接
                }
                if( nodenum-mappedValue > 0){
                    list.add(mappedValue);
                    nodenum = nodenum - mappedValue;
                }
                else {
                    list.add(nodenum);
                    nodenum = 0;
                }
            }
        }
        else {
            // double acumulative = 0.0;
            // for (; index < distribution.length; index++) {
            //     acumulative += distribution[index];
            //     while (list.size() <= NUM_OF_NODES * acumulative) {
            //         list.add(index);
            //     }
            // }
            // while (list.size() < NUM_OF_NODES) {
            //     list.add(index);
            // }
        }

        Collections.shuffle(list, random);// 打乱顺序
        if (boundedCandidatePrefixSize > 0) {
            // 只有 PBFT 传入候选前缀；HotStuff/ISSHotStuff 传 0，因此不会构造候选节点子网。
            list.add(0, boundedCandidatePrefixSize);// 候选节点构成子网
        }
        return list;
    }
    // 辅助方法：生成边的唯一标识（无向边）
    private static String edgeKey(int a, int b) {
        return a < b ? a + "-" + b : b + "-" + a;
    }

    /**
     * 计算两个数的距离
     * @param a 参数1
     * @param b 参数2
     */
    public static double DifferenceSquare(double a, double b) {
        double difference = a - b;
        return difference * difference;
    }
    /**
     * 计算两个数的差值，如果差值为正则返回其平方，否则返回0
     * @param a 被减数
     * @param b 减数
     * @return 差值为正时的平方值，否则返回0
     */
    public static int positiveDifferenceSquare(int a, int b) {
        int difference = a - b;
        return difference > 0 ? difference * difference : 0;
    }
    // /**
    //  * 返回排队时间损失值
    //  * @param QueueTimePre 预测排队时间
    //  * @param QueueTimeSimulate 仿真排队时间
    //  * @return
    //  */
    // public static double QueueTimeLoss(Map<Integer,Map<Integer, Map<Integer, Map<Integer, QueueTime>>>> QueueTimePre,
    //                                    Map<Integer,Map<Integer, Map<Integer, Map<Integer, QueueTime>>>> QueueTimeSimulate) {
    //     double loss = 0;
    //     for (Integer rootKey : QueueTimePre.keySet()) {
    //         // 获取根节点的值，即 Map<Integer, Map<Integer, Map<Integer, QueueTime>>> Phase
    //         Map<Integer, Map<Integer, Map<Integer, QueueTime>>> level1Map = QueueTimePre.get(rootKey);
    //
    //         // 遍历第一层 Map From
    //         for (Integer level1Key : level1Map.keySet()) {
    //             // 获取第二层 Map 的值，即 Map<Integer, Map<Integer, Integer>>
    //             Map<Integer, Map<Integer, QueueTime>> level2Map = level1Map.get(level1Key);
    //
    //             // 遍历第二层 Map To
    //             for (Integer level2Key : level2Map.keySet()) {
    //                 // 获取第三层 Map 的值，即 Map<Integer, Integer>
    //                 Map<Integer, QueueTime> level3Map = level2Map.get(level2Key);
    //
    //                 // 遍历第三层 Map Node
    //                 for (Integer level3Key : level3Map.keySet()) {
    //                     // 获取最内层的 Integer 值
    //                     if(NODE_MAP.get(level3Key).identify() == "NetDev"){
    //                         int Diff = QueueTimePre.get(rootKey).get(level1Key).get(level2Key).get(level3Key).toNumber() - QueueTimeSimulate.get(rootKey).get(level1Key).get(level2Key).get(level3Key).toNumber();
    //                         System.out.println("Diff:"+Diff+"Q1:"+QueueTimePre.get(rootKey).get(level1Key).get(level2Key).get(level3Key).toNumber()+"Q2:"+QueueTimeSimulate.get(rootKey).get(level1Key).get(level2Key).get(level3Key).toNumber());
    //                         loss += (double) positiveDifferenceSquare(QueueTimePre.get(rootKey).get(level1Key).get(level2Key).get(level3Key).toNumber(),
    //                                 QueueTimeSimulate.get(rootKey).get(level1Key).get(level2Key).get(level3Key).toNumber());
    //
    //                     }
    //                 }
    //             }
    //         }
    //     }
    //     return  Math.sqrt(loss);
    // }
    // // 收敛条件,False表示未收敛
    // public static boolean ConditionConvergence(int PreDictTime, TreeMap<Integer, Double>ConsensusTimeDistribution){
    //     double sumOfWeights = 0.0;
    //     double weightedSumSquaredDeviation = 0.0;
    //
    //     for (Map.Entry<Integer, Double> entry : ConsensusTimeDistribution.entrySet()) {
    //         int time = entry.getKey();
    //         double weight = entry.getValue();
    //
    //         // 计算时间差的平方
    //         double deviation = time - PreDictTime;
    //         weightedSumSquaredDeviation += weight * deviation * deviation;
    //
    //         // 累加权重
    //         sumOfWeights += weight;
    //     }
    //
    //     // 加权均方差
    //     double weightedMeanSquaredDeviation = weightedSumSquaredDeviation / sumOfWeights;
    //
    //     // 判断是否小于500
    //     return weightedMeanSquaredDeviation > 500;
    //     // input oldMessageScheduled、newMessageScheduled
    //     // double totalDifference = 0;
    //     // int count = 0;
    //     // // 平均变化不小于 ScheduleConvergence值
    //     // for (Integer key1 : newMessageScheduled.keySet()) {
    //     //     Map<Integer, Map<Integer, Map<Integer, Integer>>> newLevel2 = newMessageScheduled.get(key1);
    //     //     for (Integer key2 : newLevel2.keySet()) {
    //     //         Map<Integer, Map<Integer, Integer>> newLevel3 = newLevel2.get(key2);
    //     //         for (Integer key3 : newLevel3.keySet()) {
    //     //             Map<Integer, Integer> newLevel4 = newLevel3.get(key3);
    //     //             for (Integer key4 : newLevel4.keySet()) {
    //     //                 Integer newValue = newLevel4.get(key4);
    //     //                 Integer oldValue = oldMessageScheduled.get(key1).get(key2).get(key3).get(key4);
    //     //
    //     //                 if (oldValue != null) {
    //     //                     totalDifference += Math.abs(newValue - oldValue);
    //     //                     count++;
    //     //                 }
    //     //             }
    //     //         }
    //     //     }
    //     // }
    //     //
    //     // if (count == 0) return true; // 防止除以0的情况
    //     // double averageDifference = totalDifference / count;
    //     // System.out.println("Average difference: " + averageDifference);
    //     //
    //     // return averageDifference > ScheduleConvergence;// 如果变化较大则不收敛返回true
    // }

    /**
     * Populate the list using the rate.
     *
     * @param rate the rate of true
     * @return array list
     */
    public static ArrayList<Boolean> makeRandomList(float rate){
        ArrayList<Boolean> list = new ArrayList<>();
        for(int i=0; i < NUM_OF_NODES; i++){
            list.add(i < NUM_OF_NODES*rate);
        }
        Collections.shuffle(list, random);
        return list;
    }
    /**
     * Populate the list using the distribution.
     *
     * @param distribution the distribution
     * @param facum        whether the distribution is cumulative distribution
     * @return array list
     */
    public static ArrayList<Integer> makeRandomListFollowDistribution(double[] distribution, boolean facum) {
        ArrayList<Integer> list = new ArrayList<>();
        int index = 0;

        if (facum) {
            for (; index < distribution.length; index++) {
                while (list.size() <= NUM_OF_NODES * distribution[index]) {
                    list.add(index);
                }
            }
            while (list.size() < NUM_OF_NODES) {
                list.add(index);
            }
        } else {
            double acumulative = 0.0;
            for (; index < distribution.length; index++) {
                acumulative += distribution[index];
                while (list.size() <= NUM_OF_NODES * acumulative) {
                    list.add(index);
                }
            }
            while (list.size() < NUM_OF_NODES) {
                list.add(index);
            }
        }

        Collections.shuffle(list, random);// 打乱顺序
        return list;
    }


    /**
     * Generates a random mining power expressed as Hash Rate, and is the number of mining (hash
     * calculation) executed per millisecond.
     *
     * @return the number of hash  calculations executed per millisecond.
     */
    public static int genMiningPower() {
        double r = random.nextGaussian();

        return Math.max((int) (r * STDEV_OF_MINING_POWER + AVERAGE_MINING_POWER), 1);
    }
    //* 打印类 *//
    /**
     * 打印PBFT有关信息
     *
     */
    public static void PBFTLog(){
		if(NODE_CONSENSUS_TEXT_FILE_FLAG){
			NODE_CONSENSUS_TEXT_FILE.println("SimulatedSendMes NodeNumber: " + NUM_OF_NODES);
			for (Map.Entry<Block, Map<ElectEnd, Long>> BlockEntry : NodeConsensus.entrySet()) {
				for (Map.Entry<ElectEnd, Long> NodeEntry : BlockEntry.getValue().entrySet()) {
					// DEBUGGER_TEXT_FILE.println("Block: " + BlockEntry.getKey() + "\t, Consensus Node Num: " + BlockEntry.getValue().size());
					NODE_CONSENSUS_TEXT_FILE.println("NodeID: " + NodeEntry.getKey() +  " Epoch: " + SimulationEpoch + "Consensus Time: " + NodeEntry.getValue() );
				}
			}
			NODE_CONSENSUS_TEXT_FILE.flush();
		}
        BLOCK_CONSENSUS_TEXT_FILE.println("SimulatedSendMes NodeNumber: " + NUM_OF_NODES);
        for (Map.Entry<Block, Integer> BlockEntry : BlockConsensus.entrySet()) {
            BLOCK_CONSENSUS_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES + "Epoch: " + SimulationEpoch + " Height: " + BlockEntry.getKey().getHeight() + "Block Consensus Time: " + BlockEntry.getValue() );
        }
        BLOCK_CONSENSUS_TEXT_FILE.flush();
		if(RETRANSMISSION_TEXT_FILE_FLAG) {
			RETRANSMISSION_TEXT_FILE.println("SimulatedSendMes NodeNumber: " + NUM_OF_NODES);
			RETRANSMISSION_TEXT_FILE.println("SimulatedSendMes Times: " + getSimulatedSendMesTimes());
			RETRANSMISSION_TEXT_FILE.println("SimulatedResendMes Times: " + getSimulatedResendMesTimes());
			RETRANSMISSION_TEXT_FILE.println("ReSend Rate: " + (double) getSimulatedResendMesTimes() / getSimulatedSendMesTimes());
			RETRANSMISSION_TEXT_FILE.println("OverTimeTimes:" + OverTimeTimes);
			RETRANSMISSION_TEXT_FILE.println("MAXCQFQueueLength:" + DNNetDev.MAXCQFQueueLength);
			RETRANSMISSION_TEXT_FILE.println("MAXOutputQueueTime:" + DNNetDev.MAXOutputQueueTime);
			RETRANSMISSION_TEXT_FILE.println("MAXInputQueueDelay:" + BENetDev.MAXInputQueueDelay);
			RETRANSMISSION_TEXT_FILE.println("CYCLE:" + CYCLE);
			RETRANSMISSION_TEXT_FILE.flush();
		}
    }
    public static void print_rout_add(Node newDev,int regionID){
        ROUTING_TEXT_FILE.print("{");
        ROUTING_TEXT_FILE.print("\"kind\":\"" + newDev.identify() + "\",");
        ROUTING_TEXT_FILE.print("\"node-id\":" + newDev.getNodeID() + ",");
        ROUTING_TEXT_FILE.print("\"region-id\":" + regionID);
        ROUTING_TEXT_FILE.print("},");
    }
    /**
     * 打印网络结构 Network information when block height is <em>blockHeight</em>, in format:
     *
     * <p><em>nodeID_1</em>, <em>nodeID_2</em>
     *
     * <p>meaning there is a connection from nodeID_1 to right nodeID_1.
     *
     * @param blockHeight the index of the graph and the current block height
     */
    //TODO use logger
    //TODO load Graph
    public static void writeGraph(int blockHeight) {
        if(PRINTGRAPH){
            try {
                FileWriter fw = new FileWriter(
                        new File(OUT_FILE_URI.resolve("./output/graph/" + blockHeight + ".txt")), false);
                PrintWriter pw = new PrintWriter(new BufferedWriter(fw));

                for (int index = 1; index <= getSimulatedEnds().size(); index++) {
                    End end = getSimulatedEnds().get(index - 1);
                    for (End neighbor : end.getPeers()) {
                        pw.println(end.getNodeID() + " " + neighbor.getNodeID());
                    }
                }
                pw.close();

            } catch (IOException ex) {
                ex.printStackTrace();
            }
        }
    }
    public static void BitcoinLog(long start,long startStamp) {
        Set<Block> orphans = new HashSet<>();
        Set<Block> UncleCandidates = new HashSet<>();
        Set<Block> OnChainBlock = new HashSet<>();
        Set<Block> OnChainUncleBlock = new HashSet<>();
        float averageOrphansSize;
        int totalOrphansSize = -1;
        int totalUncleCandidatesSize = -1;
        // Gather all known orphans
        int OnZhaoAnCount = -1;
        int RealOrphans = -1;
        int RealUncleCandidates = -1;
        int NotZhaoAnNum = -1;
        int RealNotZhaoAnNum = -1;
        int OutDateOrphan = -1;
        int RealZhaoAnRealNum = -1;
        int AllOrphanCount = -1;

        Block selBlock = ((MiningEnd) getSimulatedEnds().get(0)).getBlock();
        OnChainBlock.add(selBlock);

        // 非GHOST没有叔叔
        if(!GHOST_USE_MODE){

            for (End miningEnd : getSimulatedEnds()) {
                orphans.addAll(((MiningEnd)miningEnd).getOrphans());
            }
            totalOrphansSize = orphans.size();// 总孤块

            orphans.removeAll(OnChainBlock);// 链上的孤块不算

            RealOrphans = orphans.size();// 真孤块数目

            DEBUGGER_TEXT_FILE.println("\"RealOrphans\":" + RealOrphans);// 真孤块数目 valid
        }
        // GHOST统计叔叔
        else{
            for (End miningEnd : getSimulatedEnds()) {
                orphans.addAll(((MiningEnd)miningEnd).getOrphans());
                // TODO Collections.fill();addAll(node.getUncleCandidate().toArray());
                PriorityQueue<Block> UncleCandidate = ((MiningEnd)miningEnd).getUncleCandidate();
                Block uncle = null;
                while((uncle = UncleCandidate.poll())!=null){
                    UncleCandidates.add(uncle);
                }
            }
            Set<Block> orphansCP = new HashSet<>();

            orphansCP.addAll(orphans);
            totalOrphansSize = orphans.size();
            totalUncleCandidatesSize = UncleCandidates.size();// 总候选叔叔
            orphansCP.addAll(OnChainUncleBlock);
            AllOrphanCount = orphansCP.size();// 全孤块 = 真孤块 + 招安

            orphans.removeAll(OnChainBlock);// 链上的孤块不算
            orphans.removeAll(OnChainUncleBlock);// 链上的叔叔不算
            UncleCandidates.removeAll(OnChainBlock);// 链上的不算候选叔叔
            UncleCandidates.removeAll(OnChainUncleBlock);// 链上的叔叔区块不算候选叔叔

            RealOrphans = orphans.size();// 真孤块数目
            RealUncleCandidates = UncleCandidates.size();// 真候选叔叔
            OnZhaoAnCount = OnChainUncleBlock.size();// 链上的叔叔区块


            // NotZhaoAnNum = RealOrphans - RealUncleCandidates;// 未招安的真孤块
            // NotZhaoAnNum = RealOrphans;// 未招安的真孤块

            orphansCP.addAll(orphans);
            orphansCP.removeAll(OnChainUncleBlock);// A-B 未招安的孤块
            // RealNotZhaoAnNum = RealOrphans - orphansCP.size();// 因为招安而减少的孤块数目 = 孤块 - 未招安的孤块
            RealNotZhaoAnNum = AllOrphanCount - RealOrphans;// 因为招安而减少的孤块数目 = 全孤块 - 真孤块

            // orphansCP.clear();
            // orphansCP.addAll(orphans);
            // orphansCP.removeAll(UncleCandidates);// A-B 不在候选的孤块
            // OutDateOrphan = orphansCP.size();// 过期的孤块
            OutDateOrphan = AllOrphanCount - OnZhaoAnCount - RealUncleCandidates;// 过期的孤块 = 全孤块 - 链上的叔叔区块 - 未招安的孤块
            // RealZhaoAnRealNum = RealOrphans - orphansCP.size();// 待招安数目 =  孤块 - 过期的孤块
            // RealZhaoAnRealNum = RealUncleCandidates;// 待招安数目 =  孤块 - 过期的孤块




            DEBUGGER_TEXT_FILE.println("\"AllOrphanCount\":" + AllOrphanCount);//  全孤块 valid
            DEBUGGER_TEXT_FILE.println("\"RealNotZhaoAnNum\":" + RealNotZhaoAnNum);// 因为招安而减少的孤块数目 = 全孤块 - 真孤块 valid
            DEBUGGER_TEXT_FILE.println("\"RealUncleCandidates\":" + RealUncleCandidates);// 真候选叔叔 valid
            DEBUGGER_TEXT_FILE.println("\"OnZhaoAnCount\":" + OnZhaoAnCount);// 链上的叔叔区块 Invalid 存在分叉时会导致+-1偏差
            DEBUGGER_TEXT_FILE.println("\"OutDateOrphan\":" + OutDateOrphan);// 过期的孤块 不在候选内 valid  因为没有校验就该为0
            // DEBUGGER_TEXT_FILE.println("\"RealZhaoAnRealNum\":" + RealZhaoAnRealNum);// 待招安数目 valid
            // DEBUGGER_TEXT_FILE.println("\"NotZhaoAnNum\":" + NotZhaoAnNum);// 未招安的孤块 = 真孤块数目 - 真候选叔叔
        }

        /**
         * 获取区块  并  结算矿工工资
         */
        while((selBlock = selBlock.getParent())!=null){
            OnChainBlock.add(selBlock);
            selBlock.getMinter().addBalance(50);
            int currHeight = selBlock.getHeight();
            if(GHOST_USE_MODE) {
                if(((PoW_GHOSTBlock)selBlock).getUncleA() != null){
                    OnChainUncleBlock.add(((PoW_GHOSTBlock)selBlock).getUncleA());
                    ((PoW_GHOSTBlock)selBlock).getUncleA().getMinter().addBalance((float) (50.0 * unclePaymentMult((currHeight-((PoW_GHOSTBlock)selBlock).getUncleA().getHeight()))));
                    ((PoW_GHOSTBlock)selBlock).getMinter().addBalance((float) (50.0 * (1/32)));
                }
                if(((PoW_GHOSTBlock)selBlock).getUncleB() != null){
                    OnChainUncleBlock.add(((PoW_GHOSTBlock)selBlock).getUncleB());
                    ((PoW_GHOSTBlock)selBlock).getUncleB().getMinter().addBalance((float) (50.0 * unclePaymentMult((currHeight-((PoW_GHOSTBlock)selBlock).getUncleB().getHeight()))));
                    ((PoW_GHOSTBlock)selBlock).getMinter().addBalance((float) (50.0 * (1/32)));
                }
            }
        }


        averageOrphansSize = (float)totalOrphansSize / getSimulatedEnds().size();

        for (End miningEnd : getSimulatedEnds()) {
            orphans.addAll(((MiningEnd)miningEnd).getOrphans());
        }

        // Record orphans to the list of all known OnChainBlock
        OnChainBlock.addAll(orphans);

        ArrayList<Block> blockList = new ArrayList<>(OnChainBlock);

        //Sort the OnChainBlock first by time, then by hash code
        blockList.sort((a, b) -> {
            int order = Long.signum(a.getTime() - b.getTime());
            if (order != 0) {
                return order;
            }
            order = System.identityHashCode(a) - System.identityHashCode(b);
            return order;
        });

        //Log all orphans
        // TODO move to method and use logger
        for (Block orphan : orphans) {//orphan
            try {
                CUSTOM_TEXT_FILE.print(orphan + "|Height:" + orphan.getHeight() + "|Minter:" + orphan.getMinter() + '\n');
                CUSTOM_TEXT_FILE.flush();
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        for (End miningEnd : getSimulatedEnds()) {//node
            if(((MiningEnd)miningEnd).getBlock().getHeight()<(BLOCK_STOP_HEIGHT-1))
                DEBUGGER_TEXT_FILE.println("\"getHeight\":" + ((MiningEnd)miningEnd).getBlock().getHeight());

            try {
                int IsInsist = 0;
                if(((MiningEnd)miningEnd).getIsInsistNode() == true)
                    IsInsist = 1;
                REWARD_TEXT_FILE.print(miningEnd + ":Balance:" + miningEnd.getBalance() + ":MiningPower:" + ((MiningEnd)miningEnd).getMiningPower() +
                        ":InsistNode:" + IsInsist + ":NumConnection:" + miningEnd.getNumConnection() + '\n');
                REWARD_TEXT_FILE.flush();
            } catch (Exception e) {
                e.printStackTrace();
            }

        }


        //Log all Fork
                /*
                Log in format:
                ＜fork_information, block height, block ID＞
                fork_information: One of "OnChain" and "Orphan". "OnChain" denote block is on Main chain.
                "Orphan" denote block is an orphan block.
                */
        // TODO move to method and use logger
        try {

            FileWriter fw = new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./blockList%d.txt",SimulationEpoch))), false);
            PrintWriter pw = new PrintWriter(new BufferedWriter(fw));

            for (Block b : blockList) {
                if (!orphans.contains(b)) {
                    pw.println("OnChain : " + b.getHeight() + " |Identity: " + b + " |BuildTime: " + b.getTime() + "|PropagationTime: " + (b.propagationFinished - b.getTime()));
                } else {
                    pw.println("Orphan : " + b.getHeight() + " |Identity: " + b + " |BuildTime: " + b.getTime() + "|CompeteTime: " + (b.propagationFinished - b.getTime()));
                }
            }
            pw.close();

        } catch (IOException ex) {
            ex.printStackTrace();
        }

        // Print propagation information about all blocks
        printAllPropagation(blockList);

        long end = System.currentTimeMillis();
        long endStamp = getCurrentTime();
        simulationTime = end - start;
        simulationStamp = endStamp - startStamp;

        // log
        OUT_JSON_FILE.print("{");
        OUT_JSON_FILE.print("\"kind\":\"simulation-end\",");
        OUT_JSON_FILE.print("\"content\":{");
        OUT_JSON_FILE.print("\"averageOrphansSize\":" + averageOrphansSize);
        OUT_JSON_FILE.print("\"totalOrphansSize\":" + totalOrphansSize);
        OUT_JSON_FILE.print("\"totalUncleCandidatesSize\":" + totalUncleCandidatesSize + '\n');
        OUT_JSON_FILE.print("\"RealOrphans\":" + RealOrphans);// 真孤块数目 valid
        OUT_JSON_FILE.print("\"AllOrphanCount\":" + AllOrphanCount);//  全孤块 valid
        OUT_JSON_FILE.print("\"RealNotZhaoAnNum\":" + RealNotZhaoAnNum);// 因为招安而减少的孤块数目 = 全孤块 - 真孤块 valid
        OUT_JSON_FILE.print("\"RealUncleCandidates\":" + RealUncleCandidates);// 真候选叔叔 valid
        OUT_JSON_FILE.print("\"OnZhaoAnCount\":" + OnZhaoAnCount);// 链上的叔叔区块 Invalid 存在分叉时会导致+-1偏差
        OUT_JSON_FILE.print("\"OutDateOrphan\":" + OutDateOrphan);// 过期的孤块 不在候选内 valid  因为没有校验就该为0
        OUT_JSON_FILE.print("\"timestamp\":" + getCurrentTime());
        OUT_JSON_FILE.print("}");
        OUT_JSON_FILE.print("}");
        OUT_JSON_FILE.print("]");
        OUT_JSON_FILE.close();
        // end json format
        CUSTOM_TEXT_FILE.println("{");
        CUSTOM_TEXT_FILE.println("\"kind\":\"simulation-end\",");
        CUSTOM_TEXT_FILE.println("\"content\":{");
        CUSTOM_TEXT_FILE.println("\"averageOrphansSize\":" + averageOrphansSize);
        CUSTOM_TEXT_FILE.println("\"totalOrphansSize\":" + totalOrphansSize);
        CUSTOM_TEXT_FILE.println("\"totalUncleCandidatesSize\":" + totalUncleCandidatesSize);
        CUSTOM_TEXT_FILE.println("\"RealOrphans\":" + RealOrphans);// 真孤块数目 valid
        CUSTOM_TEXT_FILE.println("\"AllOrphanCount\":" + AllOrphanCount);//  全孤块 valid
        CUSTOM_TEXT_FILE.println("\"RealNotZhaoAnNum\":" + RealNotZhaoAnNum);// 因为招安而减少的孤块数目 = 全孤块 - 真孤块 valid
        CUSTOM_TEXT_FILE.println("\"RealUncleCandidates\":" + RealUncleCandidates);// 真候选叔叔 valid
        CUSTOM_TEXT_FILE.println("\"OnZhaoAnCount\":" + OnZhaoAnCount);// 链上的叔叔区块 Invalid 存在分叉时会导致+-1偏差
        CUSTOM_TEXT_FILE.println("\"OutDateOrphan\":" + OutDateOrphan);// 过期的孤块 不在候选内 valid  因为没有校验就该为0
        CUSTOM_TEXT_FILE.println("\"timestamp\":" + getCurrentTime());
        CUSTOM_TEXT_FILE.println("\"simulationStamp\":" + simulationStamp);
        CUSTOM_TEXT_FILE.println("\"RSTTime\":"+RSTTimes);
        CUSTOM_TEXT_FILE.println("\"BusyTimes\":"+BusyTimes);
        CUSTOM_TEXT_FILE.println("\"SpareLinkTimes\":"+SpareLinkTimes);
        CUSTOM_TEXT_FILE.println("\"DelaySuccessRelayDenyTimes\":"+DelaySuccessRelayDenyTimes);
        CUSTOM_TEXT_FILE.println("}");
        CUSTOM_TEXT_FILE.println("}");
        CUSTOM_TEXT_FILE.println("]");
        CUSTOM_TEXT_FILE.close();
        PROPAGATION_TEXT_FILE.close();
        BLOCK_TEXT_FILE.close();
        // end json format
        // Log simulation time in milliseconds
        DEBUGGER_TEXT_FILE.println(simulationTime);
        DEBUGGER_TEXT_FILE.println("\"averageOrphansSize\":" + averageOrphansSize);
        DEBUGGER_TEXT_FILE.println("\"totalOrphansSize\":" + totalOrphansSize);
        DEBUGGER_TEXT_FILE.println("\"totalUncleCandidatesSize\":" + totalUncleCandidatesSize);
        DEBUGGER_TEXT_FILE.println("\"RealOrphans\":" + RealOrphans);// 真孤块数目 valid
        DEBUGGER_TEXT_FILE.println("\"AllOrphanCount\":" + AllOrphanCount);//  全孤块 valid
        DEBUGGER_TEXT_FILE.println("\"RealNotZhaoAnNum\":" + RealNotZhaoAnNum);// 因为招安而减少的孤块数目 = 全孤块 - 真孤块 valid
        DEBUGGER_TEXT_FILE.println("\"RealUncleCandidates\":" + RealUncleCandidates);// 真候选叔叔 valid
        DEBUGGER_TEXT_FILE.println("\"OnZhaoAnCount\":" + OnZhaoAnCount);// 链上的叔叔区块 Invalid 存在分叉时会导致+-1偏差
        DEBUGGER_TEXT_FILE.println("\"OutDateOrphan\":" + OutDateOrphan);// 过期的孤块 不在候选内 valid  因为没有校验就该为0
        DEBUGGER_TEXT_FILE.println("\"timestamp\":" + getCurrentTime());
        DEBUGGER_TEXT_FILE.println("\"simulationStamp\":" + simulationStamp);
        DEBUGGER_TEXT_FILE.println("The " + SimulationEpoch + " Epoch finished,simulation Time:" + (simulationTime/1000)
                + " simulation Stamp:" + simulationStamp
                + " simulation Stamp Minutes:" + simulationStamp/(1000*60));
        DEBUGGER_TEXT_FILE.println("RSTTime:"+RSTTimes);
        DEBUGGER_TEXT_FILE.println("BusyTimes:"+BusyTimes);
        DEBUGGER_TEXT_FILE.println("SpareLinkTimes:"+SpareLinkTimes);
        DEBUGGER_TEXT_FILE.println("DelaySuccessRelayDenyTimes:"+DelaySuccessRelayDenyTimes);
        DEBUGGER_TEXT_FILE.close();
    }
}

