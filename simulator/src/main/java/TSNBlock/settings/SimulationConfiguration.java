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
    public static final String ALGO = "TSNBlock.node.consensus.HotStuff";

    static {
        if(ALGO.equals("TSNBlock.node.consensus.PBFT") || ALGO.equals("TSNBlock.node.consensus.HotStuff")) {
            TABLE = "TSNBlock.node.routing.PBFTCoreTable";
        }
        else{
            TABLE = "TSNBlock.node.routing.BitcoinCoreTable";
        }
    }
    /**
     * The kind of routing table.
     */
    // public static final String HOPTABLE;//为什么TABLE变量可以这么使用？
    public static final boolean PeerMPTCPMode = true;// 是否升级MPTCP
    public static final int Basic_LSP_ReceiverPort = 8080;// Best Effort路径
    public static final int TS_LSP_ReceiverPort = 8081;// 低时延路径的接收端口过滤规则
    public static final int HBW_LSP_ReceiverPort = 8082;// 高带宽路径的接收端口过滤规则
    public static final int CWND_DEFAULT = 100;// 高带宽路径的接收端口过滤规则
    public static final String Network_Topology = "Dense";// 网络拓扑模式 普通 和 MPLS
    // public static final String Network_Topology = "MPLS";// 网络拓扑模式 普通 和 MPLS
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
    // public static final String Block_Consensus_Mode = "FIXED_INTERVAL";// 周期出块
    // public static final String Block_Consensus_Mode = "FIXED_SIZE";// TODO累积大小出块
    public static final String Block_Consensus_Mode = "BEST_EFFORT";// 达成共识就进行下一轮出块
    public static final int EndMTUTransmissionDelay = MTU_TRANSMISSION_1Gpbs;
    public static final int NetDevMTUTransmissionDelay = MTU_TRANSMISSION_10Gpbs;
    public static final int MPLS_OutBound_NetDevMTUTransmissionDelay = MTU_TRANSMISSION_40Gpbs;// MPLS外接带宽
    public static final int MPLS_InBound_NetDevMTUTransmissionDelay = MTU_TRANSMISSION_40Gpbs;// MPLS内网带宽



    /**
     * The number of nodes participating in the blockchain network.
     */
    //TODO revert
    public static int NUM_OF_NODES = 10;//00;//600;//800;//6000;
    public static int L = 1;//主节点序号
    public static int NUM_OF_CANDIDATE = 8;//候选节点数
    public static int NUM_OF_MPLS_DEV = 4;//3LER+1CORE

    /**
     * The block height when a simulation ends.
     */
    //TODO revert
    public static int END_BLOCK_HEIGHT = 1000;//00;
    //10k 10000

    /**
     * Block size. (unit: byte).
     */
    public static final long BLOCK_SIZE = 1048576;//535000;//6110;//8000;
    // 535000;//0.5MB  //10485760 10MB //1048576 1MB // 314573;//0.5MB
//    public static final int DATA_SIZE_PP = 1024*1024;//1MB
    public static final int DATA_SIZE_PP = 70*1460;//100KB 700*1500;//1MB // 70*1460  100KB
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
